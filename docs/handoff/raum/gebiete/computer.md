# Gebiet: Computer der KI und Desktop-Fassung

## Auftrag des Besitzers

- „vielleicht schaffst du das, einen virtuellen Computer zu bauen“, Linux als Betriebssystem, „die 1000-fache
  Maschinierung und Arbeiten von kleinen Rechenleistungen“ – „Überleg dir was, experimentier, bau selbst“. Er
  will ohne eigenen PC und ohne mehr Arbeitsspeicher auskommen.
- Vorbild: Man sitzt davor, redet, und sieht zu, wie die KI den Computer bedient. Wenn JustizOnline bedient wird,
  muss man zuschauen können. Bedienung schneller und flüssiger – „nicht 10 Sekunden warten“ vor einem Klick.
- „immer 2 Versionen bauen, einmal App-Version und einmal für den Desktop“ – die Desktop-Fassung kann er selbst
  derzeit nicht testen.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/desktop-computer.md` und `recherche/gegenpruefung-2.md` (Berichtigungen gehen vor).

- Vorbild geprüft (Koordinator, 18.12.2026): OpenAI „Skydive in ChatGPT for Mac“, angekündigt 14.12.2026 – die
  KI sieht den Bildschirm, klickt und tippt, zwei Arten „zeigen“ und „machen“, flache Markierungen über dem
  Bildschirm (keine Hologramme), nur macOS. Quellen: https://openai.com/index/meet-skydive/ ,
  https://help.openai.com/en/articles/20001745-using-skydive-on-your-mac . Mitzunehmen: sichtbare Markierung
  dessen, was gleich geklickt wird; zeigen statt machen; ein Halt-Knopf, der sofort wirkt.
- Linux direkt auf dem Fold7 scheidet aus (die nötige Technik fehlt auf Snapdragon-Geräten von Samsung; Termux
  ohne Root ist langsam und heizt). Der Weg der Recherche: ein Linux-Desktop als Container in der Cloud, den die
  KI bedient und den der Besitzer in der App sieht; das Handy ist Zuschauer und Freigeber. Kosten laut Recherche
  rund 6–9 € im Monat oder Startguthaben – nichts buchen, kein Konto anlegen: Kostenliste für den Besitzer.
- Viele kleine Rechner ergeben keinen schnellen Rechner (jedes Wort läuft durch jeden Knoten). Das wird dem
  Besitzer ehrlich gesagt. Die Projektregeln verlangen außerdem, vorhandene Teile zu nutzen (`ComputeFabric`,
  `BoundedAgentOrchestrator`, `ToolGate`, der M8-Arbeiter) – kein zweiter Planer.
- Im Bestand zu lesen: `AndroidLiveComputer`, der Dienst zur Bildschirm-Beobachtung, die Termux- und
  Shizuku-Anbindung, die Web-Werkzeuge. Dort liegt auch die Antwort, warum ein Klick heute lange dauert – mit
  Datei und Zeile belegen, nichts schätzen.
- Anmeldungen macht immer der Besitzer selbst im sichtbaren Browser; die KI verarbeitet keine Zugangsdaten. Jede
  Handlung mit Wirkung nach außen läuft über `ToolGate`.
- Desktop-Fassung laut Recherche: dieselbe Bühne (HTML) in einer schlanken Hülle (Tauri 2) oder im Browser, mit
  einer schmalen Brücke zum Gastgeber. Die vorhandenen Dateien unter `assets/continuum-command03/` sind gesperrt
  (nur lesen, nicht kopieren-und-ändern); Grafikstufe WebGPU nur mit getestetem Rückweg auf WebGL 2.

## Vorschlag für den ersten Baustein

1. Reine Logik mit Tests in `computer/desk/`: Schritt-Modell (ansehen, klicken, tippen, rollen, Taste, warten,
   Ausschnitt festhalten), Ablauf „ansehen → Schritt vorschlagen → Freigabe-Regel → ausführen → prüfen“,
   schnelle Spur (mehrere ungefährliche Schritte ohne neue Rückfrage bündeln, klare Liste was ungefährlich ist),
   Sitzungs-Protokoll als Text für die Bühne und als geordnete Erfassung (Seitentext, Bildausschnitte) für das
   Gebiet akte. Ein Anbieter-Vertrag für „Bildschirm des Handys“ und „entfernter Linux-Desktop“ – ohne Netz-Code.
2. Unter `desktop/` (neu, außerhalb der App): ein Gastgeber im Browser, der die unveränderte Bühne aus dem
   Assets-Ordner lädt und über eine nachgebildete Brücke mit Zuständen füttert, samt Bildprüfung bei 1920×1080.
   Die Hülle (Tauri) nur, wenn die Werkzeuge hier vorhanden sind – sonst als Entwurf mit Kosten und Schritten.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Stand `e4ce6e93` (Sammelzweig `claude/continuum-apk-integration-20261218`), Pfade ab
`app/src/main/java/at/heinz/deviceai/`:

- **Freigabe einmal je Auftrag:** `AgentActivity.kt` `showComputerApproval` Z. 8018 (Dialog „Computer-Auftrag
  freigeben“ Z. 8037), danach `startComputerSession` Z. 8050.
- **Sitzung:** `OwnerComputerSessionController.kt`. Die wichtigsten Stellen:
  - `begin` Z. 51, `start` Z. 106
  - Erlaubnis aus der Besitzer-Entscheidung Z. 123 (`OwnerComputerTaskGrant.fromOwnerDecision`)
  - `stop` Z. 279
  - ein geprüftes Ergebnis bleibt 8 s stehen (`RESULT_RETENTION_MILLIS` Z. 298)
- **Je Schritt keine neue Frage:** `cognitive/OwnerComputerTaskGrant.kt` `authorize` Z. 34 und `authorizeClick` Z. 77
  prüfen nur: sichtbar, aktiv, kein Passwortfeld, nichts Sende-Artiges (über `SendActionGuard`).
- **Schritte:** `cognitive/OwnerComputerWorkflow.kt` (suchen, tippen, Text, rollen; jede Eingabe geprüft, gemeldet als
  `CockpitWorkEvent`), `cognitive/VerifiedNodeClick.kt`, `cognitive/LiveComputerActions.kt`.
- **Bild:**
  - `AndroidLiveComputer.kt` nimmt alle 350 ms ein Bild auf (Z. 330).
  - `ui/Command03ComputerProjection.kt` kodiert als JPEG ≤ 640 px (Z. 18), mit ≥ 200 ms Abstand (Z. 20).
  - Die Bühne holt im 100-ms-Takt ab (`AgentActivity.kt` Z. 2322).
- **Sicherheitsriegel:** `cognitive/LiveComputerDispatchGuard.kt` lässt eine Eingabe nur zu, wenn die Seite ein frisches
  Bild als sichtbar bestätigt hat. Die Prüfung macht `assets/continuum-command03/native-bridge.js` `visibleFrame`
  (Z. 1242–1258, u. a. `elementFromPoint`). Ist das Bild nicht sichtbar, meldet die Seite `frame-hidden` (Z. 1100)
  und `AgentActivity.kt` Z. 2959 stoppt den Auftrag.

**Warum ein Klick heute lange dauert – oder gar nicht kommt** (Belege, Stand `e4ce6e93`):

1. **Der Holo-Raum verdeckt das Live-Bild.**
   - Der Raum ist standardmäßig offen (`AgentActivity.kt` Z. 2494), die HTML-Bühne ist Standard (Z. 2712).
   - `holo-deck.css` Z. 16 legt `.presence` mit `position:fixed; inset:0; z-index:80` über die ganze Seite.
   - Die Sichtprüfung (`native-bridge.js` Z. 1255–1257) findet das Bild deshalb nicht oben: `frame-hidden`, der
     Auftrag wird gestoppt (`AgentActivity.kt` Z. 2959–2960).
   - Mit der echten Bühne im Browser nachgestellt: kein bestätigtes Bild, also kein Klick.
2. Die erste Beobachtung wartet bis zu 5 s in 40-ms-Schritten auf das bestätigte Bild
   (`OwnerComputerSessionController.kt` Z. 147–158).
3. Ein neues Live-Bild fliegt 950 ms ein (`native-bridge.js` Z. 1333). Die Bestätigung wartet das Ende ab (Z. 1281).
   Vor dem ersten Klick vergeht also mindestens rund 1 s.
4. Takte: 350 ms Aufnahme, 100 ms Bühne, ≥ 200 ms Bildabstand (siehe oben).

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Aus `recherche/desktop-computer.md` (Abruf 18.12.2026). `recherche/gegenpruefung-2.md` berichtigt dazu nichts.

- **Linux auf dem Fold7 scheidet aus.**
  - Das Android-Linux-Terminal braucht nicht geschützte VMs; der Snapdragon 8 Elite kann nur geschützte
    (https://www.androidauthority.com/galaxy-z-flip-7-linux-terminal-3578675/ , 17.07.2025).
  - Fold 8 ist weiterhin ohne Terminal
    (https://www.androidauthority.com/samsung-linux-terminal-galaxy-z8-foldables-3688560/ , 22.07.2026).
  - Termux + proot läuft ohne Root, aber jeder Systemaufruf geht über ptrace, und es gibt kein systemd und kein Docker
    (https://raw.githubusercontent.com/termux/proot-distro/master/README.md).
- **Kostenliste.** Nichts gebucht, kein Konto angelegt.

| Stufe | Angebot | Größe | Preis | Quelle | Sicherheit |
|---|---|---|---|---|---|
| 0 Startguthaben | Daytona | 2 vCPU / 4 GiB | 200 $ Guthaben ohne Karte; 0,0504 $/vCPU-h + 0,0162 $/GiB-h ≈ 0,17 $/h, reicht ≈ 1.200 h | https://www.daytona.io/pricing | hoch |
| 0 Startguthaben | E2B Hobby | Desktop-Vorlage 8 vCPU / 8 GiB ≈ 0,53 $/h (2/4 ≈ 0,17 $/h) | 100 $ einmalig, Sitzung höchstens 1 h | https://e2b.dev/pricing | hoch |
| 1 Dauerbetrieb | Hetzner CX23 / CX33 | 2 vCPU / 4 GB bzw. 4 vCPU / 8 GB | 5,99 € bzw. 8,99 € im Monat zzgl. USt | https://www.hetzner.com/cloud/cost-optimized/ | mittel (Seite zeigte „currently unavailable“) |
| 1 Dauerbetrieb | Oracle Always Free | 2 OCPU / 12 GB Arm | 0 €; Leerlauf wird zurückgeholt, Kapazität oft knapp, nur Arm | https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm | hoch |
| 2 GPU je Sekunde | Modal | T4 / H100 | ≈ 0,54 $/h bzw. ≈ 4,29 $/h, nur solange es läuft | https://modal.com/pricing | hoch |
| 2 GPU je Sekunde | Daytona | RTX 4090 (verdrängbar) | ab 0,57 $/h | https://www.daytona.io/pricing | hoch |

- **Lizenzen laut Recherche:** E2B Desktop Apache-2.0 (LICENSE geöffnet), noVNC MPL-2.0, Guacamole Apache-2.0.

## Entwurf

**Computer in der Cloud.** Nur ein Plan, nichts gebucht:

1. **Ein Container-Abbild:** Ubuntu, Xfce, Chromium, VNC-Webstream und eine kleine Steuer-Schnittstelle. Die KI bedient es
   über Bildschirmfoto, Maus und Tastatur. Das Handy ist Zuschauer und Freigeber, nicht der Rechner.
2. **Stufen:**
   - Stufe 0: das Abbild auf Startguthaben erproben (Daytona oder E2B), 0 €.
   - Stufe 1: dasselbe Abbild dauerhaft auf Hetzner CX23/CX33 (≈ 6–9 € im Monat zzgl. USt) oder auf Oracle Always Free
     (0 €, mit den Vorbehalten oben).
   - Stufe 2: GPU nur je Auftrag.
3. **In der App ändert sich an der Anzeige nichts:** Dasselbe Computer-Fenster der Bühne (`DeskPanel`, Art `computer`)
   zeigt App „Linux-Desktop“, Zustand, Vorschau aus dem Stream und den Marker an der Klickstelle. Schritt-Modell und
   Freigabe-Regel (`DeskSteps.kt`) gelten unverändert. Ein Fern-Anbieter liefert nur Bild und nimmt Schritte entgegen.
4. **Sicherheit:**
   - VNC nie offen ins Netz; nur über den beglaubigten Stream-Link des Anbieters oder einen privaten Tunnel.
   - Anmeldungen macht der Besitzer selbst im sichtbaren Browser.
   - Keine Schlüssel und keine persönlichen Daten in der VM.
5. **Ehrlich:** Viele kleine Rechner ergeben keinen schnellen Rechner. Stufe 0 ist nicht dauerhaft: das Guthaben gibt es
   nur einmal, und E2B-Sitzungen enden nach 1 h.
6. **Was der Besitzer tun müsste:** bei einem Anbieter selbst ein Konto anlegen und den Schlüssel selbst hinterlegen. Erst
   dann kann der Netz-Anbieter gebaut werden, mit eigener Frage „Soll ich den Linux-Computer starten?“ und den Kosten
   vorab.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Siehe „Anschluss Welle 3“: Dateien unter `computer/desk/`, was angeschlossen ist und was nicht.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Siehe „Anschluss Welle 3“.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Siehe „Anschluss Welle 3“, Abschnitt „Geteilte Dateien“.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- Keine neue Berechtigung, keine neue Bibliothek, keine Kosten ausgelöst.
- Die Vorschau nutzt Bordmittel: `BitmapFactory`, `java.util.Base64`, `java.util.zip.CRC32`.
- Der Cloud-Computer ist nur geplant (Kostenliste oben).

## Rückfragen und offene Entscheidungen des Besitzers

Siehe „Anschluss Welle 3 – offene Entscheidungen“.

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-computer-20261218` (Basis `e4ce6e93`), Stand `82430557`. Entwurf:
https://github.com/Ullmann27/device-ai/pull/905

