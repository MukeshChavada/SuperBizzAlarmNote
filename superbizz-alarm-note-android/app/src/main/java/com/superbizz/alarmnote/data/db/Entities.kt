package com.superbizz.alarmnote.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.data.model.TaskStatus

/**
 * Persistent scheduled work or personal alarm block.
 */
@Entity(tableName = "schedule_tasks")
data class ScheduleTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val note: String = "",
    val checklistJson: String = "[]",
    val category: TaskCategory = TaskCategory.WORK,
    val hour: Int,
    val minute: Int,
    val durationMinutes: Int = 30,
    val preAlertMinutes: Int = 0,
    val repeatRule: RepeatRule = RepeatRule.DAILY,
    val customDaysMask: Int = DayOfWeekMask.ALL_DAYS,
    val oneTimeEpochDay: Long? = null,
    val alertMode: AlertMode = AlertMode.SOUND_AND_POPUP,
    val quickLinkUrl: String = "",
    val isEnabled: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Per-day completion tickmark and snooze log for a scheduled task.
 */
@Entity(
    tableName = "completion_logs",
    indices = [Index(value = ["taskId", "epochDay"], unique = true)]
)
data class CompletionLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long,
    val taskTitleSnapshot: String,
    val categorySnapshot: TaskCategory = TaskCategory.WORK,
    val epochDay: Long,
    val scheduledHour: Int,
    val scheduledMinute: Int,
    val status: TaskStatus = TaskStatus.PENDING,
    val completedAtMillis: Long? = null,
    val snoozeCount: Int = 0,
    val checklistSnapshotJson: String = "[]"
)

/**
 * Saved reusable timetable template that can populate today's schedule in one tap.
 */
@Entity(tableName = "routine_templates")
data class RoutineTemplateEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val description: String = "",
    val tasksJson: String = "[]",
    val createdAtMillis: Long = System.currentTimeMillis()
)
