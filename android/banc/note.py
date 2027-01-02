#!/usr/bin/env python3
"""Banc de chansons chantées : note ce qu'un téléphone simulé a entendu de chaque chanson, et ce que le suivi de
l'appli en fait.

Pour chaque passage (un moteur d'écoute, un son) il lit :
  <dossier>/<passage>.evt : ce que l'essai BancTest a écrit dans le journal du téléphone (heure du téléphone, mots) ;
  <dossier>/<passage>.inj : ce que injecte.py a écrit (heure d'envoi de chaque seconde de son, horloges comparées).
Il ramène chaque mot entendu à l'instant de la chanson où il est arrivé, puis mesure :
  - la part des mots des paroles retrouvés, le retard médian d'un mot sur sa fin chantée, les trous ;
  - la ligne allumée par le suivi de l'appli (Rejoue.kt), sans puis avec le suivi au rythme : part du temps chanté où
    la bonne ligne est allumée, lignes allumées trop tôt, reprises après un passage sans paroles, reculs.
Il n'affiche que des nombres : ni paroles ni mots entendus.

usage : note.py <songs.json> <dossier> <classpath de Rejoue> <passage> [<passage>...]
"""
import bisect, json, os, re, statistics, subprocess, sys, unicodedata


def norm(text):
    s = unicodedata.normalize('NFD', text.lower())
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn')
    return [w for w in re.split(r'[^a-z0-9]+', s) if w]


def lcs(a, b):
    """Paires (i, j) d'une plus longue sous-suite commune, dans l'ordre."""
    n, m = len(a), len(b)
    prev, rows = [0] * (m + 1), []
    for i in range(1, n + 1):
        cur, ai = [0] * (m + 1), a[i - 1]
        for j in range(1, m + 1):
            cur[j] = prev[j - 1] + 1 if ai == b[j - 1] else max(prev[j], cur[j - 1])
        rows.append(cur)
        prev = cur
    pairs, i, j = [], n, m
    while i > 0 and j > 0:
        if a[i - 1] == b[j - 1] and rows[i - 1][j] == (rows[i - 2][j - 1] if i > 1 else 0) + 1:
            pairs.append((i - 1, j - 1)); i -= 1; j -= 1
        elif (rows[i - 2][j] if i > 1 else 0) >= rows[i - 1][j - 1]:
            i -= 1
        else:
            j -= 1
    return pairs[::-1]


# ------------------------------------------------------------------ ce que le téléphone et l'envoi du son ont écrit

def load_inj(path):
    """Par chanson : les deux horloges comparées (machine, téléphone), et l'heure d'envoi de chaque instant du son."""
    sync, sent = {}, {}
    for l in open(path, errors='replace'):
        p = l.split()
        try:
            if len(p) == 4 and p[0] == 'sync':
                sync[p[1]] = (float(p[2]), float(p[3]))
            elif len(p) == 4 and p[0] == 't':
                if float(p[2]) == 0:
                    sent[p[1]] = []  # un envoi qui (re)commence
                sent.setdefault(p[1], []).append((float(p[3]), float(p[2])))  # (heure de la machine, seconde du son)
        except ValueError:
            pass
    return sync, sent


def load_evt(path):
    """Par chanson : ses événements (temps du téléphone en ms, genre, suite), du lancement de l'écoute à « F »."""
    runs, key, before = {}, None, []
    for l in open(path, errors='replace'):
        p = l.rstrip('\r\n').split(' ')
        if len(p) < 2 or p[0] not in ('K', 'H', 'S', 'W', 'A', 'P', 'E', 'X', 'F') or not p[1].isdigit() or (p[0] == 'K' and len(p) < 3):
            continue
        e = (int(p[1]), p[0], p[2:])
        if p[0] == 'K':
            key = p[2]; runs[key] = before + [e]; before = []
        elif key is None:
            before.append(e)  # l'écoute est lancée un instant avant que le son soit demandé
            if p[0] == 'S' and p[2:3] == ['OFF']:
                before = []   # la fin de l'écoute d'avant
        else:
            runs[key].append(e)
            if p[0] == 'F':
                key = None
    return runs


def clock(sync, sent, wait=0.0):
    """Rend la fonction qui, d'un temps du téléphone (ms depuis son démarrage), donne l'instant de la chanson (s).
    [wait] : le temps que le son a attendu dans le simulateur avant que le micro s'ouvre."""
    host0, up0 = sync
    hs = [h for h, _ in sent]

    def at(ms):
        h = host0 + ms / 1000.0 - up0 - wait
        if not sent:
            return 0.0
        k = bisect.bisect_right(hs, h) - 1
        if k < 0:
            return sent[0][1] - (hs[0] - h)
        if k >= len(sent) - 1:
            return sent[-1][1] + (h - hs[-1])
        (h1, a1), (h2, a2) = sent[k], sent[k + 1]
        return a1 + (a2 - a1) * (h - h1) / max(1e-6, h2 - h1)
    return at


