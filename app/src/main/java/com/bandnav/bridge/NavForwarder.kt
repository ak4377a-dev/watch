package com.bandnav.bridge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat

object NavForwarder {
    private const val CHANNEL_ID = "band_nav_forward_channel"
    private const val CHANNEL_NAME = "手环导航转发"

    private var currentNotifyId = 1000
    private var lastNotifyId: Int? = null

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "将地图导航转为普通通知以推送至华为手环"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun push(context: Context, title: String, body: String) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Cancel previous notification to avoid notification shade clutter
        lastNotifyId?.let { nm.cancel(it) }

        currentNotifyId = if (currentNotifyId >= 9000) 1000 else currentNotifyId + 1
        val notifyId = currentNotifyId
        lastNotifyId = notifyId

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_arrow)
            .setContentTitle(title)
            .setContentText(body.replace("\n", " "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setWhen(System.currentTimeMillis())
            .build()

        nm.notify(notifyId, notification)
    }

    fun cancelActive(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        lastNotifyId?.let {
            nm.cancel(it)
            lastNotifyId = null
        }
    }
}
