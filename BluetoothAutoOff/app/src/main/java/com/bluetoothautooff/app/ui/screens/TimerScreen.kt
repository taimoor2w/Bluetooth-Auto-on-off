package com.bluetoothautooff.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluetoothautooff.app.domain.model.BluetoothHardwareState
import com.bluetoothautooff.app.domain.model.TimerStatus
import com.bluetoothautooff.app.scheduler.TimerManager
import com.bluetoothautooff.app.ui.theme.SuccessGreen
import com.bluetoothautooff.app.ui.theme.WarningAmber
import com.bluetoothautooff.app.ui.util.Formatters
import com.bluetoothautooff.app.ui.viewmodel.TimerUiState
import com.bluetoothautooff.app.ui.viewmodel.TimerViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimerScreen(
    viewModel: TimerViewModel,
    onNavigateToSchedules: () -> Unit,
    onNavigateToExecutionPrefs: () -> Unit,
    onNavigateToShizuku: () -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onRequestExactAlarmPermission: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomDurationDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Bluetooth Auto-Off",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(onClick = onNavigateToShizuku) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = "Shizuku & Permissions"
                        )
                    }
                    IconButton(onClick = onNavigateToExecutionPrefs) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Execution Preferences"
                        )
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
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BluetoothStatusBanner(
                    uiState = state,
                    onDisableNow = { viewModel.disableBluetoothNow() },
                    onRefresh = { viewModel.refreshEnvironmentStatus() }
                )

                SetupAttentionBanner(
                    uiState = state,
                    onGrantBluetoothPermission = onRequestBluetoothPermission,
                    onGrantExactAlarmPermission = onRequestExactAlarmPermission,
                    onOpenShizukuSetup = onNavigateToShizuku
                )

                CountdownTimerCard(
                    uiState = state,
                    onStart = { viewModel.startTimer() },
                    onPause = { viewModel.pauseTimer() },
                    onResume = { viewModel.resumeTimer() },
                    onCancel = { viewModel.cancelTimer() },
                    onReset = { viewModel.resetTimer() }
                )

                DurationSelectorCard(
                    selectedMinutes = state.timerState.selectedDurationMinutes,
                    customMinutes = state.customDurationMinutes,
                    enabled = state.timerState.status == TimerStatus.IDLE,
                    onSelectMinutes = { viewModel.selectDuration(it) },
                    onOpenCustomDialog = { showCustomDurationDialog = true }
                )

                InfoSummaryRow(
                    uiState = state,
                    onOpenSchedules = onNavigateToSchedules,
                    onOpenExecutionPrefs = onNavigateToExecutionPrefs
                )

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showCustomDurationDialog) {
        CustomDurationDialog(
            initialMinutes = state.customDurationMinutes,
            onDismiss = { showCustomDurationDialog = false },
            onConfirm = { minutes ->
                showCustomDurationDialog = false
                viewModel.setCustomDurationAndSelect(minutes)
            }
        )
    }
}

@Composable
private fun BluetoothStatusBanner(
    uiState: TimerUiState,
    onDisableNow: () -> Unit,
    onRefresh: () -> Unit
) {
    val hwState = uiState.bluetoothState.state
    val isActive = hwState == BluetoothHardwareState.ON || hwState == BluetoothHardwareState.TURNING_ON

    val containerColor by animateColorAsState(
        targetValue = when (hwState) {
            BluetoothHardwareState.ON -> MaterialTheme.colorScheme.primaryContainer
            BluetoothHardwareState.OFF -> MaterialTheme.colorScheme.surfaceVariant
            BluetoothHardwareState.TURNING_ON,
            BluetoothHardwareState.TURNING_OFF -> MaterialTheme.colorScheme.secondaryContainer
            BluetoothHardwareState.PERMISSION_REQUIRED,
            BluetoothHardwareState.UNAVAILABLE,
            BluetoothHardwareState.UNKNOWN -> MaterialTheme.colorScheme.tertiaryContainer
        },
        label = "btBannerColor"
    )

    val icon = when (hwState) {
        BluetoothHardwareState.ON -> Icons.Rounded.Bluetooth
        BluetoothHardwareState.OFF -> Icons.Rounded.BluetoothDisabled
        BluetoothHardwareState.TURNING_ON,
        BluetoothHardwareState.TURNING_OFF -> Icons.Rounded.BluetoothSearching
        else -> Icons.Rounded.Warning
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bluetooth: ${hwState.label}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = uiState.bluetoothState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isActive) {
                FilledTonalButton(
                    onClick = onDisableNow,
                    enabled = !uiState.isExecutingManual,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (uiState.isExecutingManual) "Turning off…" else "Off Now")
                }
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Refresh Bluetooth state"
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupAttentionBanner(
    uiState: TimerUiState,
    onGrantBluetoothPermission: () -> Unit,
    onGrantExactAlarmPermission: () -> Unit,
    onOpenShizukuSetup: () -> Unit
) {
    val health = uiState.systemHealth
    val issue: Triple<String, String, () -> Unit>? = when {
        !health.hasBluetoothConnectPermission -> Triple(
            "Nearby Devices permission needed",
            "Grant Bluetooth access so state verification works reliably.",
            onGrantBluetoothPermission
        )
        !uiState.activeProvider.isReady -> Triple(
            "Execution method needs setup",
            uiState.activeProvider.detail,
            onOpenShizukuSetup
        )
        !health.canScheduleExactAlarms -> Triple(
            "Exact alarm permission not granted",
            "Without exact alarms, Android Doze mode may delay timer execution.",
            onGrantExactAlarmPermission
        )
        else -> null
    }

    if (issue != null) {
        val (title, body, action) = issue
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = action)
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                }
                TextButton(onClick = action) {
                    Text("Fix")
                }
            }
        }
    }
}

