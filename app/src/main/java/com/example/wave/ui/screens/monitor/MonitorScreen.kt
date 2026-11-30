package com.example.wave.ui.screens.monitor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.stateDescription
import com.example.wave.model.ConnectionDetails
import com.example.wave.ui.components.DetailRow
import com.example.wave.ui.components.connectionRows
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.wave.R
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.UnknownBg
import com.example.wave.ui.components.rememberEnableNotifications
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.domain.summary
import com.example.wave.domain.SecurityAlert
import com.example.wave.data.ExitPathChecker
import com.example.wave.data.ScanRepository
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.di.AppContainer
import com.example.wave.model.ExitPathStatus
import com.example.wave.model.NetworkUi
import com.example.wave.model.Verdict
import com.example.wave.model.WarningReason
import com.example.wave.model.WaveyMood
import com.example.wave.model.signalQuality
import com.example.wave.model.waveyMoodFor
import com.example.wave.model.needsExitPathCheck
import com.example.wave.model.withExitPath
import com.example.wave.ui.components.FitText
import com.example.wave.ui.components.HeroCard
import com.example.wave.ui.components.NotCheckedStyle
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.StatusStyle
import com.example.wave.ui.components.ToolRow
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.components.Wavey
import com.example.wave.ui.components.drawSparkle
import com.example.wave.ui.components.style
import com.example.wave.ui.navigation.Tab
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.BrandIcon
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.NeutralFg
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.ui.theme.WarningBg
import com.example.wave.ui.theme.WarningFg
import com.example.wave.ui.theme.WaveShapes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

// ---- State ----

sealed interface MonitorUiState {
    data object Loading : MonitorUiState
    data object NotConnected : MonitorUiState

    /** [exitPath] is null when skipped: only Verified networks get the exit-path check. */
    data class Connected(val network: NetworkUi, val exitPath: ExitPathStatus?) : MonitorUiState {
        val effective: NetworkUi get() = network.withExitPath(exitPath)
        val unsafe: Boolean get() = effective.verdict == Verdict.WARNING
        val mood: WaveyMood get() = waveyMoodFor(effective.verdict, exitPath, connected = true)
    }
}

/**
 * The connection updates live (signal, link speed...). The exit-path check runs once per connection
 * (same access point + same verdict), so a signal change never restarts it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MonitorViewModel(repo: ScanRepository, exitPath: ExitPathChecker) : ViewModel() {
    /** (access point the result belongs to, result). Null result = skipped (not Verified). */
    private val exit = repo.connection
        .distinctUntilChangedBy { it?.bssid to it?.verdict }
        .flatMapLatest { network ->
            when {
                network == null -> flowOf(null to null)
                !network.needsExitPathCheck() -> flowOf(network.bssid to null)
                else -> exitPath.check(network).map { network.bssid to it }
            }
        }

    val state: StateFlow<MonitorUiState> = combine(repo.connection, exit) { network, (checkedBssid, status) ->
        when {
            network == null -> MonitorUiState.NotConnected
            !network.needsExitPathCheck() -> MonitorUiState.Connected(network, null)
            // A different access point than the last result: its own check has just started.
            checkedBssid != network.bssid -> MonitorUiState.Connected(network, ExitPathStatus.PENDING)
            else -> MonitorUiState.Connected(network, status)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonitorUiState.Loading)
}

// ---- Route ----

@Composable
fun MonitorRoute(
    container: AppContainer,
    onDisconnectNow: (List<WarningReason>) -> Unit,
    onOpenTab: (Tab) -> Unit,
    onOpenNetwork: (bssid: String) -> Unit,
) {
    val vm = waveViewModel { MonitorViewModel(container.scanRepository, container.exitPathChecker) }
    val state by vm.state.collectAsStateWithLifecycle()
    val alerts by container.securityAlerts.active.collectAsStateWithLifecycle()
    // One-time, dismissible offer to get these warnings as Android notifications (never forced, never on start-up).
    val prefs = container.alertPrefs
    val allowed by container.notificationAccess.allowed.collectAsStateWithLifecycle()
    val wantsNotifications by prefs.notifications.collectAsStateWithLifecycle()
    val promptDismissed by prefs.promptDismissed.collectAsStateWithLifecycle()
    val enableNotifications = rememberEnableNotifications(prefs, container.notificationAccess)
    MonitorScreen(
        state = state,
        onDisconnectNow = onDisconnectNow,
        onOpenTab = onOpenTab,
        onOpenNetwork = onOpenNetwork,
        alerts = alerts,
        notificationPrompt = !allowed && wantsNotifications && !promptDismissed,
        onEnableNotifications = {
            prefs.dismissPrompt()
            enableNotifications()
        },
        onDismissPrompt = prefs::dismissPrompt,
    )
}

