package com.example.wave.ui.screens.tools

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.wave.R
import com.example.wave.model.WarningReason
import com.example.wave.data.RegistryState
import kotlinx.coroutines.flow.drop
import com.example.wave.data.registryOrNull
import com.example.wave.model.Verdict
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import com.example.wave.data.LocationPermissionGate
import com.example.wave.data.ScanRepository
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.di.AppContainer
import com.example.wave.model.NetworkUi
import com.example.wave.model.signalQuality
import com.example.wave.ui.components.FitText
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SectionHeader
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.components.style
import com.example.wave.ui.screens.nearby.groupRows
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.BrandIcon
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.ui.theme.WaveShapes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---- State ----

sealed interface RadarUiState {
    data object Loading : RadarUiState
    data object NeedsPermission : RadarUiState

    /**
     * One entry per network (a router's radios are merged), strongest first. [radios]: each entry's BSSID -> the
     * BSSIDs of all its radios, to tell whether the admin approved or blocked the network.
     */
    data class Loaded(val networks: List<NetworkUi>, val radios: Map<String, List<String>> = emptyMap()) : RadarUiState
}

class RadarViewModel(
    private val repo: ScanRepository,
    permission: LocationPermissionGate,
    /** The trusted lists: when they change (e.g. a list was just published), the dots are checked again. */
    registry: StateFlow<RegistryState>? = null,
) : ViewModel() {
    private val networks = MutableStateFlow<RadarUiState.Loaded?>(null)

    val state: StateFlow<RadarUiState> = combine(permission.granted, networks) { granted, loaded ->
        when {
            !granted -> RadarUiState.NeedsPermission
            loaded == null -> RadarUiState.Loading
            else -> loaded
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RadarUiState.Loading)

    init {
        viewModelScope.launch {
            permission.granted.collect { granted -> if (granted && networks.value == null) scan() }
        }
        if (registry != null) {
            viewModelScope.launch {
                registry.drop(1).collect { if (networks.value != null) scan() }
            }
        }
    }

    private fun scan() = viewModelScope.launch {
        val rows = groupRows(repo.scanNearby().networks).sortedByDescending { it.network.signal }
        networks.value = RadarUiState.Loaded(
            rows.map { it.network },
            rows.associate { row -> row.network.bssid to row.accessPoints.map { it.bssid } },
        )
    }
}

// ---- Route ----

@Composable
fun RadarRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenNetwork: (bssid: String) -> Unit,
    onNeedPermission: () -> Unit,
) {
    val vm = waveViewModel { RadarViewModel(container.scanRepository, container.locationPermission, container.registryRepository.state) }
    val state by vm.state.collectAsStateWithLifecycle()
    // The logged-in place's list (as Manage registry and Admin Scan read it); only read here.
    val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
    val list = saved.activeId?.let { container.savedPlaces.session(it) }?.draft
    val draftFlow = remember(list) { list?.draft ?: MutableStateFlow(null) }
    val draft by draftFlow.collectAsStateWithLifecycle()
    LaunchedEffect(list) {
        if (list != null && list.draft.value == null) {
            runCatching { list.load(container.registryRepository.state.value.registryOrNull) }
        }
    }
    val loaded = state as? RadarUiState.Loaded
    val decisions = loaded?.networks.orEmpty().associate { n ->
        n.bssid to draftStatus(draft, loaded?.radios?.get(n.bssid) ?: listOf(n.bssid))
    }
    RadarScreen(state, onBack, onOpenNetwork, onNeedPermission, decisions = decisions, blockedBy = container.blockedBy)
}

// ---- Screen ----

