package com.example.wave

import com.example.wave.alerts.AlertNotifier
import androidx.compose.runtime.LaunchedEffect
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.wave.data.exitpath.ExitPathAnswer
import com.example.wave.data.registry.RegistrySync
import com.example.wave.di.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import com.example.wave.ui.components.LocalOpenDebugMenu
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.debug.DebugMenuSheet
import com.example.wave.ui.navigation.Routes
import com.example.wave.ui.navigation.Tab
import com.example.wave.ui.navigation.WaveBottomBar
import com.example.wave.ui.navigation.WaveNavHost
import com.example.wave.ui.navigation.currentTab
import com.example.wave.ui.navigation.navigateToTab

@Composable
fun WaveApp(container: AppContainer) {
    val context = LocalContext.current
    val debuggable = remember { (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 }
    val demo = if (debuggable) container.demo else null
    var debugOpen by rememberSaveable { mutableStateOf(false) }
    var resetEpoch by rememberSaveable { mutableIntStateOf(0) }
    val scenario = demo?.scenario?.collectAsStateWithLifecycle()?.value

    CompositionLocalProvider(LocalOpenDebugMenu provides demo?.let { { debugOpen = true } }) {
        WaveBackground {
            // A new scenario (or onboarding reset) restarts navigation so every screen reloads its fake data.
            key(scenario, resetEpoch) {
                val nav = rememberNavController()
                val backStack by nav.currentBackStackEntryAsState()
                val destination = backStack?.destination
                val currentRoute = destination?.route
                // Recomputed on every navigation (backStack changes): a details page highlights the tab it came from.
                val selectedTab = remember(backStack) { nav.currentTab() }
                val start = remember { if (container.onboarding.splashSeen) Routes.HOME else Routes.SPLASH }

                // A tapped security-alert notification: open its screen once past the splash / permission steps.
                val pendingOpen by container.alertNavigation.pending.collectAsStateWithLifecycle()
                LaunchedEffect(pendingOpen, currentRoute) {
                    val open = pendingOpen ?: return@LaunchedEffect
                    if (currentRoute == null || currentRoute == Routes.SPLASH || currentRoute == Routes.PERMISSION) return@LaunchedEffect
                    container.alertNavigation.consume()
                    when {
                        open == AlertNotifier.OPEN_MONITOR -> nav.navigateToTab(Tab.MONITOR)
                        open.startsWith(AlertNotifier.OPEN_DETAIL_PREFIX) ->
                            nav.navigate(Routes.detail(open.removePrefix(AlertNotifier.OPEN_DETAIL_PREFIX)))
                    }
                }

                Scaffold(
                    containerColor = Color.Transparent,
                    bottomBar = {
                        if (currentRoute in Routes.withBottomBar) {
                            val unread by container.securityAlerts.unreadCount.collectAsStateWithLifecycle()
                            WaveBottomBar(selected = selectedTab, onSelect = { nav.navigateToTab(it) }, unreadAlerts = unread)
                        }
                    },
                ) { padding ->
                    WaveNavHost(
                        nav = nav,
                        container = container,
                        startDestination = start,
                        // Splash draws edge to edge (its sky runs behind the status bar) and pads itself.
                        modifier = if (currentRoute == Routes.SPLASH) Modifier else Modifier.padding(padding),
                    )
                }
            }
        }

        if (debugOpen && demo != null) {
            DebugMenuSheet(
                store = demo,
                onDismiss = { debugOpen = false },
                onResetOnboarding = {
                    container.onboarding.splashSeen = false
                    demo.setLocationGranted(false)
                    resetEpoch++
                },
                realWifi = container.realWifi,
                onSetRealWifi = { real ->
                    container.setRealWifi(real)
                    restartApp(context)
                },
                serverUrl = container.serverSettings.current(),
                onSaveServerUrl = container.serverSettings::save,
                onTestServer = container.exitPathFetcher?.let { fetcher ->
                    suspend {
                        try {
                            withTimeoutOrNull(30_000) { fetcher.fetch().describe() } ?: "No answer within 30 s"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { // IOException, SecurityException (per-app network block), ...
                            "No answer: ${e.message ?: e.javaClass.simpleName}"
                        }
                    }
                },
                onUpdateRegistry = if (container.realWifi) {
                    suspend {
                        try {
                            withTimeoutOrNull(30_000) { container.registrySync().describe() } ?: "No answer within 30 s"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            "No answer: ${e.message ?: e.javaClass.simpleName}"
                        }
                    }
                } else {
                    null
                },
            )
        }
    }
}

/** One line for the debug menu's Update registry button. */
private fun RegistrySync.describe(): String = when (this) {
    is RegistrySync.Updated -> "Registry v$version downloaded"
    is RegistrySync.UpToDate -> "Already up to date (v$version)"
    is RegistrySync.Rejected -> "Rejected: $reason"
    is RegistrySync.Failed -> "No answer: $message"
    RegistrySync.Skipped -> "Checked less than a minute ago"
}

/** One line for the debug menu's Test button. */
private fun ExitPathAnswer.describe(): String =
    if (asn != null) "ASN $asn · ${asName ?: "?"} · ${publicIp ?: "?"}"
    else "The server answered but can't tell the ASN: ${note ?: "no reason given"}"

/** Relaunch the app in a fresh process so AppContainer is rebuilt (used by the debug menu's data-source switch). */
private fun restartApp(context: Context) {
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}
