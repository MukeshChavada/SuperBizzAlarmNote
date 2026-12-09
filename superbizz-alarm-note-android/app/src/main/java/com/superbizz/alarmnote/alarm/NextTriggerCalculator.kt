package com.superbizz.alarmnote.alarm

import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Pure date/time calculator for task schedules, daily shifts, and next alarm triggers.
 */
object NextTriggerCalculator {

    /**
     * Checks whether [task] is scheduled to appear on [date].
     */
    fun isScheduledOnDate(task: ScheduleTaskEntity, date: LocalDate): Boolean {
        if (!task.isEnabled) return false
        return when (task.repeatRule) {
            RepeatRule.ONCE -> {
                val targetDay = task.oneTimeEpochDay
                targetDay == null || targetDay == date.toEpochDay()
            }
            RepeatRule.DAILY -> true
            RepeatRule.WEEKDAYS -> DayOfWeekMask.contains(DayOfWeekMask.WEEKDAYS, date.dayOfWeek)
            RepeatRule.WEEKENDS -> DayOfWeekMask.contains(DayOfWeekMask.WEEKENDS, date.dayOfWeek)
            RepeatRule.CUSTOM_DAYS -> DayOfWeekMask.contains(task.customDaysMask, date.dayOfWeek)
        }
    }

    /**
     * Computes effective trigger time on [date], applying [todayShiftMinutes] only if [date] == [today].
     */
    fun effectiveTriggerOnDate(
        task: ScheduleTaskEntity,
        date: LocalDate,
        today: LocalDate,
        todayShiftMinutes: Int,
        zone: java.time.ZoneId
    ): ZonedDateTime {
        val base = ZonedDateTime.of(date, LocalTime.of(task.hour, task.minute), zone)
        return if (date == today && todayShiftMinutes != 0) {
            base.plusMinutes(todayShiftMinutes.toLong())
        } else {
            base
        }
    }

    /**
     * Finds the next main alarm trigger strictly after [now], searching up to 14 days ahead.
     */
    fun findNextMainTrigger(
        task: ScheduleTaskEntity,
        now: ZonedDateTime,
        todayShiftMinutes: Int,
        alreadyHandledToday: Boolean
    ): ZonedDateTime? {
        if (!task.isEnabled) return null
        val today = now.toLocalDate()
        val zone = now.zone

        if (task.repeatRule == RepeatRule.ONCE) {
            val targetDate = task.oneTimeEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today
            if (targetDate == today && alreadyHandledToday) return null
            val trigger = effectiveTriggerOnDate(task, targetDate, today, todayShiftMinutes, zone)
            return if (trigger.isAfter(now)) trigger else null
        }

        for (offset in 0L..14L) {
            val candidateDate = today.plusDays(offset)
            if (offset == 0L && alreadyHandledToday) continue
            if (!isScheduledOnDate(task, candidateDate)) continue
            val candidateTrigger = effectiveTriggerOnDate(task, candidateDate, today, todayShiftMinutes, zone)
            if (candidateTrigger.isAfter(now)) {
                return candidateTrigger
            }
        }
        return null
    }

    /**
     * Finds the next pre-alert trigger strictly after [now] if [task.preAlertMinutes] > 0.
     */
    fun findNextPreAlertTrigger(
        task: ScheduleTaskEntity,
        now: ZonedDateTime,
        todayShiftMinutes: Int,
        alreadyHandledToday: Boolean
    ): ZonedDateTime? {
        if (task.preAlertMinutes <= 0) return null
        val main = findNextMainTrigger(task, now, todayShiftMinutes, alreadyHandledToday) ?: return null
        val pre = main.minusMinutes(task.preAlertMinutes.toLong())
        return if (pre.isAfter(now)) pre else null
    }

    fun formatRemainingDuration(now: ZonedDateTime, target: ZonedDateTime): String {
        val mins = Duration.between(now, target).toMinutes().coerceAtLeast(0)
        val hours = mins / 60
        val remMins = mins % 60
        return when {
            mins < 1 -> "Due now"
            hours == 0L -> "in ${remMins}m"
            remMins == 0L -> "in ${hours}h"
            else -> "in ${hours}h ${remMins}m"
        }
    }

    fun formatTime12h(hour: Int, minute: Int): String {
        val normalizedHour = ((hour % 24) + 24) % 24
        val period = if (normalizedHour >= 12) "PM" else "AM"
        val displayHour = when (val h = normalizedHour % 12) {
            0 -> 12
            else -> h
        }
        return "%d:%02d %s".format(displayHour, minute.coerceIn(0, 59), period)
    }
}
