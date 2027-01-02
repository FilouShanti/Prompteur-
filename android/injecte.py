#!/usr/bin/env python3
"""Fait entendre une voix enregistrée au micro d'un téléphone simulé.

Le simulateur d'Android sait recevoir du son pour son micro par sa commande à distance (gRPC, injectAudio).
Ce script suit le journal du téléphone. Quand l'essai VoixTest y écrit « pret <langue> », il envoie
<dossier>/voix-<langue>.wav au micro, au rythme réel ; à « fin <langue> », il arrête l'envoi s'il dure encore.

Ce qu'il faut savoir du simulateur :
- il n'accepte qu'un micro à la fois, et met un moment à libérer le précédent : on insiste quelques secondes ;
- quand aucun programme du téléphone n'écoute, il ne prend pas le son et l'envoi attend. Il ne faut donc rien lui
  envoyer d'autre que la voix : du silence envoyé en continu s'entasse et retarde la voix de dizaines de secondes.

Usage : injecte.py <dossier du simulateur> <dossier des .wav> [banc]
Il lui faut les modules grpcio et grpcio-tools, et adb.

Avec « banc » (le banc de chansons chantées, android/banc), il note de quoi dater chaque mot entendu dans la chanson :
« t <voix> <seconde du son> <heure de cette machine> » toutes les demi-secondes de son envoyé, et, à chaque envoi,
« sync <voix> <heure de cette machine> <secondes depuis le démarrage du téléphone> ». Et il n'envoie jamais
le son plus vite qu'il n'est chanté : un envoi que le simulateur a retenu un moment ne se rattrape pas.
"""
import array, glob, os, subprocess, sys, threading, time, wave

emu, sounds = sys.argv[1], sys.argv[2]
bench = len(sys.argv) > 3 and sys.argv[3] == "banc"
RATE = 44100   # ce que le micro simulé attend par défaut
CHUNK = 0.02   # secondes de son par envoi


out = threading.Lock()


def say(*a):
    # une ligne entière à la fois : le son part d'un autre fil que celui qui suit le journal du téléphone
    with out:
        sys.stdout.write(" ".join(str(x) for x in a) + "\n")
        sys.stdout.flush()


