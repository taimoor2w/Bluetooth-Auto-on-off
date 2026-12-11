package com.bluetoothautooff.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.DeadObjectException
import android.os.IBinder
import com.bluetoothautooff.app.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

enum class ShizukuConnectionState(val label: String) {
    NOT_INSTALLED("Not Installed"),
    NOT_RUNNING("Not Running"),
    PRE_V11_UNSUPPORTED("Shizuku Update Required"),
    PERMISSION_REQUIRED("Authorization Needed"),
    READY("Connected & Authorized")
}

data class ShizukuStatusSnapshot(
    val isInstalled: Boolean = false,
    val isRunning: Boolean = false,
    val isPreV11: Boolean = false,
    val isPermissionGranted: Boolean = false,
    val shizukuUid: Int? = null,
    val isServiceBound: Boolean = false,
    val connectionState: ShizukuConnectionState = ShizukuConnectionState.NOT_INSTALLED,
    val lastError: String? = null
) {
    val isRootMode: Boolean
        get() = shizukuUid == 0

    val privilegeDescription: String
        get() = when {
            !isInstalled -> "Shizuku app not installed"
            !isRunning -> "Shizuku service stopped"
            !isPermissionGranted -> "Waiting for permission"
            shizukuUid == 0 -> "Root (UID 0)"
            shizukuUid == 2000 -> "ADB Shell (UID 2000)"
            shizukuUid != null -> "Authorized (UID $shizukuUid)"
            else -> "Authorized"
        }
}

/**
 * Manages Shizuku binder lifecycle, runtime authorization, UserService binding,
 * and automatic recovery after disconnections.
 */
class ShizukuManager(private val context: Context) {

    companion object {
        const val REQUEST_CODE_SHIZUKU = 4102
        const val SHIZUKU_PACKAGE_NAME = ShizukuProvider.MANAGER_APPLICATION_ID
    }

    private val bindMutex = Mutex()

    @Volatile
    private var boundService: IBluetoothControlService? = null

    @Volatile
    private var pendingBindDeferred: CompletableDeferred<IBluetoothControlService?>? = null

    @Volatile
    private var initialized = false

    private val _statusFlow = MutableStateFlow(ShizukuStatusSnapshot())
    val statusFlow: StateFlow<ShizukuStatusSnapshot> = _statusFlow.asStateFlow()

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, ShizukuBluetoothUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_bt")
            .tag("bluetooth_control_service")
            .version(BuildConfig.VERSION_CODE)
            .debuggable(BuildConfig.DEBUG)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val controlService = if (service != null && service.pingBinder()) {
                IBluetoothControlService.Stub.asInterface(service)
            } else {
                null
            }
            boundService = controlService
            pendingBindDeferred?.complete(controlService)
            pendingBindDeferred = null
            refreshStatus()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            pendingBindDeferred?.complete(null)
            pendingBindDeferred = null
            refreshStatus("Shizuku UserService disconnected.")
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        boundService = null
        pendingBindDeferred?.complete(null)
        pendingBindDeferred = null
        refreshStatus("Shizuku binder disconnected. Start Shizuku again if it stopped.")
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                refreshStatus(
                    if (granted) null else "Shizuku permission was denied by the user."
                )
            }
        }

    fun initialize() {
        if (initialized) return
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refreshStatus()
    }

    fun release() {
        if (!initialized) return
        initialized = false
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
        unbindUserService()
    }

    fun isShizukuInstalled(): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        }.getOrDefault(false)
    }

    fun refreshStatus(errorOverride: String? = null): ShizukuStatusSnapshot {
        val installed = isShizukuInstalled()
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val preV11 = if (binderAlive) {
            runCatching { Shizuku.isPreV11() }.getOrDefault(false)
        } else {
            false
        }
        val permissionGranted = if (binderAlive && !preV11) {
            runCatching {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            false
        }
        val uid = if (binderAlive && !preV11) {
            runCatching { Shizuku.getUid() }.getOrNull()
        } else {
            null
        }
        val serviceBound = boundService?.asBinder()?.pingBinder() == true
        if (!serviceBound) {
            boundService = null
        }

        val state = when {
            !installed -> ShizukuConnectionState.NOT_INSTALLED
            !binderAlive -> ShizukuConnectionState.NOT_RUNNING
            preV11 -> ShizukuConnectionState.PRE_V11_UNSUPPORTED
            !permissionGranted -> ShizukuConnectionState.PERMISSION_REQUIRED
            else -> ShizukuConnectionState.READY
        }

        val snapshot = ShizukuStatusSnapshot(
            isInstalled = installed,
            isRunning = binderAlive,
            isPreV11 = preV11,
            isPermissionGranted = permissionGranted,
            shizukuUid = uid,
            isServiceBound = serviceBound,
            connectionState = state,
            lastError = errorOverride
        )
        _statusFlow.value = snapshot
        return snapshot
    }

    fun requestPermission(): Boolean {
        val snapshot = refreshStatus()
        if (!snapshot.isRunning || snapshot.isPreV11) {
            return false
        }
        if (snapshot.isPermissionGranted) {
            return true
        }
        return runCatching {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            true
        }.onFailure { err ->
            refreshStatus("Failed to open Shizuku permission prompt: ${err.localizedMessage}")
        }.getOrDefault(false)
    }

    fun createOpenShizukuIntent(): Intent? {
        return context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE_NAME)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun <T> withBoundService(
        timeoutMillis: Long = 5_000L,
        action: suspend (IBluetoothControlService) -> T
    ): Result<T> = bindMutex.withLock {
        val snapshot = refreshStatus()
        if (snapshot.connectionState != ShizukuConnectionState.READY) {
            return@withLock Result.failure(
                IllegalStateException("Shizuku is not ready (${snapshot.connectionState.label}).")
            )
        }

        val service = getOrBindServiceLocked(timeoutMillis)
            ?: return@withLock Result.failure(
                IllegalStateException("Timed out binding to Shizuku UserService.")
            )

        return@withLock try {
            Result.success(action(service))
        } catch (dead: DeadObjectException) {
            // Connection dropped mid-call; clear and rebind once automatically
            boundService = null
            refreshStatus("Shizuku UserService died; attempting reconnect.")
            val rebound = getOrBindServiceLocked(timeoutMillis)
                ?: return@withLock Result.failure(dead)
            runCatching { action(rebound) }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun unbindUserService() {
        runCatching {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        }
        boundService = null
        refreshStatus()
    }

    private suspend fun getOrBindServiceLocked(timeoutMillis: Long): IBluetoothControlService? {
        val existing = boundService
        if (existing != null && runCatching { existing.asBinder().pingBinder() }.getOrDefault(false)) {
            return existing
        }

        boundService = null
        val deferred = CompletableDeferred<IBluetoothControlService?>()
        pendingBindDeferred = deferred

        val bindRequested = runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
            true
        }.onFailure { err ->
            pendingBindDeferred = null
            refreshStatus("Failed to bind Shizuku UserService: ${err.localizedMessage}")
        }.getOrDefault(false)

        if (!bindRequested) return null

        val result = withTimeoutOrNull(timeoutMillis) { deferred.await() }
        if (result == null) {
            pendingBindDeferred = null
            refreshStatus("Timed out waiting for Shizuku UserService to connect.")
        }
        return result
    }
}
