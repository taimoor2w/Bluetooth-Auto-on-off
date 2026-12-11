package com.bluetoothautooff.app.bluetooth

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.bluetoothautooff.app.domain.model.BluetoothHardwareState
import com.bluetoothautooff.app.domain.model.BluetoothStateSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Observes and queries real-time Bluetooth adapter state across Android 8–16,
 * gracefully handling missing Android 12+ BLUETOOTH_CONNECT runtime permission.
 */
class BluetoothStateManager(private val context: Context) {

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(BluetoothManager::class.java)

    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _stateFlow = MutableStateFlow(readCurrentSnapshot())
    val stateFlow: StateFlow<BluetoothStateSnapshot> = _stateFlow.asStateFlow()

    @Volatile
    private var receiverRegistered = false

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val extraState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                _stateFlow.value = buildSnapshotFromRawState(extraState)
            }
        }
    }

    fun startObserving() {
        if (!receiverRegistered) {
            val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
            ContextCompat.registerReceiver(
                context,
                stateReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }
        refresh()
    }

    fun stopObserving() {
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(stateReceiver) }
            receiverRegistered = false
        }
    }

    fun refresh(): BluetoothStateSnapshot {
        val snapshot = readCurrentSnapshot()
        _stateFlow.value = snapshot
        return snapshot
    }

    fun getCurrentSnapshot(): BluetoothStateSnapshot = refresh()

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasLegacyBluetoothAdminPermission(): Boolean {
        return if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_ADMIN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Waits up to [timeoutMillis] for the OS Bluetooth state to settle at OFF.
     * Never returns true unless Bluetooth is verified disabled.
     */
    suspend fun awaitBluetoothOff(
        timeoutMillis: Long = 4_500L,
        pollIntervalMillis: Long = 150L
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() <= deadline) {
            val snapshot = refresh()
            if (snapshot.isDefinitelyOff) {
                return true
            }
            delay(pollIntervalMillis)
        }
        return refresh().isDefinitelyOff
    }

    private fun readCurrentSnapshot(): BluetoothStateSnapshot {
        val adapter = bluetoothAdapter
            ?: return BluetoothStateSnapshot(
                state = BluetoothHardwareState.UNAVAILABLE,
                adapterSupported = false,
                hasBluetoothConnectPermission = hasBluetoothConnectPermission(),
                rawStateCode = BluetoothAdapter.ERROR,
                statusMessage = "Bluetooth hardware adapter is unavailable on this device."
            )

        val hasPermission = hasBluetoothConnectPermission()
        val adapterState = try {
            adapter.state
        } catch (_: SecurityException) {
            BluetoothAdapter.ERROR
        }

        if (adapterState != BluetoothAdapter.ERROR) {
            return buildSnapshotFromRawState(adapterState, hasPermission)
        }

        // Read-only fallback via Settings.Global when BLUETOOTH_CONNECT is missing or blocked
        val globalSetting = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON, -1)
        }.getOrDefault(-1)

        return when {
            !hasPermission -> {
                val inferredState = when (globalSetting) {
                    0 -> BluetoothHardwareState.OFF
                    1 -> BluetoothHardwareState.ON
                    else -> BluetoothHardwareState.PERMISSION_REQUIRED
                }
                BluetoothStateSnapshot(
                    state = inferredState,
                    adapterSupported = true,
                    hasBluetoothConnectPermission = false,
                    rawStateCode = globalSetting,
                    statusMessage = "Grant Nearby Devices permission for full Bluetooth monitoring."
                )
            }

            globalSetting == 0 -> BluetoothStateSnapshot(
                state = BluetoothHardwareState.OFF,
                adapterSupported = true,
                hasBluetoothConnectPermission = true,
                rawStateCode = BluetoothAdapter.STATE_OFF,
                statusMessage = "Bluetooth is off."
            )

            globalSetting == 1 -> BluetoothStateSnapshot(
                state = BluetoothHardwareState.ON,
                adapterSupported = true,
                hasBluetoothConnectPermission = true,
                rawStateCode = BluetoothAdapter.STATE_ON,
                statusMessage = "Bluetooth is on."
            )

            else -> BluetoothStateSnapshot(
                state = BluetoothHardwareState.UNKNOWN,
                adapterSupported = true,
                hasBluetoothConnectPermission = true,
                rawStateCode = BluetoothAdapter.ERROR,
                statusMessage = "Unable to read Bluetooth state."
            )
        }
    }

    private fun buildSnapshotFromRawState(
        rawState: Int,
        hasPermission: Boolean = hasBluetoothConnectPermission()
    ): BluetoothStateSnapshot {
        val adapterPresent = bluetoothAdapter != null
        val hwState = when (rawState) {
            BluetoothAdapter.STATE_ON -> BluetoothHardwareState.ON
            BluetoothAdapter.STATE_OFF -> BluetoothHardwareState.OFF
            BluetoothAdapter.STATE_TURNING_ON -> BluetoothHardwareState.TURNING_ON
            BluetoothAdapter.STATE_TURNING_OFF -> BluetoothHardwareState.TURNING_OFF
            else -> if (hasPermission) BluetoothHardwareState.UNKNOWN else BluetoothHardwareState.PERMISSION_REQUIRED
        }
        val msg = when (hwState) {
            BluetoothHardwareState.ON -> "Bluetooth is active."
            BluetoothHardwareState.OFF -> "Bluetooth is turned off."
            BluetoothHardwareState.TURNING_ON -> "Bluetooth is turning on…"
            BluetoothHardwareState.TURNING_OFF -> "Bluetooth is turning off…"
            BluetoothHardwareState.PERMISSION_REQUIRED -> "Nearby Devices permission required."
            BluetoothHardwareState.UNAVAILABLE -> "No Bluetooth adapter detected."
            BluetoothHardwareState.UNKNOWN -> "Bluetooth state unavailable."
        }
        return BluetoothStateSnapshot(
            state = hwState,
            adapterSupported = adapterPresent,
            hasBluetoothConnectPermission = hasPermission,
            rawStateCode = rawState,
            statusMessage = msg
        )
    }
}
