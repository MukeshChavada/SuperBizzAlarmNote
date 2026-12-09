package com.superbizz.alarmnote.data.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek

/**
 * Single checkable sub-step inside an alarm note.
 */
@Serializable
data class ChecklistItem(
    val id: String,
    val text: String,
    val isChecked: Boolean = false
)

/**
 * Task domain category so computer tasks and outside errands stay visually distinct.
 */
enum class TaskCategory(val label: String) {
    WORK("Work / PC"),
    CREATOR("Content / Video"),
    CODING("Coding / Study"),
    PERSONAL("Outside / Family")
}

/**
 * Controls how the alarm notifies the user at trigger time.
 */
enum class AlertMode(val label: String, val description: String) {
    SOUND_AND_POPUP("Sound & Note Card", "Rings alarm tone and opens task note card"),
    PERSISTENT_ALARM("Loud Persistent", "Strong alarm for critical errands like school pickup"),
    VISUAL_SILENT("Visual Only (Silent)", "Shows note screen silently without audio"),
    VOICE_TTS("Voice Alert (TTS)", "Speaks the task title and note aloud")
}

/**
 * Recurrence pattern for a scheduled block.
 */
enum class RepeatRule(val label: String) {
    ONCE("Once"),
    DAILY("Every Day"),
    WEEKDAYS("Mon - Fri"),
    WEEKENDS("Sat - Sun"),
    CUSTOM_DAYS("Custom Days")
}

/**
 * Daily completion state for tickmark accountability.
 */
enum class TaskStatus(val label: String) {
    PENDING("Pending"),
    DONE_ON_TIME("Done on Time"),
    DONE_LATE("Done Late"),
    SNOOZED("Snoozed"),
    SKIPPED("Skipped")
}

/**
 * Bitmask helper for custom weekday selections (Monday = bit 0 .. Sunday = bit 6).
 */
object DayOfWeekMask {
    const val ALL_DAYS: Int = 0b1111111
    const val WEEKDAYS: Int = 0b0011111
    const val WEEKENDS: Int = 0b1100000

    fun bitFor(day: DayOfWeek): Int = 1 shl (day.value - 1)

    fun contains(mask: Int, day: DayOfWeek): Boolean = (mask and bitFor(day)) != 0

    fun withDay(mask: Int, day: DayOfWeek, enabled: Boolean): Int {
        val bit = bitFor(day)
        return if (enabled) mask or bit else mask and bit.inv()
    }

    fun shortSummary(mask: Int): String {
        if (mask == ALL_DAYS) return "Every Day"
        if (mask == WEEKDAYS) return "Mon - Fri"
        if (mask == WEEKENDS) return "Sat - Sun"
        val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val selected = DayOfWeek.entries.filter { contains(mask, it) }.map { labels[it.value - 1] }
        return if (selected.isEmpty()) "No days" else selected.joinToString(", ")
    }
}

/**
 * Serialized item stored inside a reusable routine template.
 */
@Serializable
data class TemplateTaskSpec(
    val title: String,
    val note: String = "",
    val checklistTexts: List<String> = emptyList(),
    val category: TaskCategory = TaskCategory.WORK,
    val hour: Int,
    val minute: Int,
    val durationMinutes: Int = 30,
    val preAlertMinutes: Int = 0,
    val repeatRule: RepeatRule = RepeatRule.WEEKDAYS,
    val customDaysMask: Int = DayOfWeekMask.WEEKDAYS,
    val alertMode: AlertMode = AlertMode.SOUND_AND_POPUP,
    val quickLinkUrl: String = ""
)
