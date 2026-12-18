# Gebiet: Wärme und Fehlersuche

## Auftrag des Besitzers

- Die Gerätewärme weiter senken.
- Reparieren und optimieren, „so lange, bis du keine Optimierung mehr findest“.
- Eine fehlerfreie App.

## Bekannt und Grenzen

- Karten des Bestands: `recherche/tts-heat-avatar.md`, `recherche/voice-input.md`.
- Dieses Gebiet liest die ganze App, ändert aber die gemeinsamen Dateien nicht. Befunde werden mit Datei, Zeile,
  Beleg, Vorschlag und Risiko gemeldet; der Koordinator oder das zuständige Gebiet baut sie ein.
- Der Wärme-Vertrag der Bühne steht in `BAUEN.md`.
- Ohne Gerät ist Wärme nicht messbar. Belegbar sind Ursachen im Code (Dauerschleifen, Abfragen im Takt, wache
  Sperren, Sensoren, Neuzeichnen, doppelte Arbeit). Gemessenes und Vermutetes trennen.

## Vorschlag für den ersten Baustein

Eine nach Wirkung geordnete Befundliste zu Wärme und zu Fehlern (Abstürze, Wettläufe, Lecks, verschluckte Fehler),
jeder Befund am Code nachgewiesen. Kleine sichere Korrekturen außerhalb der gemeinsamen Dateien mit Test.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen wurde das Arbeitsverzeichnis des Koordinators `/home/user/device-ai` (Zweig
`claude/continuum-holo-2050-20261218`, zuletzt Stand `474bcb28`, 18.12.2026 gegen 11:25 UTC), nur lesend. Die
Zeilennummern gelten für diesen Stand; `holo-deck.js` hat sich während meiner Arbeit verschoben, deshalb steht bei
jeder Stelle auch der Name der Funktion. Pfade ohne Vorsatz liegen unter `app/src/main/java/at/heinz/deviceai/`,
Web-Dateien unter `app/src/main/assets/continuum-command03/`.

### Was die Wärme heute schon steuert

| Was | Wo | Was es tut |
|---|---|---|
| Stufe der Bühne | `ui/Command03StageSignals.kt` 57-68 (`quality`) | Profil AUTO: REDUCED bei Stromsparen oder Thermik-Status ≥ 2, BALANCED bei ≥ 1, sonst FULL. Profil FULL senkt erst bei ≥ 4, SAVER ist immer REDUCED. Die Stufe hängt nur an Thermik und Stromsparen, nie an der Zeit. |
| Wunsch-Bildrate des Fensters | `ui/Command03StageSignals.kt` 77, gesetzt in `AgentActivity.kt` 2563-2578 (`command03Quality`) | 60 Hz für das Fenster. |
| Thermik-Meldung | `AgentActivity.kt` 1899-1918 (`addThermalStatusListener`, bei 1917 wieder abgemeldet) | stößt ein neues Zustandsbild an. |
| Zustandsbild an die Seite | `AgentActivity.kt` 2580-2585 (150 ms gebündelt), 2587-2706 (`syncCommand03HtmlState`), `stage.present(data)` bei 2667 | ganzes JSON, ereignisgetrieben; zusätzlich alle 5 s durch das Dashboard (siehe Befund W4). |
| Bildtakt-Regler der Seite | `native-bridge.js` 10-85 (`frameGovernor`, `pump` ab 55) | umhüllt `requestAnimationFrame`; gibt Bilder nur im erlaubten Takt weiter. |
| Takt je Stufe | `native-bridge.js` 143 (`frameLimits` FULL [30,15], BALANCED [20,10], REDUCED [10,6] als [sonst, Gerät rechnet]), 149 (`localComputeFrames` 5/4/3), 496 (`renderPresence`) | Leerlauf nimmt den ERSTEN Wert, also in FULL 30 Bilder je Sekunde. |
| Effektstufen | `native-bridge.js` 185 (`effectTiers` full/balanced/light), 455-466 (`renderMotionGate`: `rest`, solange das Gerät selbst rechnet) | schaltet CSS-Bewegung über `body[data-native-effects]`. |
| Pause bei unsichtbarer Seite | `native-bridge.js` 3089-3100 (Klasse `native-light-paused`), `native-layer.css` 489-493 | hält CSS-Animationen an; die JS-Zeichenschleifen stoppt die Seite nicht selbst, das erledigt der Browser (siehe Recherche R3). |
| Hologramm-Zeichner | `holo-scene.js` 1674-1676 (`tick`: zeichnet nur bei Bedarf, stoppt bei `document.hidden`) | gut gebaut, kein Dauerläufer. |
| Lebenszyklus | `AgentActivity.kt` 1029-1106 (`onPause`: Bühne pausiert, außer ein Computer-Bild läuft, 1037-1040; Kamera wird bei 1080 gestoppt; Takte bei 1102-1104 entfernt), 1141-1147 (`onStop` pausiert immer), 1149-1254 (`onDestroy` beendet die Ausführer) | in Ordnung. |
| Lokales Modell | `localmodel/LocalModelThermalGuard.kt` (hält bei Status ≥ 3 an), `localmodel/LocalModelComputeBudget.kt` (Kerne: BALANCED höchstens 4, COOL höchstens 2; Fold7 startet COOL) | in Ordnung. |
| Lern-Aufträge im Hintergrund | `ContinuumOfflineLearningBudget` (höchster erlaubter Status 1), `routines/OwnerRoutineRuntime.kt` 213-217 | prüfen die Thermik. |
| Messwerkzeug des Besitzers | `evaluation/HeatMeasurement*.kt` (liest Thermik-Status, `getThermalHeadroom(0)` bei `HeatMeasurementAndroid.kt` 693, Akkutemperatur, Bildzähler der Seite über `ContinuumNative.frameProbe`), `tools/heat-report/heat-report.mjs` (Vorher/Nachher-Tabellen) | das ist das Werkzeug für jede Messung am Gerät. |

### Was es NICHT gibt (jeweils per Suche über `app/src/main/java` geprüft)

- Keine wache Sperre: kein `WakeLock`, `WifiLock`, `MulticastLock`. `FLAG_KEEP_SCREEN_ON` nur im Fahrmodus
  (`AgentActivity.kt` 19684/19691) und in der Messung (`evaluation/HeatMeasurementAndroid.kt` 287-289).
- Kein Sensor auf der Kotlin-Seite der Bühne (nur `ui/SpatialPresenceAndLightBridge.kt` 38 in der alten nativen
  Hülle). Auf der Web-Seite gibt es einen (Befund W3).
- Kein `onRenderProcessGone`, kein `pauseTimers`/`resumeTimers`, kein `setRendererPriorityPolicy` (Befund F1).
- Kein `onUserInteraction` und kein `dispatchTouchEvent` in `AgentActivity.kt` – die App weiß heute nicht, wann der
  Besitzer zuletzt etwas getan hat. Es gibt also keinen Begriff von „Ruhe“. Auch `ui/JarvisRenderQuality.kt` kennt
  nur die Stufe, nicht die Zeit. Mein Baustein verdoppelt nichts.
- Kein Ordner `heat`, `thermal` oder `rest` im Bestand.

## Befundliste Wärme, nach erwarteter Wirkung geordnet

Zu jedem Befund: Stelle, Mechanismus, Beleg, Vorschlag, Risiko. „Am Code belegt“ heißt: Die Zeile tut das. „Am
Schreibtisch gemessen“ heißt: echter Browser auf der Baumaschine mit Software-Zeichnung (siehe Prüfung) – das zeigt,
was die Seite vom Gerät verlangt, nicht die Wärme. „Nur am Gerät messbar“ heißt: Die Größe der Wirkung kennt
niemand, bevor der Besitzer mit seiner Wärme- und Zeitmessung vorher/nachher misst.

### W1 – Die Bühne zeichnet im Leerlauf ohne Ende weiter (größter Hebel)

- **Stelle:** `native-bridge.js` 143 und 496 (Leerlauf = erster Wert = 30 Bilder/s in FULL); `scene.js` 798 und 880
  (2D-Fläche über die ganze Bühne, Schleife ohne Leerlauf-Stopp); `avatar3d.js` (Kopf in WebGL, `setAnimationLoop`);
  dazu die CSS-Dauerschleifen.
- **Mechanismus:** Solange Thermik-Status 0 ist – der Normalfall –, bleibt die Stufe FULL. Drei Zeichner und bis zu
  18 Dauer-Animationen laufen dann mit bis zu 30 Bildern je Sekunde, auch wenn seit einer Stunde niemand etwas
  getan hat. Die Thermik-Meldung kommt erst, wenn das Gerät schon warm ist.
