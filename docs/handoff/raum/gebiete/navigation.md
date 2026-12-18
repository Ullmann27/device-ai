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
