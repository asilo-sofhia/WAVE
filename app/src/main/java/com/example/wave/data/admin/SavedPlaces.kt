package com.example.wave.data.admin

import com.example.wave.verify.AdminCert
import com.example.wave.verify.AdminRequest
import com.example.wave.verify.CertResult
import com.example.wave.verify.WaveKeys
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Base64

/** One place saved on this phone: its own key, enrolment and access point list. */
class PlaceSession(
    val placeId: String,
    val enrollment: AdminEnrollment,
    val draft: RegistryDraftStore,
    val signer: AdminSigner,
)

/** One row of "Your places". */
data class SavedPlace(val placeId: String, val status: AdminStatus)

/** [activeId] is the place this phone is logged in to, or null. */
data class SavedPlacesState(val places: List<SavedPlace>, val activeId: String?)

/**
 * The places this admin phone is saved for. "Logging in" is choosing one of them: no password, no server account.
 *
 * Under [dir]: `places/<id>/place.json` (key name and order; written last, it marks the place as saved),
 * `places/<id>/enrolment.json`, `places/<id>/draft.json`, and `active_place`. A half-saved or damaged place is
 * skipped. The single setup older versions kept directly in [dir] is carried over on first start.
 */
class SavedPlaces(
    private val dir: File,
    private val keyFor: (alias: String) -> AdminKey,
    private val rootKeys: Map<String, String> = WaveKeys.roots,
    private val clock: () -> Instant = Instant::now,
) {
    private class Entry(val order: Int, val key: AdminKey, val session: PlaceSession)

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()
    private var activeId: String? = null
    private val _state: MutableStateFlow<SavedPlacesState>

    init {
        carryOver()
        load()
        activeId = readText(activeFile)?.takeIf { it in entries }
        _state = MutableStateFlow(snapshot())
    }

    val state: StateFlow<SavedPlacesState> = _state.asStateFlow()

    /** The same instance until the place is removed, so every screen sees one list. */
    fun session(placeId: String): PlaceSession? = synchronized(lock) { entries[placeId]?.session }

    fun activeSession(): PlaceSession? = synchronized(lock) { activeId?.let { entries[it]?.session } }

    /**
     * Saves a new place with its own key and logs in to it. Returns the request text to share.
     * Throws IllegalArgumentException (bad input, or the place is already saved) or [NoScreenLock].
     */
    fun add(adminName: String, placeId: String): String = synchronized(lock) {
        AdminRequest.problem(adminName, placeId)?.let { throw IllegalArgumentException(it) }
        require(placeId !in entries) { "$placeId is already on this phone." }
        val folder = folder(placeId)
        folder.deleteRecursively() // leftovers of a removed or half-saved place must not come back
        val alias = aliasFor(placeId)
        val entry = open(placeId, alias, order = (entries.values.maxOfOrNull { it.order } ?: 0) + 1)
        val text = try {
            entry.session.enrollment.request(adminName, placeId).also { writeMarker(placeId, alias, entry.order) }
        } catch (e: Exception) {
            folder.deleteRecursively()
            throw e
        }
        entries[placeId] = entry
        logIn(placeId)
        text
    }

    /** Logs in to a saved place. An unknown id is ignored. */
    fun select(placeId: String) = synchronized(lock) {
        if (placeId in entries) logIn(placeId)
    }

    /**
     * Installs an ID card on the saved place whose key AND place id it names, and logs in to it.
     * A refused card changes nothing. [switch] false (a card that arrived by itself) keeps the current login.
     */
    fun install(certText: String, switch: Boolean = true): InstallResult = synchronized(lock) {
        if (entries.isEmpty()) return InstallResult.NO_KEY
        val (result, cert) = AdminCert.verify(certText, rootKeys, clock())
        if (cert == null) {
            return when (result) {
                CertResult.UNKNOWN_KEY -> InstallResult.UNKNOWN_KEY
                CertResult.BAD_SIGNATURE -> InstallResult.BAD_SIGNATURE
                else -> InstallResult.MALFORMED
            }
        }
        val wanted = try {
            Base64.getUrlDecoder().decode(cert.adminPublicKey)
        } catch (_: IllegalArgumentException) {
            return InstallResult.NOT_THIS_PHONE
        }
        val sameKey = entries.values.filter { it.key.publicKey()?.contentEquals(wanted) == true }
        if (sameKey.isEmpty()) return InstallResult.NOT_THIS_PHONE
        val target = sameKey.firstOrNull { it.session.placeId == cert.placeId } ?: return InstallResult.WRONG_PLACE
        val outcome = target.session.enrollment.install(certText)
        if (outcome == InstallResult.INSTALLED) {
            if (switch) logIn(cert.placeId) else publish()
        }
        outcome
    }

    /** Deletes one place's key, request, card and list from this phone. Its published list stays on the server. */
    fun remove(placeId: String) = synchronized(lock) {
        val entry = entries[placeId] ?: return
        val folder = folder(placeId)
        File(folder, PLACE_FILE).delete() // first: even if the rest fails, the place is gone after a restart
        try {
            entry.session.enrollment.remove()
        } finally {
            folder.deleteRecursively()
            entries.remove(placeId)
            if (activeId == placeId) {
                activeId = null
                activeFile.delete()
            }
            publish()
        }
    }

    /** Re-checks every ID card's dates. */
    fun refresh() = synchronized(lock) {
        entries.values.forEach { it.session.enrollment.refresh() }
        publish()
    }

    private fun logIn(placeId: String) {
        activeId = placeId
        writeText(activeFile, placeId)
        publish()
    }

    private fun publish() {
        _state.value = snapshot()
    }

    private fun snapshot() = SavedPlacesState(
        entries.values.map { SavedPlace(it.session.placeId, it.session.enrollment.status.value) },
        activeId,
    )

    private val activeFile get() = File(dir, "active_place")

    private fun folder(placeId: String) = File(dir, "places/$placeId")

    private fun open(placeId: String, alias: String, order: Int): Entry {
        val folder = folder(placeId)
        val key = keyFor(alias)
        val session = PlaceSession(
            placeId,
            AdminEnrollment(File(folder, ENROLMENT_FILE), key, rootKeys, clock),
            RegistryDraftStore(File(folder, DRAFT_FILE)),
            key,
        )
        return Entry(order, key, session)
    }

    private fun load() {
        dir.resolve("places").listFiles { f -> f.isDirectory && AdminCert.PLACE_ID.matches(f.name) }.orEmpty()
            .mapNotNull { f ->
                val (alias, order) = readMarker(f.name) ?: return@mapNotNull null
                open(f.name, alias, order).takeIf { it.session.enrollment.status.value != AdminStatus.NotStarted }
            }
            .sortedWith(compareBy({ it.order }, { it.session.placeId }))
            .forEach { entries[it.session.placeId] = it }
    }

    /**
     * Moves the single setup of older versions (enrolment.json + draft.json in [dir]) into a saved place that keeps
     * the old key. Old files are deleted only after the place is saved, so an interrupted run is safe to repeat.
     * A draft without an enrolment (the debug scratch list) stays.
     */
    private fun carryOver() {
        val oldEnrolment = File(dir, ENROLMENT_FILE)
        if (!oldEnrolment.exists()) return
        try {
            val key = keyFor(LEGACY_ALIAS)
            val placeId = when (val s = AdminEnrollment(oldEnrolment, key, rootKeys, clock).status.value) {
                AdminStatus.NotStarted -> return // damaged: left where it is
                is AdminStatus.Requested -> s.placeId
                is AdminStatus.Enrolled -> s.cert.placeId
            }
            if (!AdminCert.PLACE_ID.matches(placeId)) return
            val folder = folder(placeId)
            val oldDraft = File(dir, DRAFT_FILE)
            val saved = readMarker(placeId)
            if (saved == null) {
                // Another place already uses the old key: two places must never share one.
                if (oldKeyTaken()) return
                folder.deleteRecursively()
                folder.mkdirs()
                oldEnrolment.copyTo(File(folder, ENROLMENT_FILE), overwrite = true)
                if (oldDraft.exists()) oldDraft.copyTo(File(folder, DRAFT_FILE), overwrite = true)
                AdminEnrollment(File(folder, ENROLMENT_FILE), key, rootKeys, clock).alignWithCard()
                writeText(activeFile, placeId)
                writeMarker(placeId, LEGACY_ALIAS, order = 0)
            } else if (saved.first != LEGACY_ALIAS) {
                return // not the copy of this setup: keep the old files
            }
            oldDraft.delete()
            oldEnrolment.delete()
        } catch (e: Exception) { // storage or Keystore trouble: keep the old files and try again next start
        }
    }

    private fun oldKeyTaken(): Boolean =
        dir.resolve("places").listFiles().orEmpty().any { readMarker(it.name)?.first == LEGACY_ALIAS }

    /** (key alias, order), or null when the marker is missing or damaged. */
    private fun readMarker(placeId: String): Pair<String, Int>? = try {
        val o = JSONObject(File(folder(placeId), PLACE_FILE).readText())
        (o.get("alias") as String) to o.getInt("order")
    } catch (_: Exception) {
        null
    }

    private fun writeMarker(placeId: String, alias: String, order: Int) =
        writeText(File(folder(placeId), PLACE_FILE), JSONObject().put("alias", alias).put("order", order).toString())

    private fun readText(file: File): String? = try {
        file.readText().trim()
    } catch (_: IOException) {
        null
    }

    private fun writeText(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Couldn't save ${file.name}")
        }
    }

    companion object {
        /** The key name older versions used: the carried-over place keeps it. */
        const val LEGACY_ALIAS = "wave_admin_p256"
        fun aliasFor(placeId: String) = "${LEGACY_ALIAS}_$placeId"

        private const val PLACE_FILE = "place.json"
        private const val ENROLMENT_FILE = "enrolment.json"
        private const val DRAFT_FILE = "draft.json"
    }
}
