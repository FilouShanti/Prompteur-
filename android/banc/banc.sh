#!/usr/bin/env bash
# Banc de chansons chantées sur un téléphone simulé (lancé par .github/workflows/banc.yml).
#
# De vraies chansons chantées, préparées par prepare.py, sont envoyées une à une dans le micro du téléphone simulé
# (injecte.py). L'essai BancTest y lance l'écoute de l'appli avec le réglage demandé et note dans le journal du
# téléphone ce qu'elle en tire. note.py compare ensuite aux paroles et rejoue le suivi de l'appli.
#
# Rien des chansons ne doit sortir de cette machine : ni son, ni paroles, ni mots entendus. Ils restent dans /tmp/banc.
# Le dossier « banc », lui, est publié : il ne reçoit que des nombres et le journal de l'écoute de l'appli, qui ne
# contient jamais de mots.
#
# Réglé par trois variables : DUREE (secondes par chanson), PASSAGES (les passages, séparés par des espaces) et,
# pour prepare.py, CHANSONS. Un passage : <nom>:<réglage d'écoute>:<langue>:<chansons>[:souffle]
#   réglage d'écoute : le numéro d'un réglage de la version d'essai (1 : service de Google sans internet, 3 : par
#              internet, 4 : reconnaissance embarquée…) ; « pack » : pas de chanson, on demande seulement au service de
#              Google de télécharger la langue pour écouter sans internet ; « langue » : la même demande, faite à la
#              reconnaissance embarquée (à placer avant un passage au réglage 4, après un court passage d'échauffement)
#   chansons : s00,s03m,… (« m » : avec tout l'orchestre) ; « en-US=40 » : la voix de synthèse des essais, 40 secondes,
#              pour laisser au téléphone le temps de télécharger une langue avant les vraies chansons
#   souffle : les paroles sont soufflées au moteur
set -u
pkg=app.singprompter
W=/tmp/banc
P="$W/prep"     # ce que prepare.py a préparé : voix/, paroles/, songs.json
R="$W/run"      # ce que le téléphone a entendu
out=banc        # ce qui est publié
py=/tmp/venv/bin/python
mkdir -p "$R" "$out"

adb install -r apks/SingPrompter.apk || exit 1
adb install -r apks/SingPrompterEssais.apk || exit 1
adb logcat -G 16M || true
adb shell rm -rf /data/local/tmp/banc
adb shell mkdir -p /data/local/tmp/banc
adb push "$P/paroles/." /data/local/tmp/banc/ > /dev/null
# les voix de synthèse des essais, pour les échauffements
for f in android/app/src/androidTest/assets/voix-*.ogg; do oggdec -Q -o "$P/voix/$(basename "${f%.ogg}").wav" "$f"; done

# le téléphone simulé vient de démarrer : on lui laisse le temps de finir ses propres mises en route
sleep "${BANC_ATTENTE:-25}"
echo "mémoire du téléphone simulé : $(adb shell cat /proc/meminfo 2> /dev/null | grep -E "MemTotal|MemAvailable" | tr -s ' ' | tr '\n' ' ')"

"$py" android/injecte.py "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/emulator" "$P/voix" banc > "$R/injecte.txt" 2>&1 & inj=$!
for _ in $(seq 120); do grep -q "^micro simulé : prêt" "$R/injecte.txt" 2> /dev/null && break; kill -0 "$inj" 2> /dev/null || break; sleep 1; done

# Un téléphone simulé qui peine affiche « Pixel Launcher isn't responding » par-dessus l'appli. Tant que cette fenêtre
# est là, Android ne pose pas la question du téléchargement d'une langue : on la referme avant chaque passage.
calme() {
  local qui
  for _ in $(seq 12); do
    qui="$(adb shell dumpsys window windows 2> /dev/null | grep -o "Application Not Responding: [A-Za-z0-9._:]*" | sort -u | tr '\n' ' ')"
    [ -z "$qui" ] && return 0
    echo "   le téléphone simulé peine ($qui) : on referme sa fenêtre et on patiente"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1
    sleep 10
  done
  echo "   le téléphone simulé ne se calme pas : $qui"
}