- **Am Code belegt:** ja (die Stufe kennt keine Zeit, siehe Bestand).
- **Am Schreibtisch gemessen:** Im Leerlauf FULL ist der Haupt-Faden der Seite zu rund 70-78 % beschäftigt (700-780
  ms je Sekunde), der Grafik-Prozess verbraucht mehr als einen ganzen Kern; 10 Dauer-Animationen laufen bei
  geschlossenem, 18 bei offenem Raum. Mit Ruhestufe „still“ (2 Bilder/s, Schleifen angehalten): Haupt-Faden 100-175
  ms/s, Grafik-Prozess 97-238 statt 800-1600 ms/s, 0 laufende Dauer-Animationen.
- **Nicht gezeigt:** Der Schritt 30 → 12 Bilder („calm“) ließ sich auf der Baumaschine nicht zeigen: Sie schafft
  ohne Grafikchip selbst nur 3-16 Bilder je Sekunde.
- **Nur am Gerät messbar:** wie viel Grad und wie viel Akku das bringt.
- **Vorschlag:** Ruhestufen nach Zeit (mein Baustein `StageRestPolicy`, Anschlussstellen A1-A3).
- **Risiko:** Die Bühne wirkt nach zwei Minuten ohne Eingabe „eingefroren“ (gewollt, aber sichtbar – Besitzer
  entscheidet die Zeiten). Aufwachen dauert ein Zustandsbild (150 ms Bündelung) plus ein Bild. Sprache, Arbeit und
  ein laufendes Computer-Bild gelten als Arbeit und ruhen nie.

### W2 – Der Bildtakt-Regler weckt die Seite in jedem Bildschirm-Bild, auch wenn er nichts weitergibt

- **Stelle:** `native-bridge.js` 55-71 (`pump`), letzte Zeile der Funktion:
  `if(waiting.size && !armed) {armed = true;request(pump);}`.
- **Mechanismus:** Wartet ein Zeichner auf sein nächstes Bild, fordert der Regler das echte
  `requestAnimationFrame` in JEDEM Bildschirm-Bild neu an und prüft nur, ob die Zeit schon reif ist. Bei Takt 5
  (das Gerät rechnet selbst!) wird der Haupt-Faden der Seite also trotzdem rund 60-mal je Sekunde geweckt, und
  jedes Wecken zieht eine Stil-Berechnung für die laufenden Animationen nach sich. Genau dann soll der Prozessor
  dem Modell gehören.
- **Am Schreibtisch gemessen:** Zustand „Denkt am Gerät“ (Stufe `rest`, Takt 5): 5 Bilder/s, aber 47-54 Weckrufe und
  ebenso viele Stil-Läufe je Sekunde. Stufe `light`, Takt 10: 45-47 Weckrufe/s. Mit „schlafendem“ Regler (Zeitgeber
  bis kurz vor dem nächsten fälligen Bild): rund 10 Weckrufe/s bei Takt 5 und 3,7/s bei Takt 2.
- **Vorschlag:** Anschlussstelle A4.
- **Risiko:** Ein Zeitgeber ist ungenauer als der Bildtakt (einzelne Bilder bis etwa 17 ms später); ein höherer Takt
  muss den Schlaf sofort beenden (im Vorschlag enthalten). Die Lippenbewegung läuft mit Takt 30 und ist nicht
  betroffen (bei 30 schläft der Regler nie).

### W3 – Der Bewegungssensor läuft im Leerlauf mit

- **Stelle:** `holo-deck.js`, Funktion `syncTilt` (940-946) meldet `deviceorientation` an, sobald der Raum offen ist,
  die Stufe `full` gilt und die Licht-Bewegung an ist; `onTilt` (ab 919) setzt daraus zwei CSS-Werte auf der Bühne.
  Der Raum ist ab Werk offen (`AgentActivity.kt` 2491-2494, Einstellung `holo_deck`).
- **Mechanismus:** Solange ein Zuhörer angemeldet ist, hält der Browser die Lage-Sensoren des Geräts wach und fragt
  sie 60-mal je Sekunde ab (Recherche R6); jede Änderung ab 0,1 Grad wird als Ereignis an die Seite geschickt – in
  der Hand also praktisch dauernd. Die Seite drosselt zwar selbst auf 66 ms, die Sensoren und die Abfrage laufen
  aber weiter.
- **Am Schreibtisch gemessen:** Leerlauf FULL mit offenem Raum: 1 Zuhörer angemeldet; in BALANCED, REDUCED und `rest`:
  0.
- **Nur am Gerät messbar:** der Strom der Sensoren (Beschleunigung, Drehrate, Magnetfeld).
- **Vorschlag:** Neige-Effekt nur, solange die Ruhestufe „awake“ ist (A3); sonst abmelden.
- **Risiko:** Der Tiefen-Effekt beim Neigen fehlt nach 20 Sekunden Ruhe, bis der Besitzer die Bühne berührt.

### W4 – Alle 5 Sekunden wird der ganze App-Speicher durchgezählt und ein volles Zustandsbild geschickt

- **Stelle:** `AgentActivity.kt` 638-646 (`dashboardRefresh`, 5 000 ms), 1843-1889 (`refreshDashboard`, bei 1886 folgt
  ein Zustandsbild); `ContinuumDashboardCollector.kt` 70-131 (`collect`) und 225-253 (`storage` läuft mit `sizeOf`
  durch alle Dateien unter `filesDir`, Tiefe bis 6, ohne Zwischenspeicher).
- **Mechanismus:** Im Vordergrund läuft alle 5 Sekunden: Lern-Kern anlegen, Zeitleiste und Verlaufsdatei lesen,
  Auftragsliste lesen, alle Dateien der App zählen; danach wird das ganze JSON (bis 100 Gespräche) gebaut, an die
  Seite geschickt und dort durch 12 Zeichen-Funktionen geprüft. Das hält Flash-Speicher und einen Kern in einem
  festen Takt wach, auch wenn sich nichts geändert hat.
- **Am Code belegt:** ja. Die Speicherstatistik des Gedächtnisses nutzt schon `ui.ThrottledRead(15_000L)`
  (`ContinuumDashboardCollector.kt` 58-60) – für `storage()` fehlt das.
- **Nur am Gerät messbar:** die Größe (hängt an der Zahl der Dateien; mit Modellen und Gedächtnis sind es viele).
- **Vorschlag:** (a) `storage()` über `ThrottledRead(60_000L)` (die Datei ist nicht gemeinsam; ich habe sie trotzdem
  nicht angefasst, weil sie Bestand eines anderen ist – einzeilige Änderung für den Koordinator, A6). (b) In Ruhe
  den Takt von 5 auf 30 Sekunden strecken (A2). (c) Ein Zustandsbild, das sich nicht geändert hat, nicht senden.
- **Risiko:** Die Speicher-Zahl ist bis zu 60 Sekunden alt. Sonst keines.

### W5 – Sprechen: 30 Aufrufe je Sekunde in die Seite, jeder mit Einstellungs-Abfrage

- **Stelle:** `AgentActivity.kt` 346-363 (`voiceFrame`, alle 33 ms: liest über
  `JarvisCinematicSettings.experimentEnabled` die Einstellungen und ruft `command03SpeechProjection.sample`), 368
  (für jedes Ereignis ein neuer `Handler`); `ui/Command03SpeechProjection.kt` (`sample` schickt jedes Mal ein Paket,
  auch wenn sich Pegel und Mundform nicht geändert haben); `holo-deck.js`, Funktion `voice` (997-1000) setzt je Paket
  `--holo-voice` auf dem Wurzel-Element der Bühne.
- **Mechanismus:** Jedes Paket ist ein `evaluateJavascript` über die Prozessgrenze; eine geänderte CSS-Variable auf
  der Wurzel macht den Stil des ganzen Teilbaums ungültig.
- **Am Code belegt:** ja. **Nur am Gerät messbar:** die Größe.
- **Vorschlag:** Einstellung einmal je Äußerung lesen; Paket nur senden, wenn sich Pegel (auf 0,05 gerundet) oder
  Mundform geändert hat; `--holo-voice` auf dem einen Element setzen, das es nutzt; ein gemeinsamer `Handler`.
- **Risiko:** Die Lippenbewegung könnte stufiger wirken – am Bild prüfen, nicht am Test.

### W6 – Die 2D-Fläche liest den Bildtakt falsch und zeichnet deshalb immer mit 70 % Auflösung

- **Stelle:** `scene.js` 786-793.
- **Mechanismus:** `pressured = averageFrame > 24 || averageCpu > 9`. Der Regler lässt höchstens 30 Bilder/s zu, der
  Abstand ist also immer ≥ 33 ms und damit immer „unter Druck“; die Auflösung fällt in Schritten auf 0,7 und kann
  nie wieder steigen (dafür müsste der Abstand unter 18 ms liegen).
