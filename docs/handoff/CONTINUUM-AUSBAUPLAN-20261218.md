# Continuum – Ausbauplan und Arbeitsliste (Stand 18.12.2026)

Diese Datei ist die Arbeitsliste für den vom Besitzer am 18.12.2026 freigegebenen täglichen Ausbau-Lauf.
Jeder Lauf liest sie zuerst, bearbeitet genau ein Paket und trägt den neuen Stand hier ein.
Sie ersetzt keine Regel aus `CLAUDE.md` oder `AGENTS.md`; bei Widerspruch gelten jene.

Basis aller Pakete: `integrate/continuum-command03-android-20261115` (zuletzt geprüft: `bb3870a1`).

## 1. Auftrag des Besitzers (Kurzfassung seiner Nachrichten vom 17./18.12.2026)

- Continuum eigenständig und laufend verbessern, technisch und sichtbar.
- Beim Öffnen der App ein virtueller Raum mit der KI; Figur mit Mimik, Gesten und besserem Sprechen.
- Figuren und Bewegungen ausschließlich aus Meshy AI (Skelett und Bewegungen von Meshy, nichts selbst animiert).
- Virtuelle Tafel: zeigt Schritt für Schritt und animiert, was die KI gerade tut.
- Eigene Haus-KI: Geräte im WLAN finden und steuern (Fernseher ein/aus, Sender, Lautstärke).
- Handy-Fähigkeiten mit Bestätigung ausbauen: Musik, Telefon, SMS, weitere Apps.
- Weckwort „Jarvis" / „Hey Jarvis".
- Bilder und Videos verstehen und auswerten; Videos erstellen.
- Dokumente und PDFs länger und in hochwertigem, modernem Stil.
- Android Auto mit eigener Ansicht, KI-Kopf und Fahrzeugwerten (anzeigen, speichern, auswerten).
- Besseres Gedächtnis und Kontextverständnis; stärkstes lokal lauffähiges Modell.

## 2. Regeln für jeden Lauf

1. Eigener Zweig `claude/continuum-<thema>-<datum>` von der Basis, danach sofort Draft-PR gegen die Basis
   (über die REST-Schnittstelle, GraphQL ist in der Arbeitsumgebung gesperrt).
2. Kein Merge, kein Force-Push, nichts löschen. Ein Merge in die Basis startet den APK-Workflow
   (`continuum-einfach-apk.yml`, Pfad `app/**`) und bleibt deshalb dem Besitzer vorbehalten.
3. Keine Workflows auslösen, keine APK, keine Signatur, keine Geheimnisse lesen oder ablegen.
4. Meshy- oder andere Guthaben nur mit vorliegender ausdrücklicher Freigabe des Besitzers für genau diesen Posten.
5. Meshy-Ergebnisse sofort herunterladen, in Google Drive sichern (Meshy löscht nach etwa drei Tagen), dann einbauen.
6. Gesperrte Kommando-03-Dateien (`docs/research/omega/COMMAND03-HTML-VISUAL-PARITY-LOCK.json`) nicht ändern;
   Android-Zusätze nur in `native-layer.css` und `native-bridge.js`. Der Hitzeregler der Bühne hat Vorrang vor jeder Animation.
7. Darstellung am Bild beurteilen, nicht am Testergebnis. Renderbilder aus der Arbeitsumgebung sind keine Geräteaufnahmen.
8. Drei Zustände getrennt melden: PORTIERT (im Code) · VERIFIZIERT (Test oder Renderbild, mit Umfang) · GERÄTEBESTÄTIGT (nur der Besitzer am Fold7).
9. Höchstens zwei bis drei Versuche je Problem, dann parken und hier vermerken. Höchstens ein Subagent oder Workflow gleichzeitig.
10. Sind fünf oder mehr Pakete dieser Liste als „ENTWURF OFFEN" unbearbeitet, kein neues Paket beginnen, nur kurz melden.

Prüfweg in der Arbeitsumgebung: `:app:compileDebugKotlin` und ein gezielter Testlauf über die betroffenen Testquellen
(Muster wie `tools/command03-native-qa/focused-test-sources.init.gradle`); die Robolectric-Oberflächentests ließen sich dort
am 17.12.2026 nicht laden (Maven Central antwortete mit 429). Was nicht gelaufen ist, steht im jeweiligen PR.

