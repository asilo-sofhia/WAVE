package com.example.wave.ui.screens.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.BuildConfig
import com.example.wave.R
import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.InstallResult
import com.example.wave.data.admin.NoScreenLock
import com.example.wave.di.AppContainer
import com.example.wave.ui.components.PrimaryButton
import com.example.wave.ui.components.SecondaryButton
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.WaveTopBar
import com.example.wave.ui.theme.Danger
import com.example.wave.ui.theme.DangerBg
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.NeutralBg
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.UnknownBg
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.verify.AdminCertificate
import com.example.wave.verify.AdminRequest
import com.example.wave.verify.CertResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import com.example.wave.data.admin.SavedPlace
import com.example.wave.data.admin.SavedPlacesState
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A one-line result shown on the card after an action. */
data class AdminMessage(val text: String, val isError: Boolean)

/** What each ID card install result tells the admin. */
fun installMessage(result: InstallResult): AdminMessage = when (result) {
    InstallResult.INSTALLED -> AdminMessage("ID card installed.", isError = false)
    InstallResult.NOT_THIS_PHONE -> AdminMessage("This ID card was made for another phone.", true)
    InstallResult.UNKNOWN_KEY, InstallResult.BAD_SIGNATURE -> AdminMessage("This ID card wasn't made by the WAVE owner.", true)
    InstallResult.EXPIRED -> AdminMessage("This ID card has expired.", true)
    InstallResult.NOT_YET_VALID -> AdminMessage("This ID card isn't valid yet. Check the phone's date.", true)
    InstallResult.MALFORMED -> AdminMessage("This isn't a WAVE ID card.", true)
    InstallResult.WRONG_PLACE -> AdminMessage("This ID card is for a different place. Add that place first.", true)
    InstallResult.NO_KEY -> AdminMessage("Create a request first.", true)
}

val NO_SCREEN_LOCK = AdminMessage("Set a screen lock (PIN, pattern or fingerprint) first, then try again.", true)

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy").withZone(ZoneId.systemDefault())

/**
 * Runs an admin action; any failure becomes a message on the card instead of a crash (Keystore errors differ
 * between phones, and saving can fail when storage is full).
 */
fun adminAction(block: () -> AdminMessage?): AdminMessage? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: NoScreenLock) {
    NO_SCREEN_LOCK
} catch (e: IllegalArgumentException) {
    AdminMessage(e.message ?: "Check the name and place ID.", true)
} catch (_: Exception) {
    AdminMessage("Something went wrong on this phone. Try again.", true)
}

/** Manage registry opens only with a valid ID card (every way in); debug builds may skip it for testing. */
fun canOpenManageRegistry(status: AdminStatus, debug: Boolean = BuildConfig.DEBUG): Boolean =
    debug || status.adminLabel() != null

/** "Admin · <place>" when this phone holds a valid ID card, else null. */
fun AdminStatus.adminLabel(): String? =
    (this as? AdminStatus.Enrolled)?.takeIf { it.validity == CertResult.VALID }?.let { "Admin · ${it.cert.placeName}" }

/** What the "Your places" screen can do. */
data class AdminAccessActions(
    val back: () -> Unit = {},
    val select: (placeId: String) -> Unit = {},
    val startAdding: () -> Unit = {},
    val cancelAdding: () -> Unit = {},
    val createRequest: (name: String, placeId: String) -> Unit = { _, _ -> },
    val share: (String) -> Unit = {},
    val copy: (String) -> Unit = {},
    val scanCard: () -> Unit = {},
    val pasteCard: () -> Unit = {},
    val remove: (placeId: String) -> Unit = {},
    val openRegistry: () -> Unit = {},
)

/**
 * The "Manage registry" gate: this phone's saved admin places (CONTRACT §6). Each place gets its own key, shares
 * its request, and takes the owner's ID card ([certText], when one was just scanned). Tapping a place logs in to
 * it. Only a place with a valid ID card opens Manage registry; debug builds also keep a bypass for testing.
 */
