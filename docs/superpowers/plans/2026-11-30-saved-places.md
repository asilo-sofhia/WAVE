# Saved Places Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One admin phone keeps several places, each with its own key, ID card and access point list, and switches between them.

**Architecture:** A new `SavedPlaces` class owns one folder per place and hands out a `PlaceSession` (enrolment, list, signing key). The existing `AdminEnrollment`, `RegistryDraftStore` and `PlacePublisher` are reused, one set per place. Screens read the logged-in place from `SavedPlaces.state`.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, StateFlow, Android Keystore, org.json. JUnit 4 JVM tests. No new libraries.

**Spec:** `docs/superpowers/specs/2026-11-30-saved-places-design.md`

## Global Constraints

- No change to `docs/CONTRACT.md`, `backend/`, the ID card format, `model/`, `data/Repositories.kt`, `libs.versions.toml` or `AndroidManifest.xml`.
- No new libraries.
- Every screen state has a `@Preview`; touch targets ≥ 48dp; contentDescription on icons; never color alone.
- "Log in" means choosing a saved place: no passwords, no server accounts, no unlock on switching.
- One place's access points must never be published under another place.
- The update must keep the key, request, card and list already on the phone. Never uninstall WAVE or clear its data.
- Run `./gradlew assembleDebug` after each task and fix errors before the next.
- Work on branch `feature/saved-places` (from `main`); the first commit adds the spec and this plan.
- Commit messages end with the session's `Co-Authored-By` line.

Paths below are under `app/src/main/java/com/example/wave/` and `app/src/test/java/com/example/wave/`.
Test command: `.\gradlew.bat testDebugUnitTest --tests "<class>" --console=plain`

## Review Focus

1. A scanned card re-delivered by rotation or returning to the screen must not install again or switch the login back (Task 6, phone check).
2. A card made for this phone's key but another place (made by the earlier shared-key workaround) is refused and changes nothing (Task 2).
3. A screen that outlives a removed place writes to its old list; adding that place again must start empty (Task 1).
4. The app is killed halfway through adding or carrying over a place: half-saved places are skipped and the carry-over is safe to repeat (Tasks 1, 3).
5. Scanning an expired or not-yet-valid card for another saved place must not switch the login (Task 2).

---

### Task 1: Saved places storage

**Files:**
- Create: `data/admin/SavedPlaces.kt`
- Modify: `data/admin/AdminKeys.kt` (add `AdminKey`; `KeystoreAdminKeys` takes an alias)
- Modify: `data/admin/AdminEnrollment.kt` (add `requestText`)
- Test: `data/admin/SavedPlacesTest.kt` (new), `data/admin/AdminEnrollmentTest.kt`

**Interfaces:**
- Consumes: `AdminEnrollment(file, keys, rootKeys, clock)`, `RegistryDraftStore(file)`, `AdminRequest.problem(name, placeId)`.
- Produces:

```kotlin
interface AdminKey : AdminKeys, AdminSigner
class KeystoreAdminKeys(context: Context, alias: String) : AdminKey
fun AdminEnrollment.requestText(): String?          // member; the saved request, also after the card is installed

class PlaceSession(val placeId: String, val enrollment: AdminEnrollment, val draft: RegistryDraftStore, val signer: AdminSigner)
data class SavedPlace(val placeId: String, val status: AdminStatus)
data class SavedPlacesState(val places: List<SavedPlace>, val activeId: String?)

class SavedPlaces(dir: File, keyFor: (alias: String) -> AdminKey,
                  rootKeys: Map<String, String> = WaveKeys.roots, clock: () -> Instant = Instant::now) {
    val state: StateFlow<SavedPlacesState>
    fun session(placeId: String): PlaceSession?     // same instance until the place is removed
    fun activeSession(): PlaceSession?
    fun add(adminName: String, placeId: String): String   // request text; logs in. Throws IllegalArgumentException, NoScreenLock
    fun select(placeId: String)                     // unknown id: ignored
    fun remove(placeId: String)
    fun refresh()                                   // re-checks every card's dates
    companion object { const val LEGACY_ALIAS = "wave_admin_p256"; fun aliasFor(placeId: String) = "${LEGACY_ALIAS}_$placeId" }
}
```

