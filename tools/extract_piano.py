#!/usr/bin/env python3
"""Riduce un MIDI multitraccia (es. Lakh clean_midi) a un arrangiamento per solo pianoforte.

Uscita: MIDI di tipo 1 con 3 tracce: tempo/metro, mano destra (melodia), mano sinistra
(basso + accordi). Il parser dell'app assegna le mani in base all'altezza media delle
tracce, quindi la destra deve restare più acuta della sinistra.

Euristica:
- ignora batteria (canale 10) e tracce con pochissime note;
- melodia = traccia più "monofonica" e con più note nella zona 55-90, con preferenza
  per voce/lead/fiati/violino, oppure indicata con --melody;
- basso = traccia con programma 32-39 (o la più grave);
- accordi = note delle altre tracce armoniche, ridotte a 3 note per mezza battuta.

Uso:
  python tools/extract_piano.py "Piano Man.mid" --info
  python tools/extract_piano.py "Piano Man.mid" -o out.mid [--melody 7] [--bass 8]
"""
import argparse
import sys
from collections import defaultdict
from pathlib import Path

import mido

LEAD_PROGRAMS = set(range(52, 55)) | set(range(56, 80)) | set(range(80, 88)) | {40, 41, 22, 21, 23}
BASS_PROGRAMS = set(range(32, 40))
NAME_HINTS = ("voc", "voice", "melod", "lead", "sing", "canto", "vox")


class Part:
    def __init__(self, idx, name, channel, program):
        self.idx, self.name, self.channel, self.program = idx, name, channel, program
        self.notes = []  # (start, end, pitch, velocity)

    @property
    def mean(self):
        return sum(n[2] for n in self.notes) / len(self.notes)

    def polyphony(self):
        """Media delle note contemporanee all'attacco di una nota (1.0 = monofonica)."""
        ev = sorted(self.notes)
        if not ev:
            return 1.0
        active, total = [], 0
        for s, e, *_ in ev:
            active = [x for x in active if x > s]
            active.append(e)
            total += len(active)
        return total / len(ev)

    def label(self):
        return f"{self.idx}/ch{self.channel} prog{self.program} '{self.name}'"


def read_parts(mid):
    """Una Part per ogni (traccia, canale) non di batteria, con note in tick assoluti."""
    parts, tempo_meta = {}, []
    for ti, track in enumerate(mid.tracks):
        t = 0
        name = track.name or ""
        prog = defaultdict(int)
        open_ = {}
        for msg in track:
            t += msg.time
            if msg.type in ("set_tempo", "time_signature", "key_signature"):
                tempo_meta.append((t, msg))
            elif msg.type == "program_change":
                prog[msg.channel] = msg.program
            elif msg.type == "note_on" and msg.velocity > 0:
                if msg.channel == 9:
                    continue
                open_.setdefault((msg.channel, msg.note), []).append((t, msg.velocity))
            elif msg.type in ("note_off", "note_on") and msg.channel != 9:
                st = open_.get((msg.channel, msg.note))
                if st:
                    s, v = st.pop(0)
                    key = (ti, msg.channel)
                    p = parts.setdefault(key, Part(ti, name, msg.channel, prog[msg.channel]))
                    p.program = prog[msg.channel]
                    if t > s:
                        p.notes.append((s, t, msg.note, v))
    return [p for p in parts.values() if len(p.notes) >= 20], tempo_meta


def melody_score(p):
    if p.program in BASS_PROGRAMS:
        return -1
    in_range = sum(1 for n in p.notes if 55 <= n[2] <= 90) / len(p.notes)
    mono = 1.0 / max(p.polyphony(), 1.0)
    score = len(p.notes) ** 0.5 * in_range * mono ** 2
    if p.program in LEAD_PROGRAMS:
        score *= 1.6
    if any(h in p.name.lower() for h in NAME_HINTS):
        score *= 3
    if 62 <= p.mean <= 80:
        score *= 1.3
    return score


def fold(pitch, lo, hi):
    while pitch < lo:
        pitch += 12
    while pitch > hi:
        pitch -= 12
    return pitch


