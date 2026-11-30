package com.example.wave.ui.screens.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import com.example.wave.domain.RegistryClassifier
import com.example.wave.domain.describe
import com.example.wave.domain.QrJoinAdvice
import com.example.wave.model.WarningReason
import com.example.wave.ui.components.DetailRow
import com.example.wave.ui.components.VerdictCheckList
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.checksSummary
import com.example.wave.ui.theme.MinTouch
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.ColumnScope
import com.example.wave.ui.components.IconTile
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.R
import com.example.wave.ui.screens.nearby.NearbyRow
import com.example.wave.ui.screens.nearby.groupRows
import com.example.wave.data.ScanRepository
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.di.AppContainer
import com.example.wave.model.NetworkUi
import com.example.wave.model.Verdict
import com.example.wave.model.WaveyMood
import com.example.wave.model.waveyMoodFor
import com.example.wave.model.signalQuality
import com.example.wave.ui.components.HeroCard
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.VerdictChip
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveScreen
import com.example.wave.ui.components.Wavey
import com.example.wave.ui.components.connectionRows
import com.example.wave.ui.components.metricRows
import com.example.wave.ui.components.openWifiSettings
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.components.FitText
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.BrandIcon
import com.example.wave.ui.theme.ButtonHeight
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.WaveShapes
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.UnknownBg
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.ui.theme.WarningBg
import com.example.wave.ui.theme.WarningFg
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import androidx.compose.foundation.border
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

// ---- State ----

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object NotFound : DetailUiState
    /**
     * [accessPoints]: every radio broadcasting this name (incl. [network]). [connectedBssid]: the BSSID Android says
     * the phone is connected to (null when not on Wi-Fi). [scannedBssids]: what the latest scan actually saw
     * (null when unknown), so a connected access point missing from it can be labelled honestly.
     */
    data class Loaded(
        val network: NetworkUi,
        val accessPoints: List<NetworkUi> = emptyList(),
        val connectedBssid: String? = null,
        val scannedBssids: Set<String>? = null,
    ) : DetailUiState
}

/**
 * A scanned network is a snapshot; the network you're connected to updates live (signal, link speed, IP).
 *
 * Which access point is "Viewing": until the user picks one, the access point the phone is actually connected to
 * when it carries the same network name as [openedBssid] (the row tapped on Nearby Networks), so Connected and
 * Viewing start on the same row; otherwise [openedBssid] itself. The connection is matched by its real BSSID only:
 * when Android doesn't report one, nothing is guessed. [select] moves only Viewing; it never touches the phone's
 * Wi-Fi connection. A new visit to the screen gets a new view model, so Viewing starts over each time.
 */
class DetailViewModel(private val repo: ScanRepository, private val openedBssid: String) : ViewModel() {
    /** Null until the user taps an access point in the list. */
    private val picked = MutableStateFlow<String?>(null)
    private val snapshots = mutableMapOf<String, NetworkUi?>()

    private fun snapshot(bssid: String): NetworkUi? = snapshots.getOrPut(bssid.lowercase()) { repo.findNetwork(bssid) }

    private fun inspected(connected: NetworkUi?, bssid: String): NetworkUi? =
        connected?.takeIf { it.bssid.equals(bssid, ignoreCase = true) } ?: snapshot(bssid)

    /**
     * The connected access point if it belongs to the row the user tapped on Nearby Networks, else the tapped one.
     * A row there stands for every access point with the same name, verdict and security (e.g. one router's
     * 2.4 + 5 GHz radios), so that's what "belongs" means here. A same-name copy with another verdict is its own row
     * (e.g. a possible evil twin): opening that row keeps showing it rather than jumping to the connection.
     */
    private fun defaultSelection(connected: NetworkUi?): String {
        if (connected == null) return openedBssid
        val opened = inspected(connected, openedBssid) ?: return openedBssid
        val sameRow = opened.ssid != RegistryClassifier.HIDDEN_NAME &&
            opened.ssid == connected.ssid && opened.verdict == connected.verdict && opened.security == connected.security
        return if (sameRow) connected.bssid else openedBssid
    }

    val state: StateFlow<DetailUiState> = combine(repo.connection, picked) { connected, pick ->
        loaded(repo, inspected(connected, pick ?: defaultSelection(connected)), connected)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        repo.connection.value.let { connected -> loaded(repo, inspected(connected, defaultSelection(connected)), connected) },
    )

