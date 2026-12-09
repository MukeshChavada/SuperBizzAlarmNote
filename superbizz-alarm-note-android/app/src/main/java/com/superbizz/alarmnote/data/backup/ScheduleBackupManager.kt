package com.superbizz.alarmnote.data.backup

import com.superbizz.alarmnote.data.db.AppDatabase
import com.superbizz.alarmnote.data.db.CompletionLogEntity
import com.superbizz.alarmnote.data.db.RoutineTemplateEntity
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.data.model.TaskStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val tasks: List<TaskBackupDto> = emptyList(),
    val templates: List<TemplateBackupDto> = emptyList(),
    val logs: List<CompletionLogBackupDto> = emptyList()
)

@Serializable
data class TaskBackupDto(
    val id: Long,
    val title: String,
    val note: String,
    val checklistJson: String,
    val category: TaskCategory,
    val hour: Int,
    val minute: Int,
    val durationMinutes: Int,
    val preAlertMinutes: Int,
    val repeatRule: RepeatRule,
    val customDaysMask: Int,
    val oneTimeEpochDay: Long?,
    val alertMode: AlertMode,
    val quickLinkUrl: String,
    val isEnabled: Boolean,
    val createdAtMillis: Long
)

@Serializable
data class TemplateBackupDto(
    val name: String,
    val description: String,
    val tasksJson: String
)

@Serializable
data class CompletionLogBackupDto(
    val taskId: Long,
    val taskTitleSnapshot: String,
    val categorySnapshot: TaskCategory,
    val epochDay: Long,
    val scheduledHour: Int,
    val scheduledMinute: Int,
    val status: TaskStatus,
    val completedAtMillis: Long?,
    val snoozeCount: Int,
    val checklistSnapshotJson: String
)

/**
 * Exports and imports all schedules, templates, and tickmark logs as portable JSON.
 */
class ScheduleBackupManager(private val db: AppDatabase) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    suspend fun exportJson(): String {
        val tasks = db.taskDao().getAllTasks().map {
            TaskBackupDto(
                id = it.id,
                title = it.title,
                note = it.note,
                checklistJson = it.checklistJson,
                category = it.category,
                hour = it.hour,
                minute = it.minute,
                durationMinutes = it.durationMinutes,
                preAlertMinutes = it.preAlertMinutes,
                repeatRule = it.repeatRule,
                customDaysMask = it.customDaysMask,
                oneTimeEpochDay = it.oneTimeEpochDay,
                alertMode = it.alertMode,
                quickLinkUrl = it.quickLinkUrl,
                isEnabled = it.isEnabled,
                createdAtMillis = it.createdAtMillis
            )
        }
        val templates = db.templateDao().getAllTemplates().map {
            TemplateBackupDto(
                name = it.name,
                description = it.description,
                tasksJson = it.tasksJson
            )
        }
        val logs = db.completionLogDao().getAllLogs().map {
            CompletionLogBackupDto(
                taskId = it.taskId,
                taskTitleSnapshot = it.taskTitleSnapshot,
                categorySnapshot = it.categorySnapshot,
                epochDay = it.epochDay,
                scheduledHour = it.scheduledHour,
                scheduledMinute = it.scheduledMinute,
                status = it.status,
                completedAtMillis = it.completedAtMillis,
                snoozeCount = it.snoozeCount,
                checklistSnapshotJson = it.checklistSnapshotJson
            )
        }
        return json.encodeToString(BackupPayload(tasks = tasks, templates = templates, logs = logs))
    }

    suspend fun importJson(rawJson: String, replaceExisting: Boolean): Int {
        val payload = json.decodeFromString<BackupPayload>(rawJson)
        if (replaceExisting) {
            db.taskDao().deleteAll()
            db.templateDao().deleteAll()
            db.completionLogDao().deleteAll()
        }
        val taskIdMapping = mutableMapOf<Long, Long>()
        for (dto in payload.tasks) {
            val newId = db.taskDao().insertTask(
                ScheduleTaskEntity(
                    title = dto.title,
                    note = dto.note,
                    checklistJson = dto.checklistJson,
                    category = dto.category,
                    hour = dto.hour,
                    minute = dto.minute,
                    durationMinutes = dto.durationMinutes,
                    preAlertMinutes = dto.preAlertMinutes,
                    repeatRule = dto.repeatRule,
                    customDaysMask = dto.customDaysMask,
                    oneTimeEpochDay = dto.oneTimeEpochDay,
                    alertMode = dto.alertMode,
                    quickLinkUrl = dto.quickLinkUrl,
                    isEnabled = dto.isEnabled,
                    createdAtMillis = dto.createdAtMillis
                )
            )
            taskIdMapping[dto.id] = newId
        }
        if (payload.templates.isNotEmpty()) {
            db.templateDao().insertTemplates(
                payload.templates.map {
                    RoutineTemplateEntity(
                        name = it.name,
                        description = it.description,
                        tasksJson = it.tasksJson
                    )
                }
            )
        }
        if (payload.logs.isNotEmpty()) {
            db.completionLogDao().insertLogs(
                payload.logs.map {
                    CompletionLogEntity(
                        taskId = taskIdMapping[it.taskId] ?: it.taskId,
                        taskTitleSnapshot = it.taskTitleSnapshot,
                        categorySnapshot = it.categorySnapshot,
                        epochDay = it.epochDay,
                        scheduledHour = it.scheduledHour,
                        scheduledMinute = it.scheduledMinute,
                        status = it.status,
                        completedAtMillis = it.completedAtMillis,
                        snoozeCount = it.snoozeCount,
                        checklistSnapshotJson = it.checklistSnapshotJson
                    )
                }
            )
        }
        return payload.tasks.size
    }
}
