package com.gianlucacelante.midipiano.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.gianlucacelante.midipiano.notation.Accidental
import com.gianlucacelante.midipiano.notation.BeamGroup
import com.gianlucacelante.midipiano.notation.Beaming
import com.gianlucacelante.midipiano.notation.Chord
import com.gianlucacelante.midipiano.notation.Chords
import com.gianlucacelante.midipiano.notation.Clef
import com.gianlucacelante.midipiano.notation.KeySignatureSymbol
import com.gianlucacelante.midipiano.notation.NoteNames
import com.gianlucacelante.midipiano.notation.SpacingMap
import com.gianlucacelante.midipiano.notation.NoteState
import com.gianlucacelante.midipiano.notation.NotationLayout
import com.gianlucacelante.midipiano.notation.Rests
import com.gianlucacelante.midipiano.notation.StaffNote
import com.gianlucacelante.midipiano.notation.StaffRest
import com.gianlucacelante.midipiano.song.ChordSymbol
import com.gianlucacelante.midipiano.song.Hand
import com.gianlucacelante.midipiano.song.Song
import kotlin.math.abs

/** Dati già pronti per disegnare lo spartito di un brano (calcolati una volta sola, mai a ogni fotogramma). */
/** Cambio di metro e/o di armatura che comincia a [timeSec]. */
data class SignatureChange(val timeSec: Double, val time: Pair<Int, Int>?, val key: Int?)

class SheetData(
    val chords: List<Chord>, // ordinati per istante
    val beamGroups: List<BeamGroup>, // ordinati per istante
    val beamed: Set<Chord>, // per identità: niente hash dell'accordo a ogni fotogramma
    val keySignatures: Map<Clef, List<KeySignatureSymbol>>,
    val rests: List<StaffRest>, // ordinate per istante
    val chordSymbols: List<ChordSymbol>, // sigle degli accordi, ordinate per istante
    val barLines: List<Double>,
    val keyFifths: Int,
    val timeNumerator: Int,
    val timeDenominator: Int,
    val durationSec: Double = 0.0,
    val firstBarIsPickup: Boolean = false,
    val spacing: SpacingMap = SpacingMap.build(emptyList()),
    /** Cambi di metro e di armatura: (istante, metro nuovo o null, alterazioni nuove o null), per istante. */
    val changes: List<SignatureChange> = emptyList(),
    /** Armature (alterazioni -> simboli per chiave) usate nel brano, e quante alterazioni al massimo (per la larghezza fissa a sinistra). */
    val keySigsByFifths: Map<Int, Map<Clef, List<KeySignatureSymbol>>> = emptyMap(),
    val maxKeyCount: Int = abs(keyFifths),
    val timeAtStart: Pair<Int, Int> = timeNumerator to timeDenominator,
    val timeChangesList: List<com.gianlucacelante.midipiano.song.TimeChange> = emptyList(),
    val keyChangesList: List<com.gianlucacelante.midipiano.song.KeyChange> = emptyList(),
    val simplifiedSpans: List<ClosedFloatingPointRange<Double>> = emptyList(),
    /** Verso dei gambi degli accordi sotto trave (lo decide il gruppo, non la singola nota): serve a nomi e legature. */
    val beamStemUp: Map<Chord, Boolean> = emptyMap(),
    /** Spazi in più sopra il rigo acuto / sotto il rigo basso quando ci sono note molto alte o molto basse (tagli addizionali + nome): così non vengono tagliate. */
    val topExtra: Float = 0f,
    val bottomExtra: Float = 0f,
    /** Numeri di battuta stampati, se diversi dalla sequenza (ritornelli srotolati). */
    val printedBars: List<Int> = emptyList(),
) {
    fun keyFifthsAt(sec: Double): Int { var r = keyFifths; for (c in keyChangesList) { if (c.timeSec <= sec + 1e-6) r = c.fifths else break }; return r }
    fun timeAt(sec: Double): Pair<Int, Int> { var r = timeAtStart; for (c in timeChangesList) { if (c.timeSec <= sec + 1e-6) r = c.numerator to c.denominator else break }; return r }

    /** Istante della prima nota: da qui parte il rigo. */
    val firstSec: Double = chords.minOfOrNull { it.startSec } ?: 0.0

    /** Nome della battuta [bar] per chi legge (con il numero stampato fra parentesi se diverso). */
    fun barLabel(bar: Int): String = com.gianlucacelante.midipiano.song.barLabelOf(bar, printedBars)

    companion object {
        val EMPTY = SheetData(emptyList(), emptyList(), emptySet(), emptyMap(), emptyList(), emptyList(), emptyList(), 0, 4, 4)

        fun build(song: Song): SheetData {
            val chords = Chords.group(NotationLayout.layout(song, Hand.BOTH))
            val byClef = chords.groupBy { it.clef }
            val groups = byClef.values.flatMap { Beaming.groups(it, song) }.sortedBy { it.chords.first().startSec }
            val rests = byClef.values.flatMap { Rests.compute(it, song) }.sortedBy { it.startSec }
            val identity = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Chord, Boolean>())
            identity.addAll(Beaming.beamed(groups))
            val beamUp = java.util.IdentityHashMap<Chord, Boolean>()
            for (g in groups) for (c in g.chords) beamUp[c] = g.stemUp
            val keySigs = Clef.values().associateWith { NotationLayout.keySignature(song.keyFifths, it) }
            val allFifths = (listOf(song.keyFifths) + song.keyChanges.map { it.fifths }).distinct()
            val byFifths = allFifths.associateWith { f -> Clef.values().associateWith { NotationLayout.keySignature(f, it) } }
            // cambi: si disegnano subito dopo la stanghetta e occupano spazio fra la stanghetta e la prima nota
            val times = (song.timeChanges.map { it.timeSec } + song.keyChanges.map { it.timeSec }).distinct().sorted()
            val changes = times.map { t ->
                SignatureChange(t, song.timeChanges.firstOrNull { abs(it.timeSec - t) < 1e-6 }?.let { it.numerator to it.denominator }, song.keyChanges.firstOrNull { abs(it.timeSec - t) < 1e-6 }?.fifths)
            }
            val extra = changes.associate { c -> c.timeSec to (0.8 + (c.key?.let { abs(it) * 1.1 + 0.4 } ?: 0.0) + (if (c.time != null) 2.4 else 0.0)) }
            return SheetData(chords, groups, identity, keySigs, rests, song.chordSymbols.sortedBy { it.timeSec }, song.barLines, song.keyFifths, song.timeNumerator, song.timeDenominator, song.durationSec, (song.barLines.firstOrNull() ?: Double.MAX_VALUE) < song.barDurationSec * 0.9, SpacingMap.build(chords, song.secPerBeat, song.barLines, song.durationSec, song::beatsBetween, extra),
                changes = changes, keySigsByFifths = byFifths, maxKeyCount = allFifths.maxOf { abs(it) }, timeAtStart = song.timeNumerator to song.timeDenominator,
                timeChangesList = song.timeChanges, keyChangesList = song.keyChanges, simplifiedSpans = song.simplifiedSpans, beamStemUp = beamUp,
                // spazio che serve sopra le note più alte (testa + nome + eventuale scostamento per la legatura) e sotto le più basse, oltre ai 5 spazi di margine
                topExtra = (chords.filter { it.clef == Clef.TREBLE }.maxOfOrNull { c -> (c.highest.position - 8) / 2f + 2.3f + (if (c.notes.any { it.tieNext } && !c.stemUp) 1.9f else 0f) }?.let { it - 5f + 0.3f } ?: 0f).coerceAtLeast(0f),
                printedBars = song.printedBars,
                bottomExtra = (chords.filter { it.clef == Clef.BASS }.maxOfOrNull { c -> (0 - c.lowest.position) / 2f + 3.2f + (if (c.notes.any { it.tieNext } && c.stemUp) 1.9f else 0f) }?.let { it - 5f + 0.3f } ?: 0f).coerceAtLeast(0f))
        }
    }
}

