package com.example.wave.domain

import com.example.wave.model.NetworkUi
import com.example.wave.model.Verdict

/**
 * A Wi-Fi security alert WAVE can raise while you're connected. Built only from the registry verdicts and the
 * same-name rules in [QrJoinAdvice.fakeReason]; never from signal strength or an unregistered BSSID alone.
 */
sealed interface SecurityAlert {
    /** Stable identity, so the same alert is shown (and notified) once per connection. */
    val key: String

    /**
     * Another access point using the connected network's name looks like a fake copy of it.
     * [connected] is the access point the phone is on; [suspect] the suspicious one; [why] what gave it away.
     */
    data class SuspiciousNearby(
        val connected: NetworkUi,
        val suspect: NetworkUi,
        val why: QrJoinAdvice.FakeReason,
    ) : SecurityAlert {
        override val key get() = "nearby|${connected.ssid}|${suspect.bssid.lowercase()}"
    }

    /**
     * The phone's connected access point changed (Android roams or reconnects on its own) to one that isn't trusted.
     * [warning] = the new access point failed the registry check (Warning); otherwise it's Unknown after a Verified one
     * (Caution). [from] is null when the phone wasn't connected before.
     */
    data class ConnectionChanged(val from: NetworkUi?, val to: NetworkUi, val warning: Boolean) : SecurityAlert {
        override val key get() = "switch|${to.bssid.lowercase()}"
    }
}

/**
 * Turns the stream of "connected access point + every access point with its name" into alerts. Pure Kotlin: no
 * Android, so every rule is unit-tested. Feed it each update with [update]; it returns only alerts that are new.
 *
 * Rules:
 * - Suspicious nearby: a same-name access point (other than the connected one, not registry-Verified) for which
 *   [QrJoinAdvice.fakeReason] finds a reason (fails the registry check, open copy of a protected network, WPA2 copy
 *   of a WPA3-only one), judged against the connected access point's security.
 * - Connection change: the connected BSSID changes to a Warning access point, or from a Verified access point to an
 *   Unknown one of the same network. Roaming between Verified access points, or between Unknown ones (a home
 *   router's 2.4/5 GHz radios), is normal and silent.
 * - The first update after start is a baseline: being already connected isn't a "change".
 * - Each alert is raised once per connection session (until the network name changes or Wi-Fi drops).
 */
class SecurityAlertDetector {
    private var started = false
    private var last: NetworkUi? = null
    private val raised = mutableSetOf<String>()

    /** Alerts that still apply right now (for in-app banners), newest situation only. */
    var active: List<SecurityAlert> = emptyList()
        private set

    fun update(connected: NetworkUi?, sameName: List<NetworkUi>): List<SecurityAlert> {
        val previous = last
        val firstUpdate = !started
        started = true
        last = connected
        if (connected == null) {
            raised.clear()
            active = emptyList()
            return emptyList()
        }
        if (previous == null || previous.ssid != connected.ssid) raised.clear() // a new connection session

        val current = mutableListOf<SecurityAlert>()

        val bssidChanged = previous == null || !previous.bssid.equals(connected.bssid, ignoreCase = true)
        if (bssidChanged && !firstUpdate) {
            val toWarning = connected.verdict == Verdict.WARNING
            val lostTrust = previous != null && previous.ssid == connected.ssid &&
                previous.verdict == Verdict.VERIFIED && connected.verdict == Verdict.UNKNOWN
            if (toWarning || lostTrust) current += SecurityAlert.ConnectionChanged(previous, connected, warning = toWarning)
        } else {
            // Same access point: keep showing a change alert raised for it earlier in this session.
            active.filterIsInstance<SecurityAlert.ConnectionChanged>()
                .filter { it.to.bssid.equals(connected.bssid, ignoreCase = true) }
                .forEach { current += it }
        }

        sameName
            .filter { it.ssid == connected.ssid && !it.bssid.equals(connected.bssid, ignoreCase = true) }
            .filter { it.verdict != Verdict.VERIFIED }
            .forEach { ap ->
                QrJoinAdvice.fakeReason(ap, connected.security)?.let { why ->
                    current += SecurityAlert.SuspiciousNearby(connected, ap, why)
                }
            }

        active = current
        return current.filter { raised.add(it.key) }
    }
}

/** Plain words for why a same-name access point looks fake, e.g. "doesn't match WAVE's trusted records". */
fun QrJoinAdvice.FakeReason.describe(ssid: String): String = when (this) {
    QrJoinAdvice.FakeReason.REGISTRY -> "doesn't match WAVE's trusted records"
    QrJoinAdvice.FakeReason.OPEN_COPY -> "is open, but $ssid needs a password"
    QrJoinAdvice.FakeReason.DOWNGRADE -> "offers older WPA2 security than $ssid"
}

/** How an alert reads in WAVE (Monitor banner, Alerts tab). [warning] = red; otherwise amber caution. */
data class AlertSummary(val warning: Boolean, val title: String, val body: String, val bssid: String)

fun SecurityAlert.summary(): AlertSummary = when (this) {
    is SecurityAlert.SuspiciousNearby -> AlertSummary(
        warning = false,
        title = "Caution: suspicious access point nearby",
        body = "An access point using \"${connected.ssid}\" ${why.describe(connected.ssid)}. Make sure your phone stays on the right one.",
        bssid = suspect.bssid,
    )
    is SecurityAlert.ConnectionChanged -> if (warning) {
        AlertSummary(
            warning = true,
            title = "Switched to a suspicious access point",
            body = "Your phone moved to an access point of \"${to.ssid}\" that doesn't match WAVE's trusted records. Avoid signing in until you check it.",
            bssid = to.bssid,
        )
    } else {
        AlertSummary(
            warning = false,
            title = "Switched to an unverified access point",
            body = "Your phone moved to an access point of \"${to.ssid}\" that WAVE can't verify.",
            bssid = to.bssid,
        )
    }
}
