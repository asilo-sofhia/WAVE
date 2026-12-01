package com.example.wave.ui.screens.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import com.example.wave.ui.theme.WarningFg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.components.Wavey
import com.example.wave.ui.components.WaveCard
import com.example.wave.model.WaveyMood
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.annotation.DrawableRes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.R
import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.DraftAp
import com.example.wave.data.admin.DraftSource
import com.example.wave.data.admin.RegistryDraft
import com.example.wave.data.registryOrNull
import com.example.wave.di.AppContainer
import com.example.wave.model.BlockedAp
import com.example.wave.model.SecurityType
import com.example.wave.model.WifiBand
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.WaveAlertDialog
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.screens.waveViewModel
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.verify.CertResult

// Publish (from Manage registry's "Continue to publish", or Admin tools step 3): what will be published, then
// Publish (signed on this phone and uploaded) or, without a valid ID card, Save list for publishing (a file).

@Composable
fun PublishRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onNeedAdmin: () -> Unit = {},
    /** After "List published" → OK: back to Admin tools (publishing is the last step). */
    onDone: () -> Unit = onBack,
) {
    val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.savedPlaces.refresh() } // an ID card can expire while the app is open
    val admin = saved.activeStatus()
    val session = saved.activeId?.let { container.savedPlaces.session(it) }
    val list = session?.draft
    if (!canOpenManageRegistry(admin) || list == null) {
        LaunchedEffect(Unit) { onNeedAdmin() }
        return
    }
    val vm = waveViewModel(key = "publish-${System.identityHashCode(list)}") {
        SurveyViewModel(
            list,
            { container.registryRepository.state.value.registryOrNull },
            container.exitPathFetcher,
            session?.let { container.placePublisher(it) },
            container.placeListsSync,
        )
    }
    val draft by vm.draft.collectAsStateWithLifecycle()
    val actions by vm.actions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resolver = context.contentResolver
    val placeName = (admin as? AdminStatus.Enrolled)?.takeIf { it.validity == CertResult.VALID }?.cert?.placeName
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.publish(resolver, uri)
    }
    PublishScreen(
        draft = draft,
        actions = actions,
        onBack = onBack,
        publishTo = placeName,
        onPublishToServer = {
            if (placeName != null) vm.publishToServer(placeName) { context.confirmWithScreenLock("Publish Wi-Fi list", placeName) }
        },
        onSaveFile = { saveAs.launch("registry.json") },
        onClear = {
            // A place admin's clear goes out to WAVE users too; without an ID card it only empties this phone's list.
            if (placeName != null) vm.clearAndPublish(placeName) { context.confirmWithScreenLock("Clear Wi-Fi list", placeName) } else vm.clear()
        },
        onDismissResult = {
            val published = actions.publishResult?.kind == PublishResult.Kind.PUBLISHED
            vm.dismissPublishResult()
            if (published) onDone()
        },
    )
}