def stream(events, at):
    """Les mots entendus, dans l'ordre, chacun avec l'instant de la chanson où il a pris sa forme finale."""
    words = []  # [instant, mot]
    for ms, kind, rest in events:
        if kind != 'H' or len(rest) < 2:
            continue
        total, got, t = int(rest[0]), rest[2:], at(ms)
        del words[total:]
        first = total - len(got)
        for k, w in enumerate(got):
            i = first + k
            if i < 0:
                continue
            while len(words) < i:
                words.append([t, ''])
            if i == len(words):
                words.append([t, w])
            elif words[i][1] != w:
                words[i] = [t, w]
    return [(t, x) for t, w in words for x in norm(w)]


# ------------------------------------------------------------------ les mesures

def hearing(song, hyp):
    """Part des mots retrouvés, retard médian, plus long trou chanté sans un mot retrouvé, temps passé dans des trous de plus de 5 s."""
    ref = [(b, x) for a, b, w in song['words'] if b <= song['dur'] for x in norm(w)]
    pairs = lcs([w for _, w in ref], [w for _, w in hyp])
    got = [False] * len(ref)
    delays = []
    for i, j in pairs:
        got[i] = True
        delays.append(hyp[j][0] - ref[i][0])
    holes, last, missed = [], None, []
    for (t, _), g in zip(ref, got):
        if g:
            if missed:
                holes.append((missed[0] if last is None else last, t, len(missed)))
            missed, last = [], t
        else:
            missed.append(t)
    if missed:
        holes.append((missed[0] if last is None else last, missed[-1], len(missed)))

    def sung(a, b):  # un trou ne compte que le temps où l'on chante
        ts = [t for t, _ in ref if a <= t <= b]
        return sum(min(y - x, 4.0) for x, y in zip(ts, ts[1:])) if len(ts) > 1 else 0.0
    lens = [sung(a, b) for a, b, n in holes if n >= 3]
    med = lambda xs: statistics.median(xs) if xs else float('nan')
    half = len(delays) // 2
    # le retard du début et celui de la fin de la chanson : s'il grandit, c'est que le son a pris du retard en route
    return dict(ref=len(ref), hyp=len(hyp), recall=len(pairs) / max(1, len(ref)), precision=len(pairs) / max(1, len(hyp)),
                delay=med(delays), delay1=med(delays[:half]), delay2=med(delays[half:]), hole=max(lens, default=0.0),
                holes5=sum(x for x in lens if x > 5))


def timeline(path):
    return [(float(a), int(b)) for a, b in (l.split('\t') for l in open(path) if l.strip())]


def following(song, tl):
    """La ligne allumée contre la ligne chantée, sur les lignes entières de l'extrait."""
    L = [l for l in song['lines'] if l[1] <= song['dur']]
    if len(L) < 2:
        return None
    times = [t for t, _ in tl]
    starts, ends, n = [l[0] for l in L], [l[1] for l in L], len(L)

    def lit(t):
        return tl[max(0, bisect.bisect_right(times, t) - 1)][1]
    cnt, tot, t = dict(ok=0, late1=0, lost=0, early=0), 0, starts[0]
    while t <= ends[-1]:
        cur = max(0, bisect.bisect_right(starts, t) - 1); l = lit(t); tot += 1
        gap = t >= ends[cur]
        if l == cur or (gap and l == cur + 1): cnt['ok'] += 1
        elif l > cur: cnt['early' if l - cur == 1 or (gap and l - cur == 2) else 'lost'] += 1
        elif l == cur - 1: cnt['late1'] += 1
        else: cnt['lost'] += 1
        t += 0.1
    r = {k: 100.0 * v / tot for k, v in cnt.items()}
    # lignes allumées avant la fin de la ligne d'avant, et retard à l'allumage
    first = [None] * n
    for tt, l in tl:
        for i in range(min(l, n - 1), -1, -1):
            if first[i] is not None: break
            first[i] = tt
    late = [first[i] - starts[i] for i in range(1, n) if first[i] is not None]
    early = [ends[i - 1] - first[i] for i in range(1, n) if first[i] is not None and 0 < ends[i - 1] - first[i] < 3]
    r.update(n=n - 1, soon=len(early), soon5=sum(1 for e in early if e > 0.5), late=late)
    # reprises après 3 s sans paroles
    res = dict(n=0, ok=0, ahead=0, behind=0, far=0.0, tot=0.0)
    for i in range(1, n):
        if starts[i] - ends[i - 1] < 3: continue
        res['n'] += 1
        d = lit(starts[i] - 0.1) - i
        if d >= 1: res['ahead'] += 1
        elif d <= -2: res['behind'] += 1
        else: res['ok'] += 1
        t = ends[i - 1]
        while t < starts[i]:
            res['tot'] += 0.1
            if lit(t) > i: res['far'] += 0.1
            t += 0.1
    r['resume'] = res
    # reculs et sauts
    r['back'] = sum(1 for (_, a), (_, b) in zip(tl, tl[1:]) if b < a)
    r['jump'] = sum(1 for (_, a), (_, b) in zip(tl, tl[1:]) if b - a >= 3)
    r['mins'] = (ends[-1] - starts[0]) / 60
    return r