    fun select(bssid: String) {
        picked.value = bssid
    }

    private fun loaded(repo: ScanRepository, network: NetworkUi?, connected: NetworkUi?): DetailUiState =
        network?.let {
            DetailUiState.Loaded(it, repo.accessPointsOf(it), connected?.bssid, repo.latestScanBssids())
        } ?: DetailUiState.NotFound
}

// ---- Route ----

@Composable
fun DetailRoute(container: AppContainer, bssid: String, onBack: () -> Unit, onOpenNetwork: (bssid: String) -> Unit = {}) {
    val vm = waveViewModel(key = "detail-$bssid") { DetailViewModel(container.scanRepository, bssid) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DetailScreen(
        state = state,
        onBack = onBack,
        onOpenWifiSettings = { openWifiSettings(context) },
        onOpenNetwork = onOpenNetwork,
        onSelectAccessPoint = vm::select,
    )
}

// ---- Screen ----

@Composable
fun DetailScreen(
    state: DetailUiState,
    onBack: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    modifier: Modifier = Modifier,
    /** Kept for the nav graph; access points are now inspected in place via [onSelectAccessPoint]. */
    @Suppress("UNUSED_PARAMETER") onOpenNetwork: (bssid: String) -> Unit = {},
    /** Show another access point with the same name on this page (doesn't change the Wi-Fi connection). */
    onSelectAccessPoint: (bssid: String) -> Unit = {},
) {
    WaveScreen(title = "Network details", onBack = onBack, modifier = modifier) {
        when (state) {
            DetailUiState.Loading -> Column(
                Modifier.fillMaxWidth().padding(top = Spacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.l),
            ) {
                Wavey(WaveyMood.CURIOUS, size = 140.dp)
                CircularProgressIndicator()
            }
            DetailUiState.NotFound -> {
                Text(
                    "This network is no longer in range. Scan again to see what's nearby.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Slate600,
                )
                PrimaryButton("Back to networks", onClick = onBack)
            }
            is DetailUiState.Loaded -> Loaded(state, onOpenWifiSettings, onSelectAccessPoint)
        }
    }
}

@Composable
private fun Loaded(
    state: DetailUiState.Loaded,
    onOpenWifiSettings: () -> Unit,
    onSelectAccessPoint: (String) -> Unit,
) {
    val network = state.network
    // Network identity -> verification result -> safety guidance (one card), then the action, then the details.
    SecuritySummary(network)

    // Connect: WAVE never joins, leaves or blocks a network itself; it opens Android's Wi-Fi panel, where the user
    // picks the connection. Unknown and Warning networks get the confirmation popup first; Verified goes straight
    // through (a registry match lowers the risk, it isn't a guarantee). Back is in the header.
    var confirming by rememberSaveable { mutableStateOf(false) }
    val connected = network.connection != null
    val aps = state.accessPoints.ifEmpty { listOf(network) }
    // Other access points with this name that look like fake copies (same rules as the security alerts).
    val suspects = aps
        .filter { !it.bssid.equals(network.bssid, ignoreCase = true) && it.verdict != Verdict.VERIFIED }
        .mapNotNull { ap -> QrJoinAdvice.fakeReason(ap, network.security)?.let { ap to it } }
    PrimaryButton(
        if (connected) "Manage Connection" else "Connect to Wi-Fi",
        onClick = {
            val clear = network.verdict == Verdict.VERIFIED && suspects.isEmpty()
            if (connected || clear) onOpenWifiSettings() else confirming = true
        },
        icon = R.drawable.ic_wifi,
    )

    // Same grouping as the Known networks list: this page lists only the radios of the row that was opened, and a
    // same-name copy with another verdict (e.g. a possible evil twin) is shown once, under "Also using this name".
    val rows = groupRows(aps)
    val mine = rows.firstOrNull { row -> row.accessPoints.any { it.bssid.equals(network.bssid, ignoreCase = true) } }
    AccessPointsFound(
        current = network,
        accessPoints = mine?.accessPoints ?: listOf(network),
        others = rows.filter { it !== mine },
        connectedBssid = state.connectedBssid,
        scannedBssids = state.scannedBssids,
        onSelect = onSelectAccessPoint,
    )
    TechnicalDetails(network)

    if (confirming) {
        ConnectConfirmDialog(
            network = network,
            suspects = suspects,
            onCancel = { confirming = false }, // Back / Avoid Connection / swipe down / tap outside: stay here
            onContinue = {
                confirming = false
                onOpenWifiSettings()
            },
            onReview = { bssid ->
                confirming = false
                onSelectAccessPoint(bssid) // inspect it on this page; nothing is joined
            },
        )
    }
}

// ---- Security summary ----

/**
 * The previous centered layout, with Wavey as the focal point: a large Wavey on top, then the network name, the
 * verdict pill, a short title and one short explanation (which already carries the advice for Unknown). Verified
 * and Warning add one small note under it; it never competes with Wavey.
 */
@Composable
private fun SecuritySummary(network: NetworkUi) {
    val warning = network.verdict == Verdict.WARNING
    val title = when (network.verdict) {
        Verdict.VERIFIED -> "Matches trusted records"
        Verdict.UNKNOWN -> "Can't verify this network"
        Verdict.WARNING -> "Don't connect"
    }
    // Unknown's explanation already says what to do, so it gets no extra note.
    val note = when (network.verdict) {
        Verdict.VERIFIED -> "WAVE keeps checking the connection after you join."
        Verdict.UNKNOWN -> null
        Verdict.WARNING -> "Avoid connecting until you can confirm this network with its administrator."
    }
    HeroCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Wavey(waveyMoodFor(network.verdict, null, connected = false), size = 150.dp)
            Spacer(Modifier.height(Spacing.s))
            Text(network.ssid, style = MaterialTheme.typography.headlineSmall, color = Navy900, textAlign = TextAlign.Center)
            Spacer(Modifier.height(Spacing.s))
            VerdictChip(network.verdict)
            Spacer(Modifier.height(Spacing.l))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { heading() }) {
                if (warning) {
                    Icon(painterResource(R.drawable.ic_warning), null, tint = WarningFg, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(Spacing.s))
                }
                Text(title, style = MaterialTheme.typography.titleLarge, color = if (warning) WarningFg else Navy900)
            }
            Spacer(Modifier.height(Spacing.xs))
            Text(explanation(network), style = MaterialTheme.typography.bodyLarge, color = Slate600, textAlign = TextAlign.Center)
            if (note != null) {
                Spacer(Modifier.height(Spacing.m))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (warning) WarningBg else Color.White.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                        .padding(horizontal = Spacing.m, vertical = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        null,
                        tint = if (warning) WarningFg else BrandIcon,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(Spacing.s))
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = Navy900)
                }
            }
        }
    }
}

