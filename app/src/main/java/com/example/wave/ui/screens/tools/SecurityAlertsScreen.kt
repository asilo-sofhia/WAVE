package com.example.wave.ui.screens.tools

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.wave.R
import com.example.wave.alerts.AlertEvent
import com.example.wave.alerts.notificationSettingsIntent
import com.example.wave.data.fake.FakeFixtures
import com.example.wave.di.AppContainer
import com.example.wave.domain.QrJoinAdvice
import com.example.wave.domain.SecurityAlert
import com.example.wave.domain.summary
import com.example.wave.ui.components.IconTile
import com.example.wave.ui.components.WaveBackground
import com.example.wave.ui.components.WaveCard
import com.example.wave.ui.components.WaveScreen
import com.example.wave.ui.components.WaveTextButton
import com.example.wave.ui.components.rememberEnableNotifications
import com.example.wave.ui.components.rememberNowMillis
import com.example.wave.ui.components.timeAgo
import com.example.wave.ui.theme.BrandIcon
import com.example.wave.ui.theme.Divider
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.UnknownBg
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.VerifiedFg
import com.example.wave.ui.theme.WAVETheme
import com.example.wave.ui.theme.WarningBg
import com.example.wave.ui.theme.WarningFg

/** The Alerts tab: what WAVE has spotted, which alerts become notifications, and Android's permission. */
@Composable
fun SecurityAlertsRoute(container: AppContainer, onOpenNetwork: (bssid: String) -> Unit) {
    val prefs = container.alertPrefs
    val access = container.notificationAccess
    val monitor = container.securityAlerts
    val allowed by access.allowed.collectAsStateWithLifecycle()
    val notifications by prefs.notifications.collectAsStateWithLifecycle()
    val nearby by prefs.nearbyAlerts.collectAsStateWithLifecycle()
    val change by prefs.connectionChangeAlerts.collectAsStateWithLifecycle()
    val history by monitor.history.collectAsStateWithLifecycle()
    val active by monitor.active.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val enable = rememberEnableNotifications(prefs, access)
    // On screen = read: clears the tab's dot, including alerts that arrive while you're here.
    LaunchedEffect(history) { monitor.markAllSeen() }
    // Back from Android's settings: show what Android allows now.
    LifecycleResumeEffect(Unit) {
        access.refresh()
        onPauseOrDispose { }
    }
    SecurityAlertsScreen(
        history = history,
        activeKeys = active.mapTo(HashSet()) { it.key },
        permissionAllowed = allowed,
        notifications = notifications,
        nearbyAlerts = nearby,
        connectionChangeAlerts = change,
        onNotifications = { on ->
            prefs.setNotifications(on)
            if (on && !allowed) enable()
        },
        onNearbyAlerts = prefs::setNearbyAlerts,
        onConnectionChangeAlerts = prefs::setConnectionChangeAlerts,
        onPermissionAction = { if (allowed) context.startActivity(notificationSettingsIntent(context)) else enable() },
        onReview = onOpenNetwork,
    )
}

/**
 * Security Activity (what WAVE spotted since it started), Alert Preferences (which become Android notifications:
 * shown on only when both the user's choice and Android's permission allow it) and Notification Settings
 * (Android's real permission state). In-app warnings always stay on.
 */
@Composable
fun SecurityAlertsScreen(
    history: List<AlertEvent>,
    activeKeys: Set<String>,
    permissionAllowed: Boolean,
    notifications: Boolean,
    nearbyAlerts: Boolean,
    connectionChangeAlerts: Boolean,
    onNotifications: (Boolean) -> Unit,
    onNearbyAlerts: (Boolean) -> Unit,
    onConnectionChangeAlerts: (Boolean) -> Unit,
    onPermissionAction: () -> Unit,
    modifier: Modifier = Modifier,
    onReview: (bssid: String) -> Unit = {},
    nowMillis: Long = rememberNowMillis(),
) {
    val masterOn = notifications && permissionAllowed
    WaveScreen(title = "Security Alerts", modifier = modifier) {
        // 1. Security Activity
        Section("Security Activity")
        WaveCard(Modifier.fillMaxWidth(), padding = Spacing.m) {
            if (history.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(R.drawable.ic_check, tint = VerifiedFg, background = VerifiedBg, size = 40.dp)
                    Spacer(Modifier.width(Spacing.m))
                    Column(Modifier.weight(1f)) {
                        Text("No security alerts", style = MaterialTheme.typography.titleSmall, color = Navy900)
                        Text(
                            "WAVE checks your Wi-Fi while it's running and lists anything suspicious here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate600,
                        )
                    }
                }
            } else {
                history.forEachIndexed { i, event ->
                    if (i > 0) HorizontalDivider(color = Divider, modifier = Modifier.padding(vertical = Spacing.xs))
                    ActivityRow(event, active = event.alert.key in activeKeys, nowMillis = nowMillis, onReview = onReview)
                }
            }
        }

        // 2. Alert Preferences
        Section("Alert Preferences")
        WaveCard(Modifier.fillMaxWidth(), padding = Spacing.m) {
            SwitchRow(
                R.drawable.ic_shield_outline,
                "Security Notifications",
                "Send WAVE's Wi-Fi alerts as Android notifications.",
                checked = masterOn,
                enabled = true,
                onChange = onNotifications,
            )
            HorizontalDivider(color = Divider, modifier = Modifier.padding(vertical = Spacing.xs))
            SwitchRow(
                R.drawable.ic_radar,
                "Suspicious Access Point Alerts",
                "A suspicious access point uses the name of the Wi-Fi you're on.",
                checked = masterOn && nearbyAlerts,
                enabled = masterOn,
                onChange = onNearbyAlerts,
            )
            HorizontalDivider(color = Divider, modifier = Modifier.padding(vertical = Spacing.xs))
            SwitchRow(
                R.drawable.ic_wifi,
                "Connection Change Alerts",
                "Your phone switches to an unverified or suspicious access point.",
                checked = masterOn && connectionChangeAlerts,
                enabled = masterOn,
                onChange = onConnectionChangeAlerts,
            )
        }

        // 3. Notification Settings: Android's actual permission state.
        Section("Notification Settings")
        WaveCard(Modifier.fillMaxWidth(), padding = Spacing.m) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    if (permissionAllowed) R.drawable.ic_check else R.drawable.ic_info,
                    tint = if (permissionAllowed) VerifiedFg else UnknownFg,
                    background = if (permissionAllowed) VerifiedBg else UnknownBg,
                    size = 40.dp,
                )
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f)) {
                    Text("Notification permission", style = MaterialTheme.typography.titleSmall, color = Navy900)
                    Text(
                        if (permissionAllowed) "Android allows WAVE notifications." else "Android notifications are off for WAVE.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Slate600,
                    )
                }
                WaveTextButton(if (permissionAllowed) "Settings" else "Turn on", onClick = onPermissionAction)
            }
        }
        Text(
            buildString {
                if (!permissionAllowed) append("Until Android notifications are on, WAVE shows its alerts only inside the app. ")
                append("In-app warnings always stay on. WAVE never disconnects or switches your Wi-Fi. ")
                append("Android may pause WAVE in the background, and it can switch access points before WAVE has a chance to warn you.")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Slate600,
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = Navy900, modifier = Modifier.semantics { heading() })
}

