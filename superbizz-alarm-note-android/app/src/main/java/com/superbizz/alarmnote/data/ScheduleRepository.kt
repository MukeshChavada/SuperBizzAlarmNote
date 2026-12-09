package com.superbizz.alarmnote.data

import android.content.Context
import com.superbizz.alarmnote.alarm.AlarmScheduler
import com.superbizz.alarmnote.alarm.NextTriggerCalculator
import com.superbizz.alarmnote.billing.EntitlementState
import com.superbizz.alarmnote.billing.TrialPolicy
import com.superbizz.alarmnote.data.backup.ScheduleBackupManager
import com.superbizz.alarmnote.data.db.AppDatabase
import com.superbizz.alarmnote.data.db.CompletionLogEntity
import com.superbizz.alarmnote.data.db.RoutineTemplateEntity
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.db.StarterTemplates
import com.superbizz.alarmnote.data.db.TaskJsonCodec
import com.superbizz.alarmnote.data.model.ChecklistItem
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskStatus
import com.superbizz.alarmnote.data.model.TemplateTaskSpec
import com.superbizz.alarmnote.data.prefs.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class DailyTaskItem(
    val task: ScheduleTaskEntity,
    val log: CompletionLogEntity?,
    val effectiveHour: Int,
    val effectiveMinute: Int,
    val checklist: List<ChecklistItem>
) {
    val status: TaskStatus
        get() = log?.status ?: TaskStatus.PENDING
}

/**
 * Single source of truth coordinating Room persistence, daily tickmarks,
 * trial/Pro entitlements, and exact alarm scheduling.
 */
class ScheduleRepository(private val context: Context) {
    private val db = AppDatabase.getInstance(context)
    val prefs = AppPreferences(context)
    val scheduler = AlarmScheduler(context)
    val backupManager = ScheduleBackupManager(db)

    private val taskDao = db.taskDao()
    private val logDao = db.completionLogDao()
    private val templateDao = db.templateDao()

    fun observeAllTasks(): Flow<List<ScheduleTaskEntity>> = taskDao.observeAllTasks()

    fun observeTemplates(): Flow<List<RoutineTemplateEntity>> = templateDao.observeTemplates()

    fun observeLogsForDay(epochDay: Long): Flow<List<CompletionLogEntity>> = logDao.observeLogsForDay(epochDay)

    fun observeLogsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<CompletionLogEntity>> =
        logDao.observeLogsInRange(startEpochDay, endEpochDay)

    fun observeEntitlement(): Flow<EntitlementState> {
        return combine(
            prefs.state,
            taskDao.observeActiveTaskCount()
        ) { snap, activeCount ->
            TrialPolicy.evaluate(
                firstLaunchMillis = snap.firstLaunchMillis,
                nowMillis = System.currentTimeMillis(),
                isProSubscribed = snap.isProSubscribed,
                activeTaskCount = activeCount
            )
        }
    }

    fun observeTodayItems(today: LocalDate = LocalDate.now()): Flow<List<DailyTaskItem>> {
        val epochDay = today.toEpochDay()
        return combine(
            taskDao.observeAllTasks(),
            logDao.observeLogsForDay(epochDay),
            prefs.state
        ) { tasks, logs, snap ->
            val shiftMinutes = if (snap.dailyShiftEpochDay == epochDay) snap.dailyShiftMinutes else 0
            val logMap = logs.associateBy { it.taskId }
            tasks
                .filter { task ->
                    when (task.repeatRule) {
                        RepeatRule.ONCE -> {
                            val d = task.oneTimeEpochDay
                            d == null || d == epochDay
                        }
                        else -> NextTriggerCalculator.isScheduledOnDate(task.copy(isEnabled = true), today)
                    }
                }
                .map { task ->
                    val log = logMap[task.id]
                    val effectiveTime = LocalTime.of(task.hour, task.minute)
                        .plusMinutes(shiftMinutes.toLong())
                    val checklist = if (log != null && log.checklistSnapshotJson.isNotBlank() && log.checklistSnapshotJson != "[]") {
                        TaskJsonCodec.decodeChecklist(log.checklistSnapshotJson)
                    } else {
                        TaskJsonCodec.decodeChecklist(task.checklistJson)
                    }
                    DailyTaskItem(
                        task = task,
                        log = log,
                        effectiveHour = effectiveTime.hour,
                        effectiveMinute = effectiveTime.minute,
                        checklist = checklist
                    )
                }
                .sortedWith(compareBy<DailyTaskItem> { !it.task.isEnabled }.thenBy { it.effectiveHour }.thenBy { it.effectiveMinute })
        }
    }

