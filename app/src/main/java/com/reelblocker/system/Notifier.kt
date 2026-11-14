package com.reelblocker.system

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
import com.reelblocker.R
import com.reelblocker.ui.MainActivity

object Notifier {
    private const val CH_ALERTS = "alerts"
    private const val CH_SUMMARY = "summary"
    const val ID_SERVICE_OFF = 1
    const val ID_SUMMARY = 2

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Blocking turned off", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "When the ReelBlocker service stops running" }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SUMMARY, "Daily summary", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Yesterday's Reels & Shorts minutes and plan progress" }
        )
    }

    fun canPost(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun serviceOff(context: Context) {
        if (!canPost(context)) return
        val open = PendingIntent.getActivity(
            context, 1, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_blocked)
            .setContentTitle("Blocking is off")
            .setContentText("ReelBlocker isn't running. Tap to turn it back on.")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_SERVICE_OFF, n) }
    }

    fun clearServiceOff(context: Context) = NotificationManagerCompat.from(context).cancel(ID_SERVICE_OFF)

    fun summary(context: Context, title: String, text: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_SUMMARY)
            .setSmallIcon(R.drawable.ic_blocked)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_SUMMARY, n) }
    }
}
