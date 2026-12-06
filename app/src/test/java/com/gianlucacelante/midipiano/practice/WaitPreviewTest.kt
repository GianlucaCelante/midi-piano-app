package com.gianlucacelante.midipiano.practice

import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import com.gianlucacelante.midipiano.song.SongNote
import com.gianlucacelante.midipiano.song.SongSource
import org.junit.Assert.assertEquals
import org.junit.Test

/** In «Impara» con lo spartito che scorre, i tasti mostrati devono essere sempre quelli del passo giusto. */
class WaitPreviewTest {
    private fun ns(sec: Double) = (sec * 1e9).toLong()
    private fun n(t: Double, key: Int) = SongNote(t, 0.4, key, 80, Hand.RIGHT)
    private val song = Song("s", "t", null, SongSource("t", "t"),
        listOf(n(0.0, 60), n(4.0, 62), n(8.0, 64), n(12.0, 65)))

    @Test fun afterAStepTheNextOneIsThePreviewNotTheOneAfterIt() {
        val s = PracticeSession(song, Hand.BOTH)
        s.countInEnabled = false
        s.play(0L)
        assertEquals(setOf(60), s.expectedKeys)
        s.onNoteOn(60, ns(0.05))
        s.tick(ns(0.3))
        // il passo a 4 s non è ancora acceso (manca più del margine): è lui l'anteprima, non quello a 8 s
        assertEquals(emptySet<Int>(), s.expectedKeys)
        assertEquals(setOf(62), s.upcomingNotes().map { it.key }.toSet())
        assertEquals(setOf(62), s.upcomingWeights().keys)
    }

    @Test fun theApproachingStepGrowsWithTimeInWaitModeToo() {
        val s = PracticeSession(song, Hand.BOTH)
        s.countInEnabled = false
        s.play(0L)
        s.onNoteOn(60, ns(0.05))
        s.tick(ns(0.3))
        assertEquals(mapOf(62 to 4.0), s.approachTimes()) // il passo in arrivo ha un istante di arrivo: la tastiera lo fa crescere
        s.tick(ns(3.5))
        assertEquals(emptyMap<Int, Double>(), s.approachTimes()) // acceso: l'anteprima è quella fissa del passo dopo
    }

    @Test fun onceTheStepIsLitThePreviewIsTheFollowingOne() {
        val s = PracticeSession(song, Hand.BOTH)
        s.countInEnabled = false
        s.play(0L)
        s.onNoteOn(60, ns(0.05))
        s.tick(ns(3.5)) // a 0,5 s dal passo a 4 s: acceso
        assertEquals(setOf(62), s.expectedKeys)
        assertEquals(setOf(64), s.upcomingNotes().map { it.key }.toSet())
    }
}
