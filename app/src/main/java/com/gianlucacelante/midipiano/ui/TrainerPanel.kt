package com.gianlucacelante.midipiano.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gianlucacelante.midipiano.JumpInfo
import com.gianlucacelante.midipiano.PracticeSnapshot
import com.gianlucacelante.midipiano.Settings
import com.gianlucacelante.midipiano.notation.NoteNames
import com.gianlucacelante.midipiano.practice.Sections
import com.gianlucacelante.midipiano.practice.SpeedPlan
import com.gianlucacelante.midipiano.song.Hand
import kotlin.math.roundToInt

/**
 * «Allenamento» di un brano, fisso accanto allo spartito (non copre le note): tutto a scelta, niente è obbligatorio.
 * Tre schede che si usano insieme o da sole: il passaggio da ripetere, la velocità e l'elenco dei salti difficili.
 */
@Composable
fun TrainerPanel(
    snapshot: PracticeSnapshot,
    onLoop: (Int?, Int?) -> Unit,
    onSpeed: (Double) -> Unit,
    onJump: (String) -> Unit,
    onSettings: (Settings) -> Unit,
    onSaveBookmark: () -> Unit,
    onOpenBookmark: (Int) -> Unit,
    onDeleteBookmark: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.fillMaxHeight().background(FlowColors.Surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Allenamento", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(statusLine(snapshot), color = FlowColors.Muted, fontSize = 13.sp, maxLines = 2)
            }
            Text("✕", color = Color.White, fontSize = 22.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(horizontal = 12.dp, vertical = 6.dp))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val tabs = listOf("Passaggio", "Velocità", "Salti" + if (snapshot.jumps.isNotEmpty()) " ${snapshot.jumps.size}" else "")
            tabs.forEachIndexed { i, label -> Chip(label, tab == i) { tab = i } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                0 -> PassagePanel(snapshot, onLoop, onSaveBookmark, onOpenBookmark, onDeleteBookmark)
                1 -> SpeedPanel(snapshot, onSpeed, onSettings)
                else -> JumpsPanel(snapshot, snapshot.settings, onJump, onSettings)
            }
        }
    }
}

private fun statusLine(s: PracticeSnapshot): String {
    val where = s.loopLabel?.let { "Passaggio: $it" } ?: "Tutto il brano"
    val laps = if (s.loopBars != null) " · giri ${s.loopsCompleted} · puliti ${s.cleanLaps}" else ""
    return "$where$laps"
}

@Composable
private fun SectionTitle(text: String, hint: String? = null) {
    // il titolo è già nella scheda: qui resta solo il suggerimento
    if (hint != null) Text(hint, color = FlowColors.Muted, fontSize = 13.sp)
}

@Composable
private fun Chip(label: String, on: Boolean = false, onClick: () -> Unit) {
    val accent = FlowColors.Accent
    Text(
        label, color = if (on) accent else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) FlowColors.SurfaceHigh else Color.Transparent)
            .border(2.dp, if (on) accent else FlowColors.SurfaceHigh, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun StepperRow(label: String, value: String, onMinus: (() -> Unit)?, onPlus: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Chip("−", false) { onMinus?.invoke() }
        Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Chip("+", false) { onPlus?.invoke() }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = FlowColors.Accent))
    }
}

// ---- 1. passaggio ----