**Gebaut**

- **Das Computer-Fenster der Bühne bekommt echte Daten** (Holo-Art `computer`), solange der vorhandene Computer-Weg
  arbeitet:
  - App-Name aus der Freigabe
  - Zustand FREIGABE → LIVE / PAUSIERT / HALT; nach dem Ja im Freigabe-Dialog „Freigegeben, startet“
  - eine verkleinerte JPEG-Vorschau: höchstens 1 je Sekunde, nur bei geändertem Bild, 360 px, Qualität 60
  - die Stelle der nächsten Eingabe als Marker (Art „machen“; „als Nächstes“, danach „Tippen“, „Text eintragen“ oder
    „Rollen“)

  Am Ende kommt `panel(null)`: ein Ergebnis bleibt 6 s stehen, ein geprüftes Ende mit der 8-s-Spanne des Controllers,
  ein Halt 2,5 s. Dateien: `computer/desk/DeskPanel.kt` (Vertrag), `DeskWatch.kt` (Zustand, rein),
  `DeskStageFeed.kt` (Android, Hauptfaden).
- **Stopp:** „Stopp“, „Stop“, „Halt“ (auch mit Satzzeichen), der Stopp-Knopf und jeder andere Abbruchweg zeigen sofort
  HALT mit dem letzten Bild. Das Fenster geht nach 2,5 s. Ein schon beendeter Auftrag verschwindet bei Stopp sofort,
  statt „Gestoppt“ zu behaupten.
