#!/usr/bin/env bash
# Vérifie en une minute, sans le SDK Android, que l'appli et ses essais compilent, puis lance les tests de la logique.
# À lancer avant chaque envoi : une erreur de compilation trouvée ici ne coûte pas un passage de GitHub (7 minutes au mieux).
#
# Comment : le vrai compilateur Kotlin et son module Compose, contre la version de bureau de la boîte à outils d'écran
# (mêmes fonctions que sur Android, publiée sur Maven Central), le système Android de Robolectric, et des doublures
# (dossier doublures/) pour ce qui n'existe que chez Google : androidx.activity, les bibliothèques d'essai, et les
# quatre fichiers de l'appli qui s'appuient sur des bibliothèques Google (Billing, Ocr, Lang, Nano).
# Si on change ce que ces quatre fichiers offrent au reste de l'appli, il faut le reporter dans doublures/app/app.kt.
#
# Ce que ça ne remplace pas : la vraie compilation et les essais sur téléphones simulés de GitHub (essais.sh).
# Les outils (270 Mo) sont téléchargés une fois dans $VERIFIE_CACHE, /tmp/verifie par défaut.
set -u
cd "$(dirname "$0")"
C="${VERIFIE_CACHE:-/tmp/verifie}"
mkdir -p "$C/lib" "$C/tlib"
# miroir de Maven Central tenu par Google (repo1.maven.org limite vite le nombre de téléchargements)
M=https://maven-central.storage-download.googleapis.com/maven2
get() { [ -s "$2" ] || curl -sSfL -m 900 -o "$2" "$1" || { echo "téléchargement impossible : $1"; rm -f "$2"; exit 2; }; }

if [ ! -x "$C/kotlinc/bin/kotlinc" ]; then
  get https://github.com/JetBrains/kotlin/releases/download/v2.4.0/kotlin-compiler-2.4.0.zip "$C/kotlinc.zip"
  (cd "$C" && unzip -q -o kotlinc.zip && rm kotlinc.zip)
fi
get "$M/org/robolectric/android-all/16-robolectric-13921718-2/android-all-16-robolectric-13921718-2.jar" "$C/android-all.jar"
V=1.8.2 # la version de Compose de l'appli (compose-bom 2025.05.00)
for ga in runtime/runtime runtime/runtime-saveable ui/ui ui/ui-geometry ui/ui-graphics ui/ui-text ui/ui-unit ui/ui-util \
          foundation/foundation foundation/foundation-layout animation/animation animation/animation-core; do
  a="${ga#*/}-desktop"; get "$M/org/jetbrains/compose/${ga%/*}/$a/$V/$a-$V.jar" "$C/lib/$a.jar"
done
get "$M/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.10.2/kotlinx-coroutines-core-jvm-1.10.2.jar" "$C/lib/coroutines.jar"
get "$M/org/jetbrains/skiko/skiko-awt/0.9.4.2/skiko-awt-0.9.4.2.jar" "$C/lib/skiko.jar"
for a in ui-test-desktop ui-test-junit4-desktop; do get "$M/org/jetbrains/compose/ui/$a/$V/$a-$V.jar" "$C/tlib/$a.jar"; done
get "$M/junit/junit/4.13.2/junit-4.13.2.jar" "$C/tlib/junit.jar"
get "$M/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar" "$C/tlib/hamcrest.jar"

K="$C/kotlinc/bin/kotlinc"
opts="-nowarn -jvm-target 17 -Xplugin=$C/kotlinc/lib/compose-compiler-plugin.jar"
J=app/src/main/java/app/singprompter
libs="$(ls "$C"/lib/*.jar | tr '\n' ':')$C/android-all.jar"
tlibs="$(ls "$C"/tlib/*.jar | tr '\n' ':')"
failed=0
# compile <nom> <dossier de sortie> <classpath> <fichiers…> : affiche les erreurs, s'il y en a
compile() {
  local what="$1" out="$2" cp="$3"; shift 3
  rm -rf "$out"
  local log; log="$("$K" $opts -cp "$cp" -d "$out" "$@" 2>&1 | grep -v -E "^warning:|^Picked up ")"
  if [ -n "$log" ]; then echo "== $what : ERREURS"; echo "$log" | head -n 80; failed=1; else echo "== $what : compile"; fi
}

# R : les libellés de strings.xml et les deux polices, comme Android les fabrique
{ echo "package app.singprompter"; echo "object R {"; echo "  object string {"
  grep -o 'string name="[a-z_0-9]*"' app/src/main/res/values/strings.xml | sed 's/string name="\(.*\)"/\1/' | awk '{print "    const val " $1 " = " NR}'
  echo "  }"; echo "  object font { const val atkinson_regular = 1; const val atkinson_bold = 2 }"; echo "}"; } > "$C/R.kt"

# chaque libellé anglais a sa traduction française, et l'inverse
diff <(grep -o 'string name="[a-z_0-9]*"' app/src/main/res/values/strings.xml | grep -v app_name | sort) \
     <(grep -o 'string name="[a-z_0-9]*"' app/src/main/res/values-fr/strings.xml | sort) > "$C/strings.diff" \
  || { echo "== libellés : l'anglais et le français n'ont pas les mêmes"; cat "$C/strings.diff"; failed=1; }

compile "l'appli" "$C/out" "$libs" doublures/app/*.kt "$C/R.kt" $(ls $J/*.kt | grep -v -E "/(Billing|Ocr|Lang|Nano)\.kt$")
compile "les essais sur téléphone" "$C/out-essais" "$C/out:$tlibs$libs" doublures/essais/*.kt app/src/androidTest/java/app/singprompter/*.kt
compile "les tests de la logique" "$C/out-tests" "$C/out:$tlibs$libs" app/src/test/java/app/singprompter/*.kt
if [ "$failed" = 0 ]; then
  tests="$(grep -ho "^class [A-Za-z]*Test" app/src/test/java/app/singprompter/*.kt | sed 's/class /app.singprompter./')"
  java -cp "$C/out-tests:$C/out:$tlibs$C/kotlinc/lib/kotlin-stdlib.jar" org.junit.runner.JUnitCore $tests 2>&1 \
    | grep -v -E "^Picked up |^	at (org\.junit|java\.base|jdk\.)" | tail -n 40 > "$C/tests.log"
  if grep -q "^OK (" "$C/tests.log"; then echo "== tests de la logique : $(grep "^OK (" "$C/tests.log")"; else echo "== tests de la logique : ECHEC"; cat "$C/tests.log"; failed=1; fi
fi
[ "$failed" = 0 ] && echo "Tout est bon." || echo "À corriger avant d'envoyer."
exit $failed
