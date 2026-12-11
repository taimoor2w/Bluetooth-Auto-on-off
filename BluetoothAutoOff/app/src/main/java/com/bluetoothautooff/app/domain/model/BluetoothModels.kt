package com.bluetoothautooff.app.domain.model

enum class BluetoothHardwareState(val label: String) {
    ON("Enabled"),
    OFF("Disabled"),
    TURNING_ON("Turning On"),
    TURNING_OFF("Turning Off"),
    UNAVAILABLE("No Bluetooth Adapter"),
    PERMISSION_REQUIRED("Permission Needed"),
    UNKNOWN("Unknown")
}

data class BluetoothStateSnapshot(
    val state: BluetoothHardwareState,
    val adapterSupported: Boolean,
    val hasBluetoothConnectPermission: Boolean,
    val rawStateCode: Int,
    val statusMessage: String
) {
    val isEnabled: Boolean
        get() = state == BluetoothHardwareState.ON || state == BluetoothHardwareState.TURNING_ON

    val isDefinitelyOff: Boolean
        get() = state == BluetoothHardwareState.OFF
}
