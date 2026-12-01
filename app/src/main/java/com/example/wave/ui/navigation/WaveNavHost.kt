package com.example.wave.ui.navigation

import com.example.wave.ui.screens.tools.activeStatus
import com.example.wave.ui.screens.tools.AdminPlacesRoute
import com.example.wave.ui.screens.tools.adminToolsUnlocked
import com.example.wave.ui.screens.tools.AdminIntroScreen

import androidx.compose.runtime.LaunchedEffect

import androidx.compose.runtime.getValue

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.wave.di.AppContainer
import com.example.wave.ui.screens.detail.DetailRoute
import com.example.wave.ui.screens.disconnect.DisconnectRoute
import com.example.wave.ui.screens.home.HomeRoute
import com.example.wave.ui.screens.monitor.MonitorRoute
import com.example.wave.ui.screens.nearby.NearbyRoute
import com.example.wave.ui.screens.permission.PermissionRoute
import com.example.wave.ui.screens.qrresult.QrResultRoute
import com.example.wave.ui.screens.scanqr.ScanQrRoute
import com.example.wave.ui.screens.splash.SplashRoute
import com.example.wave.ui.screens.tools.AdminAccessRoute
import com.example.wave.ui.screens.tools.AdminScanRoute
import com.example.wave.ui.screens.tools.AdminTab
import com.example.wave.ui.screens.tools.AdminToolsRoute
import com.example.wave.ui.screens.tools.PublishRoute
import com.example.wave.ui.screens.tools.SecurityAlertsRoute
import com.example.wave.ui.screens.tools.RadarRoute
import com.example.wave.ui.screens.tools.SurveyRoute
import com.example.wave.verify.AdminCert

