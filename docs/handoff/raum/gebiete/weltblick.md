# Gebiet: Welt-Blick – Kamera, Zählen, Geschäfte, Orte

## Auftrag des Besitzers

- „Wie schaut es derzeit in Peru aus“: Die KI sucht eine Straßenkamera dort und zeigt sie.
- „Zähle die Personen am Bild“: Personen werden markiert und gezählt (von weiten Kameras sieht man keine Gesichter).
- Geschäfte der Umgebung nennen, „wo ist dieses Geschäft, welche Straße“ – amtliche Geschäftsadressen.
- „Wo ist das Legoland“ in Deutschland: zeigen.
- Ansehen, wie Tesla die Umgebung darstellt und wohin sich das entwickelt; daraus selbst eine Idee entwickeln, bauen,
  zeigen, experimentieren.

## Bekannt und Grenzen

- Nur rechtmäßige öffentliche Kameraquellen (Dienste mit Nutzungsbedingungen, amtliche und offene Kameras, als
  einbettbar freigegebene Live-Übertragungen). Keine Verzeichnisse ungesicherter Kameras.
- Personen nur zählen und markieren: keine Erkennung einzelner Menschen, keine Gesichtserkennung, keine Speicherung
  der Bilder. Erkennung möglichst auf dem Gerät, Modell und Lizenz belegen.
- Geschäfte und Straßen aus offenen Kartendaten (OpenStreetMap; Lizenz ODbL, Namensnennung; Nutzungsregeln der
  Dienste einhalten; allgemeine Kennung ohne persönliche Daten).
- Die Erdkugel mit Orten nach Breite und Länge zeichnet die Bühne; dieses Gebiet liefert Orte und Texte in der
  Sprache der Bühne. Die Kartengrundlage wird mit dem Gebiet Navigation geteilt.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Verstehen von Orts- und Lagefragen, Aufbau und Auswertung von Abfragen an offene Kartendaten
(Geschäfte im Umkreis mit Name, Straße, Hausnummer; Ort zu Koordinaten), Modell für Kameraquellen mit Rangfolge,
Ergebnis der Zählung als Text für die Bühne. Dazu die geprüfte Recherche zu Kameraquellen, Erkennungsmodellen und zur
Darstellung bei Tesla.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen am 18.12.2026, nur lesend. Zeilen gelten für meine Basis (`origin/integrate/continuum-command03-android-20261115`,
Stand bb3870a1); wo die Zeile im Arbeitsstand des Koordinators (`claude/continuum-holo-2050-20261218`, e123ec8e) anders
ist, steht sie in Klammern als „Koord.“.

**Für Orte, Karten, Geschäfte, öffentliche Kameras gibt es nichts.** Kein Paket `worldview`, kein Aufruf von
OpenStreetMap, Nominatim oder Overpass, kein Kameradienst, keine Kartenbibliothek in `app/build.gradle.kts`, keine
Standort-Berechtigung im Manifest.

Was vorhanden ist und wiederverwendet wird:

- **Web-Zugriff nur nach Freigabe des Besitzers.** `cognitive/ApprovedWebToolGate.kt:39` (`ApprovedWebToolGate`) und
  `:80` (`ApprovedWebResearchSession`); `cognitive/Research.kt:50` (`ResearchProviderPolicy(allowedHosts, …)`), `:93`
  (`HttpReadOnlyResearchProvider`), `:118` (`requestMethod = "GET"`), `:124` (feste Kennung
  `"DeviceAI-Research/1.0"`, keine eigenen Kopfzeilen); `cognitive/PinnedResearchHttpsConnection.kt:49`
  („Research transport is GET-only“).
- **Das Muster für einen eng begrenzten Web-Abruf**, das ich übernehme: `briefing/ApprovedWeatherToolRunner.kt:22`
  (Klasse), `:71` (eigene `policy` nur mit den Rechnern des Wetterdienstes), `:75` (`transport()`);
  `briefing/ContinuumWeather.kt:52` (`geocodingUrl` – Ortssuche beim Wetterdienst), `:66` (`parsePlaces`), `:87`
  (`choose`). Verdrahtet in `AgentActivity.kt:14195` ff. (`readWeather`; Koord. 14315 ff.).
- **Gespeicherter Ort des Besitzers** (für „in der Umgebung“ ohne Standort-Berechtigung denkbar):
  `briefing/ContinuumBriefingHost.kt:43` (`placeFound: ContinuumWeatherPlace?`, mit Breite und Länge).
- **Werkzeuge und Tor.** `AgentToolLayer.kt:127` (`ToolPolicy`), `:139` (`ToolRunner`), `:143` (`ToolGate`);
  `ToolRegistry.kt:92–137` (Liste der Werkzeuge; `web_search`/`web_read` mit `Risk.CONFIRM` in `:93–94`), `:69`
  (`ArgSchema.forArgument`); `devicetools/DeviceToolPolicy.kt:66` und `:69` (Mengen der Werkzeuge);
  `app/src/test/…/devicetools/DeviceToolGateTest.kt:50` (prüft die Anzahl 43).
- **Feste Spuren für Äußerungen des Besitzers.** `AgentActivity.kt:8311` (`OwnerRoutineCommands.parse`; Koord. 8375),
  `:8641` (`OwnerInternalNavigationIntent.resolve`; Koord. 8705). Stil der strengen Erkenner:
  `briefing/ContinuumBriefingCommand.kt:78` (`ContinuumBriefingCommands`), `:297` (`parse`);
  `routines/OwnerRoutineCommands.kt:89–90`.
- **Kamera.** Manifest `app/src/main/AndroidManifest.xml:9` (`CAMERA`), `:5` (`INTERNET`), `:47`
  (`usesCleartextTraffic="false"`), `:55` (Bedienhilfe `ContinuumScreenObservationService`). Die Kamera wird heute
  nur als Frontkamera für die Kopfposition des Avatars benutzt: `AndroidAvatarCameraInput.kt:35`;
  `cognitive/AvatarCameraPolicy.kt:44` („No image or face identity is accepted or stored“).
