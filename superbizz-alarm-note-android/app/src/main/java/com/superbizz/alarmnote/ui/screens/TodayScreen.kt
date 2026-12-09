package com.superbizz.alarmnote.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.superbizz.alarmnote.alarm.AlarmScheduler
import com.superbizz.alarmnote.alarm.NextTriggerCalculator
import com.superbizz.alarmnote.data.DailyTaskItem
import com.superbizz.alarmnote.data.db.RoutineTemplateEntity
import com.superbizz.alarmnote.data.db.ScheduleTaskEntity
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.TaskStatus
import com.superbizz.alarmnote.ui.components.categoryAccentColor
import com.superbizz.alarmnote.ui.components.openAppDetailsSettings
import com.superbizz.alarmnote.ui.components.openExactAlarmSettings
import com.superbizz.alarmnote.ui.components.openExternalUrl
import com.superbizz.alarmnote.ui.theme.AmberAccent
import com.superbizz.alarmnote.ui.theme.EmeraldDone
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
fun TodayScreen(
    items: List<DailyTaskItem>,
    todayShiftMinutes: Int,
    permissionBannerDismissed: Boolean,
    starterTemplates: List<RoutineTemplateEntity>,
    onToggleDone: (DailyTaskItem) -> Unit,
    onToggleChecklistItem: (Long, String) -> Unit,
    onEditTask: (ScheduleTaskEntity) -> Unit,
    onSnoozeTask: (Long, Int) -> Unit,
    onSkipTask: (Long) -> Unit,
    onDeleteTask: (ScheduleTaskEntity) -> Unit,
    onShiftToday: (Int) -> Unit,
    onResetShift: () -> Unit,
    onAddClick: () -> Unit,
    onApplyTemplate: (RoutineTemplateEntity) -> Unit,
    onDismissPermissionBanner: () -> Unit
) {
    val context = LocalContext.current
    val scheduler = remember { AlarmScheduler(context) }

    var hasNotifPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted
    }

    val canExactAlarm = scheduler.canScheduleExactAlarms()
    val showSetupBanner = !hasNotifPermission || !canExactAlarm || !permissionBannerDismissed

    val activeItems = items.filter { it.task.isEnabled || it.status != TaskStatus.PENDING }
    val doneCount = activeItems.count {
        it.status == TaskStatus.DONE_ON_TIME || it.status == TaskStatus.DONE_LATE
    }
    val totalCount = activeItems.size
    val progress = if (totalCount == 0) 0f else doneCount.toFloat() / totalCount.toFloat()

    val now = ZonedDateTime.now()
    val nextUp = activeItems
        .filter { it.status == TaskStatus.PENDING || it.status == TaskStatus.SNOOZED }
        .mapNotNull { item ->
            val trigger = NextTriggerCalculator.findNextMainTrigger(
                task = item.task,
                now = now,
                todayShiftMinutes = todayShiftMinutes,
                alreadyHandledToday = false
            )
            if (trigger != null) item to trigger else null
        }
        .minByOrNull { it.second }

    val todayFormatted = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (showSetupBanner) {
            item {
                PermissionSetupCard(
                    hasNotification = hasNotifPermission,
                    hasExactAlarm = canExactAlarm,
                    onAllowNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onAllowExactAlarm = { openExactAlarmSettings(context) },
                    onOpenBattery = { openAppDetailsSettings(context) },
                    onDismiss = onDismissPermissionBanner
                )
            }
        }

        item {
            TodaySummaryCard(
                dateLabel = todayFormatted,
                doneCount = doneCount,
                totalCount = totalCount,
                progress = progress,
                nextUpTitle = nextUp?.first?.task?.title,
                nextUpCountdown = nextUp?.let { NextTriggerCalculator.formatRemainingDuration(now, it.second) },
                todayShiftMinutes = todayShiftMinutes,
                onShiftToday = onShiftToday,
                onResetShift = onResetShift
            )
        }

        if (activeItems.isEmpty()) {
            item {
                EmptyTodayCard(
                    starterTemplates = starterTemplates,
                    onAddClick = onAddClick,
                    onApplyTemplate = onApplyTemplate
                )
            }
        } else {
            items(activeItems, key = { it.task.id }) { item ->
                DailyTaskCard(
                    item = item,
                    todayShiftMinutes = todayShiftMinutes,
                    onToggleDone = { onToggleDone(item) },
                    onToggleChecklist = { stepId -> onToggleChecklistItem(item.task.id, stepId) },
                    onEdit = { onEditTask(item.task) },
                    onSnooze = { mins -> onSnoozeTask(item.task.id, mins) },
                    onSkip = { onSkipTask(item.task.id) },
                    onDelete = { onDeleteTask(item.task) },
                    onOpenLink = { url -> openExternalUrl(context, url) }
                )
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun PermissionSetupCard(
    hasNotification: Boolean,
    hasExactAlarm: Boolean,
    onAllowNotification: () -> Unit,
    onAllowExactAlarm: () -> Unit,
    onOpenBattery: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Make Alarms 100% Reliable",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (hasNotification && hasExactAlarm) {
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
            Text(
                text = "Allow exact alarms, notifications, and set Battery to Unrestricted so Android never silences your work reminders.",
                style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasNotification) {
                    Button(onClick = onAllowNotification) { Text("Notifications") }
                }
                if (!hasExactAlarm) {
                    Button(onClick = onAllowExactAlarm) { Text("Exact Alarm") }
                }
                OutlinedButton(onClick = onOpenBattery) { Text("Battery Settings") }
            }
        }
    }
}