tags=""
sans_langue=""   # langues que la reconnaissance embarquée n'a pas pu télécharger : leurs passages au réglage 4 sont sautés
for passage in $PASSAGES; do
  IFS=: read -r tag essai lang keys souffle <<< "$passage"
  case " $sans_langue " in *" $lang "*)
    if [ "$essai" = 4 ]; then
      echo "== passage $tag sauté : la reconnaissance embarquée n'a pas $lang"
      echo "ATTENTION, passage $tag sauté : la reconnaissance embarquée du téléphone simulé n'a pas pu télécharger $lang (voir les remarques)." >> "$out/attention.txt"
      continue
    fi ;;
  esac
  list=""
  for k in ${keys//,/ }; do
    case "$k" in *=*) list="$list${list:+,}${k%%=*}:${k#*=}" ;; *) list="$list${list:+,}$k:$DUREE" ;; esac
  done
  echo "== passage $tag : réglage $essai, $lang, $list${souffle:+, paroles soufflées}"
  calme
  n0=$(wc -l < "$R/injecte.txt")
  adb logcat -c || true
  adb logcat -v raw -s BANC:I > "$R/$tag.evt" 2> /dev/null & l1=$!
  adb logcat -v time -s SingerPrompter:I > "$R/$tag.ecoute" 2> /dev/null & l2=$!
  adb logcat -v raw -s ESSAI:I > "$R/$tag.notes" 2> /dev/null & l3=$!
  if [ "$essai" = pack ] || [ "$essai" = langue ]; then
    if [ "$essai" = pack ]; then quoi=le_service_de_google_telecharge_sa_langue; else quoi=la_reconnaissance_embarquee_telecharge_sa_langue; fi
    adb shell am instrument -w -e class "$pkg.BancTest#$quoi" -e langue "$lang" \
      "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$tag.txt" 2>&1
  else
    adb shell am instrument -w -e class "$pkg.BancTest#le_telephone_ecoute_des_chansons" -e essai "$essai" -e langue "$lang" -e chansons "$list" ${souffle:+-e souffle 1} \
      "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$out/$tag.txt" 2>&1
  fi
  sleep 3
  kill "$l1" "$l2" "$l3" 2> /dev/null; wait "$l1" "$l2" "$l3" 2> /dev/null
  tail -n +"$((n0 + 1))" "$R/injecte.txt" > "$R/$tag.inj"
  grep -v "^-----" "$R/$tag.ecoute" > "$out/$tag-ecoute.txt"
  grep -v "^-----" "$R/$tag.notes" >> "$out/remarques.txt"
  adb logcat -d -v time '*:E' | grep -E "AndroidRuntime|FATAL EXCEPTION|ANR in" | tail -n 40 > "$out/$tag-erreurs.txt"
  tail -n 5 "$out/$tag.txt"
  if [ "$essai" = langue ] && ! grep -q "de la reconnaissance embarquée : \(déjà \)\?installé, " "$R/$tag.notes"; then sans_langue="$sans_langue $lang"; fi
  echo "   $(grep -c "^H " "$R/$tag.evt") paquets de mots notés, $(grep -c "^t " "$R/$tag.inj") demi-secondes de son envoyées"
  # Un passage qui n'a pas écouté de la façon demandée mesure autre chose : on le dit en tête des résultats.
  case "$essai" in
    1) voulu=OFFLINE ;; 2) voulu=OFFLINE ;; 3) voulu=ONLINE ;; 4) voulu=EMBEDDED ;; *) voulu="" ;;
  esac
  if [ -n "$voulu" ]; then
    bonnes=$(grep -c "$voulu n°.*mots à" "$out/$tag-ecoute.txt")
    autres=$(grep -E "(EMBEDDED|OFFLINE|ONLINE|PHONE) n°.*mots à" "$out/$tag-ecoute.txt" | grep -v -c "$voulu n°")
    echo "   écoutes qui ont rendu des mots : $bonnes par $voulu, $autres par une autre façon"
    if [ "$autres" -gt 0 ] || [ "$bonnes" -eq 0 ]; then
      echo "ATTENTION, passage $tag : $bonnes écoutes par $voulu ont rendu des mots, $autres par une autre façon d'écouter. Ce passage ne mesure pas (seulement) le réglage $essai : voir la colonne « écoutes »." >> "$out/attention.txt"
    fi
  fi
  case "$essai" in pack|langue) ;; *) tags="$tags $tag" ;; esac
done

kill "$inj" 2> /dev/null; wait "$inj" 2> /dev/null
pkill -f "adb logcat -T 1" 2> /dev/null
# l'envoi du son, sans les lignes d'horaire
grep -v -E "^t " "$R/injecte.txt" > "$out/injecte.txt"
echo "---- remarques de l'essai"; cat "$out/remarques.txt"

# la note : des nombres seulement
{ cat "$out/attention.txt" 2> /dev/null; "$py" -I android/banc/note.py "$P/songs.json" "$R" "$W/cls:/tmp/kotlinc/lib/kotlin-stdlib.jar" $tags; } > "$out/resultats.txt" 2>&1
cat "$out/resultats.txt"
exit 0
