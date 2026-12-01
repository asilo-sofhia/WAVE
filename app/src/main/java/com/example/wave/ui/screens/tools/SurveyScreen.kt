package com.example.wave.ui.screens.tools

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.WaveAlertDialog
import com.example.wave.model.WaveyMood
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.wave.R
import com.example.wave.data.admin.DraftAp
import com.example.wave.model.NetworkUi
import com.example.wave.data.admin.DraftSource
import com.example.wave.data.admin.RegistryDraft
import com.example.wave.verify.CertResult
import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.PublishOutcome
import com.example.wave.data.admin.PlacePublisher
import com.example.wave.data.admin.RegistryDraftStore
import com.example.wave.data.admin.RegistryJsonWriter
import com.example.wave.data.exitpath.ExitPathFetcher
import com.example.wave.data.registryOrNull
import com.example.wave.di.AppContainer
import com.example.wave.model.BlockedAp
import com.example.wave.model.CampusAsn
import com.example.wave.model.Registry
import com.example.wave.model.SecurityType
import com.example.wave.model.WifiBand
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

// Manage registry (after the admin gate): the admin's Approved and Blocked lists. Networks are scanned and decided
// on in the Wi-Fi radar (Admin Scan); this screen only shows, removes and publishes those decisions.

/**
 * The admin's lists plus the campus provider and publishing. Nothing here scans or compares with the registry.
 * Publishing saves registry.json, which is signed on the laptop (the phone never holds the campus key).
 */