- **OpenCV mit neuronalen Netzen ist schon in der App** (`app/build.gradle.kts:299`, `org.opencv:opencv:4.13.0`):
  `OpenCvOwnerFaceEngine.kt:22` lädt zwei ONNX-Modelle (`:29–30`, mit Prüfsumme) – Vertrag in
  `OwnerFacePolicy.kt:21` (`OwnerFaceModelContract`). Das ist die Gesichtserkennung des Besitzers; sie wird für das
  Zählen **nicht** verwendet, nur die Lade-Technik (Modell als Asset mit SHA-256-Bindung) ist das Vorbild.
- **Sprache der Bühne** (nur im Arbeitsstand des Koordinators, Entwurf #884, nicht in meiner Basis):
  `ui/Command03HoloDeck.kt:309–387` (`wire`: `liste` = höchstens 5 Zeilen zu 120 Zeichen, Titel 48; `zahl` = Wert 16,
  Erklärung 90; `TAFEL` = 8 Zeilen zu 160, Titel 80; Zeile mit `=` am Anfang ist Formel, mit `#` Überschrift).
  Orte auf der Erdkugel kennt bisher nur der Zeichner: `assets/continuum-command03/holo-scene.js:34` (Formen `pin`,
  `arc`), `:146` (Felder `on`, `lat`, `lon`), `:593` ff. – dort noch nicht eingecheckt (geänderte Datei). In
  `ui/Command03HoloScene.kt` gibt es dafür **noch keine Schreibweise**.
- **Weitere Bibliotheken** (`app/build.gradle.kts`): Filament `:308–309`, LiteRT-LM `:313`, OkHttp `:315`. Keine
  Kartenbibliothek, kein MediaPipe, kein ML Kit.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Seiten abgerufen am 18.12.2026. Wörtliche Stellen stehen in Anführungszeichen.

**Ortssuche (Nominatim, OpenStreetMap)**

- Nutzungsregeln des öffentlichen Dienstes – https://operations.osmfoundation.org/policies/nominatim/ : „No heavy uses
  (an absolute maximum of 1 request per second).“; „Provide a valid HTTP Referer or User-Agent identifying the
  application (stock User-Agents as set by http libraries will not do).“; „Results must be cached on your side.“;
  „Clearly display attribution as suitable for your medium.“; Vervollständigen beim Tippen ist verboten; „Apps must
  make sure that they can switch the service at our request at any time“; „Clients sending repeatedly the same query
  may be classified as faulty and blocked.“ Abfragen, die der Nutzer selbst auslöst, sind in Ordnung, „provided that
  your number of users is moderate“.
- Schnittstelle – https://nominatim.org/release-docs/latest/api/Search/ : Pfad `/search`, Parameter `q`, `format`
  (u. a. `jsonv2`), `addressdetails`, `limit` (höchstens 40), `countrycodes`, `accept-language`. Breite und Länge
  kommen als Text. Felder der Adresse (`road`, `house_number`, `postcode`, `city`/`town`/`village`, `country`,
  `country_code`) – https://nominatim.org/release-docs/latest/api/Output/ .

**Geschäfte im Umkreis (Overpass, OpenStreetMap)**

- Grenzen – https://dev.overpass-api.de/overpass-doc/en/preface/commons.html : „users are expected to send a maximum
  of about 10000 requests per day“ und „keep their download volume below about 1 GB per day“; „Requests that are
  denied due to the rate limit are answered with the HTTP status code 429.“
- Hauptinstanz – https://wiki.openstreetmap.org/wiki/Overpass_API : „This server is for use by the OSM community
  only.“; die Nutzung in Apps, die nur OpenStreetMap-Daten verwenden, „is strongly discouraged“. Andere Instanzen
  (teils mit Schlüssel oder Preis) sind dort aufgezählt – deren Bedingungen habe ich **nicht einzeln gelesen**.
- Abfragesprache – https://wiki.openstreetmap.org/wiki/Overpass_API/Overpass_QL : `[out:json][timeout:…]`,
  `(around:Radius,Breite,Länge)`, `nwr`, `out center`.
- **Unsicher:** Die Wiki-Seite zeigt den Abruf als POST mit `data=<Abfrage>`. Dass dieselbe Abfrage auch als GET mit
  `?data=` geht, habe ich aus keiner Erstquelle bestätigt (die Seite `overpass-api.de/command_line.html` antwortete
  mit Fehler 503). Ebenfalls unsicher: das Feld `remark` in der Antwort (aus Erfahrung, nicht aus einer Erstquelle).
- Schlüssel der Kartendaten – https://wiki.openstreetmap.org/wiki/Key:shop (supermarket, convenience, bakery,
  butcher, chemist, florist, books, doityourself, hardware, clothes, shoes, electronics, optician, bicycle,
  hairdresser), Kartenmerkmale (amenity = pharmacy, fuel, bank, atm, cafe, restaurant, post_office),
  https://wiki.openstreetmap.org/wiki/Key:addr:* (`addr:street`, `addr:housenumber`, `addr:place`, `addr:postcode`,
  `addr:city`). **Nicht bestätigt:** ein Wert für „Trafik“ (shop=tobacco stand im gelesenen Teil nicht) – deshalb
  gibt es dafür keine Kategorie.

**Lizenz der Kartendaten**

- https://www.openstreetmap.org/copyright : Open Database License; „Provide credit to OpenStreetMap by displaying our
  attribution notice.“ und „Make clear that the data is available under the Open Database License.“
- Kacheln des OSM-Servers – https://operations.osmfoundation.org/policies/tiles/ : eigene, gleichbleibende Kennung,
  Zwischenspeichern, „Offline use is not permitted on tile.openstreetmap.org.“, „Access may be blocked without prior
  notice.“ (betrifft die Kartengrundlage, also das Gebiet Navigation).

**„Amtliche“ Geschäftsadressen**

- OpenStreetMap ist **nicht amtlich**. Amtlich ist in Österreich das Gewerberegister GISA – https://www.gisa.gv.at/ :
  kostenlose öffentliche Abfrage (Name/Firma, Standort, Gewerbewortlaut). Eine Schnittstelle für Programme oder
  Bedingungen für automatischen Abruf habe ich dort **nicht gefunden**. Die App sagt deshalb wörtlich „laut
  OpenStreetMap, nicht aus einem amtlichen Register“.

**Öffentliche Kameras**

