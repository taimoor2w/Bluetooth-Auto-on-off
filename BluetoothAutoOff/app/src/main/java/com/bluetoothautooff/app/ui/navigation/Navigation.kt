package com.bluetoothautooff.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.ui.graphics.vector.ImageVector

sealed class AppRoute(val route: String) {
    data object Timer : AppRoute("timer")
    data object Schedules : AppRoute("schedules")
    data object History : AppRoute("history")
    data object Settings : AppRoute("settings")
    data object Shizuku : AppRoute("shizuku")
    data object ExecutionPreferences : AppRoute("execution_preferences")
}

data class TopLevelDestination(
    val route: AppRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

val topLevelDestinations = listOf(
    TopLevelDestination(
        route = AppRoute.Timer,
        label = "Timer",
        selectedIcon = Icons.Rounded.Timer,
        unselectedIcon = Icons.Outlined.Timer
    ),
    TopLevelDestination(
        route = AppRoute.Schedules,
        label = "Schedules",
        selectedIcon = Icons.Rounded.Schedule,
        unselectedIcon = Icons.Outlined.Schedule
    ),
    TopLevelDestination(
        route = AppRoute.History,
        label = "Logs",
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History
    ),
    TopLevelDestination(
        route = AppRoute.Settings,
        label = "Settings",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
)
