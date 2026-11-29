package com.example.wave.data.wifi

import com.example.wave.data.RegistryState
import com.example.wave.data.ScanBatch
import com.example.wave.data.WifiConnection
import com.example.wave.data.WifiScanner
import com.example.wave.domain.RegistryClassifier
import com.example.wave.model.NetworkUi
import com.example.wave.model.Registry
import com.example.wave.model.RegistryAp
import com.example.wave.model.RegistryNetwork
import com.example.wave.model.ScanObservation
import com.example.wave.model.SecurityType
import com.example.wave.model.Verdict
import com.example.wave.model.WifiBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The connected network is judged against the registry and keeps its readings live. */
class WifiScanRepositoryTest {

    private val scope = CoroutineScope(Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    private class FakeScanner : WifiScanner {
        override val connection = MutableStateFlow<WifiConnection?>(null)
        override val latest = MutableStateFlow<ScanBatch?>(null)
        override suspend fun scan(): ScanBatch = latest.value ?: ScanBatch(emptyList(), 0, fresh = false)
    }

    /** Same shape as backend/registry/registry.home-dev.json. */
    private val home = Registry(
        schema = "wave-registry/1", version = 1, keyId = "wave-dev",
        issuedAt = Instant.parse("2026-11-10T00:00:00Z"), expiresAt = Instant.parse("2026-12-31T00:00:00Z"),
        campusAsns = emptyList(),
        networks = listOf(
            RegistryNetwork(
                "GFiber_8C809", SecurityType.WPA2_PERSONAL,
                listOf(RegistryAp("d8:42:f7:78:c8:0d", WifiBand.GHZ_2_4, 12, "Home router", -85, -30)),
            ),
        ),
    )

    private fun scanned(rssi: Int) = ScanObservation(
        ssid = "GFiber_8C809", bssid = "d8:42:f7:78:c8:0d", capabilities = "[RSN-PSK-CCMP][ESS]",
        security = SecurityType.WPA2_PERSONAL, band = WifiBand.GHZ_2_4, channel = 12, frequencyMhz = 2467,
        channelWidthMhz = 20, wifiStandard = null, rssi = rssi, timestampMillis = 0,
    )

    private fun connected(rssi: Int) = WifiConnection(
        ssid = "GFiber_8C809", bssid = "d8:42:f7:78:c8:0d", frequencyMhz = 2467, rssi = rssi,
        capabilitiesHint = "[RSN-PSK-CCMP]", linkSpeedMbps = 144, ipAddress = "192.168.1.23",
        gateway = "192.168.1.1", dnsServers = listOf("192.168.1.1"),
    )

    private fun repo(scanner: FakeScanner, registry: StateFlow<RegistryState>) =
        WifiScanRepository(scanner, registry, RegistryClassifier(), scope)

    private fun StateFlow<NetworkUi?>.awaitFirst(predicate: (NetworkUi?) -> Boolean) =
        runBlocking { withTimeout(2_000) { first(predicate) } }

    @Test
    fun registeredConnectionIsVerifiedWithLiveDetails() {
        val scanner = FakeScanner().apply {
            latest.value = ScanBatch(listOf(scanned(rssi = -70)), 0, fresh = true)
            connection.value = connected(rssi = -56)
        }
        val repo = repo(scanner, MutableStateFlow(RegistryState.Ready(home)))

        val network = repo.connection.awaitFirst { it != null }!!
        assertEquals(Verdict.VERIFIED, network.verdict)
        assertEquals(-56, network.signal) // live WifiInfo reading, not the older scan's -70
        assertEquals("192.168.1.23", network.connection?.ipAddress)
        assertEquals(144, network.connection?.linkSpeedMbps)

        scanner.connection.value = connected(rssi = -61) // signal changes while connected
        assertEquals(-61, repo.connection.awaitFirst { it?.signal == -61 }!!.signal)
        assertEquals(Verdict.VERIFIED, repo.connection.value!!.verdict)
    }

    @Test
    fun withoutAVerifiedRegistryTheSameConnectionIsUnknown() {
        val scanner = FakeScanner().apply { connection.value = connected(rssi = -56) }
        val repo = repo(scanner, MutableStateFlow(RegistryState.Missing("signature doesn't match the file")))
        assertEquals(Verdict.UNKNOWN, repo.connection.awaitFirst { it != null }!!.verdict)
    }

    private fun radio(bssid: String, band: WifiBand, channel: Int, freq: Int, rssi: Int, ssid: String = "GFiber_8C809") =
        scanned(rssi).copy(ssid = ssid, bssid = bssid, band = band, channel = channel, frequencyMhz = freq)

    @Test
    fun accessPointsComeFromTheNewestResultsEvenWithoutANetworksScan() {
        // Connected to the 5 GHz radio; Android's latest results also hold the 2.4 GHz radio and another network.
        // No scanNearby() has run (e.g. details opened from Monitor, or right after a restart).
        val scanner = FakeScanner().apply {
            latest.value = ScanBatch(
                listOf(
                    radio("d8:42:f7:78:c8:0e", WifiBand.GHZ_5, 56, 5280, -40),
                    radio("d8:42:f7:78:c8:0d", WifiBand.GHZ_2_4, 13, 2472, -45),
                    radio("d8:42:f7:78:c8:0d", WifiBand.GHZ_2_4, 13, 2472, -60), // repeat of the same BSSID
                    radio("aa:bb:cc:dd:ee:ff", WifiBand.GHZ_2_4, 1, 2412, -70, ssid = "Neighbour"),
                ),
                1_000, fresh = true,
            )
            connection.value = connected(-41).copy(bssid = "d8:42:f7:78:c8:0e", frequencyMhz = 5280)
        }
        val repo = repo(scanner, MutableStateFlow(RegistryState.Missing()))
        val current = repo.connection.awaitFirst { it != null }!!

        val aps = repo.accessPointsOf(current)
        assertEquals(setOf("d8:42:f7:78:c8:0e", "d8:42:f7:78:c8:0d"), aps.map { it.bssid }.toSet()) // both radios, once each
        assertEquals(setOf("d8:42:f7:78:c8:0e", "d8:42:f7:78:c8:0d", "aa:bb:cc:dd:ee:ff"), repo.latestScanBssids())
        // Inspecting the 2.4 GHz radio still lists both (the list never filters by the selected BSSID).
        val other = repo.findNetwork("d8:42:f7:78:c8:0d")!!
        assertEquals(2, repo.accessPointsOf(other).size)
    }

    @Test
    fun nothingIsInventedWhenAndroidHasNoResults() {
        val scanner = FakeScanner().apply { connection.value = connected(-56) }
        val repo = repo(scanner, MutableStateFlow(RegistryState.Missing()))
        val current = repo.connection.awaitFirst { it != null }!!
        assertEquals(listOf(current.bssid), repo.accessPointsOf(current).map { it.bssid })
        assertNull(repo.latestScanBssids())
    }

    @Test
    fun hiddenBssidMeansNoConnectionToJudge() {
        val scanner = FakeScanner().apply { connection.value = connected(-56).copy(bssid = null) }
        val repo = repo(scanner, MutableStateFlow(RegistryState.Ready(home)))
        runBlocking { kotlinx.coroutines.delay(200) }
        assertNull(repo.connection.value)
    }
}
