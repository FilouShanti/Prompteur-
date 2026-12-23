#!/usr/bin/env bash
# Essais de l'appli sur un téléphone simulé (lancé par .github/workflows/android.yml, une fois par téléphone).
# Installe l'appli et ses essais (app/src/androidTest), les lance, puis range dans essais/<téléphone>/ les photos
# d'écran, les remarques des essais et les erreurs du téléphone.
#
# Usage : essais.sh <nom du téléphone> [variantes d'écran…]
#   petit : 360 x 640 (petit téléphone)      mini : 320 x 533 (le plus petit qu'on rencontre)
#   tablette : 800 x 1280                     grande-police : textes du téléphone agrandis de moitié
#   petit-grande-police : les deux            arabe : téléphone en arabe, écriture de droite à gauche (Android 13+)
#   voix (seule) : ne lance que VoixTest, sur un téléphone simulé qui entend sa propre sortie son
set -u
name="$1"; shift
pkg=app.singprompter
out="essais/$name"
mkdir -p "$out"
failed=0

adb install -r apks/SingPrompter.apk || exit 1
adb install -r apks/SingPrompterEssais.apk || exit 1
adb shell rm -rf /data/local/tmp/essais
adb shell mkdir -p /data/local/tmp/essais

# run <nom> <options de am instrument…>
run() {
  local label="$1"; shift
  adb logcat -c || true
  adb shell am instrument -w "$@" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$label.txt" 2>&1
  adb logcat -d -v raw -s ESSAI:I | grep -v "^-----" >> "$out/remarques.txt"
  adb logcat -d -v time '*:E' | grep -E "AndroidRuntime|FATAL EXCEPTION|ANR in|$pkg" | tail -n 150 > "$out/$label-erreurs.txt"
  cat "$out/$label.txt"
  if grep -q "^OK (" "$out/$label.txt"; then echo "== $name / $label : OK"; else
    echo "== $name / $label : ECHEC"; failed=1
    # pour comprendre un arrêt de l'appli : la raison retenue par Android, les plantages, et le journal du téléphone
    sleep 4
    {
      echo "---- arrêts récents de l'appli, selon Android"
      adb shell dumpsys activity exit-info "$pkg" 2>&1 | head -n 80
      echo "---- plantages"
      adb logcat -d -b crash -v time 2>&1 | tail -n 150
      echo "---- journal"
      adb logcat -d -v time 2>&1 | grep -E "singprompter|ActivityManager|am_kill|am_proc_died|lowmemorykiller|Fatal signal|F/libc|F/DEBUG|tombstone|Permission" | tail -n 300
    } > "$out/$label-journal.txt"
  fi
}

# le téléphone simulé vient de démarrer : on lui laisse le temps de finir ses propres mises en route
sleep 25

# mode « voix » : le seul essai où une voix de synthèse dit les paroles (VoixTest). On essaie deux façons de la faire
# entendre au téléphone simulé, et on note ce qui s'est vraiment passé côté son.
if [ "${1:-}" = voix ]; then
  unset PULSE_LOG
  emu="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/emulator"
  son="$out/son.txt"
  adb logcat -G 16M || true
  # ce que le service de reconnaissance vocale du téléphone a raconté pendant l'essai
  heard() { adb logcat -d -v time | grep -i -E "recogni|speech|greco|soda|ErrorProcessor|ErrorReporter|AudioRecord|audio_hw" | grep -v ESSAI | tail -n 200 > "$out/$1-reconnaissance.txt"; }

  # première façon : le micro du téléphone simulé écoute sa propre sortie son (boucle PulseAudio montée par le workflow)
  { echo "---- avant l'essai"; pactl info | grep -E "Default (Sink|Source)"; pactl list short clients; pactl list short sink-inputs; pactl list short source-outputs; } > "$son" 2>&1
  parecord --device=boucle.monitor --rate=16000 --channels=1 --format=s16le --file-format=wav /tmp/boucle.wav > /dev/null 2>&1 & rec=$!
  ( sleep 45; { echo "---- pendant l'essai"; pactl list short clients; pactl list short sink-inputs; pactl list short source-outputs; } >> "$son" 2>&1 ) &
  run voix -e class "$pkg.VoixTest"
  heard voix
  kill "$rec" 2> /dev/null; wait "$rec" 2> /dev/null
  python3 - /tmp/boucle.wav >> "$son" 2>&1 <<'PY'
