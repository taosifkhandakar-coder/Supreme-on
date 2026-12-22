package com.example.monitoring

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import com.example.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

enum class ShizukuConnectionState {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    READY,
    CONNECTED,
    ERROR
}

data class ShizukuStatusSnapshot(
    val connectionState: ShizukuConnectionState = ShizukuConnectionState.NOT_INSTALLED,
    val shizukuUid: Int? = null,
    val lastSuccessEpochMs: Long = 0L,
    val lastError: String? = null
)

/**
 * Privileged UserService executed inside Shizuku's ADB shell (UID 2000) or root process via raw Binder.
 * Avoids deprecated Shizuku.newProcess() and avoids requiring AIDL compilation plugins.
 */
class TrueBatteryShellUserService : Binder() {

    companion object {
        const val DESCRIPTOR = "com.example.monitoring.ITrueBatteryShellUserService"
        const val TRANSACTION_PING = FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_DUMP_BATTERYSTATS = FIRST_CALL_TRANSACTION + 2
        const val TRANSACTION_DESTROY = 16777114
        private const val MAX_OUTPUT_CHARS = 750_000
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        when (code) {
            INTERFACE_TRANSACTION -> {
                reply?.writeString(DESCRIPTOR)
                return true
            }
            TRANSACTION_DESTROY -> {
                reply?.writeNoException()
                exitProcess(0)
            }
            TRANSACTION_PING -> {
                data.enforceInterface(DESCRIPTOR)
                reply?.writeNoException()
                reply?.writeInt(android.os.Process.myUid())
                return true
            }
            TRANSACTION_DUMP_BATTERYSTATS -> {
                data.enforceInterface(DESCRIPTOR)
                val output = collectBatteryStatsDump()
                reply?.writeNoException()
                reply?.writeString(output)
                return true
            }
        }
        return super.onTransact(code, data, reply, flags)
    }

    private fun collectBatteryStatsDump(): String {
        val sb = StringBuilder(32_768)
        // 1. Compact checkin dump (skip historical event lines "9,h," to keep IPC payload lean & deterministic)
        runCommandIntoBuilder(
            cmd = arrayOf("dumpsys", "batterystats", "--checkin"),
            skipHistoryEvents = true,
            target = sb,
            maxChars = (MAX_OUTPUT_CHARS * 2) / 3
        )
        sb.appendLine("---HUMAN_POWER_SECTION---")
        val beforeHumanLen = sb.length
        // 2. Append charged power summary section as an OEM/HyperOS cross-check when checkin omits pwi lines
        runCommandIntoBuilder(
            cmd = arrayOf("dumpsys", "batterystats", "--charged"),
            skipHistoryEvents = false,
            onlyEstimatedPowerSection = true,
            target = sb,
            maxChars = MAX_OUTPUT_CHARS
        )
        // 3. Fallback to unflagged dumpsys batterystats power section if --charged returned no Estimated power use block
        if (sb.length - beforeHumanLen < 32) {
            runCommandIntoBuilder(
                cmd = arrayOf("dumpsys", "batterystats"),
                skipHistoryEvents = false,
                onlyEstimatedPowerSection = true,
                target = sb,
                maxChars = MAX_OUTPUT_CHARS
            )
        }
        return sb.toString()
    }

    private fun runCommandIntoBuilder(
        cmd: Array<String>,
        skipHistoryEvents: Boolean,
        onlyEstimatedPowerSection: Boolean = false,
        target: StringBuilder,
        maxChars: Int
    ) {
        var process: Process? = null
        try {
            process = ProcessBuilder(*cmd)
                .redirectErrorStream(true)
                .start()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var inPowerSection = !onlyEstimatedPowerSection
                var sawPowerData = false
                var consecutiveBlanks = 0
                var line = reader.readLine()
                while (line != null && target.length < maxChars) {
                    if (skipHistoryEvents && line.startsWith("9,h,")) {
                        line = reader.readLine()
                        continue
                    }
                    if (onlyEstimatedPowerSection) {
                        val trimmed = line.trim()
                        if (!inPowerSection) {
                            if (trimmed.contains("Estimated power use", ignoreCase = true) ||
                                trimmed.contains("Power use (", ignoreCase = true)
                            ) {
                                inPowerSection = true
                            } else {
                                line = reader.readLine()
                                continue
                            }
                        } else {
                            if (trimmed.isEmpty()) {
                                consecutiveBlanks++
                                if (sawPowerData && consecutiveBlanks >= 2) {
                                    break
                                }
                                line = reader.readLine()
                                continue
                            }
                            consecutiveBlanks = 0
                            val lower = trimmed.lowercase()
                            val isNextMajorSection = !lower.startsWith("all applications") &&
                                !lower.startsWith("all power") &&
                                (lower.startsWith("all ") ||
                                    lower.startsWith("per-pid") ||
                                    lower.startsWith("discharge step") ||
                                    lower.startsWith("daily stats") ||
                                    lower.startsWith("statistics since"))
                            if (isNextMajorSection && sawPowerData) {
                                break
                            }
                            if (lower.startsWith("uid ") || lower.startsWith("computed drain") || lower.startsWith("screen:") || lower.startsWith("global")) {
                                sawPowerData = true
                            }
                        }
                    }
                    target.append(line).append('\n')
                    line = reader.readLine()
                }
            }
            process.waitFor()
        } catch (t: Throwable) {
            target.append("ERR:").append(t.message ?: "exec_failed").append('\n')
        } finally {
            runCatching { process?.destroy() }
        }
    }
}

class ShizukuTrueBatteryClient(private val context: Context) {

    companion object {
        const val SHIZUKU_PERMISSION_REQUEST_CODE = 42071
        private const val USER_SERVICE_TAG = "TrueBatteryShellUserService"
    }