- Windy Webcams – https://api.windy.com/webcams : kostenlose Stufe mit „Link images to windy.com or embed timelapse
  player“, „Image url validity is limited to 15 minutes“ (die Dokumentation https://api.windy.com/webcams/docs nennt
  10 Minuten – Widerspruch, ich rechne mit dem kürzeren Wert), „Maximal offset is limited to 1000“; Profi-Stufe
  9 990 € im Jahr. Kopfzeile `x-windy-api-key`. Ein Probeaufruf ohne Schlüssel auf
  `https://api.windy.com/webcams/api/v3/webcams?limit=1` ergab Fehler 403 („Missing Header 'x-windy-api-key'“) –
  das bestätigt Adresse und Kopfzeile, **mehr nicht**; die Felder der Antwort kenne ich nur aus dem Umstiegs-Leitfaden
  https://api.windy.com/webcams/version-transfer , nicht aus einer echten Antwort.
- Bedingungen – https://api.windy.com/webcams/terms : „Use images only with URLs provided by the API.“; „Link every
  image with either our webcam page or timelapse player for full view.“; „Add our courtesy to the context of the
  displayed webcams.“; „You may only use the data "as is" which is delivered by the API methods.“ Zum Auswerten eines
  Bildes (Zählen) oder Übermalen steht dort nichts – ich werte das als **nicht erlaubt**, bis Windy es erlaubt.
- YouTube-Live – https://developers.google.com/youtube/v3/docs/search/list (`eventType=live`,
  `videoEmbeddable=true`, `location`, `locationRadius`). Bedingungen –
  https://developers.google.com/youtube/terms/developer-policies : verboten ist u. a. „modify, build upon, or block
  any portion or functionality of a YouTube player“ und „separate, isolate, or modify the audio or video components
  of any YouTube audiovisual content“. Folge: aus einer YouTube-Übertragung wird **kein Bild entnommen und nichts
  darübergezeichnet**; Zählen dort ist nicht erlaubt.
- Verzeichnisse ungesicherter Kameras werden nie Quelle (im Code fest abgewiesen).

**Personen erkennen auf dem Gerät**

- OpenCV Zoo – https://github.com/opencv/opencv_zoo : „OpenCV Zoo is licensed under the Apache 2.0 license.“ /
  „Please refer to licenses of different models.“ Modell `object_detection_yolox` (YOLOX-S, 80 Klassen des
  COCO-Datensatzes, darunter Person; „All files in this directory are licensed under Apache 2.0 License“; verlangt
  OpenCV ab 4.8.0 – in der App ist 4.13.0). Alternative `object_detection_nanodet` (kleiner, ungenauer, Apache 2.0).
  `person_detection_mediapipe` ist für die Körperhaltung einer nahen Person gedacht – für viele kleine Personen
  ungeeignet (meine Einschätzung, **nicht gemessen**). Dateigröße und Eingabegröße des YOLOX-Modells: **nicht
  geprüft**.
- MediaPipe-Objekterkennung – https://developers.google.com/edge/mediapipe/solutions/vision/object_detector : ginge
  auch, wäre aber eine neue Bibliothek; nicht vorgeschlagen.
- Ultralytics – https://www.ultralytics.com/license : „All Ultralytics YOLO trained models fall under the AGPL-3.0
  License by default.“ – deshalb gemieden.

**Tesla: Darstellung der Umgebung**

- Patentanmeldung „Artificial intelligence modeling techniques for vision-based occupancy determination“, Tesla, Inc.,
  EP 4 584 761 A1 – https://data.epo.org/publication-server/rest/v1.2/patents/EP4584761NWA1/document.html
  (angemeldet 07.09.2023, veröffentlicht 16.07.2025); Text der US-Fassung US 2024/0185445 A1 –
  https://patents.google.com/patent/US20240185445A1/en (nur die ersten rund 100 000 Zeichen gelesen, die Ansprüche
  nicht). Inhalt: aus Kamerabildern wird der Raum um das Fahrzeug in kleine Würfel geteilt und für jeden bestimmt, ob
  er von etwas mit Masse belegt ist; „the default size of different voxels may be 33 centimeters (each vertex)“,
  belegte Würfel in der Nähe können feiner werden („e.g., to 10 cm“); dazu Bewegung je Würfel („occupancy flow“) und
  Bedeutung („3D semantic data“). Aus dem abfragbaren Datenbestand „may be used to generate an occupancy map“, und
  „The digital map may be displayed on a computing device of the ego“.
- **Unsicher (nur über Suchergebnisse, die Seiten selbst gaben Fehler 403):** Laut Betriebsanleitung zeigt der
  Bildschirm die Fahrbahn und erkannte Objekte wie Fahrzeuge, Fußgänger, Bordsteine, Radfahrer; es gibt eine
  erweiterte Darstellung für das automatische Fahren; die Darstellung zeigt nicht alles, was das Fahrzeug verwendet.
  `tesla.com/AI` war nicht abrufbar.
- Wohin es sich entwickelt (meine Lesart der Anmeldung, **keine Aussage von Tesla**): weg von einzelnen erkannten
  Objekten mit Rahmen, hin zu einem durchgehenden Raumbild („was ist belegt, was bewegt sich“), aus dem die Anzeige
  nur eine bereinigte Ansicht ist.

## Entwurf

**Plan dieser Welle** (so abgearbeitet): (A) Start-Eintrag am Brett (017). (B) Bestand lesen. (C) Recherche aus
Erstquellen. (D) Entwurf. (E) Erster Baustein als reine Logik mit strengen Tests. (F) Liefern: Commit, Entwurf, diese
Seite, Abschluss am Brett mit Anschlussstellen und Rückfragen.

**Ablauf einer Frage** (Ziel, erst der Teil „verstehen, bauen, lesen, sagen“ ist gebaut):