class SurveyViewModel(
    private val draftStore: RegistryDraftStore,
    private val currentRegistry: () -> Registry?,
    private val exitPath: ExitPathFetcher?,
    private val publisher: PlacePublisher? = null,
    /** After a successful publish: fetch the lists again, so this phone shows the new verdicts right away. */
    private val onPublished: suspend () -> Unit = {},
    /** The access point this phone is connected to right now, or null. Detect saves the provider onto its network. */
    private val connectedBssid: () -> String? = { null },
) : ViewModel() {
    val draft: StateFlow<RegistryDraft?> = draftStore.draft

    private val _actions = MutableStateFlow(AdminActionsUi())
    val actions: StateFlow<AdminActionsUi> = _actions.asStateFlow()

    init {
        viewModelScope.launch { draftStore.load(currentRegistry()) }
    }

    /** Edits act on a whole network: every one of its radios. */
    fun removeAll(bssids: List<String>) = viewModelScope.launch { draftStore.update { it.removeAll(bssids) } }

    fun blockAll(bssids: List<String>, ssid: String, reason: String) =
        viewModelScope.launch { draftStore.update { it.blockAll(bssids, ssid, reason) } }

    fun setBuilding(bssids: List<String>, building: String) =
        viewModelScope.launch { draftStore.update { it.withBuilding(bssids, building) } }

    /** Opening a network's sheet starts without an older network's Detect result. */
    fun clearProviderMessage() {
        _actions.value = _actions.value.copy(providerMessage = null)
    }

    /**
     * Detect internet provider in a network's sheet: asks the WAVE server which provider this connection exits through
     * and saves it on that network, replacing an earlier one (the admin asked, so a wrong provider can be fixed).
     * The phone must be connected to that network. Detection also runs by itself (ProviderAutoDetect) for networks
     * without a provider.
     */
    fun detectProvider(ssid: String, bssids: List<String>) {
        val fetcher = exitPath ?: return sayProvider("Turn on Real Wi-Fi in the demo menu to detect the provider.")
        if (_actions.value.detecting) return
        val bssid = connectedBssid()?.lowercase()
        if (bssid == null || bssid !in bssids.map { it.lowercase() }) return sayProvider("Connect this phone to $ssid first, then tap Detect.")
        viewModelScope.launch {
            _actions.value = _actions.value.copy(detecting = true, providerMessage = "Asking the WAVE server…")
            val text = try {
                val answer = withTimeoutOrNull(30_000) { fetcher.fetch() }
                when {
                    answer == null -> "No answer within 30 s. Try again."
                    answer.asn == null -> "The server couldn't tell the provider: ${answer.note ?: "no reason given"}"
                    // Still on the same Wi-Fi? Otherwise the answer may be another network's provider.
                    connectedBssid()?.lowercase() != bssid -> "The Wi-Fi changed while checking. Reconnect to $ssid and try again."
                    else -> {
                        val asn = CampusAsn(answer.asn, answer.asName ?: "AS${answer.asn}")
                        draftStore.update { it.withNetworkAsn(bssid, asn) ?: it }
                        "$ssid uses ${providerName(asn)}."
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "No answer: ${e.message ?: e.javaClass.simpleName}"
            }
            _actions.value = _actions.value.copy(detecting = false, providerMessage = text)
        }
    }

    private fun sayProvider(text: String) {
        _actions.value = _actions.value.copy(providerMessage = text)
    }

    /** Approve instead (Blocked tab): approves the radios seen nearby and takes the network's other radios off the block list. */
    fun approveInstead(aps: List<DraftAp>, bssids: List<String>) = viewModelScope.launch {
        draftStore.update { d -> d.removeAll(bssids.filter { b -> aps.none { it.bssid == b } }).approve(aps) }
    }

    fun clear() = viewModelScope.launch {
        draftStore.clear(currentRegistry())
        say("The list is empty.")
    }

    /** Saves the lists as registry.json (CONTRACT §2, unsigned) to the file the admin picked. */
    fun publish(resolver: ContentResolver, uri: Uri) = viewModelScope.launch {
        val d = draftStore.draft.value ?: return@launch
        val registry = d.copy(baseVersion = maxOf(d.baseVersion, currentRegistry()?.version ?: 0)).toRegistry(Instant.now())
        val result = runCatching {
            withContext(Dispatchers.IO) {
                resolver.openOutputStream(uri, "wt")?.use { it.write(RegistryJsonWriter.write(registry).toByteArray(Charsets.UTF_8)) }
                    ?: error("couldn't open the file")
            }
        }
        say(
            result.fold(
                { "Saved registry.json (version ${registry.version}). Next: sign it on the laptop, then upload it to the server." },
                { "Couldn't save: ${it.message}" },
            ),
        )
    }

    /**
     * Publish from the phone: [unlock] shows the system prompt (fingerprint / screen lock), then the list is signed
     * with the admin key and uploaded. One more unlock if the first one ran out before signing.
     */
    /**
     * Clear list for a place admin: publishes an EMPTY list (after the unlock), and only then empties this phone's list.
     * Cancelled or failed: nothing changes, here or for WAVE users.
     */
    fun clearAndPublish(placeName: String, unlock: suspend () -> Boolean) {
        val current = draftStore.draft.value ?: return
        publishToServer(placeName, RegistryDraft.empty(current.baseVersion).copy(publishedKey = current.publishedKey), unlock)
    }

    fun publishToServer(placeName: String, override: RegistryDraft? = null, unlock: suspend () -> Boolean) = viewModelScope.launch {
        val p = publisher ?: return@launch
        val d = override ?: draftStore.draft.value ?: return@launch
        if (_actions.value.publishing) return@launch
        _actions.value = _actions.value.copy(publishing = true, message = null, publishResult = null)
        // Ask the server for the version first (it may need a minute to wake), THEN unlock: the 30 s unlock is
        // spent only on signing and uploading.
        val outcome: PublishOutcome = when (val step = p.prepare(d)) {
            is PublishOutcome -> step
            is PlacePublisher.Prepared -> {
                var result: PublishOutcome = PublishOutcome.NeedsUnlock
                if (unlock()) {
                    result = p.signAndUpload(step)
                    if (result == PublishOutcome.NeedsUnlock && unlock()) result = p.signAndUpload(step)
                }
                result
            }
        }
        val published = outcome as? PublishOutcome.Answered
        if (published?.answer?.result == "STORED") {
            // Remember what went out (the list as it was when publishing started), so the Publish page can say "up to date".
            draftStore.update { now ->
                // Clear list: this phone's list becomes the empty one that was just published.
                val base = if (override != null) d else now
                base.copy(baseVersion = maxOf(now.baseVersion, published.version), publishedKey = d.contentKey())
            }
            runCatching { onPublished() }
        }
        // Shown as a popup (with Wavey), not a line of text.
        _actions.value = _actions.value.copy(
            publishing = false,
            publishResult = publishResult(outcome, publishMessage(outcome, placeName), cleared = d.approved.isEmpty() && d.blocked.isEmpty()),
        )
    }

    fun dismissPublishResult() {
        _actions.value = _actions.value.copy(publishResult = null)
    }

    private fun say(text: String) {
        _actions.value = _actions.value.copy(message = text)
    }
}

// ---- Route ----

@Composable
fun SurveyRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenRadar: () -> Unit,
    initialTab: AdminTab = AdminTab.APPROVED,
    onNeedAdmin: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.savedPlaces.refresh() } // an ID card can expire while the app is open
    val admin = saved.activeStatus()
    val session = saved.activeId?.let { container.savedPlaces.session(it) }
    val list = session?.draft
    if (!canOpenManageRegistry(admin) || list == null) {
        // Every way in (the gate, Admin Scan's "View details") needs a valid ID card.
        LaunchedEffect(Unit) { onNeedAdmin() }
        return
    }
    // One ViewModel per place list, so its list and publisher can't change under it after a switch.
    val vm = waveViewModel(key = "survey-${System.identityHashCode(list)}") {
        SurveyViewModel(
            list,
            { container.registryRepository.state.value.registryOrNull },
            container.exitPathFetcher,
            session?.let { container.placePublisher(it) },
            container.placeListsSync,
            { container.scanRepository.connection.value?.bssid },
        )
    }
    val draft by vm.draft.collectAsStateWithLifecycle()
    val actions by vm.actions.collectAsStateWithLifecycle()
    ManageRegistryScreen(
        draft = draft,
        actions = actions,
        onBack = onBack,
        onOpenRadar = onOpenRadar,
        onRemove = { vm.removeAll(it) },
        onBlock = { bssids, ssid, reason -> vm.blockAll(bssids, ssid, reason) },
        onSaveBuilding = { bssids, building -> vm.setBuilding(bssids, building) },
        onDetectProvider = vm::detectProvider,
        onOpenDetails = vm::clearProviderMessage,
        lookup = container.scanRepository::findNetwork,
        onApprove = { aps, bssids -> vm.approveInstead(aps, bssids) },
        onContinue = onContinue,
        initialTab = initialTab,
    )
}

