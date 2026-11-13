package com.reelblocker.policy

import com.reelblocker.detect.ScreenType

sealed interface Decision {
    data object Allow : Decision
    data class Nudge(val minutesToday: Int, val budgetMinutes: Int?) : Decision
    data class Friction(val seconds: Int) : Decision
    data class Block(val reason: BlockReason) : Decision
    /** Leave the whole app (Sleep Mode). */
    data class BlockApp(val reason: BlockReason) : Decision
}

enum class BlockReason { FULL_BLOCK, BUDGET_EXHAUSTED, FEED_BLOCKED, EXPLORE_BLOCKED, SINGLE_REEL_SCROLL, SLEEP }

data class Targets(
    val manageReels: Boolean = true,
    val manageShorts: Boolean = true,
    val blockFeed: Boolean = false,
    val blockExplore: Boolean = false,
)

data class PolicyInput(
    val screen: ScreenType,
    /** User entered short-form through the Reels or Shorts tab, not a shared link. */
    val enteredViaTab: Boolean,
    /** User scrolled past the first reel of this short-form session. */
    val scrolledPastFirst: Boolean,
    val policy: DayPolicy,
    val targets: Targets,
    val shortFormSecondsToday: Long,
    /** Short-form seconds already reached when the last nudge was shown. */
    val lastNudgeAtSeconds: Long,
    val unlockActive: Boolean,
    val inSleepWindow: Boolean,
    val frictionPassed: Boolean,
)

object PolicyEngine {

    fun decide(i: PolicyInput): Decision {
        if (i.screen == ScreenType.OUTSIDE) return Decision.Allow
        if (i.unlockActive) return Decision.Allow
        if (i.inSleepWindow) return Decision.BlockApp(BlockReason.SLEEP)

        return when (i.screen) {
            ScreenType.REELS -> if (i.targets.manageReels) shortForm(i) else Decision.Allow
            ScreenType.SHORTS -> if (i.targets.manageShorts) shortForm(i) else Decision.Allow
            ScreenType.IG_FEED ->
                if (i.targets.blockFeed || i.policy.blockFeed) Decision.Block(BlockReason.FEED_BLOCKED) else Decision.Allow
            ScreenType.IG_EXPLORE ->
                if (i.targets.blockExplore || i.policy.blockFeed) Decision.Block(BlockReason.EXPLORE_BLOCKED) else Decision.Allow
            else -> Decision.Allow
        }
    }

    private fun shortForm(i: PolicyInput): Decision {
        val p = i.policy
        val budget = p.budgetMinutes
        if (budget == 0) {
            // Full block. A reel someone sent you opens once, but you can't scroll on from it.
            if (p.allowSingleReel && !i.enteredViaTab && !i.scrolledPastFirst) return Decision.Allow
            return Decision.Block(
                if (i.scrolledPastFirst && !i.enteredViaTab) BlockReason.SINGLE_REEL_SCROLL else BlockReason.FULL_BLOCK
            )
        }
        if (budget != null && i.shortFormSecondsToday >= budget * 60L) {
            if (p.allowSingleReel && !i.enteredViaTab && !i.scrolledPastFirst) return Decision.Allow
            return Decision.Block(BlockReason.BUDGET_EXHAUSTED)
        }
        if (p.frictionSeconds > 0 && !i.frictionPassed) return Decision.Friction(p.frictionSeconds)
        val every = p.nudgeEveryMinutes
        if (every != null && i.shortFormSecondsToday - i.lastNudgeAtSeconds >= every * 60L) {
            return Decision.Nudge((i.shortFormSecondsToday / 60).toInt(), budget)
        }
        return Decision.Allow
    }
}

/** Sleep Mode: apps lock from wind-down before bed until a while after waking. Minutes are minute-of-day. */
data class SleepSchedule(
    val enabled: Boolean,
    val bedMinute: Int,
    val wakeMinute: Int,
    val windDownMinutes: Int,
    val morningLockMinutes: Int,
) {
    fun lockStart() = Math.floorMod(bedMinute - windDownMinutes, 1440)
    fun lockEnd() = Math.floorMod(wakeMinute + morningLockMinutes, 1440)

    fun isLocked(minuteOfDay: Int): Boolean {
        if (!enabled) return false
        val s = lockStart()
        val e = lockEnd()
        return if (s <= e) minuteOfDay in s until e else minuteOfDay >= s || minuteOfDay < e
    }
}