@Composable
private fun CountdownTimerCard(
    uiState: TimerUiState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit
) {
    val timerState = uiState.timerState
    val animatedProgress by animateFloatAsState(
        targetValue = uiState.progressFraction,
        animationSpec = tween(durationMillis = 300),
        label = "timerProgress"
    )

    val ringColor = when (timerState.status) {
        TimerStatus.RUNNING -> MaterialTheme.colorScheme.primary
        TimerStatus.PAUSED -> WarningAmber
        TimerStatus.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    ElevatedCard(
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(248.dp)
                    .semantics {
                        contentDescription = "Countdown timer ${Formatters.formatCountdown(uiState.remainingMillis)}"
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 12.dp.toPx()
                    drawArc(
                        color = trackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when (timerState.status) {
                            TimerStatus.RUNNING -> "TURNING OFF IN"
                            TimerStatus.PAUSED -> "PAUSED"
                            TimerStatus.IDLE -> "READY"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val formattedCountdown = Formatters.formatCountdown(uiState.remainingMillis)
                    val countdownStyle = if (formattedCountdown.length > 5) {
                        MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp)
                    } else {
                        MaterialTheme.typography.displayLarge
                    }
                    Text(
                        text = formattedCountdown,
                        style = countdownStyle,
                        maxLines = 1,
                        softWrap = false,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    val subLabel = when (timerState.status) {
                        TimerStatus.RUNNING -> "At ${Formatters.formatEpochClockTime(timerState.targetEndEpochMillis)}"
                        TimerStatus.PAUSED -> "Tap Resume to continue"
                        TimerStatus.IDLE -> "${Formatters.formatDurationLabel(timerState.selectedDurationMinutes)} timer"
                    }
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            AnimatedContent(
                targetState = timerState.status,
                label = "timerButtons"
            ) { status ->
                when (status) {
                    TimerStatus.IDLE -> {
                        Button(
                            onClick = onStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Start Timer", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    TimerStatus.RUNNING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onPause,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Pause, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause")
                            }

                            Button(
                                onClick = onCancel,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel")
                            }

                            FilledTonalIconButton(
                                onClick = onReset,
                                modifier = Modifier.size(50.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset Timer"
                                )
                            }
                        }
                    }

                    TimerStatus.PAUSED -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onResume,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume")
                            }

                            OutlinedButton(
                                onClick = onCancel,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel")
                            }

                            FilledTonalIconButton(
                                onClick = onReset,
                                modifier = Modifier.size(50.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = "Reset Timer"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DurationSelectorCard(
    selectedMinutes: Int,
    customMinutes: Int,
    enabled: Boolean,
    onSelectMinutes: (Int) -> Unit,
    onOpenCustomDialog: () -> Unit
) {
    val isCustomSelected = selectedMinutes !in TimerManager.PREDEFINED_DURATIONS_MINUTES

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Duration",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (!enabled) {
                    Text(
                        text = "Cancel timer to change",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimerManager.PREDEFINED_DURATIONS_MINUTES.forEach { minutes ->
                    FilterChip(
                        selected = selectedMinutes == minutes,
                        onClick = { onSelectMinutes(minutes) },
                        enabled = enabled,
                        label = { Text("${minutes} min") }
                    )
                }

                FilterChip(
                    selected = isCustomSelected,
                    onClick = onOpenCustomDialog,
                    enabled = enabled,
                    label = {
                        Text(
                            if (isCustomSelected) {
                                "Custom (${Formatters.formatDurationLabel(selectedMinutes)})"
                            } else {
                                "Custom (${Formatters.formatDurationLabel(customMinutes)})"
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun InfoSummaryRow(
    uiState: TimerUiState,
    onOpenSchedules: () -> Unit,
    onOpenExecutionPrefs: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Next Scheduled Action card
        Card(
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSchedules)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Next Scheduled Action",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val next = uiState.nextSchedule
                    if (next != null && next.nextTriggerEpochMillis != null) {
                        Text(
                            text = "${Formatters.formatEpochDateTime(next.nextTriggerEpochMillis)} • ${next.label}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = "No active schedules — tap to create",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Current Execution Method card
        Card(
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenExecutionPrefs)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = if (uiState.activeProvider.isReady) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.Warning
                    },
                    contentDescription = null,
                    tint = if (uiState.activeProvider.isReady) SuccessGreen else WarningAmber
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Current Execution Method",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = uiState.activeProvider.statusLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    if (uiState.activeProvider.detail.isNotBlank()) {
                        Text(
                            text = uiState.activeProvider.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CustomDurationDialog(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var minutes by remember { mutableIntStateOf(initialMinutes.coerceIn(1, 720)) }
    var textValue by remember { mutableStateOf(minutes.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Timer Duration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = Formatters.formatDurationLabel(minutes),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Slider(
                    value = minutes.toFloat(),
                    onValueChange = {
                        val rounded = it.roundToInt().coerceIn(1, 240)
                        minutes = rounded
                        textValue = rounded.toString()
                    },
                    valueRange = 1f..240f
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            minutes = (minutes - 5).coerceAtLeast(1)
                            textValue = minutes.toString()
                        }
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease 5 minutes")
                    }

                    OutlinedTextField(
                        value = textValue,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(3)
                            textValue = digits
                            digits.toIntOrNull()?.let { parsed ->
                                minutes = parsed.coerceIn(1, 720)
                            }
                        },
                        label = { Text("Minutes (1–720)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )

                    FilledTonalIconButton(
                        onClick = {
                            minutes = (minutes + 5).coerceAtMost(720)
                            textValue = minutes.toString()
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase 5 minutes")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(minutes.coerceIn(1, 720)) }) {
                Text("Set Duration")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
