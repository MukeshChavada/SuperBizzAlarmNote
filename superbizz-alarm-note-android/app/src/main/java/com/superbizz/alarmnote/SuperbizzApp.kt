package com.superbizz.alarmnote

import android.app.Application
import com.superbizz.alarmnote.alarm.AlarmChannels
import com.superbizz.alarmnote.data.ScheduleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SuperbizzApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: ScheduleRepository
        private set

    override fun onCreate() {
        super.onCreate()
        AlarmChannels.ensureCreated(this)
        repository = ScheduleRepository(this)
        applicationScope.launch {
            repository.seedStarterTemplatesIfNeeded()
            repository.rescheduleAllAlarms()
        }
    }
}