Storage under `dir`: `places/<id>/place.json` (`{"alias": "...", "order": 1}`, written last: it marks the place as saved), `places/<id>/enrolment.json`, `places/<id>/draft.json`, and `active_place` (the id as text). A place is listed only if `place.json` is readable and its enrolment is not `NotStarted`. `add` wipes any leftover folder first and removes it again if making the request throws. `remove` deletes `place.json` first, then calls `enrollment.remove()`, then deletes the folder; if it was logged in, nothing is.

- [ ] **Step 1: Branch and commit the documents**

```bash
git switch -c feature/saved-places main
git add docs/superpowers/specs/2026-11-30-saved-places-design.md docs/superpowers/plans/2026-11-30-saved-places.md
git commit -m "docs: saved places design and plan"
```

- [ ] **Step 2: Write the failing tests.** In `AdminEnrollmentTest.kt`, make `FakeAdminKeys` implement `AdminKey` and add `var createFailure: Exception? = null` (thrown by `create()` when set), plus:

```kotlin
@Test
fun requestTextStaysAfterTheCard() {
    val s = store()
    val request = s.request("Test Admin", "wave-test")
    s.install(certify(keys.spki!!, root, day1))
    assertEquals(request, s.requestText())
    assertEquals(request, store().requestText())
}
```

`SavedPlacesTest.kt`:

```kotlin
class FakeKeyStore {
    val keys = mutableMapOf<String, FakeAdminKeys>()
    var createFailure: Exception? = null
    fun key(alias: String): AdminKey = keys.getOrPut(alias) { FakeAdminKeys() }.also { it.createFailure = createFailure }
}

class SavedPlacesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day1: Instant = Instant.parse("2026-11-24T00:00:00Z")
    private var now = day1.plus(Duration.ofHours(1))
    private val root = Ed25519Sign.KeyPair.newKeyPair()
    private val roots = mapOf("wave-root-test" to Base64.getUrlEncoder().withoutPadding().encodeToString(root.publicKey))
    private val keys = FakeKeyStore()
    private val dir get() = File(tmp.root, "admin")
    private fun places() = SavedPlaces(dir, keys::key, roots) { now }
    private fun ids(p: SavedPlaces) = p.state.value.places.map { it.placeId }
    private fun spki(p: SavedPlaces, id: String) = keys.keys.getValue(SavedPlaces.aliasFor(id)).spki
    private val ap = DraftAp("00:1a:2b:00:00:01", "NET", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 36, "", -80, -30, DraftSource.SURVEYED)

    @Test fun eachPlaceGetsItsOwnKey() {
        val p = places()
        p.add("Sofhia", "universe2"); p.add("Ana", "royale-hotel")
        assertFalse(spki(p, "universe2")!!.contentEquals(spki(p, "royale-hotel")!!))
        assertEquals(listOf("universe2", "royale-hotel"), ids(p))
        assertEquals("royale-hotel", p.state.value.activeId)
        assertEquals(p.state.value, places().state.value)
    }

    @Test fun samePlaceTwiceIsRefused() {
        val p = places()
        val first = p.add("Sofhia", "universe2")
        val e = assertThrows(IllegalArgumentException::class.java) { p.add("Other", "universe2") }
        assertEquals("universe2 is already on this phone.", e.message)
        assertEquals(first, p.session("universe2")!!.enrollment.requestText())
    }

    @Test fun failedAddLeavesNothing() {
        val p = places()
        assertThrows(IllegalArgumentException::class.java) { p.add("", "universe2") }
        keys.createFailure = NoScreenLock()
        assertThrows(NoScreenLock::class.java) { p.add("Sofhia", "universe2") }
        assertEquals(emptyList<String>(), ids(p))
        assertFalse(File(dir, "places/universe2").exists())
    }

    @Test fun selectSwitchesAndSurvivesRestart() {
        val p = places()
        p.add("S", "a"); p.add("S", "b")
        p.select("a"); p.select("nope")
        assertEquals("a", p.state.value.activeId)
        assertEquals("a", places().activeSession()!!.placeId)
        assertSame(p.session("a"), p.activeSession())
    }

    @Test fun listsAreSeparate() = runBlocking {
        val p = places()
        p.add("S", "a"); p.add("S", "b")
        p.session("a")!!.draft.run { load(null); update { it.approve(listOf(ap)) } }
        assertEquals(emptyList<DraftAp>(), p.session("b")!!.draft.load(null).approved)
        assertEquals(listOf(ap), places().session("a")!!.draft.load(null).approved)
    }

    @Test fun removeTouchesOnlyThatPlace() {
        val p = places()
        p.add("S", "a"); p.add("S", "b"); p.remove("b")
        assertNull(spki(p, "b"))
        assertNotNull(spki(p, "a"))
        assertEquals(listOf("a"), ids(p))
        assertNull(p.state.value.activeId)
        assertNull(p.session("b"))
    }

    @Test fun addAfterRemoveStartsEmptyEvenAfterALateWrite() = runBlocking {
        val p = places()
        p.add("S", "a")
        val stale = p.session("a")!!.draft.also { it.load(null) }
        p.remove("a")
        stale.update { it.approve(listOf(ap)) }
        p.add("S", "a")
        assertEquals(emptyList<DraftAp>(), p.session("a")!!.draft.load(null).approved)
    }

    @Test fun halfSavedOrDamagedPlacesAreSkipped() {
        val p = places()
        p.add("S", "good"); p.add("S", "bad"); p.add("S", "half")
        File(dir, "places/bad/enrolment.json").writeText("{")
        File(dir, "places/half/place.json").delete()
        assertEquals(listOf("good"), ids(places()))
        places().add("S", "half")
        assertEquals(listOf("good", "half"), ids(places()))
    }
}
```

