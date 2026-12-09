package com.superbizz.alarmnote.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.superbizz.alarmnote.MainActivity
import com.superbizz.alarmnote.data.db.CompletionLogEntity
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.TaskStatus
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Schedules and cancels exact OS alarms using AlarmManager.setAlarmClock for reliable
 * delivery even under OEM battery savers and Doze mode.
 */
class AlarmScheduler(private val context: Context) {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun rescheduleAll(
        tasks: List<ScheduleTaskEntity>,
        todayLogs: Map<Long, CompletionLogEntity>,
        todayShiftMinutes: Int,
        eodEnabled: Boolean,
        eodHour: Int,
        eodMinute: Int
    ) {
        val now = ZonedDateTime.now()

        for (task in tasks) {
            cancelMainAndPreAlert(task.id)
            if (!task.isEnabled) continue

            val log = todayLogs[task.id]
            val alreadyHandledToday = log != null && (
                log.status == TaskStatus.DONE_ON_TIME ||
                    log.status == TaskStatus.DONE_LATE ||
                    log.status == TaskStatus.SKIPPED
                )

            val nextMain = NextTriggerCalculator.findNextMainTrigger(
                task = task,
                now = now,
                todayShiftMinutes = todayShiftMinutes,
                alreadyHandledToday = alreadyHandledToday
            )
            if (nextMain != null) {
                scheduleExactClock(
                    requestCode = mainRequestCode(task.id),
                    triggerMillis = nextMain.toInstant().toEpochMilli(),
                    intent = buildAlarmIntent(task, isPreAlert = false, isTestAlarm = false)
                )
            }

            val nextPre = NextTriggerCalculator.findNextPreAlertTrigger(
                task = task,
                now = now,
                todayShiftMinutes = todayShiftMinutes,
                alreadyHandledToday = alreadyHandledToday
            )
            if (nextPre != null) {
                scheduleExactInexactFallback(
                    requestCode = preRequestCode(task.id),
                    triggerMillis = nextPre.toInstant().toEpochMilli(),
                    intent = buildAlarmIntent(task, isPreAlert = true, isTestAlarm = false)
                )
            }
        }

        if (eodEnabled) {
            scheduleEndOfDayReview(eodHour, eodMinute, now)
        } else {
            cancelByRequestCode(REQ_EOD_REVIEW)
        }
    }

    fun scheduleSnoozeAlarm(task: ScheduleTaskEntity, snoozeMinutes: Int) {
        val triggerMillis = System.currentTimeMillis() + snoozeMinutes * 60_000L
        scheduleExactClock(
            requestCode = snoozeRequestCode(task.id),
            triggerMillis = triggerMillis,
            intent = buildAlarmIntent(task, isPreAlert = false, isTestAlarm = false)
        )
    }

    fun scheduleDiagnosticTestAlarm(delaySeconds: Int = 5) {
        val triggerMillis = System.currentTimeMillis() + delaySeconds * 1000L
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER_ALARM
            putExtra(EXTRA_TASK_ID, -99L)
            putExtra(EXTRA_TITLE, "Test Alarm — Superbizz Working!")
            putExtra(EXTRA_NOTE, "Your device alarm, lockscreen popup, and work note card are working properly.")
            putExtra(EXTRA_CHECKLIST_JSON, "[]")
            putExtra(EXTRA_ALERT_MODE, AlertMode.SOUND_AND_POPUP.name)
            putExtra(EXTRA_QUICK_LINK, "")
            putExtra(EXTRA_IS_PRE_ALERT, false)
            putExtra(EXTRA_IS_TEST_ALARM, true)
            putExtra(EXTRA_PRE_ALERT_MINUTES, 0)
        }
        scheduleExactClock(REQ_TEST_ALARM, triggerMillis, intent)
    }

    fun cancelTaskAlarms(taskId: Long) {
        cancelMainAndPreAlert(taskId)
        cancelSnoozeAlarm(taskId)
    }

    fun cancelSnoozeAlarm(taskId: Long) {
        cancelByRequestCode(snoozeRequestCode(taskId))
    }

    private fun cancelMainAndPreAlert(taskId: Long) {
        cancelByRequestCode(mainRequestCode(taskId))
        cancelByRequestCode(preRequestCode(taskId))
    }

    private fun scheduleEndOfDayReview(hour: Int, minute: Int, now: ZonedDateTime) {
        val todayTarget = ZonedDateTime.of(LocalDate.now(), LocalTime.of(hour, minute), now.zone)
        val trigger = if (todayTarget.isAfter(now)) todayTarget else todayTarget.plusDays(1)
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_DAILY_REVIEW
        }
        scheduleExactInexactFallback(REQ_EOD_REVIEW, trigger.toInstant().toEpochMilli(), intent)
    }

    private fun buildAlarmIntent(
        task: ScheduleTaskEntity,
        isPreAlert: Boolean,
        isTestAlarm: Boolean
    ): Intent {
        return Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TRIGGER_ALARM
            putExtra(EXTRA_TASK_ID, task.id)
            putExtra(EXTRA_TITLE, task.title)
            putExtra(EXTRA_NOTE, task.note)
            putExtra(EXTRA_CHECKLIST_JSON, task.checklistJson)
            putExtra(EXTRA_ALERT_MODE, task.alertMode.name)
            putExtra(EXTRA_QUICK_LINK, task.quickLinkUrl)
            putExtra(EXTRA_IS_PRE_ALERT, isPreAlert)
            putExtra(EXTRA_IS_TEST_ALARM, isTestAlarm)
            putExtra(EXTRA_PRE_ALERT_MINUTES, task.preAlertMinutes)
        }
    }

    private fun scheduleExactClock(requestCode: Int, triggerMillis: Long, intent: Intent) {
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val showIntent = PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerMillis, showIntent),
                    pending
                )
                return
            } catch (_: SecurityException) {
                // Fall back to inexact idle-allowed alarm if revoked concurrently.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
    }

    private fun scheduleExactInexactFallback(requestCode: Int, triggerMillis: Long, intent: Intent) {
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
                return
            } catch (_: SecurityException) {
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
    }

    private fun cancelByRequestCode(requestCode: Int) {
        val intent = Intent(context, AlarmReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    companion object {
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_NOTE = "extra_note"
        const val EXTRA_CHECKLIST_JSON = "extra_checklist_json"
        const val EXTRA_ALERT_MODE = "extra_alert_mode"
        const val EXTRA_QUICK_LINK = "extra_quick_link"
        const val EXTRA_IS_PRE_ALERT = "extra_is_pre_alert"
        const val EXTRA_IS_TEST_ALARM = "extra_is_test_alarm"
        const val EXTRA_PRE_ALERT_MINUTES = "extra_pre_alert_minutes"

        private const val REQ_EOD_REVIEW = 999_001
        private const val REQ_TEST_ALARM = 999_002

        private fun mainRequestCode(taskId: Long): Int = (taskId.toInt() * 10) + 1
        private fun preRequestCode(taskId: Long): Int = (taskId.toInt() * 10) + 2
        private fun snoozeRequestCode(taskId: Long): Int = (taskId.toInt() * 10) + 3
    }
}