## 3. Stand der Entwürfe aus diesem Auftrag

| Paket | PR | Zustand |
|---|---|---|
| Schalter „Schneller schreiben" (Entwurfsmodell/MTP) für Gemma 4 E4B | #881 | ENTWURF OFFEN · PORTIERT · VERIFIZIERT (303 gezielte Tests) · nicht gerätebestätigt |
| Mundbewegung folgt der gemessenen Wortdauer der Stimme | #882 | ENTWURF OFFEN · PORTIERT · VERIFIZIERT (380 gezielte Tests) · nicht gerätebestätigt |
| Bilder und Videos ins lokale Modell (Paket 8) | #918 | ENTWURF OFFEN · PORTIERT · VERIFIZIERT (voller Unit-Lauf 6616/0, 7 übersprungen, Kopf `76fbd25e`) · nicht gerätebestätigt |
| Dieser Plan | #883 | ENTWURF OFFEN (zählt nicht für die Grenze von fünf) |

Modellsuche 17.12.2026: Gemma 4 E4B bleibt das stärkste auf dem Fold7 lauffähige Modell; die Qwen4-35B-LiteRT-Dateien
sind 22 bis 29 GB groß und damit nicht handytauglich. Die gepinnte Gemma-Datei wurde am 14.12.2026 bei der Quelle ersetzt;
die neue Fassung ist nicht übernommen (erst nach Ladetest am Gerät, Besitzer-Entscheidung).

## 4. Ganzkörperfigur aus Meshy

Bestand vor dem Kauf (18.12.2026): Im Meshy-Konto und im Drive gab es keine Continuum-Ganzkörperfigur; beide
Referenzbilder im Repository zeigen nur eine Büste, die Meshy nicht mit einem Skelett versehen kann.
Der Raum (`app/src/main/assets/cinema3d/continuum-bunker-v04.glb`, `avatar3d/FilamentCockpitStage.kt`) ist bereits in der App.

| Schritt | Meshy-Aufgabe | Credits | Ergebnis |
|---|---|---|---|
| Ganzkörper-Vorlage 1 (Image to Image, nano-banana-3) | `01a287ca-37b8-75c6-a8de-e0039e6bae7e` | 4 | brauchbar, Handflächen zeigen nach vorne |
| Figur 1 (Image to 3D, meshy-t2.5 + meshy-n1, 30.000 Flächen, A-Pose) | `01a287ca-f294-77c6-9c53-53a84a12c171` | 15 | 31.672 Dreiecke, eine 2K-Textur |
| Skelett Figur 1 (Rigging, mit Fingern, 1,75 m) | `01a287d0-b5cb-7606-86ef-9e9307aaddbf` | 5 | 77 Knochen, dazu Gehen und Laufen |
| Vorlage 2 | `01a287d3-5d28-76f4-9842-327118493e3a` | 4 | verworfen (wirkt weiblich, Strähnen am Kopf) |
| Vorlage 3 | `01a287d3-f78b-7296-a330-7bbacc5e0f25` | 4 | Hände richtig, glatter Kopf, klareres Gesicht |

Summe 32 Credits, Kontostand danach 88. Freigegeben waren rund 38.

Eigene Prüfung an Renderbildern (three.js, keine Geräteaufnahme):
- Figur 1, Körper und Leuchtmuster: gut. Verformung an Schulter, Ellbogen, Hüfte, Knie beim Gehen und Laufen: sauber.
- Figur 1, Gesicht in der Nahaufnahme: grob, ein Auge eingefallen, wirkt älter und härter als die Vorlage.
- Figur 1, Hände: Handflächen zeigen nach vorne, am Handgelenk sichtbarer Knick in der Bewegung.
- Keine der Meshy-Figuren hat Mundformen; die 21 Mundformen gibt es nur an der bestehenden Büste.

