package com.example.wave.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.wave.model.Verdict
import com.example.wave.MainActivity
import com.example.wave.R
import com.example.wave.domain.describe
import com.example.wave.domain.SecurityAlert
import com.example.wave.ui.theme.WarningFg
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether Android currently lets WAVE post notifications: the app-level switch (POST_NOTIFICATIONS on Android 13+)
 * and the Security alerts channel. Re-read with [refresh] when the user may have changed it (app resumes).
 */
class NotificationAccess(private val context: Context) {
    private val _allowed = MutableStateFlow(check())
    val allowed: StateFlow<Boolean> = _allowed.asStateFlow()

    fun refresh() {
        _allowed.value = check()
    }

    private fun check(): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(AlertNotifier.CHANNEL_ID)
        return channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE
    }
}

/** Opens Android's notification settings for WAVE (to turn notifications on after declining, or off). */
fun notificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * Posts security alerts as standard Android notifications on the "Security alerts" channel: status bar,
 * notification panel and lock screen (no heads-up pop-ups or overlays). On the lock screen the details (network
 * name) are hidden unless the user's settings allow private content. Tapping opens the relevant WAVE screen.
 * One notification per alert key, posted once.
 */
class AlertNotifier(private val context: Context) {

    init {
        // Default importance: sound, status bar and lock screen, but no pop-up over other apps.
        val channel = NotificationChannel(CHANNEL_ID, "Security alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Suspicious access points near your Wi-Fi, and switches to an untrusted access point."
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        val connections = NotificationChannel(CONNECTION_CHANNEL_ID, "Wi-Fi connections", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shows a pop-up when your phone joins Wi-Fi."
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, connections))
    }

    fun postConnection(ssid: String?, verdict: Verdict?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val tap = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, OPEN_MONITOR)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CONNECTION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wifi)
            .setContentTitle("Wi-Fi connected")
            .setContentText("Your phone joined a Wi-Fi network.")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        val publicVersion = builder.build()
        val name = ssid?.takeIf { it.isNotBlank() } ?: "this network"
        val (title, message, icon) = when (verdict) {
            Verdict.VERIFIED -> Triple(
                "Wi-fi Verified",
                "Verified! ${ssid ?: "This network"} matches WAVE’s trusted records.",
                R.drawable.ic_shield_check,
            )
            Verdict.WARNING -> Triple(
                "Possible Evil Twin",
                "${ssid ?: "This network"} may be impersonating another network. Open Monitor before signing in.",
                R.drawable.ic_warning,
            )
            Verdict.UNKNOWN, null -> Triple(
                "Unknown Wifi",
                "WAVE can’t verify $name yet.",
                R.drawable.ic_shield_question,
            )
        }
        builder.setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
        if (verdict == Verdict.WARNING) {
            builder.addAction(R.drawable.ic_monitor, "Open Monitor", tap)
        }
        try {
            manager.notify(CONNECTION_CHANNEL_ID, 0, builder.setPublicVersion(publicVersion).build())
        } catch (_: SecurityException) {
            // Notification permission changed during delivery.
        }
    }

    fun post(alert: SecurityAlert) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val (title, text, open) = content(alert)
        val id = alert.key.hashCode()
        val tap = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN, open)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // What the lock screen shows when the user hides sensitive content: no network name.
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_warning)
            .setContentTitle("Wi-Fi security alert")
            .setContentText("Unlock to see details in WAVE.")
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_warning)
            .setColor(WarningFg.toArgb())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post: the in-app warning still shows.
        }
    }

    private fun content(alert: SecurityAlert): Triple<String, String, String> = when (alert) {
        is SecurityAlert.SuspiciousNearby -> {
            val ssid = alert.connected.ssid
            val why = alert.why.describe(ssid)
            Triple(
                "Possible fake Wi-Fi nearby",
                "An access point using the name \"$ssid\" $why. Tap to review it.",
                OPEN_DETAIL_PREFIX + alert.suspect.bssid,
            )
        }
        is SecurityAlert.ConnectionChanged -> {
            val ssid = alert.to.ssid
            if (alert.warning) {
                Triple(
                    "Wi-Fi switched to a suspicious access point",
                    "Your phone moved to an access point of \"$ssid\" that doesn't match WAVE's trusted records. " +
                            "Avoid signing in until you check it.",
                    OPEN_MONITOR,
                )
            } else {
                Triple(
                    "Wi-Fi switched to an unverified access point",
                    "Your phone moved to an access point of \"$ssid\" that WAVE can't verify. Tap to check it.",
                    OPEN_MONITOR,
                )
            }
        }
    }

    companion object {
        private const val CONNECTION_CHANNEL_ID = "wifi_connections"
        const val CHANNEL_ID = "security_alerts"

        /** Intent extra telling MainActivity which screen to open: [OPEN_MONITOR] or [OPEN_DETAIL_PREFIX] + BSSID. */
        const val EXTRA_OPEN = "com.example.wave.OPEN"
        const val OPEN_MONITOR = "monitor"
        const val OPEN_DETAIL_PREFIX = "detail:"
    }
}
