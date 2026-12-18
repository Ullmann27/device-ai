# Gebiet: Avatar – Kopf und Ganzkörper

## Auftrag des Besitzers

- Der Kopf der KI bleibt, wie er jetzt ist. Den Körper gibt es, er ist abgedeckt.
- Wenn es gebraucht wird – auf die Tafeln zeigen, erklären –, zeigt sich der ganze Körper. „Soll das System selbst
  das einschalten, wenn es empfindet, dass wir es brauchen.“
- Kopfbewegungen, Gesten, bessere Mundbewegung; Animationen aus Meshy auf die KI übertragen.

## Bekannt und Grenzen

- Karte des Bestands: `recherche/tts-heat-avatar.md`.
- Figuren und Animationen ausnahmslos aus Meshy: keine selbst gebauten Figuren, Skelette, errechneten Posen oder
  Hand-Animationen. Meshy liefert Körper-Animation, keine Gesichts- oder Lippenbewegung.
- Keine Meshy-Aufrufe, die etwas erzeugen oder Credits kosten. Fehlende Clips als Kostenliste melden.
- Die Mundbewegung folgt bereits der gemessenen Wortdauer der Stimme (Entwurf #882, im Zweig der Bühne enthalten).

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Entscheidung Kopf oder Ganzkörper aus dem Zustand der Bühne (Hologramm oder Großbild offen,
es wird erklärt, es wird nur geplaudert, Gerät warm) mit Trägheit gegen Flackern; Zuordnung von Anlässen zu
vorhandenen Meshy-Clips; Liste der fehlenden Clips.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen am 18.12.2026, nur lesend, in `/home/user/device-ai` (Zweig der Bühne `claude/continuum-holo-2050-20261218`,
Stand e123ec8e). Pfade ab `app/src/main/java/at/heinz/deviceai/` bzw. `app/src/main/assets/continuum-command03/`.
Mein Zweig steht auf dem Integrationszweig (bb3870a1); dort fehlt das Holo-Deck noch (`Command03Holo*.kt`,
`holo-deck.js`), deshalb benutzt mein Code keine Holo-Klassen, sondern nur Werte.

**Was schon da ist und wiederverwendet wird**

- Vertrag Kopf/Ganzkörper: `cockpit/CockpitContracts.kt:34` `enum class AvatarPresentation { HEAD, FULL_BODY_ORB }`,
  dazu `:29` `fun onPresentation(mode: AvatarPresentation) = Unit`. Niemand ruft es auf (Suche über `app/src/main`).
  Mein Baustein entscheidet genau diesen Wert – kein zweiter Begriff.
- Zustände der Figur: `avatar/AvatarContract.kt:9` `AvatarState` (IDLE, LISTENING, THINKING, RESEARCHING, LEARNING,
  WAITING_FOR_APPROVAL, SPEAKING, BLOCKED); `:32` `AvatarGestureIntent` (WINDOW_FOCUS, CONFIRM_NOD, THINK_MICRO);
  `:77` `AvatarRuntimeSignals`; `:87` `AvatarSinkRegistry`. `avatar/AvatarDirector.kt:8` (564 Zeilen) steuert den
  Kopf (Zustand, Blick, Mundformen ab `:533` `GermanVisemeApproximation`); einen Körper kennt er nicht.
- Muster für eine reine Entscheidung mit Uhr als Parameter: `ui/VisualWorkstationDirector.kt:36`
  `decide(snapshot, nowMillis)`. Mein Regisseur ist gleich gebaut.
- Wärmestufe: `ui/Command03StageSignals.kt:57–68` `quality(thermalStatus, powerSave, profile)` liefert FULL, BALANCED
  oder REDUCED (Profil AUTO: Energiesparen oder Wärmestatus ab MODERATE → REDUCED, ab LIGHT → BALANCED).
  `AgentActivity.kt:2563–2578` `command03Quality()` liest dafür `PowerManager.currentThermalStatus`.
  `native-bridge.js:185` macht daraus die Stufen `full`/`balanced`/`light`; `:455–460` setzt `rest`, solange das
  Gerät selbst rechnet (`:151` `computesLocally`).
- Zustandsbild der Bühne: `AgentActivity.kt:2587` `syncCommand03HtmlState()`; Felder `busy`, `listening`, `speaking`,
  `presence`, `quality`, `cloudBrain`, `holo` (2612–2631); `:2666` `data.put("scene",
  visualWorkstation.decide(…))`, `:2667` `stage.present(data)`; `:2580` `scheduleCommand03HtmlState()`; `:708`
  `mainHandler`.
- Holo-Deck (nur im Zweig der Bühne): `ui/Command03HoloDeck.kt:403`; `:545` `snapshot()` mit `open`, `mode`
  (`cinema|scene|big|talk`), `focus`, `displays[{slot, live, …}]`, `board`; `:541` `live()` mit `focus`;
  `:500` `advance()` – der Fokus ist das zuletzt erreichte Stichwort, dessen Platz **nicht** die Tafel ist: die Tafel
  wird nie als Fokus gemeldet.
- Seite: `index.android.html:38–39` `.orb-zone` und `.avatar-zone`, `:87` lädt `avatar3d.js`. `holo-deck.js:577`
  `layout()`, `:616` `placeBeam()` (Strahl geht vom Rand der Kugel aus, `:639` „so it never crosses the face“),
  `:916` `live(packet)`, `:947` `window.ContinuumHolo`. `native-bridge.js:2717` reicht `state.holo` an die Seite.
  `holo-deck.css:22` breites Raster `"d1 core d2" "d3 core d4"`; `:371/386/406` Großbild: `"screen screen screen"
  "d3 core d4"`; `:419–431` schmal: `"core core" "d1 d2" "d3 d4"`, die Mittelzelle ist dort `minmax(150px,27vh)`, im
  Szenen-Modus `minmax(96px,15vh)`.

**Der Kopf von heute**

- `avatar3d.js`: 634 422 Byte, eine verkleinerte Zeile, three.js Revision 187 ist eingebunden. Schnittstelle
  `window.ContinuumAvatar` (`setState`, `setGaze`, `setSpeechFrame`, `clearSpeech`, `resize`, `getStatus` …). Die
  Datei nimmt genau eine Figur an: 12 038 416 Byte mit SHA-256 `c8b88385…b08b9a`
  (`assets/continuum-avatar.glb`, dieselbe Datei liegt noch einmal unter `assets/avatar3d/`). Das ist die Büste:
  3 Gelenke, 21 Mundformen, kein Bewegungs-Clip. Laut Recherche-Seite stammt sie nicht aus Meshy.
- Ein lesbarer Quelltext von `avatar3d.js` liegt nicht im Repository. Ob die Datei Clips abspielen könnte, ist aus
  der verkleinerten Fassung nicht sicher abzulesen (`GLTFLoader`, `KeyframeTrack`, `PropertyBinding` stehen als Text
  darin, `AnimationMixer` und `AnimationClip` nicht – Klassennamen sind verkleinert). **Unsicher.**

**Was aus Meshy gekauft ist** (liegt unter `…/scratchpad/meshy`, nicht im Repository; mit eigenem Lese-Skript geprüft)

- Figur v1 mit Skelett: `continuum-figur-v1-rigged_character.glb`, 4 891 972 Byte, SHA-256 `5b500917…8327dca47`,
  77 Gelenke (mit Fingern), 31 672 Dreiecke, 1,75 m, **0 Mundformen**, 0 Clips.
- Zwei Clips, die das Rigging von selbst mitliefert: Gehen (`Armature|walking_man|baselayer`, 1,033 s, 5 150 412 Byte)
  und Laufen (`Armature|running|baselayer`, 0,633 s, 5 093 628 Byte). Beide bewegen genau die 77 Gelenke der Figur,
  mit denselben Namen (gemessen) – ein Clip aus einer eigenen Datei lässt sich also über die Gelenknamen auf die
  Figur legen. Es gibt dazu je eine Fassung nur mit Skelett (243 768 und 217 720 Byte).
- **Kein** Clip für Stehen, Zuhören, Erklären oder Zeigen ist gekauft. Gehen und Laufen dienen keinem Anlass der
  Bühne.
- Das Rigging bei Meshy läuft am **21.12.2026 um 06:22:56 UTC** ab (`expires_at` 1797834176135). Danach muss die
  Figur neu mit Skelett versehen werden (5 Credits), bevor ein Clip gekauft werden kann.
- Verbraucht bisher laut Buch (`continuum/ledger.jsonl`): 32 Credits.
- Eigenes Urteil in der Sicherung: Körper, Haltung und Leuchten gut; **Gesicht in der Nahaufnahme grob**, ein Auge
  eingesunken.
- **Sicherung unvollständig:** Das Archiv `backup/continuum-meshy-figur-v1-20261218.zip` enthält 12 Dateien – nur
  die Figur **ohne** Skelett. Die Figur mit Skelett und die Clips (8 Dateien, rund 31,5 MB) liegen nur unter
  `…/scratchpad/meshy/continuum/out/rig/` und bis 21.12. bei Meshy.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Seiten abgerufen am 18.12.2026. Keine Daten des Besitzers in den Anfragen.

**Meshy**

- Preise: Rigging 5 Credits je Anfrage; Animation „3 per action; up to 10 actions per request“; Text to Motion
  `prime` 10, `swift` 3 je Anfrage; Video to Motion 5 je Sekunde. <https://docs.meshy.ai/en/api/pricing>
  **Unsicher:** Was das Übertragen einer erzeugten Bewegung auf die Figur (`motion_task_id`) kostet, sagt die Seite
  nicht. Meine Liste rechnet es wie eine Aktion (3).
- Animation: `POST /openapi/v1/animations`; `rig_task_id` muss ein gelungenes Rigging sein; genau eines von
  `action_id`, `action_ids` (1 bis 10, keine Wiederholung) oder `motion_task_id` (nur zweibeinige Figur). Mit
  `action_ids` kommt **eine** Datei je Format, jede Aktion als eigener Clip, in der Reihenfolge der Liste, benannt
  nach der Bibliothek. Mit `motion_task_id` heißt der Clip `retarget_clip`. Sind die Dateien des Riggings nach
  `expires_at` gelöscht, antwortet Meshy mit 404: „you need to rig the character again“. Die Liste der Bibliothek
  abzurufen kostet nichts. Gesicht, Lippen, Mundformen: kommen auf der Seite nicht vor.
  <https://docs.meshy.ai/en/api/animation>
- Text to Motion: Text höchstens 400 Zeichen; `duration` ist Pflicht, 2 bis 10 Sekunden in Schritten von 0,5;
  `prime` liefert FBX, `swift` liefert BVH; `prime` ist in EU, Vereinigtem Königreich und Südkorea nicht verfügbar
  (Antwort 400), und so erzeugte Bewegungen dürfen dort nicht verwendet werden; der Clip bleibt 3 Tage.
  <https://docs.meshy.ai/en/api/text-to-motion> – Für uns heißt das: nur `swift`.
- Rigging: liefert Figur mit Skelett und `basic_animations` (Gehen, Laufen); höchstens 380 000 Dreiecke; für
  Zweibeiner und Vierbeiner; Ablauf über `expires_at`. <https://docs.meshy.ai/en/api/rigging-and-animation>
- Aufbewahrung: 3 Tage (Studio-Team 14 Tage), danach löscht Meshy die Dateien.
  <https://docs.meshy.ai/en/api/asset-retention>
- Bibliothek: 804 Animationen (677 für Zweibeiner), am 18.12. in `…/scratchpad/meshy/lib/library.json` gesichert
  (`GET /openapi/v1/animations/library`). Darin gibt es **keine** Zeige-Geste; der einzige Name mit „point“ ist
  Nr. 279 (Waffe aufheben und zielen). Passende Namen: Stehen 0, 11, 243, 336; Zuhören 47; Erklären 313, 314, 310,
  56. Ob sie an unserer Figur gut aussehen, ist **nicht geprüft** – Meshys Vorschaubilder zeigen eine Puppe.
- Rechte: Hilfe-Artikel von Meshy: mit bezahltem Tarif „You retain full private ownership of the assets you
  generate“, solange man sie nicht in die Meshy-Community stellt; im Gratis-Tarif CC BY 4.0 mit Nennung.
  <https://help.meshy.ai/en/articles/9992001-can-i-use-meshy-assets-commercially-license-copyright-explained>
  **Unsicher:** Der Artikel nennt Figuren mit Skelett und Animationen nicht eigens; die Nutzungsbedingungen selbst
  habe ich nicht gelesen. Vor einer Kundenversion prüfen.

**three.js (steckt schon in `avatar3d.js`)**

- `AnimationMixer`: „a player for animations on a particular object in the scene“; `clipAction`, `update(delta)`.
  <https://threejs.org/docs/pages/AnimationMixer.html>
- `AnimationAction`: `crossFadeTo`, `fadeIn`, `fadeOut`, `setLoop`, `clampWhenFinished` („the animation will
  automatically be paused on its last frame“). <https://threejs.org/docs/pages/AnimationAction.html>
- `SkeletonUtils.clone` und `retargetClip`. <https://threejs.org/docs/pages/module-SkeletonUtils.html> – Umrechnen
  auf ein anderes Skelett brauchen wir nicht, solange Figur und Clips aus demselben Rigging stammen (siehe Messung
  oben).
- Lizenz MIT, „Copyright © 2010-2026 three.js authors“.
  <https://raw.githubusercontent.com/mrdoob/three.js/dev/LICENSE>

**glTF 2.0 (Khronos)**

- Ein Animationskanal zielt auf einen Knoten per Index („the index of the node containing the animated property“)
  mit `translation`, `rotation`, `scale` oder `weights`; `joints` ordnet Gelenke Knoten zu; die Zahl der `weights`
  ist die Zahl der Mundformen (morph targets).
  <https://raw.githubusercontent.com/KhronosGroup/glTF/main/specification/2.0/Specification.adoc>
  (die HTML-Fassung unter registry.khronos.org antwortete mit 403).
- Folgerung von mir, keine Aussage der Norm: Ein Clip in einer eigenen Datei meint die Knoten **seiner** Datei. Auf
  die Figur passt er nur über gleiche Gelenknamen. Bei den zwei gekauften Clips gemessen: gleich.

**Android**

- `PowerManager.getCurrentThermalStatus()` ab API 29; Stufen `THERMAL_STATUS_NONE` bis `SHUTDOWN`; LIGHT: „Light
  throttling where UX is not impacted“, MODERATE: „Moderate throttling where UX is not largely impacted“, SEVERE:
  „Severe throttling where UX is largely impacted“. Eine Berechtigung nennt die Seite dafür nicht.
  <https://developer.android.com/reference/android/os/PowerManager> – Der Bestand liest das schon; ich brauche
  nichts Neues.

## Entwurf

**Grundsatz.** Der Kopf ist das, was die Bühne ohne Grund zeigt. Der Körper braucht einen Grund, und jeder Zweifel
geht zum Kopf. Ich baue nichts, was sich bewegt: Mein Code nennt nur, **welcher fertige Meshy-Clip** gerade dran
ist. Keine Pose, kein Gelenk, kein Winkel kommt in meinem Code vor.

**Wann der Körper von selbst kommt.** Wenn eine Antwort gesprochen wird (`presence == SPEAKING`) **und** im Raum
etwas steht, das sie erklärt: ein Display, die Tafel, das Großbild oder ein Hologramm. Reines Gespräch bleibt beim
Kopf. Stehen nur noch Displays da und niemand spricht, kommt er nicht.

**Was den Kopf sofort hält oder zurückholt** (feste Reihenfolge, ohne Abgangs-Clip): Zustand nicht lesbar · Besitzer
hat „nur Kopf“ gesagt · keine Figur mit Steh-Clip eingebaut · Holo-Deck aus · ein Video läuft · eine Arbeitsszene
belegt die Bühne · schmale Bühne · das Gerät rechnet selbst (Bühne ruht) · Gerät warm (REDUCED) · Gerät leicht warm
(BALANCED). Das letzte folgt aus dem Wärme-Vertrag in `BAUEN.md`: Dauerschleifen nur in `full`. Steh- und
Erklär-Clip sind Schleifen, und eine eingefrorene Figur zeige ich nie. Diese Sperren gelten auch gegen den Wunsch
des Besitzers nach dem Körper.

**Trägheit gegen Flackern** (Werte einstellbar, je höchstens 10 Minuten):
- 0,7 s muss der Bedarf anhalten, bevor der Körper kommt;
- mindestens 6 s bleibt er, und 3,5 s über das Ende des Bedarfs hinaus – die Pausen zwischen den gesprochenen
  Stücken einer Antwort schicken ihn nicht weg;
- zwischen zwei Auftritten ist der Kopf mindestens 2,5 s zu sehen;
- eine Zeige-Geste wird frühestens nach 1,2 s durch die nächste ersetzt.
Die Zeit kommt vom Aufrufer (`elapsedRealtime`). Springt die Uhr zurück, gilt das als „keine Zeit vergangen“.

**Was die Figur tut, solange sie da ist.** Kommt die Stimme zu einem Platz (`holo.focus`), zeigt sie einmal dorthin
und erklärt dann weiter; ohne Fokus erklärt sie; hört die KI zu, hört die Figur zu; sonst steht sie. Richtungen
(vom Besitzer aus gesehen): breite Bühne D1 links oben, D2 rechts oben, D3 links unten, D4 rechts unten; Großbild
und Hologramm oben; schmale Bühne: alle vier Displays unten. Fehlt ein Clip, nimmt sie den einfacheren (Zeigen →
Erklären → Stehen). Fehlt der Steh-Clip, gibt es keinen Körper.

**Weg der Daten.** Zustandsbild der Bühne → `StageMoment.fromSnapshot(...)` → `AvatarPresentationDirector.decide(...)`
→ ein Wert `figure` im selben Zustandsbild (`mode`, `reason`, `figure`, `occasion`, `clip`, `transition`) → die Seite
blendet Kopf oder Körper ein und spielt den genannten Clip. Der Regisseur sagt mit `recheckInMillis`, wann sich die
Entscheidung von selbst ändert; dann fragt die App noch einmal. Kein eigener Zeitgeber, kein Dauerlauf.

**Figuren-Regal.** Was eingebaut ist, steht in einem Verzeichnis (`FigureShelf`, Format
`continuum.avatar.figure.v1`): die Figur und je Anlass ein Clip, jeweils mit Dateiname, Größe, SHA-256 und Herkunft.
Als Herkunft gibt es nur vier Werte, alle Meshy (`meshy-rigging`, `meshy-library`, `meshy-text-to-motion`,
`meshy-video-to-motion`). Alles andere wird abgewiesen, und zwar das ganze Verzeichnis. So kann technisch keine
selbst gebaute Figur oder Bewegung auf die Bühne. Die Seite soll Größe und Prüfsumme vor dem Laden prüfen, wie
es der Kopf heute tut (noch nicht gebaut).

**Zeichner für die Figur (noch nicht gebaut, gehört der Bühne).** `avatar3d.js` nimmt nur die Büste an und hat keinen
Quelltext. Für den Körper braucht es eine zweite, kleine Zeichen-Datei (Vorschlag `figure3d.js`), die die
Meshy-Figur lädt und Clips mit `AnimationMixer` abspielt und überblendet. Regeln dafür: nur einer von beiden
zeichnet (Kopf pausiert, solange der Körper zu sehen ist), nur in Stufe `full`, kein eigener Zeitgeber. Offen ist,
ob three.js ein zweites Mal eingebunden werden muss (rund 0,7 MB) oder ob es den Quelltext von `avatar3d.js` gibt.

**Mund.** Die Meshy-Figur hat keine Mundformen, und Meshy liefert keine. Am Körper bewegt sich der Mund also
nicht. Das fällt in der Ganzkörper-Ansicht weniger auf (das Gesicht ist klein), ist aber so. Lippenbewegung bleibt
beim Kopf. Einen Mund für die Meshy-Figur selbst zu bauen wäre ein Verstoß gegen die Vorgabe.

**Nur Vollversion?** Mein Baustein selbst ist ohne Schlüssel und ohne Kosten und kann in beide Versionen. Die
Figur-Dateien sind mit dem Tarif des Besitzers erzeugt: Ob sie in einer Kundenversion weitergegeben werden dürfen,
ist vor der Kundenversion zu klären (siehe Rechte oben). Vorschlag: Körper zuerst nur in der Vollversion. Bestellt
wird bei Meshy nie aus der App heraus, sondern am Schreibtisch nach Freigabe.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-avatar-20261218`, Commit `e2a03aec`, Entwurf
<https://github.com/Ullmann27/device-ai/pull/889>, Arbeitsverzeichnis `/home/user/wt/avatar`. Nur neue Dateien im eigenen
Paket `app/src/main/java/at/heinz/deviceai/avatar/stagecraft/` (Tests unter `app/src/test/java/…/stagecraft/`).
Reine JVM-Logik, nirgends eingehängt, keine bestehende Datei geändert.

| Datei | Was sie kann |
|---|---|
| `StageMoment.kt` | Liest aus dem Zustandsbild der Bühne, was für die Entscheidung zählt. Unbekanntes macht den Moment „nicht lesbar“ → Kopf. |
| `AvatarPresentationDirector.kt` | Entscheidet Kopf oder Körper mit Trägheit, wählt Anlass und Clip, nennt den Grund auf Deutsch und den Zeitpunkt der nächsten Änderung. |
| `MeshyClipCatalog.kt` | Zehn Anlässe und der Weg zu ihrem Clip bei Meshy (Bibliotheks-Nummer oder Auftrag „von Meshy erzeugen lassen“), die gekaufte Figur, die zwei gekauften Clips, die Zeige-Richtungen. |
| `FigureShelf.kt` | Liest das Verzeichnis der eingebauten Figur streng, ganz oder gar nicht; nur Meshy als Herkunft. |
| `MeshyShoppingList.kt` | Rechnet die Kostenliste der fehlenden Clips mit Meshys Preisen. Bestellt nichts. |
| `FigureWishes.kt` | Erkennt das Wort des Besitzers („Zeig dich ganz“, „Zeig nur deinen Kopf“, „Entscheide wieder selbst, wie du dich zeigst“). Reine Funktion nach Brett 029, hängt sich nirgends ein. |

**Was heute wirklich passiert, wenn man es einhängt:** nichts Sichtbares. Es ist keine Figur mit Steh-Clip
eingebaut, also sagt der Regisseur immer „Kopf“ (Grund: keine Figur mit Steh-Clip). Der Körper erscheint erst, wenn
Clips gekauft, die Dateien eingebaut und der Zeichner der Bühne gebaut sind.

**Was noch nicht geht**
- Kein Zeichner für die Figur, kein Einblenden, kein Clip läuft irgendwo.
- Kein Verzeichnis und keine Figur-Datei in der App.
- Die Tafel löst kein Zeigen aus (die Bühne meldet sie nicht als Fokus).
- Im Großbild stehen D3 und D4 neben der Figur, nicht darunter; es gibt dafür keine eigene Richtung.
- Der Wort-Erkenner nimmt nur Sätze, die die KI selbst ansprechen („dich“, „deinen“). „Nur den Kopf bitte“ nimmt er
  nicht – das könnte auch ein Hologramm meinen.
- Die Längen der zu erzeugenden Clips (Zeigen 4 s, Auftritt/Abgang 3 s) und die englischen Aufträge an Meshy sind
  mein Vorschlag, nicht erprobt.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (läuft über die gemeinsame Bau-Sperre):

```
/home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/avatar /home/user/wt/avatar/meine-tests.txt \
  at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirectorTest at.heinz.deviceai.avatar.stagecraft.StageMomentTest \
  at.heinz.deviceai.avatar.stagecraft.FigureShelfTest at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalogTest \
  at.heinz.deviceai.avatar.stagecraft.MeshyShoppingListTest at.heinz.deviceai.avatar.stagecraft.FigureWishesTest
```

Letzter Lauf, wörtlich: `ERGEBNIS tests=115 failures=0 errors=0 skipped=0`, `gradle rc=0`.
Je Klasse: Regisseur 39, Moment 18, Regal 20, Katalog 13, Kostenliste 14, Wort-Erkenner 11.

Die Läufe der Reihe nach, nichts weggelassen:
1. `ERGEBNIS tests=103 failures=0 errors=0 skipped=0` (rc=0) – fünf Klassen, erster Lauf.
2. `ERGEBNIS tests=104 failures=0 errors=0 skipped=0` (rc=0) – nach drei Änderungen: „leicht warm“ sperrt den Körper
   jetzt ganz (vorher durfte ein gezeigter Körper zu Ende stehen – das widersprach dem Wärme-Vertrag), Clip-Länge
   im Auftrag an Meshy, eine Compiler-Warnung behoben.
3. **Gegenprobe** mit acht absichtlich eingebauten Fehlern: `ERGEBNIS tests=104 failures=40 errors=0 skipped=0`
   (rc=1). Jeder der acht Fehler ließ mindestens einen Test rot werden. Danach die Quellen zurückgestellt und per
   SHA-256 mit dem Stand von Lauf 2 verglichen (fünfmal gleich).
4. `ERGEBNIS tests=104 failures=0 errors=0 skipped=0` (rc=0) – nach dem Zurückstellen.
5. `ERGEBNIS tests=115 failures=0 errors=0 skipped=0` (rc=0) – mit dem Wort-Erkenner (sechste Klasse).

Am Schreibtisch, nicht über `bauen.sh`: die gekauften GLB-Dateien mit einem eigenen Lese-Skript ausgelesen (Größen,
Prüfsummen, Gelenke, Clips, Gelenknamen von Figur und Clips verglichen).

**Nicht geprüft**
- Nichts auf einem Gerät. Kein Bild: Es gibt noch nichts zu sehen.
- Ob die genannten Bibliotheks-Clips an unserer Figur gut aussehen.
- Ob Meshy aus Text brauchbare Zeige-Gesten erzeugt (nur `swift` ist in der EU erlaubt).
- Ob die Clip-Dateien der Animation-Schnittstelle die ganze Figur enthalten (dann rund 5 MB je Datei) oder ob es
  sie auch nur mit Skelett als GLB gibt.
- Die Trägheits-Werte (0,7 s, 6 s, 3,5 s, 2,5 s, 1,2 s) sind gesetzt, nicht am Bild erprobt.
- Der Wort-Erkenner gegen die Erkenner der Nachbargebiete: nur mit eigenen Gegenbeispielen, nicht gegen deren
  Code.
- Die übrigen Tests der App habe ich nicht laufen lassen (ich ändere keine bestehende Datei).

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine davon angefasst. Reihenfolge = Reihenfolge des Einbaus. Zeilen: Zweig der Bühne, Stand e123ec8e.

1. **`AgentActivity.kt`, bei `:2477`** (neben `visualWorkstation`) – der Regisseur und das Regal:
   ```kotlin
   private val avatarPresentation = at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector()
   @Volatile private var avatarShelf = at.heinz.deviceai.avatar.stagecraft.FigureShelf.EMPTY
   @Volatile private var avatarWish = at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish.AUTO
   ```
2. **`AgentActivity.kt`, nach `:2666`** (nach `data.put("scene", …)`, weil ich `scene.kind` lese; vor
   `stage.present(data)`):
   ```kotlin
   val figure = avatarPresentation.decide(
       at.heinz.deviceai.avatar.stagecraft.StageMoment.fromSnapshot(data, narrow = stageIsNarrow, wish = avatarWish),
       avatarShelf, android.os.SystemClock.elapsedRealtime())
   data.put("figure", figure.wire())
   figure.recheckInMillis?.let { mainHandler.postDelayed({ scheduleCommand03HtmlState() }, it) }
   ```
   `stageIsNarrow` = Breite der Bühne unter 700 CSS-Pixel (dieselbe Grenze wie `holo-deck.css:419`). Grund: eine
   Entscheidung je Zustandsbild, ohne eigenen Takt.
3. **`AgentActivity.kt`, Weiche vor dem Modell** (Brett 029, baut der Koordinator):
   `at.heinz.deviceai.avatar.stagecraft.FigureWishes.parse(text)?.let { avatarWish = it; scheduleCommand03HtmlState() }`
   – und eine kurze gesprochene Bestätigung. Grund: das Wort des Besitzers.
4. **Laden des Verzeichnisses** beim Start der Bühne: `avatarShelf = FigureShelf.parse(text).shelf` mit dem Text einer
   neuen Datei `assets/continuum-command03/assets/figure/figure.json`. Diese Datei und die Figur-Dateien lege ich
   erst an, wenn Clips gekauft sind – vorher gemeldet, wie in `RAUM.md` verlangt.
5. **`native-bridge.js:2717` und `holo-deck.js`** (Bühne): `state.figure` lesen; `stage.dataset.figure =
   "head"|"body"`; in `layout()` (`:577`) der Figur die Mittelzelle in voller Höhe geben; `.avatar-zone` und Kugel
   dabei ausblenden (nur `opacity`/`transform`); `placeBeam()` (`:616`) im Körper-Modus von der Figur ausgehen
   lassen.
6. **Neue Zeichen-Datei der Bühne** (Vorschlag `figure3d.js`, neue Asset-Datei, vorher melden): lädt die Datei aus
   `figure.file` nach Prüfung von `bytes` und `sha256`, spielt `clip.name` aus `clip.file`, blendet über, spielt
   `transition` einmal. Nur in `body[data-native-effects="full"]`.
7. **`ui/Command03HoloDeck.kt:500` `advance()`** (Bühne): die Tafel als Fokus melden, wenn die Stimme dort ist –
   sonst kann die Figur nicht auf die Tafel zeigen. Mein Code kennt dafür noch keinen Platz; den lege ich an,
   sobald die Bühne es meldet.

Kein Manifest, kein Gradle, keine Berechtigung, keine Bibliothek, kein Werkzeug, kein bestehender Test.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Berechtigungen:** keine neuen.
- **Bibliotheken:** keine neuen in dieser Welle. Später für den Zeichner: three.js (MIT) – steckt schon in
  `avatar3d.js`; ein zweites Mal einbinden nur, wenn es keinen anderen Weg gibt.
- **Lizenzen:** Meshy-Figur und -Clips mit bezahltem Tarif: laut Hilfe-Artikel Eigentum des Besitzers, solange nicht
  in die Community gestellt. Für eine Kundenversion vorher die Nutzungsbedingungen lesen (unsicher, siehe Recherche).
- **Kosten in dieser Welle:** 0. Nichts gekauft, kein Aufruf bei Meshy, der etwas erzeugt.
- **Größe der App später:** Figur 4,9 MB; jeder Clip in eigener Datei mit ganzer Figur rund 5 MB. Die drei
  Bibliotheks-Clips kommen in **einer** Datei, wenn man sie in einer Anfrage bestellt. Sieben erzeugte Clips wären
  im schlechtesten Fall rund 35 MB – ungeprüft.

**Kostenliste der fehlenden Clips – zur Freigabe, nichts davon ist bestellt.** So gibt sie
`MeshyShoppingList.plan(...).lines()` aus (Preise Stand 18.12.2026, Rigging noch gültig):

```
Ruhig stehen: Bibliothek Nr. 0 „Idle“ – 3 Credits
Zuhören: Bibliothek Nr. 47 „Listening Gesture“ – 3 Credits (Zugabe)
Erklären mit den Händen: Bibliothek Nr. 313 „Talk with Hands Open“ – 3 Credits
Zeigen nach links oben: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits
Zeigen nach rechts oben: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits
Zeigen nach links unten: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits
Zeigen nach rechts unten: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits
Zeigen nach oben (Großbild, Hologramm): von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits
Auftritt: vom Kopf zum ganzen Körper: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits (Zugabe)
Abgang: vom ganzen Körper zum Kopf: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits (Zugabe)
Nötig: 36 Credits · Zugaben: 15 Credits · zusammen: 51 Credits
Alle Auswahl-Clips zum Vergleichen dazu: 18 Credits
```

- Nach dem 21.12.2026 06:22 UTC kommen 5 Credits für ein neues Rigging dazu (nötig 41, zusammen 56).
- Kleinster sinnvoller Schritt: nur Stehen und Erklären aus der Bibliothek, **6 Credits**, eine Anfrage, eine Datei.
  Damit kann der Körper schon erscheinen und erklären, zeigt aber noch nirgends hin.
- Unsicher an der Liste: die 3 Credits fürs Übertragen einer erzeugten Bewegung (siehe Recherche) und ob eine
  erzeugte Zeige-Geste beim ersten Versuch brauchbar ist – jeder weitere Versuch kostet wieder 6.

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer (über den Koordinator)**

1. **Erst die Figur entscheiden, dann Clips kaufen.** Figur v1 hat laut eigener Sicherung ein grobes Gesicht. Clips
   werden je Figur gekauft (Rigging 5 + Clips). Wer jetzt für v1 kauft und dann Figur 2 nimmt, zahlt doppelt.
   Welche Figur soll es sein?
2. **Kostenliste freigeben?** Ganz (51), nur das Nötige (36) oder zuerst nur Stehen und Erklären (6)?
3. **Körper auf dem zugeklappten, schmalen Bildschirm?** Dort bekommt die Mitte höchstens 27 % der Höhe, im
   Szenen-Modus höchstens 15 % – zu wenig für eine stehende Figur. Vorschlag: nein, nur aufgeklappt. So ist es
   gebaut (umschaltbar mit `bodyOnNarrowStage`).
4. **Körper bei leicht warmem Gerät?** Gebaut ist: nein (Wärme-Vertrag). Wenn doch gewünscht, ist das eine
   Ausnahme vom Vertrag, die der Besitzer aussprechen muss.
5. **Mund am Körper bleibt zu.** Einverstanden, oder soll der Körper nur zu sehen sein, wenn das nicht stört
   (zum Beispiel nie in Nahaufnahme)?
6. **Der Kopf von heute stammt nicht aus Meshy.** Bleibt er trotz der Meshy-Regel, wie er ist? (So verstehe ich
   „Der Kopf bleibt, wie er jetzt ist“.)
7. **Kundenversion mit oder ohne Körper?**

**An die Bühne / den Koordinator**

8. Wer baut den Zeichner für die Figur, und gibt es den Quelltext von `avatar3d.js`? Kann der Kopf-Zeichner
   pausieren, solange der Körper zu sehen ist?
9. Kann `advance()` die Tafel als Fokus melden (Anschluss 7)?
10. Was bedeutet `FULL_BODY_ORB` – Körper **mit** Kugel dahinter? Ich blende die Kugel im Entwurf aus.
11. Neue Vorgabe „Zeichner“ (Brett 032): Soll die Figur beim Zeichnen etwas tun (eigener Anlass, eigener Clip)?
    Ich habe nichts dafür gebaut.
12. Die Figur mit Skelett und die zwei Clips sind **nicht** in der Sicherung (siehe Bestand). Bitte sichern, bevor
    der Arbeitsordner geleert wird oder Meshy am 21.12. löscht.

**An verstehen**

13. Wo steht `FigureWishes.parse` in der Reihenfolge der Erkenner? Er nimmt nur Sätze mit „dich“/„dein…“ und Kopf
    oder Körper; Fragen und Verneinungen lehnt er ab.

**An waerme**

14. Der Körper läuft nur in Stufe `full`. Reicht das, oder soll er zusätzlich nach einer festen Zeit von selbst
    gehen?

## Anschluss Welle 3

**Stand:** Zweig `claude/continuum-anschluss-avatar-20261218`, Kopf `c7c52085` (Basis `e4ce6e93`), Entwurfs-PR
https://github.com/Ullmann27/device-ai/pull/912. Registry-Zeile:
`add(at.heinz.deviceai.avatar.stagecraft.OwnerFigureLane(host))`.

**Gebaut (in der App angeschlossen):**

- Spur `FIGURE` (`avatar/stagecraft/OwnerFigureLane.kt`) an der Gebiets-Weiche, eine Zeile in `OwnerAreaRegistry`. Sie
  nimmt genau die Sätze von `FigureWishes` („Zeig dich ganz“, „Zeig nur deinen Kopf“, „Entscheide wieder selbst, wie
  du dich zeigst“, auch „Kannst du dich ganz zeigen?“) und setzt den Wunsch. Er gilt, bis der Besitzer ihn ändert oder
  die App neu startet; ein neues Gespräch ändert ihn nicht.
- Die Entscheidung des Regisseurs geht als Feld `figure` (`Decision.wire()`) über `host.stage("figure", …)` an die
  Bühne, nur wenn sie sich ändert. Neu entschieden wird bei jedem Bühnenbild (`FigureStageRelay`: `AgentActivity`
  reicht es direkt nach `stage.present(data)` weiter), bei jedem Wort des Besitzers und nach `recheckInMillis` über
  `host.afterMillis` – kein eigener Takt. Eine Nachfrage, die der Host verworfen hat (Activity pausiert), wird beim
  nächsten Bild neu geplant.
- Schmal heißt wie auf der Seite: Breite der Bühne unter 700 CSS-Pixel (Breite der Bühnen-Ansicht durch die Dichte).
- Das Verzeichnis der Figur (`FigureShelf`) wird einmal aus `assets/continuum-command03/assets/figure/figure.json`
  gelesen; jede genannte Datei muss im selben Ordner liegen. Heute gibt es den Ordner nicht: Kopf, Grund `NO_FIGURE`.
  Unlesbares Verzeichnis oder fehlende Datei: Kopf und eine Zeile im Arbeitsprotokoll.
- „Zeig dich ganz“ heute: „Meine Ganzkörper-Figur ist noch nicht eingebaut, deshalb bleibt es beim Kopf …“, dann die
  Kostenliste aus `MeshyShoppingList` Zeile für Zeile (nötig 36, Zugaben 15, zusammen 51 Credits; nach dem
  21.12.2026 06:22 UTC 41/56 mit neuem Skelett), dass die 3 Credits fürs Übertragen geschätzt sind (Befund 2 der
  Prüfung), dass die Clips nur für diese Figur gelten, dass danach noch der Zeichner fehlt, und „Bestellt habe ich
  nichts.“ Kein Aufruf bei Meshy, keine Rückfrage, nichts nach außen.
- Mit installierter Figur (bisher nur im Test): Körper beim Erklären nach 700 ms, auf das Wort sofort; jede Sperre
  (schmale Bühne, Deck zu, Film, Arbeitsszene, Ruhe, warm, unlesbar) mit einem wahren Satz. Zeige-Anlass ohne eigenen
  Clip trägt den Erklär-Clip mit `loop: true` (Befund 3).
- Wärme (Brett 050): `rest.level` ungleich „awake“ ruht die Figur, auch ein unlesbarer Eintrag; ohne Feld `rest`
  ändert sich nichts.
- Bühne: `native-bridge.js` `renderFigure` liest `state.figure` und setzt `body[data-figure]`. „body“ steht nur, wenn
  ein Figur-Zeichner (`window.ContinuumFigure.show(record) === true`) wirklich zeichnet; `hide()` beim Zurück. Den
  Zeichner gibt es nicht, also bleibt der Kopf. `holo-deck.css` blendet den Kopf nur bei `data-figure="body"` im
  offenen Deck aus (opacity/visibility, keine Bewegung, kein Filter, kein Takt).

**Getestet:**

- `bauen.sh` mit 10 Testquellen (Klassen `at.heinz.deviceai.avatar.stagecraft.*` und
  `at.heinz.deviceai.lanes.OwnerAreaLanesTest`) auf `c7c52085`: `ERGEBNIS tests=144 failures=0 errors=0 skipped=0`,
  `gradle rc=0`.
- Neu: `OwnerFigureLaneTest` (17 Fälle, Fake-Host mit Uhr von Hand; 30 Gegenbeispiele der Nachbargebiete: Telefon,
  WhatsApp, Nachrichten, Fernseher, Licht, Auto, Musik/YouTube, Navigation, Akte, PDF, Brief, Coding, „Wo ist …“,
  Wetter, Kalender, menschlicher Körper, Kopf einer Statue, „Entscheide selbst“, Fragen, Verneinung),
  `FigureStageRelayTest` (5), `StageMomentTest` +1.
- `check-visual-source.mjs`: PASS. `native-bridge-behavior.test.mjs`: 111/111.
- Bild (Playwright/Chromium, swiftshader) 1280×900 und 412×915, Basis gegen neu: Kopf an derselben Stelle, sichtbar;
  Feld `figure` „body“ ohne Zeichner: Kopf bleibt; nur mit einem Prüfstand-Zeichner im Prüfskript weicht der Kopf und
  kommt danach zurück. Bilder selbst angesehen.
- `git merge-tree` mit Integration `e1815554` und den Anschluss-Zweigen akte, coding, handy, medien, navigation-bild,
  waerme, weltblick, zuhause und fernseher-apps: konfliktfrei.

**Nicht geprüft:**

- Kein Gerät: echter Ablauf, Schwelle 700 CSS-Pixel am Fold7 zu- und aufgeklappt, Nachfrage über den Handler, wie die
  Stimme die lange Kostenliste vorliest (Zeilenumbrüche, „Nr.“, „–“).
- Keine echte Figur und kein Zeichner; nicht die ganze Testsuite, kein Lint; `AreaRecognizerOverlapTest` der
  Integration nicht auf diesem Zweig (die Spur nimmt genau die Sätze von `FigureWishes`, das dort schon steht).

**Nicht gebaut, mit Grund:**

- Anschluss 7 (Tafel als Fokus in `Command03HoloDeck.advance`): nicht klein und sicher. Ein festgeschriebener Test sagt
  „die Tafel ist keine Anzeige zum Zeigen“, die Seite kennt als Fokus nur D1–D4/GROSS/SZENE (der Strahl verschwände),
  und die Kostenliste hat keinen Zeige-Clip nach unten. Ohne Figur hätte es keinen Nutzen.
- Zwei Figur-Zeichner nie zugleich (Brett 050): der Kopf-Zeichner `avatar3d.js` hat kein Pausieren; mit einem
  künftigen Figur-Zeichner wird der Kopf nur ausgeblendet. Das muss der Zeichner lösen.

**Offene Entscheidungen (Besitzer):** welche Figur (v1 oder Figur 2) – erst dann Clips; Freigabe der Kostenliste (51,
36 oder 6 für Stehen und Erklären; Auswahl-Clips +18); Skelett läuft am 21.12.2026 06:22 UTC ab (danach +5); wer baut
den Figur-Zeichner; Körper auf dem schmalen Bildschirm (gebaut: nein) und bei leicht warmem Gerät (gebaut: nein);
Mund am Körper; Kundenversion mit oder ohne Körper; soll der Wunsch einen Neustart überdauern (gebaut: nein).

**Vorschlag ToolRegistry:** keiner nötig – die Spur hat kein Werkzeug und keine Wirkung nach außen.

### Gegenpruefung

Prüfer `pruefung-avatar`, 18.12.2026. Stand vorher c7c52085, nachher **ef5485ae** (gepusht auf denselben Zweig, PR #912;
Commits cd5b1123, c209eca3, ef5485ae). Geändert: `avatar/stagecraft/FigureWishes.kt`, `FigureWishesTest` (+4 Fälle),
neu `FigureLaneRouteTest`, eine Bedingung in `native-bridge.js` (`renderFigure`). Keine ToolRegistry, keine Signatur,
kein Manifest, keine Gradle-Datei, nichts gelöscht.

**Angeschlossen – Kette selbst verfolgt:** Satz → `sendCurrentInput` → (die reinen Erkenner davor lassen die
Figur-Wünsche durch, jetzt mit `FigureLaneRouteTest` belegt) → `ownerAreaLanes.handle` → Zeile in `OwnerAreaRegistry`
→ `OwnerFigureLane` (Reihenfolge FIGURE nach CODING, vor WORLDVIEW) → Wunsch, `acceptOwnerTurn`, Regisseur,
`reply` (READ_ONLY_TOOL, auf 8 000 Zeichen begrenzt) und `activity`. Bühne: `host.stage("figure", wire())` nur bei
Änderung → `ownerAreaStage` → Takt nach 150 ms → `syncCommand03HtmlState` → `stage.present` → `renderFigure`; danach
`ownerFigureStage.presented(data)` → `watch` → neu entscheiden. Alles auf dem UI-Thread, `afterMillis` prüft
`isFinishing/isDestroyed`, der Zuhörer läuft in `runCatching`. Keine Berechtigung, keine `<queries>`, kein Netz, kein
Meshy-Aufruf. Zahlenformat locale-fest (`Locale.ROOT`, java.time mit festem Muster, minSdk 26).

**Bericht des Erbauers – bestätigt:**

- Registry-Zeile, Reihenfolge, Spur nimmt genau `FigureWishes`; `host.stage` nur bei Änderung; Nachfrage über
  `afterMillis`, kein eigener Takt; Figur-Ordner, heute `NO_FIGURE`; Kosten 36/15/51, nach Ablauf 41/56; Ablauf des
  Skeletts 21.12.2026 06:22 UTC (von Hand nachgerechnet); keine ToolRegistry, kein Manifest, kein Gradle.
- Anschluss 7 zu Recht nicht gebaut: `Command03HoloDeckTest` hält fest, dass die Tafel keine Anzeige zum Zeigen ist.
- Die 144 Tests des Erbauers liegen in meinen Läufen und sind grün. `check-visual-source.mjs` PASS,
  `native-bridge-behavior.test.mjs` 111/111 – selbst gelaufen, vor und nach meiner Änderung.
- Bild: eigener Playwright-Lauf (Chromium/swiftshader, Skript nur im Scratch) 1280×900 und 412×915 mit echtem
  Deck-Schnappschuss: „body“ ohne Zeichner → Kopf bleibt; Prüfstand-Zeichner → Kopf weg (opacity 0, visibility hidden,
  keine Transition), „head“ → Kopf zurück, `hide()` genau einmal; werfender Zeichner und Unsinn-Einträge → Kopf; keine
  Seitenfehler; bei Ruhe (`light`) bewegt sich nichts. Bilder selbst angesehen.
- Überschneidung: auf den kompilierten Klassen der Integration (71a28347) nimmt keiner der 25 Erkenner und Spuren
  einen der 33 Figur-Sätze außer `FigureWishes`/Spur FIGURE. `AreaRecognizerOverlapTest`, `StudioWishesTest` und
  `PhoneWishesTest` der Integration (41 Fälle) sind mit dem neuen `FigureWishes` grün (lesend gestartet, Bericht in den
  Scratch geschrieben, nichts in der Integration verändert).

**Eingeschränkt:** „Neu entschieden bei jedem Bühnenbild“ gilt erst, wenn die Spur besteht: `ownerAreaLanes` ist
`by lazy` und entsteht beim ersten Besitzer-Satz, der die Weiche erreicht. Fragen und Bemerkungen nannte der Bericht
„beim Modell“ – das stimmte nur für Sätze mit Fragewort am Anfang (Mangel 1).

**Mängel – behoben:**

1. **mittel – Bemerkungen und Fragen wurden Befehle, teils mit dem Gegenteil** (cd5b1123). Am alten Erkenner (gleich
   in der Integration) nahm die Spur: „Ich entscheide selbst, wie du dich zeigst“ → „entscheide wieder selbst“; „Ich
   kann nur deinen Kopf sehen“, „Man kann nur deinen Kopf sehen“, „Wir sehen nur deinen Kopf“, „Du zeigst immer nur
   deinen Kopf“, „Zeigst du immer nur deinen Kopf?“, „Ich gehe wieder zurück zu deinem Kopf“, „Bisher kannst du nur
   deinen Kopf zeigen“, „Ob du nur deinen Kopf zeigen kannst“, „Kannst du dich ganz zeigen oder nur als Kopf?“, „Zeig
   mir nur den Kopf deiner Statue“ → Kopf festgeheftet bis zum Neustart; „Ich kann dich ganz sehen“, „Du zeigst dich
   ganz“, „Zeigst du dich ganz?“ → die lange Kostenliste. Jetzt zählt nur ein Befehl oder Wunsch: Imperativ (überall,
   auch „Jarvis zeig dich ganz“), Infinitiv am Satzteil-Ende hinter „ich will/möchte“, „kannst du“/„kann ich“ am Anfang
   oder „lass mich“, und „Nur dein Kopf reicht“. Kein Wunsch: Nebensatz (dass, wenn, ob …), „ich“ ohne Wunschwort,
   „kann/kannst“ mitten im Satzteil, „oder“, „zeigst“ als Verb, „entscheide“ direkt hinter „ich“, Kopf ohne
   „dich/dein…“ davor. Alle bisher genommenen Testsätze bleiben genommen. Rot-Beleg am alten Erkenner: `ERGEBNIS
   tests=18 failures=3 errors=0 skipped=0`, `gradle rc=1` (genau die drei neuen Ablehn-Tests).
2. **gering – Bühne gab „body“ auch bei geschlossenem Deck an den Zeichner** (ef5485ae). Der Kopf weicht nur im offenen
   Deck; ein Eintrag, der beim Schließen noch im Schnappschuss steht, oder ein vom Besitzer auf der Seite geschlossenes
   Deck hätte mit einem künftigen Zeichner Kopf und Körper nebeneinander gezeigt (im Bild nachgestellt). Jetzt fragt
   `renderFigure` den Zeichner nur bei `body.holo-on`. Heute ohne Wirkung.
3. Ergänzt (kein Mangel, eine Lücke des Berichts): `FigureLaneRouteTest` – Stimme, Korrektur, Werkzeuge, Internet,
   Meldungen, Coding-Agenten, Speicher, Fähigkeiten, Rollen-Schutz, Chief, Routinen, Systemprüfung, Bot-Adresse,
   Gesprächston, Gruß, Smalltalk, Mission, Dokumenten-Tisch, Senden, Briefing nehmen keinen der 26 Figur-Wünsche.

**Offen, nicht behoben:**

4. **mittel, schlafend (erst mit eingebauter Figur) – Rückkopplung mit der Wärme-Ruhe, nur in der Integration.** Der
   Adapter der Integration ruft in `stage()` für jeden Eintrag `stageRestChanged()`: das zählt als Bühnen-Ereignis und
   weckt eine ruhende Bühne. Mit Figur ändert die Spur ihren Eintrag gerade *weil* die Bühne ruht (Grund RESTING; mit
   Wunsch „ganz“ Körper → Kopf). Dieser Eintrag weckt die Bühne, die Spur schreibt wieder um, 20 s später beginnt es
   von vorn: die Bühne käme nie zu „still“, mit Wunsch „ganz“ wechselte die Figur etwa alle 22,5 s (20 s Ruhe-Frist +
   2,5 s Mindestzeit Kopf). Heute ohne Wirkung: ohne Figur steht der Grund fest auf NO_FIGURE, der Eintrag ändert sich
   nur auf ein Wort des Besitzers. In diesem Zweig nicht behebbar (den Haken gibt es nur in der Integration).
   Vorschlag an die Koordination: in `OwnerAreaAdapter.stage` für `key == "figure"` kein `stageRestChanged()` – die
   Figur folgt der Ruhe, sie weckt sie nicht.
5. gering – Spur entsteht erst mit dem ersten Satz an der Weiche (`by lazy`); davor gibt es kein Feld `figure` und
   keinen selbsttätigen Körper. Heute ohne Wirkung.
6. gering – die Antwort auf „Zeig dich ganz“ hat rund 1 650 Zeichen und wird ganz vorgelesen (mit „Nr.“, „–“, „·“).
   Der Auftrag verlangte die Liste; besser: kurz sprechen, Liste nur zeigen. Braucht ein „nur zeigen“ am Host.
7. gering – „Gekauft sind bisher nur … (Gehen, Laufen)“ steht fest im Text, nicht aus `MeshyClipCatalog.BOUGHT`;
   heute richtig.
8. gering, erst mit Figur – die Antwort beim Wort liest das letzte Bühnenbild; beim Zuhören ist die Bühne in der
   Integration „calm“, die Antwort kann also „Gerade ruht die Bühne“ sagen, obwohl danach beim Sprechen der Körper kommt.
9. Hinweis – lieber verweigern als raten: „Hey Jarvis kannst du dich ganz zeigen“ ohne Komma und „Ich will, dass du nur
   deinen Kopf zeigst“ gehen jetzt ans Modell; „Jarvis zeig dich ganz“ und „Kannst du dich ganz zeigen?“ werden genommen.
   Zwei Figur-Zeichner zugleich bleibt offen (vom Erbauer erklärt); der Zeigestrahl beginnt mit Prüfstand-Zeichner
   weiter an der Stelle des Kopfes – Sache des künftigen Zeichners.

**Tests nachher:** `bauen.sh` mit 12 Testquellen (Klassen `at.heinz.deviceai.avatar.stagecraft.*`,
`at.heinz.deviceai.lanes.OwnerAreaLanesTest`, `at.heinz.deviceai.heat.StageRestPolicyTest`) auf ef5485ae:
`ERGEBNIS tests=175 failures=0 errors=0 skipped=0`, `gradle rc=0`. `git merge-tree` mit Integration 71a28347:
konfliktfrei. Nicht geprüft: Gerät, ganze Testsuite, Lint.
