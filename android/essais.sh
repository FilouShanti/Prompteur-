#!/usr/bin/env bash
# Essais de l'appli sur un téléphone simulé (lancé par .github/workflows/android.yml, une fois par téléphone).
# Installe l'appli et ses essais (app/src/androidTest), les lance, puis range dans essais/<téléphone>/ les photos
# d'écran, les remarques des essais et les erreurs du téléphone.
#
# Usage : essais.sh <nom du téléphone> [variantes d'écran…]
#   petit : 360 x 640 (petit téléphone)      mini : 320 x 533 (le plus petit qu'on rencontre)
#   tablette : 800 x 1280                     grande-police : textes du téléphone agrandis de moitié
#   petit-grande-police : les deux            arabe : téléphone en arabe, écriture de droite à gauche (Android 13+)
#   sombre : téléphone réglé en sombre, l'appli le suit (Android 10+)       bleu : appli en mode encre bleue
#   voix (seule) : ne lance que VoixTest, où une voix de synthèse dit les paroles au téléphone simulé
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

# Un téléphone simulé qui peine affiche « System UI isn't responding » par-dessus l'appli. Cette fenêtre d'Android reçoit
# alors le bouton retour à la place de l'appli et cache la demande du micro : les essais échouent sans que l'appli y
# soit pour rien. On attend donc que le téléphone soit calme, en refermant ces fenêtres. Si c'est notre appli qui ne
# répond pas, c'est un défaut, et on le compte comme un échec.
bloque() { adb shell dumpsys window windows 2> /dev/null | grep -o "Application Not Responding: [A-Za-z0-9._:]*" | sort -u | tr '\n' ' '; }
calme() {
  local qui
  for _ in $(seq 18); do
    qui="$(bloque)"
    [ -z "$qui" ] && return 0
    case "$qui" in *"$pkg"*) echo "!! l'appli ne répond plus : $qui"; echo "[$name] L'APPLI NE RÉPOND PLUS : $qui" >> "$out/remarques.txt"; failed=1; return 1 ;; esac
    echo "le téléphone simulé peine ($qui) : on referme sa fenêtre et on patiente"
    echo "[$name] fenêtre du téléphone refermée avant un essai : $qui" >> "$out/remarques.txt"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1
    sleep 10
  done
  echo "le téléphone simulé ne se calme pas : $qui"
}

# run <nom> <options de am instrument…>
run() {
  local label="$1"; shift
  calme
  adb logcat -c || true
  adb shell am instrument -w "$@" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$label.txt" 2>&1
  adb logcat -d -v raw -s ESSAI:I | grep -v "^-----" >> "$out/remarques.txt"
  # ce que l'appli a demandé au service vocal du téléphone (jamais ce qui est dit), et les bips que ce service dit jouer
  adb logcat -d -v time -s SingerPrompter:I | grep -v "^-----" >> "$out/ecoute.txt"
  adb logcat -d -v time | grep -i -E "playing beep|earcon" | grep -v -E "ESSAI|SingerPrompter" >> "$out/bips.txt"
  adb logcat -d -v time '*:E' | grep -E "AndroidRuntime|FATAL EXCEPTION|ANR in|$pkg" | tail -n 150 > "$out/$label-erreurs.txt"
  cat "$out/$label.txt"
  if grep -q "^OK (" "$out/$label.txt"; then echo "== $name / $label : OK"; else
    echo "== $name / $label : ECHEC"; failed=1
    # pour comprendre un arrêt de l'appli : la raison retenue par Android, les plantages, et le journal du téléphone
    sleep 4
    {
      echo "---- arrêts récents de l'appli, selon Android"
      adb shell dumpsys activity exit-info "$pkg" 2>&1 | head -n 80
      echo "---- fenêtres à l'écran"
      adb shell dumpsys window windows 2>&1 | grep -E "^ *Window #[0-9]+ Window\{" | head -n 40
      echo "---- plantages"
      adb logcat -d -b crash -v time 2>&1 | tail -n 150
      echo "---- journal"
      adb logcat -d -v time 2>&1 | grep -E "singprompter|ActivityManager|am_kill|am_proc_died|lowmemorykiller|Fatal signal|F/libc|F/DEBUG|tombstone|Permission" | tail -n 300
    } > "$out/$label-journal.txt"
  fi
}

# le téléphone simulé vient de démarrer : on lui laisse le temps de finir ses propres mises en route
sleep 25
calme
echo "mémoire du téléphone simulé : $(adb shell cat /proc/meminfo 2> /dev/null | grep -E "MemTotal|MemAvailable" | tr -s ' ' | tr '\n' ' ')"