/** Why the network got its verdict, in one or two plain sentences, from the checks WAVE actually ran. */
private fun explanation(network: NetworkUi): String = when (network.verdict) {
    Verdict.VERIFIED -> "Its access point and security settings match WAVE's trusted records for this network."
    Verdict.UNKNOWN -> if (network.ssid == RegistryClassifier.HIDDEN_NAME) {
        "It hides its name, so WAVE can't look it up. If you use it, avoid logging in to important accounts."
    } else {
        "It isn't in the registry, so WAVE can't tell if it's real. If you use it, avoid logging in to important accounts."
    }
    Verdict.WARNING -> {
        val why = network.reasons.map { it.clause() }
        val joined = when (why.size) {
            0 -> "its details don't match WAVE's trusted records"
            1 -> why[0]
            else -> why.dropLast(1).joinToString(", ") + " and " + why.last()
        }
        "It uses a familiar network name, but $joined."
    }
}

private fun WarningReason.clause(): String = when (this) {
    WarningReason.UNREGISTERED_BSSID -> "this access point doesn't match trusted records"
    WarningReason.SECURITY_MISMATCH -> "its security settings are different from what's expected"
    WarningReason.EXIT_ASN_MISMATCH -> "it uses an unexpected internet provider"
    WarningReason.LOCALLY_ADMINISTERED -> "its hardware address looks made up"
    WarningReason.RSSI_OUT_OF_RANGE -> "its signal strength is unusual for this place"
    WarningReason.BLOCKED_BY_ADMIN -> "the network's administrator says this access point isn't theirs"
}

// ---- Access points found ----

