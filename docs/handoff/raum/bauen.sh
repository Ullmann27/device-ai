#!/bin/bash
# Baut und testet in einem Arbeitsverzeichnis. Es läuft immer nur ein Gradle-Lauf zur selben Zeit (Maschine: 4 Kerne).
# Aufruf: bauen.sh <arbeitsverzeichnis> <liste-der-testquellen> <Testklasse> [<Testklasse> …]
#   liste-der-testquellen: Textdatei, je Zeile ein Pfad ab Repo-Wurzel zu einer Testquelle, die übersetzt werden soll
#   (die eigene Testdatei und alles, was sie an Test-Hilfen braucht). Produktivquellen werden immer ganz übersetzt.
set -u
S=/tmp/claude-0/s/940099583528/scratchpad
W=$1; L=$2; shift 2
tests=(); for t in "$@"; do tests+=(--tests "$t"); done
export ANDROID_HOME=$S/sdk ANDROID_SDK_ROOT=$S/sdk
cd "$W" || exit 9
exec 9>"/home/user/continuum-raum.bau.lock"
echo "warte auf die Bau-Sperre …"; flock 9; echo "Bau-Sperre erhalten $(date -u '+%H:%M:%S')"
rm -rf app/build/test-results/testDebugUnitTest
gradle --no-daemon --console=plain --max-workers=2 -I $S/focused.init.gradle -Dfocused.tests="$L" :app:testDebugUnitTest --rerun "${tests[@]}" > "$W/bau.log" 2>&1
rc=$?
tail -25 "$W/bau.log"
python3 - "$W" <<'PY'
import sys,glob,xml.etree.ElementTree as ET
t=f=e=s=0
for p in glob.glob(sys.argv[1]+'/app/build/test-results/testDebugUnitTest/*.xml'):
    r=ET.parse(p).getroot(); t+=int(r.get('tests'));f+=int(r.get('failures'));e+=int(r.get('errors'));s+=int(r.get('skipped'))
print(f'ERGEBNIS tests={t} failures={f} errors={e} skipped={s}')
PY
echo "gradle rc=$rc"
exit $rc
