package com.bluetoothautooff.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothautooff.app.domain.util.DeviceCompatInfo
import com.bluetoothautooff.app.shizuku.ShizukuConnectionState
import com.bluetoothautooff.app.ui.theme.SuccessGreen
import com.bluetoothautooff.app.ui.theme.WarningAmber
import com.bluetoothautooff.app.ui.util.PermissionActions
import com.bluetoothautooff.app.ui.viewmodel.ExecutionAndShizukuViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuScreen(
    viewModel: ExecutionAndShizukuViewModel,
    onNavigateBack: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val adbCommand = "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shizuku & Permissions") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshAll() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Shizuku Live Connection Card
                val shizuku = uiState.shizukuStatus
                val statusColor = when (shizuku.connectionState) {
                    ShizukuConnectionState.READY -> MaterialTheme.colorScheme.primaryContainer
                    ShizukuConnectionState.PERMISSION_REQUIRED -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.errorContainer
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = statusColor),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = when (shizuku.connectionState) {
                                    ShizukuConnectionState.READY -> Icons.Rounded.CheckCircle
                                    ShizukuConnectionState.PERMISSION_REQUIRED -> Icons.Rounded.Warning
                                    else -> Icons.Rounded.Error
                                },
                                contentDescription = null
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Shizuku: ${shizuku.connectionState.label}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = shizuku.privilegeDescription,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        StatusCheckLine("Shizuku App Installed", shizuku.isInstalled)
                        StatusCheckLine("Binder Service Running", shizuku.isRunning)
                        StatusCheckLine("Bluetooth Auto-Off Authorized", shizuku.isPermissionGranted)
                        StatusCheckLine("UserService Bound", shizuku.isServiceBound)

                        shizuku.lastError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        uiState.shizukuTestFeedback?.let { feedback ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = feedback,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (shizuku.connectionState) {
                                ShizukuConnectionState.NOT_INSTALLED -> {
                                    Button(
                                        onClick = { PermissionActions.openShizukuOrDownload(context) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Install Shizuku")
                                    }
                                }

                                ShizukuConnectionState.NOT_RUNNING -> {
                                    Button(
                                        onClick = { PermissionActions.openShizukuOrDownload(context) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open Shizuku")
                                    }
                                }

                                ShizukuConnectionState.PERMISSION_REQUIRED -> {
                                    Button(
                                        onClick = { viewModel.requestShizukuPermission() },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Authorize App")
                                    }
                                }

                                ShizukuConnectionState.READY -> {
                                    Button(
                                        onClick = { viewModel.testShizukuServiceConnection() },
                                        enabled = !uiState.isTesting,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(if (uiState.isTesting) "Testing…" else "Test UserService")
                                    }
                                }

                                ShizukuConnectionState.PRE_V11_UNSUPPORTED -> {
                                    Button(
                                        onClick = { PermissionActions.openShizukuOrDownload(context) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Update Shizuku")
                                    }
                                }
                            }

                            OutlinedButton(onClick = { PermissionActions.openShizukuOrDownload(context) }) {
                                Text("Shizuku App")
                            }
                        }
                    }
                }

                // Android Runtime & System Permissions
                Card(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Android Permissions & Background Reliability",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        PermissionRow(
                            title = "Nearby Devices (BLUETOOTH_CONNECT)",
                            subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                "Required on Android 12+ to monitor and verify Bluetooth state."
                            } else {
                                "Automatically granted on Android 11 and earlier."
                            },
                            granted = uiState.systemHealth.hasBluetoothConnectPermission,
                            onAction = onRequestBluetoothPermission
                        )

                        HorizontalDivider()

                        PermissionRow(
                            title = "Notifications (POST_NOTIFICATIONS)",
                            subtitle = "Shows countdown timer and alerts if automatic disable fails.",
                            granted = uiState.systemHealth.hasNotificationPermission,
                            onAction = onRequestNotificationPermission
                        )

                        HorizontalDivider()

                        PermissionRow(
                            title = "Alarms & Reminders (Exact Alarms)",
                            subtitle = "Ensures timers and schedules wake the device precisely during Doze.",
                            granted = uiState.systemHealth.canScheduleExactAlarms,
                            onAction = { PermissionActions.openExactAlarmSettings(context) }
                        )

                        HorizontalDivider()

                        PermissionRow(
                            title = "Unrestricted Battery Usage",
                            subtitle = "Prevents OEM battery savers from killing alarm restoration.",
                            granted = uiState.systemHealth.isIgnoringBatteryOptimizations,
                            onAction = { PermissionActions.openBatteryOptimizationRequest(context) }
                        )
                    }
                }

                // Activation Instructions: Wireless Debugging + ADB
                Card(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null)
                            Text(
                                text = "How to Start Shizuku",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = "Option 1 — Wireless Debugging (Android 11+, No PC)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "1. Open Settings -> About Phone and tap Build Number 7 times to enable Developer Options.\n" +
                                "2. Open Developer Options and turn on Wireless Debugging.\n" +
                                "3. Open Shizuku -> Start via Wireless debugging -> Pairing.\n" +
                                "4. Tap 'Pair device with pairing code' in Wireless Debugging and enter the 6-digit code in the Shizuku notification.\n" +
                                "5. Return to Shizuku and tap Start.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        FilledTonalButton(
                            onClick = { PermissionActions.openDeveloperOptions(context) }
                        ) {
                            Text("Open Developer Options")
                        }

                        HorizontalDivider()

                        Text(
                            text = "Option 2 — ADB from Computer (Android 8–16)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Enable USB Debugging, connect your phone to a computer with ADB installed, and run:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = adbCommand,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Shizuku ADB Command", adbCommand))
                                        scope.launch { snackbarHostState.showSnackbar("ADB command copied") }
                                    }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy command")
                                }
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = "Device-Specific Tips (${DeviceCompatInfo.currentDeviceSummary()})",
                            style = MaterialTheme.typography.labelLarge
                        )
                        DeviceCompatInfo.oemReliabilityAdvice().forEach { tip ->
                            Text(
                                text = "• $tip",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun StatusCheckLine(label: String, passed: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (passed) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
            contentDescription = null,
            tint = if (passed) SuccessGreen else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(vertical = 2.dp)
        )
        Text(
            text = "$label: ${if (passed) "Yes" else "No"}",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (granted) SuccessGreen else WarningAmber
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!granted) {
            FilledTonalButton(onClick = onAction) {
                Text("Grant")
            }
        } else {
            Text(
                text = "Granted",
                style = MaterialTheme.typography.labelLarge,
                color = SuccessGreen
            )
        }
    }
}
