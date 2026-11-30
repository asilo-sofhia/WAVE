package com.example.wave.ui.screens.tools

import com.example.wave.data.admin.AdminStatus
import com.example.wave.data.admin.PlaceSession
import com.example.wave.data.admin.RegistryDraftStore
import com.example.wave.data.admin.SavedPlacesState
import com.example.wave.verify.CertResult

// Pure helpers behind "Your places", Manage registry and Admin Scan, unit-tested.

/** One row of "Your places". */
data class PlaceRow(val placeId: String, val title: String, val statusText: String, val ready: Boolean, val loggedIn: Boolean)

const val NO_PLACE_REASON = "Log in to a place first (Manage registry)."
const val NO_PLACE_DEBUG_HEADER = "No place logged in (debug scratch list)"

private fun validityText(validity: CertResult) = when (validity) {
    CertResult.VALID -> "Ready"
    CertResult.EXPIRED -> "Expired"
    CertResult.NOT_YET_VALID -> "Not valid yet"
    else -> "Not valid"
}

fun placeRows(state: SavedPlacesState): List<PlaceRow> = state.places.mapNotNull { place ->
    val loggedIn = place.placeId == state.activeId
    when (val s = place.status) {
        AdminStatus.NotStarted -> null
        is AdminStatus.Requested ->
            PlaceRow(place.placeId, "${s.adminName} · ${s.placeId}", "Waiting for ID card", ready = false, loggedIn)
        is AdminStatus.Enrolled -> PlaceRow(
            place.placeId, "${s.cert.adminName} · ${s.cert.placeName}", validityText(s.validity),
            ready = s.validity == CertResult.VALID, loggedIn,
        )
    }
}

/** The logged-in place's status, or NotStarted when no place is logged in. */
fun SavedPlacesState.activeStatus(): AdminStatus =
    places.firstOrNull { it.placeId == activeId }?.status ?: AdminStatus.NotStarted

/** The line naming the logged-in place at the top of the admin screens. */
fun placeHeader(status: AdminStatus?): String? = when (status) {
    null, AdminStatus.NotStarted -> null
    is AdminStatus.Requested -> "${status.placeId} · Waiting for ID card"
    is AdminStatus.Enrolled ->
        if (status.validity == CertResult.VALID) "Admin · ${status.cert.placeName}"
        else "${status.cert.placeName} · ${validityText(status.validity)}"
}

/** The list Approve and Block write to: the logged-in place's; without one only debug builds get the scratch list. */
fun adminListFor(session: PlaceSession?, scratch: RegistryDraftStore, debug: Boolean): RegistryDraftStore? =
    session?.draft ?: scratch.takeIf { debug }