@Composable
fun RadarScreen(
    state: RadarUiState,
    onBack: () -> Unit,
    onOpenNetwork: (bssid: String) -> Unit,
    onNeedPermission: () -> Unit,
    modifier: Modifier = Modifier,
    /** The admin's decision per network (by its BSSID in the list): Approved / Blocked show as pills. */
    decisions: Map<String, DraftStatus> = emptyMap(),
    /** Which lists block an access point, by name ("WAVE" for the campus list). */
    blockedBy: (bssid: String) -> List<String> = { emptyList() },
) {
    // The dot the admin tapped: its name shows under the radar and its row is outlined.
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Wi-Fi radar", onBack = onBack)
        Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = Spacing.gutter)) {
            val networks = (state as? RadarUiState.Loaded)?.networks.orEmpty()
            Radar(
                networks = networks,
                scanning = state == RadarUiState.Loading,
                selected = selected,
                onTapDot = { bssid -> selected = if (selected == bssid) null else bssid },
                modifier = Modifier.fillMaxWidth(0.82f).align(Alignment.CenterHorizontally),
            )
            val picked = networks.firstOrNull { it.bssid == selected }
            if (picked != null) {
                // Which network the tapped dot is.
                Row(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = Spacing.s)
                        .background(Color.White, WaveShapes.pill)
                        .padding(horizontal = Spacing.m, vertical = 6.dp)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).background(dotColor(picked.verdict), CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${picked.ssid} · ${verdictLabel(picked, decisions[picked.bssid] ?: DraftStatus.NEW, blockedBy(picked.bssid))} · ${picked.signal} dBm",
                        style = MaterialTheme.typography.labelLarge,
                        color = Navy900,
                    )
                }
            } else {
                Text(
                    "Inner rings show stronger signals. Tap a dot to see its network.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Slate600,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.s),
                )
            }
            Legend(Modifier.align(Alignment.CenterHorizontally).padding(top = Spacing.s, bottom = Spacing.l))
            when (state) {
                RadarUiState.NeedsPermission -> WaveCard(Modifier.fillMaxWidth()) {
                    Text(
                        "WAVE needs location access to see nearby Wi-Fi. Your location never leaves your phone.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Navy900,
                    )
                    Spacer(Modifier.height(Spacing.l))
                    PrimaryButton("Allow location", onClick = onNeedPermission, icon = R.drawable.ic_location)
                }
                RadarUiState.Loading -> Box(Modifier.fillMaxWidth().padding(top = Spacing.l), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                is RadarUiState.Loaded -> {
                    SectionHeader(
                        "Nearby networks",
                        Modifier.semantics { heading() },
                        trailing = if (networks.size == 1) "1 result" else "${networks.size} results",
                    )
                    Spacer(Modifier.height(Spacing.s))
                    // Only the list scrolls, and only when there are many networks.
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                        contentPadding = PaddingValues(bottom = Spacing.l),
                    ) {
                        items(networks, key = { it.bssid }) { n ->
                            RadarRow(
                                n,
                                decision = decisions[n.bssid] ?: DraftStatus.NEW,
                                highlighted = n.bssid == selected,
                                blockedBy = blockedBy(n.bssid),
                                onScan = { onOpenNetwork(n.bssid) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rings around the phone with a turning sweep. Each network is a dot in its verdict colour: the stronger the
 * signal, the closer to the centre. The angle is fixed per access point so dots don't jump between scans.
 */
@Composable
private fun Radar(
    networks: List<NetworkUi>,
    scanning: Boolean,
    modifier: Modifier = Modifier,
    selected: String? = null,
    onTapDot: (bssid: String) -> Unit = {},
) {
    val sweep = rememberSweepAngle()
    BoxWithConstraints(
        modifier
            .aspectRatio(1f)
            .clearAndSetSemantics {
                contentDescription = if (scanning) "Radar, scanning" else "Radar showing ${networks.size} networks"
            },
        contentAlignment = Alignment.Center,
    ) {
        val centre = maxWidth * 0.22f
        val density = LocalDensity.current
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(networks) {
                    // The nearest dot within a finger's reach (24dp) of the tap.
                    detectTapGestures { tap ->
                        val r = size.width.coerceAtMost(size.height) / 2f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val reach = with(density) { 24.dp.toPx() }
                        networks
                            .map { it to dotPosition(it, r, c) }
                            .minByOrNull { (_, p) -> (p - tap).getDistance() }
                            ?.takeIf { (_, p) -> (p - tap).getDistance() <= reach }
                            ?.let { (n, _) -> onTapDot(n.bssid) }
                    }
                },
        ) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(Color.White.copy(alpha = 0.55f), r, c)
            // Sweep: a soft wedge that fades out behind the leading edge.
            rotate(sweep.value, c) {
                drawArc(
                    Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.84f to Color.Transparent,
                        1f to BrandIcon.copy(alpha = 0.35f),
                        center = c,
                    ),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = true,
                    topLeft = Offset(c.x - r, c.y - r),
                    size = Size(r * 2, r * 2),
                )
            }
            listOf(0.40f, 0.60f, 0.80f, 1f).forEach { f ->
                drawCircle(BrandIcon.copy(alpha = if (f == 1f) 0.9f else 0.55f), r * f - 1.dp.toPx(), c, style = Stroke(width = 1.5.dp.toPx()))
            }
            networks.forEach { n ->
                val p = dotPosition(n, r, c)
                if (n.bssid == selected) {
                    drawCircle(Blue700.copy(alpha = 0.18f), 14.dp.toPx(), p)
                    drawCircle(Blue700, 11.dp.toPx(), p, style = Stroke(width = 2.dp.toPx()))
                }
                drawCircle(Color.White, 7.dp.toPx(), p)
                drawCircle(dotColor(n.verdict), 5.dp.toPx(), p)
            }
        }
        Box(
            Modifier
                .size(centre)
                .shadow(8.dp, CircleShape, spotColor = Color(0x553B82C4))
                .background(Color.White, CircleShape)
                .border(2.dp, BrandIcon.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_phone), contentDescription = null, tint = Blue700, modifier = Modifier.size(centre * 0.5f))
        }
    }
}

/** Where a network's dot sits: -30 dBm (very strong) just outside the phone, -90 dBm on the outer ring; the angle
 * is fixed per access point so dots don't jump between scans. */
private fun dotPosition(n: NetworkUi, r: Float, c: Offset): Offset {
    val strength = ((-n.signal - 30) / 60f).coerceIn(0f, 1f)
    val dist = r * (0.30f + 0.66f * strength)
    val angle = Math.toRadians(((n.bssid.hashCode() and 0x7fffffff) % 360).toDouble())
    return Offset(c.x + dist * Math.cos(angle).toFloat(), c.y + dist * Math.sin(angle).toFloat())
}

/**
 * The network's one label: what WAVE users see, and for Verified / Warning also why:
 * - the admin's own published decision: "approved by you" / "blocked by you";
 * - another place's block: "blocked by an admin";
 * - any other Warning (a trusted name with a different access point, security, made-up address or odd signal):
 *   "possible evil twin", the same words as everywhere in WAVE.
 */
private fun verdictLabel(network: NetworkUi, decision: DraftStatus, blockedBy: List<String> = emptyList()): String = when {
    decision == DraftStatus.APPROVED && network.verdict == Verdict.VERIFIED -> "Verified · approved by you"
    network.verdict != Verdict.WARNING -> network.verdict.style().label
    decision == DraftStatus.BLOCKED -> "Warning · blocked by you"
    WarningReason.BLOCKED_BY_ADMIN in network.reasons ->
        if (blockedBy.isEmpty()) "Warning · blocked by an admin" else "Warning · blocked by ${blockedBy.joinToString(" and ")}"
    else -> "Warning · possible evil twin"
}

@Composable
private fun SmallPill(text: String, fg: Color, bg: Color, border: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = fg,
        modifier = Modifier
            .background(bg, WaveShapes.pill)
            .then(if (border != null) Modifier.border(1.dp, border, WaveShapes.pill) else Modifier)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** What the dot colours mean (the registry check, as on Nearby Networks). */
@Composable
private fun Legend(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
        listOf(Verdict.VERIFIED, Verdict.UNKNOWN, Verdict.WARNING).forEach { v ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(dotColor(v), CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(v.style().label, style = MaterialTheme.typography.labelMedium, color = Navy900)
            }
        }
    }
}

/** 0..360 turning every 3 s; still when animations are off (and in previews). */
@Composable
private fun rememberSweepAngle(): State<Float> {
    val still = remember { mutableFloatStateOf(300f) }
    if (LocalInspectionMode.current) return still
    val context = LocalContext.current
    val motion = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
    if (!motion) return still
    return rememberInfiniteTransition(label = "radar").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart),
        label = "radar-sweep",
    )
}

