package com.example.wave.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import com.example.wave.ui.theme.WarningFg
import com.example.wave.ui.theme.WarningBg
import androidx.compose.foundation.background
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.model.NetworkUi
import com.example.wave.R
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Blue700
import com.example.wave.model.WaveyMood
import com.example.wave.ui.components.WaveAlertDialog
import com.example.wave.ui.components.FitText
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.PaddingValues
import com.example.wave.ui.theme.Slate600
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import com.example.wave.data.admin.DraftAp
import com.example.wave.data.admin.DraftSource
import com.example.wave.model.SecurityType
import com.example.wave.model.WifiBand
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.StatusPill
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme

/** Which list entry is being edited on Manage registry. */
sealed interface EditingEntry {
    data class Approved(val group: ApprovedGroup) : EditingEntry
    data class Blocked(val group: BlockedGroup) : EditingEntry
}

/**
 * Edit one network on Manage registry (all its radios together).
 * Approved: its access points and internet provider, then Remove or Block instead. Blocked: change the reason, or remove it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEntrySheet(
    entry: EditingEntry,
    onDismiss: () -> Unit,
    onSaveBuilding: (bssids: List<String>, building: String) -> Unit,
    onBlock: (bssids: List<String>, ssid: String, reason: String) -> Unit,
    onRemove: (bssids: List<String>) -> Unit,
    /** The approved network's internet provider label (see [providerLabel]). */
    provider: String? = null,
    detecting: Boolean = false,
    providerMessage: String? = null,
    onDetectProvider: (ssid: String, bssids: List<String>) -> Unit = { _, _ -> },
    /** A blocked access point as the latest scan sees it (band, channel, signal, security), or null when not in range. */
    lookup: (bssid: String) -> NetworkUi? = { null },
    /** Approve instead (Blocked tab): the in-range radios to approve, and every radio of the network. */
    onApprove: (aps: List<DraftAp>, bssids: List<String>) -> Unit = { _, _ -> },
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.White,
    ) {
        EditEntryContent(entry, onSaveBuilding, onBlock, onRemove, provider, detecting, providerMessage, onDetectProvider, lookup, onApprove)
    }
}

