package com.gianlucacelante.midipiano.notation

import com.gianlucacelante.midipiano.song.ChordSongParser
import com.gianlucacelante.midipiano.song.MidiFileParser
import com.gianlucacelante.midipiano.song.MusicXmlParser
import com.gianlucacelante.midipiano.song.SongFormat
import com.gianlucacelante.midipiano.song.SongIndex
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Sui brani veri: dopo l'allineamento il colore della mano coincide con il rigo in quasi tutte le note (restano solo i gruppi che sovraccaricherebbero una mano). */
class StaffHandsOnBundledSongsTest {
    @Test fun handColorsFollowTheStaffOnAllBundledSongs() {
        val dir = File("src/main/assets/songs")
        var total = 0
        var mismatched = 0
        var before = 0
        for (e in SongIndex.parse(File(dir, "index.json").readText())) {
            val bytes = File(dir, e.file).readBytes()
            val song = when (e.format) {
                SongFormat.MIDI -> MidiFileParser.parse(bytes, e.id, e.title, e.composer, e.source())
                SongFormat.MUSICXML -> MusicXmlParser.parse(bytes, e.id, e.title, e.composer, e.source())
                SongFormat.CHORDS -> ChordSongParser.parse(bytes, e.id, e.source(), e.title, false)
            }
            val aligned = StaffHands.align(song)
            total += aligned.notes.size
            before += song.notes.count { StaffHands.handOf(it) != it.hand }
            mismatched += aligned.notes.count { StaffHands.handOf(it) != it.hand }
        }
        assertTrue("note non allineate: $mismatched su $total (prima $before)", mismatched <= total / 500) // meno dello 0,2%
    }
}