/**
 * Every access point WAVE detected with this name, as rows in one card (count in the header): band, channel and
 * signal. Verdicts stay in the summary card above, so the list only answers two questions:
 * - "Connected" (green): the access point the phone is actually on, matched by its real connected BSSID.
 * - "Viewing" (blue badge top-right, tinted row with a blue border): the one this page is inspecting. Tap another row to inspect
 *   it instead; the summary and Technical Details follow. The Wi-Fi connection itself is never changed.
 * Both can appear on the same row. If the latest scan didn't see the connected one, its row says so. Sharing a name
 * is normal for one router's radios and is never flagged by itself. BSSIDs stay in Technical Details.
 */
@Composable
private fun AccessPointsFound(
    current: NetworkUi,
    /** The radios of this network (same name, verdict and security), incl. [current]. */
    accessPoints: List<NetworkUi>,
    connectedBssid: String?,
    scannedBssids: Set<String>?,
    onSelect: (String) -> Unit,
    /** Other networks using the same name but rated differently, one entry per Known networks row. */
    others: List<NearbyRow> = emptyList(),
) {
    fun isConnected(ap: NetworkUi) = connectedBssid != null && ap.bssid.equals(connectedBssid, ignoreCase = true)
    val ordered = accessPoints.sortedByDescending { isConnected(it) } // stable: keeps the repository's order otherwise
    // Collapsed by default, like the Technical Details groups, so a long list (busy places) doesn't crowd the page.
    var expanded by rememberSaveable { mutableStateOf(false) }
    val otherCount = others.sumOf { it.accessPoints.size }
    val alsoUsing = if (otherCount > 0) " · $otherCount more use this name" else ""
    TechGroupCard(
        R.drawable.ic_radar,
        "Access Points Found",
        "${ordered.size} ${if (ordered.size == 1) "radio" else "radios"} in this network$alsoUsing",
        expanded,
        { expanded = !expanded },
    ) {
        if (ordered.size > 1) {
            Text(
                "Multiple access points can share the same Wi-Fi name. This doesn't necessarily mean they're all trusted.",
                style = MaterialTheme.typography.bodyMedium,
                color = Slate600,
                modifier = Modifier.padding(vertical = Spacing.xs),
            )
        }
        Spacer(Modifier.height(Spacing.xs))
        ordered.forEachIndexed { i, ap ->
            if (i > 0) HorizontalDivider(color = Divider, modifier = Modifier.padding(vertical = 2.dp))
            val connected = isConnected(ap)
            AccessPointRow(
                ap = ap,
                connected = connected,
                viewing = ap.bssid.equals(current.bssid, ignoreCase = true),
                notInScan = connected && scannedBssids != null && ap.bssid.lowercase() !in scannedBssids,
                onSelect = { onSelect(ap.bssid) },
            )
        }
        if (others.isNotEmpty()) {
            Spacer(Modifier.height(Spacing.m))
            Text("Also using this name", style = MaterialTheme.typography.titleSmall, color = Navy900)
            Text(
                "WAVE rated these differently, so they're listed as a separate network.",
                style = MaterialTheme.typography.bodySmall,
                color = Slate600,
                modifier = Modifier.padding(bottom = Spacing.xs),
            )
            others.forEach { row -> OtherNetworkRow(row, connectedBssid, onSelect = { onSelect(row.network.bssid) }) }
        }
    }
}

/** One same-name network rated differently: its verdict, radios and connection, tap to inspect it here. */
@Composable
private fun OtherNetworkRow(row: NearbyRow, connectedBssid: String?, onSelect: () -> Unit) {
    val n = row.network
    val radios = row.accessPoints.joinToString(", ") { ap ->
        ap.band.label + (ap.metrics?.channel?.takeIf { it > 0 }?.let { " · Ch $it" }.orEmpty())
    }
    val connected = connectedBssid != null && row.accessPoints.any { it.bssid.equals(connectedBssid, ignoreCase = true) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouch)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = "View this network", role = Role.Button, onClick = onSelect)
            .padding(horizontal = Spacing.s, vertical = Spacing.s)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (connected) RowBadge("Connected", VerifiedFg, VerifiedBg, Modifier.padding(bottom = 3.dp))
            Text(radios, style = MaterialTheme.typography.titleSmall, color = Navy900)
            Text(
                "${n.signal} dBm · ${n.security.label}",
                style = MaterialTheme.typography.bodySmall,
                color = Slate600,
            )
        }
        Spacer(Modifier.width(Spacing.s))
        VerdictChip(n.verdict, compact = true)
    }
}

