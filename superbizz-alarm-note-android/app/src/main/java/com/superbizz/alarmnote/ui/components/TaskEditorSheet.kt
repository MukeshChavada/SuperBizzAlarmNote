package com.superbizz.alarmnote.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superbizz.alarmnote.alarm.NextTriggerCalculator
import com.superbizz.alarmnote.data.model.AlertMode
import com.superbizz.alarmnote.data.model.ChecklistItem
import com.superbizz.alarmnote.data.model.DayOfWeekMask
import com.superbizz.alarmnote.data.model.RepeatRule
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.ui.TaskDraft
import java.time.DayOfWeek
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorSheet(
    initialDraft: TaskDraft,
    canUseProFeatures: Boolean,
    onDismiss: () -> Unit,
    onRequestPro: () -> Unit,
    onSave: (TaskDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf(initialDraft.title) }
    var note by remember { mutableStateOf(initialDraft.note) }
    var checklist by remember { mutableStateOf(initialDraft.checklist) }
    var newStepText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(initialDraft.category) }
    var hour by remember { mutableIntStateOf(initialDraft.hour) }
    var minute by remember { mutableIntStateOf(initialDraft.minute) }
    var durationMinutes by remember { mutableIntStateOf(initialDraft.durationMinutes) }
    var preAlertMinutes by remember { mutableIntStateOf(initialDraft.preAlertMinutes) }
    var repeatRule by remember { mutableStateOf(initialDraft.repeatRule) }
    var customDaysMask by remember { mutableIntStateOf(initialDraft.customDaysMask) }
    var alertMode by remember { mutableStateOf(initialDraft.alertMode) }
    var quickLinkUrl by remember { mutableStateOf(initialDraft.quickLinkUrl) }
    var showTimePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (initialDraft.id == 0L) "New Schedule Alarm" else "Edit Schedule Alarm",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Task Title*") },
                placeholder = { Text("e.g., Upload YouTube Video / Pick up kids") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showTimePicker = true },
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AccessTime, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Alarm Time", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = NextTriggerCalculator.formatTime12h(hour, minute),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = "Change",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Work Note (Shown When Alarm Rings)") },
                placeholder = { Text("Describe what needs to be done and any important details...") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Step Checklist (Optional)", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newStepText,
                    onValueChange = { newStepText = it },
                    placeholder = { Text("Add a sub-step (e.g., Export thumbnail)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val trimmed = newStepText.trim()
                        if (trimmed.isNotEmpty()) {
                            checklist = checklist + ChecklistItem(
                                id = UUID.randomUUID().toString(),
                                text = trimmed,
                                isChecked = false
                            )
                            newStepText = ""
                        }
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add step")
                }
            }

            checklist.forEach { step ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "• ${step.text}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { checklist = checklist.filterNot { it.id == step.id } }) {
                        Icon(Icons.Default.Close, contentDescription = "Remove step")
                    }
                }
            }

            Text("Category", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.label) }
                    )
                }
            }

            Text("Repeat Schedule", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RepeatRule.entries.forEach { rule ->
                    FilterChip(
                        selected = repeatRule == rule,
                        onClick = { repeatRule = rule },
                        label = { Text(rule.label) }
                    )
                }
            }

            if (repeatRule == RepeatRule.CUSTOM_DAYS) {
                val shortNames = listOf("M", "T", "W", "T", "F", "S", "S")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DayOfWeek.entries.forEachIndexed { idx, day ->
                        val selected = DayOfWeekMask.contains(customDaysMask, day)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                customDaysMask = DayOfWeekMask.withDay(customDaysMask, day, !selected)
                            },
                            label = { Text(shortNames[idx]) }
                        )
                    }
                }
            }

            Text("Early Warning (Pre-Alert)", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0, 5, 10, 15).forEach { mins ->
                    val label = if (mins == 0) "None" else "${mins}m before"
                    FilterChip(
                        selected = preAlertMinutes == mins,
                        onClick = {
                            if (mins > 0 && !canUseProFeatures) {
                                onRequestPro()
                            } else {
                                preAlertMinutes = mins
                            }
                        },
                        label = { Text(label) }
                    )
                }
            }

            Text("Alarm Style", style = MaterialTheme.typography.labelLarge)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AlertMode.entries.forEach { mode ->
                    val lockedVoice = mode == AlertMode.VOICE_TTS && !canUseProFeatures
                    FilterChip(
                        selected = alertMode == mode,
                        onClick = {
                            if (lockedVoice) onRequestPro() else alertMode = mode
                        },
                        label = {
                            Text(
                                if (lockedVoice) "${mode.label} (Pro)" else mode.label
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            OutlinedTextField(
                value = quickLinkUrl,
                onValueChange = { quickLinkUrl = it },
                label = { Text("Quick Work Link (Optional URL)") },
                placeholder = { Text("https://studio.youtube.com") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Expected Duration", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15, 30, 45, 60, 90).forEach { mins ->
                    FilterChip(
                        selected = durationMinutes == mins,
                        onClick = { durationMinutes = mins },
                        label = { Text("${mins}m") }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onSave(
                            initialDraft.copy(
                                title = title.trim(),
                                note = note.trim(),
                                checklist = checklist,
                                category = category,
                                hour = hour,
                                minute = minute,
                                durationMinutes = durationMinutes,
                                preAlertMinutes = preAlertMinutes,
                                repeatRule = repeatRule,
                                customDaysMask = customDaysMask,
                                alertMode = alertMode,
                                quickLinkUrl = quickLinkUrl.trim()
                            )
                        )
                    }
                },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Save Alarm Task", fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = hour,
            initialMinute = minute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        hour = pickerState.hour
                        minute = pickerState.minute
                        showTimePicker = false
                    }
                ) {
                    Text("Set Time")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            },
            text = {
                TimePicker(state = pickerState)
            }
        )
    }
}
