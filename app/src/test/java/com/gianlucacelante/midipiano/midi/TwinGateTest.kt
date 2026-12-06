package com.gianlucacelante.midipiano.midi

import com.gianlucacelante.midipiano.midi.TwinGate.Decision.*
import com.gianlucacelante.midipiano.song.Hand
import org.junit.Assert.assertEquals
import org.junit.Test

class TwinGateTest {
    @Test fun inAttesaIlTastoGiustoPassaSoloQuandoLoHannoPremutoInDue() {
        val g = TwinGate()
        assertEquals(HOLD, g.decide(Hand.LEFT, 60, setOf(60, 64), 0, true, 0))
        assertEquals(FORWARD, g.decide(Hand.RIGHT, 60, setOf(60, 64), 0, true, 10))
    }

    @Test fun ilTastoSbagliatoPassaSubito() {
        val g = TwinGate()
        assertEquals(FORWARD, g.decide(Hand.LEFT, 61, setOf(60), 0, true, 0))
    }

    @Test fun unNuovoPassoAzzeraChiHaGiaSuonato() {
        val g = TwinGate()
        g.decide(Hand.LEFT, 60, setOf(60), 0, true, 0)
        assertEquals(HOLD, g.decide(Hand.RIGHT, 60, setOf(60), 1, true, 10)) // passo 1: il tasto del passo 0 non vale
    }

    @Test fun aTempoLaSecondaPressioneVicinaNonESbagliata() {
        val g = TwinGate()
        assertEquals(FORWARD, g.decide(Hand.LEFT, 60, emptySet(), 0, false, 0))
        assertEquals(IGNORE, g.decide(Hand.RIGHT, 60, emptySet(), 0, false, 200_000_000L))
        assertEquals(FORWARD, g.decide(Hand.RIGHT, 60, emptySet(), 0, false, 2_000_000_000L))
    }
}