def octave_shift(notes, target_lo, target_hi):
    """Spostamento in ottave che porta la mediana dentro [lo, hi]."""
    ps = sorted(n[2] for n in notes)
    med = ps[len(ps) // 2]
    shift = 0
    while med + shift < target_lo:
        shift += 12
    while med + shift > target_hi:
        shift -= 12
    return shift


def monophonic(notes):
    """Una sola nota per volta: vince la più acuta, la precedente viene accorciata."""
    out = []
    for s, e, p, v in sorted(notes, key=lambda n: (n[0], -n[2])):
        if out and out[-1][0] == s:
            continue  # stessa partenza: tiene la più acuta (già in testa)
        if out and out[-1][1] > s:
            ps, pe, pp, pv = out[-1]
            out[-1] = (ps, s, pp, pv)
        out.append((s, e, p, v))
    return [n for n in out if n[1] - n[0] > 0]


def build_chords(parts, tpb, end_tick, step_beats=2):
    """Per ogni finestra di `step_beats` battiti: le 3 classi di altezza più pesanti."""
    win = tpb * step_beats
    weights = defaultdict(lambda: defaultdict(float))
    for p in parts:
        for s, e, pitch, v in p.notes:
            w0, w1 = s // win, max(s, e - 1) // win
            for w in range(w0, w1 + 1):
                a, b = max(s, w * win), min(e, (w + 1) * win)
                if b > a:
                    weights[w][pitch % 12] += (b - a) * (0.5 + v / 127)
    chords = []
    for w in sorted(weights):
        pcs = sorted(weights[w].items(), key=lambda kv: -kv[1])[:3]
        pcs = sorted(pc for pc, _ in pcs)
        # voicing compatto nella zona 53-69
        base = 53
        notes = []
        for pc in pcs:
            n = base + ((pc - base) % 12)
            notes.append(n)
        chords.append((w * win, min((w + 1) * win, end_tick), sorted(notes)))
    return chords


def pick(parts, melody_idx, bass_idx):
    ranked = sorted(parts, key=melody_score, reverse=True)
    melody = None
    if melody_idx is not None:
        melody = next((p for p in parts if p.idx == melody_idx), None)
    melody = melody or ranked[0]
    bass = None
    if bass_idx is not None:
        bass = next((p for p in parts if p.idx == bass_idx), None)
    if bass is None:
        cands = [p for p in parts if p is not melody and p.program in BASS_PROGRAMS]
        if not cands:
            cands = sorted((p for p in parts if p is not melody), key=lambda p: p.mean)[:1]
        bass = cands[0] if cands else None
    harmony = [p for p in parts if p is not melody and p is not bass and p.mean >= 40]
    return melody, bass, harmony, ranked


def to_track(events, channel, program, name):
    tr = mido.MidiTrack()
    tr.append(mido.MetaMessage("track_name", name=name, time=0))
    tr.append(mido.Message("program_change", channel=channel, program=program, time=0))
    msgs = []
    for s, e, p, v in events:
        msgs.append((s, 1, mido.Message("note_on", channel=channel, note=p, velocity=v)))
        msgs.append((e, 0, mido.Message("note_off", channel=channel, note=p, velocity=0)))
    msgs.sort(key=lambda m: (m[0], m[1]))
    last = 0
    for t, _, m in msgs:
        m.time = t - last
        last = t
        tr.append(m)
    tr.append(mido.MetaMessage("end_of_track", time=0))
    return tr


PIANO_PROGRAMS = set(range(0, 6))  # pianoforti acustici ed elettrici


def extract_original_piano(path, split=60, info=False):
    """Prende solo le tracce di pianoforte del file, com'erano, e le divide in due mani."""
    mid = mido.MidiFile(path)
    parts, meta = read_parts(mid)
    piano = [p for p in parts if p.program in PIANO_PROGRAMS]
    if info:
        for p in sorted(parts, key=lambda p: p.idx):
            print(f"  {p.label():50} note={len(p.notes):5} media={p.mean:5.1f} {'PIANO' if p in piano else ''}")
    if not piano:
        raise SystemExit("nel file non c'è nessuna traccia di pianoforte (programmi 0-5)")
    notes = sorted(n for p in piano for n in p.notes)
    rh = [n for n in notes if n[2] >= split]
    lh = [n for n in notes if n[2] < split]
    if not rh or not lh:
        raise SystemExit("il pianoforte usa una sola zona della tastiera: provare --split diverso")
    out = mido.MidiFile(type=1, ticks_per_beat=mid.ticks_per_beat)
    t0 = mido.MidiTrack()
    last = 0
    for t, m in sorted(meta, key=lambda x: x[0]):
        t0.append(m.copy(time=t - last))
        last = t
    t0.append(mido.MetaMessage("end_of_track", time=0))
    out.tracks += [t0, to_track(rh, 0, 0, "Mano destra"), to_track(lh, 1, 0, "Mano sinistra")]
    return out, piano, len(rh), len(lh)


def extract(path, melody_idx=None, bass_idx=None, info=False):
    mid = mido.MidiFile(path)
    parts, meta = read_parts(mid)
    if not parts:
        raise SystemExit("nessuna traccia strumentale con abbastanza note")
    melody, bass, harmony, ranked = pick(parts, melody_idx, bass_idx)
    if info:
        for p in sorted(parts, key=lambda p: p.idx):
            tag = "MELODIA" if p is melody else "BASSO" if p is bass else "armonia" if p in harmony else ""
            print(f"  {p.label():50} note={len(p.notes):5} media={p.mean:5.1f} poly={p.polyphony():.2f} "
                  f"score={melody_score(p):6.1f} {tag}")
    tpb = mid.ticks_per_beat
    end_tick = max(n[1] for p in parts for n in p.notes)

    mel = monophonic(melody.notes)
    sh = octave_shift(mel, 67, 77)
    rh = [(s, e, fold(p + sh, 55, 91), v) for s, e, p, v in mel]

    lh = []
    if bass:
        bn = monophonic([(s, e, -p, v) for s, e, p, v in bass.notes])  # monofonica: vince la più grave
        bn = [(s, e, -p, v) for s, e, p, v in bn]
        bsh = octave_shift(bn, 38, 48)
        lh += [(s, e, fold(p + bsh, 28, 55), v) for s, e, p, v in bn]
    if harmony:
        for s, e, notes in build_chords(harmony, tpb, end_tick):
            for n in notes:
                lh.append((s, e - tpb // 8 if e - s > tpb // 4 else e, n, 64))

    out = mido.MidiFile(type=1, ticks_per_beat=tpb)
    t0 = mido.MidiTrack()
    last = 0
    for t, m in sorted(meta, key=lambda x: x[0]):
        m = m.copy(time=t - last)
        last = t
        t0.append(m)
    t0.append(mido.MetaMessage("end_of_track", time=0))
    out.tracks.append(t0)
    out.tracks.append(to_track(rh, 0, 0, "Mano destra"))
    out.tracks.append(to_track(lh, 1, 0, "Mano sinistra"))
    return out, melody, bass, len(rh), len(lh)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("midi")
    ap.add_argument("-o", "--out")
    ap.add_argument("--melody", type=int, help="indice traccia della melodia")
    ap.add_argument("--bass", type=int, help="indice traccia del basso")
    ap.add_argument("--original-piano", action="store_true",
                    help="tiene solo le tracce di pianoforte del file, senza riduzione")
    ap.add_argument("--split", type=int, default=60, help="nota che separa le mani (default 60)")
    ap.add_argument("--info", action="store_true", help="mostra le tracce e le scelte")
    a = ap.parse_args()
    if a.original_piano:
        out, piano, nr, nl = extract_original_piano(a.midi, a.split, a.info)
        print(f"tracce piano: {[p.label() for p in piano]} | note RH={nr} LH={nl} | durata={out.length:.0f}s")
        if a.out:
            out.save(a.out)
            print("salvato", a.out)
        return 0
    out, melody, bass, nr, nl = extract(a.midi, a.melody, a.bass, a.info)
    print(f"melodia: {melody.label()} | basso: {bass.label() if bass else '-'} | note RH={nr} LH={nl} | "
          f"durata={out.length:.0f}s")
    if a.out:
        out.save(a.out)
        print("salvato", a.out)


if __name__ == "__main__":
    sys.exit(main())
