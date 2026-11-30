package com.example.wave.ui.screens.tools

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.wave.R
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import com.example.wave.ui.components.HeroCard
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import com.example.wave.model.WaveyMood
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.components.Wavey
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme

/**
 * What "Admin" on Networks is for, shown before the registration so a normal user knows they don't need it.
 * Wavey greets (WAVING is a greeting, never a verdict). Continue opens "Become a place admin".
 */
@Composable
fun AdminIntroScreen(onBack: () -> Unit, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = null, onBack = onBack)
        AdminPanel {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Wavey(WaveyMood.WAVING, size = 168.dp)
                Text(
                    "Admin access",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = Navy900,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(Spacing.s))
                Text(
                    "For people who manage the Wi-Fi at a place, like a school, office or café.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Slate600,
                    textAlign = TextAlign.Center,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                InfoRow(
                    R.drawable.ic_shield_check,
                    "What place admins do",
                    "Register their place's real Wi-Fi networks, so WAVE can show them as Verified to everyone nearby.",
                )
                InfoRow(
                    R.drawable.ic_radar,
                    "Admin tools",
                    "Wi-Fi radar and Manage registry. They open only after the WAVE owner approves you.",
                )
                InfoRow(
                    R.drawable.ic_shield_lock,
                    "What you need",
                    "An admin ID card from the WAVE owner. You'll request one on the next screen.",
                )
                Text(
                    "Just using WAVE to stay safe? You don't need this. Checking networks and QR codes works without it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Navy900,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PanelTile, RoundedCornerShape(14.dp))
                        .padding(Spacing.m),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                PrimaryButton("Continue as place admin", onClick = onContinue)
                SecondaryButton("Not now", onClick = onBack)
            }
        }
    }
}

/**
 * Like SpaceBetween (first section at the top, last at the bottom, the rest spread evenly), but sections never get
 * closer than [Spacing.m]. When they don't fit, the panel scrolls.
 */
internal val SpreadWithMinGap = object : Arrangement.Vertical {
    override val spacing = Spacing.m

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        if (sizes.isEmpty()) return
        val min = spacing.roundToPx()
        val gap = if (sizes.size == 1) 0 else maxOf(min, (totalSize - sizes.sum()) / (sizes.size - 1))
        var y = 0
        sizes.forEachIndexed { i, h ->
            outPositions[i] = y
            y += h + gap
        }
    }
}

/** The admin panel's visible content height, so a page can size its art to fit without scrolling. */
internal val LocalAdminPanelHeight = compositionLocalOf { Dp.Unspecified }

/** Translucent white for tiles and notes on the sky panel. */
internal val PanelTile = Color.White.copy(alpha = 0.7f)

/**
 * The admin pages' panel: Home's sky-blue hero card, filling the screen below the back button. Its sections are
 * spread over the full height (top, middle, bottom), so there's no empty band at the bottom; on small screens it
 * scrolls instead.
 */
@Composable
fun ColumnScope.AdminPanel(content: @Composable ColumnScope.() -> Unit) {
    HeroCard(
        Modifier
            .fillMaxWidth()
            .weight(1f)
            .padding(start = Spacing.gutter, end = Spacing.gutter, bottom = Spacing.l),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val fullHeight = maxHeight
            CompositionLocalProvider(LocalAdminPanelHeight provides fullHeight) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = fullHeight),
                    verticalArrangement = SpreadWithMinGap,
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun InfoRow(@DrawableRes icon: Int, title: String, body: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        Box(Modifier.size(44.dp).background(PanelTile, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Blue700, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Navy900)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Slate600)
        }
    }
}

@Preview(showSystemUi = true, name = "Admin access intro")
@Composable
private fun AdminIntroPreview() = WAVETheme { WaveBackground { AdminIntroScreen({}, {}) } }