def pcm(path):
    """Le son d'un fichier .wav 16 bits mono, ramené à RATE échantillons par seconde."""
    with wave.open(path) as w:
        assert w.getnchannels() == 1 and w.getsampwidth() == 2, path + " : il faut du 16 bits mono"
        a, r = array.array("h", w.readframes(w.getnframes())), w.getframerate()
    if r == RATE:
        return a.tobytes()
    out = array.array("h", bytes(2 * (len(a) * RATE // r)))
    for i in range(len(out)):
        x = i * r / RATE
        j = int(x)
        k = min(j + 1, len(a) - 1)
        out[i] = int(a[j] + (a[k] - a[j]) * (x - j))
    return out.tobytes()


voices = {os.path.basename(f)[5:-4]: pcm(f) for f in sorted(glob.glob(os.path.join(sounds, "voix-*.wav")))}
say("voix prêtes :", ", ".join("%s (%.0f s)" % (k, len(v) / 2 / RATE) for k, v in voices.items()) or "aucune")

# le client de la commande à distance, fabriqué à partir de la description livrée avec le simulateur
import grpc
import grpc_tools
from grpc_tools import protoc
from google.protobuf import empty_pb2

protos = glob.glob(os.path.join(emu, "**", "emulator_controller.proto"), recursive=True)
if not protos:
    sys.exit("pas de emulator_controller.proto dans " + emu)
gen = "/tmp/emu_pb"
os.makedirs(gen, exist_ok=True)
if protoc.main(["protoc", "-I" + os.path.dirname(protos[0]), "-I" + os.path.join(os.path.dirname(grpc_tools.__file__), "_proto"),
                "--python_out=" + gen, "--grpc_python_out=" + gen, protos[0]]):
    sys.exit("la description " + protos[0] + " ne se compile pas")
sys.path.insert(0, gen)
import emulator_controller_pb2 as pb
import emulator_controller_pb2_grpc as rpc

say("description :", protos[0])
say("réglages du son reconnus :", ", ".join(f.name for f in pb.AudioFormat.DESCRIPTOR.fields))

# le simulateur annonce son port, et parfois un jeton, dans un fichier
port, token = "8554", ""
for f in glob.glob(os.path.expanduser("~/.android/avd/running/*.ini")) + glob.glob(os.path.join(os.environ.get("XDG_RUNTIME_DIR", "/nonexistent"), "avd", "running", "*.ini")):
    for line in open(f):
        key, _, value = line.strip().partition("=")
        if key == "grpc.port":
            port = value
        if key == "grpc.token":
            token = value
    say("simulateur annoncé dans", f)
say("port", port, "avec jeton" if token else "sans jeton")
auth = [("authorization", "Bearer " + token)] if token else []
stub = rpc.EmulatorControllerStub(grpc.insecure_channel("localhost:" + port))
try:
    say("simulateur joint :", str(stub.getStatus(empty_pb2.Empty(), metadata=auth, timeout=15)).replace("\n", " ")[:300])
except grpc.RpcError as e:
    say("simulateur injoignable :", e.code(), e.details())


def packets(data, lang):
    fmt = pb.AudioFormat(samplingRate=RATE, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)
    step = int(RATE * CHUNK) * 2
    t0 = due = time.monotonic()
    for n, i in enumerate(range(0, len(data), step)):
        if bench:
            now = time.monotonic()
            if due > now:
                time.sleep(due - now)
            due = max(due, time.monotonic() - 0.1) + CHUNK  # retenu par le simulateur : on ne rattrape qu'un dixième de seconde
            if n % 25 == 0:
                say("t %s %.2f %.3f" % (lang, n * CHUNK, time.time()))
        else:
            wait = t0 + n * CHUNK - time.monotonic()
            if wait > 0:
                time.sleep(wait)
        yield pb.AudioPacket(format=fmt, timestamp=int(time.time() * 1e6), audio=data[i:i + step])


def sync(lang):
    """Compare l'horloge de cette machine à celle du téléphone : cinq mesures, on garde la plus rapide."""
    best = None
    for _ in range(5):
        a = time.time()
        try:
            up = float(subprocess.run(["adb", "shell", "cat", "/proc/uptime"], capture_output=True, text=True, timeout=10).stdout.split()[0])
        except Exception:
            continue
        b = time.time()
        if best is None or b - a < best[0]:
            best = (b - a, (a + b) / 2, up)
    if best:
        say("sync %s %.3f %.3f" % (lang, best[1], best[2]))


current = None  # l'envoi en cours : (langue, appel, heure de début)


def outcome(lang, call, t0):
    spent = time.monotonic() - t0
    if call.cancelled():
        say("voix %s : envoi arrêté après %.1f s" % (lang, spent))
    elif call.exception() is not None:
        say("voix %s : refusée après %.1f s : %s %s" % (lang, spent, call.exception().code(), call.exception().details()))
    else:
        say("voix %s : envoyée au micro en %.1f s" % (lang, spent))


def stop():
    """Arrête l'envoi en cours, s'il y en a un, et attend que le simulateur l'ait lâché."""
    global current
    if current and not current[1].done():
        current[1].cancel()
        t = time.monotonic()
        while not current[1].done() and time.monotonic() - t < 5:
            time.sleep(0.05)
    current = None


def start(lang):
    global current
    stop()
    t0 = time.monotonic()
    while True:
        call = stub.injectAudio.future(packets(voices[lang], lang), metadata=auth, timeout=len(voices[lang]) / 2 / RATE + 90)
        time.sleep(0.3)
        busy = call.done() and not call.cancelled() and call.exception() is not None and call.exception().code() == grpc.StatusCode.FAILED_PRECONDITION
        if not busy or time.monotonic() - t0 > 12:
            break
        time.sleep(0.4)  # le micro simulé est encore pris par l'envoi précédent
    current = (lang, call, t0)
    call.add_done_callback(lambda c: outcome(lang, c, t0))
    if bench:
        sync(lang)  # une fois le son parti : il ne doit pas attendre


log = subprocess.Popen(["adb", "logcat", "-T", "1", "-v", "raw", "-s", "VOIX:I"], stdout=subprocess.PIPE, text=True, errors="replace")
say("micro simulé : prêt")
for line in log.stdout:
    word = line.split()
    if len(word) != 2 or word[0] not in ("pret", "fin"):
        continue
    if word[0] == "fin":
        stop()
    elif word[1] not in voices:
        say("voix", word[1], ": pas de fichier")
    else:
        start(word[1])