1. *Verstehen.* `WorldQuestions.parse(Text)` erkennt fünf Fragen – Blick durch eine Kamera, Personen zählen,
   Geschäfte in der Umgebung oder an einem Ort (auch „der nächste Supermarkt“), „wo ist …“, „welche Straße“ – und
   weist alles andere ab. Es hängt sich nirgends selbst ein; die Weiche baut der Koordinator (Brett 029). Nach
   derselben Entscheidung liegen Sätze der Nachbargebiete als Gegenbeispiele in den Tests: Medien („Zeig mir … live“,
   „Livestream von …“ – deshalb nehme ich nur noch die Wörter Kamera, Webcam, Livebild), Zuhause (Räume, Geräte,
   „Kamera an der Haustür“), Handy, Dokumente, Akte, Coding, Auto, Navigation („Navigiere …“, „Wo bin ich“), Stimme,
   Avatar. **Bekannte Grenze:** „Wo ist Anna“ kann der Erkenner nicht von einem Ort unterscheiden – in der Weiche muss
   er hinter Kontakten und Geräten stehen.
2. *Abrufen* (noch nicht gebaut): ein eigener `ToolRunner` hinter dem vorhandenen `ToolGate`, gebaut wie
   `ApprovedWeatherToolRunner`: eine verbrauchte Internet-Freigabe des Besitzers, nur die Rechner des Kartendienstes,
   nur lesen, begrenzte Zeit und Größe. Ortssuche bei Nominatim (höchstens eine Anfrage in 1,1 Sekunden, Antworten
   im Zwischenspeicher, Adresse des Dienstes umstellbar); Geschäfte über Overpass – **ohne fest eingebauten Rechner**,
   weil die Hauptinstanz nur für die OSM-Gemeinschaft gedacht ist (Entscheidung des Besitzers). Der Punkt für „in der
   Umgebung“ ist ein Parameter; woher er kommt, ist **offen** (Rückfrage an Navigation, Brett 041 – nach der Weisung
   des Besitzers in 038 kommt die Position ohnehin von dort).
3. *Lesen.* `PlaceSearch.parse` / `ShopSearch.parse` nehmen aus der Antwort nur Name, Lage, Straße, Hausnummer,
   Postleitzahl, Ort, Land; fehlende Teile bleiben leer und werden nie ergänzt.
4. *Sagen und zeigen.* `WorldStage` liefert Sätze und Zeilen in der Sprache der Bühne (`[[D1 liste | …]]`,
   `[[TAFEL | …]]`), `PeopleCount.stageDirective` die Zahl (`[[D2 zahl | …]]`). Für die Erdkugel liefert
   `WorldStage.globePlaces` Orte als Daten (Beschriftung, Breite, Länge) – **zeichnen tut die Bühne**.

**Kameras.** Drei Arten von Quellen, in dieser Rangfolge: amtliche oder vom Betreiber veröffentlichte Kamera;
Kameradienst mit Bedingungen (Windy); zum Einbetten freigegebene Live-Übertragung (YouTube). `CameraSources` lässt nur
Adressen zu, die verschlüsselt sind, einen Namen statt einer Rechneradresse haben, auf dem üblichen Port liegen und zum
Anbieter gehören; ein Anbieter ohne gelesene Bedingungen liefert nichts. Gezeigt wird so, wie es der Anbieter verlangt:
sein Abspieler, ein Standbild als Verweis auf seine Seite oder nur der Verweis. Für YouTube-Übertragungen sollte die
Fläche des Gebiets Medien benutzt werden (dessen `CinemaScreen`/`YouTubeEmbed`), nicht eine zweite.

**Zählen.** Auf dem Gerät mit dem vorhandenen OpenCV und einem YOLOX-S-Modell (Apache 2.0) als Asset mit
Prüfsummen-Bindung – keine neue Bibliothek. Das Modell liefert Rechtecke der Klasse „Person“; `PeopleCount` macht
daraus die Zahl (schwache Treffer weg, doppelte Rechtecke zusammen, ab 25 Personen oder bei kleinen Figuren
„geschätzt“, ab 300 „mindestens“). Es entsteht nichts, womit man Menschen unterscheiden könnte; kein Bild wird
gespeichert. **Auf welchen Bildern gezählt werden darf:** eigene Fotos und die eigene Kamera; bei fremden Quellen nur,
wenn deren Bedingungen Auswerten und Übermalen erlauben – das trifft heute auf keine der beiden gelesenen Quellen zu
(`CameraSources.countRefusal` sagt den Grund). Der Wunsch „zähle die Personen“ auf einer Kamera aus Peru ist damit
**rechtlich noch nicht gedeckt**; das gehört dem Besitzer vorgelegt (siehe unten).

**Eigene Idee nach dem Vorbild Tesla („Raumblick“, nur Entwurf – nichts davon gebaut):** Statt das Kamerabild mit
Rahmen zu zeigen, wird daraus eine bereinigte Szene: die Fußpunkte der erkannten Personen und Fahrzeuge werden über
eine geschätzte Bodenfläche in eine Draufsicht gelegt und im Hologramm-Raum der Bühne als schlichte Körper ohne
Aussehen gezeigt. Zweite Stufe: der Raum vor der Kamera als grobes Gitter (etwa ein halber Meter), eine Zelle gilt als
belegt, wenn ein Fußpunkt hineinfällt; über mehrere Bilder ergibt sich Bewegung je Zelle. Versuche dazu: (1) Zählung
gegen von Hand gezählte Bilder, (2) wie ruhig die Draufsicht bei fester Kamera bleibt, (3) Rechenzeit und Wärme am
Gerät. Offen und ehrlich: die Bodenfläche aus einem einzelnen Bild zu schätzen braucht Höhe und Neigung der Kamera;
beim eigenen Handy gibt es dafür den Lagesensor, bei fremden Kameras nicht.

