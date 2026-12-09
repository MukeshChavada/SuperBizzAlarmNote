package com.superbizz.alarmnote.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.ChecklistItem
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.data.model.TaskStatus
import com.superbizz.alarmnote.data.model.TemplateTaskSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class DbConverters {
    @TypeConverter
    fun fromCategory(value: TaskCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): TaskCategory =
        TaskCategory.entries.firstOrNull { it.name == value } ?: TaskCategory.WORK

    @TypeConverter
    fun fromAlertMode(value: AlertMode): String = value.name

    @TypeConverter
    fun toAlertMode(value: String): AlertMode =
        AlertMode.entries.firstOrNull { it.name == value } ?: AlertMode.SOUND_AND_POPUP

    @TypeConverter
    fun fromRepeatRule(value: RepeatRule): String = value.name

    @TypeConverter
    fun toRepeatRule(value: String): RepeatRule =
        RepeatRule.entries.firstOrNull { it.name == value } ?: RepeatRule.DAILY

    @TypeConverter
    fun fromTaskStatus(value: TaskStatus): String = value.name

    @TypeConverter
    fun toTaskStatus(value: String): TaskStatus =
        TaskStatus.entries.firstOrNull { it.name == value } ?: TaskStatus.PENDING
}

@Database(
    entities = [
        ScheduleTaskEntity::class,
        CompletionLogEntity::class,
        RoutineTemplateEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(DbConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun completionLogDao(): CompletionLogDao
    abstract fun templateDao(): TemplateDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "superbizz_alarm_note.db"
                ).build().also { instance = it }
            }
        }
    }
}

object TaskJsonCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun decodeChecklist(raw: String): List<ChecklistItem> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<ChecklistItem>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeChecklist(items: List<ChecklistItem>): String = json.encodeToString(items)

    fun checklistFromTexts(texts: List<String>): List<ChecklistItem> =
        texts.filter { it.isNotBlank() }.map {
            ChecklistItem(id = UUID.randomUUID().toString(), text = it.trim(), isChecked = false)
        }

    fun decodeTemplateTasks(raw: String): List<TemplateTaskSpec> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<TemplateTaskSpec>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeTemplateTasks(items: List<TemplateTaskSpec>): String = json.encodeToString(items)
}

object StarterTemplates {
    fun builtInTemplates(): List<RoutineTemplateEntity> {
        val creatorRoutine = listOf(
            TemplateTaskSpec(
                title = "Script & Thumbnail Prep",
                note = "Write video hook, outline 3 key points, and design clickable thumbnail.",
                checklistTexts = listOf("Check topic demand", "Write short intro hook", "Create thumbnail draft"),
                category = TaskCategory.CREATOR,
                hour = 9,
                minute = 30,
                durationMinutes = 60,
                repeatRule = RepeatRule.WEEKDAYS,
                customDaysMask = DayOfWeekMask.WEEKDAYS,
                alertMode = AlertMode.SOUND_AND_POPUP
            ),
            TemplateTaskSpec(
                title = "YouTube Video Upload & SEO",
                note = "Upload final MP4, add title, description, tags, end screen, and schedule publish.",
                checklistTexts = listOf("Verify audio levels", "Upload thumbnail", "Add tags & cards", "Schedule premiere/publish"),
                category = TaskCategory.CREATOR,
                hour = 14,
                minute = 0,
                durationMinutes = 45,
                preAlertMinutes = 10,
                repeatRule = RepeatRule.WEEKDAYS,
                customDaysMask = DayOfWeekMask.WEEKDAYS,
                alertMode = AlertMode.SOUND_AND_POPUP,
                quickLinkUrl = "https://studio.youtube.com"
            ),
            TemplateTaskSpec(
                title = "Pick Up Kids from School",
                note = "Save computer work, grab keys and water bottle before leaving.",
                checklistTexts = listOf("Save open files", "Lock PC"),
                category = TaskCategory.PERSONAL,
                hour = 16,
                minute = 15,
                durationMinutes = 30,
                preAlertMinutes = 15,
                repeatRule = RepeatRule.WEEKDAYS,
                customDaysMask = DayOfWeekMask.WEEKDAYS,
                alertMode = AlertMode.PERSISTENT_ALARM
            )
        )

        val codingJobRoutine = listOf(
            TemplateTaskSpec(
                title = "Deep Coding Block",
                note = "Build priority feature or bug fix without social media distractions.",
                checklistTexts = listOf("Review today's top issue", "Write code & unit tests", "Commit changes"),
                category = TaskCategory.CODING,
                hour = 10,
                minute = 0,
                durationMinutes = 90,
                repeatRule = RepeatRule.WEEKDAYS,
                customDaysMask = DayOfWeekMask.WEEKDAYS,
                alertMode = AlertMode.VISUAL_SILENT
            ),
            TemplateTaskSpec(
                title = "Job Applications & Follow-ups",
                note = "Apply to 5 tailored roles, update resume keywords, and reply to recruiter messages.",
                checklistTexts = listOf("Check LinkedIn & job alerts", "Submit 5 applications", "Log applied roles"),
                category = TaskCategory.WORK,
                hour = 15,
                minute = 0,
                durationMinutes = 45,
                preAlertMinutes = 5,
                repeatRule = RepeatRule.WEEKDAYS,
                customDaysMask = DayOfWeekMask.WEEKDAYS,
                alertMode = AlertMode.SOUND_AND_POPUP,
                quickLinkUrl = "https://www.linkedin.com/jobs"
            ),
            TemplateTaskSpec(
                title = "Evening Wrap-up & Tomorrow Plan",
                note = "Review completed tickmarks and queue tomorrow's top 3 tasks.",
                category = TaskCategory.WORK,
                hour = 19,
                minute = 30,
                durationMinutes = 15,
                repeatRule = RepeatRule.DAILY,
                customDaysMask = DayOfWeekMask.ALL_DAYS,
                alertMode = AlertMode.VOICE_TTS
            )
        )

        return listOf(
            RoutineTemplateEntity(
                name = "YouTube Creator & Family Day",
                description = "Script prep, YouTube upload checklist, and school pickup alarm.",
                tasksJson = TaskJsonCodec.encodeTemplateTasks(creatorRoutine)
            ),
            RoutineTemplateEntity(
                name = "Coding & Job Apply Focus",
                description = "Distraction-free coding sprint, daily job applications, and wrap-up.",
                tasksJson = TaskJsonCodec.encodeTemplateTasks(codingJobRoutine)
            )
        )
    }
}
