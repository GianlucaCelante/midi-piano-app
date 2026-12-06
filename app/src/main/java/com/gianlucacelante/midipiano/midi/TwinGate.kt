package com.gianlucacelante.midipiano.midi

import com.gianlucacelante.midipiano.song.Hand

/**
 * Modo «stesse note, in due»: ognuno suona il brano nella propria metà. La sessione di studio è una sola,
 * quindi questo filtro decide quali tasti inoltrarle.
 *
 * - In «Impara» (attesa) un tasto giusto passa solo quando l'hanno premuto tutti e due: finché ne manca uno
 *   il passo resta fermo. Un tasto sbagliato passa subito, così l'errore è contato a chi l'ha fatto.
 * - «A tempo»: la nota giusta è una sola; se l'altra persona l'ha già suonata da poco, la seconda pressione
 *   non viene giudicata (non diventa un errore di doppione).
 */
class TwinGate {
    enum class Decision { FORWARD, HOLD, IGNORE }

    private val played = HashMap<Hand, HashSet<Int>>()
    private var step = -1
    private val lastForward = HashMap<Int, Pair<Hand, Long>>()

    fun decide(half: Hand, key: Int, expected: Set<Int>, stepIndex: Int, waitMode: Boolean, nowNanos: Long): Decision {
        val other = if (half == Hand.LEFT) Hand.RIGHT else Hand.LEFT
        if (waitMode) {
            if (stepIndex != step) { played.clear(); step = stepIndex }
            if (key !in expected) return Decision.FORWARD
            played.getOrPut(half) { HashSet() }.add(key)
            return if (played[other]?.contains(key) == true) Decision.FORWARD else Decision.HOLD
        }
        val last = lastForward[key]
        if (last != null && last.first == other && nowNanos - last.second < TEMPO_WINDOW_NS) return Decision.IGNORE
        lastForward[key] = half to nowNanos
        return Decision.FORWARD
    }

    fun reset() { played.clear(); lastForward.clear(); step = -1 }

    companion object { const val TEMPO_WINDOW_NS = 600_000_000L }
}