/** One raised alert: severity tile, title, short text, when, "Active" while it still applies, and Review. */
@Composable
private fun ActivityRow(event: AlertEvent, active: Boolean, nowMillis: Long, onReview: (String) -> Unit) {
    val s = event.alert.summary()
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        IconTile(
            R.drawable.ic_warning,
            tint = if (s.warning) WarningFg else UnknownFg,
            background = if (s.warning) WarningBg else UnknownBg,
            size = 36.dp,
        )
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(s.title, style = MaterialTheme.typography.titleSmall, color = Navy900)
            Text(s.body, style = MaterialTheme.typography.bodySmall, color = Slate600)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    timeAgo(event.atMillis, nowMillis).replaceFirstChar(Char::uppercase),
                    style = MaterialTheme.typography.labelMedium,
                    color = Slate600,
                )
                if (active) {
                    Spacer(Modifier.width(Spacing.s))
                    Text(
                        "Active",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (s.warning) WarningFg else UnknownFg,
                        modifier = Modifier
                            .background(if (s.warning) WarningBg else UnknownBg, com.example.wave.ui.theme.WaveShapes.pill)
                            .padding(horizontal = Spacing.s, vertical = 1.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                WaveTextButton("Review", onClick = { onReview(s.bssid) })
            }
        }
    }
}

/** A whole-row switch (48dp+ target): icon, title, one-line description. */
@Composable
private fun SwitchRow(
    @DrawableRes icon: Int,
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, tint = if (enabled) BrandIcon else Slate600, background = Color(0xFFE6F2FF), size = 40.dp)
        Spacer(Modifier.width(Spacing.m))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) Navy900 else Slate600)
            Text(description, style = MaterialTheme.typography.bodySmall, color = Slate600)
        }
        Spacer(Modifier.width(Spacing.s))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

// ---- Previews: activity + allowed, empty + permission off ----

@Preview(showSystemUi = true, name = "Alerts, permission allowed")
@Composable
private fun SecurityAlertsAllowedPreview() = WAVETheme {
    val nearby = SecurityAlert.SuspiciousNearby(FakeFixtures.campus, FakeFixtures.twin, QrJoinAdvice.FakeReason.REGISTRY)
    val switched = SecurityAlert.ConnectionChanged(FakeFixtures.campus, FakeFixtures.twin, warning = true)
    WaveBackground {
        SecurityAlertsScreen(
            history = listOf(AlertEvent(switched, 0), AlertEvent(nearby, -120_000)),
            activeKeys = setOf(switched.key),
            permissionAllowed = true, notifications = true, nearbyAlerts = true, connectionChangeAlerts = false,
            onNotifications = {}, onNearbyAlerts = {}, onConnectionChangeAlerts = {}, onPermissionAction = {},
            nowMillis = 60_000,
        )
    }
}

@Preview(showSystemUi = true, name = "No alerts, permission off")
@Composable
private fun SecurityAlertsDeniedPreview() = WAVETheme {
    WaveBackground {
        SecurityAlertsScreen(
            history = emptyList(), activeKeys = emptySet(),
            permissionAllowed = false, notifications = true, nearbyAlerts = true, connectionChangeAlerts = true,
            onNotifications = {}, onNearbyAlerts = {}, onConnectionChangeAlerts = {}, onPermissionAction = {},
            nowMillis = 0,
        )
    }
}
