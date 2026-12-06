#!/usr/bin/env python3
"""Misura se un MIDI per pianoforte è adatto come brano da esercizio e, con --trim, taglia l'attacco muto.

Per ogni file stampa: durata, secondi di silenzio iniziale, % di finestre da 2 s con almeno una nota,
note a destra/sinistra (taglio a Do centrale) e note al secondo.

Uso:
  python tools/check_song.py file1.mid file2.mid ...
  python tools/check_song.py --trim file.mid [-o uscita.mid]   # taglia il silenzio iniziale (a battute intere)
"""
import argparse
import sys
from pathlib import Path

import mido


def note_times(mid):
    """[(secondi, nota)] di tutte le note on (batteria esclusa)."""
    sec, tempo, out = 0.0, 500000, []
    for m in mido.merge_tracks(mid.tracks):
        sec += mido.tick2second(m.time, mid.ticks_per_beat, tempo)
        if m.type == "set_tempo":
            tempo = m.tempo
        elif m.type == "note_on" and m.velocity > 0 and m.channel != 9:
            out.append((sec, m.note))
    return out


def metrics(path):
    mid = mido.MidiFile(str(path))
    ev = note_times(mid)
    if not ev:
        return None
    dur, lead = ev[-1][0], ev[0][0]
    wins = {int(s // 2) for s, _ in ev}
    active = len(wins) / max(1, int(dur // 2) + 1 - int(lead // 2))
    rh = sum(1 for _, n in ev if n >= 60)
    return dict(dur=round(dur), lead=round(lead), active=round(active * 100), rh=rh, lh=len(ev) - rh,
                nps=round(len(ev) / max(dur - lead, 1), 1))


def first_note_tick(mid):
    first = None
    for tr in mid.tracks:
        t = 0
        for m in tr:
            t += m.time
            if m.type == "note_on" and m.velocity > 0 and m.channel != 9:
                first = t if first is None else min(first, t)
                break
    return first or 0


def bar_ticks(mid):
    num, den = 4, 4
    for tr in mid.tracks:
        for m in tr:
            if m.type == "time_signature":
                return mid.ticks_per_beat * 4 * m.numerator // m.denominator
    return mid.ticks_per_beat * 4


def trim_lead(mid, keep_ticks=0):
    """Toglie le battute iniziali vuote (multipli di battuta) mantenendo l'ultimo tempo/metro/programma."""
    bar = bar_ticks(mid)
    cut = (first_note_tick(mid) // bar) * bar - keep_ticks
    if cut <= 0:
        return mid, 0
    out = mido.MidiFile(type=mid.type, ticks_per_beat=mid.ticks_per_beat)
    for tr in mid.tracks:
        events, t = [], 0
        for m in tr:
            t += m.time
            events.append((t, m))
        new = mido.MidiTrack()
        last_new = 0
        carried = {}  # messaggi di configurazione prima del taglio: restano a tick 0
        for t, m in events:
            if t < cut:
                if m.is_meta and m.type in ("set_tempo", "time_signature", "key_signature", "track_name"):
                    carried[m.type] = m
                elif not m.is_meta and m.type in ("program_change", "control_change"):
                    carried[(m.type, getattr(m, "channel", 0), getattr(m, "control", 0))] = m
                elif m.type in ("end_of_track",):
                    pass
                continue
            if carried:
                for c in carried.values():
                    new.append(c.copy(time=0))
                carried = {}
            nt = t - cut
            new.append(m.copy(time=nt - last_new))
            last_new = nt
        if carried:
            for c in carried.values():
                new.append(c.copy(time=0))
        out.tracks.append(new)
    return out, cut


def flatten_tempo(mid):
    """Tiene solo il primo tempo: i rallentando/accelerando del file originale sfasano le battute."""
    out = mido.MidiFile(type=mid.type, ticks_per_beat=mid.ticks_per_beat)
    first = None
    for tr in mid.tracks:
        for m in tr:
            if m.type == "set_tempo":
                first = m.tempo if first is None else first
    for tr in mid.tracks:
        new, carry = mido.MidiTrack(), 0
        done = False
        for m in tr:
            if m.type == "set_tempo":
                carry += m.time
                if not done and first is not None:
                    new.append(m.copy(tempo=first, time=carry)); carry = 0; done = True
                continue
            new.append(m.copy(time=m.time + carry)); carry = 0
        out.tracks.append(new)
    return out, (first or 500000)


def snap_onsets(mid, window_ticks):
    """Allinea al primo gli attacchi che cadono a meno di `window_ticks` l'uno dall'altro (esecuzione dal vivo).
    La durata di ogni nota resta la stessa: si spostano insieme attacco e rilascio."""
    ons = []  # (tick, traccia, indice evento)
    abs_tracks = []
    for ti, tr in enumerate(mid.tracks):
        t, evs = 0, []
        for m in tr:
            t += m.time
            evs.append([t, m])
        abs_tracks.append(evs)
        for ei, (tt, m) in enumerate(evs):
            if m.type == "note_on" and m.velocity > 0 and m.channel != 9:
                ons.append((tt, ti, ei))
    ons.sort()
    shift = {}
    i = 0
    while i < len(ons):
        j = i
        while j + 1 < len(ons) and ons[j + 1][0] - ons[i][0] <= window_ticks:
            j += 1
        for k in range(i, j + 1):
            shift[(ons[k][1], ons[k][2])] = ons[i][0] - ons[k][0]
        i = j + 1
    out = mido.MidiFile(type=mid.type, ticks_per_beat=mid.ticks_per_beat)
    moved = 0
    for ti, evs in enumerate(abs_tracks):
        open_ = {}  # (canale, nota) -> spostamento della nota in corso
        for ei, e in enumerate(evs):
            tt, m = e
            if m.type == "note_on" and m.velocity > 0 and m.channel != 9:
                d = shift.get((ti, ei), 0)
                open_.setdefault((m.channel, m.note), []).append(d)
                e[0] = tt + d
                moved += 1 if d else 0
            elif m.type in ("note_off", "note_on") and m.channel != 9:
                lst = open_.get((m.channel, m.note))
                if lst:
                    e[0] = tt + lst.pop(0)
        evs.sort(key=lambda x: (x[0], 0 if (x[1].type == "note_off" or (x[1].type == "note_on" and x[1].velocity == 0)) else 1))
        new, last = mido.MidiTrack(), 0
        for tt, m in evs:
            new.append(m.copy(time=max(0, tt - last))); last = max(tt, last)
        out.tracks.append(new)
    return out, moved


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="+")
    ap.add_argument("--trim", action="store_true")
    ap.add_argument("--flat-tempo", action="store_true", help="tiene un solo tempo (il primo)")
    ap.add_argument("--snap-ms", type=float, help="allinea gli attacchi più vicini di N millisecondi")
    ap.add_argument("-o", "--out")
    a = ap.parse_args()
    if a.flat_tempo or a.snap_ms:
        for f in a.files:
            mid = mido.MidiFile(f)
            msg = []
            if a.flat_tempo:
                mid, tempo = flatten_tempo(mid)
                msg.append(f"tempo fisso {mido.tempo2bpm(tempo):.0f} bpm")
            if a.snap_ms:
                tempo = next((m.tempo for t in mid.tracks for m in t if m.type == "set_tempo"), 500000)
                win = int(a.snap_ms / 1000 * mid.ticks_per_beat * 1e6 / tempo)
                mid, moved = snap_onsets(mid, win)
                msg.append(f"{moved} attacchi allineati (finestra {win} tick)")
            mid.save(a.out if (a.out and len(a.files) == 1) else f)
            print(f"{Path(f).name}: " + ", ".join(msg))
        return 0
    if a.trim:
        for f in a.files:
            mid = mido.MidiFile(f)
            out, cut = trim_lead(mid)
            dest = a.out if (a.out and len(a.files) == 1) else f
            if cut:
                out.save(dest)
            print(f"{Path(f).name}: tagliati {cut} tick ({cut / mid.ticks_per_beat:.0f} battiti)")
        return 0
    print(f"{'file':50}{'dur':>5}{'lead':>6}{'att%':>6}{'RH':>6}{'LH':>6}{'n/s':>6}")
    for f in a.files:
        m = metrics(f)
        if not m:
            print(f"{Path(f).name:50} nessuna nota")
            continue
        print(f"{Path(f).stem[:49]:50}{m['dur']:5}{m['lead']:6}{m['active']:6}{m['rh']:6}{m['lh']:6}{m['nps']:6}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