- **Nächstes Ziel:** `OwnerComputerWorkflow` meldet vor jeder Eingabe `FOCUS` mit der Mitte des einen sichtbaren
  Ziel-Elements. Das ist nur Darstellung; Prüfung und Ausführung bleiben unverändert. Der vorhandene Avatar-Blick nutzt
  es mit.
- **Bühne:** Ist der Holo-Raum offen (Standard), liegt das Live-Bild jetzt im Rahmen des Computer-Fensters statt
  verdeckt unter dem Raum.
  - Die Sichtprüfung bleibt unverändert streng.
  - Das erste Bild wartet nur auf den kurzen Auftritt des Fensters, nicht mehr auf den 950-ms-Flug.
  - Neue Daten ändern das Fenster an Ort und Stelle, ohne Neuaufbau und ohne neuen Auftritt.
  - Damit ist die größte Ursache der Wartezeit behoben: Das verdeckte Bild hatte zum Stopp vor dem ersten Klick geführt.
- **Schritt-Modell und schnelle Spur** (`computer/desk/DeskSteps.kt`):
  - Schritte: ansehen, klicken, tippen, rollen, Taste, warten, Ausschnitt.
  - Ungefährlich: ansehen, Ausschnitt, rollen ohne Risikowort, warten bis 10 s, Taste zurück/Tab/Escape.
  - Eine Frage braucht: alles mit Risikowort, Sende-Artiges, Geheimes, Eingabe-Taste, Löschen.
  - Die Spur bündelt bis zu 8 ungefährliche Schritte ohne neue Frage.

  **Nicht angeschlossen, und das mit Absicht:** Der vorhandene Weg fragt nur einmal je Auftrag (`AgentActivity.kt`
  Z. 8018/8037) und prüft danach jeden Schritt ohne Frage (`OwnerComputerTaskGrant.kt` Z. 34/77). Es gibt keine Frage
  je Schritt, deren Wartezeit die Spur einsparen könnte.