- [ ] **Step 3: Run `*SavedPlacesTest` and `*AdminEnrollmentTest`.** Expected: FAIL, unresolved `SavedPlaces`, `AdminKey`, `requestText`.
- [ ] **Step 4: Implement the interfaces above.** All public methods are `synchronized`; republish `state` after every change. In `AppContainer`, pass `SavedPlaces.LEGACY_ALIAS` to `KeystoreAdminKeys` so the app still compiles.
- [ ] **Step 5: Run the two test classes, then `.\gradlew.bat assembleDebug`.** Expected: PASS, BUILD SUCCESSFUL.
- [ ] **Step 6: Commit** `feat(admin): save several places, one key and list each`

### Task 2: ID cards go to their place

**Files:**
- Modify: `data/admin/SavedPlaces.kt`, `data/admin/AdminEnrollment.kt` (`InstallResult` gains `WRONG_PLACE`)
- Modify: `ui/screens/tools/AdminAccessScreen.kt` (`installMessage` branch)
- Test: `data/admin/SavedPlacesTest.kt`

**Interfaces:**
- Produces: `fun SavedPlaces.install(certText: String): InstallResult`

Order: no saved places → `NO_KEY`; `AdminCert.verify` returns no certificate → its result (`MALFORMED`, `UNKNOWN_KEY`, `BAD_SIGNATURE`); no place's key equals the card's `adminPublicKey` → `NOT_THIS_PHONE`; none of those has `placeId == cert.placeId` → `WRONG_PLACE`; else that place's `enrollment.install(certText)`, and only on `INSTALLED` log in to it.
`installMessage(WRONG_PLACE)` = error "This ID card is for a different place. Add that place first."

- [ ] **Step 1: Write the failing tests**

