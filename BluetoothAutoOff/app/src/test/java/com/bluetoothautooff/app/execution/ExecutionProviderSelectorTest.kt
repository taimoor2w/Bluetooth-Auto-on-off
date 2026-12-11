package com.bluetoothautooff.app.execution

import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.BluetoothHardwareState
import com.bluetoothautooff.app.domain.model.BluetoothStateSnapshot
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.ExecutionPreferenceMode
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.test.FakeExecutionHistoryRepository
import com.bluetoothautooff.app.test.FakeSettingsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionProviderSelectorTest {

    private fun enabledBluetoothState() = BluetoothStateSnapshot(
        state = BluetoothHardwareState.ON,
        adapterSupported = true,
        hasBluetoothConnectPermission = true,
        rawStateCode = 12,
        statusMessage = "Bluetooth is active."
    )

    private fun disabledBluetoothState() = BluetoothStateSnapshot(
        state = BluetoothHardwareState.OFF,
        adapterSupported = true,
        hasBluetoothConnectPermission = true,
        rawStateCode = 10,
        statusMessage = "Bluetooth is turned off."
    )

    private fun mockProvider(
        method: ExecutionMethod,
        availability: ProviderAvailability,
        result: ExecutionAttemptResult? = null
    ): BluetoothExecutionProvider {
        val provider = mockk<BluetoothExecutionProvider>()
        every { provider.method } returns method
        every { provider.displayName } returns method.displayName
        coEvery { provider.checkAvailability() } returns availability
        if (result != null) {
            coEvery { provider.disableBluetooth() } returns result
        }
        return provider
    }

    @Test
    fun `already disabled bluetooth short-circuits without invoking providers`() = runTest {
        val btManager = mockk<BluetoothStateManager>()
        every { btManager.getCurrentSnapshot() } returns disabledBluetoothState()

        val history = FakeExecutionHistoryRepository()
        val selector = ExecutionProviderSelector(
            bluetoothStateManager = btManager,
            nativeProvider = mockProvider(ExecutionMethod.NATIVE, ProviderAvailability.Available("ok")),
            shizukuProvider = mockProvider(ExecutionMethod.SHIZUKU, ProviderAvailability.Available("ok")),
            rootProvider = mockProvider(ExecutionMethod.ROOT, ProviderAvailability.Available("ok")),
            settingsRepository = FakeSettingsRepository(),
            historyRepository = history,
            sdkIntProvider = { 35 }
        )

        val outcome = selector.disableBluetooth(TriggerSource.TIMER)
        assertTrue(outcome is ExecutionOutcome.AlreadyDisabled)
        assertEquals(LogOutcomeStatus.ALREADY_DISABLED, history.entries.first().outcomeStatus)
    }

    @Test
    fun `android 12 auto mode picks native first and falls back to shizuku on failure`() = runTest {
        val btManager = mockk<BluetoothStateManager>()
        every { btManager.getCurrentSnapshot() } returns enabledBluetoothState()

        val nativeFailed = ExecutionAttemptResult(
            method = ExecutionMethod.NATIVE,
            commandDispatched = true,
            verifiedOff = false,
            errorCategory = ErrorCategory.VERIFICATION_FAILED,
            message = "Remained ON"
        )
        val shizukuOk = ExecutionAttemptResult(
            method = ExecutionMethod.SHIZUKU,
            commandDispatched = true,
            verifiedOff = true,
            message = "Disabled via Shizuku"
        )

        val history = FakeExecutionHistoryRepository()
        val selector = ExecutionProviderSelector(
            bluetoothStateManager = btManager,
            nativeProvider = mockProvider(ExecutionMethod.NATIVE, ProviderAvailability.Available("ok"), nativeFailed),
            shizukuProvider = mockProvider(ExecutionMethod.SHIZUKU, ProviderAvailability.Available("ok"), shizukuOk),
            rootProvider = mockProvider(ExecutionMethod.ROOT, ProviderAvailability.Unavailable(ErrorCategory.ROOT_NOT_AVAILABLE, "off", "")),
            settingsRepository = FakeSettingsRepository(AppSettings(preferenceMode = ExecutionPreferenceMode.AUTO)),
            historyRepository = history,
            sdkIntProvider = { 31 }
        )

        val outcome = selector.disableBluetooth(TriggerSource.MANUAL)
        assertTrue(outcome is ExecutionOutcome.Success)
        assertEquals(ExecutionMethod.SHIZUKU, (outcome as ExecutionOutcome.Success).methodUsed)
        assertEquals(2, outcome.attempts.size)
        assertEquals(LogOutcomeStatus.SUCCESS, history.entries.first().outcomeStatus)
    }

    @Test
    fun `never reports success when verification fails even if command dispatched`() = runTest {
        val btManager = mockk<BluetoothStateManager>()
        every { btManager.getCurrentSnapshot() } returns enabledBluetoothState()

        val unverifiedShizuku = ExecutionAttemptResult(
            method = ExecutionMethod.SHIZUKU,
            commandDispatched = true,
            verifiedOff = false,
            errorCategory = ErrorCategory.VERIFICATION_FAILED,
            message = "Command ran but Bluetooth remained ON"
        )

        val history = FakeExecutionHistoryRepository()
        val selector = ExecutionProviderSelector(
            bluetoothStateManager = btManager,
            nativeProvider = mockProvider(
                ExecutionMethod.NATIVE,
                ProviderAvailability.Unavailable(ErrorCategory.UNSUPPORTED_ANDROID_VERSION, "Android 13+", "Use Shizuku")
            ),
            shizukuProvider = mockProvider(ExecutionMethod.SHIZUKU, ProviderAvailability.Available("ok"), unverifiedShizuku),
            rootProvider = mockProvider(
                ExecutionMethod.ROOT,
                ProviderAvailability.Unavailable(ErrorCategory.ROOT_NOT_AVAILABLE, "disabled", "")
            ),
            settingsRepository = FakeSettingsRepository(AppSettings(preferenceMode = ExecutionPreferenceMode.AUTO, rootEnabled = false)),
            historyRepository = history,
            sdkIntProvider = { 35 }
        )

        val outcome = selector.disableBluetooth(TriggerSource.SCHEDULE, "Bedtime")
        assertTrue(outcome is ExecutionOutcome.Failure)
        assertEquals(ErrorCategory.VERIFICATION_FAILED, (outcome as ExecutionOutcome.Failure).primaryCategory)
        assertEquals(LogOutcomeStatus.FAILED, history.entries.first().outcomeStatus)
        assertEquals("Bedtime", history.entries.first().scheduleLabel)
    }

    @Test
    fun `disabling fallback prevents trying other providers when preferred fails`() = runTest {
        val btManager = mockk<BluetoothStateManager>()
        every { btManager.getCurrentSnapshot() } returns enabledBluetoothState()

        val history = FakeExecutionHistoryRepository()
        val selector = ExecutionProviderSelector(
            bluetoothStateManager = btManager,
            nativeProvider = mockProvider(
                ExecutionMethod.NATIVE,
                ProviderAvailability.Unavailable(ErrorCategory.UNSUPPORTED_ANDROID_VERSION, "Blocked", "Use Shizuku")
            ),
            shizukuProvider = mockProvider(
                ExecutionMethod.SHIZUKU,
                ProviderAvailability.Available("ok"),
                ExecutionAttemptResult(ExecutionMethod.SHIZUKU, true, true, message = "ok")
            ),
            rootProvider = mockProvider(
                ExecutionMethod.ROOT,
                ProviderAvailability.Unavailable(ErrorCategory.ROOT_NOT_AVAILABLE, "disabled", "")
            ),
            settingsRepository = FakeSettingsRepository(
                AppSettings(
                    preferenceMode = ExecutionPreferenceMode.PREFER_NATIVE,
                    allowFallback = false
                )
            ),
            historyRepository = history,
            sdkIntProvider = { 35 }
        )

        val outcome = selector.disableBluetooth(TriggerSource.MANUAL)
        assertTrue(outcome is ExecutionOutcome.Failure)
        assertEquals(1, (outcome as ExecutionOutcome.Failure).attempts.size)
        assertEquals(ExecutionMethod.NATIVE, outcome.attempts.first().method)
    }
}
