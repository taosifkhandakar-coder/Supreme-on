package com.example.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Centralized coroutine dispatcher bundle keeping work strictly separated by concern:
 * - [main]: Compose/View updates, WindowManager mutations, animations, and touch handling only.
 * - [default]: CPU-bound calculations, formatting, math reductions, and overlap solving.
 * - [io]: Database reads/writes, UsageStats/NetworkStats binder queries, DataStore, and file I/O.
 */
interface DispatcherProvider {
    val main: CoroutineDispatcher
    val default: CoroutineDispatcher
    val io: CoroutineDispatcher
}

object AppDispatchers : DispatcherProvider {
    override val main: CoroutineDispatcher
        get() = overrideMain ?: Dispatchers.Main.immediate
    override val default: CoroutineDispatcher
        get() = overrideDefault ?: Dispatchers.Default
    override val io: CoroutineDispatcher
        get() = overrideIo ?: Dispatchers.IO

    @Volatile private var overrideMain: CoroutineDispatcher? = null
    @Volatile private var overrideDefault: CoroutineDispatcher? = null
    @Volatile private var overrideIo: CoroutineDispatcher? = null

    fun setOverridesForTest(
        main: CoroutineDispatcher? = null,
        default: CoroutineDispatcher? = null,
        io: CoroutineDispatcher? = null
    ) {
        overrideMain = main
        overrideDefault = default
        overrideIo = io
    }

    fun resetOverrides() {
        overrideMain = null
        overrideDefault = null
        overrideIo = null
    }
}
