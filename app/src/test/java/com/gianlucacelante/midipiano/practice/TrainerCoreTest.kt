package com.gianlucacelante.midipiano.practice

import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import com.gianlucacelante.midipiano.song.SongNote
import com.gianlucacelante.midipiano.song.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainerCoreTest {
    private fun n(t: Double, key: Int, hand: Hand = Hand.RIGHT, dur: Double = 0.4) = SongNote(t, dur, key, 80, hand)
    // mano destra: Do4 (0 s) -> Do5 (0,5 s: salto di 12) -> Re5 (1 s) -> Do4 (1,5 s: salto di 14) -> pausa lunga -> Do6 (10 s, oltre il limite di tempo)
    private val song = Song(
        "s", "t", null, SongSource("t", "t"),
        listOf(n(0.0, 60), n(0.5, 72), n(1.0, 74), n(1.5, 60), n(10.0, 84), n(0.0, 40, Hand.LEFT), n(0.5, 41, Hand.LEFT)),
        barLines = listOf(2.0, 4.0),
    )

    @Test
    fun findsBigJumpsOfEachHandSortedByDifficulty() {
        val jumps = JumpFinder.find(song, minSemitones = 7)
        assertEquals(2, jumps.size)
        assertTrue(jumps.all { it.hand == Hand.RIGHT })
        assertEquals(14, jumps[0].semitones) // il più grande (e veloce) per primo
        assertEquals(12, jumps[1].semitones)
    }

    @Test
    fun smallIntervalsAndLongGapsAreNotJumps() {
        val jumps = JumpFinder.find(song, minSemitones = 7)
        assertFalse(jumps.any { it.semitones == 2 }) // 72 -> 74
        assertFalse(jumps.any { it.toKeys.contains(84) }) // dopo 8,5 s di silenzio: non è un salto «di seguito»
        assertEquals(0, JumpFinder.find(song, minSemitones = 20).size)
    }

    @Test
    fun jumpHasStableIdAndBar() {
        val j = JumpFinder.find(song, 7).first { it.semitones == 12 }
        assertEquals(1, j.bar)
        assertEquals("RIGHT:0:500", j.id)
    }

    @Test
    fun barsTargetCoversWholeBars() {
        val t = PracticeTarget.bars(song, 2, 3)
        assertEquals(2.0, t.startSec, 1e-9)
        assertEquals(song.barEndSec(3), t.endSec, 1e-9)
        assertEquals("Battute 2–3", t.label)
        assertEquals("Battuta 1", PracticeTarget.bars(song, 1, 1).label)
    }

    @Test
    fun jumpTargetStartsBeforeAndEndsRightAfterArrival() {
        val j = JumpFinder.find(song, 7).first { it.semitones == 12 }
        val none = PracticeTarget.jump(song, j, marginBefore = 0)
        assertEquals(0.0, none.startSec, 1e-9)
        assertTrue(none.endSec > 0.5 && none.endSec <= 1.0) // dopo l'arrivo (0,5 s), prima del passo successivo (1 s)
        val j2 = JumpFinder.find(song, 7).first { it.semitones == 14 }
        val withMargin = PracticeTarget.jump(song, j2, marginBefore = 1)
        assertEquals(0.5, withMargin.startSec, 1e-9) // un passo prima della partenza (1,0 s)
    }

    @Test
    fun speedPlanOffNeverChangesSpeed() {
        val plan = SpeedPlan(enabled = false)
        assertEquals(0.75, plan.afterLap(0.75, 0, clean = true, messy = false).speed, 1e-9)
    }

    @Test
    fun speedPlanRisesAfterTheChosenNumberOfCleanLaps() {
        val plan = SpeedPlan(enabled = true, cleanLapsToRise = 2, step = 0.05)
        val a = plan.afterLap(0.5, 0, clean = true, messy = false)
        assertEquals(0.5, a.speed, 1e-9); assertEquals(1, a.streak)
        val b = plan.afterLap(0.5, a.streak, clean = true, messy = false)
        assertEquals(0.55, b.speed, 1e-9); assertEquals(0, b.streak)
    }

    @Test
    fun speedPlanStaysOnMildMistakesAndDropsOnMessyLaps() {
        val plan = SpeedPlan(enabled = true)
        val mild = plan.afterLap(0.6, 1, clean = false, messy = false)
        assertEquals(0.6, mild.speed, 1e-9); assertEquals(0, mild.streak)
        assertEquals(0.55, plan.afterLap(0.6, 1, clean = false, messy = true).speed, 1e-9)
        assertEquals(0.6, SpeedPlan(enabled = true, dropOnMess = false).afterLap(0.6, 0, clean = false, messy = true).speed, 1e-9)
    }

    @Test
    fun speedPlanRespectsLimits() {
        val plan = SpeedPlan(enabled = true, cleanLapsToRise = 1)
        assertEquals(SpeedPlan.MAX_SPEED, plan.afterLap(1.49, 0, clean = true, messy = false).speed, 1e-9)
        assertEquals(SpeedPlan.MIN_SPEED, plan.afterLap(0.22, 0, clean = false, messy = true).speed, 1e-9)
        assertEquals(0.75, SpeedPlan.snap(0.74), 1e-9)
    }

    @Test
    fun loopRangeRepeatsAnyStretchInWaitMode() {
        val s = PracticeSession(song, Hand.RIGHT)
        val j = JumpFinder.find(song, 7).first { it.semitones == 12 }
        val t = PracticeTarget.jump(song, j, marginBefore = 0)
        s.setLoopRange(t.startSec, t.endSec)
        s.restart(0L)
        assertEquals(t.startSec, s.regionStartSec, 1e-9)
        assertEquals(NoteResult.STEP_COMPLETED, s.onNoteOn(60, 1L))
        assertEquals(NoteResult.STEP_COMPLETED, s.onNoteOn(72, 2L)) // l'arrivo chiude il giro
        assertEquals(1, s.loopsCompleted)
        assertEquals(1, s.cleanLaps)
        assertEquals(setOf(60), s.expectedKeys) // si riparte dal salto
    }

    @Test
    fun dirtyLapIsNotCounted() {
        val s = PracticeSession(song, Hand.RIGHT)
        val j = JumpFinder.find(song, 7).first { it.semitones == 12 }
        val t = PracticeTarget.jump(song, j, marginBefore = 0)
        s.setLoopRange(t.startSec, t.endSec); s.restart(0L)
        s.onNoteOn(60, 1L)
        s.onNoteOn(61, 2L) // tasto sbagliato
        s.onNoteOn(72, 3L)
        assertEquals(1, s.loopsCompleted)
        assertEquals(0, s.cleanLaps)
    }

    @Test
    fun clearingTheLoopWorksFromRangeToo() {
        val s = PracticeSession(song, Hand.RIGHT)
        s.setLoopRange(0.0, 1.0)
        assertTrue(s.loopRegion != null)
        s.setLoopRange(null, null)
        assertEquals(null, s.loopRegion)
        assertEquals(null, s.loopBars)
    }
}

