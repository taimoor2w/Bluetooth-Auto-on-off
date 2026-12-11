package com.bluetoothautooff.app.domain.util

import com.bluetoothautooff.app.domain.model.ErrorCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothErrorMapperTest {

    @Test
    fun `maps foreground user check block to OEM_RESTRICTION`() {
        val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(
            rawOutput = "SecurityException: checkIfCallerIsForegroundUser failed",
            sdkInt = 35,
            manufacturer = "Google"
        )
        assertEquals(ErrorCategory.OEM_RESTRICTION, mapped.category)
        assertTrue(mapped.actionableHint.contains("Root"))
    }

    @Test
    fun `maps xiaomi permission denial with developer options hint`() {
        val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(
            rawOutput = "java.lang.SecurityException: Permission Denial",
            sdkInt = 34,
            manufacturer = "Xiaomi"
        )
        assertEquals(ErrorCategory.OEM_RESTRICTION, mapped.category)
        assertTrue(mapped.actionableHint.contains("USB debugging (Security settings)"))
    }

    @Test
    fun `maps oppo permission denial with permission monitoring hint`() {
        val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(
            rawOutput = "Permission Denial: not allowed to modify bluetooth",
            sdkInt = 34,
            manufacturer = "Realme"
        )
        assertEquals(ErrorCategory.OEM_RESTRICTION, mapped.category)
        assertTrue(mapped.actionableHint.contains("Disable permission monitoring"))
    }

    @Test
    fun `maps dead binder to SHIZUKU_NOT_RUNNING`() {
        val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(
            rawOutput = "DeadObjectException: binder died",
            sdkInt = 33,
            manufacturer = "Samsung"
        )
        assertEquals(ErrorCategory.SHIZUKU_NOT_RUNNING, mapped.category)
    }
}
