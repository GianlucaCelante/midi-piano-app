#!/usr/bin/env python3
"""Indicizza la cartella di ADL Piano MIDI (genere/sottogenere/artista/titolo.mid).

Per ogni file calcola durata, numero di note, note al secondo e un'idea della difficoltà,
poi scrive un JSON e una pagina HTML locale in cui cercare e spuntare i brani da provare.

Uso:
  python tools/index_adl.py <cartella adl-piano-midi> <cartella di uscita>
"""
import json
import sys
from multiprocessing import Pool
from pathlib import Path

import mido


def analyze(args):
    root, path = args
    rel = path.relative_to(root).parts
    genre, sub, artist, title = rel[0], rel[1], rel[2], Path(rel[3]).stem
    rec = {"path": "/".join(rel), "genre": genre, "sub": sub, "artist": artist, "title": title}
    try:
        mid = mido.MidiFile(str(path))
        notes, dur = [], mid.length
        for tr in mid.tracks:
            t = 0
            for m in tr:
                t += m.time
                if m.type == "note_on" and m.velocity > 0 and m.channel != 9:
                    notes.append(m.note)
        if not notes or dur < 20:
            return None
        sec = max(dur, 1.0)
        rec.update(dur=round(dur), notes=len(notes), nps=round(len(notes) / sec, 1),
                   lo=min(notes), hi=max(notes), tracks=sum(1 for t in mid.tracks if any(m.type == "note_on" for m in t)))
        return rec
    except Exception:
        return None


HTML = """<!doctype html><meta charset=utf-8><title>ADL Piano MIDI</title>
<style>body{font:14px system-ui;margin:16px;max-width:1100px}input,select{font:inherit;padding:4px;margin:2px}
table{border-collapse:collapse;width:100%}td,th{padding:3px 6px;border-bottom:1px solid #ddd;text-align:left}
tr:hover{background:#f3f3f3}.n{text-align:right}#sel{white-space:pre;background:#fffbe0;padding:8px;margin-top:8px;max-height:160px;overflow:auto}</style>
<h2>ADL Piano MIDI (<span id=cnt></span>)</h2>
<input id=q placeholder="cerca artista o titolo" size=30>
<select id=g><option value="">tutti i generi</option></select>
<select id=sort><option value=artist>artista</option><option value=nps>note/s (facile prima)</option><option value=dur>durata</option></select>
nps max <input id=maxnps type=number value=8 step=0.5 style="width:60px">
<table><thead><tr><th></th><th>Artista</th><th>Titolo</th><th>Genere</th><th class=n>Durata</th><th class=n>Note/s</th></tr></thead><tbody id=b></tbody></table>
<h3>Selezionati</h3><button onclick="navigator.clipboard.writeText(sel.textContent)">copia</button><div id=sel></div>
<script>
const D=__DATA__;const chosen=new Set();
const qi=document.getElementById('q'),g_=document.getElementById('g'),sortb=document.getElementById('sort');
const gs=[...new Set(D.map(x=>x.genre))].sort();gs.forEach(g=>g_.add(new Option(g,g)));
function render(){const q=qi.value.toLowerCase(),g=g_.value,mx=+maxnps.value||99;
let r=D.filter(x=>(!g||x.genre==g)&&x.nps<=mx&&(x.artist+' '+x.title).toLowerCase().includes(q));
const s=sortb.value;r.sort((a,b)=>s=='artist'?(a.artist+a.title).localeCompare(b.artist+b.title):a[s]-b[s]);
cnt.textContent=r.length+' di '+D.length;
b.innerHTML=r.slice(0,400).map(x=>`<tr><td><input type=checkbox ${chosen.has(x.path)?'checked':''} onchange="tog('${x.path.replace(/'/g,"\\\\'")}',this.checked)"></td><td>${x.artist}</td><td>${x.title}</td><td>${x.genre}/${x.sub}</td><td class=n>${Math.floor(x.dur/60)}:${String(x.dur%60).padStart(2,'0')}</td><td class=n>${x.nps}</td></tr>`).join('')}
function tog(p,on){on?chosen.add(p):chosen.delete(p);sel.textContent=[...chosen].join('\\n')}
[qi,g_,sortb,maxnps].forEach(e=>e.oninput=render);render();
</script>"""


def main():
    root, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    files = [(root, p) for p in sorted(root.rglob("*.mid")) if len(p.relative_to(root).parts) == 4]
    with Pool() as pool:
        recs = [r for r in pool.imap_unordered(analyze, files, chunksize=50) if r]
    recs.sort(key=lambda r: (r["artist"].lower(), r["title"].lower()))
    (out / "adl-index.json").write_text(json.dumps(recs, ensure_ascii=False), "utf-8")
    (out / "adl-index.html").write_text(HTML.replace("__DATA__", json.dumps(recs, ensure_ascii=False)), "utf-8")
    print(f"{len(recs)} brani indicizzati su {len(files)} -> {out}")


if __name__ == "__main__":
    main()