// Glifi SMuFL del font Bravura (licenza SIL OFL 1.1, vedi assets/fonts/Bravura-OFL.txt)
private const val G_CLEF = ""
private const val F_CLEF = ""
private const val HEAD_WHOLE = ""
private const val HEAD_HALF = ""
private const val HEAD_BLACK = ""
private const val ACC_FLAT = ""
private const val ACC_NATURAL = ""
private const val ACC_SHARP = ""
private const val DOT = ""
private val FLAG_UP = arrayOf("", "", "") // croma, semicroma, biscroma (gambo in su)
private val FLAG_DOWN = arrayOf("", "", "")
private val CLEFS = Clef.values()
private val REST_GLYPHS: Map<Int, String> = listOf(0xE4E3, 0xE4E4, 0xE4E5, 0xE4E6, 0xE4E7, 0xE4E8).associateWith { String(Character.toChars(it)) }
private val TIME_DIGITS = Array(10) { String(Character.toChars(0xE080 + it)) }

private val Paper = Color(0xFFF8F9FB) // bianco-azzurro, come in Flowkey
private val Ink = Color(0xFF1B1B1B)
private val StaffLine = Color(0xFF555555)
internal val PlayedInk = Color(0xFF1C1C1C) // come in Flowkey: le note già suonate restano scure (diverso da Ink solo per il confronto interno)
private val DimInk = Color(0xFFC4C4C4)
private val CurrentInk = Color(0xFFE65100)
internal val MissedInk = Color(0xFFD32F2F)
internal val OffBeatInk = Color(0xFFE69500) // colpita ma non perfettamente a tempo: ambra, distinta dal rosso delle note sbagliate/mancate
private val CursorBand = Color(0x22000000)
private val LoopHandleInk = Color(0xFFF07F00)
private val GlowShort = Color(0xFFFFC107)    // note brevi: ambra
private val GlowMedium = Color(0xFFFF9800)   // un quarto: arancione
private val GlowLong = Color(0xFFFF5722)     // fino a due quarti: arancione rossastro
private val GlowVeryLong = Color(0xFFE91E63) // note molto lunghe: magenta

/** Legatura di valore: mezzaluna fra due teste, sotto la nota se il gambo va in su (dir = +1) e sopra se va in giù. */
private fun DrawScope.drawTie(x1: Float, x2: Float, y: Float, dir: Float, s: Float) {
    if (x2 - x1 < 1.2f * s) return
    val mid = (x1 + x2) / 2f
    val y0 = y + dir * 0.7f * s
    val path = Path().apply {
        moveTo(x1, y0)
        quadraticBezierTo(mid, y0 + dir * 2.5f * s, x2, y0)
        quadraticBezierTo(mid, y0 + dir * 1.7f * s, x1, y0)
        close()
    }
    drawPath(path, Ink)
}
private val LoopTint = Color(0x1AE65100)
private val SimplifiedTint = Color(0x121E88E5)

private const val HEAD_WIDTH = 1.18f // in spazi del rigo
private const val BEAM_THICKNESS = 0.5f
private const val BEAM_GAP = 0.8f
private const val STAFF_GAP_SPACES = 12.6f // da fondo rigo acuto a fondo rigo basso: 4 + 8,6 di intervallo (misurato su Flowkey)
private const val SYSTEM_SPACES = 9f + STAFF_GAP_SPACES + 5f // margine sopra + rigo acuto + intervallo + rigo basso + margine sotto

/**
 * Spartito a due righi che scorre in orizzontale. La parte sinistra (chiavi, armatura, tempo) è
 * fissa; il cursore indica il punto in cui ci si trova. Il tempo si legge solo in fase di disegno.
 */