@Composable
fun AdminAccessRoute(
    container: AppContainer,
    certText: String?,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onScanCard: () -> Unit,
) {
    val places = container.savedPlaces
    val saved by places.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<AdminMessage?>(null) }
    var working by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    // A scanned card installs once: rotating or coming back must not install it again and switch the login.
    var cardHandled by rememberSaveable(certText) { mutableStateOf(false) }

    fun act(action: () -> AdminMessage?) {
        scope.launch { message = withContext(Dispatchers.IO) { adminAction(action) } }
    }

    LaunchedEffect(Unit) { places.refresh() }
    LaunchedEffect(certText) {
        if (!certText.isNullOrBlank() && !cardHandled) {
            cardHandled = true
            adding = false
            message = withContext(Dispatchers.IO) { adminAction { installMessage(places.install(certText)) } }
        }
    }

    AdminAccessScreen(
        places = placeRows(saved),
        active = saved.activeStatus(),
        // Read only on a switch: asking while a key is being made would block the screen.
        request = remember(saved.activeId) { saved.activeId?.let { places.session(it)?.enrollment?.requestText() } },
        adding = adding,
        message = message,
        working = working,
        showDebugBypass = BuildConfig.DEBUG,
        actions = AdminAccessActions(
            back = onBack,
            select = { id -> act { places.select(id); null } },
            startAdding = { message = null; adding = true },
            cancelAdding = { message = null; adding = false },
            createRequest = { name, place ->
                working = true
                message = null
                scope.launch {
                    val problem = withContext(Dispatchers.IO) { adminAction { places.add(name, place); null } }
                    message = problem
                    if (problem == null) adding = false
                    working = false
                }
            },
            share = { text ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, "Send your request to the WAVE owner"))
            },
            copy = { text ->
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("WAVE request", text))
                message = AdminMessage("Request copied.", isError = false)
            },
            scanCard = onScanCard,
            pasteCard = {
                val pasted = context.clipboardText()
                if (pasted.isNullOrBlank()) {
                    message = AdminMessage("Copy the ID card text first.", true)
                } else {
                    act { installMessage(places.install(pasted)) }
                }
            },
            remove = { id -> act { places.remove(id); null } },
            openRegistry = onContinue,
        ),
    )
}

private fun Context.clipboardText(): String? =
    getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

@Composable
fun AdminAccessScreen(
    places: List<PlaceRow>,
    /** The logged-in place's status (NotStarted when none is). */
    active: AdminStatus,
    /** The logged-in place's request text, kept after its card is installed (for renewals). */
    request: String?,
    adding: Boolean,
    message: AdminMessage?,
    actions: AdminAccessActions,
    modifier: Modifier = Modifier,
    working: Boolean = false,
    showDebugBypass: Boolean = false,
) {
    var confirmRemove by remember { mutableStateOf<String?>(null) }
    val current = places.firstOrNull { it.loggedIn }
    val showForm = places.isEmpty() || adding
    Column(modifier.fillMaxSize()) {
        WaveTopBar(title = null, onBack = actions.back)
        WaveCard(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = Spacing.gutter, end = Spacing.gutter, bottom = Spacing.l),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                if (showForm) {
                    NewPlaceContent(first = places.isEmpty(), working, actions)
                } else {
                    Title("Your places")
                    PlaceList(places, actions.select)
                    SecondaryButton("Add a place", onClick = actions.startAdding)
                    when (active) {
                        AdminStatus.NotStarted -> Body("Tap a place to log in.")
                        is AdminStatus.Requested -> RequestedContent(active, actions)
                        is AdminStatus.Enrolled -> EnrolledContent(active, request, actions)
                    }
                }
                if (message != null) MessageLine(message)
                if (!showForm) {
                    PrimaryButton("Open Manage registry", onClick = actions.openRegistry, enabled = current?.ready == true)
                    if (current != null) {
                        WaveTextButton("Remove this place", onClick = { confirmRemove = current.placeId }, color = Danger)
                    }
                }
                if (showDebugBypass && !adding && current?.ready != true) {
                    WaveTextButton("Continue without ID card (debug)", onClick = actions.openRegistry, color = Slate600)
                }
            }
        }
    }
    confirmRemove?.let { placeId ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove $placeId from this phone?") },
            text = { Text("This deletes its key, ID card and access point list from this phone. Its published list stays on the server.") },
            confirmButton = { WaveTextButton("Remove", onClick = { confirmRemove = null; actions.remove(placeId) }, color = Danger) },
            dismissButton = { WaveTextButton("Cancel", onClick = { confirmRemove = null }) },
        )
    }
}

