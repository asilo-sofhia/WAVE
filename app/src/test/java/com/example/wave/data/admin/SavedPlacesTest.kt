package com.example.wave.data.admin

import com.example.wave.model.SecurityType
import com.example.wave.model.WifiBand
import com.example.wave.verify.AdminRequest
import com.google.crypto.tink.subtle.Ed25519Sign
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Base64

class SavedPlacesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val day1: Instant = Instant.parse("2026-11-24T00:00:00Z")
    private val now: Instant = day1.plus(Duration.ofHours(1))
    private val root = Ed25519Sign.KeyPair.newKeyPair()
    private val roots = mapOf("wave-root-test" to Base64.getUrlEncoder().withoutPadding().encodeToString(root.publicKey))
    private val keys = mutableMapOf<String, FakeAdminKeys>()
    private var createFailure: Exception? = null
    private val dir get() = File(tmp.root, "admin")
    private val ap = DraftAp("00:1a:2b:00:00:01", "NET", SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 36, "", -80, -30, DraftSource.SURVEYED)

    private fun key(alias: String): FakeAdminKeys = keys.getOrPut(alias) { FakeAdminKeys() }.also { it.createFailure = createFailure }
    private fun places() = SavedPlaces(dir, ::key, roots) { now }
    private fun ids(p: SavedPlaces) = p.state.value.places.map { it.placeId }
    private fun spki(p: String) = keys.getValue(SavedPlaces.aliasFor(p)).spki!!
    private fun two() = places().also { it.add("S", "a"); it.add("S", "b") }
    private fun card(keyOf: String, place: String = keyOf, issued: Instant = day1, days: Long = 30) =
        certify(spki(keyOf), root, issued, days = days, place = place)

    @Test fun eachPlaceGetsItsOwnKey() {
        val p = places()
        p.add("Sofhia", "universe2")
        p.add("Ana", "royale-hotel")
        assertFalse(spki("universe2").contentEquals(spki("royale-hotel")))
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
        createFailure = NoScreenLock()
        assertThrows(NoScreenLock::class.java) { p.add("Sofhia", "universe2") }
        assertEquals(emptyList<String>(), ids(p))
        assertFalse(File(dir, "places/universe2").exists())
    }

    @Test fun selectSwitchesAndSurvivesRestart() {
        val p = two()
        p.select("a")
        p.select("nope")
        assertEquals("a", p.state.value.activeId)
        assertEquals("a", places().activeSession()!!.placeId)
        assertSame(p.session("a"), p.activeSession())
    }

    @Test fun listsAreSeparate() = runBlocking {
        val p = two()
        p.session("a")!!.draft.run { load(null); update { it.approve(listOf(ap)) } }
        assertEquals(emptyList<DraftAp>(), p.session("b")!!.draft.load(null).approved)
        assertEquals(listOf(ap), places().session("a")!!.draft.load(null).approved)
    }

    @Test fun removeTouchesOnlyThatPlace() {
        val p = two()
        p.remove("b")
        assertNull(keys.getValue(SavedPlaces.aliasFor("b")).spki)
        assertNotNull(keys.getValue(SavedPlaces.aliasFor("a")).spki)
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

    // ---- ID cards ----

    @Test fun cardGoesToItsPlaceAndLogsIn() {
        val p = two()
        assertEquals(InstallResult.INSTALLED, p.install(card("a")))
        assertEquals("a", p.state.value.activeId)
        assertTrue(p.state.value.places[0].status is AdminStatus.Enrolled)
        assertTrue(p.state.value.places[1].status is AdminStatus.Requested)
    }

    @Test fun refusedCardsChangeNothing() {
        val p = two()
        val before = p.state.value
        val stranger = Ed25519Sign.KeyPair.newKeyPair()
        assertEquals(InstallResult.WRONG_PLACE, p.install(card("a", place = "b")))
        assertEquals(InstallResult.NOT_THIS_PHONE, p.install(certify(newP256(), root, day1, place = "a")))
        assertEquals(InstallResult.EXPIRED, p.install(card("a", issued = day1.minus(Duration.ofDays(60)))))
        assertEquals(InstallResult.NOT_YET_VALID, p.install(card("a", issued = day1.plus(Duration.ofDays(5)))))
        assertEquals(InstallResult.BAD_SIGNATURE, p.install(certify(spki("a"), stranger, day1, place = "a")))
        assertEquals(InstallResult.MALFORMED, p.install("nope"))
        assertEquals(before, p.state.value)
        assertEquals(InstallResult.NO_KEY, SavedPlaces(File(tmp.root, "none"), ::key, roots) { now }.install(card("a")))
    }

    @Test fun aNewCardReplacesTheOld() {
        val p = two()
        p.install(card("a", days = 30))
        p.install(card("a", days = 365))
        val cert = (p.session("a")!!.enrollment.status.value as AdminStatus.Enrolled).cert
        assertEquals(day1.plus(Duration.ofDays(365)), cert.expiresAt)
    }

    @Test fun publishingStaysWithItsPlaceAfterASwitch() = runBlocking {
        val p = two()
        p.install(card("a"))
        p.install(card("b"))
        val a = p.session("a")!!
        val server = FakePlaceServer()
        val publisher = PlacePublisher(a.enrollment, a.signer, server) { now }
        p.select("b")
        publisher.publish(RegistryDraft(0, emptyList(), listOf(ap), emptyList()))
        assertEquals("a", server.uploads.single().first)
        assertEquals(1, keys.getValue(SavedPlaces.aliasFor("a")).signed)
        assertEquals(0, keys.getValue(SavedPlaces.aliasFor("b")).signed)
    }

    @Test fun aDeliveredCardInstallsWithoutSwitching() {
        val p = two()
        assertEquals(InstallResult.INSTALLED, p.install(card("a"), switch = false))
        assertEquals("b", p.state.value.activeId)
        assertTrue(p.state.value.places[0].status is AdminStatus.Enrolled)
    }

    @Test fun anOlderBuildsSetupNeverSharesTheOldKey() {
        oldSetup("universe2")
        places()
        oldSetup("royale-hotel") // an older build made another request with the same key
        assertEquals(listOf("universe2"), ids(places()))
        assertTrue(oldEnrolment.exists())
    }

    // ---- Carrying over the single setup of older versions ----

    private val oldEnrolment get() = File(dir, "enrolment.json")
    private val oldDraft get() = File(dir, "draft.json")

    private fun oldSetup(place: String, cardPlace: String? = null): String = runBlocking {
        val key = key(SavedPlaces.LEGACY_ALIAS)
        val old = AdminEnrollment(oldEnrolment, key, roots) { now }
        val request = old.request("Sofhia", place)
        if (cardPlace != null) {
            assertEquals(InstallResult.INSTALLED, old.install(certify(key.spki!!, root, day1, place = cardPlace)))
        }
        RegistryDraftStore(oldDraft).run { load(null); update { it.approve(listOf(ap)) } }
        request
    }

    @Test fun waitingRequestBecomesTheFirstPlace() = runBlocking {
        val request = oldSetup("universe2")
        val p = places()
        assertEquals("universe2", p.state.value.activeId)
        assertTrue(p.state.value.places.single().status is AdminStatus.Requested)
        assertEquals(request, p.activeSession()!!.enrollment.requestText())
        assertEquals(listOf(ap), p.activeSession()!!.draft.load(null).approved)
        assertFalse(oldEnrolment.exists())
        assertFalse(oldDraft.exists())
        // Still the old key: a card made for it installs.
        val spki = keys.getValue(SavedPlaces.LEGACY_ALIAS).spki!!
        assertEquals(InstallResult.INSTALLED, p.install(certify(spki, root, day1, place = "universe2")))
    }

    @Test fun theCardDecidesThePlaceAndTheRequestFollows() {
        oldSetup("royale-hotel", cardPlace = "pearl-residence")
        val s = places().activeSession()!!
        assertEquals("pearl-residence", s.placeId)
        assertTrue(s.enrollment.status.value is AdminStatus.Enrolled)
        val request = s.enrollment.requestText()!!.removePrefix(AdminRequest.PREFIX)
        assertEquals("pearl-residence", JSONObject(String(Base64.getUrlDecoder().decode(request))).getString("place_id"))
    }

    @Test fun repeatingNeverOverwritesTheCarriedPlace() = runBlocking {
        oldSetup("universe2")
        places().activeSession()!!.draft.run { load(null); update { it.removeAll(listOf(ap.bssid)) } }
        oldSetup("universe2") // old files still there: an interrupted delete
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
        dir.mkdirs()
        oldEnrolment.writeText("{")
        oldDraft.writeText("{}")
        assertTrue(places().state.value.places.isEmpty())
        assertTrue(oldEnrolment.exists())
        assertTrue(oldDraft.exists())
    }
}