    suspend fun getEntitlementNow(): EntitlementState {
        val snap = prefs.state.value
        val activeCount = taskDao.getActiveTaskCount()
        return TrialPolicy.evaluate(
            firstLaunchMillis = snap.firstLaunchMillis,
            nowMillis = System.currentTimeMillis(),
            isProSubscribed = snap.isProSubscribed,
            activeTaskCount = activeCount
        )
    }

    suspend fun getTaskById(taskId: Long): ScheduleTaskEntity? = taskDao.getTaskById(taskId)

    suspend fun getLogForTaskDay(taskId: Long, epochDay: Long): CompletionLogEntity? =
        logDao.getLogForTaskDay(taskId, epochDay)

    suspend fun seedStarterTemplatesIfNeeded() {
        if (prefs.state.value.templatesSeeded) return
        if (templateDao.getTemplateCount() == 0) {
            templateDao.insertTemplates(StarterTemplates.builtInTemplates())
        }
        prefs.markTemplatesSeeded()
    }

    suspend fun saveTask(task: ScheduleTaskEntity): Long {
        val savedId = if (task.id == 0L) {
            taskDao.insertTask(task)
        } else {
            taskDao.updateTask(task)
            task.id
        }
        rescheduleAllAlarms()
        return savedId
    }

    suspend fun deleteTask(task: ScheduleTaskEntity) {
        scheduler.cancelTaskAlarms(task.id)
        taskDao.deleteTask(task)
    }

    suspend fun toggleTaskEnabled(task: ScheduleTaskEntity) {
        val updated = task.copy(isEnabled = !task.isEnabled)
        taskDao.updateTask(updated)
        if (!updated.isEnabled) {
            scheduler.cancelTaskAlarms(updated.id)
        }
        rescheduleAllAlarms()
    }

