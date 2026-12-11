# Bluetooth Auto-Off

A native Android (Kotlin + Jetpack Compose + Material 3) application that automatically disables Bluetooth after a user-defined countdown or on exact/recurring schedules across Android 8.0 (API 26) through Android 16 (API 36), using Native Android APIs, Shizuku privileged execution, and optional Root (`su`) fallback.

---

## Architecture Overview

- **UI & State (`ui/`)**: Jetpack Compose + Material 3 (`TimerScreen`, `SchedulesScreen`, `ShizukuScreen`, `ExecutionPreferencesScreen`, `HistoryScreen`, `SettingsScreen`) backed by lifecycle-aware ViewModels (`TimerViewModel`, `SchedulesViewModel`, `ExecutionAndShizukuViewModel`, `HistoryViewModel`, `SettingsViewModel`) and adaptive NavigationBar / NavigationRail chrome.
- **Bluetooth Monitoring (`bluetooth/BluetoothStateManager.kt`)**: Observes `BluetoothAdapter.ACTION_STATE_CHANGED`, checks `BLUETOOTH_CONNECT` on Android 12+, falls back safely to read-only `Settings.Global.BLUETOOTH_ON` when runtime permission is pending, and verifies post-execution adapter `STATE_OFF`.
- **Modular Execution (`execution/`)**:
  - `BluetoothExecutionProvider` + `BluetoothActionExecutor`
  - `NativeBluetoothProvider`: Uses `BluetoothAdapter.disable()` on Android 8–12 (API 26–32) and explicitly detects Android 13+ (API 33+) OS blocks.
  - `ShizukuBluetoothProvider` + `ShizukuManager` + `ShizukuBluetoothUserService` + `IBluetoothControlService.aidl`: Runs a dedicated Shizuku `UserService` process (UID 2000 shell or UID 0 root) trying validated shell and `IBluetoothManager` binder strategies, then verifies state from the host.
  - `RootBluetoothProvider`: Optional `su` provider (disabled by default to avoid unexpected root manager prompts) using `cmd bluetooth_manager disable`, `svc bluetooth disable`, and verified state checks.
  - `ExecutionProviderSelector`: Selects the best authorized provider for the OS version and user preferences, falls back cleanly when allowed, never reports success without verifying `STATE_OFF`, and records every attempt in `ExecutionHistoryRepository`.
- **Scheduling & Persistence (`data/`, `scheduler/`, `receiver/`, `service/`, `notification/`)**:
  - Jetpack Preferences DataStore (`SettingsRepository`, `TimerRepository`, `ScheduleRepository`, `ExecutionHistoryRepository`)
  - `TimerManager` & `ScheduleManager` (decoupled from Bluetooth execution via `BluetoothActionExecutor`)
  - `AndroidAlarmScheduler` (`AlarmManager.setExactAndAllowWhileIdle` with graceful fallback)
  - `TimerExpirationReceiver` (`goAsync()` + WakeLock)
  - `BootReceiver` (restores active timers and schedules on `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIMEZONE_CHANGED`, `QUICKBOOT_POWERON`, and exact-alarm permission changes)
  - `CountdownForegroundService` (`specialUse`) + `NotificationManager`

---

## Build & Installation Instructions

### Prerequisites

- **Android Studio**: Ladybug / Meerkat / Narwhal or newer (supporting AGP `8.13.2` and `compileSdk = 36`)
- **JDK**: JDK 17 or JDK 21
- **Android SDK**:
  - Android SDK Platform 36 (`platforms;android-36`)
  - Android SDK Build-Tools `36.0.0`
  - Android SDK Platform-Tools (`adb`)

### Option 1: Open & Build in Android Studio (Recommended)

1. Open Android Studio -> **File -> Open** and select:
   `C:\Users\haris\.gemini\antigravity\scratch\BluetoothAutoOff`
2. Allow Android Studio to run **Gradle Sync** (it will use `gradle/wrapper/gradle-wrapper.properties` to provision Gradle `8.13` and download dependencies from Google Maven and Maven Central).
3. Connect a physical Android device (with USB Debugging enabled) or start an Android Emulator (API 26–36).
4. Click **Run ('app')** (`Shift+F10`).

### Option 2: Command-Line Build & APK Generation

If building from a terminal outside Android Studio, first generate the Gradle wrapper JAR once using a local Gradle 8.13+ installation (the repository intentionally omits binary `.jar` artifacts):

```bash
gradle wrapper --gradle-version 8.13
```

Then run unit tests and build APKs:

```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Build Release APK (minified & resource-shrunk; configure signingConfig in app/build.gradle.kts first)
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/app-release-unsigned.apk
```

### Installing the Debug APK via ADB

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Shizuku Setup (Required for Non-Rooted Android 13+)

1. Install **Shizuku** (`moe.shizuku.privileged.api`) from Google Play or GitHub Releases.
2. Start Shizuku:
   - **Wireless Debugging (Android 11+, no PC)**: Enable Developer Options -> Wireless Debugging -> Pair via Shizuku -> Start.
   - **ADB from Computer (Android 8–16)**:
     ```bash
     adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
     ```
3. Open **Bluetooth Auto-Off -> Shizuku & Permissions -> Authorize App**.

---

## Testing & Compatibility

See [docs/TESTING_AND_COMPATIBILITY.md](docs/TESTING_AND_COMPATIBILITY.md) for the complete compatibility matrix across Android 8–16, OEMs (Google Pixel, Samsung, Xiaomi, Oppo, Realme), Shizuku, and Root environments, as well as OS restrictions that require system/root privileges.
