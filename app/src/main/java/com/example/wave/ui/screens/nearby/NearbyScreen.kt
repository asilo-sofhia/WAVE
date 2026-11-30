package com.example.wave.ui.screens.nearby

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.wave.R
import com.example.wave.data.LocationPermissionGate
import com.example.wave.data.RegistryRepository
import com.example.wave.data.RegistryState
import com.example.wave.data.registryOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import com.example.wave.data.ScanRepository
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.di.AppContainer
import com.example.wave.domain.RegistryClassifier
import com.example.wave.model.NetworkUi
import com.example.wave.model.RegistryInfo
import com.example.wave.model.ScanResult
import com.example.wave.model.Verdict
import com.example.wave.ui.components.NetworkRow
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SectionHeader
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.components.rememberNowMillis
import com.example.wave.ui.components.timeAgo
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.BrandIcon
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.NeutralFg
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.ui.theme.WaveShapes
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ---- State ----

sealed interface NearbyUiState {
    data object Loading : NearbyUiState
    data object NeedsPermission : NearbyUiState
    data object Empty : NearbyUiState
    data class Loaded(val result: ScanResult) : NearbyUiState
}

/** Each time a different registry version takes over (not the version already there when collecting starts). */
internal fun registryVersionChanges(state: Flow<RegistryState>): Flow<Int?> =
    state.map { it.registryOrNull?.version }.distinctUntilChanged().drop(1)

class NearbyViewModel(
    private val repo: ScanRepository,
    permission: LocationPermissionGate,
    private val registry: RegistryRepository? = null,
) : ViewModel() {
    private val scan = MutableStateFlow<ScanResult?>(null)
    private var job: Job? = null

    val state: StateFlow<NearbyUiState> = combine(permission.granted, scan) { granted, result ->
        when {
            !granted -> NearbyUiState.NeedsPermission
            result == null -> NearbyUiState.Loading
            result.networks.isEmpty() -> NearbyUiState.Empty
            else -> NearbyUiState.Loaded(result)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NearbyUiState.Loading)

    init {
        viewModelScope.launch {
            permission.granted.collect { granted -> if (granted && scan.value == null) refresh() }
        }
        // A new registry (downloaded, or a newer saved copy) re-judges the list that's on screen.
        registry?.let { r ->
            viewModelScope.launch {
                registryVersionChanges(r.state).collect { if (scan.value != null) rescan() }
            }
        }
    }

    /** Scan and judge again, keeping the current list on screen until the new one is ready. */
    private fun rescan() {
        job?.cancel()
        job = viewModelScope.launch { scan.value = repo.scanNearby() }
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            scan.value = null
            scan.value = repo.scanNearby()
        }
        // Also ask the server for a newer registry (at most once a minute); if one lands, the list is re-judged.
        registry?.let { viewModelScope.launch { it.refresh() } }
    }
}

/**
 * The two list sections. [known]: networks WAVE knows from the signed registry (Verified) and fake copies of
 * their names (Warning, kept right under the real one). [available]: everything else (Unknown). Order is kept.
 */
data class NearbySections(val known: List<NearbyRow>, val available: List<NearbyRow>) {
    companion object {
        fun of(rows: List<NearbyRow>): NearbySections {
            val (known, available) = rows.partition { it.network.verdict != Verdict.UNKNOWN }
            return NearbySections(known, available)
        }
    }
}

@Composable
private fun EmptySectionText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Slate600, modifier = Modifier.padding(horizontal = Spacing.xs))
}

/** One list row: the strongest access point stands for every access point in [accessPoints]. */
data class NearbyRow(val network: NetworkUi, val accessPoints: List<NetworkUi>)

/**
 * One row per network instead of per radio: a router's 2.4/5 GHz radios or mesh nodes collapse into one row.
 * Grouped by name + verdict + security, so an evil twin (different verdict) or a same-name network with other
 * security always keeps its own row. Hidden networks are never merged. Keeps the list order.
 */
fun groupRows(networks: List<NetworkUi>): List<NearbyRow> =
    networks
        .groupBy { n -> if (n.ssid == RegistryClassifier.HIDDEN_NAME) n.bssid else "${n.ssid}|${n.verdict}|${n.security}" }
        .values
        .map { aps -> aps.sortedByDescending { it.signal }.let { NearbyRow(it.first(), it) } }

/**
 * The note under a row. A WARNING that shares its name with a verified network is the classic evil twin,
 * so it gets the mockup's line; otherwise the first reason.
 */
fun noteFor(network: NetworkUi, all: List<NetworkUi>): String? = when {
    network.verdict != Verdict.WARNING -> null
    all.any { it.verdict == Verdict.VERIFIED && it.ssid == network.ssid } -> "Same name, different access point"
    else -> network.reasons.firstOrNull()?.title
}

