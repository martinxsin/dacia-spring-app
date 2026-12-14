package cz.daciaspring.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cz.daciaspring.app.ui.accounts.AccountsScreen
import cz.daciaspring.app.ui.accounts.AccountsViewModel
import cz.daciaspring.app.ui.dashboard.DashboardScreen
import cz.daciaspring.app.ui.dashboard.DashboardViewModel
import cz.daciaspring.app.ui.diagnostics.DiagnosticsScreen
import cz.daciaspring.app.ui.schedules.ChargingSchedulesScreen
import cz.daciaspring.app.ui.schedules.ChargingSchedulesViewModel
import cz.daciaspring.app.ui.settings.SettingsScreen
import cz.daciaspring.app.ui.stats.StatsScreen
import cz.daciaspring.app.ui.theme.SpringControlTheme

class MainActivity : ComponentActivity() {

    private var pendingWidgetVin by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingWidgetVin = intent?.getStringExtra(EXTRA_VIN)

        val container = (application as SpringApp).container

        setContent {
            SpringControlTheme {
                val navController = rememberNavController()
                val dashboardViewModel: DashboardViewModel = viewModel(
                    factory = DashboardViewModel.Factory(container)
                )

                val vinFromWidget = pendingWidgetVin
                LaunchedEffect(vinFromWidget) {
                    if (!vinFromWidget.isNullOrBlank()) {
                        dashboardViewModel.selectVehicle(vinFromWidget)
                        pendingWidgetVin = null
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_DASHBOARD
                ) {
                    composable(ROUTE_DASHBOARD) {
                        DashboardScreen(
                            viewModel = dashboardViewModel,
                            onOpenAccounts = { addNow ->
                                navController.navigate("$ROUTE_ACCOUNTS?add=$addNow")
                            },
                            onOpenSchedules = { vin ->
                                navController.navigate("$ROUTE_SCHEDULES/$vin")
                            },
                            onOpenStats = { vin ->
                                navController.navigate("$ROUTE_STATS/$vin")
                            },
                            onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                            onOpenDiagnostics = { navController.navigate(ROUTE_DIAGNOSTICS) }
                        )
                    }
                    composable(
                        route = "$ROUTE_SCHEDULES/{vin}",
                        arguments = listOf(navArgument("vin") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val vin = backStackEntry.arguments?.getString("vin").orEmpty()
                        val schedulesViewModel: ChargingSchedulesViewModel = viewModel(
                            key = "schedules_$vin",
                            factory = ChargingSchedulesViewModel.Factory(container, vin)
                        )
                        ChargingSchedulesScreen(
                            viewModel = schedulesViewModel,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = "$ROUTE_STATS/{vin}",
                        arguments = listOf(navArgument("vin") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val vin = backStackEntry.arguments?.getString("vin").orEmpty()
                        StatsScreen(
                            container = container,
                            vin = vin,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = "$ROUTE_ACCOUNTS?add={add}",
                        arguments = listOf(
                            navArgument("add") {
                                type = NavType.BoolType
                                defaultValue = false
                            }
                        )
                    ) { backStackEntry ->
                        val openAdd = backStackEntry.arguments?.getBoolean("add") ?: false
                        val accountsViewModel: AccountsViewModel = viewModel(
                            factory = AccountsViewModel.Factory(container)
                        )
                        AccountsScreen(
                            viewModel = accountsViewModel,
                            onBack = { navController.popBackStack() },
                            openAddImmediately = openAdd
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            container = container,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(ROUTE_DIAGNOSTICS) {
                        DiagnosticsScreen(
                            logStore = container.diagnosticLogStore,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_VIN)?.let { pendingWidgetVin = it }
    }

    companion object {
        const val EXTRA_VIN = "extra_vin"
        private const val ROUTE_DASHBOARD = "dashboard"
        private const val ROUTE_ACCOUNTS = "accounts"
        private const val ROUTE_SCHEDULES = "schedules"
        private const val ROUTE_STATS = "stats"
        private const val ROUTE_SETTINGS = "settings"
        private const val ROUTE_DIAGNOSTICS = "diagnostics"
    }
}