**Nur für die Vollversion des Besitzers:** eigene Schlüssel (Windy, YouTube), ein eigener oder gemieteter
Overpass-Rechner, Zählen auf der eigenen Kamera. Für eine Kundenversion müssten Kennung, Schlüssel und die
Nutzungsregeln der öffentlichen Dienste (mäßige Nutzerzahl) neu betrachtet werden.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-weltblick-20261218`, nur neue Dateien im Paket `at.heinz.deviceai.worldview`
(`app/src/main/java/at/heinz/deviceai/worldview/`), alles reine Logik ohne Android, ohne Netz, nirgends eingehängt:

- `WorldPlaces.kt` – Punkt auf der Erde (nur gültige Werte, Entfernung, Beschriftung „48,2082° N, 16,3738° O“),
  Adresse mit fehlenden Teilen, Ort, Säubern fremder Texte (keine Steuer- und unsichtbaren Zeichen, begrenzte Länge,
  keine Trennzeichen der Bühne), Entfernung als Text.
- `WorldQuestions.kt` – Erkenner der fünf Fragen, 21 Arten von Geschäften mit den belegten Schlüsseln der Kartendaten.
- `OpenMapData.kt` – Adresse eines Kartendienstes (nur verschlüsselt, nur mit Namen), Aufbau und Auswertung der
  Ortssuche, Aufbau und Auswertung der Umkreis-Abfrage, Taktgeber (eine Anfrage je 1,1 s), Zwischenspeicher.
- `CameraSources.kt` – Anbieter mit ihren gelesenen Bedingungen, Zulassung einer Kamera, Art des Zeigens, Rangfolge,
  Verbot des Zählens je Anbieter.
- `PeopleCount.kt` – Zahl aus Rechtecken, Satz, Zeile für die Bühne, Markierungen als Daten (nur Rechtecke).
- `WorldStage.kt` – Zeilen für Displays und Tafel, gesprochene Sätze, Orte für die Erdkugel.

Tests daneben unter `app/src/test/java/at/heinz/deviceai/worldview/`: `WorldQuestionsTest`, `OpenMapDataTest`,
`CameraSourcesTest`, `PeopleCountTest`, `WorldStageTest`.

**Was er noch nicht kann:** Er ruft nichts ab (kein Netz), zeigt keine Kamera, zählt auf keinem echten Bild (kein
Modell in der App), ist in keiner gemeinsamen Datei angeschlossen und zeichnet nichts. Es gibt keinen Leser für
Antworten von Windy oder YouTube (ohne Schlüssel und ohne echte Antwort hätte ich die Felder raten müssen). Die
Beispiel-Antworten in den Tests sind nach der Dokumentation geschrieben, **nicht aufgezeichnet**.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (gemeinsames Bau-Skript, fünf Testklassen, Liste der Testquellen in `/home/user/wt/weltblick/meine-tests.txt`):

```
/home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/weltblick /home/user/wt/weltblick/meine-tests.txt \
  'at.heinz.deviceai.worldview.WorldQuestionsTest' 'at.heinz.deviceai.worldview.OpenMapDataTest' \
  'at.heinz.deviceai.worldview.CameraSourcesTest' 'at.heinz.deviceai.worldview.PeopleCountTest' \
  'at.heinz.deviceai.worldview.WorldStageTest'
