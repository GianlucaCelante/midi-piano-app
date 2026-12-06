package com.gianlucacelante.midipiano.practice

import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import com.gianlucacelante.midipiano.song.Step
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Un salto: la mano si sposta di [semitones] tra due passi consecutivi della stessa mano ([fromStep] -> [toStep], indici
 * nei passi di quella mano). [gapBeats] sono i movimenti che separano gli attacchi: meno tempo c'è, più il salto è duro.
 */
data class Jump(
    val hand: Hand,
    val fromStep: Int,
    val toStep: Int,
    val fromStartSec: Double,
    val toStartSec: Double,
    val fromKeys: Set<Int>,
    val toKeys: Set<Int>,
    val semitones: Int,
    val gapBeats: Double,
    val bar: Int,
) {
    /** Identificativo stabile (per le statistiche): mano, istante di partenza e di arrivo. */
    val id: String get() = "${hand.name}:${Math.round(fromStartSec * 1000)}:${Math.round(toStartSec * 1000)}"

    /** Più alto = più difficile: grande e veloce. */
    val difficulty: Double get() = semitones * (1.0 + 1.0 / gapBeats.coerceAtLeast(MIN_GAP_BEATS))

    private companion object { const val MIN_GAP_BEATS = 0.5 }
}

/** Un salto che nel brano si ripete uguale (stesse note, stessa mano): [jump] è la prima volta, [otherBars] le altre battute. */
data class JumpGroup(val jump: Jump, val otherBars: List<Int>)

/** Trova i salti di un brano. Logica pura. */
object JumpFinder {
    /** Oltre questa distanza fra due attacchi (in movimenti) non è un salto "di seguito": c'è tempo per spostarsi con calma. */
    const val MAX_GAP_BEATS = 4.0
    const val DEFAULT_MIN_SEMITONES = 7

    /** Posizione della mano su un passo: il centro delle sue note (per una nota sola è la nota stessa). */
    internal fun center(step: Step): Double = step.keys.average()

    /** Salti di una mano (LEFT o RIGHT), a partire da [minSemitones], dal più difficile al più facile. */
    fun find(song: Song, minSemitones: Int = DEFAULT_MIN_SEMITONES, hands: List<Hand> = listOf(Hand.RIGHT, Hand.LEFT)): List<Jump> {
        val out = ArrayList<Jump>()
        for (hand in hands) {
            val steps = song.steps(hand)
            for (i in 0 until steps.size - 1) {
                val a = steps[i]
                val b = steps[i + 1]
                val semis = abs(center(b) - center(a)).roundToInt()
                if (semis < minSemitones) continue
                val gap = song.beatsBetween(a.startSec, b.startSec)
                if (gap > MAX_GAP_BEATS) continue
                out += Jump(hand, i, i + 1, a.startSec, b.startSec, a.keys, b.keys, semis, gap, song.barAt(b.startSec))
            }
        }
        return out.sortedWith(compareByDescending<Jump> { it.difficulty }.thenBy { it.fromStartSec })
    }

    /** Come [find], ma i salti identici (stessa mano, stesse note di partenza e arrivo) sono uno solo, con le altre battute dove ricompaiono. */
    fun findGrouped(song: Song, minSemitones: Int = DEFAULT_MIN_SEMITONES, hands: List<Hand> = listOf(Hand.RIGHT, Hand.LEFT)): List<JumpGroup> =
        find(song, minSemitones, hands)
            .groupBy { Triple(it.hand, it.fromKeys, it.toKeys) }.values
            .map { g ->
                val first = g.minBy { it.fromStartSec }
                JumpGroup(first, g.map { it.bar }.filter { it != first.bar }.distinct().sorted())
            }
            .sortedWith(compareByDescending<JumpGroup> { it.jump.difficulty }.thenBy { it.jump.fromStartSec })
}
