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
import androidx.compose.runtime.mutableStateMapOf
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
import com.example.wave.R
import com.example.wave.ui.components.WaveAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.example.wave.data.admin.CardDelivery
import com.example.wave.ui.theme.BlueTint
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.imePadding
import com.example.wave.ui.theme.Blue700
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.layout.ColumnScope
import com.example.wave.ui.components.Wavey
import com.example.wave.model.WaveyMood
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.InstallResult
import com.example.wave.data.admin.NoScreenLock
import com.example.wave.data.admin.SavedPlace
import com.example.wave.data.admin.SavedPlacesState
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

/** Manage registry and the admin tools open only with a valid ID card (every way in, in every build). */
fun canOpenManageRegistry(status: AdminStatus): Boolean = status.adminLabel() != null

/** The admin tools page (Wi-Fi radar, Manage registry): approved place admins only. */
fun adminToolsUnlocked(status: AdminStatus): Boolean = canOpenManageRegistry(status)

/** "Admin · <place>" when this phone holds a valid ID card, else null. */
fun AdminStatus.adminLabel(): String? =
    (this as? AdminStatus.Enrolled)?.takeIf { it.validity == CertResult.VALID }?.let { "Admin · ${it.cert.placeName}" }

/**
 * The admin gate: this phone's saved places (CONTRACT §6). Each place gets its own key, sends its request, and
 * takes the owner's ID card ([certText], when one was just scanned). Tapping a place logs in to it. Only a place
 * with a valid ID card opens the admin tools.
 */
@Composable
fun AdminAccessRoute(
    container: AppContainer,
    certText: String?,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onScanCard: () -> Unit,
    /** Opened from "Add a place": start on the registration form. */
    startAdding: Boolean = false,
) {
    val places = container.savedPlaces
    val saved by places.state.collectAsStateWithLifecycle()
    val status = saved.activeStatus()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<AdminMessage?>(null) }
    var working by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(startAdding) }
    // A scanned card installs once: rotating or coming back must not install it again and switch the login.
    var cardHandled by rememberSaveable(certText) { mutableStateOf(false) }
    val delivery = container.adminCardDelivery
    // Kept per request, so a switch never shows another place's delivery state.
    val deliveryStates = remember { mutableStateMapOf<String, CardDelivery>() }
    var checkNonce by remember { mutableStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun act(action: () -> AdminMessage?) {
        scope.launch { message = withContext(Dispatchers.IO) { adminAction(action) } }
    }

    LaunchedEffect(Unit) { places.refresh() }

    // Approved: go straight to the admin tools. The logged-in place has a valid ID card (it just arrived from the
    // server, was scanned or pasted, or the place was opened), so this page has nothing left to show. Not while the
    // registration form for another place is open. Expired or not-yet-valid cards stay here, to renew.
    val approved = (status as? AdminStatus.Enrolled)?.validity == CertResult.VALID
    LaunchedEffect(approved, adding) {
        if (approved && !adding) onContinue()
    }

    // While the logged-in place's request waits and this page is on screen: ask the server now and every
    // [CHECK_EVERY_MS]. An ID card that arrives is checked and installed (the page then shows the admin).
    val waitingRequest = (status as? AdminStatus.Requested)?.request
    LaunchedEffect(waitingRequest, checkNonce) {
        if (waitingRequest == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                var now = delivery.check(waitingRequest)
                // Not on the server yet (just created, or made while offline): send it right here, in order, so the
                // page goes straight from "Checking…" to "Sent to the WAVE owner" with no "Send" button in between.
                if (now == CardDelivery.NotSent) now = delivery.send(waitingRequest)
                deliveryStates[waitingRequest] = now
                if (now is CardDelivery.Arrived) {
                    message = installMessage(now.result)
                    break
                }
                if (now == CardDelivery.Declined || now is CardDelivery.Unreachable) break
                delay(CHECK_EVERY_MS)
            }
        }
    }
    var refreshing by remember { mutableStateOf(false) }
    // Pull down: ask the server now. "Checking…" shows for at least [MIN_REFRESH_MS], so it's visible even when the
    // answer is instant; then the card shows the result ("Sent to the WAVE owner", or the admin when it arrived).
    val refresh: () -> Unit = refresh@{
        val request = waitingRequest ?: return@refresh
        if (refreshing) return@refresh
        refreshing = true
        scope.launch {
            val started = System.currentTimeMillis()
            val now = delivery.check(request)
            delay((MIN_REFRESH_MS - (System.currentTimeMillis() - started)).coerceAtLeast(0))
            deliveryStates[request] = now
            if (now is CardDelivery.Arrived) message = installMessage(now.result)
            refreshing = false
            checkNonce++ // restart the 15 s checks from now
        }
    }
    // New request or "Try again": show "Checking…" and let the loop above check, send if needed, then keep checking.
    val sendRequest: (String) -> Unit = { text ->
        deliveryStates[text] = CardDelivery.Checking
        checkNonce++
    }
    LaunchedEffect(certText) {
        if (!certText.isNullOrBlank() && !cardHandled) {
            cardHandled = true
            adding = false
            message = withContext(Dispatchers.IO) { adminAction { installMessage(places.install(certText)) } }
        }
    }

    AdminAccessScreen(
        status = status,
        message = message,
        working = working,
        onBack = onBack,
        onCreateRequest = { name, place ->
            working = true
            message = null
            scope.launch {
                var created: String? = null
                message = withContext(Dispatchers.IO) { adminAction { created = places.add(name, place); null } }
                working = false
                // Sent to the WAVE owner right away; sharing it by hand stays available on the next page.
                created?.let {
                    adding = false
                    sendRequest(it)
                }
            }
        },
        onShare = { text ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, "Send your request to the WAVE owner"))
        },
        onCopy = { text ->
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("WAVE request", text))
            message = AdminMessage("Request copied.", isError = false)
        },
        onScanCard = onScanCard,
        onPasteCard = {
            val pasted = context.clipboardText()
            if (pasted.isNullOrBlank()) {
                message = AdminMessage("Copy the ID card text first.", true)
            } else {
                act { installMessage(places.install(pasted)) }
            }
        },
        delivery = waitingRequest?.let { deliveryStates[it] } ?: CardDelivery.Checking,
        onSend = sendRequest,
        onCheckNow = { checkNonce++ },
        refreshing = refreshing,
        onRefresh = refresh,
        onStartOver = { saved.activeId?.let { id -> act { places.remove(id); null } } },
        onContinue = onContinue,
        places = placeRows(saved),
        adding = adding,
        // Read only on a switch: asking while a key is being made would block the screen.
        request = remember(saved.activeId) { saved.activeId?.let { places.session(it)?.enrollment?.requestText() } },
        onSelect = { id -> act { places.select(id); null } },
        onStartAdding = { message = null; adding = true },
        onCancelAdding = { message = null; adding = false },
    )
}

