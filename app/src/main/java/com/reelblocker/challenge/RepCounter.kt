package com.reelblocker.challenge

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

enum class Exercise(val title: String, val noun: String) {
    PUSHUPS("Push-ups", "push-ups"),
    SQUATS("Squats", "squats"),
}

enum class RepEvent { BOTTOM, REP }

/**
 * Counts reps from a joint angle with hysteresis: going below [downAngle] is the bottom,
 * coming back above [upAngle] completes one rep. Noise between the two thresholds is ignored.
 */
class RepCounter(private val downAngle: Double, private val upAngle: Double) {
    var reps = 0
        private set
    private var isDown = false
    private var seenUp = false

    fun onAngle(angle: Double): RepEvent? {
        if (angle >= upAngle) {
            seenUp = true
            if (isDown) {
                isDown = false
                reps++
                return RepEvent.REP
            }
        } else if (angle <= downAngle && seenUp && !isDown) {
            isDown = true
            return RepEvent.BOTTOM
        }
        return null
    }

    companion object {
        fun forExercise(e: Exercise) = when (e) {
            Exercise.PUSHUPS -> RepCounter(downAngle = 100.0, upAngle = 150.0)
            Exercise.SQUATS -> RepCounter(downAngle = 110.0, upAngle = 160.0)
        }
    }
}

data class Pt(val x: Double, val y: Double)

object PoseMath {
    /** Angle at b (degrees) formed by a-b-c. */
    fun angle(a: Pt, b: Pt, c: Pt): Double {
        val v1x = a.x - b.x; val v1y = a.y - b.y
        val v2x = c.x - b.x; val v2y = c.y - b.y
        val n = sqrt(v1x * v1x + v1y * v1y) * sqrt(v2x * v2x + v2y * v2y)
        if (n == 0.0) return 180.0
        val cos = ((v1x * v2x + v1y * v2y) / n).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /** Angle of the segment a→b from horizontal, 0..90 degrees. */
    fun tiltFromHorizontal(a: Pt, b: Pt): Double {
        val deg = abs(Math.toDegrees(atan2(b.y - a.y, b.x - a.x)))
        return if (deg > 90) 180 - deg else deg
    }
}