@Composable
fun SheetMusicView(
    sheet: SheetData,
    timeProvider: () -> Float,
    noteState: (StaffNote) -> NoteState,
    hand: Hand,
    loopSec: ClosedFloatingPointRange<Double>? = null,
    showNoteNames: Boolean = false,
    modifier: Modifier = Modifier,
    loopBars: IntRange? = null,
    onScrubStart: () -> Unit = {},
    onScrub: (Double) -> Unit = {},
    /** Fine del trascinamento: [velocitySpacesPerSec] è la velocità in avanti (negativa se il dito andava a destra) in spazi del rigo al secondo. */
    onScrubEnd: (velocitySpacesPerSec: Double) -> Unit = {},
    glowByTime: Boolean = true,
    /** Letto in fase di disegno: true = scorrimento ammorbidito (play); false = posizione esatta (fermo o trascinato col dito). */
    smoothScroll: () -> Boolean = { true },
    onLoopEdit: (Int, Int) -> Unit = { _, _ -> },
    /** Istante da segnare con una linea tratteggiata (il punto a cui si riferisce il menù contestuale). */
    markTimeSec: Double? = null,
    /** Tocco prolungato rilasciato sullo spartito: posizione del dito (px nella vista) e istante del brano sotto il dito, per il menù contestuale. */
    onContextMenu: (xPx: Float, yPx: Float, timeSec: Double) -> Unit = { _, _, _ -> },
    /** Un tasto fuori tempo rispetto a una pausa: le pause interessate si colorano (rosso = troppo presto o in pausa, arancio = in ritardo). */
    restFlash: com.gianlucacelante.midipiano.practice.TimingFeedback? = null,
) {
    val context = LocalContext.current
    val typeface = remember { Typeface.createFromAsset(context.assets, "fonts/Bravura.otf") }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val numberPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(60, 60, 60); this.typeface = Typeface.SERIF } }
    val bracePath = remember { Path() }
    val fade = remember { FadeCache() }
    val chordPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(40, 40, 40); this.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) } }
    val lyricPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(40, 40, 40); textAlign = Paint.Align.CENTER; this.typeface = Typeface.SERIF } }
    val headBounds = remember { android.graphics.Rect() }
    val namePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(70, 70, 70); textAlign = Paint.Align.CENTER; isFakeBoldText = true } }

    val localScrub = remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) } // posizione del dito, letta dal disegno
    val barStartsList = remember(sheet) { listOf(0.0) + sheet.barLines }
    // il passaggio si legge al momento del tocco: se fosse una chiave, cambiarlo (selezionando una battuta) interromperebbe il gesto in corso
    val loopBarsNow by androidx.compose.runtime.rememberUpdatedState(loopBars)
    val loopSecNow by androidx.compose.runtime.rememberUpdatedState(loopSec)
    val gestures = Modifier.pointerInput(sheet) {
        val s = minOf(13.dp.toPx(), size.height / (SYSTEM_SPACES + sheet.topExtra + sheet.bottomExtra))
        val cursorX = size.width / 2f
        val sp = sheet.spacing
        fun barIndexAt(t: Double): Int { // numero di battuta (1..n) che contiene l'istante t
            var lo = 0
            var hi = barStartsList.size - 1
            while (lo < hi) { val m = (lo + hi + 1) ushr 1; if (barStartsList[m] <= t + 1e-6) lo = m else hi = m - 1 }
            return lo + 1
        }
        fun timeAtX(px: Float): Double {
            val tNow = timeProvider().toDouble()
            val xNow = if (smoothScroll() && localScrub.floatValue.isNaN()) sp.scrollAt(tNow) else sp.xAt(tNow)
            return sp.timeAt(xNow + (px - cursorX) / s).coerceIn(0.0, sheet.durationSec)
        }
        fun barAtX(px: Float): Int {
            val tNow = timeProvider().toDouble()
            val xNow = if (smoothScroll() && localScrub.floatValue.isNaN()) sp.scrollAt(tNow) else sp.xAt(tNow)
            return barIndexAt(sp.timeAt(xNow + (px - cursorX) / s)).coerceIn(1, barStartsList.size)
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val xStart = sp.xAt(timeProvider().toDouble()) // il trascinamento parte dalla posizione esatta
            var anchorX = xStart // posizione di scorrimento (in spazi) che segue il dito, accumulata a ogni movimento
            var mode = 0 // 0 = scorrimento, 1 = maniglia sinistra del loop, 2 = destra, 3 = selezione col tocco prolungato
            var selStart = 1
            val lb = loopBarsNow
            if (lb != null) {
                // le maniglie stanno sul tratto vero (anche un salto o poche note), non sui bordi di battuta
                val startT = loopSecNow?.start ?: barStartsList[lb.first - 1]
                val endT = loopSecNow?.endInclusive ?: barStartsList.getOrElse(lb.last) { sheet.durationSec }
                val x1 = cursorX + ((sp.barX(startT) - xStart) * s).toFloat()
                val x2 = cursorX + ((sp.barX(endT) - xStart) * s).toFloat()
                val reach = 56.dp.toPx() // zona di presa ampia: le maniglie si afferrano senza precisione
                val d1 = abs(down.position.x - x1)
                val d2 = abs(down.position.x - x2)
                if (d1 < reach && d1 <= d2) mode = 1 else if (d2 < reach) mode = 2
            }
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var started = false
            val onHandle = mode == 1 || mode == 2 // il dito è sulla maniglia del passaggio: trascinando la sposta, tenendola ferma si apre il menù
            if (mode == 0 || onHandle) {
                // Il primo spostamento oltre la soglia avvia lo scorrimento (anche nei gesti rapidi); se il dito resta fermo
                // oltre il tempo del tocco prolungato si seleziona la battuta come loop.
                val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                }
                if (moved != null && !onHandle) {
                    started = true
                    onScrubStart()
                    tracker.addPosition(moved.uptimeMillis, moved.position)
                    anchorX -= (moved.position.x - down.position.x) / s
                    val tt = sp.timeAt(anchorX).coerceIn(0.0, sheet.durationSec)
                    localScrub.floatValue = tt.toFloat()
                    onScrub(tt)
                } else if (moved == null) {
                    if (currentEvent.changes.none { it.id == down.id && it.pressed }) return@awaitEachGesture // tocco breve: lo gestisce il genitore
                    mode = 3 // tocco prolungato: si apre il menù; trascinando si seleziona il tratto (da qui in poi)
                    selStart = barAtX(down.position.x)
                }
            }
            var lastPos = down.position
            var selMoved = false // il tratto cambia solo se il dito si muove: un tocco prolungato fermo non cancella il passaggio attuale
            drag(down.id) { change ->
                change.consume()
                lastPos = change.position
                tracker.addPosition(change.uptimeMillis, change.position)
                when (mode) {
                    0 -> {
                        anchorX -= change.positionChangeIgnoreConsumed().x / s // trascinando a sinistra si avanza (dopo consume() positionChange() vale 0)
                        val tt = sp.timeAt(anchorX).coerceIn(0.0, sheet.durationSec)
                        localScrub.floatValue = tt.toFloat()
                        onScrub(tt)
                    }
                    1 -> { val lbb = loopBarsNow ?: return@drag; onLoopEdit(minOf(barAtX(change.position.x), lbb.last), lbb.last) }
                    2 -> { val lbb = loopBarsNow ?: return@drag; onLoopEdit(lbb.first, maxOf(barAtX(change.position.x), lbb.first)) }
                    else -> {
                        if (!selMoved && (change.position - down.position).getDistance() >= viewConfiguration.touchSlop) selMoved = true
                        if (selMoved) { val b = barAtX(change.position.x); onLoopEdit(minOf(selStart, b), maxOf(selStart, b)) }
                    }
                }
            }
            localScrub.floatValue = Float.NaN
            if (mode == 3) onContextMenu(lastPos.x, lastPos.y, timeAtX(lastPos.x)) // la battuta è già selezionata: ora si offre cosa farne
            if (mode == 0 && started) {
                val vx = tracker.calculateVelocity().x
                onScrubEnd(-vx.toDouble() / s) // il dito verso sinistra = avanti
            }
        }
    }
    Canvas(modifier = modifier.clipToBounds().then(gestures)) {
        val time = localScrub.floatValue.takeUnless { it.isNaN() } ?: timeProvider()
        paint.typeface = typeface
        // Un "spazio" del rigo: ~13 dp (Flowkey ~10, ma qui la tastiera e' piu' bassa e lo spartito ha piu' spazio); mai oltre l'altezza disponibile
        val spaces = SYSTEM_SPACES + sheet.topExtra + sheet.bottomExtra // più spazio se ci sono note molto alte o molto basse
        val s = minOf(13.dp.toPx(), size.height / spaces)
        val top = (size.height - spaces * s) / 2f // il sistema di righi sta al centro dell'area
        paint.textSize = 4f * s

        // Geometria verticale (in spazi): margine 5, violino 4, intervallo 6, basso 4, margine 5
        val trebleBottom = top + (9f + sheet.topExtra) * s
        val bassBottom = trebleBottom + STAFF_GAP_SPACES * s
        val keyCount = sheet.maxKeyCount
        val panelW = (5.8f + keyCount * 1.1f + 3.2f) * s
        val cursorX = size.width / 2f // il cursore sta al centro, come in Flowkey
        val sp = sheet.spacing
        val xNow = if (smoothScroll() && localScrub.floatValue.isNaN()) sp.scrollAt(time.toDouble()) else sp.xAt(time.toDouble()) // in play: media mobile (niente scatti a ogni nota); fermo o col dito: esatto
        val canvas = drawContext.canvas.nativeCanvas

        fun yOf(clef: Clef, pos: Int) = (if (clef == Clef.TREBLE) trebleBottom else bassBottom) - pos * s / 2f
        fun xOf(timeSec: Double) = cursorX + ((sp.xAt(timeSec) - xNow) * s).toFloat()
        fun bx(t: Double) = cursorX + ((sp.barX(t) - xNow) * s).toFloat() // x della stanghetta che apre la battuta a t
        fun glyph(text: String, x: Float, y: Float, color: Color) {
            paint.color = color.toArgb()
            canvas.drawText(text, x, y, paint)
        }

        drawRect(Paper, Offset.Zero, size)
        // Chiavi e righi scorrono con la musica: all'inizio stanno subito a sinistra della prima nota, poi restano fissi a sinistra
        val firstX = xOf(sheet.firstSec)
        val panelX = maxOf(0f, firstX - 4.2f * s - panelW)
        val notesLeft = panelX + panelW
        val endPx = if (sp.hasEnd) cursorX + ((sp.endX - xNow) * s).toFloat() else Float.MAX_VALUE
        drawStaves(s, trebleBottom, bassBottom, panelX, minOf(size.width, endPx))

        // Note, pause e stanghette: scorrono sotto la parte fissa
        clipRect(left = notesLeft) {
            // finestra visibile, in secondi: si ricava dalla spaziatura (le note veloci occupano più spazio)
            val tLeft = sp.timeAt(xNow - ((cursorX - notesLeft) / s + 3.0)).toFloat()
            val tRight = sp.timeAt(xNow + ((size.width - cursorX) / s + 3.0)).toFloat()
            numberPaint.textSize = 1.7f * s
            namePaint.textSize = 1.5f * s
            // misura vera della testa nera (una volta a fotogramma): per centrare l'anello
            val hb = headBounds
            paint.getTextBounds(HEAD_BLACK, 0, HEAD_BLACK.length, hb)
            val headInkCx = (hb.left + hb.right) / 2f
            val headInkCy = (hb.top + hb.bottom) / 2f
            val headInkW = (hb.right - hb.left).toFloat()
            val headInkH = (hb.bottom - hb.top).toFloat()
            loopSec?.let { loop ->
                val x1 = bx(loop.start).coerceAtLeast(notesLeft)
                val x2 = bx(loop.endInclusive).coerceAtMost(size.width)
                if (x2 > x1) drawRect(LoopTint, Offset(x1, trebleBottom - 6f * s), Size(x2 - x1, bassBottom - trebleBottom + 10f * s))
                val e1 = bx(loop.start)
                val e2 = bx(loop.endInclusive)
                if (e1 in notesLeft..size.width) drawLine(CurrentInk, Offset(e1, trebleBottom - 6f * s), Offset(e1, bassBottom + 4f * s), strokeWidth = 3f)
                if (e2 in notesLeft..size.width) drawLine(CurrentInk, Offset(e2, trebleBottom - 6f * s), Offset(e2, bassBottom + 4f * s), strokeWidth = 3f)
            }

            // battute cambiate dalla versione semplificata: velo leggero (la versione facile dice dove ha semplificato)
            for (span in sheet.simplifiedSpans) {
                if (span.endInclusive < tLeft || span.start > tRight) continue
                val sx = maxOf(bx(span.start), notesLeft)
                val ex = minOf(bx(span.endInclusive), size.width)
                if (ex > sx) drawRect(SimplifiedTint, Offset(sx, trebleBottom - 5.2f * s), Size(ex - sx, bassBottom - trebleBottom + 9.2f * s))
            }
            val firstBar = findFirst(sheet.barLines.size, tLeft - 2f) { sheet.barLines[it] }
            for (index in firstBar until sheet.barLines.size) {
                val bar = sheet.barLines[index]
                if (bar > tRight + 2f) break
                val x = cursorX + ((sp.barX(bar) - xNow) * s).toFloat()
                if (x in notesLeft..size.width) {
                    drawLine(StaffLine, Offset(x, trebleBottom - 4f * s), Offset(x, bassBottom), strokeWidth = 1.5f)
                    val label = sheet.barLabel(index + (if (sheet.firstBarIsPickup) 1 else 2)) // con l'attacco in levare la prima battuta intera e' la 1; con i ritornelli srotolati c'è anche il numero stampato
                    // numero della battuta che inizia qui: dopo la stanghetta (a sinistra finirebbe sulle ultime note della battuta prima) e più in alto se sotto ci sono note alte
                    val nx = x + 0.3f * s
                    val nw = numberPaint.measureText(label)
                    var ny = trebleBottom - 4.8f * s
                    val numChords = sheet.chords
                    var k = findFirst(numChords.size, (bar - 1.0).toFloat()) { numChords[it].startSec }
                    while (k < numChords.size) {
                        val ch = numChords[k++]
                        val cxk = xOf(ch.startSec)
                        if (cxk - HEAD_WIDTH * s > nx + nw) break
                        if (ch.clef != Clef.TREBLE || cxk + HEAD_WIDTH * s < nx) continue
                        val rise = if (ch.hasStem && ch.stemUp) 3.6f * s else if (!ch.stemUp && showNoteNames) 1.9f * s else 1.0f * s
                        ny = minOf(ny, yOf(Clef.TREBLE, ch.highest.position) - rise - 0.3f * s)
                    }
                    canvas.drawText(label, nx, ny.coerceAtLeast(1.5f * s), numberPaint)
                }
            }

            // cambi di armatura e di metro in mezzo al brano, subito dopo la stanghetta
            for (ch in sheet.changes) {
                if (ch.timeSec < tLeft - 2f || ch.timeSec > tRight + 2f) continue
                val x0 = bx(ch.timeSec) + 0.7f * s
                for (clef in CLEFS) {
                    var cx = x0
                    ch.key?.let { f ->
                        sheet.keySigsByFifths[f]?.get(clef).orEmpty().forEachIndexed { idx, sym -> glyph(accidentalGlyph(sym.accidental), x0 + idx * 1.1f * s, yOf(clef, sym.position), Ink) }
                        cx += (abs(f) * 1.1f + 0.4f) * s
                    }
                    ch.time?.let { (n, d) -> drawTimeSignature(n, d, cx, s, ::glyph) { pos -> yOf(clef, pos) } }
                }
            }

            chordPaint.textSize = 2.1f * s
            lyricPaint.textSize = 1.9f * s
            val symbols = sheet.chordSymbols
            var cs = findFirst(symbols.size, tLeft - 2f) { symbols[it].timeSec }
            val allChords = sheet.chords
            while (cs < symbols.size && symbols[cs].timeSec <= tRight) {
                val sym = symbols[cs++]
                val sx = xOf(sym.timeSec) + 0.3f * s
                val sw = chordPaint.measureText(sym.text)
                // la sigla sta sopra il rigo, ma sale se sotto di lei ci sono note alte (con il loro gambo o nome): non le copre mai
                var top = Float.MAX_VALUE
                var k = findFirst(allChords.size, (sym.timeSec - 1.0).toFloat()) { allChords[it].startSec }
                while (k < allChords.size) {
                    val ch = allChords[k++]
                    val cxk = xOf(ch.startSec)
                    if (cxk - (HEAD_WIDTH * s) > sx + sw) break
                    if (ch.clef != Clef.TREBLE || cxk + (HEAD_WIDTH * s) < sx) continue
                    val rise = if (ch.hasStem && ch.stemUp) 3.6f * s else if (!ch.stemUp && showNoteNames) 1.9f * s else 1.0f * s
                    top = minOf(top, yOf(Clef.TREBLE, ch.highest.position) - rise)
                }
                canvas.drawText(sym.text, sx, minOf(trebleBottom - 6.9f * s, top - 0.5f * s).coerceAtLeast(2.1f * s), chordPaint)
            }

            val rests = sheet.rests
            var r = findFirst(rests.size, tLeft) { rests[it].startSec }
            while (r < rests.size && rests[r].startSec <= tRight) {
                val rest = rests[r++]
                val flash = if (restFlash != null && restFlash.covers(rest.startSec, rest.endSec)) {
                    if (restFlash.kind == com.gianlucacelante.midipiano.practice.TimingKind.LATE || restFlash.kind == com.gianlucacelante.midipiano.practice.TimingKind.TOO_SHORT) Color(0xFFF2A33A) else Color(0xFFE5484D)
                } else null
                drawRest(rest, xOf(rest.startSec), s, ::yOf, ::glyph, flash)
            }

            val chords = sheet.chords
            var i = findFirst(chords.size, tLeft) { chords[it].startSec }
            var hyphenFrom = Float.NaN // fine della sillaba precedente se finiva con un trattino
            val headW = HEAD_WIDTH * s
            while (i < chords.size && chords[i].startSec <= tRight) {
                val c = chords[i++]
                val beamedChord = c in sheet.beamed
                val cx = xOf(c.startSec)
                if (c.clef == Clef.TREBLE) { // sillaba sotto la nota, fra i due righi
                    val raw = c.notes.firstNotNullOfOrNull { it.lyric }
                    if (raw != null) {
                        val hyphen = raw.endsWith("-")
                        val text = if (hyphen) raw.dropLast(1) else raw
                        val lx = cx
                        val half = lyricPaint.measureText(text) / 2f
                        var ly = trebleBottom + (if (showNoteNames) 5.6f else 3.8f) * s // con i nomi delle note la sillaba scende: nomi e testo non si sovrappongono
                        // se nel basso ci sono note che salgono sopra il rigo proprio sotto la sillaba, la sillaba sale (ma non oltre i nomi delle note acute)
                        var bassTop = Float.MAX_VALUE
                        var trebleLow = trebleBottom
                        var bk = findFirst(chords.size, (c.startSec - 0.8).toFloat()) { chords[it].startSec }
                        while (bk < chords.size && chords[bk].startSec <= c.startSec + 1.0) {
                            val o = chords[bk++]
                            if (abs(xOf(o.startSec) - lx) > half + headW) continue
                            if (o.clef == Clef.BASS) bassTop = minOf(bassTop, yOf(Clef.BASS, o.highest.position) - 0.9f * s)
                            else trebleLow = maxOf(trebleLow, yOf(Clef.TREBLE, o.lowest.position) + (if (showNoteNames) 2.4f else 1.2f) * s)
                        }
                        if (bassTop < ly + 0.4f * s) ly = maxOf(bassTop - 0.25f * s, trebleLow + 2.1f * s).coerceAtMost(ly)
                        canvas.drawText(text, lx, ly, lyricPaint)
                        if (!hyphenFrom.isNaN()) canvas.drawText("-", (hyphenFrom + lx - half) / 2f, ly, lyricPaint) // trattino al centro fra le due sillabe
                        hyphenFrom = if (hyphen) lx + half else Float.NaN
                    }
                }
                for (n in c.notes) { // bagliore dietro le teste da suonare ora
                    if (hand != Hand.BOTH && n.hand != hand) continue
                    val tNow = time.toDouble()
                    val byTime = glowByTime && tNow >= n.startSec - 0.02 && tNow < n.startSec + n.durationSec
                    if (noteState(n) != NoteState.CURRENT && !byTime) continue
                    // intensità: piena all'attacco e sempre più debole finché la nota finisce; colore: più caldo per le note più lunghe
                    val left = if (byTime) (1.0 - ((tNow - n.startSec) / n.durationSec).coerceIn(0.0, 1.0)).toFloat() else 1f
                    val base = when {
                        n.beats <= 0.5 -> GlowShort
                        n.beats <= 1.0 -> GlowMedium
                        n.beats <= 2.0 -> GlowLong
                        else -> GlowVeryLong
                    }
                    // il centro è quello dell'inchiostro della testa (non della sua cella): così l'anello è esattamente attorno alla nota
                    val gx = cx - headW / 2f + (if (n.shifted) headW else 0f) + headInkCx
                    val gy = yOf(c.clef, n.position) + headInkCy
                    val ow = headInkW + 0.45f * s
                    val oh = headInkH + 0.45f * s
                    // alone appena percettibile e un anello sottile aderente alla testa: la nota resta nera e leggibile
                    drawOval(base.copy(alpha = 0.10f + 0.10f * left), Offset(gx - ow / 2f - 0.15f * s, gy - oh / 2f - 0.15f * s), Size(ow + 0.3f * s, oh + 0.3f * s))
                    drawOval(base.copy(alpha = 0.55f + 0.40f * left), Offset(gx - ow / 2f, gy - oh / 2f), Size(ow, oh), style = Stroke(0.12f * s))
                }
                val up = sheet.beamStemUp[c] ?: c.stemUp // sotto trave decide il gruppo
                drawChord(c, cx, s, ::yOf, ::glyph, stem = !beamedChord, names = if (showNoteNames) namePaint else null, stemUp = up) { n -> inkFor(n, noteState, hand) }
                for (n in c.notes) { // legatura: arco fino alla parte successiva, dalla parte opposta al gambo
                    if (n.tieNext) {
                        val x1 = cx + headW + (if (n.dotted) 0.95f * s else 0.2f * s)
                        val x2 = xOf(n.startSec + n.durationSec) - headW * 0.15f
                        drawTie(x1, x2, yOf(c.clef, n.position), if (up) 1f else -1f, s)
                    }
                }
            }

            val groups = sheet.beamGroups
            var g = findFirst(groups.size, tLeft - 2f) { groups[it].chords.first().startSec }
            while (g < groups.size && groups[g].chords.first().startSec <= tRight) {
                drawBeamGroup(groups[g++], ::xOf, s, ::yOf) { n -> inkFor(n, noteState, hand) }
            }
        }

        // Dissolvenza: le note che scorrono verso sinistra sfumano prima di sparire sotto la chiave
        // (all'inizio la prima nota è appena a destra della chiave: nessuna dissolvenza finché non ha cominciato a passarle sotto)
        val scrolled = (panelW + 4.2f * s - firstX).coerceAtLeast(0f)
        val fadeAlpha = (scrolled / (7f * s)).coerceIn(0f, 1f)
        if (fadeAlpha > 0f) drawRect(fade.brush(notesLeft, 7f * s), Offset(notesLeft, 0f), Size(7f * s, size.height), alpha = fadeAlpha)
        drawStaves(s, trebleBottom, bassBottom, notesLeft, notesLeft + 7f * s) // le linee del rigo restano piene

        // Doppia stanghetta finale: sottile + spessa, dopo di essa il rigo non continua
        if (sp.hasEnd && endPx > notesLeft - 2f * s && endPx < size.width + 2f * s) {
            drawLine(StaffLine, Offset(endPx - 0.75f * s, trebleBottom - 4f * s), Offset(endPx - 0.75f * s, bassBottom), strokeWidth = 1.5f)
            drawRect(Ink, Offset(endPx - 0.45f * s, trebleBottom - 4f * s), Size(0.45f * s, bassBottom - trebleBottom + 4f * s))
        }
        // Parte fissa a sinistra: carta + righi + graffa + chiavi + armatura + tempo
        drawRect(Paper, Offset(panelX, 0f), Size(panelW, size.height))
        drawStaves(s, trebleBottom, bassBottom, panelX, panelX + panelW)
        drawLine(StaffLine, Offset(panelX + 1.9f * s, trebleBottom - 4f * s), Offset(panelX + 1.9f * s, bassBottom), strokeWidth = 2f)
        drawBrace(bracePath, panelX + 1.9f * s, trebleBottom - 4f * s, bassBottom, s)
        glyph(G_CLEF, panelX + 2.5f * s, yOf(Clef.TREBLE, 2), Ink)
        glyph(F_CLEF, panelX + 2.5f * s, yOf(Clef.BASS, 6), Ink)
        // armatura e metro in vigore adesso (cambiano durante il brano): la larghezza resta quella dell'armatura più lunga
        val nowSec = time.toDouble().coerceAtLeast(0.0)
        val nowKey = sheet.keySigsByFifths[sheet.keyFifthsAt(nowSec)] ?: sheet.keySignatures
        val (nowNum, nowDen) = sheet.timeAt(nowSec)
        for (clef in CLEFS) {
            nowKey[clef].orEmpty().forEachIndexed { idx, sym ->
                glyph(accidentalGlyph(sym.accidental), panelX + (6.0f + idx * 1.1f) * s, yOf(clef, sym.position), Ink)
            }
            drawTimeSignature(nowNum, nowDen, panelX + (5.8f + keyCount * 1.1f + 0.2f) * s, s, ::glyph) { pos -> yOf(clef, pos) }
        }

        // Segno del menù contestuale: una linea arancione tratteggiata sulla nota a cui si riferiscono le voci
        markTimeSec?.let { mt ->
            val mx = bx(mt)
            if (mx in notesLeft..size.width) {
                drawLine(
                    Color(0xFFF07F00), Offset(mx, trebleBottom - 7f * s), Offset(mx, bassBottom + 5f * s), strokeWidth = 4f,
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                )
                // pallini ai due capi: restano visibili anche se il menù copre il centro
                drawCircle(Color(0xFFF07F00), radius = 0.9f * s, center = Offset(mx, trebleBottom - 7f * s))
                drawCircle(Color(0xFFF07F00), radius = 0.9f * s, center = Offset(mx, bassBottom + 5f * s))
            }
        }

        // Cursore: banda grigia semitrasparente sulla posizione corrente, su entrambi i righi
        drawRect(CursorBand, Offset(cursorX - 1.2f * s, 0f), Size(2.4f * s, size.height)) // banda a tutta altezza
        // Maniglie del loop (come in Flowkey: linguette bianche con una freccia arancione)
        loopSec?.let { loop ->
            val mid = (trebleBottom + bassBottom) / 2f
            val hw = 16.dp.toPx()
            val hh = 58.dp.toPx()
            for ((lx, dir) in listOf(bx(loop.start) to -1f, bx(loop.endInclusive) to 1f)) {
                if (lx < notesLeft - hw || lx > size.width + hw) continue
                drawRoundRect(Color.White, Offset(lx - hw, mid - hh / 2f), Size(2 * hw, hh), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                drawRoundRect(Color(0xFFCCCCCC), Offset(lx - hw, mid - hh / 2f), Size(2 * hw, hh), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = Stroke(1.dp.toPx()))
                val a = 5.dp.toPx()
                drawLine(LoopHandleInk, Offset(lx + dir * a * 0.5f, mid - a * 1.4f), Offset(lx - dir * a * 0.5f, mid), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(LoopHandleInk, Offset(lx - dir * a * 0.5f, mid), Offset(lx + dir * a * 0.5f, mid + a * 1.4f), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }

    }
}

private val GhostLine = Color(0x22000000)

private val tupletPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD_ITALIC) }

/** Il gradiente di dissolvenza è lo stesso a ogni fotogramma: si ricostruisce solo se cambia la posizione o la scala. */
private class FadeCache {
    private var left = Float.NaN
    private var width = Float.NaN
    private var cached: androidx.compose.ui.graphics.Brush? = null
    fun brush(l: Float, w: Float): androidx.compose.ui.graphics.Brush {
        val c = cached
        if (c != null && l == left && w == width) return c
        left = l; width = w
        return androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Paper, Paper.copy(alpha = 0f)), startX = l, endX = l + w).also { cached = it }
    }
}

