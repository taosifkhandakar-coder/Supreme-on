package com.example.domain

import com.example.data.db.SupremeOnDatabase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Collections
import java.util.WeakHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Unified process-wide database maintenance coordinator.
 *
 * Ensures that backup snapshots, atomic restores, history deletions, schema checks, and
 * cross-table maintenance never race with live background writers (monitoring service,
 * network monitor, True Battery collector, USB monitor, or aggregation engine).
 *
 * Features:
 * - Re-entrant inside the same coroutine call tree via [MaintenanceOwnerContext] so maintenance
 *   workflows calling aggregation/repository helpers never deadlock on themselves.
 * - Tracks active in-flight writers and waits for them to drain cleanly before exclusive work begins.
 * - Exposes [isMaintenancePaused] so periodic background loops skip/defer writes cleanly while
 *   backup or restore is running.
 */
class DatabaseMaintenanceCoordinator {

    private class MaintenanceOwnerContext(
        val coordinator: DatabaseMaintenanceCoordinator,
        val reason: String
    ) : CoroutineContext.Element {
        companion object Key : CoroutineContext.Key<MaintenanceOwnerContext>
        override val key: CoroutineContext.Key<*> get() = Key
    }

    private val maintenanceMutex = Mutex()
    private val stateLock = Any()

    private var maintenanceDepth = 0
    private var activeWriters = 0
    private val pauseWaiters = mutableListOf<CompletableDeferred<Unit>>()
    private val idleWaiters = mutableListOf<CompletableDeferred<Unit>>()

    private val _isMaintenancePaused = MutableStateFlow(false)
    val isMaintenancePaused: StateFlow<Boolean> = _isMaintenancePaused.asStateFlow()

    @Volatile
    var activeMaintenanceReason: String? = null
        private set

    fun activeWriterCount(): Int = synchronized(stateLock) { activeWriters }

    /**
     * Guards any database-mutating operation.
     * - If invoked inside an active [runExclusiveMaintenance] coroutine context for this coordinator,
     *   runs immediately (re-entrant).
     * - Otherwise waits until no exclusive maintenance is active, increments [activeWriters], runs
     *   [block], and guarantees decrement & idle notification in `finally`.
     */
    suspend fun <T> withWriteAccess(block: suspend () -> T): T {
        if (coroutineContext[MaintenanceOwnerContext]?.coordinator === this) {
            return block()
        }
        acquireWriterSlot()
        return try {
            block()
        } finally {
            releaseWriterSlot()
        }
    }

    /**
     * Best-effort non-blocking writer guard for high-frequency background telemetry loops.
     * Returns null immediately if exclusive maintenance is active or pending, preventing background
     * ticks from piling up while a backup or restore runs.
     */
    suspend fun <T> tryWithWriteAccessIfIdle(block: suspend () -> T): T? {
        if (coroutineContext[MaintenanceOwnerContext]?.coordinator === this) {
            return block()
        }
        val acquired = synchronized(stateLock) {
            if (maintenanceDepth > 0 || maintenanceMutex.isLocked) {
                false
            } else {
                activeWriters += 1
                true
            }
        }
        if (!acquired) return null
        return try {
            block()
        } finally {
            releaseWriterSlot()
        }
    }

    /**
     * Acquires the exclusive maintenance lock, pauses all new writers, waits for all in-flight
     * writers to finish, runs [block], and reliably resumes writers in `finally`.
     */
    suspend fun <T> runExclusiveMaintenance(
        reason: String,
        waitTimeoutMs: Long = 15_000L,
        block: suspend () -> T
    ): T {
        if (coroutineContext[MaintenanceOwnerContext]?.coordinator === this) {
            return block()
        }
        return maintenanceMutex.withLock {
            var idleDeferred: CompletableDeferred<Unit>? = null
            synchronized(stateLock) {
                maintenanceDepth += 1
                activeMaintenanceReason = reason
                _isMaintenancePaused.value = true
                if (activeWriters > 0) {
                    idleDeferred = CompletableDeferred<Unit>().also { idleWaiters.add(it) }
                }
            }
            try {
                val waiter = idleDeferred
                if (waiter != null) {
                    try {
                        withTimeout(waitTimeoutMs) {
                            waiter.await()
                        }
                    } catch (te: TimeoutCancellationException) {
                        val remaining = activeWriterCount()
                        throw IllegalStateException(
                            "Timed out waiting for $remaining active database writer(s) to finish before $reason",
                            te
                        )
                    }
                }
                withContext(MaintenanceOwnerContext(this, reason)) {
                    block()
                }
            } finally {
                val waitersToNotify: List<CompletableDeferred<Unit>> = synchronized(stateLock) {
                    maintenanceDepth = (maintenanceDepth - 1).coerceAtLeast(0)
                    if (maintenanceDepth == 0) {
                        activeMaintenanceReason = null
                        _isMaintenancePaused.value = false
                        pauseWaiters.toList().also { pauseWaiters.clear() }
                    } else {
                        emptyList()
                    }
                }
                waitersToNotify.forEach { it.complete(Unit) }
            }
        }
    }

    private suspend fun acquireWriterSlot() {
        while (true) {
            var waiter: CompletableDeferred<Unit>? = null
            val acquired = synchronized(stateLock) {
                if (maintenanceDepth == 0) {
                    activeWriters += 1
                    true
                } else {
                    waiter = CompletableDeferred<Unit>().also { pauseWaiters.add(it) }
                    false
                }
            }
            if (acquired) return
            try {
                waiter?.await()
            } catch (t: Throwable) {
                synchronized(stateLock) {
                    waiter?.let { pauseWaiters.remove(it) }
                }
                throw t
            }
        }
    }

    private fun releaseWriterSlot() {
        val toNotify: List<CompletableDeferred<Unit>> = synchronized(stateLock) {
            activeWriters = (activeWriters - 1).coerceAtLeast(0)
            if (activeWriters == 0 && idleWaiters.isNotEmpty()) {
                idleWaiters.toList().also { idleWaiters.clear() }
            } else {
                emptyList()
            }
        }
        toNotify.forEach { it.complete(Unit) }
    }

    companion object {
        private val registryLock = Any()
        private val dbRegistry = Collections.synchronizedMap(WeakHashMap<SupremeOnDatabase, DatabaseMaintenanceCoordinator>())

        fun forDatabase(db: SupremeOnDatabase): DatabaseMaintenanceCoordinator {
            synchronized(registryLock) {
                return dbRegistry.getOrPut(db) { DatabaseMaintenanceCoordinator() }
            }
        }
    }
}