```kotlin
private fun card(p: SavedPlaces, keyOf: String, place: String = keyOf, issued: Instant = day1, days: Long = 30) =
    certify(spki(p, keyOf)!!, root, issued, days = days, place = place)
private fun two() = places().also { it.add("S", "a"); it.add("S", "b") }

@Test fun cardGoesToItsPlaceAndLogsIn() {
    val p = two()
    assertEquals(InstallResult.INSTALLED, p.install(card(p, "a")))
    assertEquals("a", p.state.value.activeId)
    assertTrue(p.state.value.places[0].status is AdminStatus.Enrolled)
    assertTrue(p.state.value.places[1].status is AdminStatus.Requested)
}

@Test fun refusedCardsChangeNothing() {
    val p = two()
    val before = p.state.value
    assertEquals(InstallResult.WRONG_PLACE, p.install(card(p, "a", place = "b")))
    assertEquals(InstallResult.NOT_THIS_PHONE, p.install(certify(newP256(), root, day1, place = "a")))
    assertEquals(InstallResult.EXPIRED, p.install(card(p, "a", issued = day1.minus(Duration.ofDays(60)))))
    assertEquals(InstallResult.NOT_YET_VALID, p.install(card(p, "a", issued = day1.plus(Duration.ofDays(5)))))
    assertEquals(InstallResult.MALFORMED, p.install("nope"))
    val stranger = Ed25519Sign.KeyPair.newKeyPair()
    assertEquals(InstallResult.BAD_SIGNATURE, p.install(certify(spki(p, "a")!!, stranger, day1, place = "a")))
    assertEquals(before, p.state.value)
}

@Test fun noPlacesMeansNoKey() {
    assertEquals(InstallResult.NO_KEY, places().install(certify(newP256(), root, day1)))
}

@Test fun aNewCardReplacesTheOld() {
    val p = two()
    p.install(card(p, "a", days = 30)); p.install(card(p, "a", days = 365))
    val cert = (p.session("a")!!.enrollment.status.value as AdminStatus.Enrolled).cert
    assertEquals(day1.plus(Duration.ofDays(365)), cert.expiresAt)
}

@Test fun publishingStaysWithItsPlaceAfterASwitch() = runBlocking {
    val p = two()
    p.install(card(p, "a")); p.install(card(p, "b"))
    val a = p.session("a")!!
    val server = FakePlaceServer()
    val publisher = PlacePublisher(a.enrollment, a.signer, server) { now }
    p.select("b")
    publisher.publish(RegistryDraft(0, emptyList(), listOf(ap), emptyList()))
    assertEquals("a", server.uploads.single().first)
    assertEquals(1, keys.keys.getValue(SavedPlaces.aliasFor("a")).signed)
    assertEquals(0, keys.keys.getValue(SavedPlaces.aliasFor("b")).signed)
}
```

