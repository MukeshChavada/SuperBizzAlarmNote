package com.superbizz.alarmnote.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.superbizz.alarmnote.data.ScheduleRepository
import com.superbizz.alarmnote.data.db.TaskJsonCodec
import com.superbizz.alarmnote.data.model.ChecklistItem
import com.superbizz.alarmnote.ui.theme.AmberAccent
import com.superbizz.alarmnote.ui.theme.EmeraldDone
import com.superbizz.alarmnote.ui.theme.SlateSurfaceDark
import com.superbizz.alarmnote.ui.theme.SuperbizzTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * Full-screen lockscreen alarm screen displaying the task title, work note,
 * interactive sub-checklist, quick link launch, and 1-tap Done/Snooze/Skip controls.
 */
class AlarmActivity : ComponentActivity() {

    private lateinit var repository: ScheduleRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = ScheduleRepository(this)
        configureLockscreenVisibility()

        val taskId = intent.getLongExtra(AlarmScheduler.EXTRA_TASK_ID, -1L)
        val initialTitle = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Work Alarm"
        val initialNote = intent.getStringExtra(AlarmScheduler.EXTRA_NOTE) ?: ""
        val initialChecklistJson = intent.getStringExtra(AlarmScheduler.EXTRA_CHECKLIST_JSON) ?: "[]"
        val quickLinkUrl = intent.getStringExtra(AlarmScheduler.EXTRA_QUICK_LINK) ?: ""
        val isTestAlarm = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST_ALARM, false)

        setContent {
            SuperbizzTheme(darkTheme = true) {
                var checklist by remember {
                    mutableStateOf(TaskJsonCodec.decodeChecklist(initialChecklistJson))
                }
                val scope = rememberCoroutineScope()

                AlarmLockScreenContent(
                    title = initialTitle,
                    note = initialNote,
                    checklist = checklist,
                    quickLinkUrl = quickLinkUrl,
                    isTestAlarm = isTestAlarm,
                    onToggleChecklist = { itemId ->
                        checklist = checklist.map {
                            if (it.id == itemId) it.copy(isChecked = !it.isChecked) else it
                        }
                        if (!isTestAlarm && taskId > 0L) {
                            scope.launch {
                                repository.toggleChecklistItem(
                                    taskId = taskId,
                                    itemId = itemId,
                                    epochDay = LocalDate.now().toEpochDay()
                                )
                            }
                        }
                    },
                    onMarkDone = {
                        scope.launch {
                            if (!isTestAlarm && taskId > 0L) {
                                repository.markTaskDone(taskId)
                            }
                            stopAlarmAndClose()
                        }
                    },
                    onSnooze = { mins ->
                        scope.launch {
                            if (!isTestAlarm && taskId > 0L) {
                                repository.markTaskSnoozed(taskId, mins)
                            }
                            stopAlarmAndClose()
                        }
                    },
                    onSkip = {
                        scope.launch {
                            if (!isTestAlarm && taskId > 0L) {
                                repository.markTaskSkipped(taskId)
                            }
                            stopAlarmAndClose()
                        }
                    },
                    onOpenLink = { url ->
                        openExternalLink(url)
                    }
                )
            }
        }
    }

    private fun configureLockscreenVisibility() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            km.requestDismissKeyguard(this, null)
        }
    }

    private fun openExternalLink(rawUrl: String) {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
        }
    }

    private fun stopAlarmAndClose() {
        AlarmForegroundService.stop(this)
        finish()
    }
}

@Composable
private fun AlarmLockScreenContent(
    title: String,
    note: String,
    checklist: List<ChecklistItem>,
    quickLinkUrl: String,
    isTestAlarm: Boolean,
    onToggleChecklist: (String) -> Unit,
    onMarkDone: () -> Unit,
    onSnooze: (Int) -> Unit,
    onSkip: () -> Unit,
    onOpenLink: (String) -> Unit
) {
    val now = remember { LocalTime.now() }
    val timeLabel = remember(now) { NextTriggerCalculator.formatTime12h(now.hour, now.minute) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF0F172A)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(AmberAccent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = AmberAccent,
                        modifier = Modifier.size(40.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (isTestAlarm) "DIAGNOSTIC TEST ALARM" else "SUPERBIZZ WORK ALARM",
                    style = MaterialTheme.typography.labelLarge,
                    color = AmberAccent,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(Modifier.height(20.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = SlateSurfaceDark)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        if (note.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "WHAT TO DO:",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberAccent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color(0xFFE2E8F0),
                                lineHeight = 24.sp
                            )
                        }

                        if (checklist.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "STEP CHECKLIST (${checklist.count { it.isChecked }}/${checklist.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF94A3B8)
                            )
                            Spacer(Modifier.height(8.dp))
                            checklist.forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onToggleChecklist(item.id) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (item.isChecked) {
                                            Icons.Default.CheckBox
                                        } else {
                                            Icons.Default.CheckBoxOutlineBlank
                                        },
                                        contentDescription = null,
                                        tint = if (item.isChecked) EmeraldDone else Color(0xFF94A3B8)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = item.text,
                                        color = if (item.isChecked) Color(0xFF94A3B8) else Color.White,
                                        textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }

                        if (quickLinkUrl.isNotBlank()) {
                            Spacer(Modifier.height(14.dp))
                            OutlinedButton(
                                onClick = { onOpenLink(quickLinkUrl) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Open Work Link")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onMarkDone,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldDone,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isTestAlarm) "Dismiss Test Alarm" else "Mark Task Done",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isTestAlarm) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 15, 30).forEach { mins ->
                            OutlinedButton(
                                onClick = { onSnooze(mins) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    Icons.Default.Snooze,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("${mins}m")
                            }
                        }
                    }

                    TextButton(
                        onClick = onSkip,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Skip for Today", color = Color(0xFF94A3B8))
                    }
                }
            }
        }
    }
}