/** Name + "Verified · Strong" and a blue "Scan" pill that opens the network's check. */
@Composable
private fun RadarRow(
    network: NetworkUi,
    onScan: () -> Unit,
    decision: DraftStatus = DraftStatus.NEW,
    highlighted: Boolean = false,
    /** The lists that block this network, by name (when it's blocked by someone else's list). */
    blockedBy: List<String> = emptyList(),
) {
    val style = network.verdict.style()
    val shape = RoundedCornerShape(18.dp)
    WaveCard(
        Modifier.fillMaxWidth().then(if (highlighted) Modifier.border(2.dp, Blue700, shape) else Modifier),
        color = Color.White,
        shape = shape,
        padding = 0.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = Spacing.l, end = Spacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                FitText(
                    network.ssid,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = Navy900,
                )
                Spacer(Modifier.height(3.dp))
                // One label per network: what WAVE users see (same colour as its dot and the legend). The admin's
                // decision appears only while it isn't published yet; once published, the label already shows it.
                val unpublished = when (decision) {
                    DraftStatus.APPROVED -> if (network.verdict != Verdict.VERIFIED) "Approved · publish to apply" else null
                    DraftStatus.BLOCKED -> if (network.verdict != Verdict.WARNING) "Blocked · publish to apply" else null
                    DraftStatus.NEW -> null
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallPill(verdictLabel(network, decision, blockedBy), style.fg, style.bg)
                    Text("${signalQuality(network.signal).label} · ${network.signal} dBm", style = MaterialTheme.typography.bodySmall, color = Slate600)
                }
                if (unpublished != null) {
                    Spacer(Modifier.height(4.dp))
                    val d = decision.style()
                    SmallPill(unpublished, d.fg, Color.White, border = d.fg)
                }
            }
            Spacer(Modifier.width(Spacing.s))
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(WaveShapes.pill)
                    .clickable(onClickLabel = "Check ${network.ssid}", role = Role.Button, onClick = onScan),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Scan",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    modifier = Modifier
                        .background(Blue700, WaveShapes.pill)
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                )
            }
        }
    }
}

// ---- Previews: verified, warning, unknown (one radar), loading, permission ----

@Composable
private fun PreviewOf(state: RadarUiState) = WAVETheme { WaveBackground { RadarScreen(state, {}, {}, {}) } }

@Preview(showSystemUi = true, name = "Loaded (verified, warning, unknown)")
@Composable
private fun RadarLoadedPreview() = PreviewOf(RadarUiState.Loaded(listOf(FakeFixtures.campus, FakeFixtures.twin, FakeFixtures.library)))

@Preview(showSystemUi = true, name = "Loading")
@Composable
private fun RadarLoadingPreview() = PreviewOf(RadarUiState.Loading)

@Preview(showSystemUi = true, name = "Needs permission")
@Composable
private fun RadarPermissionPreview() = PreviewOf(RadarUiState.NeedsPermission)

/**
 * Radar dot colours. Unknown uses a bright yellow: the amber text colour (UnknownFg) looks brown as a small dot.
 * Text and pills keep the darker amber for contrast; the dots sit on a white ring, and the legend names each colour.
 */
private fun dotColor(v: Verdict): Color = if (v == Verdict.UNKNOWN) UnknownDot else v.style().fg

private val UnknownDot = Color(0xFFF5B800)