/** Percorsi dei righi (linee piene e tratteggio fantasma) per una larghezza e una scala: si costruiscono una volta sola. */
private class StaffPaths(s: Float, trebleBottom: Float, bassBottom: Float, width: Float) {
    val lines = Path().also { p -> StaffGeometry.staffLines(s, trebleBottom, bassBottom, width).let { a -> for (i in 0 until a.size / 4) p.addRect(androidx.compose.ui.geometry.Rect(a[i * 4], a[i * 4 + 1], a[i * 4 + 2], a[i * 4 + 3])) } }
    val ghost = Path().also { p -> StaffGeometry.ghostDashes(s, trebleBottom, bassBottom, width).let { a -> for (i in 0 until a.size / 4) p.addRect(androidx.compose.ui.geometry.Rect(a[i * 4], a[i * 4 + 1], a[i * 4 + 2], a[i * 4 + 3])) } }
}

private class StaffCache {
    private var key: List<Float>? = null
    private var paths: StaffPaths? = null
    fun get(s: Float, trebleBottom: Float, bassBottom: Float, width: Float): StaffPaths {
        val c = paths
        val k = key
        if (c != null && k != null && k[0] == s && k[1] == trebleBottom && k[2] == bassBottom && k[3] == width) return c
        return StaffPaths(s, trebleBottom, bassBottom, width).also { paths = it; key = StaffGeometry.key(s, trebleBottom, bassBottom, width) }
    }
}
private val staffCache = StaffCache()

