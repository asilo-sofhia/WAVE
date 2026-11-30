package com.example.wave.data.wifi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.MacAddress
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import com.example.wave.model.WifiAuth
import com.example.wave.model.WifiCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Joins a network from a QR code the way Android allows apps to (Android 10+ apps can't connect silently).
 *
 * Main path: a network suggestion. The first time, Android asks the user once to allow WAVE's suggested networks
 * (a pop-up or a notification, depending on the phone). After that there is no button to press: Android joins the
 * network by itself when it's in range. [bssid] pins the suggestion to one access point (used when a fake copy
 * shares the name), and suggestions are where Android honours that pin best.
 *
 * Fallback (Android 11+): the system "Save this network?" sheet, used only when the user said no to suggestions
 * or Android refused one.
 */
class WifiJoiner(context: Context) {
    private val wifi: WifiManager = context.applicationContext.getSystemService(WifiManager::class.java)

    sealed interface Prepared {
        /** Launch this for a result, then pass the result to [resultOf]. */
        data class SaveSheet(val intent: Intent) : Prepared

        /** Suggestion added. Android connects by itself; [needsApproval] = the user still has to allow WAVE once. */
        data class Suggested(val needsApproval: Boolean) : Prepared

        /** This kind of network (e.g. WEP) or this password can't be added by an app. */
        data class Unsupported(val reason: String) : Prepared
    }

    enum class Outcome { SAVED, ALREADY_SAVED, CANCELLED, FAILED }

    fun prepare(c: WifiCredentials, bssid: String? = null): Prepared {
        val suggestion = try {
            suggestion(c, bssid) ?: return Prepared.Unsupported("WAVE can't add this type of network. Use Wi-Fi settings.")
        } catch (_: IllegalArgumentException) { // e.g. a WPA password shorter than 8 characters
            return Prepared.Unsupported("The password in this code isn't valid for ${c.ssid}.")
        }
        // One suggestion per name: an older one (unpinned, or pinned to another access point) would let Android
        // pick a different radio than the one WAVE just checked.
        removeOldSuggestions(c.ssid)
        val status = try { wifi.addNetworkSuggestions(listOf(suggestion)) } catch (_: SecurityException) { -1 }
        return when (status) {
            WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS,
            WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE,
            -> Prepared.Suggested(needsApproval = !_approved.value)
            // The user said no to WAVE's suggestions before (or Android refused it): ask with the Save sheet instead.
            else -> saveSheet(suggestion)
                ?: Prepared.Unsupported("Android didn't accept the network. Use Wi-Fi settings.")
        }
    }

    private val _approved = MutableStateFlow(false)

    /**
     * Whether the user has allowed WAVE's suggested networks. Android 12+ reports it (and every change); on Android
     * 10–11 it stays false, so the screen keeps the "allow it when Android asks" hint until the phone connects.
     */
    val approved: StateFlow<Boolean> = _approved.asStateFlow()

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                wifi.addSuggestionUserApprovalStatusListener(context.mainExecutor) { status ->
                    _approved.value = status == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER ||
                        status == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE
                }
            } catch (_: SecurityException) {
                // Without the permission WAVE just keeps showing the hint.
            }
        }
    }

    /** Reads the Save sheet's answer (Android 11+). */
    fun resultOf(resultCode: Int, data: Intent?): Outcome {
        if (resultCode != Activity.RESULT_OK) return Outcome.CANCELLED
        val codes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST).orEmpty()
        } else {
            emptyList()
        }
        return when (codes.firstOrNull()) {
            Settings.ADD_WIFI_RESULT_SUCCESS -> Outcome.SAVED
            Settings.ADD_WIFI_RESULT_ALREADY_EXISTS -> Outcome.ALREADY_SAVED
            null -> Outcome.SAVED // some phones return OK without the list
            else -> Outcome.FAILED
        }
    }

    private fun saveSheet(suggestion: WifiNetworkSuggestion): Prepared.SaveSheet? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Prepared.SaveSheet(
                Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                    .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion)),
            )
        } else {
            null
        }

    private fun removeOldSuggestions(ssid: String) {
        // Android 10 can't list an app's suggestions; adding the same one again is reported as a duplicate there.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val old = wifi.networkSuggestions.filter { it.ssid == "\"$ssid\"" || it.ssid == ssid }
            if (old.isNotEmpty()) wifi.removeNetworkSuggestions(old)
        } catch (_: SecurityException) {
            // Nothing to clean up without the permission; the add below reports the problem.
        }
    }

    private fun suggestion(c: WifiCredentials, bssid: String?): WifiNetworkSuggestion? {
        val b = WifiNetworkSuggestion.Builder().setSsid(c.ssid)
        when (c.auth) {
            WifiAuth.OPEN -> Unit
            WifiAuth.WPA -> b.setWpa2Passphrase(c.password ?: return null)
            WifiAuth.SAE -> b.setWpa3Passphrase(c.password ?: return null)
            WifiAuth.OTHER -> return null
        }
        if (c.hidden) b.setIsHiddenSsid(true)
        if (bssid != null) b.setBssid(MacAddress.fromString(bssid))
        return b.build()
    }
}
