# Continuum – Abstimmungsraum (eingerichtet 18.12.2026)

Der Besitzer hat verlangt, dass jedes Gebiet des Ausbaus von einem eigenen Agent begonnen wird und dass sich die
Agents hier abstimmen, damit sich nichts überschneidet und später keine schwer auffindbaren Fehler entstehen.

## Die Regel, die für alle gilt

1. **Vor jedem Arbeitsbeginn und vor jedem Commit** `BRETT.md` von unten nach oben lesen, bis zum letzten selbst
   gelesenen Eintrag.
2. Bei jedem neuen Eintrag entscheiden: betrifft er mein Gebiet? Wenn nein, weiterarbeiten. Wenn ja, eine
   **Rückfrage** aufs Brett schreiben (mit `posten.sh`), solange am nicht betroffenen Teil weiterarbeiten und den
   betroffenen Teil erst nach der Antwort festlegen.
3. Jeder Agent arbeitet **nur in seinen eigenen Dateien** (Spalte „Eigene Dateien“ unten) in seinem eigenen
   Arbeitsverzeichnis und Zweig.
4. **Gemeinsame Dateien ändert nur der Koordinator.** Wer dort etwas braucht, schreibt die Anschlussstelle in seine
   Gebietsseite (Datei, Stelle, genauer Code, Grund) und meldet sie aufs Brett.
5. Neue Berechtigungen, Bibliotheken, Modelle, Schriften und fremde Quellen werden mit Lizenz und Quelle aufs Brett
   gemeldet, bevor sie eingebaut werden.
6. Nichts Fertiges löschen oder überschreiben, kein Force-Push, kein Merge, keine APK, keine GitHub-Actions.
7. Berichte trennen strikt: **gebaut**, **getestet** (mit Befehl und Zahl), **nicht geprüft**. Nichts auf dem
   Gerät gilt als bestätigt.

## Gemeinsame Dateien (nur Koordinator)

- `app/src/main/java/at/heinz/deviceai/AgentActivity.kt`
- `app/src/main/java/at/heinz/deviceai/ui/ContinuumCommand03OriginalStage.kt`
- `app/src/main/java/at/heinz/deviceai/ui/Command03Holo*.kt`
- `app/src/main/java/at/heinz/deviceai/AgentToolLayer.kt`, `ToolRegistry.kt`
- `app/src/main/java/at/heinz/deviceai/localmodel/ClaudeBrain.kt`
- `app/src/main/AndroidManifest.xml`, jede `build.gradle*`, `settings.gradle*`, `gradle/`
- `app/src/main/assets/continuum-command03/` (alle vorhandenen Dateien; neue Dateien dort nur nach Meldung)
- vorhandene Tests, die Bestände festschreiben (z. B. `DeviceToolGateTest`, `NormalInstallManifestTest`)
- `CLAUDE.md`, `AGENTS.md`

## Gebiete

| Kürzel | Gebiet | Zweig | Eigene Dateien | Welle |
|---|---|---|---|---|
| buehne | Bühne, Holo-Deck, Hologramm-Werkstatt (Koordinator) | `claude/continuum-holo-2050-20261218` | `ui/Command03Holo*.kt`, `assets/continuum-command03/holo-*` | läuft |
| coding | Continuum-Coding | `claude/continuum-coding-20261218` | `…/deviceai/coding/`, `assets/continuum-coding/` | 1 |
| dokumente | Dokumente, PDF, Präsentationen | `claude/continuum-dokumente-20261218` | `…/deviceai/documents/studio/`, `assets/continuum-documents/` | 1 |
| akte | Recht und Akten | `claude/continuum-akte-20261218` | `…/deviceai/legal/casefile/` | 1 |
| handy | Handy-Fähigkeiten, Vollversion/Kundenversion | `claude/continuum-handy-20261218` | `…/deviceai/phone/`, `app/src/vollversion/` | 1 |
| verstehen | Verstehen, Gedächtnis, Mitdenken, Modellwahl | `claude/continuum-verstehen-20261218` | `…/deviceai/understanding/` | 1 |
| zuhause | Zuhause: Geräte im WLAN, Fernseher | `claude/continuum-zuhause-20261218` | `…/deviceai/smarthome/` | 1 |
| medien | Medien: YouTube, Spotify, Netflix, Video | `claude/continuum-medien-20261218` | `…/deviceai/media/hub/` | 1 |
| weltblick | Welt-Blick: Kamera, Zählen, Geschäfte, Orte | `claude/continuum-weltblick-20261218` | `…/deviceai/worldview/` | 1 |
| avatar | Avatar: Kopf und Ganzkörper | `claude/continuum-avatar-20261218` | `…/deviceai/avatar/stagecraft/` | 1 |
| waerme | Wärme und Fehlersuche | `claude/continuum-waerme-20261218` | Befundliste; Korrekturen nur außerhalb der gemeinsamen Dateien | 1 |
| stimme | Gespräch und Stimme | `claude/continuum-stimme-20261218` | `…/deviceai/voice/dialog/` | 1b |
| auto | Android Auto und Fahrzeugdaten | `claude/continuum-auto-20261218` | `…/deviceai/car/` | 1b |
| navigation | Continuum-Navigation | `claude/continuum-navigation-20261218` | `…/deviceai/navigation/` | 1b |
| computer | Computer der KI, Desktop-Fassung | `claude/continuum-computer-20261218` | `…/deviceai/computer/desk/`, `desktop/` | 1b |

`…/deviceai/` steht für `app/src/main/java/at/heinz/deviceai/` (Tests entsprechend unter `app/src/test/java/…`).
Liegt in einem genannten Paket schon etwas, bleibt es unangetastet; der Agent meldet es und legt ein Unterpaket an.

## Schnittstellen zwischen Gebieten (Stand 18.12.2026)

- **Anzeige auf der Bühne:** Jedes Gebiet, das etwas zeigen will, liefert nur Text in der Sprache der Bühne
  (`[[D1 …]]`, `[[TAFEL …]]`, `[[GROSS …]]`, `[[SZENE …]]`), siehe `Command03HoloDeck.kt` und
  `Command03HoloScene.kt` im Zweig der Bühne. Eigene Zeichenflächen werden mit dem Koordinator abgestimmt.
- **Erdkugel und Orte:** Die Kugel mit Orten nach Breite und Länge zeichnet die Bühne. Welt-Blick und Navigation
  liefern Orte, keine eigene Kugel.
- **Karte:** Welt-Blick und Navigation teilen sich eine Kartengrundlage; die Wahl trifft das Gebiet Navigation und
  meldet sie hier.
- **Dokumente:** Recht und Akten, Coding und alle anderen geben Inhalte als Dokument-Modell des Gebiets Dokumente
  aus; niemand baut einen zweiten PDF-Weg.
- **Browser/Computer:** Recht und Akten bedient JustizOnline über den Computer der KI; die Anmeldung macht immer
  der Besitzer selbst.
- **Werkzeuge mit Wirkung nach außen** (anrufen, senden, schalten, kaufen) laufen ausnahmslos über `ToolGate` mit
  Bestätigung des Besitzers.

## Dateien in diesem Raum

- `BRETT.md` – das Brett, nur anhängen, mit `posten.sh`
- `BAUEN.md` – Arbeitsverzeichnis anlegen, bauen, testen, Zweig und Entwurf anlegen
- `gebiete/<kürzel>.md` – Auftrag, Bestand, Entwurf, Anschlussstellen, Prüfungen, Fragen je Gebiet
- `recherche/` – Ergebnisse lesender Agents (Karten des Bestands, geprüfte Recherchen)