@Composable
fun PublishScreen(
    draft: RegistryDraft?,
    actions: AdminActionsUi,
    onBack: () -> Unit,
    /** The place to publish to (valid ID card), or null: the list is saved as a file instead. */
    publishTo: String?,
    onPublishToServer: () -> Unit,
    onSaveFile: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissResult: () -> Unit = {},
) {
    var confirmPublish by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Publish your list", onBack = onBack)
        if (draft == null) {
            Box(Modifier.fillMaxWidth().padding(top = Spacing.xxl), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        val summary = summarize(draft)
        val groups = approvedGroups(draft)
        val noProvider = groups.count { g -> providerLabel(providerRow(draft, g)) == NOT_DETECTED }
        val blocked = blockedGroups(draft)
        // Nothing changed since the last publish from this phone: say so, and don't offer to publish the same list.
        val upToDate = publishTo != null && draft.isPublished
        // A place can publish an empty list (to withdraw one it published before); the file export still needs a network.
        val canPublish = if (publishTo != null) !summary.isEmpty || draft.publishedKey != null else summary.canExport
        val emptyList = summary.isEmpty
        AdminPanel {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                // Who and what: Wavey, where it goes, and which version this will be.
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Wavey(if (canPublish || upToDate) WaveyMood.HAPPY else WaveyMood.NORMAL, size = 120.dp)
                    Text(
                        when {
                            upToDate && emptyList -> "Your list is empty"
                            upToDate -> "Your list is published"
                            !canPublish -> "Nothing to publish yet"
                            emptyList -> "Ready to publish an empty list"
                            publishTo != null -> "Ready to publish to $publishTo"
                            else -> "Ready to save your list"
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = Navy900,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (upToDate || (emptyList && canPublish)) {
                        Text(
                            when {
                                upToDate && emptyList -> "WAVE users see no networks from $publishTo. Approve or block a network to publish again."
                                upToDate -> "WAVE users have this list. Approve or block a network to publish again."
                                else -> "WAVE users will no longer see any approved or blocked networks from $publishTo."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Slate600,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Exactly what goes out: every network with its provider or reason.
                if (groups.isNotEmpty() || blocked.isNotEmpty()) {
                    WaveCard(Modifier.fillMaxWidth(), color = Color.White) {
                        Text("In this list", style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.semantics { heading() })
                        groups.forEach { g ->
                            ListLine(R.drawable.ic_check, VerifiedFg, g.ssid, "Internet: " + providerLabel(providerRow(draft, g)))
                        }
                        blocked.forEach { g ->
                            ListLine(R.drawable.ic_warning, WarningFg, g.ssid.ifEmpty { "Hidden network · ${g.bssids.first()}" }, "Blocked: ${g.reason}")
                        }
                    }
                }
                if (noProvider > 0) {
                    Text(
                        (if (noProvider == 1) "1 approved network has" else "$noProvider approved networks have") +
                            " no internet provider yet. Connect to it once so WAVE can detect it; you can still publish.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate600,
                    )
                }

                // What happens after the tap (not shown once it's published).
                if (!upToDate) WaveCard(Modifier.fillMaxWidth(), color = Color.White) {
                    Text("What happens next", style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.semantics { heading() })
                    if (publishTo != null) {
                        NextStep(1, "Confirm with your fingerprint or screen lock.")
                        NextStep(2, "Your list is signed with your admin key and sent to the WAVE server.")
                        NextStep(3, "WAVE users' phones get it on their next update.")
                    } else {
                        NextStep(1, "Save registry.json on this phone.")
                        NextStep(2, "Sign it on the laptop with the campus key.")
                        NextStep(3, "Upload it to the WAVE server; every phone downloads it.")
                    }
                }
                if (!canPublish && !upToDate) {
                    Text(
                        if (publishTo != null) "Approve or block a network first." else "Approve at least one network first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Navy900,
                    )
                }
                actions.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Navy900) }
            }
            // Clear list | Publish list: two equal buttons, no icons (the title above already names the place).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                SheetActionButton(
                    "Clear list",
                    onClick = { confirmClear = true },
                    border = Danger,
                    content = Danger,
                    // Nothing to clear when the list is already empty and published.
                    enabled = !(emptyList && (upToDate || publishTo == null)) && !actions.publishing,
                    modifier = Modifier.weight(1f),
                )
                if (publishTo != null) {
                    PrimaryButton(
                        if (upToDate) "Published" else "Publish list",
                        onClick = { confirmPublish = true },
                        enabled = canPublish && !upToDate,
                        loading = actions.publishing,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    PrimaryButton("Save list", onClick = onSaveFile, enabled = summary.canExport, modifier = Modifier.weight(1f))
                }
            }
        }
        if (confirmPublish && publishTo != null) {
            PublishConfirmDialog(
                placeName = publishTo,
                networks = summary.networkCount,
                blocked = summary.blockedCount,
                onPublish = { confirmPublish = false; onPublishToServer() },
                onDismiss = { confirmPublish = false },
            )
        }
        actions.publishResult?.let { r ->
            WaveAlertDialog(
                onDismissRequest = onDismissResult,
                mood = when (r.kind) {
                    PublishResult.Kind.PUBLISHED -> WaveyMood.HAPPY
                    PublishResult.Kind.CANCELLED -> WaveyMood.NORMAL
                    PublishResult.Kind.FAILED -> WaveyMood.CONFUSED
                },
                title = when (r.kind) {
                    PublishResult.Kind.PUBLISHED -> if (r.cleared) "List cleared" else "List published"
                    PublishResult.Kind.CANCELLED -> "Publishing cancelled"
                    PublishResult.Kind.FAILED -> "Couldn't publish"
                },
                text = when (r.kind) {
                    PublishResult.Kind.PUBLISHED -> if (r.cleared) "$publishTo now has no approved or blocked networks. WAVE users' phones drop them on their next update." else r.text
                    PublishResult.Kind.CANCELLED -> "You cancelled the fingerprint or screen lock, so nothing was sent. Your list hasn't changed."
                    else -> r.text
                },
                confirmText = "OK",
                onConfirm = onDismissResult,
            )
        }
        if (confirmClear) {
            WaveAlertDialog(
                onDismissRequest = { confirmClear = false },
                mood = WaveyMood.SAD,
                title = "Clear your list?",
                text = if (publishTo != null) {
                    "Every approved and blocked network is removed, and an empty list is published to $publishTo, so WAVE users no longer see them. You'll confirm with your fingerprint or screen lock."
                } else {
                    "Every approved and blocked network, and their internet providers, are removed from this phone's list."
                },
                confirmText = "Clear",
                onConfirm = { confirmClear = false; onClear() },
                dismissText = "Cancel",
                destructive = true,
            )
        }
    }
}

/** A network in "In this list": its icon, name, and provider or reason. */
@Composable
private fun ListLine(@DrawableRes icon: Int, tint: Color, name: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.s).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.s))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold), color = Navy900)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Slate600)
        }
    }
}