class JumpStatsTest {
    @Test
    fun countsLapsAndCleanLaps() {
        val s = JumpStats().add("a", 3, 1).add("a", 2, 2)
        assertEquals(5, s.attempts("a")); assertEquals(3, s.clean("a"))
        assertEquals(0, s.attempts("b"))
    }

    @Test
    fun cleanNeverExceedsAttempts() {
        assertEquals(2, JumpStats().add("a", 2, 9).clean("a"))
    }

    @Test
    fun roundTripsThroughText() {
        val s = JumpStats().add("RIGHT:0:500", 4, 2).add("LEFT:1000:1500", 1, 1)
        val back = JumpStats.decode(s.encode())
        assertEquals(s, back)
        assertEquals(JumpStats(), JumpStats.decode("")) 
        assertEquals(JumpStats(), JumpStats.decode("rotto;=;a=x/y"))
    }
}

class JumpGroupAndWaitStartTest {
    private fun n(t: Double, key: Int, hand: Hand = Hand.RIGHT) = SongNote(t, 0.4, key, 80, hand)
    // lo stesso salto Do4 -> Do5 si ripete in tre punti, più un salto diverso Mi4 -> Mi5
    private val song = Song("s", "t", null, SongSource("t", "t"),
        listOf(n(0.0, 60), n(0.5, 72), n(2.0, 60), n(2.5, 72), n(4.0, 64), n(4.5, 76), n(6.0, 60), n(6.5, 72)),
        barLines = listOf(2.0, 4.0, 6.0))

    @Test
    fun identicalJumpsAreGroupedWithTheirOtherBars() {
        val groups = JumpFinder.findGrouped(song, 7)
        // anche le discese contano: 60→72, 72→60, 72→64, 64→76, 76→60
        assertEquals(5, groups.size)
        val same = groups.first { it.jump.fromKeys == setOf(60) && it.jump.toKeys == setOf(72) }
        assertEquals(1, same.jump.bar)
        assertEquals(listOf(2, 4), same.otherBars)
        assertEquals(emptyList<Int>(), groups.first { it.jump.fromKeys == setOf(64) }.otherBars)
    }

    @Test
    fun waitModeStartsFromTheChosenStretchNotFromTheBeginning() {
        val s = PracticeSession(song, Hand.RIGHT)
        s.setLoopRange(4.0, 5.0)
        s.restart(0L)
        assertEquals(setOf(64), s.expectedKeys) // il primo passo del tratto (4,0 s), non il Do iniziale
        assertEquals(4.0, s.currentTimeSec, 1e-9)
        s.onNoteOn(64, 1L)
        s.onNoteOn(76, 2L)
        assertEquals(1, s.loopsCompleted)
        assertEquals(setOf(64), s.expectedKeys)
    }
}

