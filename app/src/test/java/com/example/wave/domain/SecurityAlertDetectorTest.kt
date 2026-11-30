package com.example.wave.domain

import com.example.wave.data.fake.FakeFixtures
import com.example.wave.model.SecurityType
import com.example.wave.model.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The three alert scenarios, plus the cases that must stay silent. */
class SecurityAlertDetectorTest {

    private val campus = FakeFixtures.campus // BATSTATEU-ICT, Verified
    private val campus2 = campus.copy(bssid = "00:00:5e:00:53:02") // a second Verified radio of the same network
    private val twin = FakeFixtures.twin // BATSTATEU-ICT, Warning (fails the registry check)
    private val home = FakeFixtures.library // Unknown (not registered)

    private fun detector(start: com.example.wave.model.NetworkUi?, sameName: List<com.example.wave.model.NetworkUi> = emptyList()) =
        SecurityAlertDetector().also { it.update(start, sameName) }

    @Test
    fun aSuspiciousAccessPointNearbyIsRaisedOncePerSession() {
        val d = SecurityAlertDetector()
        val first = d.update(campus, listOf(campus, twin))
        assertEquals(1, first.size)
        val alert = first.single() as SecurityAlert.SuspiciousNearby
        assertEquals(twin.bssid, alert.suspect.bssid)
        assertEquals(QrJoinAdvice.FakeReason.REGISTRY, alert.why)

        // Next scan results: still there, still active, but not raised (notified) again.
        assertTrue(d.update(campus, listOf(campus, twin)).isEmpty())
        assertEquals(1, d.active.size)

        // Gone from the scan: no longer active.
        d.update(campus, listOf(campus))
        assertTrue(d.active.isEmpty())
    }

    @Test
    fun anOpenCopyOfAProtectedUnregisteredNetworkIsSuspicious() {
        val openCopy = home.copy(bssid = "02:11:22:33:44:55", security = SecurityType.OPEN)
        val alert = SecurityAlertDetector().update(home, listOf(home, openCopy)).single() as SecurityAlert.SuspiciousNearby
        assertEquals(QrJoinAdvice.FakeReason.OPEN_COPY, alert.why)
    }

    @Test
    fun anUnknownBssidOrAStrongerSignalAloneIsNotAnAlert() {
        // A home router's other radio: unregistered, same security, much stronger. Not proof of anything.
        val otherRadio = home.copy(bssid = "d8:42:f7:78:c8:0d", signal = -30)
        assertTrue(SecurityAlertDetector().update(home, listOf(home, otherRadio)).isEmpty())
        // A second Verified radio of a registered network: fine.
        assertTrue(SecurityAlertDetector().update(campus, listOf(campus, campus2)).isEmpty())
    }

    @Test
    fun switchingToAWarningAccessPointIsAConnectionChangeWarning() {
        val d = detector(campus)
        val alert = d.update(twin, emptyList()).single() as SecurityAlert.ConnectionChanged
        assertTrue(alert.warning)
        assertEquals(campus.bssid, alert.from?.bssid)
        assertEquals(twin.bssid, alert.to.bssid)
        assertEquals(listOf(alert), d.active) // shown in-app while still on it
        assertTrue(d.update(twin, emptyList()).isEmpty()) // not raised twice
    }

    @Test
    fun leavingATrustedAccessPointForAnUnverifiedOneIsACaution() {
        val unverified = campus.copy(bssid = "00:00:5e:00:53:99", verdict = Verdict.UNKNOWN)
        val alert = detector(campus).update(unverified, emptyList()).single() as SecurityAlert.ConnectionChanged
        assertTrue(!alert.warning)
    }

    @Test
    fun legitimateRoamingBetweenTrustedAccessPointsIsSilent() {
        val d = detector(campus)
        assertTrue(d.update(campus2, listOf(campus, campus2)).isEmpty())
        assertTrue(d.update(campus, listOf(campus, campus2)).isEmpty())
    }

    @Test
    fun roamingBetweenAHomeRoutersRadiosIsSilent() {
        val radio2 = home.copy(bssid = "d8:42:f7:78:c8:0d")
        assertTrue(detector(home).update(radio2, listOf(home, radio2)).isEmpty())
    }

    @Test
    fun alreadyConnectedAtStartIsNotAChangeButANewConnectionIs() {
        val d = SecurityAlertDetector()
        assertTrue(d.update(twin, emptyList()).isEmpty()) // baseline: WAVE just started on it
        d.update(null, emptyList()) // Wi-Fi off
        val again = d.update(twin, emptyList())
        assertTrue(again.single() is SecurityAlert.ConnectionChanged) // Android joined it again on its own
    }

    @Test
    fun aNewSessionCanRaiseTheSameNearbyAlertAgain() {
        val d = SecurityAlertDetector()
        assertEquals(1, d.update(campus, listOf(campus, twin)).size)
        d.update(null, emptyList())
        assertEquals(1, d.update(campus, listOf(campus, twin)).size)
    }
}