// ---- Screen (layout follows docs/mockups/5 - Monitor Screen.png) ----

@Composable
fun MonitorScreen(
    state: MonitorUiState,
    onDisconnectNow: (List<WarningReason>) -> Unit,
    onOpenTab: (Tab) -> Unit,
    modifier: Modifier = Modifier,
    onOpenNetwork: (bssid: String) -> Unit = {},
    /** Security alerts for the current connection (in-app warnings, always shown). */
    alerts: List<SecurityAlert> = emptyList(),
    /** Show the one-time "get these as notifications" card. */
    notificationPrompt: Boolean = false,
    onEnableNotifications: () -> Unit = {},
    onDismissPrompt: () -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Connection Monitor")
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, bottom = Spacing.s),
        ) {
            when (state) {
                MonitorUiState.Loading -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.CenterVertically),
                ) {
                    Wavey(WaveyMood.CURIOUS, size = 150.dp)
                    CircularProgressIndicator()
                }
                MonitorUiState.NotConnected -> {
                    MonitorHero(
                        mood = WaveyMood.NORMAL,
                        connected = false,
                        pill = { ConnectionPill("Not connected", NeutralFg, Color.White.copy(alpha = 0.85f)) },
                        title = "You're not on Wi-Fi",
                        subtitle = "Join a network marked Verified and WAVE will watch it here.",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.height(Spacing.m))
                    ToolRow(R.drawable.ic_wifi, "Nearby Networks", { onOpenTab(Tab.NETWORKS) }, subtitle = "Find a verified network.")
                }
                is MonitorUiState.Connected -> BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    // Collapsed, the page fits the screen exactly, as before. The hero and the details card get fixed
                    // heights computed from the viewport (1.3 : 1, like the old weights), so expanding Advanced
                    // Connection Details only adds height at the bottom: the content scrolls, nothing shrinks.
                    val density = LocalDensity.current
                    var advancedHeaderPx by remember { mutableIntStateOf(0) }
                    val advancedCollapsed = if (advancedHeaderPx > 0) with(density) { advancedHeaderPx.toDp() } + ADVANCED_PADDING * 2 else 60.dp
                    // Security warnings (and the one-time notification card) sit between the hero and the details and
                    // push the rest down (the page scrolls); the cards keep their normal size.
                    val showAlerts = alerts.isNotEmpty() || notificationPrompt
                    val shared = (maxHeight - Spacing.m * 2 - advancedCollapsed).coerceAtLeast(0.dp)
                    val heroHeight = shared * (1.3f / 2.3f)
                    val detailsHeight = shared * (1f / 2.3f)
                    val scroll = rememberScrollState()
                    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                        val network = state.effective
                        val registry = state.network.verdict.style()
                        // Not run: "Skipped" for a Warning network, "Not needed" for an Unknown one (Verified only).
                        val exit = state.exitPath?.style()
                            ?: NotCheckedStyle.copy(label = if (network.verdict == Verdict.WARNING) "Skipped" else "Not needed")
                        MonitorHero(
                            mood = state.mood,
                            connected = true,
                            pill = {
                                if (state.unsafe) {
                                    ConnectionPill("Connected · not safe", WarningFg, WarningBg)
                                } else {
                                    ConnectionPill("Connected", VerifiedFg, VerifiedBg)
                                }
                            },
                            title = network.ssid,
                            subtitle = when {
                                state.unsafe -> "This connection is not safe."
                                network.verdict == Verdict.UNKNOWN -> "WAVE can't verify this network."
                                state.exitPath == ExitPathStatus.PASSED -> "All checks passed. You're safe."
                                state.exitPath == ExitPathStatus.UNREACHABLE -> "WAVE's server can't be reached. Don't enter passwords yet."
                                else -> "Your connection is being analyzed."
                            },
                            // Hero and details share the page; the hero gets a bit more so Wavey stays the focus.
                            modifier = Modifier.height(heroHeight),
                        ) {
                            CheckSummary(registry = registry, registryIcon = registryIcon(state.network.verdict), exit = exit)
                            if (state.unsafe) {
                                Spacer(Modifier.height(Spacing.m))
                                PrimaryButton(
                                    "Disconnect now",
                                    onClick = { onDisconnectNow(network.reasons) },
                                    icon = R.drawable.ic_warning,
                                    containerColor = Danger,
                                )
                            }
                        }
                        if (showAlerts) {
                            Spacer(Modifier.height(Spacing.m))
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(Spacing.s),
                            ) {
                                alerts.forEach { alert -> AlertBanner(alert, onReview = onOpenNetwork) }
                                if (notificationPrompt) NotificationPromptCard(onEnableNotifications, onDismissPrompt)
                            }
                        }
                        Spacer(Modifier.height(Spacing.m))
                        DetailsCard(
                            network = network,
                            registry = registry,
                            exit = exit,
                            onOpen = { onOpenNetwork(network.bssid) },
                            modifier = Modifier.height(detailsHeight),
                        )
                        Spacer(Modifier.height(Spacing.m))
                        AdvancedDetails(network.connection, onHeaderHeight = { advancedHeaderPx = it })
                    }
                }
            }
        }
    }
}

