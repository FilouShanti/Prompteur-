#!/usr/bin/env python3
# Fabrique les voix d'essai (assets/voix-<langue>.ogg et .txt) : les paroles d'une chanson inventée, dites vers après
# vers par une voix de synthèse, avec un silence entre les vers. VoixTest les fait entendre à l'appli.
# À relancer avec « python3 voix.py » quand on change un texte. Il faut pico2wave (paquet libttspico-utils), espeak-ng
# et ffmpeg.
import os, subprocess, tempfile, wave

SONGS = {
    'en-US': """Morning on the river
Light across the water
I row against the current and I sing to keep the time
The valley wakes up slowly

Oh, carry me home
Carry me home tonight
Oh, carry me home
The river knows the way""",
    'fr-FR': """Le matin se lève sur la rivière
La lumière danse au fil de l'eau
Je rame doucement contre le courant
Et le village s'éveille peu à peu

Ramène-moi chez moi ce soir
Le fleuve connaît le chemin
Ramène-moi chez moi ce soir
Les étoiles guideront ma main""",
    'es-ES': """La mañana llega sobre el río
La luz baila encima del agua
Remo despacio contra la corriente
Y el pueblo despierta poco a poco

Llévame a casa esta noche
El río conoce el camino
Llévame a casa esta noche
Las estrellas guiarán mi mano""",
    'de-DE': """Der Morgen kommt über den Fluss
Das Licht tanzt auf dem Wasser
Ich rudere langsam gegen den Strom
Und das Dorf wacht langsam auf

Bring mich heute Abend nach Hause
Der Fluss kennt den Weg
Bring mich heute Abend nach Hause
Die Sterne führen meine Hand""",
    'it-IT': """Il mattino arriva sopra il fiume
La luce danza sopra l'acqua
Remo piano contro la corrente
E il paese si sveglia piano piano

Portami a casa stasera
Il fiume conosce la strada
Portami a casa stasera
Le stelle guideranno la mia mano""",
    'pt-BR': """A manhã chega sobre o rio
A luz dança em cima da água
Eu remo devagar contra a corrente
E a vila acorda pouco a pouco

Me leva para casa esta noite
O rio conhece o caminho
Me leva para casa esta noite
As estrelas vão guiar a minha mão""",
}
# pico2wave ne parle pas toutes les langues : pour les autres, la voix plus rêche d'espeak-ng
ESPEAK = {'pt-BR': 'pt-br'}
RATE = 16000


def silence(ms):
    return b'\0\0' * (RATE * ms // 1000)


out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'assets')
for lang, text in SONGS.items():
    pcm = silence(1500)
    for line in text.split('\n'):
        if not line:
            pcm += silence(900)
            continue
        with tempfile.NamedTemporaryFile(suffix='.wav', delete=False) as f:
            tmp = f.name
        if lang in ESPEAK:
            raw = tmp + '.raw.wav'
            subprocess.run(['espeak-ng', '-v', ESPEAK[lang], '-s', '135', '-w', raw, line], check=True)
            subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', raw, '-ar', str(RATE), '-ac', '1', '-c:a', 'pcm_s16le', tmp], check=True)
            os.remove(raw)
        else:
            subprocess.run(['pico2wave', '-l', lang, '-w', tmp, line], check=True)
        with wave.open(tmp) as w:
            assert (w.getframerate(), w.getnchannels(), w.getsampwidth()) == (RATE, 1, 2)
            pcm += w.readframes(w.getnframes())
        os.remove(tmp)
        pcm += silence(700)
    pcm += silence(1000)
    base = os.path.join(out, 'voix-' + lang)
    with tempfile.NamedTemporaryFile(suffix='.wav', delete=False) as f:
        tmp = f.name
    with wave.open(tmp, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm)
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', tmp, '-c:a', 'libvorbis', '-q:a', '5', '-bitexact', base + '.ogg'], check=True)
    os.remove(tmp)
    with open(base + '.txt', 'w', encoding='utf-8') as f:
        f.write(text + '\n')
    print(base + '.ogg', round(len(pcm) / 2 / RATE, 1), 's', os.path.getsize(base + '.ogg'), 'octets')
