package com.example.wave.di

import com.example.wave.alerts.AlertNavigation
import com.example.wave.alerts.AlertNotifier
import com.example.wave.alerts.AlertPreferences
import com.example.wave.alerts.NotificationAccess
import com.example.wave.alerts.SecurityAlertMonitor
import android.content.Context
import com.example.wave.data.ExitPathChecker
import com.example.wave.data.LocationPermissionGate
import com.example.wave.data.NetworkClassifier
import com.example.wave.data.QrVerifier
import com.example.wave.data.RegistryRepository
import com.example.wave.data.ScanRepository
import com.example.wave.data.admin.AdminCardDelivery
import com.example.wave.data.admin.HttpPlaceServer
import com.example.wave.data.admin.KeystoreAdminKeys
import com.example.wave.data.admin.PlacePublisher
import com.example.wave.data.admin.PlaceSession
import com.example.wave.data.admin.SavedPlaces
import com.example.wave.data.admin.RegistryDraftStore
import com.example.wave.data.admin.SignalTracker
import com.example.wave.data.exitpath.ExitPathFetcher
import com.example.wave.data.exitpath.HttpExitPathFetcher
import com.example.wave.data.exitpath.ServerExitPathChecker
import com.example.wave.data.exitpath.ServerSettings
import com.example.wave.data.fake.FakeExitPathChecker
import com.example.wave.data.fake.FakeLocationPermissionGate
import com.example.wave.data.fake.FakeQrVerifier
import com.example.wave.data.fake.FakeScanRepository
import com.example.wave.data.fake.ScenarioStore
import com.example.wave.data.qr.QrImageReader
import com.example.wave.data.qr.SignedQrVerifier
import com.example.wave.data.registry.CombinedRegistryRepository
import com.example.wave.data.registry.HttpPlaceDirectory
import com.example.wave.data.registry.HttpRegistryDownloader
import com.example.wave.data.registry.PlaceListStore
import com.example.wave.data.registry.PlaceListsRepository
import com.example.wave.data.registry.RegistryCache
import com.example.wave.data.registry.RegistrySync
import com.example.wave.data.registry.SignatureRegistryVerifier
import com.example.wave.data.registry.SyncingRegistryRepository
import com.example.wave.data.registry.readBundledRegistry
import com.example.wave.data.wifi.AndroidLocationPermissionGate
import com.example.wave.data.wifi.AndroidWifiScanner
import com.example.wave.data.wifi.WifiJoiner
import com.example.wave.data.wifi.WifiScanRepository
import com.example.wave.domain.RegistryClassifier
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.last
import com.example.wave.model.needsExitPathCheck
import com.example.wave.model.withExitPath
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual DI. Screens only see the interfaces below; real and fake implementations are swapped here only.
 *
 * [realWifi] (default on, switchable in the debug menu, applied on restart):
 * - on:  real Wi-Fi scanning, connection and location permission, judged against the signed registry bundled
 *        in the app (debug builds: your home test registry, if backend/registry has a signed one). Verified
 *        networks also get the exit-path check from the WAVE server in [serverSettings] (CONTRACT §4).
 * - off: the demo scenarios (fake data), exactly as in the frontend phase.
 * QR codes are read from the camera / gallery in both modes; real mode verifies their signature for real.
 */
