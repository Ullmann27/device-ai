# Gebiet: Continuum-Navigation

## Auftrag des Besitzers

- „ein eigenes Navigationssystem, ein Continuum-Navigationssystem für Autos. Mit holographischer Darstellung, mit
  Spurenvisualisierung“, genaue Spurführung, möglichst 3D-Draufsicht wie bei Tesla; es muss am Android-Auto-Display
  laufen.
- „wirklich was Extravagantes, auch angepasst auf Kia Ceed, also auf mein Display“ – Größe, Auflösung und Rechner
  des Displays klären und alles darauf abstimmen.
- „live ist mit den Satelliten“, „nach dem besten Standard, was heute möglich ist, noch einen besseren Standard“.
- Routen mit laufender Aktualisierung; „wenn ein Unfall passiert, sofort aus den Nachrichten eruieren, scannen und
  in die Route einplanen und sofort, wenn möglich, umleiten“.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/navigation.md` und `recherche/gegenpruefung-1.md` (Berichtigungen gehen vor).

- Machbar mit offenen Bausteinen (Karte MapLibre, Daten OpenStreetMap, Routen Valhalla, Führung Ferrostar, Auto
  über die Car App Library); jede Bibliothek erst nach Meldung mit Lizenz, Gradle gehört dem Koordinator.
- Display: 2018 gab es 5-Zoll-Radio (ohne Android Auto), 7-Zoll-Touchscreen und 8-Zoll-Navigation. Die Auflösung
  steht in keiner geöffneten Hersteller-Quelle. Android Auto liefert 800×480, 1280×720 oder 1920×1080, wie es das
  Autoradio anfordert – Breite, Höhe und Dichte also zur Laufzeit lesen und nie fest annehmen; sichere und
  sichtbare Fläche können sich ändern oder leer sein.
- Spurführung, Abbiegetext und Ankunftszeit gehören in die Vorlagen von Android Auto (Spurbild 500×74 dp,
  Lane/LaneDirection), nicht auf die Kartenfläche. Bewegte Grafik während der Fahrt ist auf geprüften Strecken
  untersagt (eine Ausnahme im Stand). Auf dem Handy-Bildschirm und im Stand gelten diese Auto-Regeln nicht – dort
  ist der Platz für die „extravagante“ Darstellung.
- Die App kann früh zeigen, welche Spur zu nehmen ist; in welcher Spur das Auto fährt, kann sie mit Handy-GPS
  (rund 5 m) nicht wissen. Spurdaten in Österreich: Autobahnen fast vollständig mit Spurzahl, Abbiegespuren nur
  auf etwa 30 % der Autobahn- und 4–9 % der Hauptstraßen-Abschnitte.
- „Live mit Satelliten“ heißt: Position über Satelliten-Ortung, Verkehr, Sperren. Satellitenbilder in Echtzeit
  gibt es nicht – das wird dem Besitzer so gesagt, nicht vorgetäuscht.
- Kartengrundlage wird mit dem Gebiet weltblick geteilt; die Wahl trifft dieses Gebiet und meldet sie aufs Brett.
- Installation aufs echte Autoradio nur über Play (interne Teststrecke). Kein Konto anlegen, nichts kaufen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests in `navigation/`, keine Karte, kein Netz:

1. Spurlogik: `turn:lanes`/`lanes` aus den Kartendaten lesen (auch fehlerhafte und unvollständige Angaben),
   für das nächste Manöver die erlaubten Spuren bestimmen, Lücken ehrlich als „keine Spurdaten“ ausgeben; Abbild
   auf die Formen von Android Auto als reine Tabelle.
2. Anzeige-Zuschnitt: aus Breite, Höhe, Dichte und sicherer Fläche die Maße der eigenen Kartenelemente berechnen
   (drei Auflösungen plus Sonderfälle), mit der 24-dp-Regel für Text.
3. Ereignis-Modell: Verkehrsmeldung → betroffener Routenabschnitt → Entscheidung „umleiten / beobachten /
   ignorieren“ mit Begründungstext. Dazu Recherche: amtliche und offene Quellen für Verkehrsmeldungen in
   Österreich mit Nutzungsbedingungen (keine Nachrichtenseiten automatisiert abgreifen ohne erlaubte Schnittstelle).
4. Text für die Bühne (Orte nach Breite/Länge, Schritte) – die Kugel und die Szene zeichnet die Bühne.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers


## Anschluss Welle 3

Zweig `claude/continuum-anschluss-navigation-logik-20261218` (ab e4ce6e93), Entwurf-PR https://github.com/Ullmann27/device-ai/pull/899, Stand f5f1b526.

### gebaut
- `navigation/NavWishes.kt` – Erkenner (rein, ablehnend, Spur NAVIGATION): Ziel per Sprache, nächste Tankstelle/Ladestation/Parkplatz/…, „Wie komme ich nach …?“ (Vorschau + „Soll ich dich hinführen?“), „Wie weit ist es nach …?“, Start („Wohin soll es gehen?“), Stopp; nur während der Führung: Restzeit, Alternativen, Ansage wiederholen, kürzeste/ohne Autobahn/Maut/Fähre. „Wo ist …“, „Wo bin ich?“, „Wo ist der Stau?“ bleiben beim Welt-Blick. Eine Zeile in `OwnerAreaRegistry`.
- `navigation/NavRoutes.kt`, `NavPlaces.kt` – Route über `host.confirmWeb` + `host.webRead` beim öffentlichen FOSSGIS-Valhalla (https://fossgis.de/arbeitsgruppen/osm-server/nutzungsbedingungen: Apps erlaubt, ≤1 Anfrage/s, Quellenangabe, gültiger User-Agent, Adresse nicht fest einbauen; kein Konto, kein Schlüssel, keine Kosten). Ziel über Nominatim (https://operations.osmfoundation.org/policies/nominatim/: ≤1/s, Cache, Quellenangabe, umschaltbar; wegen der LLM-Klausel einmalige Entscheidung des Besitzers per Frage). Costing auto, schnellste/kürzeste, Spurdaten, Sperrpunkte. Die öffentliche Instanz lieferte in allen Proben keine `alternates` → das andere Profil wird als Alternative geholt. „Sparsamste“ = kürzeste, das wird gesagt.
- `navigation/NavDevice.kt` – GPS über `LocationManager` (1 s, Hauptschleife), Laufzeitfreigabe über `host.requestPermissions`; Fahrstimme im Hintergrund (`BackgroundGermanVoice`, Navigations-Audio); letzte Position nur im Speicher (`NavPositionBoard`) für andere Gebiete.
- `navigation/NavGuidance.kt` – Einrasten, nächstes Manöver, Distanz, Restzeit, Abweichung (3 klare Positionen in ≥4 s oder Gegenrichtung), Parkplatz am Start, Ankunft, `RerouteGate` (20 s, 30 s nach Fehler, 6 je 10 min).
- `navigation/NavAnnouncer.kt` – Ansagen (2 km/1 km/400 m nach Tempo, nah, jetzt), Spur-Satz, ≤2 Sätze, Ankunft einmal.
- `navigation/NavPanel.kt` – `host.panel` kind `navigation` mit `map{position, bearing, accuracyMeters, route ≤400 ab Position (fein 3 km, grob Rest), alternatives ≤3×120, zoom, pitch, attribution}`, ≤1/s und nur bei Änderung, `host.panel(null)` beim Ende; Stage-Schlüssel `navigation` ({active, phase}) während der Fahrt.
- `navigation/NavTraffic.kt` – Meldung → umleiten (Sperre oder ≥5 min auf der Route voraus) / beobachten / ignorieren; Quelle immer genannt; Umfahrung mit `exclude_locations`. Keine Quelle angeschlossen (siehe unten).
- `navigation/OwnerNavigationLane.kt` – die Spur verbindet alles; ehrliche Ein-Satz-Antworten bei: Internet aus, Freigabe abgelehnt, GPS aus, kein GPS-Empfang in 45 s, Ziel nicht gefunden, kein Weg mit dem Auto (HTTP 400/442), Route zu lang, beschäftigt, Verkehrsfrage.

### getestet
`bauen.sh … 'at.heinz.deviceai.navigation.*' OwnerAreaLanesTest NormalInstallManifestTest` → `ERGEBNIS tests=78 failures=0 errors=0 skipped=0`, `gradle rc=0`. Der Spurtest fährt mit Fake-Host die ganze Strecke (Wunsch → Ortssuch-Frage → Freigabe → GPS → Route → Ansagen → Ankunft → Aufräumen) und prüft Anzeige-Takt ≤1/s.

### nicht geprueft
- Gerät: echtes GPS, Stimme, Bühnen-Anzeige, Kartenbild (zeichnet navigation-bild), Play Protect mit Standortfreigabe, Lint.
- Kein Live-Aufruf aus der App; Antwortformen an echten Valhalla-/Nominatim-Antworten vom 18.12.2026 geprüft, Testdaten erfunden.
- Gemeinsamer Transport sendet User-Agent „DeviceAI-Research/1.0“ ohne Referer (FOSSGIS/Nominatim wünschen eine App-Kennung) – nicht in meinem Gebiet geändert.

### offene Entscheidungen
- Verkehr: ASFINAG DATEX II nur nach Registrierung/Nutzungsvertrag (Besitzer müsste sich anmelden); Mobilitätsdaten Österreich Zugang je Datensatz unklar; Ö3 keine offene Schnittstelle (TMC nur über UKW-Empfänger, das Handy hat keinen nutzbaren).
- Führung im Hintergrund: ohne Standort-Vordergrunddienst nur mit Continuum am Bildschirm (auch geteilter Bildschirm). Vordergrunddienst wäre eine neue Berechtigung – Besitzer-/Koordinatorentscheidung.
- Internet-Modus FRAGEN: jede Neuberechnung öffnet den Freigabe-Dialog; im Modus IMMER läuft sie ohne Dialog.
- Eigene Server-Adressen (Einstellung vorhanden, keine Oberfläche dafür).
- holo-deck.js setzt als Vorgabe-Quelle „Ö3“, wenn `traffic.source` fehlt – die Spur setzt die Quelle immer; die Vorgabe sollte die Bühne ändern (Hinweis an navigation-bild).
- Fahrmodus automatisch einschalten, Heimadresse speichern („Bring mich nach Hause“ sagt derzeit ehrlich, dass keine gespeichert ist).
- Nicht übernommen: die unfertige Datei `LaneGuidance.kt` aus Welle 1 (nur im Arbeitsbaum /home/user/wt/navigation, nicht eingecheckt); Namen kollidieren nicht.

### Gegenpruefung

Prüfer `pruefung-navigation-logik`, 18.12.2026. Stand vorher f5f1b526, nachher **663f5ca4** (gepusht auf denselben Zweig, PR #899). Alle Behebungen nur in `navigation/` und den Navigation-Tests; keine geteilte Datei, keine ToolRegistry.

**Bericht des Erbauers – bestätigt:** 78 Tests grün auf f5f1b526 (eigener Lauf, s. u.); Registry-Zeile, Manifest FINE/COARSE, Laufzeitfreigabe über `OwnerAreaAdapter.requestPermissions`; Netz nur über confirmWeb/webRead; LocationManager auf der Hauptschleife, `done` auf dem UI-Thread, Routenschicht auf dem Arbeitsfaden; Anzeige ≤1/s nur bei Änderung, `panel(null)` beim Ende; Cache 6 h, Takt 1,1 s je Dienst; Abweichung 3 Positionen in ≥4 s; Sperre 20 s / 30 s / 6 je 10 min; Ansagen 2 km/1 km/400 m nach Tempo; JSON-Tiefe/Größe begrenzt, Zahlen Locale-fest; die offenen Entscheidungen (Hintergrund, FRAGEN-Dialog, Verkehr) sind ehrlich benannt. **Widerlegt oder eingeschränkt:** „Freigabe abgelehnt → ein Satz“ galt nur, wenn die App überhaupt antwortet (Mangel 1); „Route zu lang“ griff über 256 kB nicht (2); „an Nominatim nur der Zielname“ stimmte nicht (3); der Erkenner nahm Zeitfragen als Ziel (4); „≤2 Sätze“ kann bei einer Valhalla-Doppelanweisung („… Dann …“) plus Spur-Satz 3 werden (gering, offen).

**Mängel** – jeder zuerst mit einem neuen Test am alten Code rot belegt (`ERGEBNIS tests=71 failures=6 errors=0 skipped=0`, `gradle rc=1`, nur `navigation.*`, genau die 6 neuen Tests rot), dann behoben:
1. **hoch – Webfreigabe ohne Rückruf legte die Spur still.** Im Modus FRAGEN ruft die App `completed` nicht auf, wenn der Dialog durch einen anderen Satz oder ein bloßes „Ja“ geschlossen wird (`ResearchConsentReply` nimmt nur „Ja, mach“), die App pausiert, eine andere Webfrage ihn ersetzt oder sie beim Erlauben beschäftigt ist. Dann blieb `computing` für immer gesetzt (jeder weitere Wunsch: „Ich berechne gerade schon eine Route“, auch nach „Navigation beenden“), GPS lief mit „GPS wird gesucht“ weiter; bei der Neuberechnung blieben `RerouteGate.running` und „Route wird neu berechnet“ stehen → keine Neuberechnung mehr. Behoben in 96c3a8e8: die Spur prüft alle 2 s und bei jedem neuen Wunsch, ob die App ohne Antwort wieder frei ist, und lässt los; `finish()` setzt zurück; eine späte Antwort wird zurückgegeben; im Modus FRAGEN sagt sie vorher „… Tippe auf „Einmal erlauben“ oder sag „Ja, mach“.“ Tests `aWebQuestionClosedWithoutAnswerLetsTheLaneGo`, `stoppingWhileTheWebQuestionIsOpenFreesTheLane`, `aRecalculationWhoseQuestionIsLostIsTriedAgain`.
2. **mittel – zu große Routenantwort brach ab.** Über 256 kB wirft der Leser „Research response is too large.“; das war kein TOO_LONG, und der Abruf stand außerhalb des Wiederholungsblocks – lange Routen mit Alternativen brachen ab, statt ohne Alternativen/Texte nochmals zu fragen, gesprochen wurde der englische Transporttext. Behoben in 0036beb7 (Transporttexte gehen ins Arbeitsprotokoll). Test `aTooLargeRouteAnswerFallsBackToTheShortForm`.
3. **mittel – Datenschutz/Ehrlichkeit.** An Nominatim ging ein Kasten um den genauen Standort (4 Nachkommastellen ≈ 10 m), die Frage sagte „gesendet wird nur der Zielname“, die Webfreigabe ebenso. Behoben in 1f3a2f6e: Kastenmitte gerundet (0,1° benannte Suche, 0,01° Suche nach „nächster …“); beide Texte nennen jetzt: genauer Standort und Ziel → FOSSGIS-Valhalla, Zielname und gerundeter Bereich → Nominatim. Test `onlyARoughAreaOfThePositionGoesToThePlaceSearch`.
4. **mittel – Fragen als Befehl.** „Wie lange ist es noch bis Mitternacht / zum Geburtstag von Anna / zur Prüfung / 18 Uhr / Dezember?“, „Wie komme ich ins Internet?“, „Bring mich zum Lächeln/Einschlafen“, „Wie weit ist es bis zum Mond?“ wurden als Ziel gelesen (Ortssuch-Frage bzw. mit erteilter Freigabe GPS und Netz). Behoben in f8386d39; „Wie lange ist es noch bis Graz / nach Graz / bis zur nächsten Tankstelle?“ und „Wie weit ist es bis zum Hauptbahnhof?“ bleiben Routenfragen. Preis: „Wie lange ist es noch bis zum Hauptbahnhof?“ geht jetzt ans Modell. Test `timeQuestionsAndTalkStartNoPlaceSearch`.
5. **gering** – der Wachhund bei zerstörtem Bildschirm gab die eigene Fahrstimme (TTS) nicht frei; NaN/negative Mock-Werte für Genauigkeit/Tempo/Richtung hätten beim Runden für die Anzeige auf dem Hauptthread geworfen. Behoben in 663f5ca4.

**Offen, nicht in der Spur behebbar (an Koordinator):**
- **Bildschirm aus = Führung still weg.** Ohne Fahrmodus setzt nichts `FLAG_KEEP_SCREEN_ON`; nach dem Bildschirm-Timeout liefert Android (ab 10, ohne Standort-Vordergrunddienst) keine Positionen mehr – keine Ansage, kein Hinweis. Ebenso, wenn Android Auto im Auto übernimmt und Continuum im Hintergrund ist (nicht am Gerät geprüft). Braucht eine Host-Fähigkeit („Bildschirm an während der Führung“ oder Fahrmodus automatisch) oder den Vordergrunddienst.
- Fahrmodus-Grundsatz „keine Blick-Freigaben während der Fahrt“: `confirmWebRequest` nutzt `deferVisualApproval` nicht; im Modus FRAGEN öffnet jede Neuberechnung während der Fahrt einen Dialog.
- `ResearchConsentReply` nimmt nur „Ja, mach“; ein natürliches „Ja“ schließt jede confirmWeb-Freigabe ohne Rückruf an den Aufrufer – betrifft alle Gebiete (geteilte Datei, nicht geändert).
- Jede Ansage wird über `host.say` eine Chat-Blase im Verlauf (Host-Grenze).
- `uiMode` fehlt in `configChanges` der AgentActivity: Dunkel-/Automodus baut neu auf, die Führung geht still verloren, die alte Spur spricht bis zu ~30 s weiter.
- HTTP 400 mit Valhalla-Fehler 154 (Strecke über dem Serverlimit) wird als „kein befahrbarer Weg“ gesagt; Positionsverlust (Tunnel) wird nicht angezeigt (beide gering).
- Weltblick (#082) und Navigation haben je einen eigenen Nominatim-Takt; zur Frage „eine gemeinsame Nominatim-Entscheidung?“: sinnvoll, Koordinator-Entscheidung.

**Prüfläufe** (`bauen.sh <wt> meine-tests.txt 'at.heinz.deviceai.navigation.*' 'at.heinz.deviceai.lanes.OwnerAreaLanesTest' 'at.heinz.deviceai.notifications.NormalInstallManifestTest'`): vorher f5f1b526 `ERGEBNIS tests=78 failures=0 errors=0 skipped=0`, `gradle rc=0`; nachher 663f5ca4 `ERGEBNIS tests=84 failures=0 errors=0 skipped=0`, `gradle rc=0`. `check-visual-source.mjs` nicht nötig (keine Bühnen-Datei geändert). Nicht geprüft: Gerät (GPS, Freigabedialog, Stimme, Bildschirm-Timeout, Android Auto), echte Dienste, Lint; die Zwischen-Commits einzeln nicht gebaut, nur der Endstand.

## Anschluss Welle 3

Gebiet Navigation – Bild · Zweig `claude/continuum-anschluss-navigation-bild-20261218` (Basis `e4ce6e93`) · Entwurfs-PR https://github.com/Ullmann27/device-ai/pull/901

**Gebaut**
- Live-Karte auf dem Großbild der Fahrt (`app/src/main/assets/continuum-command03/holo-map.js`, MapLibre GL JS 5.24.2 BSD-3-Clause unter `vendor/`): dunkler Holo-Stil, geneigt mit 3D-Gebäuden, Fahrtrichtung oben, eigene Position mit Genauigkeitskreis, leuchtende Route, bis zu 3 Alternativen mit Hinweis an der Abzweigung, Namen, sichtbare Namensnennung.
- Weg B: Die Bühne bleibt ohne Netz (`blockNetworkLoads`). Die Seite fragt `/map/v1/…` auf ihrem eigenen Host, `ContinuumCommand03OriginalStage` reicht das an `navigation/bild/MapTileChannel.kt`: nur tiles.openfreemap.org, vier feste Fragen, nur während einer Fahrt mit Karte, nur nach dem Internet-Schalter (AUS nichts, IMMER ja, FRAGEN aus mit ehrlichem Satz), höchstens 240/min, 4 gleichzeitig, keine Weiterleitung.
- Datenvertrag in `holo-deck.js` displayOf (case navigation): `map{position:[lat,lon], bearing, accuracyMeters, route:[[lat,lon]…≤1500], alternatives:[{route,label≤40,deltaMinutes}]≤3, zoom 3–19 (16,5), pitch 0–70 (60)}` begrenzt und geprüft; zusätzlich `camera: true` = Wunsch nach Kamera-Ansicht.
- Kamera-Ansicht: Rückkamera hinter der Fahrt mit Pfeilen nach der Route (keine erkannte Fahrspur – steht so auf dem Schirm); nur diese lokale Seite, nur wenn die Fahrt sie wünscht, mit Kamera-Erlaubnis, App vorne; sonst Karte.
- Ohne Kartendaten bleibt die gezeichnete Straße mit einem ehrlichen Satz. fitBig-Fehler behoben (Fahrt passt sich selbst ein, übriges Großbild verkleinert statt abzuschneiden). Spurpfeile „leicht-rechts“ wurden vorher gekürzt und gerade gezeichnet – behoben.
- Wärme: keine CSS-Bewegung, Karte zeichnet nur bei Änderung, Gleiten nur mit Freigabe der Bühne und höchstens mit `data-frame-limit`, Kamera ≤ 24 B/s nur in full/balanced; beides endet mit der Fahrt.

**Getestet**
- `bauen.sh` (OwnerAreaLanesTest, MapTileRoutesTest, MapTileChannelTest, Command03HoloTopicsTest, Command03HoloDeckTest): `ERGEBNIS tests=64 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- `check-visual-source.mjs`: PASS. `tools/command03-native-qa/holo-navigation.checks.mjs` offline und mit OpenFreeMap: PASS, Bilder Fold7 breit/hoch und Außendisplay selbst angesehen (erfundene Fahrt A2 bei Graz).
- `holo-deck.checks.mjs`: Logik PASS mit gelockerten Bildzeit-Grenzen; Standard-Bildzeitgrenze scheitert auf der ausgelasteten Maschine, ebenso am Basis-Commit.