    suspend fun markTaskDone(
        taskId: Long,
        epochDay: Long = LocalDate.now().toEpochDay(),
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val existingLog = logDao.getLogForTaskDay(taskId, epochDay)
        val today = LocalDate.now()
        val shift = if (epochDay == today.toEpochDay()) prefs.getTodayShiftMinutes(today) else 0
        val scheduledTime = ZonedDateTime.of(
            LocalDate.ofEpochDay(epochDay),
            LocalTime.of(task.hour, task.minute),
            ZoneId.systemDefault()
        ).plusMinutes(shift.toLong())

        val doneTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), ZoneId.systemDefault())
        val isOnTime = !doneTime.isAfter(scheduledTime.plusMinutes(15))
        val status = if (isOnTime) TaskStatus.DONE_ON_TIME else TaskStatus.DONE_LATE

        val checklistJson = existingLog?.checklistSnapshotJson?.takeIf { it.isNotBlank() && it != "[]" }
            ?: task.checklistJson

        logDao.upsertLog(
            CompletionLogEntity(
                id = existingLog?.id ?: 0L,
                taskId = task.id,
                taskTitleSnapshot = task.title,
                categorySnapshot = task.category,
                epochDay = epochDay,
                scheduledHour = task.hour,
                scheduledMinute = task.minute,
                status = status,
                completedAtMillis = nowMillis,
                snoozeCount = existingLog?.snoozeCount ?: 0,
                checklistSnapshotJson = checklistJson
            )
        )

        if (task.repeatRule == RepeatRule.ONCE) {
            taskDao.updateTask(task.copy(isEnabled = false))
        }
        scheduler.cancelSnoozeAlarm(taskId)
        rescheduleAllAlarms()
    }

    suspend fun markTaskSnoozed(
        taskId: Long,
        snoozeMinutes: Int,
        epochDay: Long = LocalDate.now().toEpochDay()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val existingLog = logDao.getLogForTaskDay(taskId, epochDay)
        val checklistJson = existingLog?.checklistSnapshotJson?.takeIf { it.isNotBlank() && it != "[]" }
            ?: task.checklistJson

        logDao.upsertLog(
            CompletionLogEntity(
                id = existingLog?.id ?: 0L,
                taskId = task.id,
                taskTitleSnapshot = task.title,
                categorySnapshot = task.category,
                epochDay = epochDay,
                scheduledHour = task.hour,
                scheduledMinute = task.minute,
                status = TaskStatus.SNOOZED,
                completedAtMillis = null,
                snoozeCount = (existingLog?.snoozeCount ?: 0) + 1,
                checklistSnapshotJson = checklistJson
            )
        )
        scheduler.scheduleSnoozeAlarm(task, snoozeMinutes)
    }

    suspend fun markTaskSkipped(
        taskId: Long,
        epochDay: Long = LocalDate.now().toEpochDay()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val existingLog = logDao.getLogForTaskDay(taskId, epochDay)
        val checklistJson = existingLog?.checklistSnapshotJson?.takeIf { it.isNotBlank() && it != "[]" }
            ?: task.checklistJson

        logDao.upsertLog(
            CompletionLogEntity(
                id = existingLog?.id ?: 0L,
                taskId = task.id,
                taskTitleSnapshot = task.title,
                categorySnapshot = task.category,
                epochDay = epochDay,
                scheduledHour = task.hour,
                scheduledMinute = task.minute,
                status = TaskStatus.SKIPPED,
                completedAtMillis = System.currentTimeMillis(),
                snoozeCount = existingLog?.snoozeCount ?: 0,
                checklistSnapshotJson = checklistJson
            )
        )
        if (task.repeatRule == RepeatRule.ONCE) {
            taskDao.updateTask(task.copy(isEnabled = false))
        }
        scheduler.cancelSnoozeAlarm(taskId)
        rescheduleAllAlarms()
    }

    suspend fun resetTaskPendingForToday(
        taskId: Long,
        epochDay: Long = LocalDate.now().toEpochDay()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val existingLog = logDao.getLogForTaskDay(taskId, epochDay) ?: return
        logDao.upsertLog(
            existingLog.copy(
                status = TaskStatus.PENDING,
                completedAtMillis = null
            )
        )
        if (task.repeatRule == RepeatRule.ONCE && !task.isEnabled) {
            taskDao.updateTask(task.copy(isEnabled = true))
        }
        rescheduleAllAlarms()
    }

    suspend fun toggleChecklistItem(
        taskId: Long,
        itemId: String,
        epochDay: Long = LocalDate.now().toEpochDay()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val existingLog = logDao.getLogForTaskDay(taskId, epochDay)
        val currentJson = existingLog?.checklistSnapshotJson?.takeIf { it.isNotBlank() && it != "[]" }
            ?: task.checklistJson
        val items = TaskJsonCodec.decodeChecklist(currentJson)
        val updatedItems = items.map {
            if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
        }
        val encoded = TaskJsonCodec.encodeChecklist(updatedItems)

        logDao.upsertLog(
            CompletionLogEntity(
                id = existingLog?.id ?: 0L,
                taskId = task.id,
                taskTitleSnapshot = task.title,
                categorySnapshot = task.category,
                epochDay = epochDay,
                scheduledHour = task.hour,
                scheduledMinute = task.minute,
                status = existingLog?.status ?: TaskStatus.PENDING,
                completedAtMillis = existingLog?.completedAtMillis,
                snoozeCount = existingLog?.snoozeCount ?: 0,
                checklistSnapshotJson = encoded
            )
        )
    }

    suspend fun shiftTodaySchedule(deltaMinutes: Int) {
        prefs.addTodayShiftMinutes(deltaMinutes)
        rescheduleAllAlarms()
    }

    suspend fun resetTodayShift() {
        prefs.setTodayShiftMinutes(0)
        rescheduleAllAlarms()
    }

    suspend fun saveCurrentScheduleAsTemplate(name: String, description: String) {
        val tasks = taskDao.getAllTasks()
        val specs = tasks.map {
            TemplateTaskSpec(
                title = it.title,
                note = it.note,
                checklistTexts = TaskJsonCodec.decodeChecklist(it.checklistJson).map { item -> item.text },
                category = it.category,
                hour = it.hour,
                minute = it.minute,
                durationMinutes = it.durationMinutes,
                preAlertMinutes = it.preAlertMinutes,
                repeatRule = it.repeatRule,
                customDaysMask = it.customDaysMask,
                alertMode = it.alertMode,
                quickLinkUrl = it.quickLinkUrl
            )
        }
        templateDao.insertTemplate(
            RoutineTemplateEntity(
                name = name.trim(),
                description = description.trim(),
                tasksJson = TaskJsonCodec.encodeTemplateTasks(specs)
            )
        )
    }

    suspend fun deleteTemplate(template: RoutineTemplateEntity) {
        templateDao.deleteTemplate(template)
    }

    /**
     * Applies a routine template by adding its tasks. Respects free task cap when trial has expired.
     * Returns number of tasks inserted.
     */
    suspend fun applyTemplate(template: RoutineTemplateEntity): Int {
        val specs = TaskJsonCodec.decodeTemplateTasks(template.tasksJson)
        if (specs.isEmpty()) return 0

        val entitlement = getEntitlementNow()
        val currentActive = taskDao.getActiveTaskCount()
        val availableSlots = if (entitlement.hasFullProAccess) {
            specs.size
        } else {
            (entitlement.freeTaskLimit - currentActive).coerceAtLeast(0)
        }

        val specsToInsert = specs.take(availableSlots)
        if (specsToInsert.isEmpty()) return 0

        val entities = specsToInsert.map { spec ->
            ScheduleTaskEntity(
                title = spec.title,
                note = spec.note,
                checklistJson = TaskJsonCodec.encodeChecklist(
                    TaskJsonCodec.checklistFromTexts(spec.checklistTexts)
                ),
                category = spec.category,
                hour = spec.hour,
                minute = spec.minute,
                durationMinutes = spec.durationMinutes,
                preAlertMinutes = spec.preAlertMinutes,
                repeatRule = spec.repeatRule,
                customDaysMask = spec.customDaysMask,
                alertMode = spec.alertMode,
                quickLinkUrl = spec.quickLinkUrl,
                isEnabled = true
            )
        }
        taskDao.insertTasks(entities)
        rescheduleAllAlarms()
        return entities.size
    }

    suspend fun rescheduleAllAlarms() {
        val today = LocalDate.now()
        val epochDay = today.toEpochDay()
        val tasks = taskDao.getAllTasks()
        val todayLogs = logDao.getLogsForDay(epochDay).associateBy { it.taskId }
        val shiftMinutes = prefs.getTodayShiftMinutes(today)

        scheduler.rescheduleAll(
            tasks = tasks,
            todayLogs = todayLogs,
            todayShiftMinutes = shiftMinutes,
            eodEnabled = prefs.state.value.endOfDayReviewEnabled,
            eodHour = prefs.state.value.endOfDayHour,
            eodMinute = prefs.state.value.endOfDayMinute
        )
    }
}
