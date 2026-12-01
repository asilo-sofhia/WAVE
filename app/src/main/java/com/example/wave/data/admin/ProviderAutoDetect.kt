package com.example.wave.data.admin

import com.example.wave.data.exitpath.ExitPathFetcher
import com.example.wave.model.CampusAsn
import com.example.wave.model.NetworkUi
import com.example.wave.model.Registry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fills in each approved Wi-Fi's internet provider by itself: while this phone is connected to an approved access
 * point of the logged-in place whose network has no provider yet, it asks the WAVE server which provider the
 * connection exits through and saves it on that network. It never replaces a provider that is already set
 * (so a later look-alike can't change it); removing and re-approving the network starts over.
 */
class ProviderAutoDetect(
    private val scope: CoroutineScope,
    private val connection: StateFlow<NetworkUi?>,
    private val places: StateFlow<SavedPlacesState>,
    /** The place's approved/blocked list store. */
    private val draftOf: (placeId: String) -> RegistryDraftStore?,
    private val fetcher: ExitPathFetcher,
    private val currentRegistry: () -> Registry?,
    private val retryDelayMs: Long = 15_000,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() = scope.launch {
        val bssid = connection.map { it?.bssid?.lowercase() }.distinctUntilChanged()
        val session = places.map { it.activeId }.distinctUntilChanged().map { id -> id?.let(draftOf) }
        combine(bssid, session) { b, s -> b to s }
            .flatMapLatest { (b, s) ->
                if (b == null || s == null) {
                    emptyFlow()
                } else {
                    flow {
                        s.load(currentRegistry())
                        // Re-checked on every change, so approving the Wi-Fi you're on detects it right away.
                        s.draft.filterNotNull().map { it.needsProvider(b) }.distinctUntilChanged().collect { emit(it) }
                    }.map { needed -> if (needed) b to s else null }
                }
            }
            .collectLatest { job -> if (job != null) detect(job.first, job.second) }
    }

    private suspend fun detect(bssid: String, store: RegistryDraftStore) {
        repeat(3) { attempt ->
            if (attempt > 0) delay(retryDelayMs)
            val answer = try {
                withTimeoutOrNull(30_000) { fetcher.fetch() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val asn = answer?.asn
            // Still on the same access point? Otherwise the answer may be another network's provider.
            if (asn != null && connection.value?.bssid?.lowercase() == bssid) {
                store.update { d -> if (d.needsProvider(bssid)) d.withNetworkAsn(bssid, CampusAsn(asn, answer.asName ?: "AS$asn")) ?: d else d }
                return
            }
        }
    }
}
