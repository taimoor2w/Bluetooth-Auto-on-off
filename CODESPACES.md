# GitHub Codespaces

This repository is ready for GitHub Codespaces. The dev container installs JDK 21, Android SDK platform 36, build-tools 36.0.0, platform-tools and Gradle 8.13.

## Open it

1. Open the repository on GitHub.
2. Select **Code**.
3. Open the **Codespaces** tab.
4. Select **Create codespace on main**.
5. Wait for the setup script to finish.

A 2-core machine uses the student quota slowly. A 4-core machine builds faster but uses core-hours twice as fast.

## Build the debug APK

```bash
cd BluetoothAutoOff
gradle assembleDebug
```

The APK is created at:

```text
BluetoothAutoOff/app/build/outputs/apk/debug/app-debug.apk
```

Download that file from the VS Code file explorer and install it on the phone for testing.

## Save quota

Stop the Codespace when the work is done. Delete old Codespaces that are no longer needed so their storage does not consume the monthly allowance.