private val ViewingTint = Color(0xFFE6F2FF)
private val ViewingBorder = Color(0xFF9CC9F0)

@Composable
private fun AccessPointRow(ap: NetworkUi, connected: Boolean, viewing: Boolean, notInScan: Boolean, onSelect: () -> Unit) {
    val channel = ap.metrics?.channel?.takeIf { it > 0 }?.let { " · Channel $it" }.orEmpty()
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouch)
            .clip(shape)
            .then(if (viewing) Modifier.background(ViewingTint, shape).border(1.dp, ViewingBorder, shape) else Modifier)
            .then(if (viewing) Modifier else Modifier.clickable(onClickLabel = "View this access point", role = Role.Button, onClick = onSelect))
            .padding(horizontal = Spacing.s, vertical = Spacing.s)
            .semantics(mergeDescendants = true) { if (viewing) selected = true },
        // Top-aligned so "Viewing" sits in the row's top-right corner.
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            if (connected) {
                RowBadge("Connected", VerifiedFg, VerifiedBg, Modifier.padding(bottom = 3.dp))
            }
            Text("${ap.band.label}$channel", style = MaterialTheme.typography.titleSmall, color = Navy900)
            Text(
                "${ap.signal} dBm · ${signalQuality(ap.signal).label} signal",
                style = MaterialTheme.typography.bodySmall,
                color = Slate600,
            )
            if (notInScan) {
                Text(
                    "Not seen in the latest scan. Readings come from your connection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = UnknownFg,
                )
            }
        }
        if (viewing) {
            Spacer(Modifier.width(Spacing.s))
            RowBadge("Viewing", Blue700, Color.White)
        }
    }
}

/** Small pill used for the "Connected" (left) and "Viewing" (top-right) indicators. */
@Composable
private fun RowBadge(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        modifier = modifier
            .background(bg, WaveShapes.pill)
            .padding(horizontal = Spacing.s, vertical = 1.dp),
    )
}

// ---- Technical details: four small expandable groups, all collapsed, one open at a time ----

private enum class TechGroup { CHECKS, IDENTITY, SIGNAL, RAW }

/**
 * Every technical reading, grouped so nobody has to read one long list:
 * 1. Verification checks (each check and its real result), 2. Network identity (SSID, BSSID, security),
 * 3. Signal & connection (signal, band, channel, frequency, width, Wi-Fi standard, last seen),
 * 4. Raw technical data (security flags, verdict and reason codes). Only one group opens at a time; opening one
 * grows the page (which scrolls) and never resizes the other cards.
 */
@Composable
private fun TechnicalDetails(network: NetworkUi) {
    var open by rememberSaveable { mutableStateOf<TechGroup?>(null) }
    val toggle: (TechGroup) -> Unit = { open = if (open == it) null else it }
    val metrics = metricRows(network).toMap()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Text(
            "Technical Details",
            style = MaterialTheme.typography.titleMedium,
            color = Navy900,
            modifier = Modifier.padding(horizontal = Spacing.xs).semantics { heading() },
        )
        if (network.checks.isNotEmpty()) {
            TechGroupCard(R.drawable.ic_shield_outline, "Verification Checks", checksSummary(network), open == TechGroup.CHECKS, { toggle(TechGroup.CHECKS) }) {
                VerdictCheckList(network)
            }
        }
        TechGroupCard(R.drawable.ic_wifi, "Network Identity", "Name, hardware address and security", open == TechGroup.IDENTITY, { toggle(TechGroup.IDENTITY) }) {
            // The access point being viewed only (it follows the Viewing selection); the others are in Access Points Found.
            DetailRow("SSID", network.ssid)
            DetailRow("BSSID", network.bssid, monospace = true)
            DetailRow("Security type", network.security.label, showDivider = false)
        }
        TechGroupCard(R.drawable.ic_radar, "Signal & Connection", "Signal strength, band and channel", open == TechGroup.SIGNAL, { toggle(TechGroup.SIGNAL) }) {
            val labels = listOf("Signal", "Band", "Channel", "Frequency", "Channel width", "Wi-Fi standard", "Last seen")
            labels.forEachIndexed { i, label ->
                metrics[label]?.let { DetailRow(label, it, showDivider = i != labels.lastIndex) }
            }
        }
        TechGroupCard(R.drawable.ic_storage, "Raw Technical Data", "Security flags and verdict codes", open == TechGroup.RAW, { toggle(TechGroup.RAW) }) {
            DetailRow(
                "Security flags",
                network.metrics?.capabilities?.ifBlank { "(none)" } ?: "Not reported",
                monospace = network.metrics != null,
                stacked = true,
            )
            DetailRow("Verdict", network.verdict.name, monospace = true, showDivider = network.reasons.isNotEmpty())
            if (network.reasons.isNotEmpty()) {
                DetailRow("Reason codes", network.reasons.joinToString("\n") { it.name }, monospace = true, stacked = true, showDivider = false)
            }
        }
    }
}