**Nicht geprüft**
- Fold7: WebView-Abfang von `fetch`, MapLibre-Worker im WebView, WebGL, Wärme, Bildrate; Kamera am Gerät (Erlaubnis, Antippen zum Start, Horizont); echte Daten von navigation-logik.

**Offene Entscheidungen**
- Besitzer: Bei Internet „Fragen“ – wie soll er für eine ganze Fahrt gefragt werden (eine Frage je Fahrt? Haken „Karte während Fahrten erlauben“)? Bis dahin ist die Karte in „Fragen“ aus; `MapTileChannel.grantForDrive()` ist die Stelle.
- Besitzer/Koordinator: Wer fragt die Kamera-Erlaubnis an (nicht während der Fahrt)? Ich frage nicht.
- waerme (060 Punkt 10): Signal „Navigation arbeitet“ = stehendes Navigations-Panel mit Karte (`command03MapTiles.navigation(true)` in AgentActivity); Bindung an das künftige Feld `rest` noch offen.
- ToolRegistry-Vorschlag: Fähigkeit `map_tiles` (nur lesend, nur tiles.openfreemap.org, nur während einer Fahrt) und `navigation_camera_preview` (nur Vorschau, nichts gespeichert/gesendet).
- weltblick (041): Kartengrundlage steht – OpenFreeMap/MapLibre über den nativen Kanal; Marken mit Beschriftung können über dasselbe `holo-map.js` kommen, wenn der Koordinator das will.

