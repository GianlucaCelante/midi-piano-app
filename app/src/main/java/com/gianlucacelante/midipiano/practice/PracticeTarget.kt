package com.gianlucacelante.midipiano.practice

import com.gianlucacelante.midipiano.song.Song
import kotlin.math.max
import kotlin.math.min

/**
 * Il passaggio che si sta ripetendo: un tratto di tempo del brano (secondi al tempo originale), scelto a battute
 * oppure intorno a un salto. Nessun vincolo: si cambia quando si vuole. Logica pura.
 */
data class PracticeTarget(val startSec: Double, val endSec: Double, val label: String) {
    val range: ClosedFloatingPointRange<Double> get() = startSec..endSec

    companion object {
        /** Da una battuta all'altra (comprese). */
        fun bars(song: Song, first: Int, last: Int): PracticeTarget {
            val a = first.coerceIn(1, song.barCount)
            val b = last.coerceIn(a, song.barCount)
            val label = if (a == b) "Battuta $a" else "Battute $a–$b"
            return PracticeTarget(song.barStartSec(a), song.barEndSec(b), label)
        }

        /**
         * Il tratto di un salto, con [marginBefore] passi prima della partenza e [marginAfter] dopo l'arrivo
         * (0 = solo le due note). I passi sono quelli della mano del salto.
         */
        fun jump(song: Song, jump: Jump, marginBefore: Int = 1, marginAfter: Int = 0): PracticeTarget {
            val steps = song.steps(jump.hand)
            val from = (jump.fromStep - marginBefore.coerceAtLeast(0)).coerceAtLeast(0)
            val to = (jump.toStep + marginAfter.coerceAtLeast(0)).coerceAtMost(steps.lastIndex)
            return stretch(steps, from, to, "Salto in battuta ${song.barLabel(jump.bar)}")
        }

        /** Indice del passo più vicino all'istante [timeSec] (null se non ci sono passi). */
        fun nearestStep(steps: List<com.gianlucacelante.midipiano.song.Step>, timeSec: Double): Int? =
            steps.indices.minByOrNull { kotlin.math.abs(steps[it].startSec - timeSec) }

        /** Poche note intorno al punto toccato: [before] passi prima e [after] dopo il passo più vicino a [timeSec]. */
        fun aroundStep(song: Song, hand: com.gianlucacelante.midipiano.song.Hand, timeSec: Double, before: Int, after: Int): PracticeTarget? {
            val steps = song.steps(hand)
            val i = nearestStep(steps, timeSec) ?: return null
            val from = (i - before.coerceAtLeast(0)).coerceAtLeast(0)
            val to = (i + after.coerceAtLeast(0)).coerceAtMost(steps.lastIndex)
            val n = to - from + 1
            return stretch(steps, from, to, if (n == 1) "Una nota in battuta ${song.barLabel(song.barAt(steps[i].startSec))}" else "$n note in battuta ${song.barLabel(song.barAt(steps[from].startSec))}")
        }

        /** Dal passo [from] a [to] (compresi): finisce con la nota di arrivo, senza entrare nel passo dopo. */
        private fun stretch(steps: List<com.gianlucacelante.midipiano.song.Step>, from: Int, to: Int, label: String): PracticeTarget {
            val start = steps[from].startSec
            val last = steps[to]
            val next = steps.getOrNull(to + 1)?.startSec
            val noteEnd = last.notes.maxOf { it.startSec + it.durationSec }
            // l'arrivo dura quanto la sua nota, ma non entra nel passo dopo (così il giro si chiude subito dopo l'arrivo)
            var end = if (next != null) min(noteEnd, next) else noteEnd
            end = max(end, last.startSec + MIN_TAIL_SEC)
            if (next != null) end = min(end, next)
            return PracticeTarget(start, max(end, start + MIN_TAIL_SEC), label)
        }

        private const val MIN_TAIL_SEC = 0.1
    }
}
