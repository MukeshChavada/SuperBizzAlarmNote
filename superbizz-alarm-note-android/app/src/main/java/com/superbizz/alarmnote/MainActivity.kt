package com.superbizz.alarmnote

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.db.TaskJsonCodec
import com.superbizz.alarmnote.ui.MainViewModel
import com.superbizz.alarmnote.ui.TaskDraft
import com.superbizz.alarmnote.ui.components.TaskEditorSheet
import com.superbizz.alarmnote.ui.screens.HistoryScreen
import com.superbizz.alarmnote.ui.screens.RoutinesScreen
import com.superbizz.alarmnote.ui.screens.SettingsProScreen
import com.superbizz.alarmnote.ui.screens.TodayScreen
import com.superbizz.alarmnote.ui.theme.AmberAccent
import com.superbizz.alarmnote.ui.theme.SuperbizzTheme
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SuperbizzTheme {
                SuperbizzRootApp(
                    viewModel = viewModel,
                    onPurchasePro = { viewModel.launchProPurchase(this) }
                )
            }
        }
    }
}

private enum class BottomTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Default.CalendarToday),
    ROUTINES("Routines", Icons.AutoMirrored.Filled.ListAlt),
    HISTORY("History", Icons.Default.History),
    SETTINGS("Pro & Settings", Icons.Default.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuperbizzRootApp(
    viewModel: MainViewModel,
    onPurchasePro: () -> Unit
) {
    val todayItems by viewModel.todayItems.collectAsState()
    val allTasks by viewModel.allTasks.collectAsState()
    val templates by viewModel.templates.collectAsState()
    val entitlement by viewModel.entitlement.collectAsState()
    val prefs by viewModel.prefsState.collectAsState()
    val billingState by viewModel.billingState.collectAsState()
    val recentLogs by viewModel.recentLogs.collectAsState()
    val selectedHistoryDay by viewModel.selectedHistoryEpochDay.collectAsState()
    val showUpgradePrompt by viewModel.showUpgradePrompt.collectAsState()

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var activeEditorDraft by remember { mutableStateOf<TaskDraft?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val openNewEditor = {
        if (!entitlement.canCreateNewActiveTask) {
            viewModel.openUpgradePrompt()
        } else {
            val nextHour = (LocalTime.now().hour + 1) % 24
            activeEditorDraft = TaskDraft(hour = nextHour, minute = 0)
        }
    }

    val openEditTask: (ScheduleTaskEntity) -> Unit = { task ->
        activeEditorDraft = TaskDraft(
            id = task.id,
            title = task.title,
            note = task.note,
            checklist = TaskJsonCodec.decodeChecklist(task.checklistJson),
            category = task.category,
            hour = task.hour,
            minute = task.minute,
            durationMinutes = task.durationMinutes,
            preAlertMinutes = task.preAlertMinutes,
            repeatRule = task.repeatRule,
            customDaysMask = task.customDaysMask,
            alertMode = task.alertMode,
            quickLinkUrl = task.quickLinkUrl,
            isEnabled = task.isEnabled
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Superbizz Alarm Note") }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (selectedTabIndex == 0 || selectedTabIndex == 1) {
                FloatingActionButton(
                    onClick = openNewEditor,
                    containerColor = AmberAccent
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Alarm")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                BottomTab.entries.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            when (BottomTab.entries[selectedTabIndex]) {
                BottomTab.TODAY -> TodayScreen(
                    items = todayItems,
                    todayShiftMinutes = if (prefs.dailyShiftEpochDay == java.time.LocalDate.now().toEpochDay()) {
                        prefs.dailyShiftMinutes
                    } else {
                        0
                    },
                    permissionBannerDismissed = prefs.permissionBannerDismissed,
                    starterTemplates = templates,
                    onToggleDone = { viewModel.toggleTodayDone(it) },
                    onToggleChecklistItem = { taskId, stepId ->
                        viewModel.toggleChecklistItem(taskId, stepId)
                    },
                    onEditTask = openEditTask,
                    onSnoozeTask = { id, mins -> viewModel.snoozeTaskNow(id, mins) },
                    onSkipTask = { id -> viewModel.skipTaskToday(id) },
                    onDeleteTask = { viewModel.deleteTask(it) },
                    onShiftToday = { viewModel.shiftToday(it) },
                    onResetShift = { viewModel.resetTodayShift() },
                    onAddClick = openNewEditor,
                    onApplyTemplate = { viewModel.applyTemplate(it) },
                    onDismissPermissionBanner = { viewModel.dismissPermissionBanner() }
                )

                BottomTab.ROUTINES -> RoutinesScreen(
                    allTasks = allTasks,
                    templates = templates,
                    entitlement = entitlement,
                    onToggleTaskEnabled = { viewModel.toggleTaskEnabled(it) },
                    onEditTask = openEditTask,
                    onDeleteTask = { viewModel.deleteTask(it) },
                    onApplyTemplate = { viewModel.applyTemplate(it) },
                    onSaveTemplate = { name, desc -> viewModel.saveCurrentAsTemplate(name, desc) },
                    onDeleteTemplate = { viewModel.deleteTemplate(it) },
                    onOpenPro = { viewModel.openUpgradePrompt() }
                )

                BottomTab.HISTORY -> HistoryScreen(
                    recentLogs = recentLogs,
                    selectedEpochDay = selectedHistoryDay,
                    onSelectDay = { viewModel.selectHistoryDay(it) }
                )

                BottomTab.SETTINGS -> SettingsProScreen(
                    entitlement = entitlement,
                    billingState = billingState,
                    prefs = prefs,
                    onUpgradePro = { activity -> viewModel.launchProPurchase(activity) },
                    onRestorePurchase = { viewModel.restoreProPurchases() },
                    onSetDefaultSnooze = { viewModel.setDefaultSnooze(it) },
                    onToggleEodReview = { enabled ->
                        viewModel.setEndOfDayReview(enabled, prefs.endOfDayHour, prefs.endOfDayMinute)
                    },
                    onTestAlarmNow = { viewModel.triggerDiagnosticTestAlarm() },
                    onExportBackupJson = { viewModel.exportBackupJson() },
                    onImportBackupJson = { json, replace -> viewModel.importBackupJson(json, replace) }
                )
            }
        }
    }

    activeEditorDraft?.let { draft ->
        TaskEditorSheet(
            initialDraft = draft,
            canUseProFeatures = entitlement.canUseProFeatures,
            onDismiss = { activeEditorDraft = null },
            onRequestPro = { viewModel.openUpgradePrompt() },
            onSave = { updatedDraft ->
                viewModel.saveTask(updatedDraft) {
                    activeEditorDraft = null
                }
            }
        )
    }

    if (showUpgradePrompt) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissUpgradePrompt() },
            title = { Text("Unlock Superbizz Pro") },
            text = {
                Text(
                    "Your 14-day Pro trial covers unlimited tasks, templates, early pre-alerts, and voice alarms. On the free plan, up to 5 active tasks stay active forever. Unlock full Pro for ${billingState.formattedPrice} — no serial keys needed."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissUpgradePrompt()
                        onPurchasePro()
                    }
                ) {
                    Text("Subscribe ${billingState.formattedPrice}")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissUpgradePrompt() }) {
                    Text("Not Now")
                }
            }
        )
    }
}
