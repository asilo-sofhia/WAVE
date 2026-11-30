package com.example.wave.data.admin

import com.example.wave.verify.AdminRequest
import java.io.IOException

/** Where this phone's admin request stands, for the screen. */
sealed interface CardDelivery {
    /** Asking the server. */
    data object Checking : CardDelivery

    /** Not on the server yet: the user can send it (or share it another way). */
    data object NotSent : CardDelivery

    /** Sent; the owner hasn't decided. WAVE keeps checking. */
    data object Waiting : CardDelivery

    data object Declined : CardDelivery

    /** The owner's ID card arrived and was checked; [result] says whether it was installed. */
    data class Arrived(val result: InstallResult) : CardDelivery

    /** No usable answer from the server ([why] is for the screen). The manual way still works. */
    data class Unreachable(val why: String) : CardDelivery
}

/**
 * The automatic way to get an ID card (CONTRACT §4 "Admin requests"): the request goes to the WAVE server, the owner
 * approves it on their laptop, and the phone picks up the ID card. Nothing secret travels: the request holds only the
 * public key, and the ID card only works with this phone's private key, which never leaves the Keystore. The ID card
 * is checked by [AdminEnrollment.install] (root signature, dates, this phone's key) before it is used.
 */
class AdminCardDelivery(private val enrollment: AdminEnrollment, private val server: PlaceServer) {

    /** Uploads the request. Already received before counts as sent. */
    suspend fun send(requestText: String): CardDelivery = try {
        when (val result = server.sendAdminRequest(requestText)) {
            "RECEIVED" -> CardDelivery.Waiting
            "UPLOADS_OFF" -> CardDelivery.Unreachable("This WAVE server doesn't take admin requests. Send your request another way.")
            "TOO_MANY", "STORAGE_UNAVAILABLE" -> CardDelivery.Unreachable("The WAVE server is busy. Try again in a few minutes.")
            else -> CardDelivery.Unreachable("The WAVE server didn't accept the request ($result).")
        }
    } catch (_: IOException) {
        CardDelivery.Unreachable(OFFLINE)
    }

    /** Asks the server; when the ID card is there, checks and installs it. */
    suspend fun check(requestText: String): CardDelivery = try {
        when (val state = server.adminRequestStatus(AdminRequest.requestId(requestText))) {
            AdminRequestState.NotSent -> CardDelivery.NotSent
            AdminRequestState.Pending -> CardDelivery.Waiting
            AdminRequestState.Rejected -> CardDelivery.Declined
            is AdminRequestState.Certified -> CardDelivery.Arrived(enrollment.install(state.cert))
        }
    } catch (_: IOException) {
        CardDelivery.Unreachable(OFFLINE)
    } catch (_: IllegalArgumentException) {
        CardDelivery.Unreachable("This request can't be checked. Cancel it and make a new one.")
    }

    private companion object {
        const val OFFLINE = "Couldn't reach the WAVE server. Check your internet, or send your request another way."
    }
}