# mode « voix » : le seul essai où une voix de synthèse dit les paroles (VoixTest). La voix est envoyée droit dans le
# micro du téléphone simulé par la commande à distance du simulateur (injecte.py).
if [ "${1:-}" = voix ]; then
  adb logcat -G 16M || true
  mkdir -p /tmp/voix
  for f in android/app/src/androidTest/assets/voix-*.ogg; do oggdec -Q -o "/tmp/voix/$(basename "${f%.ogg}").wav" "$f"; done
  /tmp/venv/bin/python android/injecte.py "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/emulator" /tmp/voix > "$out/injecte.txt" 2>&1 & inj=$!
  # on attend qu'il ait chargé les voix et joint le simulateur
  for _ in $(seq 60); do grep -q "^micro simulé : prêt" "$out/injecte.txt" 2> /dev/null && break; kill -0 "$inj" 2> /dev/null || break; sleep 1; done
  run voix -e class "$pkg.VoixTest"
  # ce que l'appli a demandé au téléphone et ce qu'il a refusé, puis ce que son service de reconnaissance en dit
  adb logcat -d -v time -s SingerPrompter:I | grep -v "^-----" > "$out/voix-ecoute.txt"
  adb logcat -d -v time | grep -i -E "recogni|greco|soda|ErrorProcessor|ErrorReporter" | grep -v -E "ESSAI|SingerPrompter|	at " | tail -n 300 > "$out/voix-reconnaissance.txt"
  # Version d'essai : chaque réglage d'écoute à l'essai est rejoué sur ce téléphone, pour voir qu'il tient debout et
  # ce qu'il donne (noté dans les remarques, pas exigé). Le n°2 souffle les paroles au service vocal : on le rejoue dans
  # les deux langues qui disent le mieux si cela change quelque chose, le portugais, que ce téléphone comprend mal, et
  # l'anglais. Le n°4 demande au téléphone de télécharger la langue, le n°5 écoute à l'ancienne.
  # Avant Android 13, les n°2 et n°4 ne changent rien : on n'y rejoue que le n°5, en anglais, la seule langue que ce
  # téléphone-là a en mémoire (à l'ancienne, on reste sans internet).
  if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 33 ]; then rejoue="2:pt-BR,en-US 4:en-US 5:en-US"; else rejoue="5:en-US"; fi
  for essai in $rejoue; do
    run "voix-essai${essai%%:*}" -e class "$pkg.VoixTest" -e essai "${essai%%:*}" -e langues "${essai#*:}"
    adb logcat -d -v time -s SingerPrompter:I | grep -v "^-----" >> "$out/voix-ecoute.txt"
    adb logcat -d -v time | grep -i -E "recogni|greco|soda|ErrorProcessor|ErrorReporter" | grep -v -E "ESSAI|SingerPrompter|	at " | tail -n 300 >> "$out/voix-reconnaissance.txt"
  done
  # Le suivi au rythme (le sixième rond de la version d'essai) : rejoué en anglais et en français, avec l'écoute que
  # l'appli choisit d'elle-même. Le journal de l'écoute dit quelles lignes le rythme a allumées avant le suivi.
  run voix-rythme -e class "$pkg.VoixTest" -e rythme 1 -e langues "en-US,fr-FR"
  adb logcat -d -v time -s SingerPrompter:I | grep -v "^-----" >> "$out/voix-ecoute.txt"
  kill "$inj" 2> /dev/null; wait "$inj" 2> /dev/null
  pkill -f "adb logcat -T 1" 2> /dev/null
  echo "---- envoi de la voix au micro"; cat "$out/injecte.txt"
  echo "---- remarques de l'essai"; cat "$out/remarques.txt"
  echo "---- ce que l'appli a demandé au téléphone"; tail -n 150 "$out/voix-ecoute.txt"
  adb pull /data/local/tmp/essais/. "$out/" > /dev/null
  exit $failed
fi

# d'abord la demande d'accès au micro, sur l'appli tout juste installée ; ensuite tout le reste
run micro -e class "$pkg.MicroTest"
run parcours -e notClass "$pkg.MicroTest,$pkg.VoixTest"

for v in "$@"; do
  plus=""
  case "$v" in
    petit)               adb shell wm size 720x1280; adb shell wm density 320 ;;
    mini)                adb shell wm size 480x800; adb shell wm density 240 ;;
    tablette)            adb shell wm size 1600x2560; adb shell wm density 320 ;;
    grande-police)       adb shell settings put system font_scale 1.5 ;;
    petit-grande-police) adb shell wm size 720x1280; adb shell wm density 320; adb shell settings put system font_scale 1.3 ;;
    arabe)               adb shell cmd locale set-app-locales "$pkg" --locales ar-EG ;;
    sombre)              adb shell cmd uimode night yes ;;
    bleu)                plus="-e mode BLUE" ;;
    *) echo "variante inconnue : $v"; exit 1 ;;
  esac
  sleep 5
  run "$v" -e class "$pkg.VisiteTest" -e ecran "$v" $plus
  adb shell wm size reset; adb shell wm density reset; adb shell settings put system font_scale 1.0
  adb shell cmd uimode night no > /dev/null 2>&1 || true
  adb shell cmd locale set-app-locales "$pkg" > /dev/null 2>&1 || true
  sleep 3
done

adb pull /data/local/tmp/essais/. "$out/" > /dev/null
ls "$out" | head -100
exit $failed
