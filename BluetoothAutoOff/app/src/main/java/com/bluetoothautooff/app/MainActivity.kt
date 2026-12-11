package com.bluetoothautooff.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bluetoothautooff.app.ui.navigation.AppRoute
import com.bluetoothautooff.app.ui.navigation.topLevelDestinations
import com.bluetoothautooff.app.ui.screens.ExecutionPreferencesScreen
import com.bluetoothautooff.app.ui.screens.HistoryScreen
import com.bluetoothautooff.app.ui.screens.SchedulesScreen
import com.bluetoothautooff.app.ui.screens.SettingsScreen
import com.bluetoothautooff.app.ui.screens.ShizukuScreen
import com.bluetoothautooff.app.ui.screens.TimerScreen
import com.bluetoothautooff.app.ui.theme.BluetoothAutoOffTheme
import com.bluetoothautooff.app.ui.util.PermissionActions
import com.bluetoothautooff.app.ui.viewmodel.AppViewModelFactory
import com.bluetoothautooff.app.ui.viewmodel.ExecutionAndShizukuViewModel
import com.bluetoothautooff.app.ui.viewmodel.HistoryViewModel
import com.bluetoothautooff.app.ui.viewmodel.SchedulesViewModel
import com.bluetoothautooff.app.ui.viewmodel.SettingsViewModel
import com.bluetoothautooff.app.ui.viewmodel.TimerViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = applicationContext as BluetoothAutoOffApp
        val factory = AppViewModelFactory(this, app.container)

        setContent {
            val settingsViewModel: SettingsViewModel = viewModel(factory = factory)
            val appSettings by settingsViewModel.settings.collectAsStateWithLifecycle()

            BluetoothAutoOffTheme(
                themeMode = appSettings.themeMode,
                dynamicColor = appSettings.dynamicColor
            ) {
                BluetoothAutoOffRoot(factory = factory, settingsViewModel = settingsViewModel)
            }
        }
    }
}

@Composable
private fun BluetoothAutoOffRoot(
    factory: AppViewModelFactory,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val navController = rememberNavController()

    val timerViewModel: TimerViewModel = viewModel(factory = factory)
    val schedulesViewModel: SchedulesViewModel = viewModel(factory = factory)
    val executionViewModel: ExecutionAndShizukuViewModel = viewModel(factory = factory)
    val historyViewModel: HistoryViewModel = viewModel(factory = factory)

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        timerViewModel.refreshEnvironmentStatus()
        executionViewModel.refreshAll()
        settingsViewModel.refreshHealth()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        timerViewModel.refreshEnvironmentStatus()
        executionViewModel.refreshAll()
        settingsViewModel.refreshHealth()
    }

    val requestBluetoothPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            PermissionActions.openAppDetails(context)
        }
    }

    val requestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            PermissionActions.openAppDetails(context)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        timerViewModel.refreshEnvironmentStatus()
        schedulesViewModel.refreshAlarmPermission()
        executionViewModel.refreshAll()
        settingsViewModel.refreshHealth()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val topLevelRoutes = topLevelDestinations.map { it.route.route }.toSet()
    val showTopLevelChrome = currentDestination?.route in topLevelRoutes

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showTopLevelChrome && !useNavigationRail) {
                    NavigationBar {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.route == dest.route.route
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(dest.route.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
            ) {
                if (showTopLevelChrome && useNavigationRail) {
                    NavigationRail {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.route == dest.route.route
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTopLevel(dest.route.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoute.Timer.route
                    ) {
                        composable(AppRoute.Timer.route) {
                            TimerScreen(
                                viewModel = timerViewModel,
                                onNavigateToSchedules = { navigateToTopLevel(AppRoute.Schedules.route) },
                                onNavigateToExecutionPrefs = { navController.navigate(AppRoute.ExecutionPreferences.route) },
                                onNavigateToShizuku = { navController.navigate(AppRoute.Shizuku.route) },
                                onRequestBluetoothPermission = requestBluetoothPermission,
                                onRequestExactAlarmPermission = {
                                    PermissionActions.openExactAlarmSettings(context)
                                }
                            )
                        }

                        composable(AppRoute.Schedules.route) {
                            SchedulesScreen(
                                viewModel = schedulesViewModel,
                                onRequestExactAlarmPermission = {
                                    PermissionActions.openExactAlarmSettings(context)
                                }
                            )
                        }

                        composable(AppRoute.History.route) {
                            HistoryScreen(viewModel = historyViewModel)
                        }

                        composable(AppRoute.Settings.route) {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onNavigateToShizuku = { navController.navigate(AppRoute.Shizuku.route) },
                                onNavigateToExecutionPrefs = { navController.navigate(AppRoute.ExecutionPreferences.route) }
                            )
                        }

                        composable(AppRoute.Shizuku.route) {
                            ShizukuScreen(
                                viewModel = executionViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onRequestBluetoothPermission = requestBluetoothPermission,
                                onRequestNotificationPermission = requestNotificationPermission
                            )
                        }

                        composable(AppRoute.ExecutionPreferences.route) {
                            ExecutionPreferencesScreen(
                                viewModel = executionViewModel,
                                onNavigateBack = { navController.popBackStack() },
                                onNavigateToShizuku = { navController.navigate(AppRoute.Shizuku.route) }
                            )
                        }
                    }
                }
            }
        }
    }
}
