package com.example.wave.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.wave.R
import com.example.wave.ui.components.WaveAlertDialog
import androidx.compose.runtime.LaunchedEffect
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.Wavey
import com.example.wave.model.WaveyMood
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import com.example.wave.data.ScanRepository
import com.example.wave.data.admin.RegistryDraft
import com.example.wave.data.admin.RegistryDraftStore
import com.example.wave.data.admin.SignalTracker
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.data.registryOrNull
import com.example.wave.di.AppContainer
import com.example.wave.domain.RegistryClassifier
import com.example.wave.model.NetworkUi
import com.example.wave.model.Registry
import com.example.wave.ui.components.AccessPointsCard
import com.example.wave.ui.components.ConnectionCard
import com.example.wave.ui.components.NetworkMetricsCard
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.StatusPill
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveScreen
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

// ---- State ----

sealed interface AdminScanUiState {
    data object NotFound : AdminScanUiState

    /** [accessPoints]: every radio broadcasting this name (incl. [network]). [draft] is null while it loads. */
    data class Loaded(
        val network: NetworkUi,
        val accessPoints: List<NetworkUi>,
        val draft: RegistryDraft?,
        val message: String? = null,
        /** Names the place whose list Approve / Block write to. */
        val placeLabel: String? = null,
        /** Why Approve / Block are off: there is no list to write to. */
        val lockedReason: String? = null,
    ) : AdminScanUiState
}

/**
 * The admin's view of one scanned network: its raw details only, no comparison with the registry (the admin is
 * deciding what goes in it). Approve / Block write to the admin's list. The user's Network details is unchanged.
 */
class AdminScanViewModel(
    private val repo: ScanRepository,
    bssid: String,
    /** The logged-in place's list, or null when no place is logged in. */
    private val draftStore: RegistryDraftStore?,
    private val tracker: SignalTracker,
    currentRegistry: () -> Registry?,
) : ViewModel() {
    private val snapshot = repo.findNetwork(bssid)
    private val message = MutableStateFlow<String?>(null)
    private val locked = if (draftStore == null) NO_PLACE_REASON else null

    val state: StateFlow<AdminScanUiState> =
        combine(repo.connection, draftStore?.draft ?: MutableStateFlow(null), message) { connected, draft, msg ->
            val network = connected?.takeIf { it.bssid.equals(bssid, ignoreCase = true) } ?: snapshot
            if (network == null) AdminScanUiState.NotFound
            else AdminScanUiState.Loaded(network, aps(network), draft, msg, lockedReason = locked)
        }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            snapshot?.let { AdminScanUiState.Loaded(it, aps(it), draftStore?.draft?.value, lockedReason = locked) }
                ?: AdminScanUiState.NotFound,
        )

    init {
        viewModelScope.launch { draftStore?.load(currentRegistry()) }
        // What this screen shows counts towards each radio's normal signal range, like a radar pass.
        snapshot?.let { n -> aps(n).forEach { tracker.record(it.bssid.lowercase(Locale.ROOT), it.signal) } }
    }

    fun approve() {
        val store = draftStore ?: return
        val loaded = state.value as? AdminScanUiState.Loaded ?: return
        val rows = reviewAps(loaded.accessPoints, tracker::range)
        val targets = adminApproveTargets(rows)
        viewModelScope.launch {
            store.update { it.approve(approvalsFor(loaded.network, rows, targets, building = "")) }
            message.value = "Approved ${targets.size} access point${if (targets.size == 1) "" else "s"}. It's in Manage registry."
        }
    }

    fun block(reason: String) {
        val store = draftStore ?: return
        val loaded = state.value as? AdminScanUiState.Loaded ?: return
        val targets = adminBlockTargets(reviewAps(loaded.accessPoints, tracker::range))
        val name = loaded.network.ssid.takeUnless { it == RegistryClassifier.HIDDEN_NAME }.orEmpty()
        viewModelScope.launch {
            store.update { d -> targets.fold(d) { acc, b -> acc.block(b, name, reason) } }
            message.value = "Blocked ${targets.size} access point${if (targets.size == 1) "" else "s"}. It's in Manage registry."
        }
    }

    /** Takes the network's radios off the block list (it becomes New again). */
    fun unblock() {
        val store = draftStore ?: return
        val loaded = state.value as? AdminScanUiState.Loaded ?: return
        val targets = adminBlockTargets(reviewAps(loaded.accessPoints, tracker::range))
        viewModelScope.launch {
            store.update { it.removeAll(targets) }
            message.value = "Unblocked ${targets.size} access point${if (targets.size == 1) "" else "s"}."
        }
    }

    private fun aps(n: NetworkUi): List<NetworkUi> = repo.accessPointsOf(n).ifEmpty { listOf(n) }
}

// ---- Route ----

