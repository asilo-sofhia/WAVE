package com.example.wave.alerts

import com.example.wave.data.ScanRepository
import com.example.wave.domain.SecurityAlert
import com.example.wave.domain.SecurityAlertDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Watches the Wi-Fi connection while WAVE is running (open, or recently in the background as long as Android keeps
 * the app alive). [ScanRepository.connection] already updates on every connection change and every batch of scan
 * results Android delivers (WAVE's own scans, the system's and other apps'), so no extra scanning is started and
 * Android's scan limits are respected.
 *
 * [active] feeds the in-app warnings on Home, Monitor and Network details (always on). Android notifications are
 * sent only when the user's Security Alerts settings and Android's notification permission both allow it.
 * WAVE never disconnects, blocks or switches networks.
 */
class SecurityAlertMonitor(
    private val repo: ScanRepository,
    private val prefs: AlertPreferences,
    private val access: NotificationAccess,
    private val notifier: AlertNotifier,
    scope: CoroutineScope,
) {
    private val detector = SecurityAlertDetector()
    private val _active = MutableStateFlow<List<SecurityAlert>>(emptyList())

    /** Alerts that apply right now, for in-app warnings. */
    val active: StateFlow<List<SecurityAlert>> = _active.asStateFlow()

    private val _history = MutableStateFlow<List<AlertEvent>>(emptyList())

    /** Every alert raised since WAVE started, newest first (kept in memory only, at most [HISTORY_SIZE]). */
    val history: StateFlow<List<AlertEvent>> = _history.asStateFlow()

    private val seen = MutableStateFlow<Set<String>>(emptySet())

    /** Alerts in [history] the user hasn't looked at on the Alerts tab yet (the tab's dot). */
    val unreadCount: StateFlow<Int> = combine(_history, seen) { history, seen -> history.count { it.id !in seen } }
        .stateIn(scope, SharingStarted.Eagerly, 0)

    /** The Alerts tab is on screen: everything raised so far counts as read. */
    fun markAllSeen() {
        seen.value = _history.value.mapTo(HashSet()) { it.id }
    }

    init {
        scope.launch {
            repo.connection.collect { connected ->
                val sameName = connected?.let { repo.accessPointsOf(it) }.orEmpty()
                val fresh = detector.update(connected, sameName)
                _active.value = detector.active
                if (fresh.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    _history.value = (fresh.map { AlertEvent(it, now) } + _history.value).take(HISTORY_SIZE)
                }
                fresh.forEach(::maybeNotify)
            }
        }
    }

    private fun maybeNotify(alert: SecurityAlert) {
        if (!prefs.notifications.value) return
        val wanted = when (alert) {
            is SecurityAlert.SuspiciousNearby -> prefs.nearbyAlerts.value
            is SecurityAlert.ConnectionChanged -> prefs.connectionChangeAlerts.value
        }
        if (!wanted) return
        access.refresh() // the user may have changed it in Android settings while WAVE was in the background
        if (access.allowed.value) notifier.post(alert)
    }
}

private const val HISTORY_SIZE = 30

/** One raised alert and when. [id] tells two raisings of the same alert (e.g. in two sessions) apart. */
data class AlertEvent(val alert: SecurityAlert, val atMillis: Long) {
    val id: String get() = "${alert.key}@$atMillis"
}
