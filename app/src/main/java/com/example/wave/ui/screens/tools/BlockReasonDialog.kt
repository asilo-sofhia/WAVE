package com.example.wave.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.WAVETheme

/** Quick picks for the reason; the admin can also type their own. */
val BLOCK_REASONS = listOf("Fake copy of our Wi-Fi", "Not our network", "Suspicious hotspot")

/** Long enough for a sentence, short enough for a card line. */
const val BLOCK_REASON_MAX = 80

/**
 * The step after "Block this network?": the admin says why. The reason is saved with the block in their list
 * (and published with it). Same look as [com.example.wave.ui.components.WaveAlertDialog]: Cancel | red Block.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockReasonDialog(networkName: String, onDismiss: () -> Unit, onBlock: (reason: String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Why are you blocking it?", textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pick a reason or write your own for $networkName. It's saved with the block in your list.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BLOCK_REASONS.forEach { r ->
                        FilterChip(selected = reason == r, onClick = { reason = r }, label = { Text(r) })
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it.take(BLOCK_REASON_MAX) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Reason") },
                    placeholder = { Text("e.g. Same name as our Wi-Fi, not our router") },
                    supportingText = { Text("${reason.length}/$BLOCK_REASON_MAX", style = MaterialTheme.typography.bodySmall, color = Slate600) },
                )
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
                PrimaryButton(
                    "Block",
                    onClick = { onBlock(reason.trim()) },
                    enabled = reason.isNotBlank(),
                    containerColor = Danger,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    )
}

@Preview(showBackground = true, name = "Block reason")
@Composable
private fun BlockReasonPreview() = WAVETheme { BlockReasonDialog("Universe 2 New building", {}, {}) }