/** How long "Checking…" shows after pulling down, at least. */
private const val MIN_REFRESH_MS = 800L

/** How often the page asks the server for the ID card while it's open. */
private const val CHECK_EVERY_MS = 15_000L

private fun Context.clipboardText(): String? =
    getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminAccessScreen(
    status: AdminStatus,
    message: AdminMessage?,
    onBack: () -> Unit,
    onCreateRequest: (name: String, placeId: String) -> Unit,
    onShare: (String) -> Unit,
    onCopy: (String) -> Unit,
    onScanCard: () -> Unit,
    onPasteCard: () -> Unit,
    onStartOver: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    working: Boolean = false,
    /** Where the request stands on the WAVE server (automatic delivery). */
    delivery: CardDelivery = CardDelivery.Checking,
    onSend: (String) -> Unit = {},
    onCheckNow: () -> Unit = {},
    /** A pull-down check is running (shows "Checking…"). */
    refreshing: Boolean = false,
    /** Pull down to check now; only while a request waits. */
    onRefresh: () -> Unit = {},
    /** The places saved on this phone; empty on a phone that has none yet. */
    places: List<PlaceRow> = emptyList(),
    adding: Boolean = false,
    /** The logged-in place's request text, kept after its card is installed (for renewals). */
    request: String? = null,
    onSelect: (placeId: String) -> Unit = {},
    onStartAdding: () -> Unit = {},
    onCancelAdding: () -> Unit = {},
) {
    var confirmStartOver by remember { mutableStateOf(false) }
    val showForm = adding || (places.isEmpty() && status == AdminStatus.NotStarted)
    val shown = if (showForm) AdminStatus.NotStarted else status
    // Approved: the route opens the admin tools right away, so draw nothing here. Otherwise the places list and the
    // "Open admin tools" card would flash for a frame before the switch. (Expired cards still show, to renew.)
    if (shown is AdminStatus.Enrolled && shown.validity == CertResult.VALID) {
        Box(modifier.fillMaxSize())
        return
    }
    // The page keeps its full size (measured without the keyboard). When the keyboard opens, only the visible area
    // shrinks (imePadding; WAVE draws edge-to-edge, so Android doesn't do this for us) and the page scrolls: the
    // focused field is scrolled into view and the card never gets smaller.
    // Pull down to check for the ID card, only while a request waits (the page has nothing to refresh otherwise).
    val canRefresh = shown is AdminStatus.Requested && !adding
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { if (canRefresh) onRefresh() },
        modifier = modifier.fillMaxSize(),
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val pageHeight = maxHeight
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
    Column(Modifier.fillMaxWidth().height(pageHeight)) {
        val topTitle = when {
            shown !is AdminStatus.Requested -> null
            delivery == CardDelivery.Declined -> "Request declined"
            delivery == CardDelivery.Waiting -> "Waiting for approval"
            else -> "Send your request"
        }
        WaveTopBar(title = topTitle, onBack = onBack)
        AdminPanel {
            val footer: @Composable ColumnScope.() -> Unit = {
                if (message != null) MessageLine(message)
                if (adding) SecondaryButton("Cancel", onClick = onCancelAdding)
                if (shown != AdminStatus.NotStarted) {
                    val label = if (shown is AdminStatus.Requested) "Cancel request" else "Remove this place"
                    DangerButton(label, onClick = { confirmStartOver = true })
                }
            }
            // While a request waits, the page already says whose request it is (Name and Place ID), and "Your places"
            // (before this page) is where to switch or add one, so the list isn't repeated here.
            val onlyThisRequest = shown is AdminStatus.Requested
            if (!showForm && places.isNotEmpty() && !onlyThisRequest) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    PlaceList(places, onSelect)
                    SecondaryButton("Add a place", onClick = onStartAdding)
                }
            }
            when (shown) {
                AdminStatus.NotStarted ->
                    if (showForm) {
                        NotStartedContent(places.isEmpty(), working, onCreateRequest, footer, places.map { it.placeId }.toSet())
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                            Body("Tap a place to log in.")
                            footer()
                        }
                    }
                is AdminStatus.Requested -> {
                    // Wavey takes all the space that's left (72–240dp), so the page fills the card exactly: Cancel request
                    // sits at the bottom and nothing scrolls.
                    val panelHeight = LocalAdminPanelHeight.current
                    val density = LocalDensity.current
                    var waveySize by remember { mutableStateOf(128.dp) }
                    Column(
                        Modifier.fillMaxWidth().onSizeChanged { size ->
                            if (panelHeight == Dp.Unspecified) return@onSizeChanged
                            val rest = with(density) { size.height.toDp() } - waveySize
                            val fit = (panelHeight - rest).coerceIn(72.dp, 240.dp)
                            if ((fit - waveySize).value !in -1f..1f) waveySize = fit
                        },
                        verticalArrangement = Arrangement.spacedBy(Spacing.m),
                    ) {
                        RequestedContent(shown, delivery, onSend, onCheckNow, onScanCard, onPasteCard, waveySize, refreshing)
                        footer()
                    }
                }
                is AdminStatus.Enrolled -> {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                        EnrolledContent(shown, onContinue, request, onShare, onScanCard, onPasteCard)
                    }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs), content = footer)
                }
            }
        }
    }
    }
    }
    }
    if (confirmStartOver) {
        val requested = status is AdminStatus.Requested
        val placeId = places.firstOrNull { it.loggedIn }?.placeId ?: "this place"
        WaveAlertDialog(
            onDismissRequest = { confirmStartOver = false },
            // Sad Wavey on cancel / remove confirmations (CLAUDE.md mood rule).
            mood = WaveyMood.SAD,
            title = if (requested) "Cancel your request?" else "Remove $placeId from this phone?",
            text = if (requested) {
                "This deletes your request, the key this phone made for it and its list. An ID card made for it won't work, so you'll need to send a new request."
            } else {
                "This deletes its key, ID card and access point list from this phone. Its published list stays on the server."
            },
            confirmText = if (requested) "Cancel request" else "Remove",
            onConfirm = { confirmStartOver = false; onStartOver() },
            dismissText = if (requested) "Keep it" else "Cancel",
            destructive = true,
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
private fun ColumnScope.NotStartedContent(
    first: Boolean,
    working: Boolean,
    onCreateRequest: (String, String) -> Unit,
    footer: @Composable ColumnScope.() -> Unit,
    /** Place IDs already saved on this phone: picking one shows the problem under the Place ID box. */
    takenPlaceIds: Set<String> = emptySet(),
) {
    var name by rememberSaveable { mutableStateOf("") }
    var place by rememberSaveable { mutableStateOf("") }
    val taken = place in takenPlaceIds
    val problem = AdminRequest.problem(name, place) ?: if (taken) "$place is already on this phone." else null
    // Layout from the mockup: mascot on top, centered heading and text, labelled fields with icons.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Wavey(WaveyMood.NORMAL, size = 150.dp)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            if (first) "Become a place admin" else "Add a place",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = Navy900,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            "Ask the WAVE owner for an admin ID card. Your phone creates its own key, and the key never leaves your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = Slate600,
            textAlign = TextAlign.Center,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    FieldLabel("Your name")
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        placeholder = { Text("Enter your name") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_person), contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        shape = RoundedCornerShape(12.dp),
        colors = fieldColors(),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Your name" },
    )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    FieldLabel("Place ID")
    OutlinedTextField(
        value = place,
        onValueChange = { place = it.trim().lowercase() },
        placeholder = { Text("e.g. batstateu") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_store), contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        shape = RoundedCornerShape(12.dp),
        colors = fieldColors(),
        isError = place.isNotEmpty() && (taken || problem?.startsWith("Place") == true),
        supportingText = {
            // Shown right under the box as soon as the ID is taken; other problems once both fields are filled.
            if (place.isNotEmpty() && problem != null && (taken || name.isNotEmpty())) Text(problem)
        },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Place ID" },
    )
    }
    }
    HowItWorks()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        PrimaryButton("Create request", onClick = { onCreateRequest(name, place) }, enabled = problem == null, loading = working)
        footer()
    }
}