- [ ] **Step 2: Run `*SavedPlacesTest`.** Expected: FAIL, unresolved `install`, `WRONG_PLACE`.
- [ ] **Step 3: Implement `install` and the message.**
- [ ] **Step 4: Run `*SavedPlacesTest`, then `assembleDebug`.** Expected: PASS, BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat(admin): install each ID card on its own place`

### Task 3: Carry over today's setup

**Files:**
- Modify: `data/admin/SavedPlaces.kt` (runs in `init`, before loading), `data/admin/AdminEnrollment.kt`
- Test: `data/admin/SavedPlacesMigrationTest.kt` (new)

**Interfaces:**
- Produces: `fun AdminEnrollment.alignWithCard()` (member): when a card is installed and its place differs from the saved request's, replace the saved name, place and request with ones made from the card's `adminName`, `placeId` and this phone's key. The card stays.

Carry-over, only when `dir/enrolment.json` exists and reads as `Requested` or `Enrolled`: place id = card's, else request's. If `places/<id>/place.json` is absent: copy `enrolment.json` and `draft.json` (if any) into the folder, call `alignWithCard()`, write `place.json` with `LEGACY_ALIAS`, write `active_place`. In both cases then delete `dir/enrolment.json` and `dir/draft.json`. A damaged legacy file, or a `draft.json` without an enrolment (debug scratch list), is left alone.

- [ ] **Step 1: Write the failing tests** (same fixtures as `SavedPlacesTest`)

```kotlin
private val oldEnrolment get() = File(dir, "enrolment.json")
private val oldDraft get() = File(dir, "draft.json")
private fun oldSetup(place: String, cardPlace: String? = null): String = runBlocking {
    val key = keys.key(SavedPlaces.LEGACY_ALIAS) as FakeAdminKeys
    val old = AdminEnrollment(oldEnrolment, key, roots) { now }
    val request = old.request("Sofhia", place)
    if (cardPlace != null) assertEquals(InstallResult.INSTALLED, old.install(certify(key.spki!!, root, day1, place = cardPlace)))
    RegistryDraftStore(oldDraft).run { load(null); update { it.approve(listOf(ap)) } }
    request
}
private fun requestPlace(request: String) = JSONObject(
    String(Base64.getUrlDecoder().decode(request.removePrefix(AdminRequest.PREFIX)))).getString("place_id")

@Test fun waitingRequestBecomesTheFirstPlace() = runBlocking {
    val request = oldSetup("universe2")
    val p = places()
    assertEquals("universe2", p.state.value.activeId)
    assertTrue(p.state.value.places.single().status is AdminStatus.Requested)
    assertEquals(request, p.activeSession()!!.enrollment.requestText())
    assertEquals(listOf(ap), p.activeSession()!!.draft.load(null).approved)
    assertFalse(oldEnrolment.exists()); assertFalse(oldDraft.exists())
    // still the old key: a card for it installs
    val spki = keys.keys.getValue(SavedPlaces.LEGACY_ALIAS).spki!!
    assertEquals(InstallResult.INSTALLED, p.install(certify(spki, root, day1, place = "universe2")))
}

@Test fun theCardDecidesThePlaceAndTheRequestFollows() {
    oldSetup("royale-hotel", cardPlace = "pearl-residence")
    val s = places().activeSession()!!
    assertEquals("pearl-residence", s.placeId)
    assertTrue(s.enrollment.status.value is AdminStatus.Enrolled)
    assertEquals("pearl-residence", requestPlace(s.enrollment.requestText()!!))
}

@Test fun repeatingNeverOverwritesTheCarriedPlace() = runBlocking {
    oldSetup("universe2")
    places().activeSession()!!.draft.run { load(null); update { it.removeAll(listOf(ap.bssid)) } }
    oldSetup("universe2")            // old files still there: an interrupted delete
    val p = places()
    assertEquals(1, p.state.value.places.size)
    assertEquals(emptyList<DraftAp>(), p.activeSession()!!.draft.load(null).approved)
    assertFalse(oldEnrolment.exists())
}

@Test fun interruptedCopyRunsAgain() {
    oldSetup("universe2")
    File(dir, "places/universe2").mkdirs()
    File(dir, "places/universe2/enrolment.json").writeText("{")
    assertEquals("universe2", places().state.value.activeId)
}

@Test fun damagedOrScratchFilesStay() {
    dir.mkdirs(); oldEnrolment.writeText("{"); oldDraft.writeText("{}")
    assertTrue(places().state.value.places.isEmpty())
    assertTrue(oldEnrolment.exists()); assertTrue(oldDraft.exists())
}
```

- [ ] **Step 2: Run `*SavedPlacesMigrationTest`.** Expected: FAIL, no places listed.
- [ ] **Step 3: Implement the carry-over and `alignWithCard`.**
- [ ] **Step 4: Run all `com.example.wave.data.admin.*` tests.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(admin): carry the existing admin setup into saved places`

### Task 4: Screen helpers

**Files:**
- Create: `ui/screens/tools/PlaceRows.kt`
- Test: `ui/PlaceRowsTest.kt` (new)