```

Ergebnis auf dem Stand des Commits 6b949fa4, wörtlich: `ERGEBNIS tests=103 failures=0 errors=0 skipped=0`, danach
`gradle rc=0`. Je Klasse: WorldQuestionsTest 21, OpenMapDataTest 26, CameraSourcesTest 14, PeopleCountTest 15,
WorldStageTest 27.

Die Läufe, der Reihe nach:

1. `ERGEBNIS tests=0 failures=0 errors=0 skipped=0`, `gradle rc=1` – die Tests ließen sich nicht übersetzen:
   `JSONObject.keySet()` gibt es beim Übersetzen der Tests dieses Moduls nicht (Hinweis für andere: dort gilt die
   JSON-Fassung von Android). Behoben mit `keys()`.
2. `ERGEBNIS tests=101 failures=1 errors=0 skipped=0`, `gradle rc=1` – echter Fehler im Erkenner: „Wo liegt Den Haag“
   wurde abgewiesen, weil „den“ als Artikel galt. Behoben.
3. Nach dem Brett-Eintrag 029 (Gegenbeispiele der Nachbargebiete) Erkenner verschärft und Tests ergänzt:
   `ERGEBNIS tests=103 failures=0 errors=0 skipped=0`, `gradle rc=0`.
4. **Gegenprobe:** acht absichtliche Fehler in den Quellen des Arbeitsverzeichnisses (nicht versioniert): Schwelle
   beim Zählen, ein Trennzeichen der Bühne, Prüfung des Ports, Erlaubnis zum Zählen bei Windy, ein Wort der
   Sperrliste, Zahl der Zeilen am Display, Zusammenlegen doppelter Geschäfte, Takt der Anfragen. Ergebnis:
   `ERGEBNIS tests=103 failures=13 errors=0 skipped=0`, `gradle rc=1` – jeder der acht Fehler wird von mindestens
   einem Test gefunden. Danach auf den Commit zurückgesetzt.
5. Abschlusslauf auf genau dem Commit: `ERGEBNIS tests=103 failures=0 errors=0 skipped=0`, `gradle rc=0`.

Außerdem, **kein Testlauf**: einmal habe ich mein Paket allein mit dem Übersetzer aus dem Gradle-Zwischenspeicher
auf Tippfehler geprüft, während der erste Lauf an der Bau-Sperre wartete.

**Nicht geprüft:**

- Nichts auf einem Gerät, nichts am Bild.
- Kein Abruf im Netz. Die Beispiel-Antworten von Nominatim und Overpass sind nach der Dokumentation geschrieben, nicht
  aufgezeichnet; ob echte Antworten in jedem Feld so aussehen, ist offen.
- Kein Modell und kein echtes Bild: ob YOLOX-S Personen auf weiten Straßenkameras brauchbar findet, wie lange es am
  Gerät rechnet und wie warm es wird.
- Keine Kamera gesucht oder gezeigt; kein Schlüssel verwendet.
- Overpass per GET; Bedingungen und Preise anderer Overpass-Rechner; Dateigröße des Modells.
- Die Sätze des Erkenners gegen die Erkenner der anderen Gebiete im selben Lauf (deren Zweige sind nicht in meinem);
  geprüft ist nur gegen die vorhandenen Spuren Briefing und Routinen und gegen eine Liste ihrer Sätze.
- Die übrigen Testklassen der App.

Commit 6b949fa4, Entwurf https://github.com/Ullmann27/device-ai/pull/890 .

Am Brett: Start 017, Rückfrage an Navigation 041, Abschluss mit Anschlussstellen 046, offene Fragen 047.

Hinweis zur Form: Die Schlusszeile des Commits nennt entgegen `BAUEN.md` Zeile 46 eine Modellbezeichnung, weil die
Vorgabe meiner Laufumgebung für Commit-Schlusszeilen das so verlangt. Im Code und im Text des Entwurfs steht keine.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine dieser Dateien angefasst. Zeilen: meine Basis, in Klammern der Arbeitsstand des Koordinators.

1. **`AgentActivity.kt`, Weiche für Äußerungen des Besitzers**, bei der festen Spur `OwnerRoutineCommands.parse`
   (`:8311`; Koord. `:8375`), vor dem Modell:
   `at.heinz.deviceai.worldview.WorldQuestions.parse(request)?.let { frage -> … }`.
   Grund: der Erkenner ist rein und abweisend; die Weiche baut der Koordinator (Brett 029). Reihenfolge: hinter
   Kontakten, Zuhause und Handy (siehe Rückfrage an Verstehen).
2. **`AgentActivity.kt`, Abruf nach dem Muster `readWeather`** (`:14195` ff.; Koord. `:14315` ff.): ein Abruf mit
   `ResearchProviderPolicy(allowedHosts = setOf(endpunkt.host), …)`, Adresse aus
   `PlaceSearch.url(endpunkt, PlaceSearch.request(name, region))`, Antwort durch `PlaceSearch.parse(…)` und
   `PlaceSearch.matching(name, …)`; vorher `RequestPacer.reserve(jetzt)` abwarten und `AnswerCache` fragen. Den
   `ToolRunner` dazu liefere ich in der nächsten Welle als neue Datei in meinem Paket; gebraucht wird dann nur der
   Aufruf.
3. **`cognitive/Research.kt:118` und `:124`**: der Transport kann nur GET und setzt keine eigenen Kopfzeilen.
   Folgen: (a) Overpass per POST geht heute nicht – entweder GET mit `?data=` an der gewählten Instanz bestätigen
   (`ShopSearch.getUrl` baut die Adresse) oder POST für genau einen freigegebenen Rechner erlauben; (b) Windy braucht
   die Kopfzeile `x-windy-api-key` – dafür braucht es eine Kopfzeile je freigegebenem Rechner oder einen eigenen
   kleinen Transport in meinem Paket. Die feste Kennung `DeviceAI-Research/1.0` genügt der Nominatim-Regel (sie
   benennt die Anwendung und enthält nichts Persönliches); sie muss gleich bleiben.
4. **`ToolRegistry.kt`, vor der schließenden Klammer `:137`**, z. B.
   `ToolSpec("place_search", "Ort suchen", "Sucht einen Ort in offenen Kartendaten nach einmaliger Internetfreigabe.", Risk.CONFIRM, required=setOf("query"))`,
   ebenso `shops_nearby` und `camera_search`; dazu `devicetools/DeviceToolPolicy.kt:69` (Menge `other`) und
   `DeviceToolGateTest.kt:50` (Anzahl 43 erhöhen – das Gebiet Zuhause meldet dort ebenfalls Zuwachs an).
5. **Bühne, Orte auf der Erdkugel** (`ui/Command03HoloScene.kt`, `assets/continuum-command03/holo-scene.js:146`,
   `:593`): `WorldStage.globePlaces(orte)` gibt `GlobePlace(label, latitude, longitude)` zurück (höchstens 8, vier
   Nachkommastellen). Daraus je Ort eine Nadel (`pin` mit `on`, `lat`, `lon`). Eine Schreibweise im Text gibt es
   dafür noch nicht – siehe Rückfrage.
6. **Bühne, Markierungen über einem Bild**: `PeopleCount.marks(ergebnis)` gibt
   `{"count":7,"estimate":false,"atLeast":false,"boxes":[[links,oben,rechts,unten],…]}` in Anteilen des Bildes. Eine
   Fläche, die ein Bild zeigt und Rechtecke darüberlegt, gibt es noch nicht.
7. **Fläche für eine Kamera**: für YouTube die Abspieler-Fläche des Gebiets Medien (Brett 019, Punkt 3); für Windy
   dessen Abspieler bzw. ein Standbild, das auf die Seite von Windy verweist, mit dem Hinweis „Webcams bereitgestellt
   von windy.com“ (`CameraProvider.credit`).
8. **Modell zum Zählen** (nächste Welle, vorher melden): eine ONNX-Datei unter `app/src/main/assets/` mit
   Prüfsummen-Bindung wie `OwnerFaceModelContract` (`OwnerFacePolicy.kt:21`) und Laden wie
   `OpenCvOwnerFaceEngine.kt:29`. `build.gradle` bleibt unverändert (OpenCV ist da).
9. **`AndroidManifest.xml`**: in dieser Welle nichts. Später höchstens eine Standort-Berechtigung (Entscheidung des
   Besitzers; Alternative ohne Berechtigung: der gespeicherte Ort aus `briefing/ContinuumBriefingHost.kt:43`).

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Diese Welle:** keine neue Berechtigung, keine neue Bibliothek, kein Manifest, kein Gradle, kein Schlüssel, nichts
  gekauft, kein Konto angelegt.
- **Später – Berechtigungen:** Internet ist vorhanden. Standort (grob genügt für „in der Umgebung“) wäre neu und ist
  eine Entscheidung des Besitzers. Die Kamera-Berechtigung ist vorhanden, dient laut Manifest und
  `AvatarCameraPolicy` aber nur der Kopfposition – Zählen auf der eigenen Kamera bräuchte eine eigene Regel.
- **Bibliotheken:** keine neue nötig (OpenCV 4.13.0 und OkHttp sind da). MediaPipe wäre neu und wird nicht
  vorgeschlagen.
- **Lizenzen:** Kartendaten ODbL mit sichtbarer Nennung „© OpenStreetMap-Mitwirkende“ (steht in jeder Zeile, die ich
  für die Bühne baue); YOLOX-S aus dem OpenCV Zoo unter Apache 2.0; Ultralytics-Modelle (AGPL-3.0) werden gemieden.
- **Kosten:** Nominatim öffentlich kostenlos, aber nur für mäßige Nutzung. Overpass: Hauptinstanz nicht für Apps;
  ein eigener Rechner oder ein Anbieter kostet je nach Wahl (Preise **nicht geprüft**). Windy: kostenloser Schlüssel
  mit Grenzen oder 9 990 € im Jahr. YouTube-Schlüssel kostenlos mit Tagesgrenze (das Gebiet Medien hat dieselbe Frage
  gestellt, Brett 011/020).

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer (über den Koordinator):**

1. **Zählen auf fremden Kameras.** Weder Windy noch YouTube erlauben nach meiner Lesart, ein Bild auszuwerten oder zu
   übermalen. Soll das Zählen vorerst nur auf eigenen Bildern und der eigenen Kamera laufen, und soll ich bei Windy
   schriftlich nachfragen lassen (das müsste der Besitzer selbst tun)?
2. **Windy-Schlüssel:** kostenlose Stufe (Standbild muss auf Windy verweisen, Adressen verfallen nach Minuten) –
   einverstanden? Den Schlüssel legt der Besitzer selbst an.
3. **Overpass:** welcher Rechner – ein eigener, ein Anbieter mit Schlüssel, oder trotz der Bitte der Betreiber die
   Hauptinstanz für wenige eigene Abfragen am Tag?
4. **„Amtliche“ Adressen:** OpenStreetMap ist nicht amtlich; das Gewerberegister GISA hat keine dokumentierte
   Schnittstelle. Genügt „laut OpenStreetMap“ mit dem deutlichen Hinweis, oder soll ein Abgleich mit GISA von Hand
   (Verweis auf die Abfrageseite) dazu?
5. **Standort:** Für „in der Umgebung“ nehme ich die Position, die das Gebiet Navigation ohnehin braucht (Brett 038,
   Rückfrage 041), und beantrage keine eigene Berechtigung. Bis dahin: der gespeicherte Ort aus den
   Briefing-Einstellungen – einverstanden?
6. **Modell zum Zählen:** YOLOX-S (Apache 2.0) als Datei in der App – einverstanden? Die Dateigröße nenne ich, bevor
   sie hineinkommt.
7. **„Trafik“** und andere österreichische Wörter: sobald der Schlüssel in den Kartendaten belegt ist, ergänze ich
   sie.

**An andere Gebiete:**

- *Koordinator (Bühne):* Wie schreibt man einen Ort auf die Erdkugel – laut Brett 032 kommen „Ort auf der Kugel“ und
  „Bogen“ in die Sprache der Bühne; bis dahin gebe ich die Daten (`GlobePlace`). Gibt es eine Fläche für ein Bild mit
  Markierungen (niemand soll eine eigene Zeichenfläche bauen, also brauche ich sie von der Bühne)? Darf der
  Lese-Transport für einen freigegebenen Rechner eine Kopfzeile bzw. POST bekommen?
- *Verstehen:* Die Weiche baut laut Brett 029 der Koordinator, die Reihenfolge schlägt ihr vor. Hinweis dafür: „Wo
  ist …“ fängt auch Namen ab, die keine Orte sind („Wo ist Anna“) – eigene Dinge, Geräte, Räume, Dienste und
  Verwandtschaftswörter weise ich ab, Vornamen kann ich nicht erkennen; mein Erkenner gehört deshalb hinter Kontakte,
  Zuhause und Handy.
- *Medien:* Eine Live-Übertragung zu einem Ort würde ich als Kennung an eure Abspieler-Fläche geben; die Suche danach
  (`eventType=live`, `videoEmbeddable=true`) braucht denselben YouTube-Schlüssel wie eure (laut Brett 039 gibt der
  Besitzer ihn selbst in der App ein). Wer sucht: ihr mit einem Ort als Zusatz, oder ich über euren Zugang? Sätze mit
  „Livestream“ und „… live“ nehme ich nicht mehr an.
- *Navigation* (gestellt am Brett, Eintrag 041, offen): (a) Die Position für „in der Umgebung“ soll von Navigation
  kommen (Breite, Länge, Alter, Genauigkeit) – ich beantrage keine eigene Standort-Berechtigung. (b) Die Recherche der
  Navigation nennt Karte (MapLibre, OpenFreeMap) und Wegführung (Valhalla), aber keine Ortssuche: `PlaceSearch` und
  `ShopSearch` können für „Navigiere zu …“ und Fußgänger-Ziele mitbenutzt werden statt einer zweiten Suche. (c) Von
  der gemeinsamen Karte brauche ich nur Marken nach Breite und Länge mit Beschriftung (dieselben `GlobePlace`-Daten),
  einen festen Platz für „© OpenStreetMap-Mitwirkende“ und eine umstellbare Kachel-Adresse (der Kachel-Server von
  openstreetmap.org erlaubt keine Offline-Nutzung und kann ohne Vorwarnung sperren). (d) Abgrenzung der Erkenner:
  „Wo ist …“ bleibt bei mir, „Navigiere …/Wie komme ich …/Wo bin ich“ nehme ich nicht.

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-weltblick-20261218` (Basis `e4ce6e93`), Commits `403664f2`, `39299ad6`, `8f73f967`.
Entwurf https://github.com/Ullmann27/device-ai/pull/904 (Draft, Basis `claude/continuum-apk-integration-20261218`).

