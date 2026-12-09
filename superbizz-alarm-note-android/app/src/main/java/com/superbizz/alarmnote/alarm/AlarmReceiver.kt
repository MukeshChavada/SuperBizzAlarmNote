package com.superbizz.alarmnote.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.superbizz.alarmnote.MainActivity
import com.superbizz.alarmnote.R
import com.superbizz.alarmnote.data.ScheduleRepository
import com.superbizz.alarmnote.data.model.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Handles alarm triggers, pre-alert notifications, notification action ticks,
 * and end-of-day review notifications.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        AlarmChannels.ensureCreated(context)

        when (action) {
            ACTION_TRIGGER_ALARM -> handleAlarmTrigger(context, intent)
            ACTION_MARK_DONE -> handleQuickAction(context, intent, isDone = true, isSkip = false)
            ACTION_SNOOZE -> handleQuickAction(context, intent, isDone = false, isSkip = false)
            ACTION_SKIP -> handleQuickAction(context, intent, isDone = false, isSkip = true)
            ACTION_DAILY_REVIEW -> handleDailyReview(context)
        }
    }

    private fun handleAlarmTrigger(context: Context, intent: Intent) {
        val isPreAlert = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_PRE_ALERT, false)
        if (isPreAlert) {
            postPreAlertNotification(context, intent)
            return
        }

        val serviceIntent = Intent(context, AlarmForegroundService::class.java).apply {
            this.action = AlarmForegroundService.ACTION_START_ALARM
            putExtras(intent)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    private fun postPreAlertNotification(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(AlarmScheduler.EXTRA_TASK_ID, -1L)
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Upcoming Task"
        val note = intent.getStringExtra(AlarmScheduler.EXTRA_NOTE) ?: ""
        val preMinutes = intent.getIntExtra(AlarmScheduler.EXTRA_PRE_ALERT_MINUTES, 10)

        val openAppIntent = PendingIntent.getActivity(
            context,
            taskId.toInt() + 2000,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = buildString {
            append("Starting in $preMinutes min")
            if (note.isNotBlank()) {
                append(" — ")
                append(note)
            }
        }

        val notif = NotificationCompat.Builder(context, AlarmChannels.CHANNEL_PRE_ALERT)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Heads up: $title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(3000 + taskId.toInt(), notif)
    }

    private fun handleQuickAction(
        context: Context,
        intent: Intent,
        isDone: Boolean,
        isSkip: Boolean
    ) {
        val taskId = intent.getLongExtra(AlarmScheduler.EXTRA_TASK_ID, -1L)
        val isTestAlarm = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, false)
        val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 10)

        runCatching { AlarmForegroundService.stop(context) }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(AlarmForegroundService.NOTIF_ID_ALARM)

        if (isTestAlarm || taskId <= 0L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = ScheduleRepository(context)
                when {
                    isDone -> repo.markTaskDone(taskId)
                    isSkip -> repo.markTaskSkipped(taskId)
                    else -> repo.markTaskSnoozed(taskId, snoozeMinutes)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleDailyReview(context: Context) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = ScheduleRepository(context)
                val today = LocalDate.now()
                val tasks = repo.scheduler.let {
                    com.superbizz.alarmnote.data.db.AppDatabase.getInstance(context).taskDao().getAllTasks()
                }.filter { NextTriggerCalculator.isScheduledOnDate(it, today) }

                if (tasks.isEmpty()) return@launch

                val logs = com.superbizz.alarmnote.data.db.AppDatabase.getInstance(context)
                    .completionLogDao()
                    .getLogsForDay(today.toEpochDay())
                val doneCount = logs.count {
                    it.status == TaskStatus.DONE_ON_TIME || it.status == TaskStatus.DONE_LATE
                }
                val summary = "You completed $doneCount of ${tasks.size} scheduled tasks today. Open Superbizz to review or tick off remaining items."

                val openPending = PendingIntent.getActivity(
                    context,
                    5001,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val notif = NotificationCompat.Builder(context, AlarmChannels.CHANNEL_DAILY_REVIEW)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle("Daily Work Check-in")
                    .setContentText(summary)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                    .setAutoCancel(true)
                    .setContentIntent(openPending)
                    .build()

                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(5001, notif)

                repo.rescheduleAllAlarms()
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TRIGGER_ALARM = "com.superbizz.alarmnote.TRIGGER_ALARM"
        const val ACTION_MARK_DONE = "com.superbizz.alarmnote.MARK_DONE"
        const val ACTION_SNOOZE = "com.superbizz.alarmnote.SNOOZE"
        const val ACTION_SKIP = "com.superbizz.alarmnote.SKIP"
        const val ACTION_DAILY_REVIEW = "com.superbizz.alarmnote.DAILY_REVIEW"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    }
}
