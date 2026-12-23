#!/usr/bin/env python3
"""Fait entendre une voix enregistrée au micro d'un téléphone simulé.

Le simulateur d'Android sait recevoir du son pour son micro par sa commande à distance (gRPC, injectAudio).
Ce script attend que l'essai VoixTest écrive « pret <langue> » dans le journal du téléphone, puis envoie
<dossier>/voix-<langue>.wav au micro, au rythme réel.

Usage : injecte.py <dossier du simulateur> <dossier des .wav>
Il lui faut les modules grpcio et grpcio-tools, et adb.
"""
import array, glob, os, subprocess, sys, time, wave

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


def packets(data):
    fmt = pb.AudioFormat(samplingRate=RATE, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)
    step = int(RATE * CHUNK) * 2
    t0 = time.monotonic()
    for n, i in enumerate(range(0, len(data), step)):
        wait = t0 + n * CHUNK - time.monotonic()
        if wait > 0:
            time.sleep(wait)
        yield pb.AudioPacket(format=fmt, timestamp=int(time.time() * 1e6), audio=data[i:i + step])


log = subprocess.Popen(["adb", "logcat", "-T", "1", "-v", "raw", "-s", "VOIX:I"], stdout=subprocess.PIPE, text=True, errors="replace")
for line in log.stdout:
    word = line.split()
    if len(word) != 2 or word[0] != "pret":
        continue
    lang = word[1]
    if lang not in voices:
        say("voix", lang, ": pas de fichier")
        continue
    t0 = time.monotonic()
    try:
        stub.injectAudio(packets(voices[lang]), metadata=auth, timeout=len(voices[lang]) / 2 / RATE + 30)
        say("voix %s : envoyée au micro en %.1f s" % (lang, time.monotonic() - t0))
    except grpc.RpcError as e:
        say("voix %s : refusée après %.1f s : %s %s" % (lang, time.monotonic() - t0, e.code(), e.details()))