### Gebaut

- **Spur `OwnerWorldLane` (WORLDVIEW)**, eine Zeile in `lanes/OwnerAreaRegistry.kt`:
  `add(at.heinz.deviceai.worldview.OwnerWorldLane(host))`. Neue Dateien: `worldview/OwnerWorldLane.kt`,
  `worldview/WorldDevice.kt` (Kontakte, Standort, Einstellungen, Intent für die Übergabe).
  - „Wo ist / Wo liegt <Ort>“, „Welche Adresse hat …“: Nominatim (GET), gesprochen mit Quelle. Mehrere gleichnamige
    Orte werden genannt. Nadeln kommen auf die Erdkugel der Bühne (`host.stage("worldPins", …)`, höchstens 8 Orte,
    5 Minuten).
  - „Welche Geschäfte gibt es in der Umgebung“, „Wo ist der nächste Supermarkt“, „Geschäfte in Linz“: Overpass
    (`overpass.private.coffee`, GET `?data=`).
    - Gesucht wird um den eigenen Standort oder um den genannten Ort.
    - Den eigenen Standort gibt es nur mit der Laufzeit-Berechtigung `ACCESS_COARSE_LOCATION`
      (`host.requestPermissions`/`hasPermission`, `LocationManager`). Er wird auf etwa 100 m gerundet, bevor er das
      Gerät verlässt; die Entfernungen misst das Gerät selbst.
    - Ohne Freigabe oder ohne Position fragt die Spur nach einem Ort.
    - Der Suchkreis wird weiter, wenn nichts gefunden wird (500 m, 2 km, 5 km), und enger, wenn die Antwort für den
      Transport zu groß ist.
  - „Welche Straße“: aus dem zuletzt Genannten, ohne neue Anfrage.
  - Kamera: ehrlicher Satz, dass es keine eigene Kamerasuche gibt (kein Windy-/YouTube-Zugang). Danach das Angebot,
    YouTubes eigene Suche „<Ort> live webcam“ zu öffnen (`MediaHandover`); das geschieht erst nach einem
    ausdrücklichen Ja.
  - Zählen: ehrlicher Satz, es ist kein Modell eingebaut.
  - „Wo ist Anna“ wird nicht als Ort genommen, wenn Anna ein Kontakt ist. Geprüft wird nur lesend und nur bei schon
    erteilter Kontakte-Berechtigung.