/** Registry tile icon: a shield marked with the verdict (✓ / ! / ?), so the state never relies on color alone. */
@DrawableRes
private fun registryIcon(verdict: Verdict): Int = when (verdict) {
    Verdict.VERIFIED -> R.drawable.ic_shield_check
    Verdict.WARNING -> R.drawable.ic_shield_alert
    Verdict.UNKNOWN -> R.drawable.ic_shield_question
}

/**
 * Hero: Wavey standing on a soft glow (sized to whatever height is left), then the network name with a Wi-Fi
 * mark, the connection pill, a one-line status, and [bottom] (the Registry / Exit path summary).
 */
@Composable
private fun MonitorHero(
    mood: WaveyMood,
    connected: Boolean,
    pill: @Composable () -> Unit,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    bottom: @Composable ColumnScope.() -> Unit = {},
) {
    HeroCard(modifier.fillMaxWidth(), padding = 12.dp) {
        // Wavey fills the space it's given (like the QR result screen), centred, with nothing in front of it.
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            val wavey = minOf(maxHeight, maxWidth * 0.62f)
            if (wavey >= 48.dp) {
                HeroSparkles(Modifier.matchParentSize())
                WaveyOnGlow(mood, wavey)
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            NetworkTitle(title, connected)
            Spacer(Modifier.height(6.dp))
            pill()
            Spacer(Modifier.height(6.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                color = Slate600,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Spacer(Modifier.height(Spacing.s))
        bottom()
    }
}

/**
 * Wavey standing on a soft glow, whole body visible with nothing in front of it.
 * Decorative: the title, pill and status line already say everything, so TalkBack skips it.
 */
@Composable
private fun WaveyOnGlow(mood: WaveyMood, size: Dp) {
    Box(Modifier.size(size).clearAndSetSemantics {}) {
        // Ground glow under the feet (the art's feet end ~95% down).
        Canvas(Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            drawOval(Color.White.copy(alpha = 0.35f), topLeft = Offset(w * 0.16f, h * 0.885f), size = Size(w * 0.68f, h * 0.11f))
            drawOval(Color.White.copy(alpha = 0.45f), topLeft = Offset(w * 0.26f, h * 0.905f), size = Size(w * 0.48f, h * 0.07f))
        }
        Wavey(mood, size = size)
    }
}

/** "📶 | AndroidWifi": Wi-Fi mark (blue when connected, gray when not), a thin divider, then the name (heading). */
@Composable
private fun NetworkTitle(title: String, connected: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(
            painterResource(R.drawable.ic_wifi),
            contentDescription = null,
            tint = if (connected) BrandIcon else NeutralFg,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .width(1.5.dp)
                .height(22.dp)
                .background(Color(0xFF9CC9F0), RoundedCornerShape(1.dp)),
        )
        Spacer(Modifier.width(10.dp))
        FitText(
            title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold),
            color = Navy900,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun HeroSparkles(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawSparkle(Offset(w * 0.30f, h * 0.18f), 11.dp.toPx(), Color(0xFF0EA2FF), glow = Color(0x553FB8FF))
        drawSparkle(Offset(w * 0.22f, h * 0.40f), 7.dp.toPx(), Color.White)
        drawSparkle(Offset(w * 0.72f, h * 0.36f), 11.dp.toPx(), Color.White, glow = Color(0x40FFFFFF))
        drawSparkle(Offset(w * 0.80f, h * 0.52f), 6.dp.toPx(), Color.White)
    }
}

/** "● Connected" pill: colored dot + word on a tinted pill with a thin border of the same color. */
@Composable
private fun ConnectionPill(text: String, color: Color, background: Color) {
    Row(
        Modifier
            .background(background, WaveShapes.pill)
            .border(1.dp, color.copy(alpha = 0.3f), WaveShapes.pill)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold), color = color)
    }
}

/** White summary card split in two: Registry (shield) | Exit path (globe), each tile + label + bold value. */
@Composable
private fun CheckSummary(registry: StatusStyle, @DrawableRes registryIcon: Int, exit: StatusStyle) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .shadow(8.dp, shape, ambientColor = Color(0x403B82C4), spotColor = Color(0x4D3B82C4))
            .background(Color.White.copy(alpha = 0.92f), shape)
            .border(1.dp, Color.White, shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SummaryHalf(registryIcon, registry, "Registry", Modifier.weight(1f))
        Box(
            Modifier
                .padding(horizontal = Spacing.s, vertical = 6.dp)
                .width(1.dp)
                .fillMaxHeight()
                .background(Divider),
        )
        SummaryHalf(R.drawable.ic_globe, exit, "Exit path", Modifier.weight(1f))
    }
}