/** The three steps to becoming a place admin, so the request isn't a mystery (fills the panel's middle). */
@Composable
private fun HowItWorks() {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PanelTile, RoundedCornerShape(16.dp))
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text("How it works", style = MaterialTheme.typography.titleSmall, color = Navy900, modifier = Modifier.semantics { heading() })
        StepRow(1, "Create a request", "WAVE makes a key that stays on this phone.")
        StepRow(2, "Send it to the WAVE owner", "They check that you manage this place.")
        StepRow(3, "Scan your ID card", "Admin tools unlock once it's installed.")
    }
}

@Composable
private fun StepRow(number: Int, title: String, body: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).background(Blue700, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = Color.White)
        }
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = Navy900)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Slate600)
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White,
    errorContainerColor = Color.White,
)

@Composable
private fun FieldLabel(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = Navy900)

/**
 * A request waiting for the owner. The request goes to the WAVE server and the ID card comes back by itself
 * ([delivery]). An ID card received outside WAVE (QR or text) can still be scanned or pasted.
 */
@Composable
private fun ColumnScope.RequestedContent(
    status: AdminStatus.Requested,
    delivery: CardDelivery,
    onSend: (String) -> Unit,
    onCheckNow: () -> Unit,
    onScanCard: () -> Unit,
    onPasteCard: () -> Unit,
    waveySize: Dp = 128.dp,
    refreshing: Boolean = false,
) {
    val sent = delivery == CardDelivery.Waiting
    val declined = delivery == CardDelivery.Declined
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Plain Wavey while waiting (no clock badge); UNCOMFORTABLE when declined. The title is in the top bar.
        Wavey(if (declined) WaveyMood.UNCOMFORTABLE else WaveyMood.NORMAL, size = waveySize)
    }
    // What was requested, in words instead of the code.
    Column(
        Modifier.fillMaxWidth().background(PanelTile, RoundedCornerShape(16.dp)).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        SummaryRow(R.drawable.ic_person, "Name", status.adminName)
        SummaryRow(R.drawable.ic_store, "Place ID", status.placeId)
    }
    StepCard(1, "Send it to the WAVE owner", sendHelp(delivery)) {
        when (delivery) {
            CardDelivery.Waiting -> {
                if (refreshing) CheckingLine() else DoneLine("Sent to the WAVE owner")
            }
            CardDelivery.Checking, CardDelivery.NotSent -> PrimaryButton("Checking…", onClick = {}, loading = true, enabled = false)
            CardDelivery.Declined -> Unit
            else -> PrimaryButton(
                "Try again",
                onClick = { onSend(status.request) },
                icon = R.drawable.ic_open_in_new,
            )
        }
    }
    StepCard(2, "Install your ID card", "WAVE installs it by itself once the owner approves. Got it as a QR or text instead?") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            WaveTextButton("Scan ID card", onClick = onScanCard)
            WaveTextButton("Paste text", onClick = onPasteCard)
        }
    }
}

