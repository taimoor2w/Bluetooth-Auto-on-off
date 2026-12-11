package com.bluetoothautooff.app

import android.app.Application
import com.bluetoothautooff.app.di.AppContainer

class BluetoothAutoOffApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationManager.ensureChannels()
        container.shizukuManager.initialize()
        container.bluetoothStateManager.startObserving()
    }
}