- **Regeln der Dienste, eingehalten und dokumentiert** (Kopf von `OwnerWorldLane.kt`):
  - Der Besitzer entscheidet einmal, ob die öffentlichen Kartendienste verwendet werden
    (`continuum_worldview/map_services_accepted`). Die Frage weist auf die Nominatim-Regeln hin; diese verlangen das
    von LLM-Anwendungen.
  - Höchstens eine Anfrage pro Sekunde je Dienst (`RequestPacer`, für den ganzen Prozess).
  - Antworten bleiben im Speicher (`AnswerCache`: Orte 6 h, Geschäfte 15 min).
  - Die Quelle wird genannt: „Daten © OpenStreetMap-Mitwirkende, ODbL“.
  - Die Adressen der Dienste lassen sich umstellen.
  - Netz nur über `host.confirmWeb` und `host.webRead`, nur zu den Rechnern des Dienstes.
  - Ein Ergebnis wird nur gesagt, wenn der Besitzer inzwischen nichts anderes gesagt hat.
- **Nacharbeit der Prüfung 069** (Brett 069): alle Punkte; Einzelheiten im Commit `403664f2`.
- **Bühne**: `holo-deck.js` zeichnet `worldPins` als Erdkugel mit Nadeln.
  - Die Kugel dreht sich zum ersten Ort; die Quelle steht in der Fußzeile.
  - Sie steht nur, solange die Antwort kein eigenes Großbild, Hologramm, keinen Film und nichts auf D1/D2 bringt.
  - `native-bridge.js` reicht das Feld nur für die eigene Unterhaltung weiter.
- **Nebenbei behoben**: Das Hologramm einer Antwort blieb im Deck leer, weil der Zeichner die schon gelesene Szene
  verwarf. Jetzt bekommt er die Drahtform; Vorher/Nachher ist am Bild geprüft.

### Getestet

- `bauen.sh` mit 8 Testklassen (6 aus worldview, `OwnerAreaLanesTest`, `Command03HoloTopicsTest`):
  `ERGEBNIS tests=161 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- `native-bridge-behavior.test.mjs` 111/111. `check-visual-source.mjs`: `COMMAND03_ORIGINAL_SOURCE_LOCK_PASS`.
- `holo-deck.checks.mjs`: `HOLO_DECK_CHECKS_PASS subjects=7 sizes=2 reveals=56 worstProcessMs=11.30
  frameMedianMs=14.00 frameP90Ms=48.40 worstFrameMs=105.00`. Ein früherer Lauf bei Maschinenlast 6–8 fiel nur an der
  Grenze für den langsamsten Frame. Die Dateien der Basis fielen bei derselben Last noch deutlicher.
- Bilder in Chromium (Fold 834×1112, Telefon 412×915), selbst angesehen:
  - Linz mit Nadel und Beschriftung; mit drei Orten Paris, Wien und Lima am Rand. Die Quelle ist sichtbar.
  - Eine fremde Sitzung zeigt nichts. Feindliche Beschriftung erscheint als reiner Text.
  - Das eigene Hologramm einer Antwort hat Vorrang.
  - In `rest` und `light` wird die Kugel einmal gezeichnet und läuft nicht weiter.

### Nicht geprüft

- Gerät (Fold7) und echte Anfragen an Nominatim oder Overpass. Die Antworten im Test sind nach der Dokumentation
  nachgebaut, die Geschäfte erfunden.
- Echter Standort, Berechtigungsdialog, Kontakte-Abfrage auf dem Gerät, Öffnen von YouTube. Lint ist nicht gelaufen.
- Auf diesem Zweig fehlt `ACCESS_COARSE_LOCATION` im Manifest (das kommt mit `navigation-logik`, #899). Bis zum
  Zusammenführen fragt die Spur immer nach einem Ort.
- Ohne Kontakte-Berechtigung kann „Wo ist Anna“ als Ort gesucht werden.

### Offene Entscheidungen

1. Overpass-Rechner: voreingestellt `overpass.private.coffee`. Der Betreiber bevorzugt POST, der Transport kann nur
   GET.
2. Eigene Programmkennung je Dienst: geht über den Research-Transport nicht. Gesendet wird die feste Kennung
   `DeviceAI-Research/1.0`; sie benennt die Anwendung und enthält nichts Persönliches. Eine eigene Kennung bräuchte
   eine Änderung an `Research.kt`.
3. Nach dem Zusammenführen zuerst `NavPositionBoard.current(now)` der Navigation fragen (Brett 077). Sollen die beiden
   einmaligen Nominatim-Entscheidungen (Navigation und Welt-Blick) eine werden?
4. Unverändert offen: Windy- und YouTube-Schlüssel, Zählmodell (YOLOX-S), Zählen auf fremden Kameras, „Trafik“.
5. Ein stehendes Hologramm einer früheren Antwort verdeckt die Kugel (Regel: Das Großbild der Antwort geht vor).
6. Vorschlag für `ToolRegistry` (nicht eingetragen): `place_search`, `shops_nearby`, `camera_app_search`, je
   `Risk.CONFIRM`, `ToolSurface.LARGE_CONTEXT_MODEL`. Dazu `DeviceToolPolicy.kt:69` (`other`) und
   `DeviceToolGateTest.kt:50` (Anzahl um 3 erhöhen). Wortlaut im Entwurf #904.