private fun sendHelp(delivery: CardDelivery): String = when (delivery) {
    CardDelivery.Waiting -> "The owner approves it on their computer. WAVE checks for your ID card while this page is open."
    CardDelivery.Declined -> "The WAVE owner declined this request. Cancel it below to make a new one, or ask the owner why."
    is CardDelivery.Unreachable -> delivery.why
    else -> "Send it to the WAVE owner through the WAVE server. They approve it on their computer."
}

/** Cancel / remove: a soft light-red card with red text. Clearly tappable, never the main action. */
@Composable
private fun DangerButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(DangerBg, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Danger)
    }
}

/** While a pull-down check runs: the same card in blue, "Checking…". */
@Composable
private fun CheckingLine() {
    Text(
        "Checking…",
        style = MaterialTheme.typography.titleSmall,
        color = Blue700,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .background(BlueTint, RoundedCornerShape(12.dp))
            .padding(horizontal = Spacing.m, vertical = Spacing.m)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A finished step: green card with centered text (the words say it's done, so color isn't the only signal). */
@Composable
private fun DoneLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = VerifiedFg,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .background(VerifiedBg, RoundedCornerShape(12.dp))
            .padding(horizontal = Spacing.m, vertical = Spacing.m),
    )
}

@Composable
private fun SummaryRow(@DrawableRes icon: Int, label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = Blue700, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(Spacing.s))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Slate600, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall, color = Navy900)
    }
}