private fun DrawScope.drawStaves(s: Float, trebleBottom: Float, bassBottom: Float, x0: Float, x1: Float) {
    // Linee supplementari "fantasma" (tratteggiate, quasi trasparenti) e linee dei righi: due percorsi costruiti una volta
    // per tutta la larghezza; qui si ritagliano sul tratto richiesto.
    val st = staffCache.get(s, trebleBottom, bassBottom, size.width)
    clipRect(left = x0, top = 0f, right = x1, bottom = size.height) {
        drawPath(st.ghost, GhostLine)
        drawPath(st.lines, StaffLine)
    }
}

/** Graffa che unisce i due righi, a sinistra della linea iniziale (disegno originale con curve). */
private fun DrawScope.drawBrace(path: Path, x: Float, top: Float, bottom: Float, s: Float) {
    val mid = (top + bottom) / 2f
    val w = 1.6f * s
    path.reset()
    path.moveTo(x, top)
    path.cubicTo(x - w, top + (mid - top) * 0.25f, x, top + (mid - top) * 0.75f, x - w, mid)
    path.cubicTo(x, mid + (bottom - mid) * 0.25f, x - w, mid + (bottom - mid) * 0.75f, x, bottom)
    path.cubicTo(x - w * 0.45f, mid + (bottom - mid) * 0.6f, x - w * 1.0f, mid + (bottom - mid) * 0.15f, x - w * 1.05f, mid)
    path.cubicTo(x - w * 1.0f, top + (mid - top) * 0.85f, x - w * 0.45f, top + (mid - top) * 0.4f, x, top)
    path.close()
    drawPath(path, Ink)
}