@Composable
fun AdminScanRoute(
    container: AppContainer,
    bssid: String,
    onBack: () -> Unit,
    onOpenNetwork: (bssid: String) -> Unit,
    onViewDetails: (AdminTab) -> Unit,
) {
    val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
    val session = saved.activeId?.let { container.savedPlaces.session(it) }
    val list = session?.draft
    val vm = waveViewModel(key = "adminscan-$bssid-${System.identityHashCode(list)}") {
        AdminScanViewModel(
            container.scanRepository,
            bssid,
            list,
            container.signalTracker,
            { container.registryRepository.state.value.registryOrNull },
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val label = placeHeader(saved.activeStatus())
    val shown = (state as? AdminScanUiState.Loaded)?.copy(placeLabel = label) ?: state
    AdminScanScreen(shown, onBack, onApprove = vm::approve, onBlock = vm::block, onUnblock = vm::unblock, onOpenNetwork = onOpenNetwork, onViewDetails = onViewDetails)
}

// ---- Screen ----

@Composable
fun AdminScanScreen(
    state: AdminScanUiState,
    onBack: () -> Unit,
    onApprove: () -> Unit,
    onBlock: (reason: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenNetwork: (bssid: String) -> Unit = {},
    onViewDetails: (AdminTab) -> Unit = {},
    onUnblock: () -> Unit = {},
) {
    WaveScreen(title = "Admin Scan", onBack = onBack, modifier = modifier) {
        when (state) {
            AdminScanUiState.NotFound -> {
                Text("This network is no longer in range. Scan again to see what's nearby.", style = MaterialTheme.typography.bodyLarge, color = Slate600)
                PrimaryButton("Back to Wi-Fi radar", onClick = onBack)
            }
            is AdminScanUiState.Loaded -> Loaded(state, onApprove, onBlock, onOpenNetwork, onViewDetails, onUnblock)
        }
    }
}

@Composable
private fun Loaded(
    state: AdminScanUiState.Loaded,
    onApprove: () -> Unit,
    onBlock: (reason: String) -> Unit,
    onOpenNetwork: (String) -> Unit,
    onViewDetails: (AdminTab) -> Unit,
    onUnblock: () -> Unit,
) {
    val network = state.network
    val rows = reviewAps(state.accessPoints) { null }
    val status = draftStatus(state.draft, rows.map { it.bssid })

    // Which network this is, and the admin's decision so far (no registry verdict here).
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(network.ssid, style = MaterialTheme.typography.headlineSmall, color = Navy900, modifier = Modifier.weight(1f).semantics { heading() })
        Spacer(Modifier.width(Spacing.s))
        if (status == DraftStatus.NEW) {
            // "New" is plain text in its amber pill (no "?" icon).
            val style = status.style()
            Text(
                style.label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = style.fg,
                modifier = Modifier.background(style.bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        } else {
            StatusPill(status.style())
        }
    }

    network.connection?.let { ConnectionCard(it) }
    NetworkMetricsCard(network)
    AccessPointsCard(network, state.accessPoints, onOpen = onOpenNetwork)

    val canApproveNow = canApprove(network) && adminApproveTargets(rows).isNotEmpty()
    // Approve, Block and Unblock all ask first (with Wavey), since they change what every WAVE user sees once published.
    // The action is the status it leads to: APPROVED, BLOCKED, or NEW (= Unblock).
    var confirming by rememberSaveable { mutableStateOf<DraftStatus?>(null) }
    // After confirming: the action waiting to be saved, then shown as "done" once the list really has it.
    var awaiting by rememberSaveable { mutableStateOf<DraftStatus?>(null) }
    var done by rememberSaveable { mutableStateOf<DraftStatus?>(null) }
    // Block asks why after "Block this network?", and only then blocks.
    var askReason by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(status, awaiting) {
        if (awaiting != null && status == awaiting) {
            done = awaiting
            awaiting = null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.fillMaxWidth().padding(top = Spacing.s)) {
        // Already decided: show the decision with a way to see it in Manage registry, instead of the button.
        if (status == DraftStatus.APPROVED) {
            PrimaryButton("View details", onClick = { onViewDetails(AdminTab.APPROVED) })
        } else if (status == DraftStatus.BLOCKED) {
            // Already blocked: undo it here instead of approving (Approve instead is in Manage registry).
            PrimaryButton("Unblock", onClick = { confirming = DraftStatus.NEW }, enabled = state.draft != null)
        } else {
            PrimaryButton("Approve", onClick = { confirming = DraftStatus.APPROVED }, enabled = state.draft != null && canApproveNow)
        }
        if (status == DraftStatus.BLOCKED) {
            SecondaryButton("View details", onClick = { onViewDetails(AdminTab.BLOCKED) })
        } else {
            BlockButton(onClick = { confirming = DraftStatus.BLOCKED }, enabled = state.draft != null)
        }
        if (status == DraftStatus.NEW) approveNote(network, rows)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Slate600) }
        state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Navy900) }
        state.lockedReason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Navy900) }
        if (state.draft == null && state.lockedReason == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
    }
    confirming?.let { action ->
        WaveAlertDialog(
            onDismissRequest = { confirming = null },
            mood = when (action) {
                DraftStatus.APPROVED -> WaveyMood.HAPPY
                DraftStatus.BLOCKED -> WaveyMood.UNCOMFORTABLE
                DraftStatus.NEW -> WaveyMood.NORMAL
            },
            title = when (action) {
                DraftStatus.APPROVED -> "Approve this network?"
                DraftStatus.BLOCKED -> "Block this network?"
                DraftStatus.NEW -> "Unblock ${network.ssid}?"
            },
            text = when (action) {
                DraftStatus.APPROVED -> "Are you sure ${network.ssid} is your place's real network? Once you publish your list, WAVE users will see it as Verified."
                DraftStatus.BLOCKED -> "Are you sure you want to block ${network.ssid}? Once you publish your list, WAVE users will be warned that it may be fake."
                DraftStatus.NEW -> "Once you publish your list, WAVE users will no longer be warned about it."
            },
            confirmText = when (action) {
                DraftStatus.APPROVED -> "Approve"
                DraftStatus.BLOCKED -> "Block"
                DraftStatus.NEW -> "Unblock"
            },
            onConfirm = {
                confirming = null
                when (action) {
                    DraftStatus.APPROVED -> { awaiting = action; onApprove() }
                    DraftStatus.BLOCKED -> askReason = true
                    DraftStatus.NEW -> { awaiting = action; onUnblock() }
                }
            },
            dismissText = "Cancel",
            destructive = action == DraftStatus.BLOCKED,
        )
    }
    if (askReason) {
        BlockReasonDialog(
            networkName = network.ssid,
            onDismiss = { askReason = false },
            onBlock = { reason ->
                askReason = false
                awaiting = DraftStatus.BLOCKED
                onBlock(reason)
            },
        )
    }
    done?.let { action ->
        WaveAlertDialog(
            onDismissRequest = { done = null },
            mood = if (action == DraftStatus.APPROVED) WaveyMood.HAPPY else WaveyMood.NORMAL,
            title = when (action) {
                DraftStatus.APPROVED -> "Network approved"
                DraftStatus.BLOCKED -> "Network blocked"
                DraftStatus.NEW -> "Network unblocked"
            },
            text = when (action) {
                DraftStatus.APPROVED -> "${network.ssid} is now in Manage registry. Publish your list so WAVE users see it as Verified."
                DraftStatus.BLOCKED -> "It's now in Manage registry. Publish your list so WAVE users are warned about it."
                DraftStatus.NEW -> "${network.ssid} is off your Blocked list. Publish your list so WAVE users stop seeing the warning."
            },
            confirmText = "OK",
            onConfirm = { done = null },
        )
    }
}

