package com.horse.jk_bms.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.horse.jk_bms.diagnostics.Diagnostics
import com.horse.jk_bms.diagnostics.DiagnosticCode
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.horse.jk_bms.ui.screen.connection.ConnectionScreen
import com.horse.jk_bms.ui.screen.dashboard.DashboardScreen
import com.horse.jk_bms.ui.screen.cells.CellsScreen
import com.horse.jk_bms.ui.screen.settings.SettingsScreen
import com.horse.jk_bms.ui.screen.device.DeviceInfoScreen
import com.horse.jk_bms.ui.screen.faults.FaultsScreen
import com.horse.jk_bms.ui.screen.logs.LogsScreen
import com.horse.jk_bms.ui.screen.history.HistoryScreen
import com.horse.jk_bms.ui.screen.history.DiagnosticsScreen

@Composable
fun AppNavHost(
    navController: NavHostController,
) {
    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.collect { entry ->
            Diagnostics.record(DiagnosticCode.SCREEN, entry.destination.route?.uppercase())
        }
    }
    NavHost(
        navController = navController,
        startDestination = Screen.Connection.route,
    ) {
        composable(Screen.Connection.route) {
            ConnectionScreen(
                onHistory = { navController.navigate("history") },
                onConnected = {
                    navController.navigate(Screen.Dashboard.route) {
                        popUpTo(Screen.Connection.route) { inclusive = true }
                    }
                },
            )
        }

        composable(Screen.Dashboard.route) {
            DashboardScreen(
                onHistory = { navController.navigate("history") },
                onCellsClick = { navController.navigate(Screen.Cells.route) },
                onSettingsClick = { navController.navigate(Screen.Settings.route) },
                onDeviceInfoClick = { navController.navigate(Screen.DeviceInfo.route) },
                onFaultsClick = { navController.navigate(Screen.Faults.route) },
                onLogsClick = { navController.navigate(Screen.Logs.route) },
                onDisconnect = {
                    navController.navigate(Screen.Connection.route) {
                        popUpTo(0) { inclusive = true }
                    }
                },
            )
        }

        composable(Screen.Cells.route) {
            CellsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.DeviceInfo.route) {
            DeviceInfoScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.Faults.route) {
            FaultsScreen(
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.Logs.route) {
            LogsScreen(
                onBack = { navController.popBackStack() },
            )
        }
        composable("history") { HistoryScreen(onBack = { navController.popBackStack() }, onDiagnostics = { navController.navigate("diagnostics") }) }
        composable("diagnostics") { DiagnosticsScreen(onBack = { navController.popBackStack() }) }
    }
}
