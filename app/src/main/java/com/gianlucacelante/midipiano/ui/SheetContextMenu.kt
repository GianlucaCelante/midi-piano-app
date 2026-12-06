package com.gianlucacelante.midipiano.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.gianlucacelante.midipiano.PracticeSnapshot
import com.gianlucacelante.midipiano.practice.Jump
import com.gianlucacelante.midipiano.practice.SpeedPlan
import com.gianlucacelante.midipiano.song.Hand
import kotlin.math.roundToInt

/** Punto toccato a lungo sullo spartito: posizione (px nella vista dello spartito) e istante del brano. */
data class SheetPoint(val x: Float, val y: Float, val timeSec: Double)

/** Cosa si può fare dal menù: tutte funzioni dell'«Allenamento», riferite al punto toccato. */
class SheetMenuActions(
    val onLoop: (Int?, Int?) -> Unit,
    val onAround: (timeSec: Double, before: Int, after: Int) -> Unit,
    val onEdge: (isStart: Boolean, timeSec: Double) -> Unit,
    val onJump: (String) -> Unit,
    val onSpeed: (Double) -> Unit,
    val onHand: (Hand) -> Unit,
    val onSaveBookmark: () -> Unit,
    val onOpenTrainer: () -> Unit,
)

/**
 * Menù contestuale sullo spartito (tocco prolungato), a colonne vicino al dito: battute da ripetere, poche note intorno
 * (e il salto che passa di lì), estremi del passaggio, velocità e mano. Niente è obbligatorio: si sceglie quello che serve.
 */
@Composable
fun SheetContextMenu(
    point: SheetPoint,
    snapshot: PracticeSnapshot,
    jump: Jump?,
    actions: SheetMenuActions,
    onDismiss: () -> Unit,
) {
    val bar = remember(point, snapshot.barCount) { barOf(snapshot, point.timeSec) }
    val position = remember(point) { NearFingerPosition(point.x, point.y) }
    fun act(run: () -> Unit): () -> Unit = { run(); onDismiss() }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(FlowColors.Surface).padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text("Battuta ${snapshot.sheet.barLabel(bar)}", color = FlowColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MenuColumn("Ripeti") {
                    Entry("Questa battuta", act { actions.onLoop(bar, bar) })
                    Entry("Con la prossima", act { actions.onLoop(bar, minOf(bar + 1, snapshot.barCount)) })
                    Entry("4 battute da qui", act { actions.onLoop(bar, minOf(bar + 3, snapshot.barCount)) })
                    if (snapshot.loopBars != null) Entry("Togli il passaggio", act { actions.onLoop(null, null) })
                }
                MenuColumn("Poche note") {
                    Entry("Con la nota prima", act { actions.onAround(point.timeSec, 1, 0) })
                    Entry("Con la nota dopo", act { actions.onAround(point.timeSec, 0, 1) })
                    Entry("Frase di 4 note", act { actions.onAround(point.timeSec, 1, 2) })
                    if (jump != null) Entry("Salto · ${jump.semitones} semitoni", act { actions.onJump(jump.id) }, bold = true)
                }
                MenuColumn("Il passaggio") {
                    Entry("Inizia qui", act { actions.onEdge(true, point.timeSec) })
                    Entry("Finisce qui", act { actions.onEdge(false, point.timeSec) })
                    if (snapshot.loopBars != null) Entry("★ Salva", act { actions.onSaveBookmark() })
                    Entry("Apri il pannello", act { actions.onOpenTrainer() })
                }
                MenuColumn("Velocità ${(snapshot.speed * 100).roundToInt()} %") {
                    Entry("Più lenta (−5 %)", act { actions.onSpeed(SpeedPlan.snap(snapshot.speed - 0.05)) })
                    Entry("Più veloce (+5 %)", act { actions.onSpeed(SpeedPlan.snap(snapshot.speed + 0.05)) })
                    Entry("Metà (50 %)", act { actions.onSpeed(0.5) })
                    Entry("Tempo del brano", act { actions.onSpeed(1.0) })
                }
                MenuColumn("Mano") {
                    Entry("Solo destra", act { actions.onHand(Hand.RIGHT) }, selected = snapshot.hand == Hand.RIGHT)
                    Entry("Solo sinistra", act { actions.onHand(Hand.LEFT) }, selected = snapshot.hand == Hand.LEFT)
                    Entry("Due mani", act { actions.onHand(Hand.BOTH) }, selected = snapshot.hand == Hand.BOTH)
                }
            }
        }
    }
}

/** Il menù compare sotto il dito (o sopra se non c'è posto) e non esce mai dallo schermo. */
private class NearFingerPosition(private val x: Float, private val y: Float) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val fx = anchorBounds.left + x.roundToInt()
        val fy = anchorBounds.top + y.roundToInt()
        val left = (fx - popupContentSize.width / 2).coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8))
        // resta dentro l'area dello spartito (non copre la tastiera con i tasti accesi): sulla metà opposta a quella del dito
        val inLowerHalf = fy > anchorBounds.center.y
        val top = if (inLowerHalf) anchorBounds.top + 6 else anchorBounds.bottom - popupContentSize.height - 6
        return IntOffset(left, top.coerceAtLeast(anchorBounds.top.coerceAtLeast(0)))
    }
}

private fun barOf(snapshot: PracticeSnapshot, timeSec: Double): Int = snapshot.sheet.barLines.count { it <= timeSec + 1e-6 }.plus(1).coerceIn(1, snapshot.barCount)

@Composable
private fun MenuColumn(title: String, content: @Composable () -> Unit) {
    Column(Modifier.width(176.dp)) {
        Text(title, color = FlowColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp))
        content()
    }
}

@Composable
private fun Entry(label: String, onClick: () -> Unit, bold: Boolean = false, selected: Boolean = false) {
    Text(
        label, color = if (selected) FlowColors.Accent else Color.White, fontSize = 14.sp, fontWeight = if (bold || selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
