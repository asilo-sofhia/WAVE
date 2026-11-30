package com.example.wave.alerts

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's Security Alerts choices, saved in WAVE's preferences so they survive restarts. These only control
 * Android notifications: WAVE's in-app warnings stay on regardless.
 */
class AlertPreferences(private val prefs: SharedPreferences) {
    private val _notifications = MutableStateFlow(prefs.getBoolean(KEY_NOTIFICATIONS, true))
    private val _nearby = MutableStateFlow(prefs.getBoolean(KEY_NEARBY, true))
    private val _connectionChange = MutableStateFlow(prefs.getBoolean(KEY_CHANGE, true))

    /** Master switch for Android notifications. */
    val notifications: StateFlow<Boolean> = _notifications.asStateFlow()

    /** Notify when a suspicious access point uses the connected network's name. */
    val nearbyAlerts: StateFlow<Boolean> = _nearby.asStateFlow()

    /** Notify when the phone switches to an unverified or suspicious access point. */
    val connectionChangeAlerts: StateFlow<Boolean> = _connectionChange.asStateFlow()

    fun setNotifications(on: Boolean) = save(KEY_NOTIFICATIONS, on, _notifications)
    fun setNearbyAlerts(on: Boolean) = save(KEY_NEARBY, on, _nearby)
    fun setConnectionChangeAlerts(on: Boolean) = save(KEY_CHANGE, on, _connectionChange)

    /** True once WAVE has shown Android's notification permission dialog (so "denied twice" can be told apart). */
    var permissionAsked: Boolean
        get() = prefs.getBoolean(KEY_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED, value).apply()

    private val _promptDismissed = MutableStateFlow(prefs.getBoolean(KEY_PROMPT_DISMISSED, false))

    /** The one-time "Get security alerts" card on Monitor was answered (turned on, or "Not now"). */
    val promptDismissed: StateFlow<Boolean> = _promptDismissed.asStateFlow()

    fun dismissPrompt() = save(KEY_PROMPT_DISMISSED, true, _promptDismissed)

    private fun save(key: String, value: Boolean, flow: MutableStateFlow<Boolean>) {
        prefs.edit().putBoolean(key, value).apply()
        flow.value = value
    }

    private companion object {
        const val KEY_NOTIFICATIONS = "alerts_notifications"
        const val KEY_NEARBY = "alerts_nearby"
        const val KEY_CHANGE = "alerts_connection_change"
        const val KEY_ASKED = "alerts_permission_asked"
        const val KEY_PROMPT_DISMISSED = "alerts_prompt_dismissed"
    }
}