def mean(xs):
    xs = [x for x in xs if x == x]
    return sum(xs) / len(xs) if xs else float('nan')


def main():
    songs_path, work, cp, tags = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:]
    songs = {s['id']: s for s in json.load(open(songs_path, encoding='utf-8'))}
    env = dict(os.environ); env.pop('JAVA_TOOL_OPTIONS', None); env.pop('_JAVA_OPTIONS', None)
    for tag in tags:
        evt, inj = os.path.join(work, tag + '.evt'), os.path.join(work, tag + '.inj')
        if not os.path.exists(evt) or not os.path.exists(inj):
            print(f"== {tag} : rien d'enregistré"); continue
        runs, (sync, sent) = load_evt(evt), load_inj(inj)
        rows, todo = [], []
        for key, events in runs.items():
            base = key.rstrip('m')  # « s03m » : la même chanson, avec tout l'orchestre
            if base not in songs or key not in sync or not sent.get(key):
                if base in songs: print(f"== {tag} {key} : le son n'est pas parti ou l'horloge manque, ignorée")
                continue
            hs = sent[key]
            sent_s = hs[-1][1]
            stretch = (hs[-1][0] - hs[0][0]) - (hs[-1][1] - hs[0][1])  # le simulateur a retenu le son ce temps-là
            # L'écoute n'était pas ouverte quand le son est parti : il a attendu dans le simulateur, et tout ce qui suit
            # arrive au micro avec ce retard.
            asked = next(e for e in events if e[1] == 'K')
            wait = 0.0
            if asked[2][1:2] != ['ON']:
                on = next((ms for ms, kind, rest in events if kind == 'S' and rest[:1] == ['ON'] and ms >= asked[0]), None)
                wait = max(0.0, sync[key][0] + on / 1000.0 - sync[key][1] - hs[0][0]) if on is not None else float('nan')
            ways = {}
            for _, kind, rest in events:
                if kind == 'W' and rest: ways[rest[0]] = ways.get(rest[0], 0) + 1
            s = dict(songs[base], dur=min(songs[base]['dur'], sent_s + 0.5))  # un son retenu n'est pas allé au bout
            at = clock(sync[key], hs, wait if wait == wait else 0.0)
            hyp = stream(events, at)
            path = os.path.join(work, f"{tag}.{key}.rejoue")
            with open(path, 'w', encoding='utf-8') as fh:
                for _, _, text in s['lines']:
                    fh.write('L\t' + text.replace('\t', ' ').replace('\n', ' ') + '\n')
                for ms, kind, rest in events:
                    if kind == 'H' and len(rest) >= 2:
                        fh.write(f"H\t{max(0, round(at(ms) * 1000))}\t{rest[0]}\t{rest[1]}\t{' '.join(rest[2:])}\n")
                fh.write(f"E\t{round(s['dur'] * 1000)}\n")
            todo.append(path)
            rows.append([key, s, hearing(s, hyp), path, sent_s, stretch, wait, ways])
        if not rows:
            print(f"== {tag} : aucune chanson"); continue
        for name, paced in (('sans', '0'), ('avec', '1')):
            subprocess.run(['java', '-cp', cp, 'RejoueKt'] + todo, check=True, env={**env, 'PACED': paced, 'SUFFIX': name})
        print(f"\n== {tag} : ce que le moteur entend, puis la ligne allumée sans et avec le suivi au rythme (juste / une ligne de retard / perdu / en avance, en % du temps chanté)")
        print("   (son : secondes de son envoyées ; retenu : temps où le simulateur n'a pas pris le son ; attente : temps entre le départ du son et l'ouverture du micro ; retard : d'un mot sur sa fin chantée, médiane, puis dans la première et la seconde moitié ; écoutes : combien ont été lancées, et comment)")
        print(f"{'':6}{'langue':9}{'son':>5} {'retenu':>6} {'attente':>7} {'mots':>5} {'retrouvés':>9} {'l appli compte':>16} {'justes':>7} {'retard':>7} {'début':>6} {'fin':>6} {'trou':>5} {'trous>5s':>8}   {'sans le rythme':^19}   {'avec le rythme':^19}   écoutes")
        by = {}
        short = dict(EMBEDDED='embarquée', OFFLINE='sans internet', ONLINE='par internet', PHONE='du téléphone')
        for key, s, h, path, sent_s, stretch, wait, ways in rows:
            f = {n: following(s, timeline(f"{path}.{n}")) for n in ('sans', 'avec')}
            cell = lambda r: ' '.join(f"{r[c]:3.0f}%" for c in ('ok', 'late1', 'lost', 'early')) if r else ' ' * 19
            how = ', '.join(f"{short.get(w, w)} {n}" for w, n in ways.items()) or 'aucune'
            # ce que l'appli compte elle-même : mots retrouvés sur mots chantés, entre deux mots confirmés
            try: g, n = (int(x) for x in open(f"{path}.avec.compte").read().split())
            except (OSError, ValueError): g, n = 0, 0
            h['app'] = (g, n)
            own = f"{100 * g / n:3.0f}% de {n:3d}" if n else '   aucun mot'
            print(f"{key:6}{s['lang'][:8]:9}{sent_s:4.0f}s {stretch:5.1f}s {wait:6.1f}s {h['ref']:5d} {h['recall']*100:8.0f}% {own:>16} {h['precision']*100:6.0f}% {h['delay']:6.1f}s {h['delay1']:5.1f}s {h['delay2']:5.1f}s {h['hole']:4.0f}s {h['holes5']:7.0f}s   {cell(f['sans'])}   {cell(f['avec'])}   {how}")
            by.setdefault((s['lang'], key.endswith('m')), []).append((h, f))
        for (lang, mix), rs in sorted(by.items()):
            g, n = sum(h['app'][0] for h, _ in rs), sum(h['app'][1] for h, _ in rs)
            print(f"-- {lang}, {'tout l orchestre' if mix else 'voix isolée'}, {len(rs)} chansons : mots retrouvés {mean([h['recall'] for h, _ in rs])*100:.0f} % (l'appli en compte {100 * g / max(1, n):.0f} % sur {n} mots), "
                  f"justes parmi les mots rendus {mean([h['precision'] for h, _ in rs])*100:.0f} %, retard médian {statistics.median([h['delay'] for h, _ in rs if h['delay'] == h['delay']] or [float('nan')]):.1f} s, "
                  f"temps dans des trous de plus de 5 s : {sum(h['holes5'] for h, _ in rs):.0f} s")
            for name in ('sans', 'avec'):
                fs = [f[name] for _, f in rs if f[name]]
                if not fs: continue
                n = sum(f['n'] for f in fs); late = [x for f in fs for x in f['late']]
                res = {k: sum(f['resume'][k] for f in fs) for k in ('n', 'ok', 'ahead', 'behind', 'far', 'tot')}
                mins = sum(f['mins'] for f in fs)
                print(f"   {name} le rythme : juste {mean([f['ok'] for f in fs]):.0f} %, une ligne de retard {mean([f['late1'] for f in fs]):.0f} %, perdu {mean([f['lost'] for f in fs]):.0f} %, en avance {mean([f['early'] for f in fs]):.0f} % ; "
                      f"lignes allumées avant la fin de la précédente {100*sum(f['soon'] for f in fs)/max(1,n):.0f} % (plus de 0,5 s : {100*sum(f['soon5'] for f in fs)/max(1,n):.0f} %) ; "
                      f"retard médian à l'allumage {statistics.median(late) if late else float('nan'):+.1f} s ; "
                      f"reprises {res['n']} dont bonnes {res['ok']}, en avance {res['ahead']}, en retard {res['behind']}, ligne trop loin pendant {100*res['far']/max(0.1,res['tot']):.0f} % du passage ; "
                      f"reculs {sum(f['back'] for f in fs)/max(0.1,mins):.1f}/min, sauts de 3 lignes ou plus {sum(f['jump'] for f in fs)/max(0.1,mins):.1f}/min")


if __name__ == '__main__':
    main()