// ---- Screen ----

@Composable
fun ManageRegistryScreen(
    draft: RegistryDraft?,
    actions: AdminActionsUi,
    onBack: () -> Unit,
    onOpenRadar: () -> Unit,
    onRemove: (bssids: List<String>) -> Unit,
    /** Continue to publish: opens the Publish page. */
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: AdminTab = AdminTab.APPROVED,
    onBlock: (bssids: List<String>, ssid: String, reason: String) -> Unit = { _, _, _ -> },
    onSaveBuilding: (bssids: List<String>, building: String) -> Unit = { _, _ -> },
    onDetectProvider: (ssid: String, bssids: List<String>) -> Unit = { _, _ -> },
    onOpenDetails: () -> Unit = {},
    lookup: (bssid: String) -> NetworkUi? = { null },
    onApprove: (aps: List<DraftAp>, bssids: List<String>) -> Unit = { _, _ -> },
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var editing by remember { mutableStateOf<EditingEntry?>(null) }
    // Select mode: tick several networks, then Unblock / Remove them together. Keys are each card's BSSIDs.
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmBulk by remember { mutableStateOf(false) }
    fun stopSelecting() { selecting = false; selected = emptySet() }

    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Manage registry", onBack = onBack)
        if (draft == null) {
            Box(Modifier.fillMaxWidth().padding(top = Spacing.xxl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        // One card per access point, so each can be removed / unblocked on its own.
        val approved = approvedCards(draft)
        val blocked = blockedCards(draft)
        // Same layout as Your places: the lists in the sky panel, the two actions at its bottom.
        AdminPanel {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                TwoTabToggle(
                    rightSelected = tab == AdminTab.BLOCKED,
                    left = "Approved (${approved.size})",
                    right = "Blocked (${blocked.size})",
                    onPick = { tab = if (it) AdminTab.BLOCKED else AdminTab.APPROVED; stopSelecting() },
                )
                val cards: List<List<String>> = if (tab == AdminTab.APPROVED) approved.map { it.bssids } else blocked.map { it.bssids }
                val keys = cards.map { it.joinToString(",") }
                if (selecting) {
                    // Select all and how many are ticked (Cancel at the bottom leaves select mode).
                    val all = keys.isNotEmpty() && selected.containsAll(keys)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier
                                .weight(1f)
                                .toggleable(value = all, role = Role.Checkbox, onValueChange = { selected = if (all) emptySet() else keys.toSet() })
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = all, onCheckedChange = null)
                            Spacer(Modifier.width(Spacing.s))
                            Text(
                                if (selected.isEmpty()) "Select all" else "${selected.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = Navy900,
                            )
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (tab == AdminTab.APPROVED) "Your place's real networks. WAVE users see them as Verified."
                            else "Networks that aren't yours. WAVE users are warned about them.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate600,
                            modifier = Modifier.weight(1f),
                        )
                        if (keys.isNotEmpty()) WaveTextButton("Select", onClick = { selecting = true })
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    when (tab) {
                        AdminTab.APPROVED -> {
                            if (approved.isEmpty()) EmptyNote("Nothing approved yet. Open the Wi-Fi radar, tap Scan on a network, then Approve.")
                            approved.forEach { g ->
                                NetworkEntryRow(
                                    title = g.ssid,
                                    detail = g.aps.single().let { ap ->
                                        listOfNotNull(ap.bssid, ap.band.label, ap.building.takeIf { it.isNotBlank() }).joinToString(" · ")
                                    },
                                    status = DraftStatus.APPROVED,
                                    onEdit = { onOpenDetails(); editing = EditingEntry.Approved(g) },
                                    provider = providerLabel(providerRow(draft, g)),
                                    selected = if (selecting) key(g.bssids) in selected else null,
                                    onToggle = { selected = selected.toggle(key(g.bssids)) },
                                    onLongPress = { selecting = true; selected = setOf(key(g.bssids)) },
                                )
                            }
                        }
                        AdminTab.BLOCKED -> {
                            if (blocked.isEmpty()) EmptyNote("Nothing blocked yet. Open the Wi-Fi radar, tap Scan on a network, then Block.")
                            blocked.forEach { g ->
                                NetworkEntryRow(
                                    title = g.ssid.ifEmpty { "Hidden network" },
                                    detail = "${g.bssids.single()} · ${g.reason}",
                                    status = DraftStatus.BLOCKED,
                                    onEdit = { editing = EditingEntry.Blocked(g) },
                                    selected = if (selecting) key(g.bssids) in selected else null,
                                    onToggle = { selected = selected.toggle(key(g.bssids)) },
                                    onLongPress = { selecting = true; selected = setOf(key(g.bssids)) },
                                )
                            }
                        }
                    }
                }
            }
            if (selecting) {
                // While selecting, the bottom holds the one action for the ticked networks.
                val label = if (tab == AdminTab.APPROVED) "Remove" else "Unblock"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SecondaryButton("Cancel", onClick = { stopSelecting() }, modifier = Modifier.weight(1f))
                    PrimaryButton(
                        if (selected.isEmpty()) label else "$label (${selected.size})",
                        onClick = { confirmBulk = true },
                        enabled = selected.isNotEmpty(),
                        containerColor = if (tab == AdminTab.APPROVED) Danger else Blue700,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    SecondaryButton("Add from Wi-Fi radar", onClick = onOpenRadar, icon = R.drawable.ic_radar)
                    PrimaryButton("Continue to publish", onClick = onContinue)
                }
            }
        }
    }
    if (confirmBulk) {
        val n = selected.size
        val what = if (n == 1) "1 network" else "$n networks"
        val removing = tab == AdminTab.APPROVED
        WaveAlertDialog(
            onDismissRequest = { confirmBulk = false },
            title = if (removing) "Remove $what from the list?" else "Unblock $what?",
            text = if (removing) {
                "Once you publish your list, WAVE users will no longer see ${if (n == 1) "it" else "them"} as Verified."
            } else {
                "Once you publish your list, WAVE users will no longer be warned about ${if (n == 1) "it" else "them"}."
            },
            confirmText = if (removing) "Remove" else "Unblock",
            onConfirm = {
                confirmBulk = false
                onRemove(selected.flatMap { it.split(",") })
                stopSelecting()
            },
            dismissText = "Cancel",
            mood = WaveyMood.NORMAL,
            destructive = removing,
        )
    }
    editing?.let { entry ->
        EditEntrySheet(
            entry = entry,
            onDismiss = { editing = null },
            onSaveBuilding = { bssids, building -> onSaveBuilding(bssids, building); editing = null },
            onBlock = { bssids, ssid, reason -> onBlock(bssids, ssid, reason); editing = null },
            onRemove = { bssids -> onRemove(bssids); editing = null },
            detecting = actions.detecting,
            providerMessage = actions.providerMessage,
            onDetectProvider = { ssid, _ ->
                val network = (entry as? EditingEntry.Approved)?.group
                onDetectProvider(ssid, draft?.approved.orEmpty().filter { it.ssid == network?.ssid && it.security == network.security }.map { it.bssid })
            },
            lookup = lookup,
            onApprove = { aps, bssids -> onApprove(aps, bssids); editing = null },
            // Live from the draft, so an auto-detected provider shows up while the sheet is open.
            provider = (entry as? EditingEntry.Approved)?.let { e -> draft?.let { providerLabel(providerRow(it, e.group)) } },
        )
    }
}

