package com.example.wave.ui.screens.tools

import androidx.compose.foundation.border
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.example.wave.ui.components.FitText
import com.example.wave.ui.theme.Blue700
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.wave.R
import com.example.wave.ui.components.WaveAlertDialog
import com.example.wave.data.admin.PublishOutcome
import com.example.wave.data.admin.RegistryDraft
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.StatusPill
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing

/** The two lists on the admin's Manage registry screen. */
enum class AdminTab { APPROVED, BLOCKED }

/** Feedback from the admin actions (provider detection, publishing, clearing). */
data class AdminActionsUi(
    val message: String? = null,
    val publishing: Boolean = false,
    /** Detect internet provider (in a network's sheet) is running. */
    val detecting: Boolean = false,
    /** Its last result, shown under the button. */
    val providerMessage: String? = null,
    /** How the last Publish list ended, shown as a popup with Wavey until dismissed. */
    val publishResult: PublishResult? = null,
)

/** The end of a Publish list tap: published, cancelled at the unlock, or failed (with why). */
data class PublishResult(val kind: Kind, val text: String, /** An empty list (Clear list). */ val cleared: Boolean = false) {
    enum class Kind { PUBLISHED, CANCELLED, FAILED }
}

/** Sorts a publish outcome into the popup's three cases; [text] is the same wording as before. */
fun publishResult(outcome: PublishOutcome, text: String, cleared: Boolean = false): PublishResult = PublishResult(
    kind = when {
        (outcome as? PublishOutcome.Answered)?.answer?.result == "STORED" -> PublishResult.Kind.PUBLISHED
        outcome == PublishOutcome.NeedsUnlock -> PublishResult.Kind.CANCELLED
        else -> PublishResult.Kind.FAILED
    },
    text = text,
    cleared = cleared,
)

/**
 * One approved or blocked network (its radios grouped): Wi-Fi icon, name and details, with a chevron.
 * The whole row opens its details sheet.
 */
@Composable
fun NetworkEntryRow(
    title: String,
    detail: String,
    status: DraftStatus,
    onEdit: () -> Unit,
    provider: String? = null,
    /** Null: normal row (opens details). True/false: selection mode, the row is a checkbox. */
    selected: Boolean? = null,
    onToggle: () -> Unit = {},
    /** Long press starts selecting (with this row ticked). */
    onLongPress: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val selecting = selected != null
    WaveCard(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected == true) Modifier.border(2.dp, Blue700, shape) else Modifier),
        color = Color.White,
        shape = shape,
        padding = 0.dp,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (selecting) {
                        Modifier.toggleable(value = selected == true, role = Role.Checkbox, onValueChange = { onToggle() })
                    } else {
                        Modifier.combinedClickable(onClickLabel = "Details", role = Role.Button, onClick = onEdit, onLongClickLabel = "Select", onLongClick = onLongPress)
                    },
                )
                .heightIn(min = 62.dp)
                .padding(start = if (selecting) Spacing.s else Spacing.l, end = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                // The row itself is the checkbox (one touch target, read as one item).
                Checkbox(checked = selected == true, onCheckedChange = null, modifier = Modifier.padding(horizontal = Spacing.xs))
            } else {
                Icon(painterResource(R.drawable.ic_wifi), contentDescription = null, tint = Blue700, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                FitText(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Navy900)
                // No Approved / Blocked pill: the tab above already says which list this is.
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Slate600)
                provider?.let {
                    Text(
                        "Internet: $it",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (it == NOT_DETECTED) FontWeight.Bold else FontWeight.Normal),
                        color = if (it == NOT_DETECTED) Navy900 else Slate600,
                    )
                }
            }
            if (!selecting) {
                // A chevron, not a pencil: the sheet is mainly details (with a few actions). The whole row is the button.
                Spacer(Modifier.width(Spacing.s))
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = Blue700, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
fun EmptyNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Slate600, modifier = Modifier.padding(vertical = Spacing.m))
}
