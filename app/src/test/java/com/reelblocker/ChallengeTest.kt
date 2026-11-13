package com.reelblocker

import com.reelblocker.challenge.AiVerifier
import com.reelblocker.challenge.Exercise
import com.reelblocker.challenge.PoseMath
import com.reelblocker.challenge.Pt
import com.reelblocker.challenge.RepCounter
import com.reelblocker.challenge.RepEvent
import com.reelblocker.challenge.sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChallengeTest {
    @Test fun countsFullRepsOnlyWithHysteresis() {
        val c = RepCounter.forExercise(Exercise.PUSHUPS)
        // Starting at the bottom doesn't count; wobble between thresholds is ignored.
        listOf(90.0, 120.0, 160.0, 130.0, 95.0, 120.0, 140.0, 155.0, 90.0, 165.0).forEach { c.onAngle(it) }
        assertEquals(2, c.reps)
    }

    @Test fun emitsBottomThenRep() {
        val c = RepCounter.forExercise(Exercise.SQUATS)
        assertNull(c.onAngle(170.0))
        assertEquals(RepEvent.BOTTOM, c.onAngle(90.0))
        assertNull(c.onAngle(85.0))
        assertEquals(RepEvent.REP, c.onAngle(170.0))
    }

    @Test fun angles() {
        assertEquals(90.0, PoseMath.angle(Pt(0.0, 1.0), Pt(0.0, 0.0), Pt(1.0, 0.0)), 0.01)
        assertEquals(180.0, PoseMath.angle(Pt(-1.0, 0.0), Pt(0.0, 0.0), Pt(1.0, 0.0)), 0.01)
        assertEquals(0.0, PoseMath.tiltFromHorizontal(Pt(0.0, 0.0), Pt(-5.0, 0.0)), 0.01)
        assertEquals(90.0, PoseMath.tiltFromHorizontal(Pt(0.0, 0.0), Pt(0.0, 5.0)), 0.01)
    }

    @Test fun parsesVerdictWrappedInProse() {
        val fence = "`".repeat(3)
        val v = AiVerifier.parseVerdict(
            "Sure!\n${fence}json\n{\"verified\": true, \"estimated_reps\": 10, \"confidence\": 0.9, \"reason\": \"clear push-ups\"}\n$fence"
        )
        assertTrue(v.passes())
        assertEquals(10, v.estimatedReps)
        assertFalse(AiVerifier.parseVerdict("{\"verified\": true, \"confidence\": 0.3}").passes())
    }

    @Test fun samplesEvenly() {
        assertEquals(listOf(0, 5, 10, 15), sample((0..15).toList(), 4))
        assertEquals(listOf(1, 2), sample(listOf(1, 2), 8))
    }
}
