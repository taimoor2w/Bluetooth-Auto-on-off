# Testing & Device Compatibility Guide

This document defines the verification procedures, OS/OEM compatibility behavior, and known platform limitations for **Bluetooth Auto-Off**.

---

## 1. Automated Unit Tests

Run all JVM unit tests via Gradle:

```bash
./gradlew testDebugUnitTest
```

Covered modules:
- `ExecutionProviderSelectorTest`: Verifies OS-aware provider selection (`API < 33` vs `API >= 33`), automatic fallback, strict opt-out fallback behavior, already-disabled short-circuiting, and enforcement of post-execution verification (never falsely reporting success).
- `ScheduleTimeCalculatorTest`: Verifies one-shot clock calculation (same-day vs next-day rollover), recurring weekly day-of-week resolution, and disabled schedule handling.
- `TimerManagerTest`: Verifies persisted start/pause/resume/cancel lifecycle, exact alarm updates, and reboot recovery for expired timers (`MISSED` vs `BOOT_RECOVERY`).
- `BluetoothErrorMapperTest`: Verifies diagnosis of Android 13+ restrictions, foreground-user checks, Xiaomi MIUI/HyperOS denials, Oppo/Realme permission monitoring blocks, and dead Shizuku binder errors.

---

## 2. Manual & Device Test Matrix

### A. Android Version Matrix

| Android Version | API Level | Native API (`BluetoothAdapter.disable()`) | Shizuku (`UID 2000` Shell) | Shizuku (`UID 0`) / Root (`su`) |
|---|---|---|---|---|
| Android 8.0 – 11 | 26 – 30 | Supported (`BLUETOOTH_ADMIN`) | Supported (`svc bluetooth disable` / binder) | Supported |
| Android 12 / 12L | 31 – 32 | Supported (`BLUETOOTH_CONNECT` runtime) | Supported (`cmd bluetooth_manager` / `svc` / binder) | Supported |
| Android 13 | 33 | **Blocked by OS** for third-party apps (`disable()` returns `false`) | Supported on most AOSP/Pixel builds; OEM restrictions vary | Supported |
| Android 14 – 16 | 34 – 36 | **Blocked by OS** (`disable()` returns `false`) | Works on builds permitting shell `cmd bluetooth_manager disable`; blocked on builds enforcing `checkIfCallerIsForegroundUser` for UID 2000 | Supported (`uid=0`) |

### B. Manufacturer Compatibility & Required Settings

| Manufacturer / ROM | Known Behavior & Required User Configuration |
|---|---|
| **Google Pixel (AOSP)** | Clean `AlarmManager` and `Shizuku` behavior. Ensure **Alarms & reminders** (`SCHEDULE_EXACT_ALARM`) and **Unrestricted** battery usage are granted on Android 14+. |
| **Samsung (One UI 5 / 6 / 7+)** | One UI aggressively puts background apps to sleep. Add **Bluetooth Auto-Off** to **Device Care -> Battery -> Background usage limits -> Never sleeping apps**. On Android 13+, Native API is blocked; use Shizuku or Root. |
| **Xiaomi / Redmi / POCO (MIUI / HyperOS)** | 1. Enable **Autostart** in App Info.<br>2. Set Battery Saver to **No restrictions**.<br>3. For Shizuku ADB control, enable **USB debugging (Security settings)** in Developer Options; otherwise `SecurityException` blocks UID 2000 shell Bluetooth control. |
| **Oppo / Realme / OnePlus (ColorOS / Realme UI / OxygenOS)** | 1. Allow **Background activity** and disable **Auto freeze / Pause app activity if unused**.<br>2. For Shizuku ADB control, enable **Disable permission monitoring** at the bottom of Developer Options if shell commands are rejected. |

---

## 3. Manual End-to-End Verification Checklist

1. **Countdown Timer & Process Death**
   - Enable Bluetooth.
   - Start a 5-minute (or 1-minute Custom) timer.
   - Verify countdown updates live and persistent notification displays remaining time.
   - Force-close/swipe the app away from Recents.
   - Reopen app: verify countdown resumes accurately from persisted `targetEndEpochMillis`.
   - Wait until expiration (screen locked / Doze idle): verify Bluetooth actually disables and `Logs` shows `Disabled & Verified`.

2. **Pause, Resume, Cancel & Reset**
   - Start a timer, tap **Pause**, verify countdown freezes and AlarmManager alarm is cancelled.
   - Tap **Resume**, verify new `targetEndEpochMillis` schedules cleanly.
   - Tap **Reset** while running, verify timer restarts to full selected duration.
   - Tap **Cancel**, verify timer stops and returns to `IDLE`.

3. **Exact & Recurring Schedules + Reboot**
   - Create an exact-time one-shot schedule 2 minutes ahead; lock phone; verify execution at clock time.
   - Create a recurring schedule; verify after execution it remains enabled and schedules the next matching day.
   - Start a 10-minute timer and create a schedule, then **reboot** the device. Verify `BootReceiver` restores the timer and upcoming schedule (check `Logs` if a timer expired while powered off).

4. **Shizuku Disconnection & Error Handling**
   - Stop Shizuku from the Shizuku Manager app and run **Test Off Now** -> verify meaningful error (`Shizuku Not Running`) and no false success.
   - Revoke Shizuku authorization -> verify `Permission Denied` message and `Authorize App` prompt.
   - On Android 13+, set preference to **Prefer Native Android API** with **Automatic Fallback** OFF -> verify explicit `Unsupported Android Version` error (never silently claiming success).

5. **Rooted vs Non-Rooted Devices**
   - On non-rooted devices, keep **Allow Root Support** disabled -> verify no `su` prompts appear and `Root Unavailable` is reported cleanly in diagnostics.
   - On rooted devices (Magisk / KernelSU / APatch), enable **Allow Root Support**, run **Test Root Authorization**, grant root, and verify Bluetooth deactivation via `su`.

---

## 4. Restrictions That Cannot Be Overcome Without System-Level Privileges

1. **Android 13+ Native API Restriction**: Starting with Android 13 (API 33), `BluetoothAdapter.disable()` always returns `false` for standard third-party apps regardless of `BLUETOOTH_CONNECT`. Only system-privileged apps, Device Owners/Profile Owners, Shizuku (when permitted by the ROM), or Root (`uid=0`) can toggle Bluetooth without user interaction.
2. **Android 14–16 Mainline / Foreground User Enforcement**: Certain newer Android builds and OEM ROMs enforce `checkIfCallerIsForegroundUser()` or signature-level permissions inside `BluetoothManagerService`, rejecting even shell `UID 2000` calls from Shizuku when the screen is off or in background. On such builds, only **Root (`uid=0`)** (including Shizuku started via Root) or a system-signed app can bypass the block; otherwise the app alerts the user with a one-tap **Bluetooth Settings** notification action.
3. **Device Powered Completely Off**: Neither `AlarmManager` nor `BootReceiver` can wake a powered-off phone. If a timer/schedule passes while powered off, `BootReceiver` either logs `MISSED` or executes on boot if **Execute Missed Tasks After Reboot** is enabled.
4. **Shizuku Persistence Across Reboot**: ADB-started Shizuku (`UID 2000`) stops upon device reboot and must be reactivated via Wireless Debugging or ADB (unless started automatically via Root on a rooted device).