**Interfaces:**

```kotlin
data class PlaceRow(val placeId: String, val title: String, val statusText: String, val ready: Boolean, val loggedIn: Boolean)
fun placeRows(state: SavedPlacesState): List<PlaceRow>
fun placeHeader(status: AdminStatus?): String?
fun adminListFor(session: PlaceSession?, scratch: RegistryDraftStore, debug: Boolean): RegistryDraftStore?
const val NO_PLACE_REASON = "Log in to a place first (Manage registry)."
```

| Status | `title` | `statusText` | `placeHeader` |
|---|---|---|---|
| Requested | `<adminName> · <placeId>` | `Waiting for ID card` | `<placeId> · Waiting for ID card` |
| Enrolled, VALID | `<adminName> · <placeName>` | `Ready` | `Admin · <placeName>` |
| Enrolled, EXPIRED | same | `Expired` | `<placeName> · Expired` |
| Enrolled, NOT_YET_VALID | same | `Not valid yet` | `<placeName> · Not valid yet` |
| none | — | — | null |

`adminListFor`: the session's list; with no session, `scratch` in debug builds, else null.

- [ ] **Step 1: Write the failing tests**: `rowsFollowTheTable` (one place per table row; assert every field, and `loggedIn` true only for `activeId`), `headersFollowTheTable`, and `listNeedsALoggedInPlaceInRelease` (session → `session.draft`; null + debug → `scratch`; null + release → null).
- [ ] **Step 2: Run `*PlaceRowsTest`.** Expected: FAIL, unresolved references.
- [ ] **Step 3: Implement `PlaceRows.kt`.**
- [ ] **Step 4: Run `*PlaceRowsTest`.** Expected: PASS.
- [ ] **Step 5: Commit** `feat(admin): text and rules for saved places`

### Task 5: The app uses the logged-in place

**Files:**
- Modify: `di/AppContainer.kt`, `ui/screens/tools/SurveyScreen.kt`, `ui/screens/tools/AdminScanScreen.kt`, `ui/screens/tools/AdminAccessScreen.kt`, `ui/screens/tools/PublishFlow.kt`
- Test: `ui/PublishMessageTest.kt`

**Interfaces:**
- `AppContainer`: remove `registryDraft`, `adminKeys`, `adminEnrollment`, `placePublisher`; add `val savedPlaces: SavedPlaces` (dir `files/admin`), `val scratchDraft: RegistryDraftStore` (`files/admin/draft.json`, declared after `savedPlaces`), `fun placePublisher(session: PlaceSession): PlacePublisher`.
- `SurveyRoute`: status and list come from `savedPlaces.state`; ViewModel key `"survey-${activeId}"`, so its list and publisher stay fixed to that place. `ManageRegistryScreen` gains `adminReady: Boolean = true`; the header is `placeHeader(status)`, or "No place logged in (debug scratch list)", green only when ready.
- `AdminScanViewModel(repo, bssid, draftStore: RegistryDraftStore?, tracker, currentRegistry)`; key `"adminscan-$bssid-${activeId}"`. `AdminScanUiState.Loaded` gains `placeLabel: String? = null` and `lockedReason: String? = null`. With no list: both buttons off, `NO_PLACE_REASON` shown, no spinner.
- `AdminAccessRoute` (single-place look until Task 6): status of the logged-in place; Create request → `savedPlaces.add`; install → `savedPlaces.install`; Start over → `savedPlaces.remove(activeId)`; refresh → `savedPlaces.refresh()`.

- [ ] **Step 1: Change the expected texts in `PublishMessageTest`:** `KeyGone` = "This phone's key for this place is gone. Remove the place and add it again."; `CouldNotSign` = "Couldn't sign on this phone. Try again; if it keeps failing, remove the place and add it again."
- [ ] **Step 2: Run `*PublishMessageTest`.** Expected: FAIL on the two texts.
- [ ] **Step 3: Make the changes above.** Add an Admin Scan preview "No place logged in" and a Manage registry preview "Waiting for ID card".
- [ ] **Step 4: Run `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain`.** Expected: BUILD SUCCESSFUL, 0 failures.
- [ ] **Step 5: Commit** `feat(admin): Manage registry and Admin Scan follow the logged-in place`

