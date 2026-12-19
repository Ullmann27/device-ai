#!/bin/bash
# Hängt einen Eintrag ans Brett an. Aufruf: posten.sh <kürzel> <betrifft: alle|kürzel,kürzel> <art: info|rueckfrage|antwort|anschluss|warnung> "Text"
set -eu
R="$(cd "$(dirname "$0")" && pwd)"
who=$1; whom=$2; kind=$3; shift 3
text="$*"
exec 9>"/home/user/continuum-raum.brett.lock"
flock 9
n=$(grep -c '^### ' "$R/BRETT.md" || true)
printf '\n### %03d · %s UTC · von %s · betrifft %s · %s\n\n%s\n' "$((n+1))" "$(date -u '+%Y-%m-%d %H:%M')" "$who" "$whom" "$kind" "$text" >> "$R/BRETT.md"
echo "Eintrag $((n+1)) geschrieben"