Sicherung: Google Drive, Ordner `Continuum_backupDatein / Continuum Meshy Figur 2026-12-18` (Freigabe eingeschränkt),
22 Dateien samt Prüfsummenlisten; Dateigrößen im Drive mit den lokalen verglichen. Der Drive-Anschluss lädt höchstens
etwa 7 MB je Datei hoch, deshalb Einzeldateien statt eines Archivs.

Nichts davon liegt bisher im Repository oder in der App.

Offen (Besitzer-Entscheidung, siehe Abschnitt 6): Figur 2 aus Vorlage 3 bauen oder Figur 1 behalten; danach Bewegungen.
Vorgesehene Meshy-Bewegungen (Bibliothek, 3 Credits je Stück, bis zu zehn in einer Datei):
243 Idle 3 (Ruhe) · 47 Listening Gesture (Zuhören) · 36 Confused Scratch (Nachdenken) · 313 Talk with Hands Open (Sprechen) ·
314 Talk with Right Hand Open (Erklären, zur Tafel) · 290 Wave One Hand (Begrüßen).
Ein Meshy-Skelett verfällt nach etwa drei Tagen; danach kostet es erneut 5 Credits aus der gesicherten Datei.

## 5. Arbeitsliste

Reihenfolge = Bearbeitungsreihenfolge. Ein Paket mit „WARTET" wird übersprungen, bis die Entscheidung vorliegt.