    private val _status = MutableStateFlow(ShizukuStatusSnapshot())
    val status: StateFlow<ShizukuStatusSnapshot> = _status.asStateFlow()

    private val ipcMutex = Mutex()
    @Volatile
    private var remoteBinder: IBinder? = null
    @Volatile
    private var pendingBindDeferred: CompletableDeferred<IBinder?>? = null
    @Volatile
    private var listenersRegistered = false

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, TrueBatteryShellUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("true_battery_shizuku")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
            .tag(USER_SERVICE_TAG)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remoteBinder = service
            pendingBindDeferred?.complete(service)
            refreshStatus(clearError = service != null)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remoteBinder = null
            pendingBindDeferred?.complete(null)
            refreshStatus()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus(clearError = true)
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        remoteBinder = null
        refreshStatus()
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                refreshStatus(clearError = true)
            } else {
                _status.value = _status.value.copy(
                    connectionState = ShizukuConnectionState.PERMISSION_REQUIRED,
                    lastError = "Shizuku permission was denied."
                )
            }
        }
    }

    fun registerListeners() {
        if (listenersRegistered) {
            refreshStatus()
            return
        }
        listenersRegistered = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }.onFailure {
            listenersRegistered = false
        }
        refreshStatus()
    }

    fun unregisterListeners() {
        // Keep binder/permission listeners attached for process lifetime; only unbind remote UserService.
        unbindServiceQuietly()
    }

    fun refreshStatus(clearError: Boolean = false): ShizukuStatusSnapshot {
        val installed = PermissionChecker.isShizukuInstalled(context)
        val running = PermissionChecker.isShizukuRunning()
        val granted = if (running) PermissionChecker.hasShizukuPermission() else false
        val binderAlive = remoteBinder?.pingBinder() == true
        val state = when {
            !installed && !running -> ShizukuConnectionState.NOT_INSTALLED
            !running -> ShizukuConnectionState.NOT_RUNNING
            !granted -> ShizukuConnectionState.PERMISSION_REQUIRED
            binderAlive -> ShizukuConnectionState.CONNECTED
            else -> ShizukuConnectionState.READY
        }
        val uid = if (running && granted) runCatching { Shizuku.getUid() }.getOrNull() else null
        val cur = _status.value
        val next = cur.copy(
            connectionState = state,
            shizukuUid = uid,
            lastError = if (clearError) null else cur.lastError
        )
        _status.value = next
        return next
    }

    fun requestPermission(): Boolean {
        registerListeners()
        val running = PermissionChecker.isShizukuRunning()
        if (!running) {
            refreshStatus()
            return false
        }
        return runCatching {
            if (Shizuku.isPreV11()) {
                refreshStatus()
                false
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus(clearError = true)
                true
            } else {
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                true
            }
        }.onFailure { err ->
            _status.value = _status.value.copy(
                connectionState = ShizukuConnectionState.ERROR,
                lastError = err.message ?: "Failed to request Shizuku permission."
            )
        }.getOrDefault(false)
    }

    suspend fun fetchBatteryStatsDump(): Result<String> = withContext(Dispatchers.IO) {
        ipcMutex.withLock {
            runCatching {
                check(PermissionChecker.isShizukuRunning()) { "Shizuku service is not running." }
                check(PermissionChecker.hasShizukuPermission()) { "Shizuku permission not granted." }

                val binder = ensureBoundBinder()
                    ?: error("Timed out binding Shizuku privileged stats service.")

                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    data.writeInterfaceToken(TrueBatteryShellUserService.DESCRIPTOR)
                    val ok = binder.transact(
                        TrueBatteryShellUserService.TRANSACTION_DUMP_BATTERYSTATS,
                        data,
                        reply,
                        0
                    )
                    if (!ok) error("Shizuku transaction failed.")
                    reply.readException()
                    val payload = reply.readString().orEmpty()
                    if (payload.isBlank()) {
                        error("Empty batterystats payload returned by Shizuku.")
                    }
                    _status.value = _status.value.copy(
                        connectionState = ShizukuConnectionState.CONNECTED,
                        lastSuccessEpochMs = System.currentTimeMillis(),
                        lastError = null
                    )
                    payload
                } finally {
                    data.recycle()
                    reply.recycle()
                }
            }.onFailure { err ->
                if (remoteBinder?.pingBinder() != true) {
                    remoteBinder = null
                }
                refreshStatus()
                _status.value = _status.value.copy(
                    lastError = err.message ?: "Shizuku batterystats read failed."
                )
            }
        }
    }

    private suspend fun ensureBoundBinder(): IBinder? {
        val current = remoteBinder
        if (current != null && current.pingBinder()) {
            return current
        }
        remoteBinder = null
        val first = attemptBindOnce(timeoutMs = 10_000L)
        if (first != null && first.pingBinder()) {
            return first
        }
        unbindServiceQuietly()
        return attemptBindOnce(timeoutMs = 8_000L)?.takeIf { it.pingBinder() }
    }

    private suspend fun attemptBindOnce(timeoutMs: Long): IBinder? {
        val deferred = CompletableDeferred<IBinder?>()
        pendingBindDeferred = deferred
        withContext(Dispatchers.Main) {
            runCatching {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            }.onFailure {
                deferred.completeExceptionally(it)
            }
        }
        return try {
            withTimeout(timeoutMs) {
                deferred.await()
            }
        } catch (_: Exception) {
            null
        } finally {
            pendingBindDeferred = null
        }
    }

    private fun unbindServiceQuietly() {
        runCatching {
            if (PermissionChecker.isShizukuRunning()) {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
            }
        }
        remoteBinder = null
    }
}
