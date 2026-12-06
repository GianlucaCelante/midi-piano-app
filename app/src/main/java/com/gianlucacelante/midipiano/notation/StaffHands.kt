package com.gianlucacelante.midipiano.notation

import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import com.gianlucacelante.midipiano.song.SongNote

/**
 * Fa coincidere la mano di ogni nota con il rigo in cui lo spartito la scrive: sulla tastiera il colore (e il filtro «solo destra/sinistra»)
 * segue così quello che si legge. Lo spartito scrive in violino le note molto acute della sinistra e in basso quelle molto gravi della destra
 * (altrimenti servirebbero troppi tagli addizionali): senza questo allineamento il tasto sarebbe colorato per una mano e la nota letta nell'altra.
 * Se l'allineamento caricasse una mano con più di [MAX_NOTES_PER_HAND] note insieme, quel gruppo di note resta com'era.
 */
object StaffHands {
    const val MAX_NOTES_PER_HAND = 5
    private const val SAME_TIME_SEC = 0.03

    /** La mano che corrisponde al rigo in cui si scrive la nota. */
    fun handOf(n: SongNote): Hand {
        val left = if (n.hand == Hand.LEFT) n.key < NotationLayout.LEFT_TO_TREBLE_FROM else n.key <= NotationLayout.RIGHT_TO_BASS_UP_TO
        return if (left) Hand.LEFT else Hand.RIGHT
    }

    fun align(song: Song): Song {
        if (song.notes.none { handOf(it) != it.hand && it.hand != Hand.BOTH }) return song
        val out = ArrayList<SongNote>(song.notes.size)
        for (group in song.notes.groupBy { Math.round(it.startSec / SAME_TIME_SEC) }.toSortedMap().values) {
            val moved = group.map { if (it.hand == Hand.BOTH) it else it.copy(hand = handOf(it)) }
            val overloaded = listOf(Hand.LEFT, Hand.RIGHT).any { h -> moved.filter { it.hand == h }.map { it.key }.distinct().size > MAX_NOTES_PER_HAND }
            out += if (overloaded) group else moved
        }
        return song.copy(notes = out.sortedWith(compareBy({ it.startSec }, { it.key })))
    }
}
