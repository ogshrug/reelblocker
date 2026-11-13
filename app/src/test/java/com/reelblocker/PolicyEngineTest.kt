package com.reelblocker

import com.reelblocker.detect.ScreenType
import com.reelblocker.policy.BlockReason
import com.reelblocker.policy.Decision
import com.reelblocker.policy.ManualAction
import com.reelblocker.policy.PlanConfig
import com.reelblocker.policy.PlanEngine
import com.reelblocker.policy.PolicyEngine
import com.reelblocker.policy.PolicyInput
import com.reelblocker.policy.SleepSchedule
import com.reelblocker.policy.Targets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyEngineTest {
    private val cfg = PlanConfig(90, 4)

    private fun input(
        screen: ScreenType = ScreenType.REELS, step: Int = 0, used: Long = 0, viaTab: Boolean = true,
        scrolled: Boolean = false, unlock: Boolean = false, sleep: Boolean = false, passed: Boolean = false,
        targets: Targets = Targets(), lastNudge: Long = 0,
    ) = PolicyInput(screen, viaTab, scrolled, PlanEngine.policyFor(cfg, step), targets, used, lastNudge, unlock, sleep, passed)

    @Test fun awarenessAllowsAndNudgesEveryTenMinutes() {
        assertEquals(Decision.Allow, PolicyEngine.decide(input(used = 300)))
        assertTrue(PolicyEngine.decide(input(used = 600)) is Decision.Nudge)
        assertEquals(Decision.Allow, PolicyEngine.decide(input(used = 700, lastNudge = 600)))
    }

    @Test fun frictionStageAsksForPauseUntilPassed() {
        assertEquals(Decision.Friction(5), PolicyEngine.decide(input(step = 3)))
        assertEquals(Decision.Allow, PolicyEngine.decide(input(step = 3, passed = true)))
    }

    @Test fun budgetExhaustedBlocks() {
        val budget = PlanEngine.policyFor(cfg, 10).budgetMinutes!!
        assertEquals(Decision.Allow, PolicyEngine.decide(input(step = 10, used = budget * 60L - 1, lastNudge = budget * 60L)))
        assertEquals(Decision.Block(BlockReason.BUDGET_EXHAUSTED), PolicyEngine.decide(input(step = 10, used = budget * 60L)))
    }

    @Test fun fullBlockAllowsOneSharedReelButNotScrolling() {
        assertEquals(Decision.Block(BlockReason.FULL_BLOCK), PolicyEngine.decide(input(step = 28, viaTab = true)))
        assertEquals(Decision.Allow, PolicyEngine.decide(input(step = 28, viaTab = false)))
        assertEquals(Decision.Block(BlockReason.SINGLE_REEL_SCROLL), PolicyEngine.decide(input(step = 28, viaTab = false, scrolled = true)))
    }

    @Test fun unlockOverridesEverythingAndSleepLocksWholeApp() {
        assertEquals(Decision.Allow, PolicyEngine.decide(input(step = 28, unlock = true, sleep = true)))
        assertEquals(Decision.BlockApp(BlockReason.SLEEP), PolicyEngine.decide(input(screen = ScreenType.OTHER_IN_APP, sleep = true)))
        assertEquals(Decision.Allow, PolicyEngine.decide(input(screen = ScreenType.OUTSIDE, sleep = true)))
    }

    @Test fun feedOnlyBlockedWhenOptedIn() {
        assertEquals(Decision.Allow, PolicyEngine.decide(input(screen = ScreenType.IG_FEED, step = 28)))
        assertEquals(Decision.Block(BlockReason.FEED_BLOCKED),
            PolicyEngine.decide(input(screen = ScreenType.IG_FEED, targets = Targets(blockFeed = true))))
        assertEquals(Decision.Allow, PolicyEngine.decide(input(screen = ScreenType.SHORTS, step = 28, targets = Targets(manageShorts = false))))
    }

    @Test fun manualBlock() {
        val p = PlanEngine.manualPolicy(ManualAction.BLOCK, 20, 15, false)
        assertEquals(Decision.Block(BlockReason.FULL_BLOCK), PolicyEngine.decide(input().copy(policy = p)))
    }

    @Test fun sleepWindowWrapsMidnight() {
        val s = SleepSchedule(true, bedMinute = 23 * 60, wakeMinute = 7 * 60, windDownMinutes = 30, morningLockMinutes = 30)
        assertTrue(s.isLocked(22 * 60 + 45))
        assertTrue(s.isLocked(3 * 60))
        assertTrue(s.isLocked(7 * 60 + 15))
        assertFalse(s.isLocked(7 * 60 + 30))
        assertFalse(s.isLocked(12 * 60))
        assertFalse(s.copy(enabled = false).isLocked(3 * 60))
    }
}