| Nr. | Paket | Umfang | Zustand |
|---|---|---|---|
| 1 | Tafel | Große, animierte Schrittanzeige in der Kommando-03-Bühne auf Grundlage der vorhandenen Auftragsleiste (`#native-order-rail`); nur `native-layer.css`/`native-bridge.js`; Renderbilder Telefon und Fold | TEILWEISE · Tafel des Holo-Decks (`[[TAFEL | …]]`, sprachsynchron) im Integrationszweig `claude/continuum-apk-integration-20261218` (#897, Stand `4aecc23b`, nicht in der Basis); eine Schrittanzeige aus `#native-order-rail` ist nicht gebaut · Abgleich offen |
| 2 | Figur-Paketierung | Werkzeug, das eine Meshy-Datei mit Skelett und Bewegungen prüft (Knochen, Clips, Größe) und für Filament vorbereitet; Lader für eine Figur mit Skelett in der vorhandenen Raum-Bühne hinter dem bestehenden Cinema-Schalter | TEILWEISE · Figur-Spur in `avatar/stagecraft` (u. a. `MeshyClipCatalog.kt`, `MeshyShoppingList.kt`) im Integrationszweig #897; Prüfwerkzeug und Lader mit Figur 1 nicht abgeglichen |
| 3 | Figur im Raum | Zustände Ruhe, Zuhören, Nachdenken, Sprechen, Begrüßen an die Meshy-Bewegungen binden | WARTET auf Figur-Entscheidung und Bewegungen |
| 4 | WLAN-Geräte finden | Suche per SSDP und mDNS, Geräteliste mit Marke und Typ, Werkzeug `home_devices_scan` | VORHANDEN im Integrationszweig #897 (`smarthome/SsdpMessages.kt` u. a.); Umfang (mDNS, Werkzeugname) nicht abgeglichen · nicht gerätebestätigt |
| 5 | Fernseher steuern | Ein/Aus (Wake-on-LAN, Herstellerschnittstelle), Sender, Lautstärke, Tasten; je Marke ein Adapter; jede Aktion über die vorhandene Werkzeug-Freigabe | VORHANDEN im Integrationszweig #897 (`smarthome/WakeOnLan.kt`, `smarthome/HomeTvAppControl.kt`) · nicht gerätebestätigt |
| 6 | Handy-Fähigkeiten | Musik steuern, Anruf starten, SMS senden, Wecker und Timer, Lautstärke, Navigation; jeweils mit Bestätigung | VORHANDEN im Integrationszweig #897 (Paket `phone/`); Umfang gegen diese Liste nicht abgeglichen · nicht gerätebestätigt |
| 7 | Weckwort | Dauerhaftes Lauschen auf „Hey Jarvis" mit lokalem Erkennungsmodell, Stromverbrauch begrenzt | WARTET (Lizenzfrage, Abschnitt 6) |
| 8 | Bilder ins lokale Modell | Bildeingang für Gemma 4 E4B verdrahten; Video über Einzelbilder; lange Videos über das Cloud-Modell | ENTWURF OFFEN (#918) |
| 9 | Dokumente | Moderne PDF-Vorlagen (Titelseite, Inhaltsverzeichnis, Diagramme), lange Dokumente abschnittsweise | TEILWEISE · Dokument-Studio im Integrationszweig #897; Abgleich offen |
| 10 | Android Auto | Eigene Fahrzeugansicht mit Sprache und Fahrzeugwerten; echte Motordaten über OBD-II-Adapter | WARTET (Adapter und Fahrzeug, Abschnitt 6) |
| 11 | Raum als Startansicht | Zusätzliches Stilprofil, kein Ersatz der vom Besitzer gewählten Kommando-03-Ansicht | WARTET auf Paket 3 |
| 12 | Gedächtnis und Kontext | Größerer Kontext erst nach Messung am Gerät; Verknüpfung von Erinnerungen | OFFEN |

Bereits vorhanden und nicht neu zu bauen: PDF-Erstellung (`OwnerDocumentPdf.kt`), Internetsuche und Seitenlesen
(`web_search`, `web_read`), Mail, Apps und Dateien öffnen, Bildschirmbedienung (`chief/DeviceControl.kt`),
freihändiges Gespräch mit Unterbrechen, Auftragsleiste mit echten Schritten.

## 6. Offene Besitzer-Entscheidungen

1. Figur: Figur 2 aus Vorlage 3 bauen (15) + Skelett (5) + sechs Bewegungen (18) = 38 Credits, oder Figur 1 behalten und nur
   die Bewegungen kaufen (18).
2. Mund der Ganzkörperfigur: Nahaufnahme weiter mit der bestehenden Büste (hat die 21 Mundformen), Ganzkörperfigur für die
   Raumansicht; oder eine andere Lösung.
3. #881 und #882 für einen Fold7-Test in die Basis übernehmen (löst den APK-Bau aus).
4. Weckwort: Das fertige „Hey Jarvis"-Modell von openWakeWord steht unter CC BY-NC-SA 4.0 (nur nicht-kommerziell).
   Privat nutzen, oder ein eigenes Modell trainieren.
5. Android Auto: welches Fahrzeug, welcher OBD-II-Adapter.
6. Neue Gemma-Dateifassung der Quelle zusätzlich zulassen (nach Ladetest am Gerät).

## 7. Verlauf

- 17.12.2026: #881, #882 angelegt.
- 18.12.2026: Meshy-Figur 1 mit Skelett erzeugt, geprüft, gesichert; Vorlage 3 erstellt; dieser Plan angelegt;
  täglicher Lauf eingerichtet (täglich 02:41 Uhr Wiener Zeit, erster Lauf 19.12.2026).
- 19.12.2026 (täglicher Lauf): kein neues Paket begonnen. Die Arbeitsliste war nicht mehr aktuell: Mehrere Pakete sind im
  Integrationszweig #897 bereits vorhanden (Zustände oben, nur nach vorhandenen Dateien, Umfang nicht abgeglichen).
  Nächstes echtes OFFEN-Paket: Nr. 8 (Bilder ins lokale Modell).
- 19.12.2026: Paket 8 gebaut (#918, Kopf `76fbd25e`): Fotoauswahl, Bildeingang nur bei bildfähiger Modelldatei, Video über
  Einzelbilder (lokal bis 60 s), lange Videos nur nach einmaliger Freigabe ins Cloud-Modell. Unabhängig gegengeprüft: 9 Befunde,
  die 3 mittleren behoben (Auswahl übersteht Neuaufbau, Bildantworten nur mit Gerätestimme, genauere Satzerkennung).
  Offen (gering): Statusfrage schaltet den nach Absturz gesperrten Bildteil wieder ein; Bildantwort wird nach einer erlaubten
  Nur-Lese-Frage verworfen; Cloud-Bildeinstieg nur per Quelltext geprüft; Sackgassen-Satz bei gewähltem Cloud-Gehirn.
  Besitzer-Entscheidung: Bildantworten im Verlauf speichern (derzeit nicht); Einwilligungstext nennt Bilder nicht ausdrücklich.
