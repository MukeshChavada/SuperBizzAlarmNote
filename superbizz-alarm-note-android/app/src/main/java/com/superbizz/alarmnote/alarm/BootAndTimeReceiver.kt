package com.superbizz.alarmnote.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.superbizz.alarmnote.data.ScheduleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Restores all active exact alarms after device reboot, time change, app update,
 * or exact-alarm permission approval.
 */
class BootAndTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmChannels.ensureCreated(context)
                ScheduleRepository(context).rescheduleAllAlarms()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
