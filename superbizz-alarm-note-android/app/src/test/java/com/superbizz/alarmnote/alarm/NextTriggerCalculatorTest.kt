package com.superbizz.alarmnote.alarm

import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class NextTriggerCalculatorTest {

    private val zone = ZoneId.of("UTC")

    @Test
    fun weekdays_task_skips_saturday_and_sunday() {
        val task = ScheduleTaskEntity(
            id = 1,
            title = "YouTube Upload",
            hour = 14,
            minute = 0,
            repeatRule = RepeatRule.WEEKDAYS
        )
        // 2026-12-11 is Friday; 2026-12-12 is Saturday; 2026-12-14 is Monday
        val fridayAfter = ZonedDateTime.of(2026, 12, 11, 15, 0, 0, 0, zone)
        val next = NextTriggerCalculator.findNextMainTrigger(
            task = task,
            now = fridayAfter,
            todayShiftMinutes = 0,
            alreadyHandledToday = false
        )
        assertNotNull(next)
        assertEquals(LocalDate.of(2026, 12, 14), next!!.toLocalDate())
        assertEquals(14, next.hour)
    }

    @Test
    fun today_shift_applies_only_to_today_and_not_tomorrow() {
        val task = ScheduleTaskEntity(
            id = 2,
            title = "School Pickup",
            hour = 16,
            minute = 0,
            repeatRule = RepeatRule.DAILY
        )
        val now = ZonedDateTime.of(2026, 12, 9, 15, 30, 0, 0, zone)
        val shiftedToday = NextTriggerCalculator.findNextMainTrigger(
            task = task,
            now = now,
            todayShiftMinutes = 45,
            alreadyHandledToday = false
        )
        assertEquals(16, shiftedToday!!.hour)
        assertEquals(45, shiftedToday.minute)

        val nextAfterDone = NextTriggerCalculator.findNextMainTrigger(
            task = task,
            now = now,
            todayShiftMinutes = 45,
            alreadyHandledToday = true
        )
        assertEquals(LocalDate.of(2026, 12, 10), nextAfterDone!!.toLocalDate())
        assertEquals(16, nextAfterDone.hour)
        assertEquals(0, nextAfterDone.minute)
    }

    @Test
    fun pre_alert_triggers_before_main_time() {
        val task = ScheduleTaskEntity(
            id = 3,
            title = "Leave for Kids School",
            hour = 16,
            minute = 15,
            preAlertMinutes = 15,
            repeatRule = RepeatRule.DAILY
        )
        val now = ZonedDateTime.of(2026, 12, 9, 15, 50, 0, 0, zone)
        val pre = NextTriggerCalculator.findNextPreAlertTrigger(
            task = task,
            now = now,
            todayShiftMinutes = 0,
            alreadyHandledToday = false
        )
        assertNotNull(pre)
        assertEquals(16, pre!!.hour)
        assertEquals(0, pre.minute)
    }

    @Test
    fun one_time_task_returns_null_when_already_handled() {
        val date = LocalDate.of(2026, 12, 9)
        val task = ScheduleTaskEntity(
            id = 4,
            title = "Submit Job Application",
            hour = 18,
            minute = 0,
            repeatRule = RepeatRule.ONCE,
            oneTimeEpochDay = date.toEpochDay()
        )
        val now = ZonedDateTime.of(2026, 12, 9, 10, 0, 0, 0, zone)
        assertNull(
            NextTriggerCalculator.findNextMainTrigger(
                task = task,
                now = now,
                todayShiftMinutes = 0,
                alreadyHandledToday = true
            )
        )
    }

    @Test
    fun custom_days_mask_matches_expected_days() {
        var mask = 0
        mask = DayOfWeekMask.withDay(mask, DayOfWeek.MONDAY, true)
        mask = DayOfWeekMask.withDay(mask, DayOfWeek.WEDNESDAY, true)
        assertTrue(DayOfWeekMask.contains(mask, DayOfWeek.MONDAY))
        assertTrue(DayOfWeekMask.contains(mask, DayOfWeek.WEDNESDAY))
        assertFalse(DayOfWeekMask.contains(mask, DayOfWeek.TUESDAY))
        assertEquals("Mon, Wed", DayOfWeekMask.shortSummary(mask))
    }

    @Test
    fun time_formatting_12h_handles_noon_and_midnight() {
        assertEquals("12:00 AM", NextTriggerCalculator.formatTime12h(0, 0))
        assertEquals("12:30 PM", NextTriggerCalculator.formatTime12h(12, 30))
        assertEquals("4:05 PM", NextTriggerCalculator.formatTime12h(16, 5))
    }
}