- **Am Schreibtisch gemessen:** `resolutionScale` 0,7 in allen Zuständen.
- **Bewertung:** Für die Wärme ist das günstig, für das Bild nicht: Die Stufe „hoch“ wird auf Android nie in voller
  Schärfe gezeichnet. Es ist ein Zufall, keine Entscheidung – wer den Regler ändert, ändert das mit.
- **Vorschlag:** so lassen, aber die Auflösung je Stufe ausdrücklich festlegen statt aus dem Bildabstand zu raten.
- **Risiko:** Mehr Schärfe heißt mehr Bildpunkte und mehr Wärme. Entscheidung des Besitzers.

### W7 – Dauer-Animationen der alten Dateien halten sich nicht an die Stufe

- **Stelle:** `style.css`, `workspace-motion.css` (Zeile 18: `workspace-side-signal 17.3s linear infinite`),
  `operations.css`, `presence-instruments.css`, `command-layout.css` enthalten keinen einzigen Wähler
  `data-native-effects`; `native-layer.css` 299 (`native-holo-drift`).
- **Am Schreibtisch gemessen:** In `light` (REDUCED) laufen weiter: `workspace-side-signal`, `transfer`. In BALANCED
  laufen 6 Dauerschleifen (`native-corona-breathe`, `native-holo-drift`, `aura`, `workspace-front-reflection`,
  `workspace-side-signal`, `transfer`). Der Wärme-Vertrag sagt: Dauerschleifen nur in `full`, in `rest`/`light`
  bewegt sich nichts. Die neuen Holo-Dateien halten sich daran (alle 8 Schleifen in `holo-deck.css` 563-599 stehen
  hinter `full`), die alten nicht.
- **Vorschlag:** In `native-layer.css` eine Regel, die in `light` und `rest` alle Animationen der Bühne anhält
  (dieselbe Form wie die vorhandene Pausen-Klasse), und `native-holo-drift` hinter `full` stellen.
- **Risiko:** gering; in REDUCED steht dann wirklich alles. Wirkung klein (wenige, kleine Elemente).

### W8 – Die Vorhersage der Erwärmung wird für die Stufe nicht genutzt

- **Stelle:** `ui/Command03StageSignals.kt` 57-68 nutzt nur Status und Stromsparen; `getThermalHeadroom` kommt nur in
  der Messung vor (`evaluation/HeatMeasurementAndroid.kt` 693).
- **Mechanismus:** Der Status springt erst, wenn schon gedrosselt wird. Android liefert zusätzlich eine Vorhersage
  bis 60 Sekunden voraus (Recherche R2).
- **Vorschlag:** Später: BALANCED schon ab einem Schwellwert der Vorhersage. Den Schwellwert muss eine Messung am
  Fold7 liefern; ich nenne absichtlich keine Zahl.
- **Risiko:** Geräte liefern unterschiedliche Werte oder keine (`NaN`); höchstens einmal je Sekunde abfragen.

### W9 – Kleinere Punkte

- `AgentActivity.kt` 1037-1040: Solange ein Computer-Bild läuft, wird die Bühne in `onPause` nicht pausiert
  (gewollt); `onStop` pausiert immer. Kein Befund, nur zur Kenntnis.
- `routines/OwnerRoutineScheduler.kt` 23-26: Auftrag alle 15 Minuten, dauerhaft, ohne Bedingung (kein
  „Akku nicht schwach“). Vorschlag: `setRequiresBatteryNotLow(true)`. Wirkung klein.
- `AgentActivity.kt` 2314-2323: 100-ms-Takt nur, solange ein Computer-Bild sichtbar ist – in Ordnung.
- Gesprächsschleife `AgentActivity.kt` 19346-19461: begrenzt (Stille einmal wiederholt, dann Pause) – kein Dauerläufer.

## Befundliste Fehler

### F1 – Stirbt der Zeichen-Prozess der Bühne, stirbt die ganze App (wichtigster Fehler)

- **Stelle:** `ui/ContinuumCommand03OriginalStage.kt` 471 ff.: Der `WebViewClient` überschreibt nur `onPageStarted`,
  `shouldOverrideUrlLoading`, `shouldInterceptRequest`, `onPageFinished`. `onRenderProcessGone` fehlt in der ganzen
  App (Suche über `app/src/main/java`: kein Treffer).
- **Mechanismus:** Die Web-Seite läuft in einem eigenen Prozess. Android darf ihn bei Speichernot beenden; er kann
  auch abstürzen. Ohne Behandlung gilt laut Android-Dokumentation (Recherche R4): Die App stürzt ab, wenn der
  Prozess abgestürzt ist, und wird beendet, wenn das System ihn beendet hat. Speichernot ist hier kein Randfall: Das
  lokale Modell belegt mehrere Gigabyte. Dann ist die App weg – mitten im Gespräch, mitten in der Rechnung.
- **Am Code belegt:** ja (fehlende Methode). **Nicht geprüft:** wie oft das am Fold7 wirklich geschieht.
- **Vorschlag:** Anschlussstelle A5.
- **Risiko:** Der Neuaufbau muss die Seite neu binden (neue Seitenkennung, neues Zustandsbild). Stürzt die Seite
  selbst immer wieder ab, entsteht eine Schleife – deshalb höchstens zwei Neuaufbauten je Minute, danach eine
  schlichte Meldung statt der Bühne. Am Gerät mit `chrome://crash` prüfen.

### F2 – Die Zahl „App-CPU“ misst die Bühne nicht mit

- **Stelle:** `ContinuumDashboardCollector.kt` 287-295 (`Process.getElapsedCpuTime()`).
- **Mechanismus:** Das ist nur der eigene Prozess. Die Seite und ihr Grafik-Prozess laufen getrennt. Am Schreibtisch
  entfiel fast die ganze Arbeit der Bühne auf genau diese beiden Prozesse. Wer an dieser Zahl abliest, ob die Bühne
  „leicht“ ist, liest das Falsche ab.
- **Vorschlag:** Beschriftung „App-Prozess ohne Bühne“; für Vorher/Nachher die Wärme- und Zeitmessung nehmen
  (Bildzähler, Thermik-Vorhersage, Akkutemperatur).
- **Risiko:** keines.

### F3 – W6 ist auch ein Logikfehler (Schwellen für 60 Bilder/s bei einem Takt von höchstens 30).

### Geprüft und in Ordnung

- Thermik-Zuhörer werden abgemeldet (`AgentActivity.kt` 1917, `ContinuumHologramView.kt` 192); der des lokalen
  Modells (`localmodel/LocalModelHost.kt` 92) gehört zu einem Objekt, das es je Prozess nur einmal gibt.
- Ausführer werden in `onDestroy` beendet; `chatTranscriptIo` (161-162) ist absichtlich prozessweit.
- Die 9 leeren `catch`-Blöcke stehen alle beim Freigeben von Audio-Objekten (`AndroidBargeInMonitor.kt`) bzw. bei
  „Datei gibt es schon“ – dort richtig.
- Kurze Warteschleifen (`Thread.sleep(10/20)`) sind alle zeitlich begrenzt (`chief/ChiefWorkerPool.kt` 157-164,
  `AgentActivity.kt` 17331-17335, `AndroidMayaSpeech.kt` 124-131 nur während der Wiedergabe).
- Die offene Frage aus `recherche/tts-heat-avatar.md`: Die Kamera wird in `onPause` gestoppt (`AgentActivity.kt` 1080).

### Ehrlich: was die Fehlersuche NICHT geleistet hat

`AgentActivity.kt` hat 20 395 Zeilen. Ich habe gezielt gesucht (Lebenszyklus, Takte, Zuhörer, Ausführer, WebView,
Sperren, Sensoren), nicht jede Zeile gelesen. Eine vollständige Prüfung auf Wettläufe zwischen den Ausführern und
dem UI-Faden steht aus, ebenso `recherche/voice-input.md` (nicht gelesen), die Kamera-Eingabe und der
Datei-/Dokumentenpfad.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Quellen abgerufen am 18.12.2026. Es wurden nur öffentliche Dokumentationsseiten abgerufen, ohne Daten des
Besitzers.

- **R1 Thermik-Status.** `THERMAL_STATUS_NONE` 0 „Not under throttling“, `LIGHT` 1 „Light throttling where UX is not
  impacted“, `MODERATE` 2, `SEVERE` 3 „Severe throttling where UX is largely impacted“, `CRITICAL` 4, `EMERGENCY` 5,
  `SHUTDOWN` 6; `getCurrentThermalStatus()` und `addThermalStatusListener` ab API 29.
  https://developer.android.com/reference/android/os/PowerManager