@Composable
private fun SummaryHalf(@DrawableRes icon: Int, style: StatusStyle, label: String, modifier: Modifier) {
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(42.dp)
                .background(Brush.verticalGradient(listOf(style.bg.copy(alpha = 0.7f), style.bg)), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, tint = style.fg, modifier = Modifier.size(25.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            FitText(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp), color = Slate600)
            FitText(
                style.label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold),
                color = Navy900,
            )
        }
    }
}

/**
 * "Connection details" card with the Live pill and five live label/value rows (mockup 5).
 * Tapping it opens Network details (verdict, findings, and the Wi-Fi readings under Technical Details).
 */
@Composable
private fun DetailsCard(
    network: NetworkUi,
    registry: StatusStyle,
    exit: StatusStyle,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(24.dp)
    WaveCard(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = "Open all connection details", role = Role.Button, onClick = onOpen),
        color = Color.White,
        shape = shape,
        padding = 14.dp,
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Connection details",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold),
                color = Navy900,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            LivePill()
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Slate600, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        // The five rows share the card's height evenly, so the card fills its part of the page.
        DetailLine("BSSID", network.bssid)
        DetailLine("Security type", network.security.label)
        DetailLine("Signal strength", "${network.signal} dBm · ${signalQuality(network.signal).label}")
        DetailLine("Registry verification", registry.label, valueColor = registry.fg)
        DetailLine("Exit-path analysis", exit.label, valueColor = exit.fg, divider = false)
    }
}

private val ADVANCED_PADDING = 6.dp

/**
 * In-app security warning for the current connection. Caution (amber): a suspicious access point uses this
 * network's name, or the phone moved to an unverified access point. Warning (red): it moved to one that failed
 * the registry check. "Review" opens that access point's details. Shown whatever the notification settings are.
 */
@Composable
private fun AlertBanner(alert: SecurityAlert, onReview: (String) -> Unit) {
    val (warning, title, body, bssid) = alert.summary()
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (warning) WarningBg else UnknownBg, shape)
            .padding(start = Spacing.m, top = Spacing.s, bottom = Spacing.s, end = Spacing.xs)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_warning), null, tint = if (warning) WarningFg else UnknownFg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(Spacing.s))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Navy900)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Navy900)
        }
        WaveTextButton("Review", onClick = { onReview(bssid) })
    }
}

/** One-time offer to also get the warnings as Android notifications. "Not now" hides it for good. */
@Composable
private fun NotificationPromptCard(onEnable: () -> Unit, onDismiss: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.92f), shape)
            .padding(start = Spacing.m, top = Spacing.s, end = Spacing.xs, bottom = Spacing.xs),
    ) {
        Text("Get security alerts as notifications?", style = MaterialTheme.typography.titleSmall, color = Navy900)
        Text(
            "WAVE can notify you if a suspicious access point appears while it's running. Change it anytime in the Alerts tab.",
            style = MaterialTheme.typography.bodySmall,
            color = Slate600,
            modifier = Modifier.padding(end = Spacing.s),
        )
        Row(Modifier.align(Alignment.End)) {
            WaveTextButton("Not now", onClick = onDismiss, color = Slate600)
            WaveTextButton("Turn on", onClick = onEnable)
        }
    }
}

