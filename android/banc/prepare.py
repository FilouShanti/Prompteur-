#!/usr/bin/env python3
"""Banc de chansons chantées : prépare le son et les repères, sur la machine qui fait l'essai. Rien n'en est publié.

Lit le jeu de données JamendoLyrics MultiLang (le dépôt f90/jamendolyrics : chansons sous licence Creative Commons,
paroles, heure de chaque mot), n'en garde que les chansons dont la licence n'a pas de clause « NC », et pour chaque
chanson demandée :
  - découpe un extrait, qui commence 3 secondes avant le premier mot chanté ;
  - en isole la voix avec un modèle libre (UVR-MDX-NET, par sherpa-onnx) : c'est ce qui ressemble le plus à un
    chanteur seul devant son téléphone ;
  - écrit voix/voix-<id>.wav (la voix isolée) et voix/voix-<id>m.wav (tout l'orchestre), en 44,1 kHz mono 16 bits,
    ce que le micro du téléphone simulé attend ;
  - écrit songs.json : la langue, les lignes coupées à la largeur d'un téléphone (par la fonction de l'appli) et
    l'heure de chaque ligne et de chaque mot, comptée depuis le début de l'extrait ;
  - écrit paroles/<id>.txt, une ligne de téléphone par ligne : ce que l'appli souffle au moteur quand on le demande.
Les chansons sont numérotées s00, s01… dans l'ordre (langue, fichier), toujours le même.
N'affiche que des nombres, jamais de paroles.

usage : prepare.py <dossier jamendolyrics> <sortie> <durée de l'extrait en s> <classpath de Coupe> <modèle UVR> <id>...
"""
import csv, json, os, subprocess, sys, time
import numpy as np
import soundfile as sf
import sherpa_onnx

src, dst, dur, cp, model = sys.argv[1], sys.argv[2], float(sys.argv[3]), sys.argv[4], sys.argv[5]
ids = sys.argv[6:]
WIDTH = '23'   # lettres par ligne sur un téléphone ordinaire
RATE = 44100
os.makedirs(os.path.join(dst, 'voix'), exist_ok=True)
os.makedirs(os.path.join(dst, 'paroles'), exist_ok=True)
env = dict(os.environ); env.pop('JAVA_TOOL_OPTIONS', None); env.pop('_JAVA_OPTIONS', None)

rows = sorted((r for r in csv.DictReader(open(os.path.join(src, 'JamendoLyrics.csv'), encoding='utf-8')) if 'NC' not in r['LicenseType']),
              key=lambda r: (r['Language'], r['Filepath']))

m = sherpa_onnx.OfflineSourceSeparationModelConfig(num_threads=4)
m.uvr = sherpa_onnx.OfflineSourceSeparationUvrModelConfig(model=model)
cfg = sherpa_onnx.OfflineSourceSeparationConfig(model=m)
assert cfg.validate(), "modèle de séparation refusé"
sep = sherpa_onnx.OfflineSourceSeparation(cfg)


def save(path, a):
    """Écrit un son mono, ramené à un niveau de voix proche du micro."""
    peak = float(np.max(np.abs(a))) or 1.0
    sf.write(path, (a * (0.8 / peak)).astype('float32'), RATE, subtype='PCM_16')


songs = []
for i, r in enumerate(rows):
    sid = f's{i:02d}'
    if sid not in ids:
        continue
    base = r['Filepath'][:-4]
    lines = []
    with open(os.path.join(src, 'annotations', 'lines', base + '.csv'), encoding='utf-8') as fh:
        for row in csv.DictReader(fh):
            lines.append(row['lyrics_line'])
    words = [w.rstrip('\n') for w in open(os.path.join(src, 'lyrics', base + '.words.txt'), encoding='utf-8')]
    words = [w for w in words if w.strip()]
    times = []
    with open(os.path.join(src, 'annotations', 'words', base + '.csv'), encoding='utf-8') as fh:
        for row in csv.DictReader(fh):
            times.append((float(row['word_start']), float(row['word_end'])))
    assert len(words) == len(times), (sid, len(words), len(times))
    start = max(0.0, times[0][0] - 3.0)
    # les lignes, coupées comme l'appli les coupe, chacune avec l'heure de ses mots
    text = '\n'.join(l.replace('\t', ' ').replace('\n', ' ') for l in lines) + '\n'
    cut = subprocess.run(['java', '-cp', cp, 'CoupeKt', WIDTH], input=text, capture_output=True, text=True, env=env, check=True).stdout.split('\n')
    k, out, ok = 0, [], True
    for line, parts in zip(lines, cut):
        parts = [p for p in parts.split('\t') if p.strip()]
        if sum(len(p.split()) for p in parts) != len(line.split()):
            ok = False
        for p in parts:
            seg = times[k:k + len(p.split())]; k += len(p.split())
            if not seg:
                ok = False; continue
            out.append([round(seg[0][0] - start, 3), round(seg[-1][1] - start, 3), p])
    if k != len(words):
        ok = False
    with open(os.path.join(dst, 'paroles', sid + '.txt'), 'w', encoding='utf-8') as fh:
        fh.write(''.join(l[2] + '\n' for l in out))
    # le son : l'extrait, puis sa voix isolée
    tmp = os.path.join(dst, 'tmp.wav')
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', f'{start:.3f}', '-t', f'{dur:.3f}', '-i', os.path.join(src, 'mp3', r['Filepath']),
                    '-ac', '2', '-ar', str(RATE), tmp], check=True)
    a, sr = sf.read(tmp, dtype='float32', always_2d=True)
    os.remove(tmp)
    t0 = time.time()
    stems = [np.asarray(x.data) for x in sep.process(sr, np.ascontiguousarray(a.T)).stems]
    voice = stems[0]   # la voix d'abord
    voice = voice.mean(axis=0) if voice.ndim == 2 else voice
    save(os.path.join(dst, 'voix', f'voix-{sid}.wav'), voice)
    save(os.path.join(dst, 'voix', f'voix-{sid}m.wav'), a.mean(axis=1))
    sung = sum(1 for a0, b0 in times if b0 - start <= dur)
    songs.append(dict(id=sid, lang=r['Language'], genre=r['Genre'], dur=len(a) / sr, lines=out,
                      words=[[round(a0 - start, 3), round(b0 - start, 3), w] for (a0, b0), w in zip(times, words)]))
    print(f"{sid} {r['Language']:8} {r['Genre']:9} extrait de {len(a) / sr:.0f} s à partir de {start:.0f} s : {sung} mots chantés, "
          f"{sum(1 for l in out if l[1] <= dur)} lignes de téléphone, voix isolée en {time.time() - t0:.0f} s{'' if ok else ', ÉCART entre les lignes et les mots'}", flush=True)
json.dump(songs, open(os.path.join(dst, 'songs.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print(len(songs), "chansons prêtes")