- **R2 Thermik-Vorhersage.** `getThermalHeadroom(int forecastSeconds)` ab API 30, Vorhersage 0 bis 60 Sekunden; „A
  value of 1.0 indicates that the device is (or will be) throttled at THERMAL_STATUS_SEVERE“; häufiger als etwa
  einmal je Sekunde abzufragen bringt nichts und kann `NaN` liefern; `NaN` auch, wenn das Gerät es nicht kann.
  Dieselbe Seite wie R1.
- **R3 Pause der WebView.** `WebView.onPause()`: „Does a best-effort attempt to pause any processing that can be
  paused safely, such as animations and geolocation. Note that this call does not pause JavaScript. To pause
  JavaScript globally, use pauseTimers().“ `pauseTimers()` gilt für ALLE WebViews der App.
  https://developer.android.com/reference/android/webkit/WebView – Ergänzend aus dem Chromium-Quelltext:
  `AwContents.onPause()` setzt die Seite über `updateWebContentsVisibility()` auf unsichtbar
  (https://raw.githubusercontent.com/chromium/chromium/main/android_webview/java/src/org/chromium/android_webview/AwContents.java,
  Zeilen 3295-3302 und 4199-4207). Daraus folgt: Die Zeichenschleifen über `requestAnimationFrame` ruhen nach
  `onPause()`, Zeitgeber laufen weiter. UNSICHER: welche WebView-Version auf dem Gerät des Besitzers läuft; der
  Quelltext ist der heutige Hauptzweig.
- **R4 Zeichen-Prozess.** `WebViewClient.onRenderProcessGone` (ab API 26) – Rückgabe: „true if the host application
  handled the situation that process has exited, otherwise, application will crash if render process crashed, or be
  killed if render process was killed by the system.“ Die betroffene WebView ist danach unbrauchbar und muss
  entfernt werden; Test mit `loadUrl("chrome://crash")`.
  https://developer.android.com/reference/android/webkit/WebViewClient und
  https://developer.android.com/develop/ui/views/layout/webapps/managing-webview („The renderer process for a
  WebView object can go away, either because the system stops the renderer to reclaim necessary memory or because
  the renderer process crashes.“). Dort auch: die Vorrang-Regel des Prozesses (`setRendererPriorityPolicy`) nur
  ändern, wenn man das Ende des Prozesses behandelt.
- **R5 Berührung erkennen.** `Activity.onUserInteraction()`: „Called whenever a key, touch, or trackball event is
  dispatched to the activity“; es wird für das Aufsetzen des Fingers gerufen, für Bewegen und Loslassen nicht
  zwingend – also ein Aufruf je Geste, billig.
  https://developer.android.com/reference/android/app/Activity