### Task 6: "Your places" screen

**Files:**
- Modify: `ui/screens/tools/AdminAccessScreen.kt` (move the rows into `ui/screens/tools/PlaceList.kt` if the file passes ~450 lines)

**Interfaces:**

```kotlin
data class AdminAccessActions(
    val back: () -> Unit = {}, val select: (String) -> Unit = {}, val startAdding: () -> Unit = {},
    val cancelAdding: () -> Unit = {}, val createRequest: (String, String) -> Unit = { _, _ -> },
    val share: (String) -> Unit = {}, val copy: (String) -> Unit = {}, val scanCard: () -> Unit = {},
    val pasteCard: () -> Unit = {}, val remove: (String) -> Unit = {}, val openRegistry: () -> Unit = {},
)
@Composable fun AdminAccessScreen(places: List<PlaceRow>, active: AdminStatus?, request: String?, adding: Boolean,
    message: AdminMessage?, actions: AdminAccessActions, modifier: Modifier = Modifier,
    working: Boolean = false, showDebugBypass: Boolean = false)
```

Behaviour (spec "Screen: Manage registry"):
- No places: today's "Become a place admin" form. `adding`: the form titled "Add a place" with Cancel.
- Otherwise "Your places": one row per place (≥ 48dp, selectable semantics, status icon and text; the logged-in row shows a check icon and "Logged in"), then "Add a place", then the logged-in place's actions.
- Waiting, expired or not yet valid: share, copy, scan, paste. Ready: also share and copy (renewal). "Open Manage registry" shows enabled only when ready; the debug bypass stays.
- "Remove this place" confirms first. Title "Remove <placeId> from this phone?", text "This deletes its key, ID card and access point list from this phone. Its published list stays on the server.", button "Remove".
- Switching places clears the message. A successful add closes the form.
- A card passed in as `certText` installs once: remember a `rememberSaveable(certText)` handled flag.

- [ ] **Step 1: Build the screen and route.** Previews: no places; adding; waiting; ready (verified); expired; not valid yet; no place logged in; wrong-place message; no screen lock.
- [ ] **Step 2: Run `.\gradlew.bat testDebugUnitTest assembleDebug --console=plain`.** Expected: BUILD SUCCESSFUL, 0 failures (`AdminAccessLogicTest` unchanged).
- [ ] **Step 3: Check every preview renders with readable text and no clipping.**
- [ ] **Step 4: Commit** `feat(admin): Your places screen, switch between admin places`

### Task 7: Check on the phone

Uses the Xiaomi phone, not the emulator. Ask the user to connect it. Check WAVE is on top before any adb tap.

- [ ] **Step 1:** Ask the user what Manage registry shows now. Install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. If the install is refused, stop and ask; never uninstall.
- [ ] **Step 2:** Manage registry shows the old setup as one logged-in place with the same status and list.
- [ ] **Step 3:** Add a second place. Both are listed; the new one is logged in; its list is empty.
- [ ] **Step 4:** The user signs both cards on the laptop. Scan one: it installs on its place and logs in. Switch to the other place, rotate the screen, leave and return: the login stays (Review Focus 1).
- [ ] **Step 5:** Approve a different network in each place. Each list shows only its own.
- [ ] **Step 6:** Ask before publishing (it changes the live server). Publish both, then read `GET /v1/places/{id}/registry`, decode `registry_b64url`, and confirm each holds only its own BSSIDs.
- [ ] **Step 7:** With the user's agreement, remove one place; the other still publishes.
- [ ] **Step 8:** Report results, then use superpowers:finishing-a-development-branch.