/** A numbered line in "What happens next". */
@Composable
private fun NextStep(number: Int, text: String) {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.s), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(24.dp).background(PanelTileStrong, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Blue700)
        }
        Spacer(Modifier.width(Spacing.s))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Navy900, modifier = Modifier.weight(1f))
    }
}

/** The number circles: a light blue that shows on the white card. */
private val PanelTileStrong = Color(0xFFE3EEFB)

// ---- Previews: ready to publish, nothing approved, loading ----

private val publishPreviewDraft = RegistryDraft(
    baseVersion = 1,
    campusAsns = emptyList(),
    approved = listOf(
        DraftAp("00:1a:2b:00:00:01", "BATSTATEU-ICT", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 36, "Library", -85, -30, DraftSource.SURVEYED),
    ),
    blocked = listOf(BlockedAp("6a:3f:00:11:22:9c", "BSU Free WiFi", "Suspicious hotspot")),
)

@Preview(showSystemUi = true, name = "Publish: ready")
@Composable
private fun PublishReadyPreview() = WAVETheme {
    WaveBackground { PublishScreen(publishPreviewDraft, AdminActionsUi(), {}, "WAVE Test", {}, {}, {}) }
}

@Preview(showSystemUi = true, name = "Publish: nothing approved")
@Composable
private fun PublishEmptyPreview() = WAVETheme {
    WaveBackground { PublishScreen(RegistryDraft.empty(1), AdminActionsUi(), {}, "WAVE Test", {}, {}, {}) }
}

@Preview(showSystemUi = true, name = "Publish: loading")
@Composable
private fun PublishLoadingPreview() = WAVETheme {
    WaveBackground { PublishScreen(null, AdminActionsUi(), {}, "WAVE Test", {}, {}, {}) }
}
