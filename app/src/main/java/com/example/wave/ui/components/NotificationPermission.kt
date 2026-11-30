package com.example.wave.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.wave.alerts.AlertPreferences
import com.example.wave.alerts.NotificationAccess
import com.example.wave.alerts.notificationSettingsIntent

/**
 * Returns an action that turns Android notifications on for WAVE, the right way for the current state:
 * - already allowed: nothing to do;
 * - Android 13+ and Android will still show its dialog (never asked, or asked once): the POST_NOTIFICATIONS dialog;
 * - otherwise (declined twice, Android 12 and older, or switched off in settings): Android's notification settings.
 * Only ever called from a user action (a switch or button), never on app start. Declining changes nothing else:
 * WAVE keeps working and keeps its in-app warnings.
 */
@Composable
fun rememberEnableNotifications(prefs: AlertPreferences, access: NotificationAccess): () -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        prefs.permissionAsked = true
        access.refresh()
    }
    return {
        access.refresh()
        val needsRuntime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val dialogStillShown = needsRuntime && (
            !prefs.permissionAsked ||
                (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS))
            )
        when {
            access.allowed.value -> Unit
            dialogStillShown -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> context.startActivity(notificationSettingsIntent(context))
        }
    }
}
