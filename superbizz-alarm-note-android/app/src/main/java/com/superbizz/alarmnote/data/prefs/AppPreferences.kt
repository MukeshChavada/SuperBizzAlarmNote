package com.superbizz.alarmnote.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

data class AppPrefsSnapshot(
    val firstLaunchMillis: Long,
    val isProSubscribed: Boolean,
    val proVerifiedAtMillis: Long,
    val dailyShiftEpochDay: Long,
    val dailyShiftMinutes: Int,
    val defaultSnoozeMinutes: Int,
    val endOfDayReviewEnabled: Boolean,
    val endOfDayHour: Int,
    val endOfDayMinute: Int,
    val permissionBannerDismissed: Boolean,
    val templatesSeeded: Boolean
)

/**
 * Lightweight SharedPreferences store for trial timestamps, Play Billing cache,
 * daily schedule shifts, and alarm defaults.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadSnapshot())
    val state: StateFlow<AppPrefsSnapshot> = _state.asStateFlow()

    init {
        if (!prefs.contains(KEY_FIRST_LAUNCH)) {
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_FIRST_LAUNCH, now).apply()
            _state.value = loadSnapshot()
        }
    }

    private fun loadSnapshot(): AppPrefsSnapshot {
        val now = System.currentTimeMillis()
        return AppPrefsSnapshot(
            firstLaunchMillis = prefs.getLong(KEY_FIRST_LAUNCH, now),
            isProSubscribed = prefs.getBoolean(KEY_IS_PRO, false),
            proVerifiedAtMillis = prefs.getLong(KEY_PRO_VERIFIED_AT, 0L),
            dailyShiftEpochDay = prefs.getLong(KEY_SHIFT_EPOCH_DAY, -1L),
            dailyShiftMinutes = prefs.getInt(KEY_SHIFT_MINUTES, 0),
            defaultSnoozeMinutes = prefs.getInt(KEY_DEFAULT_SNOOZE, 10),
            endOfDayReviewEnabled = prefs.getBoolean(KEY_EOD_ENABLED, true),
            endOfDayHour = prefs.getInt(KEY_EOD_HOUR, 21),
            endOfDayMinute = prefs.getInt(KEY_EOD_MINUTE, 0),
            permissionBannerDismissed = prefs.getBoolean(KEY_PERM_DISMISSED, false),
            templatesSeeded = prefs.getBoolean(KEY_TEMPLATES_SEEDED, false)
        )
    }

    fun getTodayShiftMinutes(today: LocalDate = LocalDate.now()): Int {
        val snap = _state.value
        return if (snap.dailyShiftEpochDay == today.toEpochDay()) snap.dailyShiftMinutes else 0
    }

    fun setTodayShiftMinutes(minutes: Int, today: LocalDate = LocalDate.now()) {
        val clamped = minutes.coerceIn(-180, 360)
        prefs.edit()
            .putLong(KEY_SHIFT_EPOCH_DAY, today.toEpochDay())
            .putInt(KEY_SHIFT_MINUTES, clamped)
            .apply()
        _state.value = loadSnapshot()
    }

    fun addTodayShiftMinutes(deltaMinutes: Int, today: LocalDate = LocalDate.now()): Int {
        val next = (getTodayShiftMinutes(today) + deltaMinutes).coerceIn(-180, 360)
        setTodayShiftMinutes(next, today)
        return next
    }

    fun setProSubscriptionStatus(isPro: Boolean) {
        prefs.edit()
            .putBoolean(KEY_IS_PRO, isPro)
            .putLong(KEY_PRO_VERIFIED_AT, System.currentTimeMillis())
            .apply()
        _state.value = loadSnapshot()
    }

    fun setDefaultSnoozeMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_DEFAULT_SNOOZE, minutes.coerceIn(1, 60)).apply()
        _state.value = loadSnapshot()
    }

    fun setEndOfDayReview(enabled: Boolean, hour: Int, minute: Int) {
        prefs.edit()
            .putBoolean(KEY_EOD_ENABLED, enabled)
            .putInt(KEY_EOD_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_EOD_MINUTE, minute.coerceIn(0, 59))
            .apply()
        _state.value = loadSnapshot()
    }

    fun setPermissionBannerDismissed(dismissed: Boolean) {
        prefs.edit().putBoolean(KEY_PERM_DISMISSED, dismissed).apply()
        _state.value = loadSnapshot()
    }

    fun markTemplatesSeeded() {
        prefs.edit().putBoolean(KEY_TEMPLATES_SEEDED, true).apply()
        _state.value = loadSnapshot()
    }

    companion object {
        private const val PREFS_NAME = "superbizz_alarm_note_prefs"
        private const val KEY_FIRST_LAUNCH = "first_launch_millis"
        private const val KEY_IS_PRO = "is_pro_subscribed"
        private const val KEY_PRO_VERIFIED_AT = "pro_verified_at_millis"
        private const val KEY_SHIFT_EPOCH_DAY = "daily_shift_epoch_day"
        private const val KEY_SHIFT_MINUTES = "daily_shift_minutes"
        private const val KEY_DEFAULT_SNOOZE = "default_snooze_minutes"
        private const val KEY_EOD_ENABLED = "eod_review_enabled"
        private const val KEY_EOD_HOUR = "eod_review_hour"
        private const val KEY_EOD_MINUTE = "eod_review_minute"
        private const val KEY_PERM_DISMISSED = "permission_banner_dismissed"
        private const val KEY_TEMPLATES_SEEDED = "starter_templates_seeded"
    }
}
