package com.reelblocker

import com.reelblocker.policy.PlanConfig
import com.reelblocker.policy.PlanEngine
import com.reelblocker.policy.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanEngineTest {
    private val cfg = PlanConfig(baselineMinutes = 90, taperWeeks = 4)

    @Test fun stagesCoverTheTaperLength() {
        val l = PlanEngine.stageLengths(cfg)
        assertEquals(3, l.awareness)
        assertEquals(7, l.friction)
        assertEquals(18, l.budget)
        assertEquals(28, l.total)
    }

    @Test fun walksThroughEveryStageInOrder() {
        val stages = (0..28).map { PlanEngine.policyFor(cfg, it).stage }
        assertEquals(Stage.AWARENESS, stages[0])
        assertEquals(Stage.FRICTION, stages[3])
        assertEquals(Stage.BUDGET, stages[10])
        assertEquals(Stage.FULL_BLOCK, stages[28])
        // Never goes back to a looser stage.
        assertEquals(stages.map { it.ordinal }.sorted(), stages.map { it.ordinal })
    }

    @Test fun frictionGrowsFrom5To30Seconds() {
        val f = (3 until 10).map { PlanEngine.policyFor(cfg, it).frictionSeconds }
        assertEquals(5, f.first()); assertEquals(30, f.last())
        assertEquals(f.sorted(), f)
    }

    @Test fun budgetShrinksMonotonicallyToTwoMinutes() {
        val b = (10 until 28).map { PlanEngine.policyFor(cfg, it).budgetMinutes!! }
        assertTrue(b.first() < 90)
        assertEquals(PlanEngine.FINAL_BUDGET, b.last())
        assertEquals(b.sortedDescending(), b)
        // Exponential: the first cut is bigger than the last cut.
        assertTrue(b[0] - b[1] > b[b.size - 2] - b[b.size - 1])
    }

    @Test fun failedDayHoldsSuccessfulDayAdvances() {
        assertEquals(12, PlanEngine.nextStep(cfg, 12, success = false, advanceRegardless = false))
        assertEquals(13, PlanEngine.nextStep(cfg, 12, success = true, advanceRegardless = false))
        assertEquals(13, PlanEngine.nextStep(cfg, 12, success = false, advanceRegardless = true))
        assertEquals(28, PlanEngine.nextStep(cfg, 28, success = true, advanceRegardless = false))
    }

    @Test fun daySuccessRules() {
        val budgetDay = PlanEngine.policyFor(cfg, 10)
        assertTrue(PlanEngine.daySucceeded(budgetDay, budgetDay.budgetMinutes!!))
        assertFalse(PlanEngine.daySucceeded(budgetDay, budgetDay.budgetMinutes!! + 1))
        assertTrue(PlanEngine.daySucceeded(PlanEngine.policyFor(cfg, 0), 500))
    }

    @Test fun maxStageBlocksFeedWhenOptedIn() {
        val p = PlanEngine.policyFor(cfg.copy(maxOptIn = true), 28)
        assertEquals(Stage.MAX, p.stage)
        assertTrue(p.blockFeed)
        assertFalse(p.allowSingleReel)
    }
}