/** One compact group: icon tile, title, one-line description and a chevron; tapping toggles its content. */
@Composable
private fun TechGroupCard(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    WaveCard(Modifier.fillMaxWidth(), padding = Spacing.s) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClickLabel = if (expanded) "Hide $title" else "Show $title", role = Role.Button, onClick = onToggle)
                .padding(horizontal = Spacing.s, vertical = Spacing.xs)
                .semantics(mergeDescendants = true) { stateDescription = if (expanded) "Expanded" else "Collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon, tint = BrandIcon, background = Color(0xFFE6F2FF), size = 40.dp)
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Navy900, modifier = Modifier.semantics { heading() })
                Text(description, style = MaterialTheme.typography.bodySmall, color = Slate600)
            }
            Icon(
                painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                contentDescription = null,
                tint = Slate600,
                modifier = Modifier.size(24.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.s).padding(bottom = Spacing.xs), content = content)
        }
    }
}

/**
 * Centered modal shown before connecting to an Unknown or Warning network: a white card with 24dp corners and a
 * soft shadow, in the middle of the screen over Android's dimmed overlay. 20dp side margins (max 420dp wide) keep
 * it clear of the edges on small phones; on short screens the card scrolls instead of being cut off.
 */
@Composable
private fun ConnectConfirmDialog(
    network: NetworkUi,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
    suspects: List<Pair<NetworkUi, QrJoinAdvice.FakeReason>> = emptyList(),
    onReview: (String) -> Unit = {},
) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = Spacing.xl), contentAlignment = Alignment.Center) {
            ConnectConfirmContent(
                network,
                onCancel,
                onContinue,
                suspects = suspects,
                onReview = onReview,
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .shadow(16.dp, DialogShape, ambientColor = Color(0x33102A43), spotColor = Color(0x40102A43))
                    .background(Color.White, DialogShape)
                    .verticalScroll(rememberScrollState())
                    .padding(start = Spacing.l, end = Spacing.l, top = Spacing.l, bottom = Spacing.l),
            )
        }
    }
}

private val DialogShape = RoundedCornerShape(24.dp)

/**
 * The two sheets share one layout so they feel like one family; severity changes the mood, accent and actions.
 * Unknown: calm and informative (amber), "Continue Anyway" is the primary. Warning: red accent, the detected
 * indicators, and "Avoid Connection" as the primary. Neither claims an attack is confirmed.
 */