/** A card's key for selection: its access point addresses. */
private fun key(bssids: List<String>) = bssids.joinToString(",")

private fun Set<String>.toggle(k: String) = if (k in this) this - k else this + k

private fun apCount(n: Int) = if (n == 1) "1 access point" else "$n access points"

// ---- Previews: approved, blocked, empty, loading ----

@Composable
private fun PreviewOf(draft: RegistryDraft?, tab: AdminTab = AdminTab.APPROVED) = WAVETheme {
    WaveBackground { ManageRegistryScreen(draft, AdminActionsUi(), {}, {}, {}, {}, initialTab = tab) }
}

private val previewDraft = RegistryDraft(
    baseVersion = 1,
    campusAsns = listOf(CampusAsn(9299, "PLDT")),
    approved = listOf(
        DraftAp("00:1a:2b:00:00:01", "BATSTATEU-ICT", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 36, "Library", -85, -30, DraftSource.SURVEYED, listOf(CampusAsn(4775, "GLOBE-TELECOM-AS - Globe Telecoms"))),
        DraftAp("00:1a:2b:00:00:02", "BATSTATEU-ICT", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_2_4, 6, "Library", -85, -30, DraftSource.SURVEYED),
    ),
    blocked = listOf(BlockedAp("6a:3f:00:11:22:9c", "BSU Free WiFi", "Blocked on the admin scan")),
)

@Preview(showSystemUi = true, name = "Approved")
@Composable
private fun ManageApprovedPreview() = PreviewOf(previewDraft)

@Preview(showSystemUi = true, name = "Blocked")
@Composable
private fun ManageBlockedPreview() = PreviewOf(previewDraft, AdminTab.BLOCKED)

@Preview(showSystemUi = true, name = "Empty")
@Composable
private fun ManageEmptyPreview() = PreviewOf(RegistryDraft.empty(1))

@Preview(showSystemUi = true, name = "Loading")
@Composable
private fun ManageLoadingPreview() = PreviewOf(null)
