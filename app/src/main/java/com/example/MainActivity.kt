package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.AquaPulseViewModel
import com.example.ui.components.AddScheduleSheet
import com.example.ui.components.AddTankModalSheet
import com.example.ui.components.AquaPulseBottomNavBar
import com.example.ui.components.AquaPulseRoutes
import com.example.ui.components.AquaPulseTopBar
import com.example.ui.components.CutoffConfigSheet
import com.example.ui.components.Esp32ConnectionSheet
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.SchedulesScreen
import com.example.ui.screens.TankControlScreen
import com.example.ui.theme.AquaPulseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AquaPulseTheme {
                AquaPulseApp()
            }
        }
    }
}

@Composable
fun AquaPulseApp(viewModel: AquaPulseViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AquaPulseRoutes.ROUTE_TANKS

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            AquaPulseTopBar(
                esp32 = uiState.esp32,
                onEsp32Click = { viewModel.setEsp32SheetOpen(true) },
                onAddTankClick = { viewModel.setAddTankSheetOpen(true) }
            )
        },
        bottomBar = {
            AquaPulseBottomNavBar(
                currentRoute = currentRoute,
                onNavigate = { route ->
                    if (route != currentRoute) {
                        navController.navigate(route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AquaPulseRoutes.ROUTE_TANKS,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable(AquaPulseRoutes.ROUTE_TANKS) {
                TankControlScreen(
                    uiState = uiState,
                    onSelectTank = viewModel::selectTank,
                    onToggleMotor = viewModel::toggleMotor,
                    onSelectMode = viewModel::setMotorMode,
                    onToggleAutoCutoff = viewModel::toggleAutoCutoff,
                    onOpenCutoffConfig = { viewModel.setCutoffConfigSheetOpen(true) },
                    onToggleSchedule = viewModel::toggleSchedule,
                    onOpenEsp32Config = { viewModel.setEsp32SheetOpen(true) },
                    onSyncEsp32Now = viewModel::syncEsp32Now,
                    onDismissFeedback = viewModel::dismissCommandFeedback
                )
            }
            composable(AquaPulseRoutes.ROUTE_ANALYTICS) {
                AnalyticsScreen(
                    uiState = uiState,
                    onSelectPeriod = viewModel::selectAnalyticsPeriod
                )
            }
            composable(AquaPulseRoutes.ROUTE_SCHEDULES) {
                SchedulesScreen(
                    uiState = uiState,
                    onToggleSchedule = viewModel::toggleSchedule,
                    onDeleteSchedule = viewModel::deleteSchedule,
                    onOpenAddSchedule = { viewModel.setAddScheduleSheetOpen(true) },
                    onToggleTankCutoff = { tank, enabled ->
                        viewModel.selectTank(tank.id)
                        viewModel.toggleAutoCutoff(enabled)
                    },
                    onEditTankCutoff = { tank ->
                        viewModel.selectTank(tank.id)
                        viewModel.setCutoffConfigSheetOpen(true)
                    }
                )
            }
            composable(AquaPulseRoutes.ROUTE_ACTIVITY) {
                ActivityScreen(
                    uiState = uiState,
                    onSelectCategory = viewModel::selectActivityCategory,
                    onOpenEsp32Config = { viewModel.setEsp32SheetOpen(true) }
                )
            }
        }
    }

    if (uiState.isEsp32SheetOpen) {
        Esp32ConnectionSheet(
            esp32 = uiState.esp32,
            onValidateUrl = viewModel::validateEsp32Url,
            onConnect = viewModel::connectToEsp32,
            onSyncNow = viewModel::syncEsp32Now,
            onDisconnect = viewModel::disconnectEsp32,
            onDismiss = { viewModel.setEsp32SheetOpen(false) }
        )
    }

    if (uiState.isAddTankSheetOpen) {
        AddTankModalSheet(
            onDismiss = { viewModel.setAddTankSheetOpen(false) },
            onSaveTank = viewModel::addTank
        )
    }

    val activeTank = uiState.activeTank
    if (uiState.isCutoffConfigSheetOpen && activeTank != null) {
        CutoffConfigSheet(
            tank = activeTank,
            onDismiss = { viewModel.setCutoffConfigSheetOpen(false) },
            onSave = { low, high, dryRun ->
                viewModel.updateCutoffThresholds(activeTank.id, low, high, dryRun)
            }
        )
    }

    if (uiState.isAddScheduleSheetOpen) {
        AddScheduleSheet(
            tanks = uiState.tanks,
            defaultTank = activeTank,
            onDismiss = { viewModel.setAddScheduleSheetOpen(false) },
            onSaveSchedule = viewModel::addSchedule
        )
    }
}
