package com.example.wave.alerts

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hands a tapped notification's destination from MainActivity to the navigation: "monitor", or "detail:<BSSID>".
 * Navigation consumes it once the app is past the splash screen.
 */
class AlertNavigation {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun handle(intent: Intent?) {
        val open = intent?.getStringExtra(AlertNotifier.EXTRA_OPEN) ?: return
        intent.removeExtra(AlertNotifier.EXTRA_OPEN) // not again after rotation / recreation
        _pending.value = open
    }

    fun consume() {
        _pending.value = null
    }
}