/**
 * "Advanced Connection Details": the live connection diagnostics (IP address, gateway, DNS servers, link speed), collapsed by
 * default. They live only here, on the screen about your current connection, not on Network details.
 * Opening it grows this card downward (the page scrolls) and brings the new rows into view; no other card changes size.
 * [onHeaderHeight] reports the header's height, so the page can size the cards above it for the collapsed state.
 */
@Composable
private fun AdvancedDetails(details: ConnectionDetails?, onHeaderHeight: (Int) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    val reveal = remember { BringIntoViewRequester() }
    LaunchedEffect(expanded) {
        if (expanded) {
            delay(320) // let the expand animation finish, then scroll the rows into view
            reveal.bringIntoView()
        }
    }
    WaveCard(Modifier.fillMaxWidth().bringIntoViewRequester(reveal), color = Color.White, shape = shape, padding = ADVANCED_PADDING) {
        Row(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { onHeaderHeight(it.height) }
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClickLabel = if (expanded) "Hide advanced connection details" else "Show advanced connection details", role = Role.Button) {
                    expanded = !expanded
                }
                .padding(horizontal = 12.dp)
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Advanced Connection Details",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Navy900,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Icon(
                painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                contentDescription = null,
                tint = Slate600,
                modifier = Modifier.size(24.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                val rows = details?.let { connectionRows(it) }
                    ?: listOf("Connection" to "Not reported by Android")
                rows.forEachIndexed { i, (label, value) ->
                    DetailRow(label, value, monospace = label != "Link speed" && details != null, showDivider = i != rows.lastIndex)
                }
            }
        }
    }
}

/** Read-only label/value line (not tappable, so no 48dp target needed). Grows to share the card's height. */
@Composable
private fun ColumnScope.DetailLine(label: String, value: String, valueColor: Color = Navy900, divider: Boolean = true) {
    Column(
        Modifier
            .weight(1f)
            .padding(horizontal = 4.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(
            Modifier.fillMaxWidth().weight(1f).heightIn(min = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp), color = Slate600, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Spacing.s))
            FitText(
                value,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold),
                color = valueColor,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1.2f),
            )
        }
        if (divider) HorizontalDivider(color = Divider)
    }
}

@Composable
private fun LivePill() {
    val alpha = if (LocalInspectionMode.current) {
        1f
    } else {
        rememberInfiniteTransition(label = "live").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "live-dot",
        ).value
    }
    Row(
        Modifier.background(VerifiedBg, WaveShapes.pill).padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(8.dp).alpha(alpha).background(VerifiedFg, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text("Live", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = VerifiedFg)
    }
}

// ---- Previews: verified, warning, unknown, loading (+ pending, not connected) ----

@Composable
private fun PreviewOf(state: MonitorUiState) = WAVETheme {
    WaveBackground { MonitorScreen(state, {}, {}) }
}

@Preview(showSystemUi = true, name = "Verified (exit pending) - mockup")
@Composable
private fun MonitorPendingPreview() = PreviewOf(MonitorUiState.Connected(FakeFixtures.campus, ExitPathStatus.PENDING))

@Preview(showSystemUi = true, name = "Verified (exit passed)")
@Composable
private fun MonitorVerifiedPreview() = PreviewOf(MonitorUiState.Connected(FakeFixtures.campus, ExitPathStatus.PASSED))

@Preview(showSystemUi = true, name = "Warning (exit failed)")
@Composable
private fun MonitorWarningPreview() = PreviewOf(MonitorUiState.Connected(FakeFixtures.campus, ExitPathStatus.FAILED))

@Preview(showSystemUi = true, name = "Verified (server unreachable)")
@Composable
private fun MonitorUnreachablePreview() = PreviewOf(MonitorUiState.Connected(FakeFixtures.campus, ExitPathStatus.UNREACHABLE))

@Preview(showSystemUi = true, name = "Unknown")
@Composable
private fun MonitorUnknownPreview() = PreviewOf(MonitorUiState.Connected(FakeFixtures.library, null))

@Preview(showSystemUi = true, name = "Loading")
@Composable
private fun MonitorLoadingPreview() = PreviewOf(MonitorUiState.Loading)

@Preview(showSystemUi = true, name = "Not connected")
@Composable
private fun MonitorNotConnectedPreview() = PreviewOf(MonitorUiState.NotConnected)
