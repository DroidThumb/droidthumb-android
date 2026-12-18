@file:Suppress("FunctionNaming", "LongMethod", "LongParameterList")

package uk.co.drhconsulting.droidthumb.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import uk.co.drhconsulting.droidthumb.ui.navigation.SettingsRoute
import uk.co.drhconsulting.droidthumb.ui.screens.settings.PermissionsSettingsScreen
import uk.co.drhconsulting.droidthumb.ui.screens.settings.SettingsIndexScreen
import uk.co.drhconsulting.droidthumb.ui.viewmodels.MainViewModel

@Composable
fun SettingsScreen(
    onRequestNotificationPermission: () -> Unit,
    pendingRoute: String? = null,
    onPendingRouteConsumed: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            navController.navigate(pendingRoute) {
                launchSingleTop = true
            }
            onPendingRouteConsumed()
        }
    }

    NavHost(
        navController = navController,
        startDestination = SettingsRoute.Index.route,
        modifier = modifier,
    ) {
        composable(SettingsRoute.Index.route) {
            SettingsIndexScreen(onNavigate = { navController.navigate(it) })
        }
        composable(SettingsRoute.Permissions.route) {
            PermissionsSettingsScreen(
                onBack = { navController.popBackStack() },
                onRequestNotificationPermission = onRequestNotificationPermission,
                viewModel = viewModel,
            )
        }
    }
}
