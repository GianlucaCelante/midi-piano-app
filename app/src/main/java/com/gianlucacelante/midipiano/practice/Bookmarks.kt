package com.gianlucacelante.midipiano.practice

import com.gianlucacelante.midipiano.song.Hand

/** Un passaggio salvato: tratto del brano (secondi al tempo originale) e mano. */
data class Bookmark(val name: String, val startSec: Double, val endSec: Double, val hand: Hand)

/** I segnalibri di un brano. Si salvano come testo («nome|inizio|fine|mano» separati da «;»). Logica pura. */
object Bookmarks {
    fun add(list: List<Bookmark>, b: Bookmark): List<Bookmark> {
        val clean = b.copy(name = clean(b.name))
        // lo stesso tratto con la stessa mano si aggiorna (nuovo nome), non si duplica
        val rest = list.filterNot { same(it, clean) }
        return (rest + clean).takeLast(MAX)
    }

    fun remove(list: List<Bookmark>, index: Int): List<Bookmark> = list.filterIndexed { i, _ -> i != index }

    fun encode(list: List<Bookmark>): String = list.joinToString(";") { "${clean(it.name)}|${it.startSec}|${it.endSec}|${it.hand.name}" }

    fun decode(text: String): List<Bookmark> = text.split(';').mapNotNull { part ->
        val f = part.split('|')
        if (f.size != 4) return@mapNotNull null
        val s = f[1].toDoubleOrNull() ?: return@mapNotNull null
        val e = f[2].toDoubleOrNull() ?: return@mapNotNull null
        val h = runCatching { Hand.valueOf(f[3]) }.getOrNull() ?: return@mapNotNull null
        if (e <= s || f[0].isBlank()) null else Bookmark(f[0], s, e, h)
    }

    private fun same(a: Bookmark, b: Bookmark) = a.hand == b.hand && kotlin.math.abs(a.startSec - b.startSec) < 1e-3 && kotlin.math.abs(a.endSec - b.endSec) < 1e-3
    private fun clean(name: String) = name.replace('|', ' ').replace(';', ' ').trim().take(40).ifBlank { "Passaggio" }
    const val MAX = 30
}
