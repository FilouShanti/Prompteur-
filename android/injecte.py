#!/usr/bin/env python3
"""Fait entendre une voix enregistrée au micro d'un téléphone simulé.

Le simulateur d'Android sait recevoir du son pour son micro par sa commande à distance (gRPC, injectAudio).
Ce script lui envoie du son sans arrêt, d'un bout à l'autre de l'essai : du silence, et <dossier>/voix-<langue>.wav,
au rythme réel, chaque fois que l'essai VoixTest écrit « pret <langue> » dans le journal du téléphone.

Une seule liaison, ouverte avant que l'appli n'écoute : le simulateur n'accepte qu'un micro à la fois, et un micro
branché pendant qu'un programme du téléphone écoutait déjà est parfois resté muet.

Usage : injecte.py <dossier du simulateur> <dossier des .wav>
Il lui faut les modules grpcio et grpcio-tools, et adb.
"""
import array, glob, os, queue, subprocess, sys, threading, time, wave

emu, sounds = sys.argv[1], sys.argv[2]
RATE = 44100   # ce que le micro simulé attend par défaut
CHUNK = 0.02   # secondes de son par envoi


def say(*a):
    print(*a, flush=True)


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


asked = queue.Queue()  # les langues demandées par l'essai


def follow_log():
    log = subprocess.Popen(["adb", "logcat", "-T", "1", "-v", "raw", "-s", "VOIX:I"], stdout=subprocess.PIPE, text=True, errors="replace")
    for line in log.stdout:
        word = line.split()
        if len(word) == 2 and word[0] == "pret":
            asked.put(word[1])


def packets():
    """Le son pour le micro, sans fin : la voix que l'essai vient de demander, et du silence le reste du temps."""
    fmt = pb.AudioFormat(samplingRate=RATE, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)
    step = int(RATE * CHUNK) * 2
    lang, data, pos, t0 = None, b"", 0, 0.0
    due = time.monotonic()
    while True:
        try:
            want = asked.get_nowait()
        except queue.Empty:
            want = None
        if want is not None and want not in voices:
            say("voix", want, ": pas de fichier")
        elif want is not None:
            if lang:
                say("voix %s : interrompue après %.1f s" % (lang, time.monotonic() - t0))
            lang, data, pos, t0 = want, voices[want], 0, time.monotonic()
        chunk = data[pos:pos + step] if lang else b""
        pos += step
        if lang and pos >= len(data):
            say("voix %s : envoyée au micro en %.1f s" % (lang, time.monotonic() - t0))
            lang = None
        yield pb.AudioPacket(format=fmt, timestamp=int(time.time() * 1e6), audio=chunk + bytes(step - len(chunk)))
        due += CHUNK
        wait = due - time.monotonic()
        if wait > 0:
            time.sleep(wait)
        elif wait < -0.2:
            due = time.monotonic()  # personne n'écoutait le micro, le simulateur nous a fait attendre : on ne rattrape pas ce retard


threading.Thread(target=follow_log, daemon=True).start()
while True:
    t0 = time.monotonic()
    say("micro simulé : branché")
    try:
        stub.injectAudio(packets(), metadata=auth)
        say("micro simulé : débranché par le simulateur après %.0f s" % (time.monotonic() - t0))
    except grpc.RpcError as e:
        say("micro simulé : débranché après %.0f s : %s %s" % (time.monotonic() - t0, e.code(), e.details()))
    time.sleep(2)