// ---- Route ----

@Composable
fun NearbyRoute(
    container: AppContainer,
    onOpenNetwork: (bssid: String) -> Unit,
    onNeedPermission: () -> Unit,
    onOpenTools: () -> Unit = {},
) {
    val vm = waveViewModel { NearbyViewModel(container.scanRepository, container.locationPermission, container.registryRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    NearbyScreen(
        state = state,
        onRefresh = vm::refresh,
        onOpenNetwork = onOpenNetwork,
        onNeedPermission = onNeedPermission,
        onOpenTools = onOpenTools,
    )
}

// ---- Screen (layout follows docs/mockups/3 - Wifi Screen.png; one page, only the list area scrolls if needed) ----

@Composable
fun NearbyScreen(
    state: NearbyUiState,
    onRefresh: () -> Unit,
    onOpenNetwork: (String) -> Unit,
    onNeedPermission: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTools: () -> Unit = {},
) {
    Column(modifier.fillMaxSize()) {
        // One way to scan again: the Refresh in the summary card (as in mockup 3), so no top-bar refresh icon.
        // "Admin" leads to place-admin registration first; the admin tools (Wi-Fi radar, Manage registry) open
        // only once this phone holds an approved admin ID card.
        WaveTopBar(
            title = "Nearby Networks",
            actions = {
                Row(
                    Modifier
                        .padding(end = Spacing.xs)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(onClickLabel = "Open admin access", role = Role.Button, onClick = onOpenTools)
                        .semantics(mergeDescendants = true) { contentDescription = "Admin access" }
                        .padding(horizontal = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_shield_lock), contentDescription = null, tint = Navy900, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Admin", style = MaterialTheme.typography.labelLarge, color = Navy900)
                }
            },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = Spacing.gutter),
        ) {
            SummaryCard(state, onRefresh)
            Spacer(Modifier.height(Spacing.s))
            when (state) {
                NearbyUiState.NeedsPermission -> PermissionCard(onNeedPermission)
                NearbyUiState.Empty -> {
                    Spacer(Modifier.height(Spacing.s))
                    Text(
                        "No Wi-Fi networks nearby. Move closer to an access point and scan again.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Slate600,
                    )
                }
                NearbyUiState.Loading -> {
                    SectionHeader("Available networks", Modifier.padding(top = Spacing.s))
                    Spacer(Modifier.height(Spacing.s))
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) { repeat(4) { SkeletonRow() } }
                }
                is NearbyUiState.Loaded -> {
                    val sections = remember(state.result) { NearbySections.of(groupRows(state.result.networks)) }
                    val row: @Composable (NearbyRow) -> Unit = { r ->
                        NetworkRow(
                            network = r.network,
                            onClick = { onOpenNetwork(r.network.bssid) },
                            note = noteFor(r.network, state.result.networks),
                            accessPoints = r.accessPoints,
                        )
                    }
                    RegistryLine(state.result.registry)
                    Spacer(Modifier.height(Spacing.xs))
                    // The page itself never scrolls; on very short screens only this list (with its headers) does.
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                        contentPadding = PaddingValues(top = 2.dp, bottom = Spacing.s),
                    ) {
                        // Known: on the signed registry (Verified), plus fakes copying those names (Warning).
                        // Hidden while no registry is loaded: the registry line above already explains why.
                        if (state.result.registry.loaded || sections.known.isNotEmpty()) {
                            item(key = "header-known") {
                                SectionHeader(
                                    "Known networks",
                                    Modifier.semantics { heading() },
                                    trailing = plural(sections.known.size, "result"),
                                )
                            }
                            if (sections.known.isEmpty()) {
                                item(key = "empty-known") { EmptySectionText("None of the networks around you are on the registry.") }
                            }
                            items(sections.known, key = { it.network.bssid }) { row(it) }
                        }
                        item(key = "header-available") {
                            SectionHeader(
                                "Available networks",
                                Modifier.padding(top = Spacing.xs).semantics { heading() },
                                trailing = plural(sections.available.size, "result"),
                            )
                        }
                        if (sections.available.isEmpty()) {
                            item(key = "empty-available") { EmptySectionText("No other networks nearby.") }
                        }
                        items(sections.available, key = { it.network.bssid }) { row(it) }
                    }
                }
            }
        }
    }
}