@Composable
private fun EditEntryContent(
    entry: EditingEntry,
    onSaveBuilding: (bssids: List<String>, building: String) -> Unit,
    onBlock: (bssids: List<String>, ssid: String, reason: String) -> Unit,
    onRemove: (bssids: List<String>) -> Unit,
    /** The approved network's internet provider label (see [providerLabel]). */
    provider: String? = null,
    detecting: Boolean = false,
    providerMessage: String? = null,
    onDetectProvider: (ssid: String, bssids: List<String>) -> Unit = { _, _ -> },
    /** A blocked access point as the latest scan sees it (band, channel, signal, security), or null when not in range. */
    lookup: (bssid: String) -> NetworkUi? = { null },
    /** Approve instead (Blocked tab): the in-range radios to approve, and every radio of the network. */
    onApprove: (aps: List<DraftAp>, bssids: List<String>) -> Unit = { _, _ -> },
) {
    val ssid = when (entry) {
        is EditingEntry.Approved -> entry.group.ssid
        is EditingEntry.Blocked -> entry.group.ssid
    }
    val bssids = when (entry) {
        is EditingEntry.Approved -> entry.group.bssids
        is EditingEntry.Blocked -> entry.group.bssids
    }
    val name = ssid.ifEmpty { "this hidden network" }
    var confirmRemove by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.gutter)
            .navigationBarsPadding()
            .padding(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                ssid.ifEmpty { "Hidden network" },
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = Navy900,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Spacer(Modifier.width(Spacing.s))
            StatusPill((if (entry is EditingEntry.Approved) DraftStatus.APPROVED else DraftStatus.BLOCKED).style())
        }

        Text("Access points", style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.padding(top = Spacing.s))
        when (entry) {
            is EditingEntry.Approved -> entry.group.aps.forEach { ap ->
                Column {
                    Text(ap.bssid, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), color = Navy900)
                    Text("${ap.band.label} · ch ${ap.channel} · normal signal ${ap.rssiMin} to ${ap.rssiMax} dBm", style = MaterialTheme.typography.bodySmall, color = Slate600)
                }
            }
            // A blocked entry only keeps its address; the rest comes from the latest scan when it's nearby.
            is EditingEntry.Blocked -> entry.group.bssids.forEach { bssid ->
                val seen = lookup(bssid)
                Column {
                    Text(bssid, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), color = Navy900)
                    Text(
                        seen?.let { "${it.band.label} · ch ${it.metrics?.channel ?: "?"} · signal now ${it.signal} dBm" } ?: "Not in range right now",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate600,
                    )
                }
            }
        }

        when (entry) {
            is EditingEntry.Approved -> {
                Text("Internet provider", style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.padding(top = Spacing.s))
                Text(provider ?: NOT_DETECTED, style = MaterialTheme.typography.bodyLarge, color = Navy900)
                Text(
                    if (provider == null || provider == NOT_DETECTED) {
                        "WAVE detects it by itself the next time this phone is connected to $ssid, or connect and tap Detect."
                    } else {
                        "Detected while this phone was connected to $ssid. WAVE warns users when a connection to it goes through another company."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600,
                )
                SecondaryButton(
                    if (detecting) "Detecting…" else "Detect internet provider",
                    onClick = { onDetectProvider(ssid, bssids) },
                    enabled = !detecting,
                    icon = R.drawable.ic_wifi,
                    modifier = Modifier.padding(top = Spacing.xs),
                )
                providerMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Navy900) }
                // One action: Remove. (Blocking is done from Admin Scan.)
                SheetActionButton(
                    "Remove from the list",
                    onClick = { confirmRemove = true },
                    border = Danger,
                    content = Danger,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.m),
                )
            }
            is EditingEntry.Blocked -> {
                Text("Internet provider", style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.padding(top = Spacing.s))
                Text("Not checked", style = MaterialTheme.typography.bodyLarge, color = Navy900)
                Text(
                    "WAVE never connects to a blocked network, so its provider isn't checked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600,
                )
                // Why it was blocked, in a light red box so it stands out.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.s)
                        .background(WarningBg, RoundedCornerShape(14.dp))
                        .padding(horizontal = Spacing.m, vertical = Spacing.s)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Text("Reason for blocking", style = MaterialTheme.typography.titleMedium, color = WarningFg)
                    Text(entry.group.reason, style = MaterialTheme.typography.bodyLarge, color = Navy900)
                }
                // One action: Unblock. (Approving is done from Admin Scan.)
                SheetActionButton(
                    "Unblock",
                    onClick = { confirmRemove = true },
                    border = Divider,
                    content = Blue700,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.m),
                )
            }
        }
    }

    val blocked = entry is EditingEntry.Blocked
    if (confirmRemove) {
        WaveAlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = if (blocked) "Unblock $name?" else "Remove $name from the list?",
            text = if (blocked) {
                "Once you publish your list, WAVE users will no longer be warned about it."
            } else {
                "Once you publish your list, WAVE users will no longer see it as Verified."
            },
            confirmText = if (blocked) "Unblock" else "Remove",
            onConfirm = { confirmRemove = false; onRemove(bssids) },
            dismissText = "Cancel",
            mood = WaveyMood.NORMAL,
            destructive = !blocked,
        )
    }

}

/** White pill for the sheet's side-by-side actions: always one line (the text shrinks a little if needed). */
@Composable
internal fun SheetActionButton(text: String, onClick: () -> Unit, border: Color, content: Color, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.5.dp, if (enabled) border else Divider),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = content),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        FitText(text, style = MaterialTheme.typography.labelLarge, color = if (enabled) content else Slate600, textAlign = TextAlign.Center)
    }
}

// ---- Previews: approved, blocked ----

@Preview(showBackground = true, heightDp = 700, name = "Edit approved network")
@Composable
private fun EditApprovedPreview() = WAVETheme {
    Column(Modifier.padding(top = Spacing.l)) {
        EditEntryContent(
            EditingEntry.Approved(
                ApprovedGroup(
                    "PLDTHOMEFIBRnzA2A", SecurityType.WPA2_PERSONAL,
                    listOf(
                        DraftAp("52:14:c1:c3:f8:c0", "PLDTHOMEFIBRnzA2A", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_2_4, 2, "Home", -85, -30, DraftSource.SURVEYED),
                        DraftAp("52:14:c1:c3:f8:c4", "PLDTHOMEFIBRnzA2A", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 100, "Home", -85, -30, DraftSource.SURVEYED),
                    ),
                ),
            ),
            { _, _ -> }, { _, _, _ -> }, {},
        )
    }
}

@Preview(showBackground = true, heightDp = 600, name = "Edit blocked network")
@Composable
private fun EditBlockedPreview() = WAVETheme {
    Column(Modifier.padding(top = Spacing.l)) {
        EditEntryContent(
            EditingEntry.Blocked(BlockedGroup("BSU Free WiFi", listOf("6a:3f:00:11:22:9c"), "Rogue hotspot in the canteen")),
            { _, _ -> }, { _, _, _ -> }, {},
        )
    }
}