- Keine Registry-Zeile: Es gibt keine eigene Spur; das Fenster zeigt nur, was der vorhandene Weg tut.

**Geteilte Dateien**

- `AgentActivity.kt`, jede Änderung eine einzelne Zeile oder ein kleiner Block:
  - Z. 2313: Projektions-Pakete
  - Z. 2317–2324: Feld `computerDesk`
  - Z. 8044/8048: Freigabe-Dialog
  - Z. 8074: `setPanels`
  - Z. 8086: Antwort
  - Z. 7954: Freigabe ohne geöffnete App
  - Z. 8347: Stoppwort „Halt“
  - Z. 17191: Abbruch
  - Z. 18863: Gesprächswechsel
  - Z. 1164: `onDestroy`
- `cognitive/OwnerComputerWorkflow.kt` Z. 175/198/224: `FOCUS` vor der Eingabe.
- `ui/Command03HoloDeck.kt` Z. 552: `clearPanel(kind)`.
- `assets/continuum-command03/holo-deck.js`: Computer-Fenster mit Bildrahmen, Aktualisierung an Ort und Stelle,
  `computerHost`, `settling`.
- `holo-deck.css`: eine Regel für das Bild im Rahmen.
- `native-bridge.js`: Bild in den Rahmen legen, Bestätigung ohne den Flug.