/** Block: a white button with red text and a red outline, so it reads as the risky choice next to Approve. */
@Composable
private fun BlockButton(onClick: () -> Unit, enabled: Boolean) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.5.dp, if (enabled) Danger else Divider),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Danger),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Text("Block", style = MaterialTheme.typography.labelLarge)
    }
}

/** Why Approve is off, or what it will skip. Null when every radio can be approved. */
private fun approveNote(network: NetworkUi, rows: List<ReviewAp>): String? = when {
    network.ssid == RegistryClassifier.HIDDEN_NAME -> "Hidden networks have no name to register. You can still block them."
    !canApprove(network) -> "${network.security.label} can't be put in the registry. You can still block it."
    rows.any { it.madeUp } -> "Some addresses are made-up, as mesh routers and phone hotspots use. Approve only if you're sure this is your router (check its label)."
    else -> null
}

// ---- Previews: new, connected + approved, made-up only, not found ----

@Composable
private fun PreviewOf(state: AdminScanUiState) = WAVETheme {
    WaveBackground { AdminScanScreen(state, {}, {}, {}) }
}

@Preview(showSystemUi = true, name = "New network")
@Composable
private fun AdminScanNewPreview() = PreviewOf(
    AdminScanUiState.Loaded(FakeFixtures.campus, listOf(FakeFixtures.campus), RegistryDraft.empty(1)),
)

@Preview(showSystemUi = true, name = "Already approved")
@Composable
private fun AdminScanApprovedPreview() = PreviewOf(
    AdminScanUiState.Loaded(
        FakeFixtures.campus,
        listOf(FakeFixtures.campus),
        RegistryDraft.empty(1).approve(approvalsFor(FakeFixtures.campus, reviewAps(listOf(FakeFixtures.campus)) { null }, setOf(FakeFixtures.campus.bssid.lowercase()), "")),
    ),
)

@Preview(showSystemUi = true, name = "Made-up address only")
@Composable
private fun AdminScanMadeUpPreview() = PreviewOf(
    AdminScanUiState.Loaded(FakeFixtures.twin, listOf(FakeFixtures.twin), RegistryDraft.empty(1)),
)

@Preview(showSystemUi = true, name = "No place logged in")
@Composable
private fun AdminScanLockedPreview() = PreviewOf(
    AdminScanUiState.Loaded(FakeFixtures.campus, listOf(FakeFixtures.campus), null, lockedReason = NO_PLACE_REASON),
)

@Preview(showSystemUi = true, name = "Not found")
@Composable
private fun AdminScanNotFoundPreview() = PreviewOf(AdminScanUiState.NotFound)
