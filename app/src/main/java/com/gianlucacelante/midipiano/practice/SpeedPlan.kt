package com.gianlucacelante.midipiano.practice

import kotlin.math.abs

/**
 * Salita di velocità opzionale (spenta di default): dopo [cleanLapsToRise] giri puliti di fila la velocità sale di [step];
 * se [dropOnMess] e il giro è molto sporco, scende. Mai sotto [min] né sopra [max]. Logica pura.
 */
data class SpeedPlan(
    val enabled: Boolean = false,
    val cleanLapsToRise: Int = 2,
    val step: Double = 0.05,
    val dropOnMess: Boolean = true,
    val min: Double = MIN_SPEED,
    val max: Double = MAX_SPEED,
) {
    /** Esito di un giro: [speed] nuova e [streak] giri puliti di fila da portare al giro dopo. */
    data class Result(val speed: Double, val streak: Int)

    fun afterLap(speed: Double, streak: Int, clean: Boolean, messy: Boolean): Result {
        if (!enabled) return Result(speed, if (clean) streak + 1 else 0)
        if (clean) {
            val s = streak + 1
            return if (s >= cleanLapsToRise.coerceAtLeast(1)) Result(clamp(speed + step), 0) else Result(speed, s)
        }
        if (messy && dropOnMess) return Result(clamp(speed - step), 0)
        return Result(speed, 0)
    }

    private fun clamp(v: Double) = (Math.round(v * 100) / 100.0).coerceIn(min, max)

    companion object {
        const val MIN_SPEED = 0.2
        const val MAX_SPEED = 1.5

        /** Velocità a gradini fini (5 %), sempre dentro i limiti. */
        fun snap(v: Double): Double = (Math.round(v * 20) / 20.0).coerceIn(MIN_SPEED, MAX_SPEED)

        fun isSame(a: Double, b: Double) = abs(a - b) < 1e-6
    }
}