private fun inkFor(n: StaffNote, noteState: (StaffNote) -> NoteState, hand: Hand): Color = when {
    hand != Hand.BOTH && n.hand != hand -> DimInk // l'altra mano: solo come contesto
    else -> when (noteState(n)) {
        NoteState.PLAYED -> PlayedInk
        NoteState.PLAYED_OFF -> OffBeatInk // giusta ma non perfetta: un po' presto o un po' tardi
        NoteState.CURRENT -> Ink // la nota corrente resta nera: la evidenzia il bagliore
        NoteState.UPCOMING -> Ink
        NoteState.MISSED -> MissedInk
    }
}

private fun accidentalGlyph(a: Accidental) = when (a) {
    Accidental.SHARP -> ACC_SHARP
    Accidental.FLAT -> ACC_FLAT
    Accidental.NATURAL -> ACC_NATURAL
}

/** Teste, alterazioni, punti e tagli di un accordo; il gambo e le code solo se [stem] (altrimenti li disegna la trave). */
private fun DrawScope.drawChord(
    chord: Chord,
    centerX: Float,
    s: Float,
    yOf: (Clef, Int) -> Float,
    glyph: (String, Float, Float, Color) -> Unit,
    stem: Boolean,
    names: Paint?,
    stemUp: Boolean = chord.stemUp,
    inkOf: (StaffNote) -> Color,
) {
    val clef = chord.clef
    val notes = chord.notes
    val headW = HEAD_WIDTH * s
    val left = centerX - headW / 2f
    val hasShifted = notes.any { it.shifted }

    for (n in notes) { // tagli addizionali (poche note: nessuna allocazione)
        for (pos in n.ledgerPositions) {
            val ly = yOf(clef, pos)
            val right = left + headW * (if (hasShifted) 2 else 1)
            drawLine(StaffLine, Offset(left - 0.45f * s, ly), Offset(right + 0.45f * s, ly), strokeWidth = 1.5f)
        }
    }
    var accIndex = 0 // alterazioni sfalsate per non sovrapporsi
    for (k in notes.indices.reversed()) {
        val n = notes[k]
        n.accidental?.let { glyph(accidentalGlyph(it), left - (1.15f + accIndex++ * 0.95f) * s, yOf(clef, n.position), inkOf(n)) }
    }
    for (n in notes) {
        val x = left + if (n.shifted) headW else 0f
        val y = yOf(clef, n.position)
        glyph(if (n.hasStem) (if (n.filled) HEAD_BLACK else HEAD_HALF) else HEAD_WHOLE, x, y, inkOf(n))
        if (names != null && notes.size == 1 && !n.tieFromPrev) { // nome in solfeggio (non sulla nota legata: non si preme di nuovo) sotto la testa (o sopra se il gambo scende)
            val down = !stemUp
            val lift = if (n.tieNext) 1.9f * s else 0f // la legatura passa dalla parte del nome: il nome si scosta
            drawContext.canvas.nativeCanvas.drawText(n.noteName, x + headW / 2f, if (down) y - 1.1f * s - lift else y + 2.0f * s + lift, names)
        }
        if (n.dotted) glyph(DOT, x + headW + 0.35f * s, if (n.position % 2 == 0) y - 0.5f * s else y, inkOf(n))
    }

    if (names != null && notes.size > 1 && !notes.all { it.tieFromPrev }) {
        // accordo: un'unica etichetta con i nomi dal basso all'alto (uno per testa si sovrapporrebbero), sotto la nota più bassa o sopra la più alta se il gambo scende
        val label = chord.namesLabel
        val down = !stemUp
        // negli accordi del basso l'etichetta va sotto (anche sotto il gambo): sopra finirebbe contro il testo del brano, che sta fra i due righi
        val lift = if (notes.any { it.tieNext }) 1.9f * s else 0f // la legatura passa dalla parte dell'etichetta: l'etichetta si scosta
        val y = when {
            clef == Clef.BASS -> yOf(clef, chord.lowest.position) + (if (down) 3.5f * s + 1.8f * s else 2.0f * s) + lift
            down -> yOf(clef, chord.highest.position) - 1.1f * s - lift
            else -> yOf(clef, chord.lowest.position) + 2.0f * s + lift
        }
        // l'etichetta non deve essere più larga dello spazio fra due accordi vicini: si rimpicciolisce per starci
        val full = names.measureText(label)
        val maxW = 4.4f * s
        val saved = names.textSize
        if (full > maxW) names.textSize = saved * (maxW / full).coerceAtLeast(0.6f)
        drawContext.canvas.nativeCanvas.drawText(label, centerX, y, names)
        names.textSize = saved
    }

    if (!stem || !chord.hasStem) return
    val ink = inkOf(notes[0])
    val stemLen = 3.5f * s
    val yLow = yOf(clef, chord.lowest.position)
    val yHigh = yOf(clef, chord.highest.position)
    val up = chord.stemUp
    val stemX = if (up) left + headW - 0.06f * s else left + 0.06f * s
    val yEnd = if (up) yHigh - stemLen else yLow + stemLen
    drawLine(ink, Offset(stemX, if (up) yLow else yHigh), Offset(stemX, yEnd), strokeWidth = 0.12f * s)
    if (chord.flags > 0) glyph((if (up) FLAG_UP else FLAG_DOWN)[chord.flags.coerceAtMost(3) - 1], stemX, yEnd, ink)
}

