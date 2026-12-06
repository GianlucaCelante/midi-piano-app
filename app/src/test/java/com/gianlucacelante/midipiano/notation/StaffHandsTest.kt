package com.gianlucacelante.midipiano.notation

import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import com.gianlucacelante.midipiano.song.SongNote
import com.gianlucacelante.midipiano.song.SongSource
import org.junit.Assert.assertEquals
import org.junit.Test

class StaffHandsTest {
    private fun n(t: Double, key: Int, hand: Hand) = SongNote(t, 0.4, key, 80, hand)
    private fun song(vararg notes: SongNote) = Song("s", "t", null, SongSource("t", "t"), notes.toList())

    @Test fun handFollowsTheStaffTheNoteIsWrittenIn() {
        val s = StaffHands.align(song(n(0.0, 72, Hand.LEFT), n(1.0, 45, Hand.RIGHT), n(2.0, 55, Hand.LEFT), n(3.0, 64, Hand.RIGHT)))
        assertEquals(listOf(Hand.RIGHT, Hand.LEFT, Hand.LEFT, Hand.RIGHT), s.notes.map { it.hand }) // violino, basso, come prima, come prima
    }

    @Test fun everyNoteSitsOnTheStaffOfItsHand() {
        val s = StaffHands.align(song(n(0.0, 80, Hand.LEFT), n(0.0, 40, Hand.RIGHT), n(1.0, 60, Hand.LEFT)))
        for (note in s.notes) assertEquals("nota ${note.key}", note.hand, StaffHands.handOf(note))
    }

    @Test fun aHandIsNeverLoadedWithMoreThanFiveNotesAtOnce() {
        // sinistra: 5 note acute insieme alla destra con 2: spostarle tutte darebbe 7 alla destra, quindi il gruppo resta com'era
        val notes = (0 until 5).map { n(0.0, 70 + it * 2, Hand.LEFT) } + listOf(n(0.0, 85, Hand.RIGHT), n(0.0, 87, Hand.RIGHT))
        val s = StaffHands.align(song(*notes.toTypedArray()))
        assertEquals(5, s.notes.count { it.hand == Hand.LEFT })
    }

    @Test fun songWithNothingToMoveIsReturnedAsIs() {
        val song = song(n(0.0, 48, Hand.LEFT), n(0.0, 67, Hand.RIGHT))
        assertEquals(song, StaffHands.align(song))
    }
}
