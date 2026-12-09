package com.superbizz.alarmnote.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialPolicyTest {

    private val dayMs = 86_400_000L

    @Test
    fun trial_is_active_with_14_days_on_first_launch() {
        val state = TrialPolicy.evaluate(
            firstLaunchMillis = 1_000_000L,
            nowMillis = 1_000_000L,
            isProSubscribed = false,
            activeTaskCount = 12
        )
        assertTrue(state.isTrialActive)
        assertEquals(14, state.trialDaysRemaining)
        assertTrue(state.hasFullProAccess)
        assertTrue(state.canCreateNewActiveTask)
    }

    @Test
    fun expired_trial_allows_up_to_5_active_tasks_free() {
        val firstLaunch = 1_000_000L
        val day15 = firstLaunch + 14 * dayMs + 1000L

        val underLimit = TrialPolicy.evaluate(
            firstLaunchMillis = firstLaunch,
            nowMillis = day15,
            isProSubscribed = false,
            activeTaskCount = 4
        )
        assertFalse(underLimit.isTrialActive)
        assertEquals(0, underLimit.trialDaysRemaining)
        assertFalse(underLimit.hasFullProAccess)
        assertTrue(underLimit.canCreateNewActiveTask)

        val atLimit = TrialPolicy.evaluate(
            firstLaunchMillis = firstLaunch,
            nowMillis = day15,
            isProSubscribed = false,
            activeTaskCount = 5
        )
        assertFalse(atLimit.canCreateNewActiveTask)
    }

    @Test
    fun pro_subscription_overrides_expired_trial_and_limit() {
        val firstLaunch = 1_000_000L
        val day30 = firstLaunch + 30 * dayMs

        val proState = TrialPolicy.evaluate(
            firstLaunchMillis = firstLaunch,
            nowMillis = day30,
            isProSubscribed = true,
            activeTaskCount = 25
        )
        assertTrue(proState.isProSubscribed)
        assertTrue(proState.hasFullProAccess)
        assertTrue(proState.canCreateNewActiveTask)
        assertTrue(proState.canUseProFeatures)
    }
}
