package com.reelblocker.policy

import kotlin.math.pow
import kotlin.math.roundToInt

/** The taper moves through these stages, one step per successful day. */
enum class Stage(val title: String, val blurb: String) {
    AWARENESS("Awareness", "Tracking only, with gentle nudges."),
    FRICTION("Friction", "Every Reel or Short costs a pause first."),
    BUDGET("Budget taper", "A daily allowance that shrinks every day."),
    FULL_BLOCK("Full block", "Reels and Shorts are blocked. A reel a friend sends still opens once."),
    MAX("Max", "Reels, Shorts, the Instagram feed and Explore are all blocked."),
}

data class PlanConfig(
    val baselineMinutes: Int,
    val taperWeeks: Int,
    val maxOptIn: Boolean = false,
)

/** What is allowed today. */
data class DayPolicy(
    val stage: Stage,
    val step: Int,
    val stepInStage: Int,
    val stageLength: Int,
    /** Short-form minutes allowed today; null means unlimited. */
    val budgetMinutes: Int?,
    /** Pause before each entry into Reels or Shorts; 0 means none. */
    val frictionSeconds: Int,
    /** Show a nudge after every N minutes of short-form; null means never. */
    val nudgeEveryMinutes: Int?,
    val blockFeed: Boolean,
    /** A reel opened from a DM or link plays once, but scrolling to the next is blocked. */
    val allowSingleReel: Boolean,
)

data class StageLengths(val awareness: Int, val friction: Int, val budget: Int) {
    val total get() = awareness + friction + budget
}

object PlanEngine {
    const val AWARENESS_DAYS = 3
    const val FRICTION_MIN_S = 5
    const val FRICTION_MAX_S = 30
    /** Minutes of short-form on the last budget day, just before the full block. */
    const val FINAL_BUDGET = 2
    /** For streaks during the full block, a few minutes of single shared reels still counts as clean. */
    const val FULL_BLOCK_GRACE_MINUTES = 5

    fun stageLengths(c: PlanConfig): StageLengths {
        val days = (c.taperWeeks * 7).coerceAtLeast(7)
        val friction = (days / 4).coerceAtLeast(2)
        val budget = (days - AWARENESS_DAYS - friction).coerceAtLeast(3)
        return StageLengths(AWARENESS_DAYS, friction, budget)
    }

    /** Step index at which the taper is finished and the full block starts. */
    fun fullBlockStep(c: PlanConfig) = stageLengths(c).total

    fun budgetForDay(baselineMinutes: Int, dayInStage: Int, stageLength: Int): Int {
        val base = baselineMinutes.coerceAtLeast(FINAL_BUDGET + 1).toDouble()
        // Exponential decay from just under baseline down to FINAL_BUDGET: bigger cuts early on.
        val r = (FINAL_BUDGET / base).pow(1.0 / stageLength)
        return (base * r.pow(dayInStage + 1)).roundToInt().coerceAtLeast(FINAL_BUDGET)
    }

    fun policyFor(c: PlanConfig, step: Int): DayPolicy {
        val l = stageLengths(c)
        val s = step.coerceAtLeast(0)
        return when {
            s < l.awareness -> DayPolicy(
                Stage.AWARENESS, s, s, l.awareness,
                budgetMinutes = null, frictionSeconds = 0, nudgeEveryMinutes = 10,
                blockFeed = false, allowSingleReel = true,
            )
            s < l.awareness + l.friction -> {
                val i = s - l.awareness
                val secs = if (l.friction <= 1) FRICTION_MIN_S else
                    FRICTION_MIN_S + ((FRICTION_MAX_S - FRICTION_MIN_S) * i) / (l.friction - 1)
                DayPolicy(
                    Stage.FRICTION, s, i, l.friction,
                    budgetMinutes = null, frictionSeconds = secs, nudgeEveryMinutes = 10,
                    blockFeed = false, allowSingleReel = true,
                )
            }
            s < l.total -> {
                val i = s - l.awareness - l.friction
                DayPolicy(
                    Stage.BUDGET, s, i, l.budget,
                    budgetMinutes = budgetForDay(c.baselineMinutes, i, l.budget),
                    frictionSeconds = 0, nudgeEveryMinutes = 5,
                    blockFeed = false, allowSingleReel = true,
                )
            }
            c.maxOptIn -> DayPolicy(
                Stage.MAX, s, 0, 0,
                budgetMinutes = 0, frictionSeconds = 0, nudgeEveryMinutes = null,
                blockFeed = true, allowSingleReel = false,
            )
            else -> DayPolicy(
                Stage.FULL_BLOCK, s, 0, 0,
                budgetMinutes = 0, frictionSeconds = 0, nudgeEveryMinutes = null,
                blockFeed = false, allowSingleReel = true,
            )
        }
    }

    /** Did the user stay within what the day allowed? */
    fun daySucceeded(p: DayPolicy, shortFormMinutesUsed: Int): Boolean = when (p.stage) {
        Stage.AWARENESS, Stage.FRICTION -> true
        Stage.BUDGET -> shortFormMinutesUsed <= (p.budgetMinutes ?: Int.MAX_VALUE)
        Stage.FULL_BLOCK, Stage.MAX -> shortFormMinutesUsed <= FULL_BLOCK_GRACE_MINUTES
    }

    /** One step forward per successful day. A day over budget holds the step and never moves it back. */
    fun nextStep(c: PlanConfig, step: Int, success: Boolean, advanceRegardless: Boolean): Int {
        val last = fullBlockStep(c)
        if (step >= last) return last
        return if (success || advanceRegardless) step + 1 else step
    }

    /** Manual mode: no taper, the user picks one fixed rule. */
    fun manualPolicy(action: ManualAction, limitMinutes: Int, frictionSeconds: Int, blockFeed: Boolean): DayPolicy {
        val (stage, budget, friction, nudge) = when (action) {
            ManualAction.TRACK -> Quad(Stage.AWARENESS, null, 0, 10)
            ManualAction.FRICTION -> Quad(Stage.FRICTION, null, frictionSeconds, 10)
            ManualAction.LIMIT -> Quad(Stage.BUDGET, limitMinutes, 0, 5)
            ManualAction.BLOCK -> Quad(Stage.FULL_BLOCK, 0, 0, null)
        }
        return DayPolicy(stage, 0, 0, 0, budget, friction, nudge, blockFeed, allowSingleReel = true)
    }

    private data class Quad(val a: Stage, val b: Int?, val c: Int, val d: Int?)
}

enum class ManualAction(val title: String) {
    TRACK("Track only"), FRICTION("Pause first"), LIMIT("Daily limit"), BLOCK("Block"),
}