/** "1 network", "4 networks". */
private fun plural(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

/** Glass card: white Wi-Fi circle, "N networks found", "Last scanned just now", blue Refresh. */
@Composable
private fun SummaryCard(state: NearbyUiState, onRefresh: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    val (title, subtitle) = when (state) {
        NearbyUiState.Loading -> "Scanning…" to "Checking each network against the registry."
        NearbyUiState.NeedsPermission -> "Location is off" to "Needed to list nearby Wi-Fi."
        NearbyUiState.Empty -> "No networks found" to "Last scanned just now"
        is NearbyUiState.Loaded -> "${plural(groupRows(state.result.networks).size, "network")} found" to
            "Last scanned ${timeAgo(state.result.scannedAtMillis, rememberNowMillis())}"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(Color(0x80FFFFFF), Color(0x4DFFFFFF))), shape)
            .border(1.5.dp, Color.White.copy(alpha = 0.85f), shape)
            .padding(horizontal = 14.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // White circle with a soft halo ring and the blue Wi-Fi mark.
        Box(
            Modifier
                .size(58.dp)
                .background(Color.White.copy(alpha = 0.45f), CircleShape)
                .padding(5.dp)
                .shadow(6.dp, CircleShape, spotColor = Color(0x553B82C4))
                .background(Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (state == NearbyUiState.Loading) {
                CircularProgressIndicator(color = BrandIcon, strokeWidth = 2.5.dp, modifier = Modifier.size(44.dp))
            }
            Icon(painterResource(R.drawable.ic_wifi), null, tint = BrandIcon, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(Spacing.l))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Navy900)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Slate600)
        }
        if (state is NearbyUiState.Loaded || state is NearbyUiState.Empty) {
            Text(
                "Refresh",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = RefreshBlue,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onRefresh)
                    .padding(horizontal = Spacing.s, vertical = 14.dp),
            )
        }
    }
}

private val RefreshBlue = Color(0xFF0A66D9) // 5.3:1 on white

@Composable
private fun RegistryLine(registry: RegistryInfo) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.xs).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Gray (neutral) when no registry is loaded: nothing can be Verified yet.
        Icon(
            painterResource(R.drawable.ic_database),
            null,
            tint = if (registry.loaded) VerifiedFg else NeutralFg,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(Spacing.s))
        Text(
            if (registry.loaded) "Using ${registry.source}" else "No school registry yet, so networks can't be verified",
            style = MaterialTheme.typography.bodyMedium,
            color = Slate600,
            modifier = Modifier.weight(1f),
        )
        if (registry.loaded) {
            Text(
                "Updated ${registry.updatedAt}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = VerifiedFg,
            )
        }
    }
}

@Composable
private fun PermissionCard(onNeedPermission: () -> Unit) {
    WaveCard(Modifier.fillMaxWidth()) {
        Text(
            "WAVE needs location access to list nearby Wi-Fi. Your location never leaves your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = Navy900,
        )
        Spacer(Modifier.height(Spacing.l))
        PrimaryButton("Allow location", onClick = onNeedPermission, icon = R.drawable.ic_location)
    }
}

@Composable
private fun SkeletonRow() {
    val alpha = rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeleton-alpha",
    )
    WaveCard(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Loading network" },
        color = Color.White,
        padding = 14.dp,
    ) {
        Row(Modifier.alpha(alpha.value), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(48.dp).background(Divider, RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Spacer(Modifier.size(width = 150.dp, height = 14.dp).background(Divider, WaveShapes.pill))
                Spacer(Modifier.size(width = 110.dp, height = 12.dp).background(Divider, WaveShapes.pill))
            }
        }
    }
}

// ---- Previews: verified, warning, unknown, loading (+ permission, empty) ----

@Composable
private fun PreviewOf(state: NearbyUiState) = WAVETheme {
    WaveBackground { NearbyScreen(state, {}, {}, {}) }
}

private fun loaded(vararg n: NetworkUi) =
    NearbyUiState.Loaded(ScanResult(n.toList(), FakeFixtures.registry, System.currentTimeMillis()))

@Preview(showSystemUi = true, name = "Mockup list (verified, warning, unknown)")
@Composable
private fun NearbyMockupPreview() =
    PreviewOf(loaded(FakeFixtures.campus, FakeFixtures.twin, FakeFixtures.library, FakeFixtures.lab))

@Preview(showSystemUi = true, name = "Verified (all safe)")
@Composable
private fun NearbyVerifiedPreview() = PreviewOf(loaded(FakeFixtures.campus, FakeFixtures.lab))

@Preview(showSystemUi = true, name = "Unknown only")
@Composable
private fun NearbyUnknownPreview() = PreviewOf(loaded(FakeFixtures.library, FakeFixtures.cafe))

@Preview(showSystemUi = true, name = "Loading")
@Composable
private fun NearbyLoadingPreview() = PreviewOf(NearbyUiState.Loading)

@Preview(showSystemUi = true, name = "Needs permission")
@Composable
private fun NearbyPermissionPreview() = PreviewOf(NearbyUiState.NeedsPermission)

@Preview(showSystemUi = true, name = "Empty")
@Composable
private fun NearbyEmptyPreview() = PreviewOf(NearbyUiState.Empty)