@Composable
private fun ConnectConfirmContent(
    network: NetworkUi,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    /** Suspicious same-name access points nearby. Non-empty (and this one not Warning) = the caution variant. */
    suspects: List<Pair<NetworkUi, QrJoinAdvice.FakeReason>> = emptyList(),
    onReview: (String) -> Unit = {},
) {
    val warning = network.verdict == Verdict.WARNING
    val caution = !warning && suspects.isNotEmpty()
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The art has transparent margins, so 124dp shows Wavey at about 110px of body, centered on top.
        // Caution isn't a verdict about this access point, so Wavey is worried rather than scared or confused.
        Wavey(if (caution) WaveyMood.UNCOMFORTABLE else waveyMoodFor(network.verdict), size = 124.dp)
        Spacer(Modifier.height(Spacing.xs))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { heading() }) {
            if (warning || caution) {
                Icon(painterResource(R.drawable.ic_warning), null, tint = if (warning) WarningFg else UnknownFg, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(Spacing.s))
            }
            Text(
                when {
                    warning -> "Potential Fake Wi-Fi Detected"
                    caution -> "Suspicious access point nearby"
                    else -> "This network isn't verified"
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (warning) WarningFg else Navy900,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(Spacing.m))
        // The network being joined stays in view.
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFFF2F7FD), RoundedCornerShape(16.dp))
                .padding(horizontal = Spacing.m, vertical = Spacing.s)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_wifi), null, tint = BrandIcon, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(Spacing.s))
            Text(
                network.ssid,
                style = MaterialTheme.typography.titleMedium,
                color = Navy900,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.s))
            VerdictChip(network.verdict, compact = true)
        }
        Spacer(Modifier.height(Spacing.m))
        Text(
            when {
                warning -> "This access point uses a familiar network name, but its details don't match WAVE's trusted records."
                caution -> "Another access point is using the name \"${network.ssid}\", and it doesn't look right. " +
                    "Android chooses which one to join, so check it first."
                else -> "WAVE can't confirm who operates this access point. It may be legitimate, but its identity hasn't been verified."
            },
            style = MaterialTheme.typography.bodyLarge,
            color = Slate600,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.l))

        if (warning && network.reasons.isNotEmpty()) {
            // Only what WAVE actually detected for this access point.
            Column(Modifier.fillMaxWidth()) {
                Text("What WAVE noticed", style = MaterialTheme.typography.titleSmall, color = Navy900)
                Spacer(Modifier.height(Spacing.xs))
                network.reasons.forEach { reason ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.Top) {
                        Icon(
                            painterResource(R.drawable.ic_warning_outline),
                            null,
                            tint = WarningFg,
                            modifier = Modifier.padding(top = 2.dp).size(18.dp),
                        )
                        Spacer(Modifier.width(Spacing.s))
                        Column(Modifier.weight(1f)) {
                            Text(reason.title, style = MaterialTheme.typography.bodyLarge, color = Navy900)
                            Text(reason.explanation, style = MaterialTheme.typography.bodyMedium, color = Slate600)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.m))
        }

        if (caution) {
            // Only the suspicious access points WAVE actually found, and why.
            Column(Modifier.fillMaxWidth()) {
                Text("What WAVE noticed", style = MaterialTheme.typography.titleSmall, color = Navy900)
                Spacer(Modifier.height(Spacing.xs))
                suspects.forEach { (ap, why) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.Top) {
                        Icon(
                            painterResource(R.drawable.ic_warning_outline),
                            null,
                            tint = UnknownFg,
                            modifier = Modifier.padding(top = 2.dp).size(18.dp),
                        )
                        Spacer(Modifier.width(Spacing.s))
                        Column(Modifier.weight(1f)) {
                            val channel = ap.metrics?.channel?.let { " · Channel $it" }.orEmpty()
                            Text("${ap.band.label}$channel", style = MaterialTheme.typography.bodyLarge, color = Navy900)
                            Text("It ${why.describe(network.ssid)}.", style = MaterialTheme.typography.bodyMedium, color = Slate600)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.m))
        }

        // One tinted note: amber advice for Unknown and Caution, red recommendation for Warning.
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (warning) WarningBg else UnknownBg, RoundedCornerShape(16.dp))
                .padding(Spacing.m),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                painterResource(R.drawable.ic_info),
                null,
                tint = if (warning) WarningFg else UnknownFg,
                modifier = Modifier.padding(top = 1.dp).size(20.dp),
            )
            Spacer(Modifier.width(Spacing.s))
            Text(
                when {
                    warning -> "Avoid connecting until you can verify this network with its administrator."
                    caution -> "Your phone may still join the suspicious one. While WAVE is running, it will warn you if that happens."
                    else -> "Avoid entering sensitive information on networks you don't trust."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Navy900,
            )
        }
        Spacer(Modifier.height(Spacing.xl))

        // One line per label. The longer label gets more of the row; on very narrow phones text shrinks a little
        // instead of wrapping.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            if (warning) {
                DialogButton("Avoid Connection", filled = true, onClick = onCancel, modifier = Modifier.weight(1f))
                DialogButton("Continue Anyway", filled = false, onClick = onContinue, modifier = Modifier.weight(1f))
            } else if (caution) {
                DialogButton("Review It", filled = false, onClick = { onReview(suspects.first().first.bssid) }, modifier = Modifier.weight(1f))
                DialogButton("Continue", filled = true, onClick = onContinue, modifier = Modifier.weight(1f))
            } else {
                DialogButton("Back", filled = false, onClick = onCancel, modifier = Modifier.weight(0.8f))
                DialogButton("Continue Anyway", filled = true, onClick = onContinue, modifier = Modifier.weight(1.2f))
            }
        }
    }
}

