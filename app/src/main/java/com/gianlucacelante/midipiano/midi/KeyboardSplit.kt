package com.gianlucacelante.midipiano.midi

import com.gianlucacelante.midipiano.song.Hand

/**
 * Tastiera divisa: la metà bassa suona la mano sinistra, quella alta la destra.
 *
 * Ogni metà fisica è corta (una o due ottave e mezzo), quindi i tasti premuti vengono riportati
 * di ottave intere nel registro che la mano ha nel brano ([octaveShift]). Il riallineamento è
 * calcolato alla pressione e ricordato fino al rilascio, così una nota non resta "appesa" se nel
 * frattempo cambia il brano o la mano.
 *
 * @param splitNote primo tasto della metà alta (di solito il Do centrale, 60)
 */
class KeyboardSplit(var splitNote: Int = DEFAULT_SPLIT_NOTE) {
    /** Metà che suona la mano indicata; null se la mano è BOTH. */
    fun halfOf(note: Int): Hand = if (note < splitNote) Hand.LEFT else Hand.RIGHT

    /**
     * Il tasto fisico [note] va giudicato se si studia la mano [hand]? Con una mano sola contano
     * solo i tasti della sua metà: l'altra metà è di un altro (altra persona o altra mano) e non dà errori.
     */
    fun judges(note: Int, hand: Hand): Boolean = hand == Hand.BOTH || halfOf(note) == hand

    /** Modo «stesse note»: le due metà suonano tutte e due il brano, ognuna nel suo registro, riportato sul centro [twinCenter]. */
    var twin = false
    private var twinCenter: Int? = null
    fun setTwinCenter(center: Int?) { twinCenter = center }

    /** Centro (in semitoni) del registro della mano nel brano; null = non allineare. */
    private val centers = HashMap<Hand, Int?>()
    private val held = HashMap<Int, Int>() // tasto fisico → tasto mappato

    fun setTargetCenter(hand: Hand, center: Int?) { centers[hand] = center }

    /** Traduce un tasto fisico premuto nel tasto "del brano" e lo ricorda fino al rilascio. */
    fun press(note: Int): Int {
        val mapped = (note + octaveShift(note)).coerceIn(0, 127)
        held[note] = mapped
        return mapped
    }

    /** Tasto mappato alla pressione di [note] (se non era premuto, ricalcola). */
    fun release(note: Int): Int = held.remove(note) ?: (note + octaveShift(note)).coerceIn(0, 127)

    fun clearHeld() = held.clear()

    /**
     * Ottave intere (in semitoni) da aggiungere per portare il centro della metà fisica sul centro
     * del registro della mano. La metà fisica ha centro stimato a 15 semitoni dal punto di divisione.
     */
    fun octaveShift(note: Int): Int {
        val half = halfOf(note)
        if (twin) { // tastiera da 88 tasti: metà bassa 21..split, alta split..108
            val target = twinCenter ?: return 0
            val c = if (half == Hand.RIGHT) (splitNote + HIGHEST_KEY) / 2 else (LOWEST_KEY + splitNote) / 2
            return Math.round((target - c) / 12.0).toInt() * 12
        }
        val target = centers[half] ?: return 0
        val halfCenter = if (half == Hand.RIGHT) splitNote + HALF_SPAN / 2 else splitNote - HALF_SPAN / 2
        return Math.round((target - halfCenter) / 12.0).toInt() * 12
    }

    companion object {
        const val DEFAULT_SPLIT_NOTE = 60
        /** Estensione tipica di una metà in semitoni (circa due ottave e mezzo). */
        const val HALF_SPAN = 30
        const val LOWEST_KEY = 21
        const val HIGHEST_KEY = 108

        /** Centro del registro di una mano: mediana dei tasti del brano suonati da quella mano. */
        fun centerOf(keys: List<Int>): Int? = if (keys.isEmpty()) null else keys.sorted()[keys.size / 2]
    }
}