### Gegenpruefung

Prüfer `pruefung-navigation-bild`, 18.12.2026. Stand vorher 63a6159f, nachher **f3598000** (7 Commits, gepusht auf denselben Zweig, kein Force, PR #901). Geändert nur die Bühnen-Dateien des Gebiets (`holo-map.js`, `holo-deck.js`, `holo-deck.css`) und das Prüfwerkzeug; keine Kotlin-Datei, keine Registry, keine ToolRegistry, keine Berechtigung.

**Kette:** Das Gebiet hat keine eigene Spur. Der Weg ist Satz → OwnerAreaLanes → NavigationLane (navigation-logik, #899) → `host.panel(NavPanel …)` → Bühne `displayOf`/`navigationView` → `holo-map.js` → `/map/v1/` → `MapTileChannel`. Am Code nachvollzogen und im Browser mit den Feldern geprüft, die NavPanel wirklich schickt (`phase`, `map.attribution`, Vorschau). Vollständig nur zusammen mit #899 (im Integrationszweig da9b3d5c sind beide). `camera: true` setzt heute niemand (NavPanel schickt kein Kamera-Feld): Die Kamera-Ansicht ist gebaut, aber nicht erreichbar.

**Bericht des Erbauers – bestätigt:** 64 Tests grün (eigener Lauf); MapLibre 5.24.2 unter `vendor/` byte-gleich mit dem npm-Paket, Lizenz in CREDITS und THIRD_PARTY_NOTICES; Kanal: ein Host, vier feste Fragen, keine Weiterleitung, 240/min, 4 gleichzeitig, nur während einer Fahrt mit Karte, Schalter AUS/IMMER/FRAGEN wie beschrieben; `blockNetworkLoads` bleibt; Kamera nur für diese lokale Seite, mit Erlaubnis, App vorne, nichts gespeichert oder gesendet; fitBig- und Spurpfeil-Behebung; keine Registry-Zeile nötig (keine Spur), keine ToolRegistry-Änderung, keine neue Berechtigung. **Widerlegt oder eingeschränkt:** „Ohne Kartendaten bleibt die gezeichnete Straße mit einem ehrlichen Satz“ galt nur für AUS, FRAGEN und fehlenden Kanal, nicht für Internet IMMER ohne Netz (Mangel 1); „Kamera nur in full/balanced“ widerspricht dem Wärme-Vertrag (4); der Datenvertrag kannte Vorschau und Quellenangabe von navigation-logik nicht (3, 6); die Bitte aus 077 (kein „Ö3“ als Vorgabe) war nicht umgesetzt (7); `holo-navigation.checks.mjs` lief hier nicht durch – schon die erste 30-s-Wartezeit riss, die Seite war bei Last bis etwa 60 s blockiert (8).

**Mängel** – zuerst mit dem erweiterten Prüfwerkzeug am alten Stand rot belegt (alte Bühnen-Dateien, neue Prüfungen, offline: 21 Fehlprüfungen, darunter `{"map":"on","note":"","canvas":true}` bei unerreichbarem Kartendienst), dann behoben:
1. **mittel – Funkloch: schwarze Karte ohne Daten.** Der Kanal sagt „on“, sobald Schalter und Fahrt passen; ob Netz da ist, prüft er nicht. Die Karte legte dann eine schwarze Fläche mit Route über die gezeichnete Straße, ohne Satz, mit Kartenquellen. Jetzt holt sie vor dem Zeichnen den Kachelsatz und die Kachel unter der Position; fehlt der Kachelsatz oder bleiben 6 Kacheln in Folge aus: „Live-Karte nicht verfügbar: Der Kartendienst ist gerade nicht erreichbar (kein Netz?) – die gezeichnete Straße bleibt.“ Commit 2c6ba111.
2. **mittel – Internet-Schalter während der Fahrt.** Der Status wurde einmal je Karte gefragt: eingeschaltet kam die Karte nie, ausgeschaltet wurden neue Kacheln verweigert (403), ohne Satz, mit Lücken. Jetzt fragt eine Verweigerung den Kanal nach dem Grund; eine Karte ohne Daten wird abgebaut, und ein einzelner Zeitgeber (kein Intervall) fragt wieder: 5 s bei Schalter oder ohne Fahrt, 15 s ohne Kanal, 60 s beim Kartendienst, ohne WebGL nie. Commit 2c6ba111.
3. **mittel – Route vor der Fahrt verworfen.** NavPanel.preview (#899, „Wie komme ich nach …?“) schickt `phase: eingabe` mit der ganzen Route; das Großbild zeigte nur „Wohin?“. Jetzt zeigt die Karte Route und Alternativen ganz (Norden oben, flach, im freien Teil), das Ziel steht klein oben links („Route · Flughafen Graz“), die Fahrt übernimmt dieselbe Karte. Commit f68c8834.
4. **gering – Kamerabild auch auf der Stufe balanced** (Wärme-Vertrag: Endlosschleifen nur in full). Commit 97a36309.
5. **gering – vom System beendetes Kamerabild blieb eingefroren stehen**, die Karte kam nicht zurück; jetzt der Satz „Kamera-Bild abgebrochen …“ und die Karte. Commit 97a36309.
6. **gering – Quellenangabe des Routendienstes verworfen** (`map.attribution`, FOSSGIS Valhalla, Daten ODbL); jetzt in der Quellenzeile, mit und ohne Karte, auf dem Außendisplay zweizeilig statt abgeschnitten. Commit 5bfb7bc0.
7. **gering – „Ö3“ als Vorgabe-Quelle** jeder Verkehrsmeldung (erfunden; Bitte 077); jetzt „Verkehr“, bis Android die Quelle nennt. Commit 1880dc2b.
8. **gering (Werkzeug) – Prüfwerkzeug** auf der ausgelasteten Maschine nicht lauffähig, maß während des Einblendens, feste Wartezeit für die Kamera, bei OpenFreeMap keine Grenze von 4 gleichzeitigen Abrufen und kein eigener User-Agent. Behoben; neue Fälle: Funkloch, Schalter ein und aus während der Fahrt, Vorschau (breit und Außendisplay, Fahrt behält die Karte), Quellenzeile, Kamera vom System beendet, Kamera bei balanced, Regel gegen eine erfundene Verkehrsquelle. Commit f8a7e0a7.
9. **gering, schon im Basis-Stand – gezeichnete Straße** zeigte „leicht rechts halten“ als Abbiegen im rechten Winkel (Karte und Spurpfeile schräg); jetzt eigene Pfeile für leicht und scharf. Commit f3598000.

**Offen, nicht im Gebiet behebbar (an Koordinator):**
- Netz-Regel: Der Kartenkanal geht an confirmWeb/webRead vorbei (im Auftrag als Weg B vorgesehen), folgt aber demselben Schalter (IMMER entspricht confirmWeb ohne Dialog). Bei IMMER sieht OpenFreeMap IP-Adresse und Kartenausschnitt der Fahrt, ohne dass es im Gespräch steht; die Freigabetexte von navigation-logik nennen Valhalla und Nominatim, nicht OpenFreeMap. Vorschlag: OpenFreeMap im Freigabetext von navigation-logik nennen oder eine Zeile je Fahrt im Arbeitsprotokoll (geteilte Datei, nicht geändert).
- FRAGEN: `MapTileChannel.grantForDrive()` hat keinen Aufrufer (auch im Integrationszweig nicht) – bei „Fragen“ ist die Karte immer aus, mit ehrlichem Satz. Besitzer-Entscheidung wie oben.
- Kamera: Niemand setzt `camera: true`, niemand fragt die Kamera-Erlaubnis an; die Bindung an `rest` von waerme (060) ist offen.
- Zusammenführen: Der Endstand ist gegen den Integrationszweig da9b3d5c konfliktfrei (`git merge-tree`). Die bekannten Konflikte mit waerme und medien liegen nur in AgentActivity.kt und der Stage aus dem Erbauer-Stand und sind dort schon gelöst.

**Prüfläufe:** `bauen.sh <wt> <testquellen> 'at.heinz.deviceai.lanes.OwnerAreaLanesTest' 'at.heinz.deviceai.navigation.bild.*' 'at.heinz.deviceai.ui.Command03HoloTopicsTest' 'at.heinz.deviceai.ui.Command03HoloDeckTest'`: vorher 63a6159f `ERGEBNIS tests=64 failures=0 errors=0 skipped=0`, `gradle rc=0`; nachher f3598000 `ERGEBNIS tests=64 failures=0 errors=0 skipped=0`, `gradle rc=0`. Diese Tests lesen die geänderten JS/CSS-Dateien nicht; die Bühne ist im Browser geprüft: `holo-navigation.checks.mjs` auf f3598000 offline `HOLO_NAVIGATION_CHECKS_PASS mode=off sizes=3` und mit OpenFreeMap-Kacheln `HOLO_NAVIGATION_CHECKS_PASS mode=online sizes=3`; `check-visual-source.mjs` `COMMAND03_ORIGINAL_SOURCE_LOCK_PASS assets=35`; `holo-deck.checks.mjs` mit gelockerten Bildzeit-Grenzen `HOLO_DECK_CHECKS_PASS subjects=7 sizes=2 reveals=56` (Seitenarbeit höchstens 20 ms, unter der Standardgrenze 50; P90 82 ms und schlechtestes Bild 339 ms über den Standardgrenzen 67/250 ms – Last der Maschine, wie beim Erbauer). Bilder selbst angesehen: Fahrt mit echter Karte (Fold breit), Funkloch (Straße und Satz), Vorschau breit und Außendisplay, Pfeile für leicht und scharf. Nicht geprüft: Gerät (WebView-Abfang, MapLibre-Worker, WebGL, Wärme, Bildrate, Kamera), Lint; die Zwischen-Commits wurden nur auf Syntax geprüft, gebaut und im Browser geprüft nur der Endstand.
