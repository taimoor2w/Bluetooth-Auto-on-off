package com.bluetoothautooff.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bluetooth_auto_off_settings"
)

val Context.timerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bluetooth_auto_off_timer"
)

val Context.schedulesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bluetooth_auto_off_schedules"
)

val Context.historyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bluetooth_auto_off_history"
)
