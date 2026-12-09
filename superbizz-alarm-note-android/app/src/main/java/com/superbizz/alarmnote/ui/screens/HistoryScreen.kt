package com.superbizz.alarmnote.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.superbizz.alarmnote.alarm.NextTriggerCalculator
import com.superbizz.alarmnote.data.db.CompletionLogEntity
import com.superbizz.alarmnote.data.model.TaskStatus
import com.superbizz.alarmnote.ui.theme.AmberAccent
import com.superbizz.alarmnote.ui.theme.EmeraldDone
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun HistoryScreen(
    recentLogs: List<CompletionLogEntity>,
    selectedEpochDay: Long,
    onSelectDay: (Long) -> Unit
) {
    val today = remember { LocalDate.now() }
    val last14Days = remember(today) {
        (0L..13L).map { offset -> today.minusDays(offset) }
    }

    val logsByDay = remember(recentLogs) { recentLogs.groupBy { it.epochDay } }
    val last7EpochStart = today.minusDays(6).toEpochDay()
    val weekLogs = remember(recentLogs, last7EpochStart) {
        recentLogs.filter { it.epochDay >= last7EpochStart }
    }
    val weekDone = weekLogs.count {
        it.status == TaskStatus.DONE_ON_TIME || it.status == TaskStatus.DONE_LATE
    }
    val weekOnTime = weekLogs.count { it.status == TaskStatus.DONE_ON_TIME }
    val weekPct = if (weekLogs.isEmpty()) 0 else (weekDone * 100) / weekLogs.size

    val streakDays = remember(logsByDay, today) {
        var streak = 0
        for (offset in 0L..29L) {
            val dayLogs = logsByDay[today.minusDays(offset).toEpochDay()].orEmpty()
            val hasCompleted = dayLogs.any {
                it.status == TaskStatus.DONE_ON_TIME || it.status == TaskStatus.DONE_LATE
            }
            if (hasCompleted) streak++ else if (offset > 0L) break
        }
        streak
    }

    val selectedLogs = logsByDay[selectedEpochDay].orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Tickmark History & Consistency",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatColumn("7-Day Rate", "$weekPct%")
                    StatColumn("On Time", "$weekOnTime")
                    StatColumn("Active Streak", "${streakDays}d")
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(last14Days, key = { it.toEpochDay() }) { date ->
                    val epoch = date.toEpochDay()
                    val isSelected = epoch == selectedEpochDay
                    val dayLogs = logsByDay[epoch].orEmpty()
                    val doneCount = dayLogs.count {
                        it.status == TaskStatus.DONE_ON_TIME || it.status == TaskStatus.DONE_LATE
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        tonalElevation = if (isSelected) 4.dp else 1.dp,
                        modifier = Modifier.clickable { onSelectDay(epoch) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = date.format(DateTimeFormatter.ofPattern("EEE")),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = date.dayOfMonth.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            doneCount > 0 -> EmeraldDone
                                            dayLogs.isNotEmpty() -> AmberAccent
                                            else -> Color.LightGray.copy(alpha = 0.4f)
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        }

        item {
            val selectedLabel = LocalDate.ofEpochDay(selectedEpochDay)
                .format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
            Text(
                text = "Log for $selectedLabel",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (selectedLogs.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Text(
                        text = "No tickmark activity recorded on this date.",
                        modifier = Modifier.padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(selectedLogs, key = { it.id }) { log ->
                val isDone = log.status == TaskStatus.DONE_ON_TIME || log.status == TaskStatus.DONE_LATE
                Card(shape = RoundedCornerShape(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when {
                                isDone -> Icons.Default.CheckCircle
                                log.status == TaskStatus.SKIPPED -> Icons.Default.Close
                                else -> Icons.Default.Schedule
                            },
                            contentDescription = null,
                            tint = when {
                                isDone -> EmeraldDone
                                log.status == TaskStatus.SNOOZED -> AmberAccent
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = log.taskTitleSnapshot,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${NextTriggerCalculator.formatTime12h(log.scheduledHour, log.scheduledMinute)} • ${log.status.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (log.snoozeCount > 0) {
                            Text(
                                text = "Snoozed ${log.snoozeCount}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
        )
    }
}
