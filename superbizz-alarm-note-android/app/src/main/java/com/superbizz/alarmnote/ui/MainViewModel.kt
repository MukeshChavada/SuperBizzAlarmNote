package com.superbizz.alarmnote.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.superbizz.alarmnote.SuperbizzApp
import com.superbizz.alarmnote.billing.BillingUiState
import com.superbizz.alarmnote.billing.EntitlementState
import com.superbizz.alarmnote.billing.PlayBillingManager
import com.superbizz.alarmnote.data.DailyTaskItem
import com.superbizz.alarmnote.data.db.CompletionLogEntity
import com.superbizz.alarmnote.data.db.RoutineTemplateEntity
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.db.TaskJsonCodec
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.ChecklistItem
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.data.model.TaskStatus
import com.superbizz.alarmnote.data.prefs.AppPrefsSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class TaskDraft(
    val id: Long = 0L,
    val title: String = "",
    val note: String = "",
    val checklist: List<ChecklistItem> = emptyList(),
    val category: TaskCategory = TaskCategory.WORK,
    val hour: Int = 9,
    val minute: Int = 0,
    val durationMinutes: Int = 30,
    val preAlertMinutes: Int = 0,
    val repeatRule: RepeatRule = RepeatRule.DAILY,
    val customDaysMask: Int = DayOfWeekMask.WEEKDAYS,
    val alertMode: AlertMode = AlertMode.SOUND_AND_POPUP,
    val quickLinkUrl: String = "",
    val isEnabled: Boolean = true
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SuperbizzApp
    val repository = app.repository
    private val billingManager = PlayBillingManager(application, repository.prefs)

    private val todayEpochDay: Long = LocalDate.now().toEpochDay()

    val todayItems: StateFlow<List<DailyTaskItem>> = repository.observeTodayItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTasks: StateFlow<List<ScheduleTaskEntity>> = repository.observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val templates: StateFlow<List<RoutineTemplateEntity>> = repository.observeTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val entitlement: StateFlow<EntitlementState> = repository.observeEntitlement()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            EntitlementState(
                isProSubscribed = false,
                isTrialActive = true,
                trialDaysRemaining = 14,
                activeTaskCount = 0
            )
        )

    val prefsState: StateFlow<AppPrefsSnapshot> = repository.prefs.state

    val billingState: StateFlow<BillingUiState> = billingManager.uiState

    val recentLogs: StateFlow<List<CompletionLogEntity>> = repository.observeLogsInRange(
        startEpochDay = todayEpochDay - 29,
        endEpochDay = todayEpochDay
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedHistoryEpochDay = MutableStateFlow(todayEpochDay)
    val selectedHistoryEpochDay: StateFlow<Long> = _selectedHistoryEpochDay.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>()
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    private val _showUpgradePrompt = MutableStateFlow(false)
    val showUpgradePrompt: StateFlow<Boolean> = _showUpgradePrompt.asStateFlow()

    init {
        billingManager.connectAndVerify()
    }

    fun dismissUpgradePrompt() {
        _showUpgradePrompt.value = false
    }

    fun openUpgradePrompt() {
        _showUpgradePrompt.value = true
    }

    fun selectHistoryDay(epochDay: Long) {
        _selectedHistoryEpochDay.value = epochDay
    }

    fun saveTask(draft: TaskDraft, onSuccess: () -> Unit) {
        viewModelScope.launch {
            val isNewActiveTask = draft.id == 0L && draft.isEnabled
            val currentEntitlement = repository.getEntitlementNow()
            if (isNewActiveTask && !currentEntitlement.canCreateNewActiveTask) {
                _showUpgradePrompt.value = true
                _snackbarEvents.emit("Free plan supports up to 5 active tasks. Unlock Pro for $2/year.")
                return@launch
            }

            val existing = if (draft.id > 0L) repository.getTaskById(draft.id) else null
            val entity = ScheduleTaskEntity(
                id = draft.id,
                title = draft.title.trim(),
                note = draft.note.trim(),
                checklistJson = TaskJsonCodec.encodeChecklist(draft.checklist),
                category = draft.category,
                hour = draft.hour,
                minute = draft.minute,
                durationMinutes = draft.durationMinutes,
                preAlertMinutes = draft.preAlertMinutes,
                repeatRule = draft.repeatRule,
                customDaysMask = draft.customDaysMask,
                oneTimeEpochDay = if (draft.repeatRule == RepeatRule.ONCE) {
                    existing?.oneTimeEpochDay ?: LocalDate.now().toEpochDay()
                } else {
                    null
                },
                alertMode = draft.alertMode,
                quickLinkUrl = draft.quickLinkUrl.trim(),
                isEnabled = draft.isEnabled,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
            )
            repository.saveTask(entity)
            _snackbarEvents.emit(if (draft.id == 0L) "Alarm task added" else "Alarm task updated")
            onSuccess()
        }
    }

    fun deleteTask(task: ScheduleTaskEntity) {
        viewModelScope.launch {
            repository.deleteTask(task)
            _snackbarEvents.emit("Deleted '${task.title}'")
        }
    }

    fun toggleTaskEnabled(task: ScheduleTaskEntity) {
        viewModelScope.launch {
            if (!task.isEnabled) {
                val currentEntitlement = repository.getEntitlementNow()
                if (!currentEntitlement.canCreateNewActiveTask) {
                    _showUpgradePrompt.value = true
                    _snackbarEvents.emit("Free plan limit (5 active tasks) reached.")
                    return@launch
                }
            }
            repository.toggleTaskEnabled(task)
        }
    }

    fun toggleTodayDone(item: DailyTaskItem) {
        viewModelScope.launch {
            val isDone = item.status == TaskStatus.DONE_ON_TIME || item.status == TaskStatus.DONE_LATE
            if (isDone) {
                repository.resetTaskPendingForToday(item.task.id)
            } else {
                repository.markTaskDone(item.task.id)
            }
        }
    }

    fun snoozeTaskNow(taskId: Long, minutes: Int) {
        viewModelScope.launch {
            repository.markTaskSnoozed(taskId, minutes)
            _snackbarEvents.emit("Snoozed for $minutes minutes")
        }
    }

    fun skipTaskToday(taskId: Long) {
        viewModelScope.launch {
            repository.markTaskSkipped(taskId)
            _snackbarEvents.emit("Marked skipped for today")
        }
    }

    fun toggleChecklistItem(taskId: Long, itemId: String) {
        viewModelScope.launch {
            repository.toggleChecklistItem(taskId, itemId)
        }
    }

    fun shiftToday(deltaMinutes: Int) {
        viewModelScope.launch {
            repository.shiftTodaySchedule(deltaMinutes)
            val totalShift = repository.prefs.getTodayShiftMinutes()
            val label = if (totalShift >= 0) "+${totalShift}m" else "${totalShift}m"
            _snackbarEvents.emit("Today's schedule shifted ($label)")
        }
    }

    fun resetTodayShift() {
        viewModelScope.launch {
            repository.resetTodayShift()
            _snackbarEvents.emit("Today's schedule restored to normal times")
        }
    }

    fun applyTemplate(template: RoutineTemplateEntity) {
        viewModelScope.launch {
            val added = repository.applyTemplate(template)
            if (added == 0) {
                _showUpgradePrompt.value = true
                _snackbarEvents.emit("Free 5-task limit reached. Upgrade to Pro to load full routines.")
            } else {
                _snackbarEvents.emit("Loaded $added alarm tasks from '${template.name}'")
            }
        }
    }

    fun saveCurrentAsTemplate(name: String, description: String) {
        viewModelScope.launch {
            if (!entitlement.value.canUseProFeatures) {
                _showUpgradePrompt.value = true
                return@launch
            }
            repository.saveCurrentScheduleAsTemplate(name, description)
            _snackbarEvents.emit("Saved routine template '$name'")
        }
    }

    fun deleteTemplate(template: RoutineTemplateEntity) {
        viewModelScope.launch {
            repository.deleteTemplate(template)
            _snackbarEvents.emit("Deleted template '${template.name}'")
        }
    }

    fun triggerDiagnosticTestAlarm() {
        viewModelScope.launch {
            repository.scheduler.scheduleDiagnosticTestAlarm(delaySeconds = 5)
            _snackbarEvents.emit("Test alarm will ring in 5 seconds...")
        }
    }

    fun setDefaultSnooze(minutes: Int) {
        repository.prefs.setDefaultSnoozeMinutes(minutes)
    }

    fun setEndOfDayReview(enabled: Boolean, hour: Int, minute: Int) {
        viewModelScope.launch {
            repository.prefs.setEndOfDayReview(enabled, hour, minute)
            repository.rescheduleAllAlarms()
        }
    }

    fun dismissPermissionBanner() {
        repository.prefs.setPermissionBannerDismissed(true)
    }

    fun launchProPurchase(activity: Activity) {
        billingManager.launchYearlySubscription(activity)
    }

    fun restoreProPurchases() {
        billingManager.restorePurchases()
    }

    suspend fun exportBackupJson(): String = repository.backupManager.exportJson()

    fun importBackupJson(rawJson: String, replaceExisting: Boolean) {
        viewModelScope.launch {
            runCatching {
                repository.backupManager.importJson(rawJson, replaceExisting)
            }.onSuccess { importedCount ->
                repository.rescheduleAllAlarms()
                _snackbarEvents.emit("Imported $importedCount alarm tasks successfully")
            }.onFailure { err ->
                _snackbarEvents.emit("Import failed: ${err.localizedMessage ?: "Invalid JSON file"}")
            }
        }
    }

    override fun onCleared() {
        billingManager.endConnection()
        super.onCleared()
    }
}
