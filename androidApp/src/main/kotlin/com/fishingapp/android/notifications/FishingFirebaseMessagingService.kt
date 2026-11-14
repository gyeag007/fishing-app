package com.fishingapp.android.notifications

import android.app.PendingIntent
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.fishingapp.android.FishingApplication
import com.fishingapp.android.MainActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class FishingFirebaseMessagingService : FirebaseMessagingService() {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        (application as? FishingApplication)?.onPushTokenRefreshed(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val data = message.data
        val title = message.notification?.title ?: "FishingApp threshold crossed"
        val body = message.notification?.body ?: "A river observation crossed an alert threshold."
        val eventId = data["eventId"].orEmpty()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_ALERT_EVENT_ID, eventId)
            putExtra(MainActivity.EXTRA_ALERT_STATION_ID, data["stationId"])
            putExtra(MainActivity.EXTRA_ALERT_STATION_NAME, data["stationName"])
            putExtra(MainActivity.EXTRA_ALERT_STATE_CODE, data["stateCode"])
            putExtra(MainActivity.EXTRA_ALERT_MEASUREMENT, data["measurement"])
            putExtra(MainActivity.EXTRA_ALERT_DIRECTION, data["direction"])
            putExtra(MainActivity.EXTRA_ALERT_VALUE, data["value"])
            putExtra(MainActivity.EXTRA_ALERT_THRESHOLD, data["threshold"])
            putExtra(MainActivity.EXTRA_ALERT_UNIT, data["unit"])
            putExtra(MainActivity.EXTRA_ALERT_OBSERVED_AT, data["observedAt"])
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            eventId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, FishingApplication.NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(eventId.hashCode(), notification)
        } catch (_: SecurityException) {
            // A denied permission must not crash unrelated app flows.
        }
    }
}
