package com.example.wave.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import com.example.wave.ui.theme.Blue700
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.Wavey
import com.example.wave.model.WaveyMood
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.wave.ui.components.WaveAlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.data.admin.AdminStatus
import com.example.wave.di.AppContainer
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.verify.CertResult

/**
 * "Your places": shown after the Admin access intro when this phone already has a request or a place. Tapping a
 * place logs in to it and opens it: a waiting request opens "Waiting for approval", an approved place opens the
 * admin tools. "Create request" opens the registration form.
 */
@Composable
fun AdminPlacesRoute(
    container: AppContainer,
    onBack: () -> Unit,
    /** The tapped place is now logged in; [ready] = it has a valid ID card (open the tools), else its request page. */
    onOpen: (ready: Boolean) -> Unit,
    onAddPlace: () -> Unit,
    /** Every place was removed meanwhile: go to the registration instead. */
    onEmpty: () -> Unit,
) {
    val places = container.savedPlaces
    val saved by places.state.collectAsStateWithLifecycle()
    val rows = placeRows(saved)
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { places.refresh() }
    if (rows.isEmpty()) {
        LaunchedEffect(Unit) { onEmpty() }
        return
    }
    AdminPlacesScreen(
        rows = rows,
        onBack = onBack,
        // "Log in" (⋮ menu) only switches the login; the list stays.
        onSelect = { id -> places.select(id) },
        // Tapping the logged-in card opens it: the admin tools when approved, else its request page.
        onOpenPlace = { id ->
            val status = saved.places.firstOrNull { it.placeId == id }?.status
            onOpen(status is AdminStatus.Enrolled && status.validity == CertResult.VALID)
        },
        onAddPlace = onAddPlace,
        // Same as "Cancel request" / "Remove this place": deletes the key, request, ID card and list from this phone.
        onDelete = { id -> scope.launch { withContext(Dispatchers.IO) { adminAction { places.remove(id); null } } } },
    )
}

@Composable
fun AdminPlacesScreen(
    rows: List<PlaceRow>,
    onBack: () -> Unit,
    onSelect: (placeId: String) -> Unit,
    onAddPlace: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (placeId: String) -> Unit = {},
    onOpenPlace: (placeId: String) -> Unit = {},
) {
    // Two fixed categories. A request waiting for its ID card is Pending; every place with an ID card (even an
    // expired one, which is renewed from its own page) is Approved.
    val pending = rows.filter { it.statusText == WAITING }
    val approved = rows.filter { it.statusText != WAITING }
    // Start on the tab holding the logged-in place (else Approved when there is one).
    var showPending by rememberSaveable {
        mutableStateOf(rows.firstOrNull { it.loggedIn }?.let { it.statusText == WAITING } ?: approved.isEmpty())
    }
    var deleting by remember { mutableStateOf<PlaceRow?>(null) }
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = "Your places", onBack = onBack)
        AdminPanel {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                CategoryToggle(showPending, approved.size, pending.size, onPick = { showPending = it })
                Text(
                    if (showPending) "Places waiting for approval." else "Places you manage as an admin on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Slate600,
                )
                val shown = if (showPending) pending else approved
                if (shown.isEmpty()) {
                    Text(
                        if (showPending) "No requests waiting." else "No approved places yet.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Navy900,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.l),
                    )
                } else {
                    // The tab already says Pending / Approved, so those pills would only repeat it; "Expired" still shows.
                    PlaceList(shown, onSelect, onDelete = { deleting = it }, onOpen = onOpenPlace, showStatus = !showPending, hideReady = true)
                }
            }
            SecondaryButton("Create request", onClick = onAddPlace)
        }
    }
    deleting?.let { row ->
        val request = !row.ready
        WaveAlertDialog(
            onDismissRequest = { deleting = null },
            mood = WaveyMood.SAD,
            title = if (request) "Delete this request?" else "Remove ${row.placeId} from this phone?",
            text = if (request) {
                "This deletes the request for ${row.placeId} and the key this phone made for it. An ID card made for it won't work, so you'll need to send a new request."
            } else {
                "This deletes its key, ID card and access point list from this phone. Its published list stays on the server."
            },
            confirmText = if (request) "Delete request" else "Remove",
            onConfirm = { deleting = null; onDelete(row.placeId) },
            dismissText = if (request) "Keep it" else "Cancel",
            destructive = true,
        )
    }
}

private const val WAITING = "Waiting for ID card"

/** Approved | Pending: two pills; the chosen one is filled blue (and announced as selected), with its count. */
@Composable
private fun CategoryToggle(showPending: Boolean, approved: Int, pending: Int, onPick: (pending: Boolean) -> Unit) =
    TwoTabToggle(showPending, "Approved ($approved)", "Pending ($pending)", onPick)

/** Two pill tabs in a light track; the chosen one is filled blue. Used by Your places and Manage registry. */
@Composable
internal fun TwoTabToggle(rightSelected: Boolean, left: String, right: String, onPick: (right: Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(PanelTile, RoundedCornerShape(50))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(false to left, true to right).forEach { (isRight, label) ->
            val selected = rightSelected == isRight
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) Color.White else Navy900,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) Blue700 else Color.Transparent, RoundedCornerShape(50))
                    .selectable(selected = selected, role = Role.Tab, onClick = { onPick(isRight) })
                    .heightIn(min = 44.dp)
                    .wrapContentHeight(),
            )
        }
    }
}

@Preview(showSystemUi = true, name = "Your requests (one pending)")
@Composable
private fun AdminPlacesPreview() = WAVETheme {
    WaveBackground {
        AdminPlacesScreen(
            listOf(PlaceRow("universe2", "Aubrey · universe2", "Waiting for ID card", ready = false, loggedIn = true)),
            {}, {}, {},
        )
    }
}

@Preview(showSystemUi = true, name = "Your places (approved + pending)")
@Composable
private fun AdminPlacesMixedPreview() = WAVETheme {
    WaveBackground {
        AdminPlacesScreen(
            listOf(
                PlaceRow("batstateu", "Aubrey · Batangas State University", "Ready", ready = true, loggedIn = true),
                PlaceRow("universe2", "Aubrey · universe2", "Waiting for ID card", ready = false, loggedIn = false),
            ),
            {}, {}, {},
        )
    }
}
