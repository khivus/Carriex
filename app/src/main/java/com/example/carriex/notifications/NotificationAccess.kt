package com.example.carriex.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

object NotificationAccess {
    fun runtimeGranted(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Report blocked channels too, without changing which notification types a user enabled. */
    fun allowed(context: Context): Boolean {
        if(!NotificationPolling.permitted(context)) return false
        if(Build.VERSION.SDK_INT < 26) return true
        val channels = mutableListOf<String>()
        if(NotificationPolling.enabled(context)) {
            channels += NotificationPolling.MESSAGES
            if(NotificationPolling.interval(context) < 900_000) channels += NotificationPolling.POLLING
        }
        if(MessageRequestNotifications.enabled(context) || MessageRequestNotifications.invitationsEnabled(context))
            channels += MessageRequestNotifications.CHANNEL
        val manager = context.getSystemService(NotificationManager::class.java)
        return channels.all { manager.getNotificationChannel(it)?.importance != NotificationManager.IMPORTANCE_NONE }
    }

    fun settingsIntent(context: Context) = if(Build.VERSION.SDK_INT >= 26)
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
}