/** One numbered step on the sky panel: number, title, one line of help, then its actions. */
@Composable
private fun StepCard(number: Int, title: String, body: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(PanelTile, RoundedCornerShape(18.dp)).padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).background(Blue700, CircleShape), contentAlignment = Alignment.Center) {
                Text("$number", style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
            Spacer(Modifier.width(Spacing.s))
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = Navy900,
                modifier = Modifier.semantics { heading() })
        }
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Slate600)
        content()
    }
}

@Composable
private fun EnrolledContent(
    status: AdminStatus.Enrolled,
    onContinue: () -> Unit,
    request: String?,
    onShare: (String) -> Unit,
    onScanCard: () -> Unit,
    onPasteCard: () -> Unit,
) {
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
    if (valid) {
        PrimaryButton("Open admin tools", onClick = onContinue)
        if (request != null) WaveTextButton("Share request again (to renew)", onClick = { onShare(request) })
    } else {
        // The same request gets this place a new card, without a new key.
        if (request != null) PrimaryButton("Share request", onClick = { onShare(request) })
        SecondaryButton("Scan ID card", onClick = onScanCard)
        SecondaryButton("Paste ID card text", onClick = onPasteCard)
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

@Composable
private fun Preview(status: AdminStatus, message: AdminMessage? = null) = WAVETheme {
    WaveBackground {
        AdminAccessScreen(status, message, {}, { _, _ -> }, {}, {}, {}, {}, {}, {})
    }
}

@Preview(showSystemUi = true, name = "Your places", heightDp = 1200)
@Composable
private fun PlacesPreview() = WAVETheme {
    val ready = AdminStatus.Enrolled(previewCert, CertResult.VALID)
    val places = listOf(SavedPlace("batstateu", ready), SavedPlace("universe2", previewRequest.copy(placeId = "universe2")))
    WaveBackground {
        AdminAccessScreen(
            ready, null, {}, { _, _ -> }, {}, {}, {}, {}, {}, {},
            places = placeRows(SavedPlacesState(places, "batstateu")),
        )
    }
}

@Preview(showSystemUi = true, name = "Not started")
@Composable
private fun NotStartedPreview() = Preview(AdminStatus.NotStarted)

@Preview(showSystemUi = true, name = "No screen lock")
@Composable
private fun NoScreenLockPreview() = Preview(AdminStatus.NotStarted, NO_SCREEN_LOCK)

@Preview(showSystemUi = true, name = "Requested")
@Composable
private fun RequestedPreview() = Preview(previewRequest)

@Preview(showSystemUi = true, name = "Requested - card for another phone")
@Composable
private fun OtherPhonePreview() = Preview(previewRequest, installMessage(InstallResult.NOT_THIS_PHONE))

@Preview(showSystemUi = true, name = "Enrolled (verified)")
@Composable
private fun EnrolledPreview() = Preview(AdminStatus.Enrolled(previewCert, CertResult.VALID), installMessage(InstallResult.INSTALLED))

@Preview(showSystemUi = true, name = "Expired")
@Composable
private fun ExpiredPreview() = Preview(AdminStatus.Enrolled(previewCert, CertResult.EXPIRED))
