package com.bluetoothautooff.app.shizuku;

interface IBluetoothControlService {
    void destroy();
    String disableBluetooth();
    int getBluetoothEnabledState();
    int getProcessUid();
}
