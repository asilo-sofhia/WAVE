package com.example.wave.data.admin

import com.example.wave.data.exitpath.ExitPathAnswer
import com.example.wave.data.exitpath.ExitPathFetcher
import com.example.wave.model.CampusAsn
import com.example.wave.model.NetworkUi
import com.example.wave.model.SecurityType
import com.example.wave.model.WifiBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ProviderAutoDetectTest {

    private fun ap(bssid: String, ssid: String) =
        DraftAp(bssid, ssid, SecurityType.WPA2_PERSONAL, WifiBand.GHZ_5, 36, "", -85, -30, DraftSource.SURVEYED)

    @Test
    fun needsProviderOnlyForApprovedNetworksWithoutOne() {
        val d = RegistryDraft.empty(0).approve(listOf(ap("00:00:5e:00:53:01", "Library"), ap("00:00:5e:00:53:02", "Library")))
        assertTrue(d.needsProvider("00:00:5E:00:53:02"))
        assertFalse(d.needsProvider("00:00:5e:00:53:99")) // not approved
        val set = d.withNetworkAsn("00:00:5e:00:53:01", CampusAsn(4775, "Globe"))!!
        assertFalse(set.needsProvider("00:00:5e:00:53:02")) // the other radio of the same network
    }

    /** Connected to an approved Wi-Fi without a provider: detected and saved, and never replaced afterwards. */
    @Test
    fun detectsTheConnectedWifiByItself() = runBlocking {
        val dir: File = Files.createTempDirectory("auto").toFile()
        val store = RegistryDraftStore(File(dir, "draft.json"))
        store.load(null)
        store.update { it.approve(listOf(ap("00:00:5e:00:53:01", "Library"))) }
        val connection = MutableStateFlow<NetworkUi?>(null)
        var calls = 0
        val fetcher = ExitPathFetcher { calls++; ExitPathAnswer(publicIp = null, asn = 4775, asName = "GLOBE-TELECOM-AS - Globe Telecoms", note = null) }
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            ProviderAutoDetect(
                scope, connection, MutableStateFlow(SavedPlacesState(emptyList(), "p")), { store }, fetcher, { null }, retryDelayMs = 10,
            ).start()
            connection.value = com.example.wave.data.fake.FakeFixtures.campus.copy(bssid = "00:00:5E:00:53:01")
            val d = withTimeout(5_000) { store.draft.first { it != null && !it.needsProvider("00:00:5e:00:53:01") } }!!
            assertEquals(listOf(4775), d.networkAsns("Library", SecurityType.WPA2_PERSONAL).map { it.asn })
            assertEquals(1, calls)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }
}
