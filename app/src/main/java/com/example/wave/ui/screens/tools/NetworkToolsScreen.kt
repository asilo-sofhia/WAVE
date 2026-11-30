package com.example.wave.ui.screens.tools

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.R
import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.registryOrNull
import com.example.wave.di.AppContainer
import com.example.wave.model.WaveyMood
import com.example.wave.ui.components.HeroCard
import com.example.wave.ui.components.StatusPill
import com.example.wave.ui.components.StatusStyle
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.components.Wavey
import com.example.wave.ui.theme.Blue700
import com.example.wave.ui.theme.BlueTint
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.verify.CertResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Who is using the admin tools, for the header. */
data class AdminHeader(val adminName: String, val placeName: String, val validUntil: Instant)

/** What the place's draft list holds right now; null while it loads. */
data class DraftCounts(val approved: Int, val blocked: Int)

/**
 * Admin tools (opened from "Admin" on Networks once this phone is an approved place admin): who's signed in, then
 * the tools in the order admins use them (find access points, add them, publish), then removing admin access.
 */
@Composable
fun AdminToolsRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenRadar: () -> Unit,
    onManageRegistry: () -> Unit,
    onSwitchPlace: () -> Unit,
) {
    val scope = rememberCoroutineScope() // before any return, so it survives a removal
    val saved by container.savedPlaces.state.collectAsStateWithLifecycle()
    val session = saved.activeId?.let { container.savedPlaces.session(it) } ?: return
    val draft by session.draft.draft.collectAsStateWithLifecycle()
    LaunchedEffect(session) {
        // Load the saved draft for the counts (Manage registry loads the same one; nothing is changed here).
        if (session.draft.draft.value == null) {
            runCatching { session.draft.load(container.registryRepository.state.value.registryOrNull) }
        }
    }
    // The nav graph only opens this page with a valid ID card; if it's removed or expires meanwhile, show nothing.
    val enrolled = (saved.activeStatus() as? AdminStatus.Enrolled)?.takeIf { it.validity == CertResult.VALID } ?: return
    val header = AdminHeader(enrolled.cert.adminName, enrolled.cert.placeName, enrolled.cert.expiresAt)
    AdminToolsScreen(
        header = header,
        counts = draft?.let { DraftCounts(it.approved.size, it.blocked.size) },
        onBack = onBack,
        onOpenRadar = onOpenRadar,
        onManageRegistry = onManageRegistry,
        onSwitchPlace = onSwitchPlace,
        onRemoveAdmin = {
            scope.launch {
                withContext(Dispatchers.IO) { adminAction { container.savedPlaces.remove(session.placeId); null } }
                onBack()
            }
        },
    )
}

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault())

@Composable
fun AdminToolsScreen(
    header: AdminHeader,
    counts: DraftCounts?,
    onBack: () -> Unit,
    onOpenRadar: () -> Unit,
    onManageRegistry: () -> Unit,
    onRemoveAdmin: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchPlace: () -> Unit = {},
) {
    var confirmRemove by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Admin tools", onBack = onBack)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val fullHeight = maxHeight
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = fullHeight)
                    .padding(start = Spacing.gutter, end = Spacing.gutter, bottom = Spacing.l),
                verticalArrangement = SpreadWithMinGap,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                    WelcomeCard(header)
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        Text(
                            "Your steps",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = Navy900,
                            modifier = Modifier.padding(start = Spacing.xs).semantics { heading() },
                        )
                        ToolStep(
                            number = 1,
                            icon = R.drawable.ic_radar,
                            title = "Wi-Fi radar",
                            body = "Walk around your place to find every access point and its signal.",
                            onClick = onOpenRadar,
                        )
                        ToolStep(
                            number = 2,
                            icon = R.drawable.ic_shield_lock,
                            title = "Manage registry",
                            body = "Approve your real networks and block copies.",
                            meta = counts?.let { "${it.approved} approved · ${it.blocked} blocked" },
                            onClick = onManageRegistry,
                        )
                        ToolStep(
                            number = 3,
                            icon = R.drawable.ic_shield_check,
                            title = "Publish your list",
                            body = "From Manage registry, so WAVE users see your networks as Verified.",
                            onClick = onManageRegistry,
                        )
                    }
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    WaveTextButton("Switch or add a place", onClick = onSwitchPlace)
                    WaveTextButton("Remove this place", onClick = { confirmRemove = true }, color = Danger)
                }
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${header.placeName} from this phone?") },
            text = { Text("This deletes its key, ID card and access point list from this phone. Its published list stays on the server.") },
            confirmButton = {
                WaveTextButton("Remove", onClick = { confirmRemove = false; onRemoveAdmin() }, color = Danger)
            },
            dismissButton = { WaveTextButton("Cancel", onClick = { confirmRemove = false }) },
        )
    }
}

/** Sky header (like Home): Wavey greeting, the admin's name, their place and how long the ID card is valid. */
@Composable
private fun WelcomeCard(header: AdminHeader) {
    HeroCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Wavey(WaveyMood.WAVING, size = 104.dp, modifier = Modifier.offset(x = (-8).dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Welcome, ${header.adminName}",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = Navy900,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                StatusPill(StatusStyle(VerifiedFg, VerifiedBg, R.drawable.ic_check, "Admin · ${header.placeName}"), compact = true)
                Text(
                    "ID card valid until ${DATE.format(header.validUntil)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate600,
                )
            }
        }
    }
}

/** One numbered tool card: step number, tinted icon tile, title, what it's for, an optional status line. */
@Composable
private fun ToolStep(
    number: Int,
    @DrawableRes icon: Int,
    title: String,
    body: String,
    onClick: () -> Unit,
    meta: String? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    WaveCard(Modifier.fillMaxWidth().clip(shape), color = Color.White, shape = shape, padding = 0.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Open $title", onClick = onClick)
                .heightIn(min = 88.dp)
                .padding(Spacing.m)
                .semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Box(Modifier.size(52.dp).background(BlueTint, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), contentDescription = null, tint = Blue700, modifier = Modifier.size(28.dp))
                }
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .offset(x = (-6).dp, y = (-6).dp)
                        .size(22.dp)
                        .background(Blue700, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$number", style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            }
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text("Step $number", style = MaterialTheme.typography.labelMedium, color = Blue700)
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Navy900)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = Slate600)
                if (meta != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(meta, style = MaterialTheme.typography.labelLarge, color = Blue700)
                }
            }
            Spacer(Modifier.width(Spacing.s))
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = Slate600)
        }
    }
}

@Preview(showSystemUi = true, name = "Admin tools (approved admin)")
@Composable
private fun AdminToolsPreview() = WAVETheme {
    WaveBackground {
        AdminToolsScreen(
            AdminHeader("Sofhia", "BatStateU Alangilan", Instant.parse("2026-12-10T00:00:00Z")),
            DraftCounts(3, 1),
            {}, {}, {}, {},
        )
    }
}
