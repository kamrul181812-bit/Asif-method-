package com.example.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.di.AppContainer
import com.example.ui.screens.about.AboutScreen
import com.example.ui.screens.addapp.AddAppScreen
import com.example.ui.screens.addapp.AddAppViewModel
import com.example.ui.screens.backup.BackupScreen
import com.example.ui.screens.backup.BackupViewModel
import com.example.ui.screens.dashboard.DashboardScreen
import com.example.ui.screens.dashboard.DashboardViewModel
import com.example.ui.screens.installmanager.InstallManagerScreen
import com.example.ui.screens.installmanager.InstallManagerViewModel
import com.example.ui.screens.manageapps.ManageAppsScreen
import com.example.ui.screens.manageapps.ManageAppsViewModel
import com.example.ui.screens.permissions.PermissionsScreen
import com.example.ui.screens.permissions.PermissionsViewModel
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.settings.SettingsViewModel
import com.example.ui.screens.values.ValuesScreen
import com.example.ui.screens.values.ValuesViewModel

object Routes {
    const val DASHBOARD = "dashboard"
    const val ADD_APP = "add_app"
    const val MANAGE_APPS = "manage_apps"
    const val INSTALL_MANAGER = "install_manager"
    const val VALUES = "values/{packageName}"
    const val SETTINGS = "settings"
    const val PERMISSIONS = "permissions"
    const val BACKUP = "backup"
    const val ABOUT = "about"

    fun valuesRoute(packageName: String): String =
        "values/${Uri.encode(packageName)}"
}

@Composable
fun AppNavHost(
    container: AppContainer,
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = Routes.DASHBOARD
    ) {
        composable(Routes.DASHBOARD) {
            val vm: DashboardViewModel = viewModel(
                factory = DashboardViewModel.Factory(
                    repository = container.repository,
                    installQueueRepository = container.installQueueRepository,
                    sequenceEngine = container.sequenceEngine,
                    automationEngine = container.automationEngine
                )
            )
            DashboardScreen(
                viewModel = vm,
                onAddApp = { navController.navigate(Routes.ADD_APP) },
                onManageApps = { navController.navigate(Routes.MANAGE_APPS) },
                onInstallManager = { navController.navigate(Routes.INSTALL_MANAGER) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onPermissions = { navController.navigate(Routes.PERMISSIONS) },
                onBackup = { navController.navigate(Routes.BACKUP) },
                onAbout = { navController.navigate(Routes.ABOUT) }
            )
        }

        composable(Routes.INSTALL_MANAGER) {
            val vm: InstallManagerViewModel = viewModel(
                factory = InstallManagerViewModel.Factory(
                    queueRepository = container.installQueueRepository,
                    automationEngine = container.automationEngine
                )
            )
            InstallManagerScreen(
                viewModel = vm,
                iconCache = container.iconCache,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ADD_APP) {
            val vm: AddAppViewModel = viewModel(
                factory = AddAppViewModel.Factory(
                    installedAppsRepository = container.installedAppsRepository,
                    appDataRepository = container.repository
                )
            )
            AddAppScreen(
                viewModel = vm,
                iconCache = container.iconCache,
                onBack = { navController.popBackStack() },
                onAppSelected = { pkg ->
                    navController.navigate(Routes.valuesRoute(pkg))
                }
            )
        }

        composable(Routes.MANAGE_APPS) {
            val vm: ManageAppsViewModel = viewModel(
                factory = ManageAppsViewModel.Factory(container.repository)
            )
            ManageAppsScreen(
                viewModel = vm,
                iconCache = container.iconCache,
                onBack = { navController.popBackStack() },
                onAddApp = { navController.navigate(Routes.ADD_APP) },
                onOpenValues = { pkg ->
                    navController.navigate(Routes.valuesRoute(pkg))
                }
            )
        }

        composable(
            route = Routes.VALUES,
            arguments = listOf(navArgument("packageName") { type = NavType.StringType })
        ) { entry ->
            val encodedPkg = entry.arguments?.getString("packageName").orEmpty()
            val pkg = Uri.decode(encodedPkg)
            val vm: ValuesViewModel = viewModel(
                key = "values_vm_$pkg",
                factory = ValuesViewModel.Factory(
                    packageName = pkg,
                    repository = container.repository
                )
            )
            ValuesScreen(
                viewModel = vm,
                iconCache = container.iconCache,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    repository = container.repository,
                    sequenceEngine = container.sequenceEngine
                )
            )
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenPermissions = { navController.navigate(Routes.PERMISSIONS) },
                onOpenBackup = { navController.navigate(Routes.BACKUP) }
            )
        }

        composable(Routes.PERMISSIONS) {
            val vm: PermissionsViewModel = viewModel()
            PermissionsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.BACKUP) {
            val vm: BackupViewModel = viewModel(
                factory = BackupViewModel.Factory(container.repository)
            )
            BackupScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }
    }
}