class AppContainer(context: Context) {
    /** Background work (registry sync, scans). A failure there is logged, never a crash. */
    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
                CoroutineExceptionHandler { _, e -> android.util.Log.w("WaveApp", "Background task failed", e) },
    )
    private val prefs = context.getSharedPreferences("wave_prefs", Context.MODE_PRIVATE)

    val onboarding = OnboardingPrefs(prefs)

    /** True = real Wi-Fi data; false = demo scenarios. Read once per process start. */
    val realWifi: Boolean = prefs.getBoolean(KEY_REAL_WIFI, true)

    /** Saves the choice; the caller restarts the app so every screen picks it up. */
    fun setRealWifi(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REAL_WIFI, enabled).commit()
    }

    /** Demo-only state. [demo] is what the debug menu sees (scenarios still drive the fake QR results). */
    private val store = ScenarioStore(
        initialLocationGranted = prefs.getBoolean(KEY_FAKE_LOCATION, false),
        onLocationChanged = { prefs.edit().putBoolean(KEY_FAKE_LOCATION, it).apply() },
    )
    val demo: ScenarioStore? = store

    /** Non-null with real Wi-Fi: MainActivity attaches its permission launcher to it. */
    val androidPermissionGate: AndroidLocationPermissionGate? =
        if (realWifi) AndroidLocationPermissionGate(context) else null

    val locationPermission: LocationPermissionGate = androidPermissionGate ?: FakeLocationPermissionGate(store)

    /** The WAVE server's address: set in the debug menu, default from the wave.serverUrl Gradle property. */
    val serverSettings = ServerSettings(prefs)

    /**
     * The signed registry: the newer of the copy bundled in the app and the copy saved on the phone, updated from
     * the server's /v1/registry on start and on Refresh (never to an older version). Only trusted after its
     * Ed25519 signature checks out; Missing until then.
     */
    private val syncingRegistry = SyncingRegistryRepository(
        bundled = { readBundledRegistry(context) },
        cache = RegistryCache(File(context.filesDir, "registry")),
        downloader = HttpRegistryDownloader(serverSettings::current),
        verifier = SignatureRegistryVerifier(),
    ).also { repo -> appScope.launch { repo.start() } }

    /**
     * Every place's signed list (CONTRACT §7), checked from the root key down and saved on the phone. Downloaded
     * at start and on Refresh, only for places whose version went up.
     */
    private val placeLists = PlaceListsRepository(
        HttpPlaceDirectory(serverSettings::current),
        PlaceListStore(File(context.filesDir, "places")),
    ).also { repo -> appScope.launch { repo.loadLocal(); repo.sync() } }

    /** What every screen judges against: the school list merged with every place's list. */
    private val combinedRegistry =
        CombinedRegistryRepository(syncingRegistry, placeLists.lists, { placeLists.sync() }, appScope)
    val registryRepository: RegistryRepository = combinedRegistry

    /** The places this phone is a saved admin for (CONTRACT §6), each with its own Keystore key, card and list. */
    val savedPlaces = SavedPlaces(File(context.filesDir, "admin"), keyFor = { KeystoreAdminKeys(context, it) })

    /** The signal seen per access point this session: measurements, so shared by every place. */
    val signalTracker = SignalTracker()

    private val placeServer = HttpPlaceServer(serverSettings::current)

    /** Publish from the phone: sign that place's list with its key and upload it (CONTRACT §4, §7). */
    fun placePublisher(session: PlaceSession) = PlacePublisher(session.enrollment, session.signer, placeServer)

    /**
     * Sends a place's admin request to the WAVE server and installs the owner's ID card when it's ready. Installing
     * this way never changes which place is logged in.
     */
    val adminCardDelivery = AdminCardDelivery(placeServer) { savedPlaces.install(it, switch = false) }

    /** Asks the server for its registry now (debug menu's Update registry button). */
    val registrySync: suspend () -> RegistrySync = { syncingRegistry.sync(force = true) }

    val classifier: NetworkClassifier = RegistryClassifier()

    /** Security Alerts: the user's notification choices, Android's permission state, and the notifier. */
    val alertPrefs = AlertPreferences(prefs)
    private val alertNotifier = AlertNotifier(context)
    val notificationAccess = NotificationAccess(context)

    private val androidScanner: AndroidWifiScanner? =
        if (realWifi) AndroidWifiScanner(context, appScope, locationPermission.granted) else null

    val scanRepository: ScanRepository =
        if (androidScanner != null) {
            WifiScanRepository(
                scanner = androidScanner,
                registry = registryRepository.state,
                classifier = classifier,
                scope = appScope,
                placeCount = { placeLists.lists.value.size },
            )
        } else {
            FakeScanRepository(store, appScope)
        }

    /** Real Wi-Fi mode checks QR signatures for real (CONTRACT §3); demo mode answers from the scenario. */
    val qrVerifier: QrVerifier = if (realWifi) SignedQrVerifier(registryRepository.state) else FakeQrVerifier(store)

    /** Joins a network from a QR code (Android's "Save this network?" sheet). Null in demo mode: demos never join. */
    val wifiJoiner: WifiJoiner? = if (realWifi) WifiJoiner(context) else null

    /** Reads QR codes from the camera and from gallery pictures (ML Kit, offline). Used in both modes. */
    val qrImageReader: QrImageReader by lazy { QrImageReader(context) }

    /** One request to the server over the current Wi-Fi. Null in demo mode. Also used by the debug menu's Test button. */
    val exitPathFetcher: ExitPathFetcher? =
        androidScanner?.let { scanner -> HttpExitPathFetcher(serverSettings::current) { scanner.currentNetwork } }

    val exitPathChecker: ExitPathChecker =
        exitPathFetcher?.let { ServerExitPathChecker(it, registryRepository.state, asnsFor = combinedRegistry::asnsFor) } ?: FakeExitPathChecker(store)

    init {
        androidScanner?.let { scanner ->
            appScope.launch {
                scanner.newConnections.collectLatest { join ->
                    if (!alertPrefs.notifications.value || scanner.currentNetwork != join.network) return@collectLatest
                    val network = join.bssid?.let { bssid ->
                        scanRepository.checkConnection()?.takeIf { it.bssid.equals(bssid, ignoreCase = true) }
                    }
                    if (scanner.currentNetwork != join.network) return@collectLatest
                    val effective = if (network != null && network.needsExitPathCheck()) {
                        network.withExitPath(exitPathChecker.check(network).last())
                    } else network
                    val sameAccessPoint = join.bssid == null || scanner.connection.value?.bssid == join.bssid
                    if (scanner.currentNetwork == join.network && sameAccessPoint && alertPrefs.notifications.value) {
                        alertNotifier.postConnection(join.ssid, effective?.verdict)
                    }
                }
            }
        }
    }

    /** Watches the connection while WAVE runs; in-app warnings always, notifications when allowed. */
    val securityAlerts = SecurityAlertMonitor(scanRepository, alertPrefs, notificationAccess, alertNotifier, appScope)

    /** Which screen a tapped notification opens. */
    val alertNavigation = AlertNavigation()

    private companion object {
        const val KEY_FAKE_LOCATION = "fake_location_granted"
        const val KEY_REAL_WIFI = "real_wifi"
    }
}

class OnboardingPrefs(private val prefs: android.content.SharedPreferences) {
    var splashSeen: Boolean
        get() = prefs.getBoolean("splash_seen", false)
        set(value) = prefs.edit().putBoolean("splash_seen", value).apply()
}
