# Arbeiten, bauen, testen, abliefern

## Arbeitsverzeichnis und Zweig

- Das Verzeichnis `/home/user/device-ai` gehört dem Koordinator. **Dort nur lesen**, nie schreiben und keine
  git-Befehle, die etwas ändern. Es zeigt den neuesten Stand der Bühne (Zweig `claude/continuum-holo-2050-20261218`,
  auch mit noch nicht eingetragenen Änderungen).
- Eigenes Arbeitsverzeichnis anlegen (Kürzel aus `RAUM.md`):

      git -C /home/user/device-ai fetch -q origin integrate/continuum-command03-android-20261115
      git -C /home/user/device-ai worktree add /home/user/wt/<kürzel> -b claude/continuum-<kürzel>-20261218 origin/integrate/continuum-command03-android-20261115

  Existiert das Verzeichnis oder der Zweig schon, weiterverwenden (`git -C /home/user/wt/<kürzel> status`), nichts
  löschen.
- Basis aller Gebietszweige ist der Integrationsstand `integrate/continuum-command03-android-20261115`. Das Holo-Deck
  gibt es dort noch nicht (Entwurf #884); wer es braucht, liest es im Verzeichnis des Koordinators nach und liefert
  nur Text in der Sprache der Bühne.

## Bauen und testen

- Reine Logik ohne Android-Klassen schreiben, wo es geht: Sie läuft als gewöhnlicher JVM-Test. Robolectric lässt
  sich hier nicht laden. `org.json` steht den Tests zur Verfügung.
- Test starten (nimmt selbst die gemeinsame Bau-Sperre, es läuft immer nur ein Gradle-Lauf):

      printf '%s\n' app/src/test/java/at/heinz/deviceai/<paket>/<MeinTest>.kt > /home/user/wt/<kürzel>/meine-tests.txt
      /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/<kürzel> /home/user/wt/<kürzel>/meine-tests.txt 'at.heinz.deviceai.<paket>.<MeinTest>'

  Der erste Lauf in einem neuen Verzeichnis übersetzt die ganze App und dauert mehrere Minuten; mit Wartezeit an der
  Sperre kann es deutlich länger dauern. Als Hintergrundbefehl starten und auf das Ende warten, nicht abbrechen.
  Die Zeile `ERGEBNIS tests=… failures=… errors=… skipped=…` gehört wörtlich in den Bericht.
  `bau.log` und `meine-tests.txt` nicht eintragen.
- Seiten und Bilder: Chromium und Playwright sind vorhanden (`require('playwright')`, `chromium.launch()`; für WebGL
  `args: ['--enable-unsafe-swiftshader']`). Was man sieht, am Bild selbst kritisch prüfen; ein grüner Test ist kein
  Beleg dafür, dass es gut aussieht.
- Für Web-Dateien der Bühne gilt der Wärme-Vertrag: kein `filter`/`backdrop-filter`, Bewegung nur über `transform`
  und `opacity`, jede Bewegung hinter `body[data-native-effects="full"|"balanced"]`, Dauerschleifen nur in `full`,
  kein eigenes `setInterval`, in `rest`/`light` bewegt sich nichts.

## Abliefern

- Kleine, in sich fertige Commits. Abschluss der Commit-Nachricht:

      Co-Authored-By: Claude <noreply@anthropic.com>
      Claude-Session: https://claude.ai/code/session_016mth9WYAKSr3dzSCCCZFSz

  Keine Modellbezeichnung in Commits, Entwürfen oder Code. Keine persönlichen Daten des Besitzers, keine echten
  Fallnamen, keine Schlüssel.
- Hochladen: `git -C /home/user/wt/<kürzel> push -u origin claude/continuum-<kürzel>-20261218` (bei Netzfehler bis
  zu viermal mit Pause wiederholen). Kein Force-Push.
- Entwurf (Draft-PR) über REST anlegen, wenn für den Zweig noch keiner offen ist:

      gh api repos/Ullmann27/device-ai/pulls -f title='Entwurf <Gebiet>: <Inhalt>' -f head='claude/continuum-<kürzel>-20261218' \
        -f base='integrate/continuum-command03-android-20261115' -F draft=true -f body="$(cat /home/user/wt/<kürzel>/pr.md)"

  Der Text nennt getrennt: gebaut, getestet (Befehl und Zahl), nicht geprüft, Anschlussstellen. Er endet mit:

      🤖 Generated with [Claude Code](https://claude.com/claude-code)

      https://claude.ai/code/session_016mth9WYAKSr3dzSCCCZFSz

  `pr.md` nicht eintragen. GraphQL (`gh pr …`) ist hier gesperrt, deshalb `gh api`.
- Am Ende: Gebietsseite `gebiete/<kürzel>.md` ausfüllen und einen Abschluss-Eintrag aufs Brett schreiben.

## Nach außen

- In Suchanfragen, Abrufen und Schnittstellen-Aufrufen stehen keine persönlichen Daten des Besitzers (Name, Adresse,
  E-Mail, Fallnamen, Kennzeichen). Als Kennung einen allgemeinen Namen verwenden.
- Meshy: keine Aufrufe, die etwas erzeugen oder Credits kosten. Fehlendes als Kostenliste melden.
- Nichts kaufen, nichts bestellen, keine Konten anlegen.