/** Gambi e travi di un gruppo di accordi brevi (trave piatta; livelli 2 e 3 con "mozziconi" per le note isolate). */
private fun DrawScope.drawBeamGroup(
    group: BeamGroup,
    xOf: (Double) -> Float,
    s: Float,
    yOf: (Clef, Int) -> Float,
    inkOf: (StaffNote) -> Color,
) {
    val chords = group.chords
    val clef = chords[0].clef
    val up = group.stemUp
    val stemLen = 3.3f * s
    val headW = HEAD_WIDTH * s

    var beamY = if (up) Float.MAX_VALUE else -Float.MAX_VALUE
    for (c in chords) {
        val tip = if (up) yOf(clef, c.highest.position) - stemLen else yOf(clef, c.lowest.position) + stemLen
        beamY = if (up) minOf(beamY, tip) else maxOf(beamY, tip)
    }
    var allPlayed = true
    for (c in chords) if (inkOf(c.notes[0]) != PlayedInk) { allPlayed = false; break }
    val beamInk = if (allPlayed) PlayedInk else Ink

    fun stemX(c: Chord): Float {
        val left = xOf(c.startSec) - headW / 2f
        return if (up) left + headW - 0.06f * s else left + 0.06f * s
    }
    for (c in chords) {
        val x = stemX(c)
        drawLine(inkOf(c.notes[0]), Offset(x, if (up) yOf(clef, c.lowest.position) else yOf(clef, c.highest.position)), Offset(x, beamY), strokeWidth = 0.12f * s)
    }
    // terzina: il numero 3 sopra la trave (gambi in su) o sotto (gambi in giù)
    if (chords.size >= 3 && chords.all { c -> c.notes.any { it.isTriplet } }) {
        val cx = (stemX(chords.first()) + stemX(chords.last())) / 2f
        tupletPaint.textSize = 1.7f * s
        tupletPaint.color = beamInk.toArgb()
        val label = "3"
        drawContext.canvas.nativeCanvas.drawText(label, cx - tupletPaint.measureText(label) / 2f, if (up) beamY - 0.7f * s else beamY + 2.1f * s, tupletPaint)
    }
    for (level in 0 until group.maxLevel) {
        val top = if (up) beamY + level * BEAM_GAP * s else beamY - BEAM_THICKNESS * s - level * BEAM_GAP * s
        var i = 0
        while (i < chords.size) {
            if (chords[i].flags <= level) { i++; continue }
            var j = i
            while (j + 1 < chords.size && chords[j + 1].flags > level) j++
            val xa = stemX(chords[i])
            val xb = stemX(chords[j])
            if (j > i) {
                drawRect(beamInk, Offset(xa - 0.06f * s, top), Size(xb - xa + 0.12f * s, BEAM_THICKNESS * s))
            } else { // nota isolata a quel livello: mozzicone verso il vicino
                val stubLen = 1.3f * s
                val x0 = if (i > 0) xa - stubLen else xa
                drawRect(beamInk, Offset(x0, top), Size(stubLen, BEAM_THICKNESS * s))
            }
            i = j + 1
        }
    }
}