import array, sys, wave
w = wave.open(sys.argv[1]); a = array.array('h', w.readframes(w.getnframes())); r = w.getframerate()
print("---- ce qui est passé dans la boucle : %.0f s" % (len(a) / r))
for i in range(0, len(a), r * 5):
    c = a[i:i + r * 5]
    print("  %3d s : niveau moyen %5d, maximum %5d (sur 32767)" % (i / r, (sum(x * x for x in c) / max(1, len(c))) ** .5, max((abs(x) for x in c), default=0)))
PY
  {
    echo "---- le simulateur et le son"
    pid=$(pgrep -f "qemu-system" | head -n 1)
    echo "processus du simulateur : ${pid:-introuvable}"
    if [ -n "$pid" ]; then
      echo "bibliothèques de son chargées :"; grep -i -E "pulse|asound|sndfile|pipewire" "/proc/$pid/maps" | awk '{print $6}' | sort -u
      echo "réglages reçus :"; tr '\0' '\n' < "/proc/$pid/environ" | grep -E "^(XDG_RUNTIME_DIR|PULSE|QEMU_|HOME|LD_LIBRARY_PATH)" | sort
    fi
    echo "fichiers de son livrés avec le simulateur :"; find "$emu" -iname "*pulse*" -o -iname "*asound*" -o -iname "*alsa*" | head -n 20
    for q in "$emu"/qemu/linux-x86_64/qemu-system-x86_64*; do
      echo "$q"
      ldd "$q" 2>&1 | grep -i -E "pulse|asound|not found"
      strings -a "$q" | grep -i -E "libpulse|libasound|pa_threaded_mainloop_new|pa_context_new" | sort -u | head -n 12
      echo "pilotes de son : $(strings -a -n 2 "$q" | grep -x -E "pa|alsa|oss|sdl|pipewire|jack|sndio|wav|none|dbus" | sort -u | tr '\n' ' ')"
    done
  } >> "$son" 2>&1
  cat "$son"

  # deuxième façon : la voix est envoyée droit dans le micro simulé, par la commande à distance du simulateur
  mkdir -p /tmp/voix
  for f in android/app/src/androidTest/assets/voix-*.ogg; do oggdec -Q -o "/tmp/voix/$(basename "${f%.ogg}").wav" "$f"; done
  /tmp/venv/bin/python android/injecte.py "$emu" /tmp/voix > "$out/injecte.txt" 2>&1 & inj=$!
  sleep 8
  run voix-injectee -e class "$pkg.VoixTest" -e voix injecte
  heard voix-injectee
  kill "$inj" 2> /dev/null; wait "$inj" 2> /dev/null
  pkill -f "adb logcat -T 1" 2> /dev/null
  echo "---- envoi de la voix au micro"; cat "$out/injecte.txt"
  echo "---- remarques des essais"; cat "$out/remarques.txt"
  echo "---- reconnaissance vocale, première façon"; tail -n 60 "$out/voix-reconnaissance.txt"
  echo "---- reconnaissance vocale, deuxième façon"; tail -n 60 "$out/voix-injectee-reconnaissance.txt"
  adb pull /data/local/tmp/essais/. "$out/" > /dev/null
  exit $failed
fi

# d'abord la demande d'accès au micro, sur l'appli tout juste installée ; ensuite tout le reste
run micro -e class "$pkg.MicroTest"
run parcours -e notClass "$pkg.MicroTest,$pkg.VoixTest"

for v in "$@"; do
  case "$v" in
    petit)               adb shell wm size 720x1280; adb shell wm density 320 ;;
    mini)                adb shell wm size 480x800; adb shell wm density 240 ;;
    tablette)            adb shell wm size 1600x2560; adb shell wm density 320 ;;
    grande-police)       adb shell settings put system font_scale 1.5 ;;
    petit-grande-police) adb shell wm size 720x1280; adb shell wm density 320; adb shell settings put system font_scale 1.3 ;;
    arabe)               adb shell cmd locale set-app-locales "$pkg" --locales ar-EG ;;
    *) echo "variante inconnue : $v"; exit 1 ;;
  esac
  sleep 5
  run "$v" -e class "$pkg.VisiteTest" -e ecran "$v"
  adb shell wm size reset; adb shell wm density reset; adb shell settings put system font_scale 1.0
  adb shell cmd locale set-app-locales "$pkg" > /dev/null 2>&1 || true
  sleep 3
done

adb pull /data/local/tmp/essais/. "$out/" > /dev/null
ls "$out" | head -100
exit $failed
