package com.superbizz.alarmnote.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.superbizz.alarmnote.R
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.prefs.AppPreferences
import java.util.Locale

/**
 * Foreground service that keeps alarm audio, vibration, and voice TTS reliable
 * while displaying a full-screen lockscreen intent and actionable notification.
 */
class AlarmForegroundService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var tts: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var activeTaskId: Long = -1L

    private val autoSilenceRunnable = Runnable {
        stopPlaybackAndWakeLock()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALARM) {
            stopAlarmAndSelf()
            return START_NOT_STICKY
        }

        AlarmChannels.ensureCreated(this)

        val taskId = intent?.getLongExtra(AlarmScheduler.EXTRA_TASK_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Scheduled Task"
        val note = intent?.getStringExtra(AlarmScheduler.EXTRA_NOTE) ?: ""
        val checklistJson = intent?.getStringExtra(AlarmScheduler.EXTRA_CHECKLIST_JSON) ?: "[]"
        val quickLink = intent?.getStringExtra(AlarmScheduler.EXTRA_QUICK_LINK) ?: ""
        val isTestAlarm = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, false) ?: false
        val alertMode = runCatching {
            AlertMode.valueOf(
                intent?.getStringExtra(AlarmScheduler.EXTRA_ALERT_MODE)
                    ?: AlertMode.SOUND_AND_POPUP.name
            )
        }.getOrDefault(AlertMode.SOUND_AND_POPUP)

        activeTaskId = taskId
        val defaultSnooze = AppPreferences(this).state.value.defaultSnoozeMinutes

        val notification = buildAlarmNotification(
            taskId = taskId,
            title = title,
            note = note,
            checklistJson = checklistJson,
            alertMode = alertMode,
            quickLink = quickLink,
            isTestAlarm = isTestAlarm,
            defaultSnoozeMinutes = defaultSnooze
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID_ALARM, notification, fgsType)

        // Stop any previous playback cleanly before starting the new alert.
        stopPlaybackAndWakeLock()
        acquireWakeLock()
        startAlertByMode(alertMode, title, note)

        handler.removeCallbacks(autoSilenceRunnable)
        handler.postDelayed(autoSilenceRunnable, MAX_RING_DURATION_MS)

        return START_NOT_STICKY
    }

    private fun buildAlarmNotification(
        taskId: Long,
        title: String,
        note: String,
        checklistJson: String,
        alertMode: AlertMode,
        quickLink: String,
        isTestAlarm: Boolean,
        defaultSnoozeMinutes: Int
    ): Notification {
        val activityIntent = Intent(this, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_TITLE, title)
            putExtra(AlarmScheduler.EXTRA_NOTE, note)
            putExtra(AlarmScheduler.EXTRA_CHECKLIST_JSON, checklistJson)
            putExtra(AlarmScheduler.EXTRA_ALERT_MODE, alertMode.name)
            putExtra(AlarmScheduler.EXTRA_QUICK_LINK, quickLink)
            putExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, isTestAlarm)
        }
        val fullScreenPending = PendingIntent.getActivity(
            this,
            901,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_MARK_DONE
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, isTestAlarm)
        }
        val donePending = PendingIntent.getBroadcast(
            this,
            902,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SNOOZE
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmReceiver.EXTRA_SNOOZE_MINUTES, defaultSnoozeMinutes)
            putExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, isTestAlarm)
        }
        val snoozePending = PendingIntent.getBroadcast(
            this,
            903,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val skipIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SKIP
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, isTestAlarm)
        }
        val skipPending = PendingIntent.getBroadcast(
            this,
            904,
            skipIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentPreview = if (note.isNotBlank()) note else "Tap to open task note & tickmark"

        return NotificationCompat.Builder(this, AlarmChannels.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(contentPreview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentPreview))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(0, "Mark Done", donePending)
            .addAction(0, "Snooze ${defaultSnoozeMinutes}m", snoozePending)
            .addAction(0, "Skip", skipPending)
            .build()
    }

    private fun startAlertByMode(mode: AlertMode, title: String, note: String) {
        when (mode) {
            AlertMode.VISUAL_SILENT -> Unit
            AlertMode.SOUND_AND_POPUP -> {
                playAlarmTone(looping = false)
                startVibration(repeating = false)
            }
            AlertMode.PERSISTENT_ALARM -> {
                playAlarmTone(looping = true)
                startVibration(repeating = true)
            }
            AlertMode.VOICE_TTS -> {
                startVibration(repeating = false)
                speakNoteAloud(title, note)
            }
        }
    }

    private fun playAlarmTone(looping: Boolean) {
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return

        runCatching {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(applicationContext, uri)
                isLooping = looping
                prepare()
                start()
            }
        }
    }

    private fun startVibration(repeating: Boolean) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = vib
        if (!vib.hasVibrator()) return

        val pattern = longArrayOf(0, 500, 400, 500)
        val repeatIndex = if (repeating) 0 else -1
        vib.vibrate(VibrationEffect.createWaveform(pattern, repeatIndex))
    }

    private fun speakNoteAloud(title: String, note: String) {
        val spokenText = buildString {
            append("Work alarm: ")
            append(title)
            if (note.isNotBlank()) {
                append(". ")
                append(note)
            }
        }
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.speak(spokenText, TextToSpeech.QUEUE_FLUSH, null, "superbizz_alarm_tts")
            } else {
                playAlarmTone(looping = false)
            }
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SuperbizzAlarmNote:AlarmWakeLock"
        ).apply {
            acquire(MAX_RING_DURATION_MS)
        }
    }

    private fun stopPlaybackAndWakeLock() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null

        runCatching { vibrator?.cancel() }
        vibrator = null

        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null

        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun stopAlarmAndSelf() {
        handler.removeCallbacks(autoSilenceRunnable)
        stopPlaybackAndWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoSilenceRunnable)
        stopPlaybackAndWakeLock()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_ALARM = "com.superbizz.alarmnote.ACTION_START_ALARM"
        const val ACTION_STOP_ALARM = "com.superbizz.alarmnote.ACTION_STOP_ALARM"
        const val NOTIF_ID_ALARM = 4001
        private const val MAX_RING_DURATION_MS = 180_000L

        fun stop(context: Context) {
            val stopIntent = Intent(context, AlarmForegroundService::class.java).apply {
                action = ACTION_STOP_ALARM
            }
            context.startService(stopIntent)
        }
    }
}
