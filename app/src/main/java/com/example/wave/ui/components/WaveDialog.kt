package com.example.wave.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.wave.model.WaveyMood
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.Danger

/**
 * WAVE's popup: optional Wavey on top, a title, one paragraph, then pill buttons along the bottom.
 * The main action is a filled pill (blue, or red when [destructive]: delete, remove, block); the way out
 * ([dismissText]) is a white pill beside it. Without [dismissText] the main action fills the width (e.g. "OK").
 * Every popup in the app uses this, so they all look and behave the same.
 */
@Composable
fun WaveAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: () -> Unit = onDismissRequest,
    mood: WaveyMood? = null,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        icon = mood?.let { m -> { Wavey(m, size = 150.dp) } },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = { Text(text) },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dismissText != null) {
                    SecondaryButton(dismissText, onClick = onDismiss, modifier = Modifier.weight(1f))
                }
                PrimaryButton(
                    confirmText,
                    onClick = onConfirm,
                    containerColor = if (destructive) Danger else Blue700,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    )
}