@Composable
private fun TodaySummaryCard(
    dateLabel: String,
    doneCount: Int,
    totalCount: Int,
    progress: Float,
    nextUpTitle: String?,
    nextUpCountdown: String?,
    todayShiftMinutes: Int,
    onShiftToday: (Int) -> Unit,
    onResetShift: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                    )
                    Text(
                        text = "$doneCount / $totalCount Tasks Done",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                if (todayShiftMinutes != 0) {
                    Surface(
                        color = AmberAccent,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.clickable { onResetShift() }
                    ) {
                        val prefix = if (todayShiftMinutes > 0) "+" else ""
                        Text(
                            text = "Shifted ${prefix}${todayShiftMinutes}m (Reset)",
                            color = Color(0xFF0F172A),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = EmeraldDone,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
            )

            if (nextUpTitle != null && nextUpCountdown != null) {
                Text(
                    text = "Next up: $nextUpTitle ($nextUpCountdown)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Running late?",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                )
                AssistChip(
                    onClick = { onShiftToday(15) },
                    label = { Text("+15m Today") }
                )
                AssistChip(
                    onClick = { onShiftToday(30) },
                    label = { Text("+30m Today") }
                )
            }
        }
    }
}

@Composable
private fun EmptyTodayCard(
    starterTemplates: List<RoutineTemplateEntity>,
    onAddClick: () -> Unit,
    onApplyTemplate: (RoutineTemplateEntity) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = AmberAccent,
                modifier = Modifier.size(44.dp)
            )
            Text(
                text = "Your Today Timeline Is Empty",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Add your step-by-step work & life alarms, or load a starter routine below.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onAddClick) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add First Work Alarm")
            }
            starterTemplates.forEach { template ->
                OutlinedButton(
                    onClick = { onApplyTemplate(template) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Load: ${template.name}")
                }
            }
        }
    }
}

@Composable
private fun DailyTaskCard(
    item: DailyTaskItem,
    todayShiftMinutes: Int,
    onToggleDone: () -> Unit,
    onToggleChecklist: (String) -> Unit,
    onEdit: () -> Unit,
    onSnooze: (Int) -> Unit,
    onSkip: () -> Unit,
    onDelete: () -> Unit,
    onOpenLink: (String) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isDone = item.status == TaskStatus.DONE_ON_TIME || item.status == TaskStatus.DONE_LATE
    val isSkipped = item.status == TaskStatus.SKIPPED
    val categoryColor = categoryAccentColor(item.task.category)
    val timeText = NextTriggerCalculator.formatTime12h(item.effectiveHour, item.effectiveMinute)

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDone || isSkipped) {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDone) 0.dp else 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isDone -> EmeraldDone
                            item.status == TaskStatus.SNOOZED -> AmberAccent.copy(alpha = 0.25f)
                            else -> categoryColor.copy(alpha = 0.14f)
                        }
                    )
                    .clickable { onToggleDone() },
                contentAlignment = Alignment.Center
            ) {
                if (isDone) {
                    Icon(Icons.Default.Check, contentDescription = "Done", tint = Color.White)
                } else {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(
                                if (item.status == TaskStatus.SNOOZED) AmberAccent else Color.Transparent
                            )
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else categoryColor
                    )
                    if (todayShiftMinutes != 0) {
                        Text(
                            text = "(was ${NextTriggerCalculator.formatTime12h(item.task.hour, item.task.minute)})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = categoryColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = item.task.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = categoryColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = item.task.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (isDone || isSkipped) TextDecoration.LineThrough else TextDecoration.None
                )

                if (item.task.note.isNotBlank()) {
                    Text(
                        text = item.task.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (item.checklist.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        item.checklist.forEach { step ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onToggleChecklist(step.id) }
                                    .padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (step.isChecked) {
                                        Icons.Default.CheckBox
                                    } else {
                                        Icons.Default.CheckBoxOutlineBlank
                                    },
                                    contentDescription = null,
                                    tint = if (step.isChecked) EmeraldDone else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = step.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    textDecoration = if (step.isChecked) TextDecoration.LineThrough else TextDecoration.None
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modeIcon = when (item.task.alertMode) {
                        AlertMode.VISUAL_SILENT -> Icons.Default.NotificationsOff
                        AlertMode.VOICE_TTS -> Icons.Default.RecordVoiceOver
                        else -> Icons.Default.Alarm
                    }
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${item.status.label} • ${item.task.durationMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (item.task.quickLinkUrl.isNotBlank()) {
                        AssistChip(
                            onClick = { onOpenLink(item.task.quickLinkUrl) },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            label = { Text("Open Link", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Task options")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Snooze 10m") },
                        onClick = {
                            menuExpanded = false
                            onSnooze(10)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Skip Today") },
                        onClick = {
                            menuExpanded = false
                            onSkip()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