- **R6 Lage-Sensor im Browser.** Die Norm legt keine Rate fest („implementation-defined“), verlangt aber Ereignisse
  nur bei sichtbarer Seite und empfiehlt eine Schwelle von höchstens 1 Grad
  (https://w3c.github.io/deviceorientation/). Chromium fragt mit 60 Hz ab (`kDefaultPumpFrequencyHz = 60`,
  https://raw.githubusercontent.com/chromium/chromium/main/third_party/blink/renderer/modules/device_orientation/device_sensor_event_pump.h)
  und schickt ein Ereignis, sobald sich ein Winkel um 0,1 Grad geändert hat (`kOrientationThreshold = 0.1`,
  …/device_orientation/device_orientation_event_pump.cc). UNSICHER: mit welcher Rate Android die Sensoren dahinter
  wirklich betreibt und was das an Strom kostet – nur am Gerät messbar.
- **R7 Wunsch-Bildrate.** `WindowManager.LayoutParams.preferredRefreshRate`: ab API 34 darf jede Rate gewünscht
  werden, das System wählt die beste passende.
  https://developer.android.com/reference/android/view/WindowManager.LayoutParams – Daraus: In Ruhe könnte das
  Fenster eine niedrigere Rate wünschen. UNSICHER, ob das Fold7 dadurch spart (das Display regelt bei stehendem
  Bild schon selbst) – nur am Gerät messbar; nicht vorgeschlagen.

Nicht aus Erstquellen belegt und deshalb nicht behauptet: Zahlen zum Stromverbrauch von `backdrop-filter`, von
WebGL auf dem Grafikchip des Fold7 oder von einzelnen Sensoren.

## Entwurf

**Leitgedanke:** Wärme entsteht hier nicht durch eine einzelne teure Stelle, sondern dadurch, dass die Bühne nie
aufhört. Die Stufe (FULL/BALANCED/REDUCED) antwortet auf „wie warm ist das Gerät“. Es fehlt die zweite Frage: „Sieht
gerade jemand hin, und geschieht etwas?“ Darauf antwortet die Ruhestufe. Beide zusammen bestimmen den Bildtakt:
der kleinere Wert gilt.

**Ruhestufen** (reine Logik, `at.heinz.deviceai.heat.StageRestPolicy`):

| Stufe | wann | Bildtakt FULL / BALANCED / REDUCED | Schleifen |
|---|---|---|---|
| `awake` | Arbeit, Sprache, Computer-Bild, oder das letzte Ereignis ist jünger als die Ruhezeit | 30 / 20 / 10 (genau die Werte der Seite) | laufen |
| `calm` | länger nichts geschehen; oder die KI wartet auf den Besitzer (hört zu, Rückfrage) | 12 / 10 / 6 | laufen |
| `still` | lange nichts geschehen und niemand wartet | 2 / 2 / 1 | angehalten |

Zeiten ab Werk (Schreibtisch-Werte, nicht am Gerät gemessen, vom Besitzer zu entscheiden): AUTO/FULL 20 s und 120
s; BALANCED 12 s und 60 s; REDUCED 6 s und 30 s; Profil „Volle Leistung“ 60 s und 300 s; Profil „Sparsam“ 8 s und 30
s. Ein wärmeres Gerät ruht also früher.

**Regeln:** Arbeit ruht nie. Wer auf den Besitzer wartet, wird ruhig, steht aber nie still. Das Ende einer langen
Arbeit ist selbst ein Ereignis (eine Antwort nach zwei Minuten Rechnen schickt die Bühne nicht im selben Moment
schlafen). Unsinnige Zeiten (Zukunft, Überlauf) halten die Bühne wach und legen sie nie still. Die Logik hat keinen
eigenen Takt: Sie nennt, wann sich frühestens etwas ändert (`recheckInMs`), und die App stellt genau einen
Zeitgeber.

**Wiederverwendet:** die vorhandene Stufe (`Command03StageSignals.quality`), der vorhandene Bildtakt-Regler der
Seite, die vorhandene Pausen-Regel in `native-layer.css`, das vorhandene gebündelte Zustandsbild
(`scheduleCommand03HtmlState`), die vorhandene Wärme- und Zeitmessung als Prüfwerkzeug. Kein zweiter Planer, kein
neuer Dienst, kein neuer Takt.

**Neu:** nur das Paket `at.heinz.deviceai.heat` (eine Datei) und das Prüfwerkzeug `tools/stage-heat-probe/`.

**Reihenfolge des Einbaus (Vorschlag an den Koordinator):** F1/A5 zuerst (Absturz), dann A1-A3 (Ruhestufen), A4
(schlafender Regler), A6 (Speicherzählung), dann W5 und W7. Nach jedem Schritt eine Messung am Gerät mit der
Wärme- und Zeitmessung: je 10 Minuten Leerlauf vorher/nachher, gleiche Raumtemperatur, nicht am Ladegerät.

**Vollversion / Kundenversion:** Die Ruhestufen gehören in beide. Nur für die Vollversion des Besitzers: das
Profil „Volle Leistung“ mit langen Ruhezeiten und, falls gewünscht, ein Schalter „Bühne ruht nie“ (auf eigene
Verantwortung, das Gerät wird wärmer).

**Für die anderen Gebiete:** Alles, was dauerhaft läuft (Körper-Clips des Avatars, Karte der Navigation,
Kamera-Vorschau des Welt-Blicks, Zeichner), soll nur bei `rest.level == "awake"` laufen und in `still` nichts
zeichnen. Antwort an avatar dazu: Brett 050.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-waerme-20261218`, Commit `e6f7650b`, Entwurf https://github.com/Ullmann27/device-ai/pull/893,
Arbeitsverzeichnis `/home/user/wt/waerme`. Nur neue Dateien, nirgends eingehängt, keine bestehende Datei geändert.

- `app/src/main/java/at/heinz/deviceai/heat/StageRestPolicy.kt` (198 Zeilen) – reine Logik ohne Android:
  `StageRestPolicy.decide(signals, nowMs, lastEventMs, tier, timing)` liefert `Decision(level, frameCap, pauseLoops,
  recheckInMs, reason, quietMs)` und mit `wire()` das Feld für das Zustandsbild (`level`, `frameCap`, `pauseLoops`,
  `quietSeconds`). `Timing.of` weist Zeiten außerhalb 2 s … 24 h und falsche Reihenfolge ab (liefert `null`, korrigiert
  nichts still). `StageRestTracker` merkt sich für eine Activity das letzte Ereignis (`ownerActed`, `stageChanged`,
  beide sagen, ob die Bühne gerade ruhte und also sofort ein Zustandsbild braucht).
- `app/src/test/java/at/heinz/deviceai/heat/StageRestPolicyTest.kt` (24 Tests): Grenzen genau auf die
  Millisekunde; die Wach-Takte müssen wörtlich zu `frameLimits` in `native-bridge.js` passen (der Test liest die
  Datei); jede Ruhestufe zeichnet weniger als die davor und nie null; unbekannte Stufe wird nie niedriger geraten
  (auch 100 000 Zeichen, NUL); Arbeit ruht nie; Warten wird nie still; Überlauf und Zukunft; 11 664 Kombinationen
  bleiben in ihren Grenzen; 200 000 Entscheidungen ohne wachsenden Zustand.
- `tools/stage-heat-probe/stage-idle-probe.mjs` – Schreibtisch-Messung der echten Seite im Browser (Bilder,
  Weckrufe, Haupt-Faden, Prozessorzeit je Prozess, laufende Dauer-Animationen, Sensor-Zuhörer) und derselbe Leerlauf
  mit den vorgeschlagenen Änderungen NUR IM SPEICHER (die Datei auf der Platte wird nie geschrieben; findet es die
  zu ersetzende Zeile nicht genau einmal, bricht es ab).

**Was er noch nicht kann:** Sichtbar ändert sich nichts – der Baustein ist nicht eingehängt. Die Zeiten sind
Schreibtisch-Werte. Das Aufwachen bei Berührung der Web-Seite selbst (ohne Umweg über Android) ist Teil der
Anschlussstelle A3, nicht des Bausteins.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

**Einheitentests:**
`/home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/waerme /home/user/wt/waerme/meine-tests.txt 'at.heinz.deviceai.heat.StageRestPolicyTest'`

- Lauf 1 (18.12.2026, 11:06-11:09 UTC): `ERGEBNIS tests=24 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- Gegenprobe mit 6 absichtlichen Fehlern in `StageRestPolicy.kt` (Ruhetakt gleich Wachtakt; Warten darf stillstehen;
  Überlauf ungesichert; falsche Reihenfolge der Zeiten erlaubt; Aufwachen wird nicht gemeldet; Ende der Arbeit zählt
  nicht als Ereignis): `ERGEBNIS tests=24 failures=11 errors=0 skipped=0`, `gradle rc=1` – jeder der sechs Fehler
  lässt mindestens einen Test scheitern. Danach zurückgestellt und per Prüfsumme (sha256 `9c0122ab…`) verglichen.
- Abschlusslauf (18.12.2026, gegen 11:36 UTC, auf dem zurückgestellten Stand):
  `ERGEBNIS tests=24 failures=0 errors=0 skipped=0`, `gradle rc=0`.

**Schreibtisch-Messung der Bühne** (kein Gerät, Software-Zeichnung, Maschine zugleich von anderen Bauten belastet –
die Zahlen sind Verhältnisse, keine Gerätewerte):
`STAGE_PROBE_PLAYWRIGHT=/opt/node-tools/node_modules/playwright STAGE_PROBE_ASSETS=/home/user/device-ai/app/src/main/assets/continuum-command03 STAGE_PROBE_VIEWPORT=320x568 STAGE_PROBE_SCALE=1 /opt/node22/bin/node tools/stage-heat-probe/stage-idle-probe.mjs`
→ letzte Zeile `STAGE_PROBE_DONE passes=3`, drei Läufe (einer mit 412x915 bei Faktor 2, zwei mit 320x568 bei Faktor
1), je Zustand 6 Sekunden. Auszug (Spannen über die Läufe):

| Zustand | Takt | Weckrufe/s | Haupt-Faden ms/s | Grafik-Prozess ms/s | Dauer-Animationen | Sensor-Zuhörer |
|---|---|---|---|---|---|---|
| Leerlauf FULL, Raum offen (Seite wie sie ist) | 30 | wie Bilder (Maschine schafft 4-16) | 700-780 | 1140-1610 | 18 | 1 |
| Leerlauf BALANCED | 20 | wie Bilder | 680-770 | 1030-1290 | 6 | 0 |
| Leerlauf REDUCED (`light`) | 10 | 45-47 bei 10 Bildern | 480-850 | 440-680 | 2 | 0 |
| Denkt am Gerät (`rest`) | 5 | 47-54 bei 5 Bildern | 270-910 | 410-650 | 3 | 0 |
| Vorschlag `still` | 2 | 52-58 bei 2 Bildern | 100-175 | 117-238 | 0 | 1 |
| Vorschlag `still` + schlafender Regler | 2 | 3,7 | 113-143 | 97-191 | 0 | 1 |
| Denkt am Gerät + schlafender Regler | 5 | 10 | 378 | 432 | 3 | 0 |

Der Sensor-Zuhörer bleibt im Vorschlag bei 1, weil die Probe `holo-deck.js` nicht ändert; A3 nimmt ihn weg.

**Nicht geprüft:** nichts auf einem Gerät – keine Temperatur, kein Akku, kein Grafikchip, keine echte Bildrate am
Fold7. Kein Bild wurde angesehen (ob „calm“ mit 12 Bildern je Sekunde ruckelig wirkt, ob „still“ gut aussieht). Der
Schritt 30 → 12 Bilder ist am Schreibtisch nicht messbar gewesen. Die Anschlussstellen sind nicht eingebaut und
deshalb als Ganzes nicht gelaufen; A1/A2 (Kotlin-Seite) sind nur gegen den gelesenen Code geschrieben, nicht
übersetzt. Die App als Ganzes wurde nicht gebaut oder gestartet.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Zeilen: Stand `474bcb28` im Arbeitsverzeichnis des Koordinators. Ich ändere keine dieser Dateien.

### A1 – `AgentActivity.kt`, bei 2301 (neben `command03MainStage`): Felder

```kotlin
private val stageRest = at.heinz.deviceai.heat.StageRestTracker()
private val stageRestRecheck = Runnable { scheduleCommand03HtmlState() }
```

und als neue Methode der Activity (es gibt heute keine):

```kotlin
override fun onUserInteraction() {
    super.onUserInteraction()
    // One call per gesture (Android calls it for the touch-down). True only when the stage was resting.
    if (stageRest.ownerActed(android.os.SystemClock.elapsedRealtime())) scheduleCommand03HtmlState()
}
```

Grund: Die App muss wissen, wann der Besitzer zuletzt etwas getan hat. In `onPause` (bei 1102) zusätzlich
`mainHandler.removeCallbacks(stageRestRecheck)`.

### A2 – `AgentActivity.kt`, `syncCommand03HtmlState()`: Qualität einmal lesen (2618) und vor `stage.present(data)` (2667)

```kotlin
val quality = command03Quality()            // statt .put("quality", command03Quality())
// … .put("quality", quality) …
val rest = stageRest.decide(
    at.heinz.deviceai.heat.StageRestPolicy.Signals(
        working = busy || voiceSpeaking || voiceUtteranceId != null || computerFeedbackActive(),
        attentive = voiceListening || continuousConversation.active),
    android.os.SystemClock.elapsedRealtime(),
    at.heinz.deviceai.heat.StageRestPolicy.Tier.of(quality),
    at.heinz.deviceai.heat.StageRestPolicy.Profile.of(
        getSharedPreferences("continuum-command03", MODE_PRIVATE).getString("performance_profile", null)))
data.put("rest", rest.wire())
mainHandler.removeCallbacks(stageRestRecheck)
rest.recheckInMs?.let { mainHandler.postDelayed(stageRestRecheck, it) }
```

Dazu `stageRest.stageChanged(SystemClock.elapsedRealtime())` dort, wo ohne Zutun des Besitzers etwas Neues auf die
Bühne kommt (neue Antwort, Ansage einer Meldung, neuer Holo-Hinweis), und im `dashboardRefresh` (638-646) den Abstand
`if (stageRest.level == StageRestPolicy.Level.AWAKE) 5_000L else 30_000L`. Grund: Ruhestufe ins Zustandsbild; ein
einziger Zeitgeber statt eines Takts. Offen für den Koordinator: ob `WAITING_FOR_APPROVAL` als `attentive` gelten
soll (ich meine ja – die Zeile oben deckt es über `continuousConversation.active` nicht ab).

### A3 – `native-bridge.js`, `renderPresence` (496) und `native-layer.css`; `holo-deck.js`, `syncTilt` (940)

```js
// replaces: const frames=local?localComputeFrames[tier]:frameLimits[tier][busy?1:0];
const rest=state.rest!==null&&typeof state.rest==='object'?state.rest:null;
const cap=rest!==null&&Number.isSafeInteger(rest.frameCap)&&rest.frameCap>=1&&rest.frameCap<=30?rest.frameCap:null;
const unrested=local?localComputeFrames[tier]:frameLimits[tier][busy?1:0];
const frames=cap===null?unrested:Math.min(unrested,cap);
document.body.classList.toggle('native-rest-still',rest!==null&&rest.pauseLoops===true);
if(rest!==null&&(rest.level==='awake'||rest.level==='calm'||rest.level==='still'))document.body.dataset.nativeRest=rest.level;
else delete document.body.dataset.nativeRest;
```

```css
body[data-design="command03"].native-rest-still *,
body[data-design="command03"].native-rest-still *::before,
body[data-design="command03"].native-rest-still *::after{animation-play-state:paused!important;}
```

In `holo-deck.js` `syncTilt`: die Bedingung `wanted` um `document.body.dataset.nativeRest!=='calm' &&
document.body.dataset.nativeRest!=='still'` ergänzen und `syncTilt()` nach jedem Zustandsbild rufen. Grund: Der
kleinere Takt gilt; in `still` stehen die Schleifen; der Sensor läuft nur, wenn jemand hinsieht. Genau dieser Text
(ohne den Sensor-Teil) ist in der Schreibtisch-Messung gelaufen. Fehlt `rest` oder ist es unlesbar, bleibt alles wie
heute.

### A4 – `native-bridge.js`, `pump` (letzte Zeile, bei 71) und `set`: schlafender Regler

```js
// replaces: if(waiting.size && !armed) {armed = true;request(pump);}
if(waiting.size && !armed) {
  armed = true;
  const wait = timed && limit!==null ? 1000/limit-2-(time-last) : 0;
  if(wait>34) sleeping = setTimeout(() => {sleeping = 0;request(pump);}, wait-17); else request(pump);
}
```

mit `let sleeping = 0;` neben `armed` und in `set(value)`: steigt der Takt, während der Regler schläft, sofort wecken
(`if(sleeping && value!==null && (limit===null || value>limit)) {clearTimeout(sleeping);sleeping = 0;request(pump);}`
vor `limit = value;`). Grund: Befund W2. In der Schreibtisch-Messung lief die Fassung ohne das sofortige Wecken; das
Wecken ist nötig, damit die Bühne aus `still` (Schlaf bis 480 ms) ohne spürbare Pause aufwacht – nicht gemessen.

### A5 – `ui/ContinuumCommand03OriginalStage.kt`, im `WebViewClient` (ab 471): Ende des Zeichen-Prozesses behandeln

```kotlin
override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
    // Returning true keeps the app alive; the view is unusable from here on and must be replaced.
    onRendererGone(detail.didCrash())
    return true
}
```

wobei `onRendererGone` die WebView aus der Ansicht nimmt, `destroy()` ruft und die Bühne neu aufbaut (neue WebView,
neue Seitenkennung, danach `scheduleCommand03HtmlState()`), höchstens zweimal je Minute; danach statt der Bühne
eine schlichte Meldung mit Knopf „Bühne neu laden“. Grund: Befund F1. Den Neuaufbau kann nur bauen, wer die Bühne
besitzt – deshalb hier kein fertiger Code dafür.

### A6 – `ContinuumDashboardCollector.kt` (nicht gemeinsam, aber Bestand): 225

`storage()` über `at.heinz.deviceai.ui.ThrottledRead(60_000L) { … }` lesen, so wie `memoryStats` bei 58-60. Grund:
Befund W4.

### A7 – `native-layer.css`: Dauerschleifen in `light` und `rest` anhalten, `native-holo-drift` (299) hinter `full`

Grund: Befund W7.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

Keine neue Berechtigung, keine neue Bibliothek, kein Modell, keine Schrift, kein Netz, keine Kosten. Der Baustein
nutzt nur Kotlin und `org.json` (beides schon in der App). Das Prüfwerkzeug nutzt das auf der Baumaschine vorhandene
Playwright mit Chromium (Apache-2.0 bzw. BSD). Playwright und Chromium werden weder in die App eingebaut noch ins
Repository aufgenommen; im Zweig liegt nur das Skript, das sie aufruft. Gemeldet auf dem Brett: Eintrag 049 (neues
Paket); das Skript und sein Ordner stehen im Abschluss-Eintrag.

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer:**

1. **Darf die Bühne im Leerlauf zur Ruhe kommen?** Vorschlag: nach 20 Sekunden ohne Eingabe ruhiger (12 statt 30
   Bilder je Sekunde), nach 2 Minuten steht sie still (Standbild), bis du sie berührst, sprichst oder etwas
   geschieht. Das ist der größte Hebel gegen die Wärme. Die Zeiten sind Vorschläge – welche willst du?
2. **Neige-Effekt:** Darf der Tiefen-Effekt beim Neigen des Geräts in der Ruhe ausgehen (der Lage-Sensor läuft
   sonst dauernd)?
3. **Schärfe der Bühne:** Sie zeichnet heute – ungewollt – immer mit 70 % Auflösung. So lassen (kühler) oder schärfer
   (wärmer)?
4. **Messung:** Für jede dieser Änderungen brauche ich von dir eine Vorher/Nachher-Messung mit „Wärme- und
   Zeitmessung“ am Fold7 (je 10 Minuten Leerlauf, nicht am Ladegerät). Ohne sie bleibt jede Zahl eine Schätzung.
5. **Vollversion:** Willst du dort einen Schalter „Bühne ruht nie“?

**An den Koordinator:** Reihenfolge des Einbaus (siehe Entwurf); A2: gilt `WAITING_FOR_APPROVAL` als „wartet auf den
Besitzer“; A5: wer baut den Neuaufbau der Bühne; darf `tools/stage-heat-probe/` im Zweig bleiben.

**An avatar:** beantwortet in Brett 050 (Körper geht nach fester Zeit, nie zwei Figuren-Zeichner zugleich).

**An navigation, weltblick, zeichner (über Koordinator):** Karte, Kamera-Vorschau und Zeichner bitte an
`rest.level` binden – in `still` nichts zeichnen, in `calm` höchstens mit `rest.frameCap`.

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-waerme-20261218` (Basis `e4ce6e93`, der Stand von
`claude/continuum-apk-integration-20261218` auf GitHub), Entwurfs-PR: https://github.com/Ullmann27/device-ai/pull/903 (Kopf `4630caf8`).

### Gebaut (was jetzt in der App wirklich angeschlossen ist)

- **F1 / A5 – die Bühne überlebt das Ende ihres Zeichen-Prozesses.** `onRenderProcessGone` in
  `ContinuumCommand03OriginalStage.kt` gibt `true` zurück. Die App stürzt nicht mehr mit ab, wenn der Renderer der
  Bühne abstürzt oder Android ihn neben dem lokalen Modell aus Speichermangel beendet. Die Seite liefert danach nichts
  mehr aus und bestätigt nichts mehr. `AgentActivity.onCommand03RendererGone` entfernt die tote Ansicht und baut die
  Bühne neu auf, aber nur im Vordergrund: Im Hintergrund wartet der Neuaufbau bis `onResume`. Höchstens zwei
  Neuaufbauten je gleitender Minute sind erlaubt (`heat/StageRendererRecovery.kt`). Beim dritten Ende bleibt die Bühne
  aus. Die native Ansicht kommt dann zurück, mit dem Hinweis „Die Bühne ist abgestürzt (bzw. wurde vom System
  beendet), mehrmals innerhalb einer Minute, und bleibt deshalb aus. Die App läuft weiter.“ und dem Knopf „Bühne neu
  laden“. Auch ein neu aufgebautes Layout (Fold-Umbruch) hält die Bühne aus, bis der Besitzer den Knopf drückt.
  Jedes Ende steht in der Werkzeug-Aktivität („BÜHNE · Zeichen-Prozess abgestürzt“ oder „BÜHNE · vom System beendet
  (Speicher)“).
- **A1/A2 – die Ruhestufe steht im Schnappschuss.** `syncCommand03HtmlState` fragt `StageRestTracker.decide`. Daraus
  wird `data.put("rest", rest.wire())`, und zwar vor den Gebietsdatensätzen, damit kein Gebiet den Schlüssel
  überschreiben kann. Es gibt einen einzigen Zeitgeber (`stageRestRecheck`), der zur nächsten Stufe einen Schnappschuss
  schickt; `onPause` nimmt ihn weg.
  - **Nie in Ruhe:** Arbeit (`busy`, offene Eingabe, Computer-Rückmeldung), Sprechen und Sprechauftrag, ein
    sichtbares Live-Computerbild und eine laufende Navigation (`ownerAreaStage["navigation"].active`).
  - **Nur ruhiger, nie still:** offenes Mikrofon, Dauergespräch, `WAITING_FOR_APPROVAL` und eine offene
    Computer-Freigabe.
  - **Gilt als Handlung des Besitzers:** `onUserInteraction` (Touch und Tasten), Tippen auf der Seite (Entwürfe)
    und die Rückkehr in die App.
  - **Gilt als neu auf der Bühne:** eine neue Zeile (`addBubble`) sowie Datensätze und Anzeigen der Gebiete.
  - **Aufwachen:** Schnappschuss sofort, Dashboard nach 1 s wieder.
- **A3 – die Seite liest die Ruhestufe.** `native-bridge.js` liest `state.rest`; unlesbare Datensätze gelten als
  fehlend. Die Stufe senkt den Bildtakt nur (`min(Takt der Stufe, frameCap)`) und hebt ihn nie. In `still` setzt die
  Seite die Klasse `native-rest-still`, die alle Animationen anhält. Berührung (`pointerdown`) und Taste (`keydown`)
  wecken die Seite sofort selbst, ohne auf Android zu warten. Beim lokalen Rechnen wird der Takt nie über 5 gehoben.
  `holo-deck.js` horcht auf den Lage-Sensor (Neige-Effekt) nur in `awake`.
- **A4 – der Bildregler schläft.** Bei großem Abstand weckt `pump` die Seite nicht mehr bei jedem Bildschirmtakt. Ein
  einziger Timer schläft bis kurz vor dem nächsten Bild. Ein höherer Takt (Aufwachen) beendet den Schlaf sofort.
  Rückrufe, die während `pump` ein neues Bild anfordern, umgehen den Schlaf nicht mehr: Dieser Fehler steckte auch
  im ersten Entwurf und verdoppelte die Weckrufe.
- **A6 – Speicherzählung gedrosselt.** `ContinuumDashboardCollector` zählt die Dateien der App höchstens einmal je
  Minute (`ThrottledRead(60_000L)`); ein Fehler bleibt gemeldet. Ruht die Bühne, fragt das Dashboard alle 30 s statt
  alle 5 s.
- **A7 – Dauerschleifen nur in full.** `native-holo-field::before/::after` läuft nur noch in `full`. In `light` und
  `rest` stehen die Seitenlichter (`.workspace-sidewall>span`) und die Live-Linie still. Bewusst geblieben ist der
  Atem-Puls der Korona beim lokalen Denken (Code67, eine Schleife).
- **W6 – Taktlesung in scene.js: NICHT gebaut.** `scene.js` ist per Hash gesperrt
  (`COMMAND03-HTML-VISUAL-PARITY-LOCK.json`); `check-visual-source.mjs` würde scheitern. Von außen gibt es keinen
  Setzer für die Auflösung. Der Zweizeilen-Vorschlag (Schwelle in scene.js 786–793 am geregelten Takt statt fest bei
  24/18 ms) braucht die Entscheidung des Besitzers (Frage 3, schärfer = wärmer) und eine Erneuerung der Sperre durch
  den Koordinator.

### Getestet

- **Gradle:** `bauen.sh` mit StageRestPolicyTest (24), StageRendererRecoveryTest (7), StageHeatWiringTest (4),
  OwnerAreaLanesTest (6) und ContinuumCockpitPresentationTest (5):
  `ERGEBNIS tests=46 failures=0 errors=0 skipped=0`, `gradle rc=0`; mit Command03HoloTopicsTest dazu
  `ERGEBNIS tests=55 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- **Gegenprobe Kotlin:** Gleichzeitig eingebaut wurden vier Fehler: `onRenderProcessGone` gibt `false` zurück,
  `MAX_REBUILDS = 3`, die `rest`-Zeile fehlt im Schnappschuss, die Speicherzählung ist auf 5 s gedrosselt. Ergebnis:
  `ERGEBNIS tests=46 failures=8`, `gradle rc=1` (F1, W1, W4 und fünf Recovery-Tests schlagen an). Danach
  wiederhergestellt.
- **Seitenverhalten (jsdom):** `native-bridge-behavior.test.mjs` 112/112, darunter der neue Test zur Ruhestufe und der
  an A4 angepasste Test des Bildzählers. Gegenprobe mit je einem Fehler: Aufwachen in `set()` entfernt,
  `pointerdown` entfernt, Regler schläft nie, `rest` ignoriert. Jeder Fehler lässt einen der beiden Tests scheitern.
- `check-visual-source.mjs`: `COMMAND03_ORIGINAL_SOURCE_LOCK_PASS assets=35 bytes=15864219`.
- **Bild (Chromium, Playwright, 412x915 und 900x780):**
  - Wach, calm, still, Berührung, Zuhören, Sprechen, lokales Denken, REDUCED, wieder still, Antwort nach der Ruhe:
    keine Seitenfehler.
  - Im Stillstand steht ein sauberes Standbild: 0 laufende und 26 angehaltene Animationen, nichts verschwindet oder
    springt.
  - Eine Berührung weckt sofort (Takt 30, Stufe awake). Zuhören läuft mit 19 Schleifen, Sprechen mit 17, eine
    Antwort nach der Ruhe mit 18. Arbeit und Sprache leben also.
- **Wärme-Probe vorher/nachher** (`stage-idle-probe.mjs`, `STAGE_PROBE_MODE=as-is`, 320x568, Maßstab 1, zwei Runden
  abwechselnd):
  - **Vorher:** Assets von `e4ce6e93`. **Nachher:** Assets dieses Zweigs.
  - **Messbedingungen:** gemeinsame Baumaschine mit 4 Kernen, Last 1,5–3, Software-Zeichnung.

  | Zustand | Messgröße | vorher | nachher |
  |---|---|---|---|
  | Leerlauf, Stufe still | Bilder/s | 16,5–18,4 | 2 |
  | | Weckrufe/s | 16,5–18,4 | 4 |
  | | Hauptfaden ms/s | 752–764 | 72–77 |
  | | Renderer ms/s | 435–459 | 47–52 |
  | | GPU ms/s | 1550–1620 | 95–97 |
  | | Dauerschleifen | 18 | 0 |
  | | Sensor | an | aus |
  | Leerlauf, Stufe calm | Bilder/s | 14,8–17,7 | 12 |
  | | Hauptfaden ms/s | 753–765 | 544 |
  | | GPU ms/s | 1597–1632 | 1347–1362 |
  | | Sensor | an | aus |
  | Denkt am Gerät | Weckrufe/s | 54 | 10 |
  | | Hauptfaden ms/s | 246–286 | 200–205 |
  | | Renderer ms/s | 141–150 | 92–95 |
  | | Schleifen | 3 | 1 |
  | REDUCED | Weckrufe/s | 48–50 | 20 |
  | | Stilberechnungen/s | 48–50 | 0 |
  | | Schleifen | 2 | 0 |
  | | Renderer ms/s | 122–146 | 92–95 |
  | BALANCED | Weckrufe/s | 19–28 | 14–16 |
  | | Schleifen | 6 | 5 |
  | Wach, Sprechen, Cloud | | gleich, im Rahmen der Streuung (Absicht) | |

  Die Probe beweist, was die Seite vom Gerät verlangt. Sie misst nicht die Wärme, die Grafik oder den Akku des Fold7.

### Nicht geprüft

- Am echten Gerät (Fold7) ist nichts geprüft: weder Wärme noch Akku noch das echte Ende eines Renderers. Ein Ende des
  Zeichen-Prozesses lässt sich hier nicht auslösen.
- Kein Robolectric- oder Instrumententest für `onCommand03RendererGone`, `onUserInteraction` und den Hinweis. Für sie
  gibt es nur die Quellprüfung (StageHeatWiringTest) und die reine Logik.
- `holo-deck.checks.mjs` scheitert auf der überlasteten Baumaschine (Last 8–10 bei 4 Kernen) an der Zeitgrenze
  „Hinweis bis zum gezeichneten Bild“. Der Basisstand `e4ce6e93` scheitert dort genauso (Median 272 ms bei einer
  Grenze von 34 ms). Ein Lauf bei ruhiger Maschine steht aus.
- `responsive-layout.test.mjs` lief nach den Änderungen nicht erneut (Ausgangsstand 1/1 grün).
- Keine APK gebaut (gehört dem Koordinator).

### Zusammenführen mit dem lokalen Integrationsstand

Mit dem lokalen Integrationsstand `fabc20fe` (Navigation – Bild) gibt es drei Konfliktstellen. An allen dreien
bleiben beide Seiten:

1. Konstruktor von `ContinuumCommand03OriginalStage`: `onRendererGone` als letzten Parameter nach `mapTiles` und
   `cameraAllowed` anhängen.
2. `attachCommand03MainStage`: `mapTiles = …, cameraAllowed = {…}, onRendererGone = ::onCommand03RendererGone`.
3. `OwnerAreaAdapter.panel`: Die Navigationszeilen bleiben, die letzte Zeile lautet
   `if (command03Holo.panel(display)) { stageRestChanged(); scheduleCommand03HtmlState() }`.

`holo-deck.js` lässt sich ohne Konflikt zusammenführen.

### Offene Entscheidungen

- **Besitzer:**
  - Ruhezeiten: eingebaut sind die Werkszeiten der Seite oben (AUTO/FULL 20 s → calm, 120 s → still).
  - Neige-Effekt in der Ruhe: so gebaut, er ist nur in `awake` an.
  - Schärfe der Bühne und W6.
  - Schalter „Bühne ruht nie“ in der Vollversion.
  - Vorher-nachher-Messung am Fold7.
- **Koordinator:**
  - Gilt `WAITING_FOR_APPROVAL` als „aufmerksam“? So ist es gebaut.
  - Erneuerung der Sperre, falls W6 kommen soll.
  - Navigation, Weltblick und Zeichner: Karte, Kamera und Zeichner bitte an `rest.level` binden. Eine laufende
    Navigation hält die Bühne schon wach.

### Gegenpruefung

Prüfer `pruefung-waerme`, 18.12.2026. Geprüft wurde Kopf `4630caf8`, danach nachgebessert bis `9e6a40c7` (auf
GitHub im selben Zweig, PR #903).

- **Urteil:** angeschlossen. Der Weg Lebenszyklus → `StageRestTracker` → `syncCommand03HtmlState` → Seite ist im
  Quelltext durchgehend verbunden. Am Gerät ist nichts geprüft, W6 ist bewusst nicht gebaut.
- **Bestätigt (selbst nachgemessen):**
  - Gradle über `bauen.sh` auf `4630caf8`: `ERGEBNIS tests=55 failures=0 errors=0 skipped=0`, `gradle rc=0`.
  - jsdom 112/112.
  - `check-visual-source.mjs`: PASS.
  - Genau drei Konfliktstellen mit `fabc20fe` (`git merge-tree`), auch nach der Nachbesserung.
  - Der Gerätepfad:
    - `rest` steht vor den Gebietsdatensätzen.
    - `onPause` nimmt den einzigen Zeitgeber weg.
    - Entwürfe aus der Seite gelten als Handlung.
    - `restOf` verwirft unlesbare Datensätze.
    - Der Sensor läuft nur in `awake`.
  - F1:
    - Rückgabe `true`.
    - Die tote Ansicht wird entfernt und zerstört.
    - Der Neuaufbau geschieht nur im Vordergrund.
    - Höchstens zwei Neuaufbauten je gleitender Minute.
  - Regeln:
    - Keine Änderung an ToolRegistry oder DeviceToolPolicy.
    - Kein Netz, keine Berechtigung, kein `setInterval`, kein `filter`/`backdrop-filter`.
    - Nichts Fertiges gelöscht: Alle 22 entfernten Zeilen sind ersetzt, nicht gestrichen.
- **Widerlegt bzw. unvollständig:** `responsive-layout.test.mjs` war nicht nur „nicht erneut gelaufen“, sondern auf
  dem Kopf rot.
- **Mängel:**
  1. **Mittel, behoben (`f3ad2fc2`):** `responsive-layout.test.mjs` scheiterte an Zeile 272. Der Test erwartete noch
     die Schleifen, die A7 nach dem Wärme-Vertrag anhält:
     - `native-holo-drift` in BALANCED und in `rest` (beschäftigt ohne Cloud-Gehirn);
     - Seitenlicht und Live-Linie im ruhenden Bild von Code70.

     Basis `e4ce6e93`: 165 Prüfungen grün. Nach Anpassung der Erwartungen: 165 Prüfungen, 0 Fehler. Das CSS von A7
     blieb unverändert.
  2. **Gering, behoben (`9e6a40c7`):** Der Dashboard-Takt fiel auch bei offenem Dialog auf 30 s. Berührungen in einem
     Dialog erreichen `onUserInteraction` nicht, die Bot-Liste liest ihren Laufzustand aber aus diesem Takt. Jetzt
     gilt 30 s nur, wenn die Bühne ruht und die Aktivität den Fensterfokus hat. Gesichert ist das in
     `StageHeatWiringTest`; die Gegenprobe ohne die Bedingung schlägt an.
  3. **Gering, offen:** `OwnerAreaAdapter.stage()` zählt jeden Aufruf als neu, auch einen unveränderten Datensatz.
     Heute ruft noch kein Gebiet `stage()`. Gebiete sollen nur bei einer Änderung rufen, sonst hält ein Gebiet die
     Bühne dauernd wach.
  4. **Gering, offen (nicht prüfbar ohne Gerät):** Nach dem dritten Ende des Renderers bleibt der Hinweis oben
     stehen, ohne „Schließen“. Die native Ansicht wird zwar sichtbar, aber nicht wieder vordergrund-aktiv: Hologramm
     und Startansicht bleiben ohne Bewegung, die untere Leiste bleibt aus. Für den seltenen Notfall reicht das; ob es
     gut bedienbar ist, zeigt nur das Fold7.
  5. **Gering, offen (Entscheidung):** In BALANCED laufen weiter fünf Dauerschleifen: `aura`, Korona,
     Frontspiegelung, Seitenlicht, Live-Linie. A7 galt nur für `light`/`rest`; der Wärme-Vertrag („Dauerschleifen nur
     in full“) ist in BALANCED noch nicht erfüllt.
  6. **Gering (Doku):** `ticks` der Bildprobe und `displayTicks` der Wärme-Messung zählen seit A4 die Weckrufe des
     Reglers, nicht die Bildschirmtakte.
- **Eigenes Bild** (Chromium, 412x915, Software-Zeichnung, Holo-Raum offen):

  | Zustand | Takt | laufende Schleifen | Sensor |
  |---|---|---|---|
  | `awake` | 30 | 12 | an |
  | `calm` | 12 | 12 | aus |
  | `still` | 2 | 0 (18 angehalten) | aus |
  | lokales Denken | 5 | 1 (nur Korona-Puls) | aus |
  | BALANCED | 20 | 5 | aus |
  | REDUCED | 10 | 0 | aus |

  - Im Stillstand steht das Bild sauber, nichts fehlt oder springt.
  - Eine Berührung weckt die Seite selbst (`awake`, Takt 30). Den Sensor schaltet erst Androids nächster
    Schnappschuss wieder an.
  - Eine Antwort nach der Ruhe wird wach gezeigt.
  - Keine Seitenfehler.
  - Bilder: `/tmp/claude-0/s/940099583528/scratchpad/pruef-waerme/bild-head/`.
- **Tests nach der Nachbesserung (`9e6a40c7`):**
  - Gradle: `bauen.sh` mit `at.heinz.deviceai.heat.*`, `OwnerAreaLanesTest`, `ContinuumCockpitPresentationTest`
    und `Command03HoloTopicsTest`: `ERGEBNIS tests=55 failures=0 errors=0 skipped=0`, `gradle rc=0`.
  - jsdom 112/112.
  - `check-visual-source.mjs` PASS.
  - `responsive-layout.test.mjs`: 165 Prüfungen, 0 Fehler.
  - `holo-deck.checks.mjs`: Die Regeln der Bewegung bestehen. Die Zeitgrenzen bestehen auf dieser Maschine nicht
    (Last 5,6–7,2 bei 4 Kernen):

    | Lauf | Last | Median | p90 | schlimmster |
    |---|---|---|---|---|
    | Kopf | 5,6 | im Rahmen | im Rahmen | 295 ms (Grenze 250) |
    | Basis `e4ce6e93` | 7,0 | 26 ms | 313 ms (Grenze 67) | 618 ms |
    | Kopf | 7,2 | 141 ms (Grenze 34) | 463 ms | 707 ms |

    Die Streuung kommt von der Last. Der schlafende Regler (A4) greift in diesem Test nicht: Er läuft beim Sprechen
    mit Takt 30, und der Regler schläft erst bei einer Wartezeit über 34 ms, also unter etwa 27 Bildern je Sekunde.
    Ein Lauf auf ruhiger Maschine steht aus.
- **Nicht geprüft:** Fold7 (Wärme, Akku, echtes Renderer-Ende); kein Robolectric-Test für
  `onCommand03RendererGone`; keine APK.