@Composable
fun WaveNavHost(
    nav: NavHostController,
    container: AppContainer,
    startDestination: String,
    modifier: Modifier = Modifier,
) {
    NavHost(navController = nav, startDestination = startDestination, modifier = modifier) {
        composable(Routes.SPLASH) {
            SplashRoute(
                container = container,
                onDone = { needsPermission ->
                    nav.navigate(if (needsPermission) Routes.PERMISSION else Routes.HOME) {
                        popUpTo(Routes.SPLASH) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.PERMISSION) {
            PermissionRoute(
                container = container,
                onDone = {
                    // From onboarding there's nothing to go back to: continue to Home.
                    if (nav.previousBackStackEntry != null) {
                        nav.popBackStack()
                    } else {
                        nav.navigate(Routes.HOME) { popUpTo(Routes.PERMISSION) { inclusive = true } }
                    }
                },
            )
        }
        composable(Routes.HOME) {
            HomeRoute(
                container = container,
                onOpenTab = { nav.navigateToTab(it) },
                onDisconnectNow = { nav.navigate(Routes.disconnect(it)) },
            )
        }
        composable(Routes.NEARBY) {
            NearbyRoute(
                container = container,
                onOpenNetwork = { nav.navigate(Routes.detail(it)) },
                onNeedPermission = { nav.navigate(Routes.PERMISSION) },
                // "Admin" always starts with what admin access is for.
                onOpenTools = { nav.navigate(Routes.ADMIN_INTRO) },
            )
        }
        // Admin tools is the hub: Wi-Fi radar and Manage registry always sit directly on top of it (switching between
        // them clears back to it), so Back from any admin tool returns to Admin tools in one step.
        composable(Routes.NETWORK_TOOLS) {
            // Admin tools: only for approved place admins. Anyone else first sees what admin access is for (or,
            // with a request already made, goes straight back to the registration).
            val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
            val admin = saved.activeStatus()
            if (!adminToolsUnlocked(admin)) {
                LaunchedEffect(Unit) {
                    val next = if (saved.places.isEmpty()) Routes.ADMIN_INTRO else Routes.adminAccess()
                    nav.navigate(next) { popUpTo(Routes.NETWORK_TOOLS) { inclusive = true } }
                }
                return@composable
            }
            AdminToolsRoute(
                container = container,
                onBack = { nav.popBackStack() },
                onOpenRadar = { nav.navigate(Routes.RADAR) { launchSingleTop = true } },
                onManageRegistry = { nav.navigate(Routes.survey()) { launchSingleTop = true } },
                onPublish = { nav.navigate(Routes.PUBLISH) { launchSingleTop = true } },
                // The places page replaces the tools, so no screen of the previous place stays underneath.
                onSwitchPlace = { nav.navigate(Routes.ADMIN_PLACES) { popUpTo(Routes.NETWORK_TOOLS) { inclusive = true } } },
            )
        }
        composable(Routes.ADMIN_INTRO) {
            AdminIntroScreen(
                onBack = { nav.popBackStack() },
                // With a request or a place on this phone: the list first. Otherwise: the registration form.
                onContinue = {
                    val hasPlaces = container.savedPlaces.state.value.places.isNotEmpty()
                    nav.navigate(if (hasPlaces) Routes.ADMIN_PLACES else Routes.adminAccess())
                },
            )
        }
        composable(Routes.ADMIN_PLACES) {
            AdminPlacesRoute(
                container = container,
                onBack = { nav.popBackStack() },
                onOpen = { ready -> nav.navigate(if (ready) Routes.NETWORK_TOOLS else Routes.adminAccess()) },
                onAddPlace = { nav.navigate(Routes.adminAccess(add = true)) },
                onEmpty = { nav.navigate(Routes.adminAccess()) { popUpTo(Routes.ADMIN_PLACES) { inclusive = true } } },
            )
        }
        composable(Routes.SECURITY_ALERTS) {
            SecurityAlertsRoute(container = container, onOpenNetwork = { nav.navigate(Routes.detail(it)) })
        }
        composable(Routes.RADAR) {
            val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
            val admin = saved.activeStatus()
            if (!adminToolsUnlocked(admin)) {
                LaunchedEffect(Unit) { nav.navigate(Routes.adminAccess()) { popUpTo(Routes.RADAR) { inclusive = true } } }
                return@composable
            }
            RadarRoute(
                container = container,
                onBack = { nav.popBackStack() },
                onOpenNetwork = { nav.navigate(Routes.adminScan(it)) },
                onNeedPermission = { nav.navigate(Routes.PERMISSION) },
            )
        }
        composable(
            Routes.ADMIN_SCAN,
            arguments = listOf(navArgument(Routes.ARG_BSSID) { type = NavType.StringType }),
        ) { entry ->
            AdminScanRoute(
                container = container,
                bssid = entry.arguments?.getString(Routes.ARG_BSSID).orEmpty(),
                onBack = { nav.popBackStack() },
                onOpenNetwork = { nav.navigate(Routes.adminScan(it)) { popUpTo(Routes.ADMIN_SCAN) { inclusive = true } } },
                onViewDetails = { tab -> nav.navigate(Routes.survey(tab)) { popUpTo(Routes.NETWORK_TOOLS); launchSingleTop = true } },
            )
        }
        composable(
            Routes.ADMIN_ACCESS,
            arguments = listOf(
                navArgument(Routes.ARG_CERT) { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument(Routes.ARG_ADD) { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            AdminAccessRoute(
                container = container,
                certText = entry.arguments?.getString(Routes.ARG_CERT),
                startAdding = entry.arguments?.getBoolean(Routes.ARG_ADD) ?: false,
                onBack = { nav.popBackStack() },
                // Approved (or the debug skip): the registration page is replaced by the admin tools, so Back from
                // them returns to Networks.
                onContinue = {
                    nav.navigate(Routes.NETWORK_TOOLS) { popUpTo(Routes.ADMIN_ACCESS) { inclusive = true } }
                },
                onScanCard = { nav.navigate(Routes.SCAN_QR) },
            )
        }
        composable(
            Routes.SURVEY,
            arguments = listOf(navArgument(Routes.ARG_TAB) { type = NavType.StringType; nullable = true; defaultValue = null }),
        ) { entry ->
            SurveyRoute(
                container = container,
                onBack = { nav.popBackStack() },
                onOpenRadar = { nav.navigate(Routes.RADAR) { popUpTo(Routes.NETWORK_TOOLS); launchSingleTop = true } },
                initialTab = entry.arguments?.getString(Routes.ARG_TAB)
                    ?.let { name -> AdminTab.entries.firstOrNull { it.name == name } } ?: AdminTab.APPROVED,
                onNeedAdmin = { nav.navigate(Routes.adminAccess()) { popUpTo(Routes.SURVEY) { inclusive = true } } },
                onContinue = { nav.navigate(Routes.PUBLISH) { launchSingleTop = true } },
            )
        }
        composable(Routes.PUBLISH) {
            PublishRoute(
                container = container,
                onBack = { nav.popBackStack() },
                onNeedAdmin = { nav.navigate(Routes.adminAccess()) { popUpTo(Routes.PUBLISH) { inclusive = true } } },
                // Publishing is the last step: back to Admin tools (closing Manage registry too).
                onDone = { if (!nav.popBackStack(Routes.NETWORK_TOOLS, inclusive = false)) nav.popBackStack() },
            )
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument(Routes.ARG_BSSID) { type = NavType.StringType }),
        ) { entry ->
            DetailRoute(
                container = container,
                bssid = entry.arguments?.getString(Routes.ARG_BSSID).orEmpty(),
                onBack = { nav.popBackStack() },
                onOpenNetwork = { nav.navigate(Routes.detail(it)) },
            )
        }
        composable(Routes.SCAN_QR) {
            ScanQrRoute(
                container = container,
                onScanned = { payload ->
                    if (payload.trim().startsWith(AdminCert.PREFIX)) {
                        // An admin ID card, not a Wi-Fi code: install it on the admin page (replacing the one that
                        // sent the admin here, so Back doesn't land on a stale copy).
                        nav.navigate(Routes.adminAccess(payload.trim())) { popUpTo(Routes.ADMIN_ACCESS) { inclusive = true } }
                    } else {
                        nav.navigate(Routes.qrResult(payload))
                    }
                },
                onBack = { nav.navigateToTab(Tab.HOME) },
            )
        }
        composable(
            Routes.QR_RESULT,
            arguments = listOf(navArgument(Routes.ARG_PAYLOAD) { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            QrResultRoute(
                container = container,
                payload = entry.arguments?.getString(Routes.ARG_PAYLOAD).orEmpty(),
                onBack = { nav.popBackStack() },
                onOpenTab = { nav.navigateToTab(it) },
                onOpenNetwork = { nav.navigate(Routes.detail(it)) },
            )
        }
        composable(Routes.MONITOR) {
            MonitorRoute(
                container = container,
                onDisconnectNow = { nav.navigate(Routes.disconnect(it)) },
                onOpenTab = { nav.navigateToTab(it) },
                onOpenNetwork = { nav.navigate(Routes.detail(it)) },
            )
        }
        composable(
            Routes.DISCONNECT,
            arguments = listOf(navArgument(Routes.ARG_REASONS) { type = NavType.StringType; defaultValue = "" }),
        ) { entry ->
            DisconnectRoute(
                container = container,
                extraReasons = parseReasons(entry.arguments?.getString(Routes.ARG_REASONS)),
                onDone = {
                    nav.navigate(Routes.HOME) {
                        popUpTo(nav.graph.findStartDestination().id) { inclusive = true }
                    }
                },
            )
        }
    }
}

/** Standard bottom-nav behavior: one copy of each tab, state kept when switching. */
fun NavHostController.navigateToTab(tab: Tab) {
    // Tapping the tab you're already in (e.g. Monitor while on a details page opened from Monitor)
    // goes back to that tab's first screen instead of restoring the same page.
    if (currentTab() == tab && popBackStack(tab.route, inclusive = false)) return
    navigate(tab.route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * The tab the current screen belongs to, found from the back stack: a details page opened from Monitor belongs
 * to Monitor, one opened from Networks to Networks. Tabs replace each other ([navigateToTab] pops to Home), so at
 * most one tab other than Home is ever in the stack. Null on full-screen pages before Home exists (Splash).
 */
fun NavController.currentTab(): Tab? {
    Tab.entries.firstOrNull { it.route == currentDestination?.route }?.let { return it }
    fun inStack(route: String) = runCatching { getBackStackEntry(route) }.isSuccess
    return Tab.entries.firstOrNull { it != Tab.HOME && inStack(it.route) } ?: Tab.HOME.takeIf { inStack(Routes.HOME) }
}
