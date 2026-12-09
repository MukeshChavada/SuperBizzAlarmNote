package com.superbizz.alarmnote.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import com.superbizz.alarmnote.R

/**
 * Registers high-priority notification channels for alarms, pre-alerts, and daily reviews.
 */
object AlarmChannels {
    const val CHANNEL_ALARM = "superbizz_alarm_channel"
    const val CHANNEL_PRE_ALERT = "superbizz_pre_alert_channel"
    const val CHANNEL_DAILY_REVIEW = "superbizz_daily_review_channel"

    fun ensureCreated(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Main alarm sound is played explicitly by AlarmForegroundService so Visual-Silent
        // and Voice-TTS modes work without double-playing channel audio.
        val alarmChannel = NotificationChannel(
            CHANNEL_ALARM,
            context.getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.alarm_channel_desc)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }

        val defaultNotifSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val preAlertChannel = NotificationChannel(
            CHANNEL_PRE_ALERT,
            context.getString(R.string.pre_alert_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.pre_alert_channel_desc)
            setSound(
                defaultNotifSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val reviewChannel = NotificationChannel(
            CHANNEL_DAILY_REVIEW,
            context.getString(R.string.review_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.review_channel_desc)
        }

        nm.createNotificationChannels(listOf(alarmChannel, preAlertChannel, reviewChannel))
    }
}
