package com.gianlucacelante.midipiano.midi

import com.gianlucacelante.midipiano.song.Hand
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardSplitTest {
    @Test fun halves() {
        val s = KeyboardSplit(60)
        assertEquals(Hand.LEFT, s.halfOf(59)); assertEquals(Hand.RIGHT, s.halfOf(60))
    }

    @Test fun senzaCentriNonSposta() {
        val s = KeyboardSplit(60)
        assertEquals(64, s.press(64)); assertEquals(48, s.press(48))
    }

    @Test fun destraAllineataAlRegistroDelBrano() {
        val s = KeyboardSplit(60)
        s.setTargetCenter(Hand.RIGHT, 87) // brano scritto alto: la metà 60..90 va portata di un'ottava su
        assertEquals(76, s.press(64))
        assertEquals(12, s.octaveShift(64))
    }

    @Test fun sinistraAllineata() {
        val s = KeyboardSplit(60)
        s.setTargetCenter(Hand.LEFT, 43) // metà bassa centrata su 45: nessuno spostamento
        assertEquals(0, s.octaveShift(45))
        s.setTargetCenter(Hand.LEFT, 31)
        assertEquals(-12, s.octaveShift(45))
    }

    @Test fun ilRilascioUsaLoStessoTastoDellaPressione() {
        val s = KeyboardSplit(60)
        s.setTargetCenter(Hand.RIGHT, 87)
        val on = s.press(64)
        s.setTargetCenter(Hand.RIGHT, 64) // il brano cambia mentre il tasto è giù
        assertEquals(on, s.release(64))
    }

    @Test fun centroEMediana() {
        assertEquals(64, KeyboardSplit.centerOf(listOf(60, 72, 64)))
        assertEquals(null, KeyboardSplit.centerOf(emptyList()))
    }

    @Test fun conUnaManoSoloLaSuaMetaVieneGiudicata() {
        val s = KeyboardSplit(60)
        assertEquals(true, s.judges(70, Hand.RIGHT)); assertEquals(false, s.judges(50, Hand.RIGHT))
        assertEquals(true, s.judges(50, Hand.LEFT)); assertEquals(false, s.judges(70, Hand.LEFT))
        assertEquals(true, s.judges(50, Hand.BOTH)); assertEquals(true, s.judges(70, Hand.BOTH))
    }

    @Test fun stesseNoteLeDueMetaSuonanoLoStessoRegistro() {
        val s = KeyboardSplit(60)
        s.twin = true
        s.setTwinCenter(64) // metà bassa 21..60 (centro 40): +24; metà alta 60..108 (centro 84): -24
        assertEquals(64, s.press(40)); assertEquals(60, s.press(84))
    }
}