Der Wärme-Vertrag gilt weiter: kein filter, keine neue Bewegung, kein setInterval.

**Getestet**

- Befehl: `bauen.sh /home/user/wt/a-computer /home/user/wt/a-computer/meine-tests.txt` mit 15 Testklassen. Das sind die
  4 neuen (`DeskStepsTest`, `DeskPanelTest`, `DeskWatchTest`, `DeskFocusTest`), `OwnerAreaLanesTest` und 10 vorhandene
  Klassen des Computer-Wegs (`OwnerComputerWorkflowTest`, `ComputerWorkObservationExperimentTest`,
  `CockpitWorkEventTest`, `OwnerComputerTaskGrantTest`, `LiveComputerActionsTest`, `ComputerPanelPresentationTest`,
  `Command03HoloDeckTest`, `Command03ComputerProjectionTest`, `Command03ComputerWorkProjectionTest`,
  `ComputerWorkAttentionTest`).
  Ergebnis wörtlich: `ERGEBNIS tests=168 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- Bild: `COMMAND03_PLAYWRIGHT_MODULE=/opt/node-tools/node_modules/playwright node
  tools/command03-native-qa/computer-desk.checks.mjs`, echte Bühne, erfundene Beispiel-App, Fold innen 834×1112 und
  Außendisplay 412×915. Geprüft:
  - Bilder im Computer-Fenster werden bestätigt.
  - Eine Aktualisierung ändert das Fenster an Ort und Stelle, und die Bilder werden weiter bestätigt.
  - Der Marker liegt höchstens 2 px neben der Stelle.
  - Ist das Fenster weg, wird das nächste Bild als verdeckt gemeldet.
  - Bei geschlossenem Raum gilt der alte Monitor.

  Ergebnis: `COMMAND03_COMPUTER_DESK_PASS {"fold":{"firstAckMs":186,"presented":7},"cover":{"firstAckMs":253,
  "presented":6},"closedRoomPanel":{"firstAnswer":"frame-presented","firstAckMs":1158,"presented":4,"fed":4}}`.
  Bilder selbst angesehen: FREIGABE-Raster mit blauem Zustand; LIVE mit Bild in richtigem Seitenverhältnis und gelbem
  Ring auf dem Suchfeld; HALT mit rotem Zustand und dem letzten Bild.
- Zeit bis zur Bildbestätigung, gemessen im Browser auf der Baumaschine, nicht am Gerät: im Raum-Fenster 186–253 ms; im
  alten Platz bei geschlossenem Raum 1.158 ms (mit dem 950-ms-Flug).
- `check-visual-source.mjs`: `COMMAND03_ORIGINAL_SOURCE_LOCK_PASS assets=35 …`; `native-bridge-behavior.test.mjs`:
  111/111.

**Nicht geprüft**

- Nichts am Fold7: echte MediaProjection, echte WebView-Zeiten, Wärme, Außendisplay am Gerät.
- `holo-deck.checks.mjs` ist nicht gelaufen (braucht die Topics-Wiedergabe).
- Bringt eine Antwort während eines Auftrags ihre eigene Großanzeige, Szene oder einen Film, ist das Computer-Fenster
  verdeckt; die vorhandene Sichtprüfung stoppt dann den Auftrag. Das ist sicher, wurde aber nicht verbessert.
- Wechselt die Effekt-Stufe während eines Auftrags und spielt der Auftritt erneut, kann die Sichtprüfung stoppen. Das
  habe ich nicht nachgestellt.
- Das Computer-Fenster ersetzt eine stehende Navigationstafel; diese kommt danach nicht von selbst zurück.
- Unter starker Last der Baumaschine (andere Gradle-Läufe) können Bilder ihre 1,5-s-Frist überschreiten; die Prüfung
  meldet das dann ehrlich als Fehler.

**Offene Entscheidungen**

- Vorrang: Soll das Computer-Fenster während eines Auftrags vor Großanzeige, Szene oder Film einer Antwort stehen?
  Sonst stoppt die Sichtprüfung den Auftrag.
- Cloud-Computer: welche Stufe (0 Daytona/E2B, 1 Hetzner/Oracle) und ob überhaupt. Konto und Schlüssel legt nur der
  Besitzer an. Für den Netz-Anbieter wäre dann ein eigener ToolRegistry-Eintrag mit Freigabe nötig; ich schlage ihn erst
  vor, wenn das entschieden ist.
- Brett 040 („viele kleine Rechner“): Der gemessene Versuch Durchsatz gegen Wartezeit ist in diesem Anschluss nicht
  enthalten und bleibt offen.
- Für das Wärme-Gebiet: Das Signal „Computer-Bild arbeitet“ ist `computerDesk.working` (bzw.
  `computerController?.active`).

### Gegenprüfung

Unabhängige Gegenprüfung durch einen Prüf-Agenten am 18.12.2026:

- geprüft ab `82430557`
- nachgebessert bis `672eeb54`: 3 Commits, gepusht ohne Force
- `git merge-tree` mit der APK-Integration `134a47a5`: konfliktfrei

**Urteil: teilweise angeschlossen.**

- Das Computer-Fenster hängt echt am vorhandenen Computer-Weg und läuft am Hauptfaden: Freigabe-Dialog →
  `OwnerComputerSessionController` → `OwnerComputerWorkflow` → Projektion → `DeskStageFeed` → `command03Holo.panel` →
  Seite. Die Vorschau wird im vorhandenen Hintergrund-Arbeiter verkleinert.
- Schritt-Modell und schnelle Spur sind mit Absicht nicht angeschlossen. Das stimmt: Es gibt eine Freigabe je Auftrag,
  also keine Wartezeit zu sparen.
- Der Cloud-Computer ist nur Plan.
- Am Gerät ist nichts geprüft.

**Bestätigt**

- Tests am Stand des Erbauers selbst laufen lassen: `ERGEBNIS tests=168 failures=0 errors=0 skipped=0`,
  `gradle rc=0`.
- `computer-desk.checks.mjs` selbst laufen lassen: `COMMAND03_COMPUTER_DESK_PASS {"fold":{"firstAckMs":440,
  "presented":6},"cover":{"firstAckMs":412,"presented":5},"closedRoomPanel":{"firstAnswer":"frame-presented",
  "firstAckMs":1308,"presented":2,"fed":2}}`.
  - Die Zeiten liegen über denen des Erbauers, weil andere Gradle-Läufe die Maschine belasteten; die Logik hält.
  - Bilder angesehen: FREIGABE-Raster; LIVE im richtigen Seitenverhältnis mit dem Ring auf dem Suchfeld.
- `check-visual-source.mjs`: `COMMAND03_ORIGINAL_SOURCE_LOCK_PASS assets=35 …`.
- `native-bridge-behavior.test.mjs`: 111/111 (jsdom über `COMMAND03_DOM_MODULE`).
- Wärme-Vertrag im Asset-Diff eingehalten: kein filter, keine neue Bewegung, kein setInterval.
- Die Ursache des Stopps vor dem ersten Klick stimmt: Das Bild lag unter dem Raum, die Seite meldete frame-hidden,
  darauf folgte `computerController.stop()`. Der Rahmen im Computer-Fenster behebt sie.
- Absturzwege:
  - Projektion und `setPanels` laufen am Hauptfaden.
  - Die Verkleinerung fängt mit `runCatching` auch OOM ab; `RejectedExecutionException` ist abgefangen.
  - `close()` steht in `onDestroy`.
  - Kein ortsabhängiges Format; `java.util.Base64` gibt es ab minSdk 26.
- `FOCUS` ist nur Darstellung: Die Grenzen sind normiert, und der Reducer nimmt es nur ohne offenen Schritt.
- Keine ToolRegistry-Änderung, keine Registry-Zeile, keine Berechtigung, kein Netz.
- Das Stoppwort „Halt“ greift nur bei laufendem Auftrag (`computerController.active`) und nur als ganzer Satz.
  „Halt mal, was heißt das?“ bleibt eine Frage.

**Mängel und Nachbesserung** (jeder neue Test lief am alten Stand rot)

1. MITTEL, behoben in `3b542488` (`computer/desk/DeskSteps.kt`): `DeskSafety` hielt diese Schritte für ungefährlich:
   - Beschriftungen wie „Jetzt senden“, „E-Mail senden“, „Antrag übermitteln“, „Bestellung abschließen“, „Jetzt
     buchen“, „Vertrag kündigen“, „Dateien hochladen“ und „Beitrag teilen“
   - bloße Dialog-Antworten wie „OK“, „Ja“ und „Fortfahren“
   - getippten Text mit Zeilenumbruch

   Der Grund: `SendActionGuard` kennt nur die ganze Beschriftung oder ihr erstes Wort. Die Wörter stehen jetzt als ganze
   Wörter in `RISKY_WORDS`, ein Umbruch fragt. „Buchungen anzeigen“, „Kaufberatung“ und „Japan“ bleiben ungefährlich.
   Am alten Stand rot: „Jetzt senden“.
2. MITTEL, behoben in `e769ac30` (`ui/Command03HoloDeck.kt`, `snapshot`): Stand aus einer früheren Frage noch ein
   Hologramm (`beginTurn` behält die Szene), blieb der Raum während des Auftrags im Modus „scene“. Die Folge: Das Fenster
   wurde nie gezeichnet, das erste Bild galt als verdeckt, und der Auftrag stoppte vor der ersten Eingabe ohne Wort.
   - Im Browser nachgestellt (eigener Aufbau, nicht eingecheckt): vorher `{"first":"frame-hidden","mode":"scene"}`,
     nachher `{"first":"frame-presented","mode":"big","inWindow":true}`. Ist das Fenster weg, steht das Hologramm
     wieder.
   - Jetzt nimmt das Fenster den Großschirm nur einem Hologramm aus einer früheren Runde ab. Hologramm, Schritte und
     Anzeigen der laufenden Antwort bleiben davor.
   - Am alten Stand rot: `scene` statt `big`.
3. MITTEL, behoben in `672eeb54` (`ui/Command03HoloDeck.kt`, `panel` und `clearPanel`): Fenster und Navigationstafel
   teilten sich einen Platz. Die Navigations-Spur der Integration (`OwnerNavigationLane.offerPanel`/`clearPanel`) bietet
   ihre Tafel bei jeder Änderung der Führung neu an und räumt mit `panel(null)` ab. Beides hätte das Fenster eines
   laufenden Auftrags ersetzt oder entfernt: Der Auftrag hätte ohne Wort gestoppt, und die Tafel kam danach nicht
   zurück.
   - Jetzt hat das Fenster einen eigenen Platz. Es steht vor der Tafel; die Tafel lebt dahinter weiter und steht danach
     wieder. `panel(null)` einer Spur nimmt nur deren eigene Anzeige weg.
   - Die Erwartung im Test `clearingTheComputerWindowLeavesAnotherAreasInstrument` ist angepasst: Die Tafel steht danach
     wieder.
   - Am alten Stand rot: `navigation` statt `computer`.

Nachher lief der Befehl wie oben mit 17 Klassen: die 15 des Erbauers sowie `Command03HoloSceneTest` und
`Command03HoloTopicsTest`, weil `Command03HoloDeck.kt` geändert ist. Ergebnis: `ERGEBNIS tests=192 failures=0
errors=0 skipped=0`, `gradle rc=0`. Die Bühnen-Dateien habe ich nicht geändert.

**Gering, offen**

- Die Vorschau (etwa 20–40 KB Base64) geht bei jeder HTML-Zustandsmeldung mit (Takt 150 ms). Bei LIVE verdeckt das
  Live-Bild sie aber. Vorschlag für weniger Wärme:
  - bei LIVE nur `aspect` senden
  - das Bild nur bei FREIGABE, PAUSIERT und HALT senden
  - auf der Seite den Rahmen nach `aspect` setzen, auch ohne Bild
- Bis die erste Vorschau da ist, füllt das Live-Bild das Fenster verzerrt (`object-fit: fill`; der Rahmen richtet sich
  nur nach einer Vorschau mit Seitenverhältnis). Im eigenen Bild gesehen: Hochformat 360×640, quer gezogen. Misslingt
  die Verkleinerung, bleibt es so. Vorschlag: Breite und Höhe aus dem Projektions-Paket als Seitenverhältnis nehmen.
- `settling()` wartet auf jede endliche laufende Animation im Großschirm. Eine pausierte endliche Animation hielte die
  erste Bestätigung über die 1,5-s-Frist hinaus auf; das Bild gälte als verdeckt, und der Auftrag stoppte. Heute gibt
  es keine solche Animation.
- FREIGABE hält 180 s ab dem Erscheinen des Dialogs. Zögert der Besitzer länger, geht das Fenster weg und kommt mit dem
  Ja wieder.
- Bringt die laufende Antwort ihre eigene Großanzeige, Szene oder einen Film, verdeckt das weiter das Fenster, und die
  Sichtprüfung stoppt. Das bleibt die offene Entscheidung des Erbauers.
- Ein Stopp über frame-hidden endet ohne Nachricht an den Besitzer. Das war im Computer-Weg schon vorher so.

**Nicht geprüft**

- Fold7: MediaProjection, WebView-Zeiten, Wärme.
- `holo-deck.checks.mjs`.
- Mangel 3 ist nur durch Lesen der Integration und durch Einheitstests belegt, nicht im Browser und nicht im gebauten
  Zusammenschluss.

**Für den Koordinator**

- Den Zweig erneut zusammenführen (3 Commits).
- Der Vorrang ist neu: Solange ein freigegebener Auftrag arbeitet, steht das Computer-Fenster vor der
  Navigationstafel. Die Führungsansage läuft weiter, nur die Tafel ist so lange verdeckt.
- Will der Besitzer es umgekehrt, darf beim Navigieren gar kein Auftrag starten. Den Auftrag ohne Wort zu stoppen ist
  keine Lösung.

