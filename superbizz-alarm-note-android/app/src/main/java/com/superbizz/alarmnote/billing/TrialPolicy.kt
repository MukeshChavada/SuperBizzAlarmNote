package com.superbizz.alarmnote.billing

import kotlin.math.max

/**
 * Pure business policy governing the 14-day full trial, 5-task free tier,
 * and $2/year Google Play Pro subscription.
 */
data class EntitlementState(
    val isProSubscribed: Boolean,
    val isTrialActive: Boolean,
    val trialDaysRemaining: Int,
    val activeTaskCount: Int,
    val freeTaskLimit: Int = TrialPolicy.FREE_TASK_LIMIT
) {
    val hasFullProAccess: Boolean
        get() = isProSubscribed || isTrialActive

    val canCreateNewActiveTask: Boolean
        get() = hasFullProAccess || activeTaskCount < freeTaskLimit

    val canUseProFeatures: Boolean
        get() = hasFullProAccess
}

object TrialPolicy {
    const val TRIAL_DURATION_DAYS = 14
    const val FREE_TASK_LIMIT = 5
    const val PRO_YEARLY_PRODUCT_ID = "superbizz_pro_yearly"
    const val PRO_DISPLAY_PRICE = "$2.00 / year"
    private const val MILLIS_PER_DAY = 86_400_000L

    fun evaluate(
        firstLaunchMillis: Long,
        nowMillis: Long,
        isProSubscribed: Boolean,
        activeTaskCount: Int
    ): EntitlementState {
        val elapsedMillis = max(0L, nowMillis - firstLaunchMillis)
        val elapsedDays = (elapsedMillis / MILLIS_PER_DAY).toInt()
        val daysRemaining = max(0, TRIAL_DURATION_DAYS - elapsedDays)
        val isTrialActive = !isProSubscribed && elapsedMillis < TRIAL_DURATION_DAYS * MILLIS_PER_DAY

        return EntitlementState(
            isProSubscribed = isProSubscribed,
            isTrialActive = isTrialActive,
            trialDaysRemaining = daysRemaining,
            activeTaskCount = activeTaskCount
        )
    }
}