@Composable
private fun Title(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
    color = Navy900,
    modifier = Modifier.semantics { heading() },
)

@Composable
private fun Body(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = Slate600)

@Composable
private fun NewPlaceContent(first: Boolean, working: Boolean, actions: AdminAccessActions) {
    var name by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") }
    val problem = AdminRequest.problem(name, place)
    Title(if (first) "Become a place admin" else "Add a place")
    Body("Ask the WAVE owner for an admin ID card. Your phone makes a key for this place; it never leaves this phone.")
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Your name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = place,
        onValueChange = { place = it.trim().lowercase() },
        label = { Text("Place ID (e.g. batstateu)") },
        singleLine = true,
        isError = place.isNotEmpty() && problem?.startsWith("Place") == true,
        supportingText = { if (name.isNotEmpty() && place.isNotEmpty() && problem != null) Text(problem) },
        modifier = Modifier.fillMaxWidth(),
    )
    PrimaryButton("Create request", onClick = { actions.createRequest(name, place) }, enabled = problem == null, loading = working)
    if (!first) SecondaryButton("Cancel", onClick = actions.cancelAdding)
}

@Composable
private fun RequestedContent(status: AdminStatus.Requested, actions: AdminAccessActions) {
    Title("Send your request")
    Body("Send this to the WAVE owner. They'll send back an ID card QR for ${status.placeId}. It only works on this phone.")
    SelectionContainer {
        Text(
            status.request,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = Navy900,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .background(NeutralBg, RoundedCornerShape(12.dp))
                .padding(Spacing.m),
        )
    }
    CardActions(status.request, actions)
}

/** Send the request, then bring the ID card back. */
@Composable
private fun CardActions(request: String?, actions: AdminAccessActions) {
    if (request != null) {
        PrimaryButton("Share request", onClick = { actions.share(request) })
        SecondaryButton("Copy request", onClick = { actions.copy(request) })
    }
    Spacer(Modifier.height(Spacing.s))
    Body("Got the ID card?")
    PrimaryButton("Scan ID card", onClick = actions.scanCard, icon = R.drawable.ic_grid)
    SecondaryButton("Paste ID card text", onClick = actions.pasteCard)
}

@Composable
private fun EnrolledContent(status: AdminStatus.Enrolled, request: String?, actions: AdminAccessActions) {
    val cert = status.cert
    val valid = status.validity == CertResult.VALID
    StatusBadge(
        icon = if (valid) R.drawable.ic_shield_check else R.drawable.ic_shield_question,
        text = if (valid) "Admin · ${cert.placeName}" else "ID card not valid",
        fg = if (valid) VerifiedFg else UnknownFg,
        bg = if (valid) VerifiedBg else UnknownBg,
    )
    Title(cert.adminName)
    Body(
        when (status.validity) {
            CertResult.EXPIRED -> "ID card expired on ${DATE.format(cert.expiresAt)}. Ask the WAVE owner for a new one."
            CertResult.NOT_YET_VALID -> "ID card not valid until ${DATE.format(cert.issuedAt)}. Check the phone's date."
            else -> "${cert.placeName} (${cert.placeId}). ID card valid until ${DATE.format(cert.expiresAt)}."
        },
    )
    if (!valid) {
        CardActions(request, actions)
    } else if (request != null) {
        Body("To renew this card, send the same request to the WAVE owner again.")
        SecondaryButton("Share request", onClick = { actions.share(request) })
        SecondaryButton("Copy request", onClick = { actions.copy(request) })
    }
}