private fun DrawScope.drawRest(
    rest: StaffRest,
    x: Float,
    s: Float,
    yOf: (Clef, Int) -> Float,
    glyph: (String, Float, Float, Color) -> Unit,
    flash: Color? = null,
) {
    val (code, dotted) = when {
        rest.beats >= 4.0 -> 0xE4E3 to false
        rest.beats >= 3.0 -> 0xE4E4 to true
        rest.beats >= 2.0 -> 0xE4E4 to false
        rest.beats >= 1.5 -> 0xE4E5 to true
        rest.beats >= 1.0 -> 0xE4E5 to false
        rest.beats >= 0.75 -> 0xE4E6 to true
        rest.beats >= 0.5 -> 0xE4E6 to false
        rest.beats >= 0.25 -> 0xE4E7 to false
        else -> 0xE4E8 to false
    }
    val y = yOf(rest.clef, if (code == 0xE4E3) 6 else 4) // la pausa di semibreve pende dalla quarta linea; le altre stanno sulla centrale
    if (flash != null) { // pausa evidenziata: fondino colorato dietro il simbolo
        drawRoundRect(flash.copy(alpha = 0.22f), Offset(x - 0.1f * s, yOf(rest.clef, 4) - 1.7f * s), Size(2.8f * s, 3.4f * s), androidx.compose.ui.geometry.CornerRadius(0.5f * s))
    }
    val ink = flash ?: Ink
    glyph(REST_GLYPHS.getValue(code), x + 0.5f * s, y, ink)
    if (dotted) glyph(DOT, x + 2.1f * s, yOf(rest.clef, 5), ink)
}

private fun DrawScope.drawTimeSignature(
    numerator: Int,
    denominator: Int,
    x: Float,
    s: Float,
    glyph: (String, Float, Float, Color) -> Unit,
    yOfPos: (Int) -> Float,
) {
    numerator.toString().forEachIndexed { i, d -> glyph(TIME_DIGITS[d - '0'], x + i * 1.6f * s, yOfPos(6), Ink) }
    denominator.toString().forEachIndexed { i, d -> glyph(TIME_DIGITS[d - '0'], x + i * 1.6f * s, yOfPos(2), Ink) }
}

/** Primo indice in [0, size) il cui tempo (da [timeAt]) è >= [time]; la sequenza è ordinata. */
private inline fun findFirst(size: Int, time: Float, timeAt: (Int) -> Double): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (timeAt(mid) < time) lo = mid + 1 else hi = mid
    }
    return lo
}