@Composable
private fun PassagePanel(
    s: PracticeSnapshot, onLoop: (Int?, Int?) -> Unit,
    onSaveBookmark: () -> Unit, onOpenBookmark: (Int) -> Unit, onDeleteBookmark: (Int) -> Unit,
) {
    var from by remember(s.loopBars) { mutableIntStateOf(s.loopBars?.first ?: s.currentBar.coerceIn(1, s.barCount)) }
    var to by remember(s.loopBars) { mutableIntStateOf(s.loopBars?.last ?: minOf(s.currentBar + 1, s.barCount).coerceAtLeast(1)) }
    val sections = remember(s.barCount) { Sections.of(s.barCount, 4) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Passaggio", "Scegli cosa ripetere: cambia quando vuoi, anche a metà.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Tutto il brano", s.loopBars == null) { onLoop(null, null) }
            Chip("Da qui · 1 batt.") { onLoop(s.currentBar, s.currentBar) }
            Chip("Da qui · 2 batt.") { onLoop(s.currentBar, minOf(s.currentBar + 1, s.barCount)) }
            Chip("Da qui · 4 batt.") { onLoop(s.currentBar, minOf(s.currentBar + 3, s.barCount)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in sections) Chip(Sections.label(r).replace("Battute ", "").replace("Battuta ", ""), s.loopBars == r) { onLoop(r.first, r.last) }
        }
        StepperRow("Da battuta", from.toString(), { from = (from - 1).coerceAtLeast(1) }, { from = (from + 1).coerceAtMost(to) })
        StepperRow("A battuta", to.toString(), { to = (to - 1).coerceAtLeast(from) }, { to = (to + 1).coerceAtMost(s.barCount) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Ripeti battute $from–$to") { onLoop(from, to) }
            if (s.loopBars != null) Chip("Togli il passaggio") { onLoop(null, null) }
            if (s.loopBars != null) Chip("★ Salva questo passaggio") { onSaveBookmark() }
        }
        if (s.bookmarks.isNotEmpty()) {
            Text("Passaggi salvati", color = FlowColors.Muted, fontSize = 13.sp)
            s.bookmarks.forEachIndexed { i, b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(2.dp, FlowColors.SurfaceHigh, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(b.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Chip("Ripeti") { onOpenBookmark(i) }
                    Chip("Elimina") { onDeleteBookmark(i) }
                }
            }
        }
    }
}

// ---- 2. velocità ----

@Composable
private fun SpeedPanel(s: PracticeSnapshot, onSpeed: (Double) -> Unit, onSettings: (Settings) -> Unit) {
    val st = s.settings
    val pct = (s.speed * 100).roundToInt()
    val bpm = (s.songBpm * s.speed).roundToInt()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Velocità", "Libera: a gradini del 5 %, anche oltre il tempo del brano.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("−5") { onSpeed(SpeedPlan.snap(s.speed - 0.05)) }
            Text("$pct %  ·  ♩ ≈ $bpm", color = FlowColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Chip("+5") { onSpeed(SpeedPlan.snap(s.speed + 0.05)) }
        }
        Slider(
            value = s.speed.toFloat(), onValueChange = { onSpeed(SpeedPlan.snap(it.toDouble())) },
            valueRange = SpeedPlan.MIN_SPEED.toFloat()..SpeedPlan.MAX_SPEED.toFloat(),
            steps = ((SpeedPlan.MAX_SPEED - SpeedPlan.MIN_SPEED) / 0.05).roundToInt() - 1,
            colors = SliderDefaults.colors(thumbColor = FlowColors.Accent, activeTrackColor = FlowColors.Accent),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in listOf(0.25, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.1, 1.2)) Chip("${(v * 100).roundToInt()} %", SpeedPlan.isSame(s.speed, v)) { onSpeed(v) }
        }
        SwitchRow("Sali da solo sul passaggio (spento: decidi tu)", st.trainerAutoSpeed) { onSettings(st.copy(trainerAutoSpeed = it)) }
        if (st.trainerAutoSpeed) {
            StepperRow("…dopo giri puliti di fila", st.trainerAutoSpeedLaps.toString(),
                { onSettings(st.copy(trainerAutoSpeedLaps = (st.trainerAutoSpeedLaps - 1).coerceAtLeast(1))) },
                { onSettings(st.copy(trainerAutoSpeedLaps = (st.trainerAutoSpeedLaps + 1).coerceAtMost(10))) })
            StepperRow("…di quanto sale (%)", st.trainerAutoSpeedStep.toString(),
                { onSettings(st.copy(trainerAutoSpeedStep = (st.trainerAutoSpeedStep - 1).coerceAtLeast(1))) },
                { onSettings(st.copy(trainerAutoSpeedStep = (st.trainerAutoSpeedStep + 1).coerceAtMost(25))) })
            Text("Puliti di fila adesso: ${s.cleanStreak}. Un giro molto sporco fa scendere di poco; uno solo un po' sporco lascia la velocità com'è.", color = FlowColors.Muted, fontSize = 13.sp)
        }
        SwitchRow("Metronomo", st.metronome) { onSettings(st.copy(metronome = it)) }
        SwitchRow("Conto alla rovescia prima di partire", st.countIn) { onSettings(st.copy(countIn = it)) }
    }
}

// ---- 3. salti ----

@Composable
private fun JumpsPanel(s: PracticeSnapshot, st: Settings, onJump: (String) -> Unit, onSettings: (Settings) -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    val shown = if (showAll) s.jumps else s.jumps.take(8)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Salti difficili", "Spostamenti grandi della mano, dal più duro. Toccane uno per ripetere solo quel passaggio.")
        if (s.jumps.isEmpty()) Text("Nessun salto di questa grandezza in questo brano.", color = FlowColors.Muted, fontSize = 14.sp)
        for (info in shown) JumpRow(info, s.settings.noteNames, s.activeJumpId == info.jump.id, s.sheet::barLabel) { onJump(info.jump.id) }
        if (s.jumps.size > 8) Chip(if (showAll) "Mostra meno" else "Mostra tutti (${s.jumps.size})") { showAll = !showAll }
        Text("Impostazioni dei salti", color = FlowColors.Muted, fontSize = 13.sp)
        StepperRow("Salto da (semitoni)", "${st.trainerJumpMin} st.",
            { onSettings(st.copy(trainerJumpMin = (st.trainerJumpMin - 1).coerceAtLeast(3))) },
            { onSettings(st.copy(trainerJumpMin = (st.trainerJumpMin + 1).coerceAtMost(24))) })
        StepperRow("Note prima del salto", st.trainerMargin.toString(),
            { onSettings(st.copy(trainerMargin = (st.trainerMargin - 1).coerceAtLeast(0))) },
            { onSettings(st.copy(trainerMargin = (st.trainerMargin + 1).coerceAtMost(4))) })
    }
}

@Composable
private fun JumpRow(info: JumpInfo, names: Boolean, active: Boolean, barLabel: (Int) -> String, onClick: () -> Unit) {
    val j = info.jump
    val hand = if (j.hand == Hand.LEFT) "sinistra" else "destra"
    val route = if (names) " · ${keyName(j.fromKeys)} → ${keyName(j.toKeys)}" else ""
    val also = if (info.otherBars.isEmpty()) "" else " · ricompare in battuta " + info.otherBars.take(5).joinToString(", ") { barLabel(it) } + if (info.otherBars.size > 5) "…" else ""
    val progress = (if (info.attempts == 0) "mai provato" else "${info.clean} puliti su ${info.attempts}") + also
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (active) FlowColors.SurfaceHigh else Color.Transparent)
            .border(2.dp, if (active) FlowColors.Accent else FlowColors.SurfaceHigh, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Battuta ${barLabel(j.bar)} · mano $hand · ${j.semitones} semitoni$route", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(progress, color = FlowColors.Muted, fontSize = 13.sp)
        }
        Text("Ripeti ›", color = FlowColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private fun keyName(keys: Set<Int>): String {
    val k = keys.sorted()
    val first = NoteNames.italian(k.first())
    return if (k.size == 1) first else "$first+"
}