@Composable
private fun StatusBadge(@DrawableRes icon: Int, text: String, fg: Color, bg: Color) {
    Row(
        Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = Spacing.m, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
private fun MessageLine(message: AdminMessage) {
    val fg = if (message.isError) Danger else VerifiedFg
    val bg = if (message.isError) DangerBg else VerifiedBg
    Row(
        Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(12.dp))
            .padding(Spacing.m)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Icon(
            painterResource(if (message.isError) R.drawable.ic_warning_outline else R.drawable.ic_check),
            contentDescription = if (message.isError) "Problem" else "Done",
            tint = fg,
            modifier = Modifier.size(20.dp),
        )
        Text(message.text, style = MaterialTheme.typography.bodyMedium, color = fg)
    }
}

// ---- Previews ----

private val previewCert = AdminCertificate(
    certId = "3f9a1c0d2b7e4a51", placeId = "batstateu", placeName = "Batangas State University", adminName = "Ana Cruz",
    adminPublicKey = "", issuedAt = Instant.parse("2026-11-24T00:00:00Z"), expiresAt = Instant.parse("2027-11-24T00:00:00Z"),
    rootKeyId = "wave-root-2026",
)
private val previewRequest = AdminStatus.Requested("Ana Cruz", "batstateu", "WAVEREQ:1:eyJhZG1pbl9rZXlfYWxnIjoiRVMyNTYiLCJhZG1pbl9uYW1lIjoiQW5hIENydXoiLCJwbGFjZV9pZCI6ImJhdHN0YXRldSJ9")

/** [active] is the logged-in place's status; a second, ready place sits below it. */
@Composable
private fun Preview(
    active: AdminStatus,
    message: AdminMessage? = null,
    adding: Boolean = false,
    onePlaceSaved: Boolean = active != AdminStatus.NotStarted,
) = WAVETheme {
    val other = SavedPlace("universe2", AdminStatus.Enrolled(previewCert.copy(placeName = "Universe 2"), CertResult.VALID))
    val places = buildList {
        if (active != AdminStatus.NotStarted) add(SavedPlace("batstateu", active))
        if (onePlaceSaved) add(other)
    }
    WaveBackground {
        AdminAccessScreen(
            placeRows(SavedPlacesState(places, "batstateu")), active, previewRequest.request, adding, message,
            AdminAccessActions(), showDebugBypass = true,
        )
    }
}

@Preview(showSystemUi = true, name = "No places")
@Composable
private fun NotStartedPreview() = Preview(AdminStatus.NotStarted)

@Preview(showSystemUi = true, name = "No screen lock")
@Composable
private fun NoScreenLockPreview() = Preview(AdminStatus.NotStarted, NO_SCREEN_LOCK)

@Preview(showSystemUi = true, name = "Adding a place")
@Composable
private fun AddingPreview() = Preview(previewRequest, adding = true)

@Preview(showSystemUi = true, name = "No place logged in")
@Composable
private fun LoggedOutPreview() = Preview(AdminStatus.NotStarted, onePlaceSaved = true)

@Preview(showSystemUi = true, name = "Waiting for ID card", heightDp = 1200)
@Composable
private fun RequestedPreview() = Preview(previewRequest)

@Preview(showSystemUi = true, name = "Card for a different place", heightDp = 1200)
@Composable
private fun WrongPlacePreview() = Preview(previewRequest, installMessage(InstallResult.WRONG_PLACE))

@Preview(showSystemUi = true, name = "Ready (verified)", heightDp = 1200)
@Composable
private fun EnrolledPreview() = Preview(AdminStatus.Enrolled(previewCert, CertResult.VALID), installMessage(InstallResult.INSTALLED))

@Preview(showSystemUi = true, name = "Expired", heightDp = 1200)
@Composable
private fun ExpiredPreview() = Preview(AdminStatus.Enrolled(previewCert, CertResult.EXPIRED))

@Preview(showSystemUi = true, name = "Not valid yet", heightDp = 1200)
@Composable
private fun NotYetValidPreview() = Preview(AdminStatus.Enrolled(previewCert, CertResult.NOT_YET_VALID))
