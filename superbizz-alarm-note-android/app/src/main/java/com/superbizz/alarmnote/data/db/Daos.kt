package com.superbizz.alarmnote.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.superbizz.alarmnote.data.model.TaskStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM schedule_tasks ORDER BY hour ASC, minute ASC, id ASC")
    fun observeAllTasks(): Flow<List<ScheduleTaskEntity>>

    @Query("SELECT * FROM schedule_tasks ORDER BY hour ASC, minute ASC, id ASC")
    suspend fun getAllTasks(): List<ScheduleTaskEntity>

    @Query("SELECT * FROM schedule_tasks WHERE isEnabled = 1 ORDER BY hour ASC, minute ASC")
    suspend fun getEnabledTasks(): List<ScheduleTaskEntity>

    @Query("SELECT COUNT(*) FROM schedule_tasks WHERE isEnabled = 1")
    fun observeActiveTaskCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM schedule_tasks WHERE isEnabled = 1")
    suspend fun getActiveTaskCount(): Int

    @Query("SELECT * FROM schedule_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): ScheduleTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: ScheduleTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<ScheduleTaskEntity>): List<Long>

    @Update
    suspend fun updateTask(task: ScheduleTaskEntity)

    @Delete
    suspend fun deleteTask(task: ScheduleTaskEntity)

    @Query("DELETE FROM schedule_tasks WHERE id = :taskId")
    suspend fun deleteById(taskId: Long)

    @Query("DELETE FROM schedule_tasks")
    suspend fun deleteAll()
}

@Dao
interface CompletionLogDao {
    @Query("SELECT * FROM completion_logs WHERE epochDay = :epochDay ORDER BY scheduledHour ASC, scheduledMinute ASC")
    fun observeLogsForDay(epochDay: Long): Flow<List<CompletionLogEntity>>

    @Query("SELECT * FROM completion_logs WHERE epochDay = :epochDay")
    suspend fun getLogsForDay(epochDay: Long): List<CompletionLogEntity>

    @Query("SELECT * FROM completion_logs WHERE epochDay BETWEEN :startEpochDay AND :endEpochDay ORDER BY epochDay DESC, scheduledHour ASC")
    fun observeLogsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<CompletionLogEntity>>

    @Query("SELECT * FROM completion_logs ORDER BY epochDay DESC, scheduledHour ASC")
    suspend fun getAllLogs(): List<CompletionLogEntity>

    @Query("SELECT * FROM completion_logs WHERE taskId = :taskId AND epochDay = :epochDay LIMIT 1")
    suspend fun getLogForTaskDay(taskId: Long, epochDay: Long): CompletionLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLog(log: CompletionLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<CompletionLogEntity>)

    @Query("UPDATE completion_logs SET status = :status, completedAtMillis = :completedAtMillis WHERE taskId = :taskId AND epochDay = :epochDay")
    suspend fun updateStatus(taskId: Long, epochDay: Long, status: TaskStatus, completedAtMillis: Long?)

    @Query("DELETE FROM completion_logs")
    suspend fun deleteAll()
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM routine_templates ORDER BY createdAtMillis ASC")
    fun observeTemplates(): Flow<List<RoutineTemplateEntity>>

    @Query("SELECT * FROM routine_templates ORDER BY createdAtMillis ASC")
    suspend fun getAllTemplates(): List<RoutineTemplateEntity>

    @Query("SELECT COUNT(*) FROM routine_templates")
    suspend fun getTemplateCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: RoutineTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplates(templates: List<RoutineTemplateEntity>)

    @Delete
    suspend fun deleteTemplate(template: RoutineTemplateEntity)

    @Query("DELETE FROM routine_templates")
    suspend fun deleteAll()
}
