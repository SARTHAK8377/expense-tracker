package com.upitracker.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

object PermissionState {
    val SMS = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)

    fun hasSms(context: Context) = SMS.all { granted(context, it) }

    fun hasNotificationAccess(context: Context) =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun canPostNotifications(context: Context) =
        Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

/** Re-reads permission state whenever the screen resumes (e.g. coming back from Settings). */
@Composable
private fun rememberResumeTick(): Lifecycle.State {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return state
}

/** The three permission rows used on onboarding and in Settings. */
@Composable
fun PermissionRows(modifier: Modifier = Modifier, onSmsGranted: () -> Unit = {}) {
    val context = LocalContext.current
    val lifecycle = rememberResumeTick()
    val hasSms = remember(lifecycle) { PermissionState.hasSms(context) }
    val hasAccess = remember(lifecycle) { PermissionState.hasNotificationAccess(context) }
    val canNotify = remember(lifecycle) { PermissionState.canPostNotifications(context) }

    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) onSmsGranted()
        else if (deniedForGood(context, PermissionState.SMS)) context.openAppInfo()
    }
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= 33 && deniedForGood(context, arrayOf(Manifest.permission.POST_NOTIFICATIONS))) context.openAppInfo()
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PermissionRow(
            title = "Read bank SMS",
            body = "Main source. Every UPI or card payment from any app triggers a bank SMS. Read only on this phone; nothing is uploaded.",
            granted = hasSms,
            action = "Allow",
            onClick = { smsLauncher.launch(PermissionState.SMS) },
        )
        PermissionRow(
            title = "Payment app notifications",
            body = "Backup for payments with no bank SMS (UPI Lite, small amounts). Reads only Paytm, GPay, PhonePe and similar apps.",
            granted = hasAccess,
            action = "Open settings",
            onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        )
        if (Build.VERSION.SDK_INT >= 33) {
            PermissionRow(
                title = "Ask me what a payment was for",
                body = "A quick notification after paying a person, so you can tag it with one tap.",
                granted = canNotify,
                action = "Allow",
                onClick = { notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            )
        }
        if (!hasAccess) {
            Text(
                "If Android says \"Restricted setting\", open App info, tap ⋮ (top right), choose " +
                    "\"Allow restricted settings\", then come back.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { context.openAppInfo() }) { Text("Open App info") }
        }
    }
}

private fun Context.openAppInfo() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * After two refusals Android stops showing the permission dialog and the request fails at once,
 * so "Allow" would look broken. Then the only way is App info.
 */
private fun deniedForGood(context: Context, permissions: Array<String>): Boolean {
    val activity = context.findActivity() ?: return false
    return permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
}

@Composable
private fun PermissionRow(title: String, body: String, granted: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(
            if (granted) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
            contentDescription = if (granted) "Granted" else "Not granted",
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 2.dp, end = 12.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!granted) {
                FilledTonalButton(onClick = onClick, modifier = Modifier.padding(top = 8.dp)) { Text(action) }
            }
        }
    }
}