class BookmarksTest {
    private val a = Bookmark("Ponte", 8.0, 12.5, Hand.RIGHT)

    @Test
    fun roundTripsThroughText() {
        val list = listOf(a, Bookmark("Finale | strano; nome", 30.0, 40.0, Hand.LEFT))
        val back = Bookmarks.decode(Bookmarks.encode(list))
        assertEquals(2, back.size)
        assertEquals(a, back[0])
        assertEquals("Finale   strano  nome", back[1].name)
        assertEquals(emptyList<Bookmark>(), Bookmarks.decode("rotto;a|x|y|RIGHT;|1|2|LEFT"))
    }

    @Test
    fun sameStretchAndHandIsReplacedNotDuplicated() {
        val list = Bookmarks.add(Bookmarks.add(emptyList(), a), a.copy(name = "Ponte 2"))
        assertEquals(1, list.size)
        assertEquals("Ponte 2", list[0].name)
        assertEquals(2, Bookmarks.add(list, a.copy(hand = Hand.LEFT)).size)
    }

    @Test
    fun removeByIndex() {
        val list = listOf(a, a.copy(name = "B", startSec = 1.0))
        assertEquals(listOf("B"), Bookmarks.remove(list, 0).map { it.name })
    }
}

class AroundStepTest {
    private fun n(t: Double, key: Int) = SongNote(t, 0.4, key, 80, Hand.RIGHT)
    private val song = Song("s", "t", null, SongSource("t", "t"), listOf(n(0.0, 60), n(0.5, 62), n(1.0, 64), n(1.5, 65)), barLines = listOf(1.0))

    @Test
    fun picksTheNearestNoteAndItsNeighbours() {
        val t = PracticeTarget.aroundStep(song, Hand.RIGHT, 0.55, before = 1, after = 1)!!
        assertEquals(0.0, t.startSec, 1e-9)           // nota precedente
        assertTrue(t.endSec > 1.0 && t.endSec <= 1.5)  // finisce con la nota dopo (1,0 s), prima della successiva
        assertEquals("3 note in battuta 1", t.label)
    }

    @Test
    fun singleNoteAndEdges() {
        val one = PracticeTarget.aroundStep(song, Hand.RIGHT, 1.45, 0, 0)!!
        assertEquals(1.5, one.startSec, 1e-9)
        assertEquals("Una nota in battuta 2", one.label)
        val first = PracticeTarget.aroundStep(song, Hand.RIGHT, 0.0, 3, 0)!! // non esce dal brano
        assertEquals(0.0, first.startSec, 1e-9)
    }
}

class PrintedBarsTest {
    @Test
    fun sequenceMatchingTheScoreKeepsNoLabels() {
        assertEquals(emptyList<Int>(), com.gianlucacelante.midipiano.song.MusicXmlParser.printedBarsOf(listOf(1, 2, 3, 4)))
        assertEquals(emptyList<Int>(), com.gianlucacelante.midipiano.song.MusicXmlParser.printedBarsOf(emptyList()))
    }

    @Test
    fun unrolledRepeatsKeepThePrintedNumbers() {
        val p = com.gianlucacelante.midipiano.song.MusicXmlParser.printedBarsOf(listOf(1, 2, 3, 4, 3, 4, 5))
        assertEquals(listOf(1, 2, 3, 4, 3, 4, 5), p)
        assertEquals("3", com.gianlucacelante.midipiano.song.barLabelOf(3, p))
        assertEquals("5 (3)", com.gianlucacelante.midipiano.song.barLabelOf(5, p))
        assertEquals("7 (5)", com.gianlucacelante.midipiano.song.barLabelOf(7, p))
    }

    @Test
    fun missingOrPickupNumbersAreIgnored() {
        assertEquals(emptyList<Int>(), com.gianlucacelante.midipiano.song.MusicXmlParser.printedBarsOf(listOf(0, 1, 2)))
        assertEquals(emptyList<Int>(), com.gianlucacelante.midipiano.song.MusicXmlParser.printedBarsOf(listOf(1, null, 2)))
        assertEquals("9", com.gianlucacelante.midipiano.song.barLabelOf(9, emptyList()))
    }

    @Test
    fun bundledSongKeepsItsPrintedNumbers() {
        val f = java.io.File("src/main/assets/songs/sadness-and-sorrow.musicxml")
        org.junit.Assume.assumeTrue("brano privato non incluso nel repository", f.exists())
        val song = com.gianlucacelante.midipiano.song.MusicXmlParser.parse(f.readBytes(), "x", "x", null, com.gianlucacelante.midipiano.song.SongSource("t", "t"))
        assertEquals(song.barCount, song.printedBars.size)
        assertEquals("1", song.barLabel(1))
        assertEquals("21 (13)", song.barLabel(21)) // il primo giro di m13 dopo il ritornello e la seconda volta
    }
}