/** Pill button for the popup: same look as the app's primary / outlined buttons, with tighter side padding. */
@Composable
private fun DialogButton(text: String, filled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val padding = PaddingValues(horizontal = 12.dp)
    val label = @Composable {
        FitText(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (filled) Color.White else Blue700,
            textAlign = TextAlign.Center,
        )
    }
    if (filled) {
        Button(
            onClick = onClick,
            shape = WaveShapes.pill,
            colors = ButtonDefaults.buttonColors(containerColor = Blue700, contentColor = Color.White),
            contentPadding = padding,
            modifier = modifier.heightIn(min = ButtonHeight),
        ) { label() }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = WaveShapes.pill,
            border = BorderStroke(1.5.dp, Divider),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Blue700),
            contentPadding = padding,
            modifier = modifier.heightIn(min = ButtonHeight),
        ) { label() }
    }
}

/** Raw rows for "Technical details" toggles (Disconnect-now): SSID, every metric, verdict and reason codes. */
fun technicalRows(network: NetworkUi): List<Pair<String, String>> = buildList {
    add("SSID" to network.ssid)
    addAll(metricRows(network))
    network.connection?.let { addAll(connectionRows(it)) }
    network.metrics?.let { add("Security flags" to it.capabilities.ifBlank { "(none)" }) }
    add("Verdict" to network.verdict.name)
    if (network.reasons.isNotEmpty()) add("Reason codes" to network.reasons.joinToString("\n") { it.name })
}

// ---- Previews: verified, warning, unknown, loading ----

@Composable
private fun PreviewOf(state: DetailUiState) = WAVETheme {
    WaveBackground { DetailScreen(state, {}, {}) }
}

@Preview(showSystemUi = true, name = "Verified")
@Composable
private fun DetailVerifiedPreview() = PreviewOf(DetailUiState.Loaded(FakeFixtures.campus))

@Preview(showSystemUi = true, name = "Warning")
@Composable
private fun DetailWarningPreview() = PreviewOf(DetailUiState.Loaded(FakeFixtures.twin))

@Preview(showSystemUi = true, name = "Unknown")
@Composable
private fun DetailUnknownPreview() = PreviewOf(DetailUiState.Loaded(FakeFixtures.library))

@Preview(showSystemUi = true, name = "Loading")
@Composable
private fun DetailLoadingPreview() = PreviewOf(DetailUiState.Loading)

/** The modal card on the dimmed overlay, as it appears over Network details. */
@Composable
private fun ConnectDialogPreviewOf(network: NetworkUi) = WAVETheme {
    Box(Modifier.background(Color(0x99000000)).padding(20.dp), contentAlignment = Alignment.Center) {
        ConnectConfirmContent(
            network,
            {},
            {},
            Modifier.background(Color.White, DialogShape).padding(Spacing.l),
        )
    }
}

@Preview(showBackground = true, name = "Connect popup: Unknown", widthDp = 380, heightDp = 760)
@Composable
private fun ConnectUnknownDialogPreview() = ConnectDialogPreviewOf(FakeFixtures.library)

@Preview(showBackground = true, name = "Connect popup: Caution (suspicious copy nearby)", widthDp = 380, heightDp = 900)
@Composable
private fun ConnectCautionDialogPreview() = WAVETheme {
    Box(Modifier.background(Color(0x99000000)).padding(20.dp), contentAlignment = Alignment.Center) {
        ConnectConfirmContent(
            FakeFixtures.campus,
            {},
            {},
            suspects = listOf(FakeFixtures.twin to QrJoinAdvice.FakeReason.REGISTRY),
            modifier = Modifier.background(Color.White, DialogShape).padding(Spacing.l),
        )
    }
}

@Preview(showBackground = true, name = "Connect popup: Warning", widthDp = 380, heightDp = 900)
@Composable
private fun ConnectWarningDialogPreview() = ConnectDialogPreviewOf(FakeFixtures.twin)
