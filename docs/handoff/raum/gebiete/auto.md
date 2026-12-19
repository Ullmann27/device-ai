# Gebiet: Android Auto und Fahrzeugdaten

## Auftrag des Besitzers

- Das Auto „komplett auslesen“ (OBD, Steuergeräte) und die Daten auswerten.
- Die KI am Autodisplay, dazu Uhrzeit; sie antwortet per Sprache; Google-Maps-Navigation per Sprache starten;
  Spotify, YouTube, Netflix über die Apps am Handy steuern.
- Fahrzeug: Kia Ceed 1,6 CRDi, 6-Gang-Schaltgetriebe, Baujahr 2018, Erstzulassung 2019.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/auto-obd.md` und `recherche/gegenpruefung-1.md` (Berichtigungen gehen vor).

- Android Auto ist Handy-Projektion. Laut Kia-Unterlagen 2018 gab es drei Geräte: 5-Zoll-Radio (OHNE Android
  Auto), 7-Zoll-Touchscreen und 8-Zoll-Navigation (beide mit Android Auto, nur per USB-Kabel). Welches Gerät das
  Auto des Besitzers hat, ist offen – Besitzer-Frage.
- Während der Fahrt darf eine App nur die Kartenfläche einer Navigations-/POI-App selbst zeichnen; freie Grafik
  (Kopf der KI, Uhr, Tafeln) verstößt gegen die Play-Regeln NF-2/SA-1. Apps der Car App Library lassen sich nicht
  direkt aufs echte Autoradio installieren (nur über Play: interne Teststrecke oder Internal App Sharing).
- Ohne Play-Konto gehen laut Dokumentation: Nachrichten-Benachrichtigungen (vorlesen, per Sprache antworten),
  eine Medien-App (festes Bild + Text, Ton der KI, Sprachsuche) und ein Vollbild im Stand. Der Nachrichten-Weg
  ist auf geprüften Strecken nur für echte Kurznachrichten zulässig.
- Kein dokumentierter Weg, im Auto ein eigenes Weckwort zu benutzen; das Lenkrad-Sprachsymbol gehört dem
  Google-Assistenten.
- OBD: Ein üblicher Stecker liefert die gesetzlich geregelte Abgas-Diagnose des Antriebs (Livewerte Dienst 01,
  Fehlercodes 03/07/0A, Fahrgestellnummer 09). Was dieser Motor wirklich liefert, zeigt erst die Abfrage der
  Unterstützungs-Bitmasken am Auto. Partikelfilter und andere Steuergeräte brauchen herstellereigene Abfragen;
  die offene Sammlung OBDb/Kia-Ceed (CC BY-SA 4.0) ist für genau diesen Motor ungeprüft, und ihr Projekt bittet
  darum, sich vor einer Veröffentlichung mit seinen Daten zu melden.
- Sicherheit: nur lesen. Kein Schreiben, kein Codieren, keine Stellglied-Tests. Fehler löschen (Dienst 04) nur im
  Stand, nur mit ausdrücklicher Bestätigung über `ToolGate`, mit dem Hinweis, dass Prüfbereitschaften
  zurückgesetzt werden.
- Bluetooth-Berechtigungen, Manifest-Einträge für Android Auto und jede Bibliothek sind Anschlussstellen für den
  Koordinator (Regel 5). Kein Kauf eines Steckers, kein Play-Konto anlegen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests in `car/`, kein Bluetooth, kein Netz:

1. Stecker-Dialog als Automat: Einrichtungsfolge, Erkennen von Nachbauten an ihren Antworten, Zeitüberschreitung,
   „NO DATA“, „SEARCHING…“, mehrteilige Antworten zusammensetzen.
2. Auswertung: Unterstützungs-Bitmasken, Livewerte mit Einheit und Formel (jede Formel mit Quelle), Fehlercodes
   (P/C/B/U), Fahrgestellnummer. Strenge Sperrliste: alles außer den lesenden Diensten wird abgewiesen.
3. Fahrzeug-Steckbrief und Befund in der Sprache der Bühne (Anzeigen, Balken, Tafel) – ohne erfundene Werte:
   Beispiel-Antworten sind nach Norm gebaut und als gebaut gekennzeichnet.
4. Entwurf (nicht gebaut) der Einstiege ins Auto: Nachrichten-Schleife, Medien-Dienst, Übergabe der Navigation.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen am 18.12.2026, nur lesend. Zeilen ohne Zusatz gelten für den Stand des Integrationszweigs `bb3870a1`
(Grundlage meines Zweigs); „Koordinator“ meint dessen Arbeitsverzeichnis (`e123ec8e`, Zweig der Bühne).

**Es gibt nichts zum Auto selbst.** Kein Paket `car/` (weder unter `main` noch unter `test`), kein OBD-, ELM327-,
Android-Auto-, `BluetoothSocket`-, `MediaSession`-, `MediaBrowserService`- oder `RemoteInput`-Code, kein
`google.navigation:`/`geo:`-Aufruf. Treffer für „Fahrzeug“ sind nur Übungssätze
(`learning/ContinuumLearningCore.kt:1276-1284`, `learning/ContinuumLocalContrastiveProbe.kt:39`).

Was es gibt und was ich wiederverwende statt es neu zu bauen:

| Vorhanden | Datei und Zeile | Bedeutung für das Gebiet |
|---|---|---|
| Fahrmodus | `cognitive/DriveMode.kt:1-204` | Ausdrücklicher Modus („Fahrmodus an/aus“, „Ich fahre jetzt los“, „Ich bin angekommen“); höchstens 2 gesprochene Sätze, sichtbare Freigaben werden zurückgestellt (5 Stück, je 160 Zeichen). Erteilt **keine** Werkzeug-Freigabe. |
| Fahrmodus in der Oberfläche | `AgentActivity.kt:430` (Instanz), `:7922` (`deferVisualApproval`), `:19542` (`setDriveMode`) | Stelle, an der „nicht während der Fahrt“ schon durchgesetzt wird. |
| Weiche vor dem Modell | `AgentActivity.kt:8641` (`OwnerInternalNavigationIntent.resolve`; beim Koordinator `:8705`) | Dort hängt der Koordinator die festen Spuren der Gebiete ein (Brett 029). |
| Nachrichten ansagen | `notifications/DriveBackgroundAnnouncer.kt:20-91`, `notifications/BackgroundGermanVoice.kt:17`, Regeln laut Brett 035 in `IncomingMessageClassifier.kt`, `IncomingMessageInbox.kt`, `NotificationAnnouncementPolicy.kt` | Die „Nachrichten-Schleife im Auto“ ist genau diese Stelle; ich baue keine zweite. Dass der Ton ans Auto geht, ist dort ausdrücklich „nicht am Gerät geprüft“. |
| Benachrichtigungs-Zugriff | `notifications/ContinuumNotificationListener.kt:17`, nur im Zusatz-Manifest `app/src/notificationAccess/AndroidManifest.xml:8-11` | Wird nur mit `-PcontinuumNotificationAccess=true` eingebaut. |
| Werkzeug-Tor | `AgentToolLayer.kt:114` (`ToolPrecheck`), `:127` (`ToolPolicy`), `:143` (`ToolGate`); `CommandInterpreter.kt:6` (`Risk`: READ_ONLY, CONFIRM, DESTRUCTIVE) | Einziger Weg für alles mit Wirkung nach außen – auch für das spätere Fehler-Löschen. |
| Werkzeug-Liste | `ToolRegistry.kt:91-137` (43 Werkzeuge, letztes `share_file` in `:136`), `devicetools/DeviceToolPolicy.kt:66` (`inProcess`), `DeviceToolExecutor.kt:149` | Hier kämen `car_*`-Werkzeuge dazu (Anschluss, nicht gebaut). |
| Tests, die das Inventar festschreiben | `devicetools/DeviceToolGateTest.kt:49-50` (jedes Werkzeug eingeordnet, genau 43), `:124-125` (30 fürs Gerätemodell), `ui/JarvisActionScenesTest.kt:11-13` (jedes Werkzeug hat eine Szene), `ConsequentialActionApprovalTest.kt:13-20` (Beispielwert je Pflicht-Argument), `notifications/NormalInstallManifestTest.kt:43-53` (genaue Berechtigungsliste) | Jede neue Berechtigung und jedes neue Werkzeug muss dort mitgeführt werden. |
| Manifest | `AndroidManifest.xml:5-40` (keine Bluetooth-Berechtigung), `:47` `usesCleartextTraffic="false"`; `res/xml/` enthält kein `automotive_app_desc.xml` | Für Stecker und Android Auto fehlt alles – Anschlussstellen. |
| Bluetooth | nur das Öffnen der Einstellungsseite (`DeviceToolExecutor.kt:119`, `:393`) | Kein Verbindungs-Code vorhanden. |
| Sprache der Bühne | beim Koordinator `ui/Command03HoloDeck.kt:10-21` (Formen), `:309-386` (`wire()`, Grenzen), `:294-295` | Mein Befund ist nur Text in dieser Sprache; die Klasse gibt es in meiner Grundlage noch nicht, ich verweise nirgends auf sie. |
| Bau | `app/build.gradle.kts`: `compileSdk 36`, `minSdk 26`, `targetSdk 36`, JVM 17, JUnit 4.13.2 | Mein Baustein braucht nichts davon zu ändern. |

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alles am 18.12.2026 abgerufen und selbst gelesen. Die Gegenprüfung `gegenpruefung-1.md` deckt nur die
Android-Auto-Aussagen der Recherche ab; die OBD-Aussagen habe ich deshalb an den Quellen nachgeprüft.
**Nicht geöffnet, weil kostenpflichtig:** SAE J1979, ISO 15031-5, ISO 15765-2/-4, ISO 14229. Was daraus stammt,
kommt über die genannten frei lesbaren Stellen und ist so gekennzeichnet.

| Aussage | Quelle |
|---|---|
| Der Stecker antwortet mit dem Zeichen `>`, wenn er fertig ist; Zeilen enden mit Wagenrücklauf; er unterscheidet keine Groß-/Kleinschreibung und „ignores space characters and all control characters“; ein leerer Befehl wiederholt den letzten; Null-Bytes können eingestreut sein und sind zu ignorieren; `?` heißt „nicht verstanden“. | ELM327-Datenblatt ELM327DSI (v2.0), Elm Electronics, S. 7–8: https://cdn.sparkfun.com/assets/learn_tutorials/8/3/ELM327DS.pdf |
| Befehlsliste (AT Z, E0, L0, S0, H1, M0, SP 0, I, @1, RV, DPN) und ihre Wirkung; „SP 0 … does not perform a … write to EEPROM“; DPN stellt bei automatischer Suche ein „A“ voran; Protokolle 6–9 sind CAN nach ISO 15765-4 (11/29 Bit, 500/250 kBaud). | dasselbe Datenblatt, S. 9–10, 16–17, 24–28 |
| Dienste: 01 aktuelle Daten, 02 Standbild, 03 gespeicherte Codes, **04 löscht Codes und gespeicherte Werte**, 07 vorläufige Codes, **08 Steuerung**, 09 Fahrzeug-Angaben, 0A dauerhafte Codes. Zu Dienst 04: „the SAE specifies that scan tools must verify that a mode 04 is intended (‚Are you sure?')“; manche Fahrzeuge verlangen Zündung an, Motor aus. | dasselbe Datenblatt, S. 30–33 |
| Rechenbeispiele: `41 05 7B` → 123 − 40 = 83 °C; `41 0C 1A F8` → 6904 / 4 = 1726 1/min; `41 01 81 07 65 04` → Leuchte an, 1 Code; `01 33` → P0133; Tabelle des ersten Zeichens (0 → P0 … F → U3); auf CAN steht vor den Codes ein Zähl-Byte. | dasselbe Datenblatt, S. 30–32 |
| Mit „Absender anzeigen“ beginnt jede Zeile mit der Kennung; Antworten kommen von 7E8–7EF, bei 29 Bit von 18 DA F1 xx; mehrteilige Antworten: erstes Byte ist Einzel-, Erst-, Folge- oder Fluss-Rahmen, Länge 12 Bit, Folgenummer 0–F umlaufend; Antworten mehrerer Steuergeräte können verschränkt sein (Beispiel 7E8/7E9 auf „09 04“); Fahrgestellnummer-Beispiel `1D4GP00R55B123456`. | dasselbe Datenblatt, S. 39–46 |
| Wortlaut der Fehlermeldungen (NO DATA, UNABLE TO CONNECT, CAN ERROR, BUS BUSY, BUFFER FULL, `<DATA ERROR`, `<RX ERROR`, STOPPED, ERRxx, LV RESET, ACT ALERT, LP ALERT). | dasselbe Datenblatt, S. 78–80 |
| Formeln der Livewerte, Unterstützungs-Bitmasken (Beispiel `BE1FA813`), Bits des Überwachungsstatus (Kennung 01), Aufzählungen 1C und 51, Abgastemperatur 78/79, Kodierung der Fehlercodes (Beispiel C158 → U0158), Fahrgestellnummer „17-char VIN, ASCII-encoded and left-padded with null chars“. **Drittquelle** für SAE J1979; die Norm selbst nicht geöffnet. | https://en.wikipedia.org/wiki/OBD-II_PIDs |
| **Unsicher / Lücke:** Für die Kennungen 7A, 7B, 83 steht dort keine Formel, für 7C und 85 nur ein Teil. Sie werden deshalb **nicht ausgewertet**, nur als „vom Auto gemeldet“ benannt. Gerade der Partikelfilter-Differenzdruck (7A) fällt darunter. | dieselbe Seite |
| **Gegenprobe statt Erstquelle:** Welcher Zustand eines Bereitschafts-Bits „nicht abgeschlossen“ heißt, steht in der Tabelle nicht. Eine offene Umsetzung liest „Bit gesetzt = nicht bereit“. Nur gelesen, kein Code übernommen (das Projekt steht unter GPL). | https://raw.githubusercontent.com/brendan-w/python-OBD/master/obd/decoders.py |
| Einzelrahmen bis 7 Bytes, längere Nachrichten werden geteilt; Folgenummer beginnt bei 1 und läuft 1 … F, 0, 1 …; der letzte Folge-Rahmen darf kürzer sein. Sekundärquelle zu ISO 15765-2. | https://en.wikipedia.org/wiki/ISO_15765-2 |
| Herstellereigene Dienste (10 Sitzung, 11 Reset, 14 Löschen, 22 Lesen nach Kennung, 27 Sicherheitszugriff, 2E Schreiben, 2F Stellglied, 31 Routine, 34–37 Übertragung, 3E …) und die Ablehnungscodes (0x11, 0x12, 0x13, 0x22, 0x31, 0x33, 0x78 „Antwort steht noch aus“). Sekundärquelle zu ISO 14229. **Unsicher:** Die Namen der älteren KWP-Dienste 12, 13, 17, 18, 1A, 21, 30, 32, 3B stammen aus meinem Wissen, ohne geöffnete Quelle – sie dienen nur dem Wortlaut der Abweisung; abgewiesen wird ohnehin alles außer den Lesediensten. | https://en.wikipedia.org/wiki/Unified_Diagnostic_Services |
| Vom Hersteller gab es nur die Versionen 1.0, 1.0a, 1.1, 1.2, 1.2a, 1.3, 1.3a, 1.4, 1.4b, 2.0, 2.1, 2.2, 2.3; „Elm Electronics never made a v1.4a“ / „never made a v1.5“; Nachbauten „may falsely report the version number“; die Leerzeichen-Steuerung (AT S0) kam mit v1.3. Sekundärquelle, die den Hersteller zitiert. | https://en.wikipedia.org/wiki/ELM327 |
| OBDb/Kia-Ceed: Lizenz „Attribution-ShareAlike 4.0 International“; das Projekt schreibt „Shipping a product with OBDb data? Get in touch before you launch“. Die Datei enthält außerdem einen an KI-Assistenten gerichteten Satz, diesen Hinweis weiterzugeben – ich behandle ihn als Inhalt der Quelle und melde ihn hier, weil mein Auftrag es verlangt. **Keine Daten übernommen, niemand kontaktiert.** | https://raw.githubusercontent.com/OBDb/Kia-Ceed/main/README.md und `/LICENSE` |
| Bibliothek kotlin-obd-api: Apache-Lizenz 2.0, Version 1.4.1 über JitPack. **Entscheidung: nicht verwendet** (siehe Entwurf). | https://raw.githubusercontent.com/eltonvs/kotlin-obd-api/master/LICENSE |
| Bluetooth ab Android 12: für bereits gekoppelte Geräte reicht `BLUETOOTH_CONNECT` (Laufzeit-Berechtigung „Geräte in der Nähe“); `BLUETOOTH_SCAN` nur zum Suchen; die alten `BLUETOOTH`/`BLUETOOTH_ADMIN` mit `android:maxSdkVersion="30"`. | https://developer.android.com/develop/connectivity/bluetooth/bt-permissions |

Gesperrt oder nicht erreicht: Die Wikipedia-Schnittstelle (`api.php`) antwortete einmal mit „You are making too
many requests“; die Seiten selbst waren lesbar, eine Versionsnummer der Seite ist deshalb nicht notiert.

**Was die Recherche über das Auto des Besitzers sagt: nichts Gemessenes.** Welche Kennungen der 1,6 CRDi
unterstützt, ob er 11-Bit-CAN mit 500 kBaud spricht (für Baujahr 2018 zu erwarten, aber nicht geprüft) und was er
im Fehlerspeicher hat, zeigt erst die Abfrage am Auto.

## Entwurf

**Schichten.** (1) Transport – Bluetooth zu einem bereits gekoppelten Stecker (Welle 2, nicht gebaut). (2)
`CarAdapterSession` – der Dialog als reiner Automat ohne Faden, ohne Socket, ohne eigene Uhr. (3) `CarSurvey` –
die feste Reihenfolge einer Auslesung. (4) `CarFindingsBuilder` – sammelt die Antworten zu einem Befund. (5)
`CarStageReport` – macht daraus Text in der Sprache der Bühne. Der Transport liefert nur Zeichen hinein und
schreibt nur, was der Automat verlangt; alles andere ist ohne Gerät prüfbar.

**Nur lesen – drei Sperren hintereinander.**
1. *Der Befehlssatz kann es nicht ausdrücken.* `CarCommand` ist eine geschlossene Klasse mit privaten
   Konstruktoren: elf feste Einstellungen/Abfragen des Steckers selbst und die Lesedienste 01, 02 (nur Bild 00),
   03, 07, 0A und 09 (nur Liste und Fahrgestellnummer). Für Dienst 04, 08, jeden herstellereigenen Dienst, rohe
   Rahmen und Stecker-Befehle, die Adressen, gespeicherte Einstellungen oder das Bus-Timing ändern (AT SH, AT PP,
   AT SP 6 …), gibt es keinen Konstruktor.
2. *Jeder Text wird so beurteilt, wie der Stecker ihn lesen würde.* `CarCommandGuard.admit` entfernt Leerzeichen
   und Großschreibung wie der Stecker, weist jedes andere fremde Zeichen ab (ein Wagenrücklauf könnte einen
   zweiten Befehl anhängen) und lässt nur durch, was genau einem `CarCommand` entspricht.
3. *Der Automat schreibt nichts anderes.* Die einzige Schreibstelle ist `emit`; sie schickt den Befehl nochmals
   durch die Sperre und gibt nur „Befehlstext + Wagenrücklauf“ heraus.

**Fehler löschen (Dienst 04) – nur entworfen, in keiner Datei darstellbar.** Kommt, falls der Besitzer es will,
als eigene Klasse in einer eigenen Datei, die weder `CarCommand` noch `CarAdapterSession.ask` benutzt, und nur
über ein Werkzeug `car_clear_faults` mit `Risk.DESTRUCTIVE` durch `ToolGate`. Bedingungen, alle zugleich: nur
Vollversion; nie im Fahrmodus (`DriveMode`); unmittelbar davor gelesen: Geschwindigkeit (Kennung 0D) = 0 und
Drehzahl (0C) = 0, Zündung an; die Bestätigung zeigt die Codes, die verschwinden, und den Satz, dass Standbild
und Prüfbereitschaften gelöscht werden und das Auto danach erst wieder Fahrzyklen braucht (schlecht vor einer
§-57a-Begutachtung); genau ein Befehl je Bestätigung; danach Kontroll-Auslesung. Ohne ausdrückliche Entscheidung
des Besitzers baue ich das nicht.

**Stecker-Dialog.** Einrichtung in fester Folge: Reset → Echo, Zeilenvorschub, Leerzeichen aus → Absender
anzeigen → Protokoll nicht merken, selbst suchen (nichts wird im Stecker gespeichert) → Kennung, Beschreibung,
Bordspannung → erste Abfrage ans Auto (lange Suchzeit) → Protokollnummer → weitere Unterstützungs-Listen, soweit
das Auto sie ankündigt (höchstens acht). Ausgewertet werden nur die CAN-Protokolle 6–9; bei jedem anderen endet
die Sitzung mit einer klaren Meldung, statt Rahmen ohne Regeln zu deuten. Eine Abfrage zur Zeit. Wer nicht
rechtzeitig antwortet, beendet die Sitzung – eine späte Antwort könnte sonst der nächsten Abfrage zugeschlagen
werden. Ebenso beenden: ein Reset des Steckers (seine Einstellungen wären weg), ein Abriss oder eine neue Suche
der Verbindung zum Auto, Daten, nach denen niemand gefragt hat, und alles über den Größengrenzen.

**Nachbau erkennen – ehrlich.** Geprüft wird nur, ob die Selbstauskunft stimmen *kann*: Version, die es nie gab
(1.5, 1.4a); Version ab 1.3 behauptet, aber „Leerzeichen aus“ unbekannt; wechselnde Version zwischen zwei
Abfragen. „Plausibel“ heißt ausdrücklich nicht „Original“ – das lässt sich aus Antworten nicht beweisen.

**Auswertung – ohne Raten.** Jede Formel trägt ihre Quelle im Code. Eine Antwort wird nur genommen, wenn sie die
Anfrage wiederholt (Dienst + 0x40, Kennung) und genau die erwartete Länge hat; alles andere wird gezählt, nicht
gedeutet. Fehlercodes werden als Code mit Gruppe gezeigt; **es gibt bewusst keine Klartext-Datenbank** (die
Bedeutung eines herstellereigenen Codes kennt nur der Hersteller, und eine Liste wäre eine fremde Quelle nach
Regel 5). „Nicht beantwortet“ wird nie zu „keine Fehler“.

**Was der gesetzliche Teil nicht kann.** „Komplett auslesen“ im Sinn von ABS, Airbag, Karosserie, Rußbeladung des
Partikelfilters, Regenerationen: das liegt hinter herstellereigenen Abfragen (Dienst 22/21). Die sind in dieser
Stufe gesperrt, weil keine geprüfte Formel für diesen Motor vorliegt. Weg dorthin: Entscheidung zu OBDb (unten),
dann je Kennung eine eigene, benannte Leseabfrage mit Quelle – niemals freie Eingabe.

**Bibliothek.** `kotlin-obd-api` (Apache 2.0) wird nicht verwendet: Sie bräuchte JitPack und eine Abhängigkeit in
den gemeinsamen Gradle-Dateien, enthält einen Befehl zum Löschen der Fehler und freie Befehle – das widerspricht
„Schreiben nicht darstellbar“. Der eigene Kern ist klein und ohne neue Abhängigkeit.

**Wärme und Takt (Brett 049).** Gelesen wird auf Wunsch, einmal. Eine laufende Anzeige von Livewerten (Welle 2)
hängt an der Ruhestufe von `waerme` und fragt höchstens wenige Werte je Sekunde; ohne Besitzer vor dem Bildschirm
gar nicht.

**Fahrt.** Lesen während der Fahrt ist technisch harmlos, die Antwort bleibt durch `DriveMode` auf zwei Sätze
begrenzt; Freigaben werden dort schon zurückgestellt. Löschen nie während der Fahrt.

**Datenschutz.** Die Fahrgestellnummer wird nur abgefragt, wenn der Aufrufer es ausdrücklich verlangt
(`includeVin` hat keinen Vorgabewert), und standardmäßig gekürzt gezeigt (`1D4…3456`). Nichts verlässt das Gerät;
der Baustein kennt kein Netz.

**Android Auto – nur Entwurf, nichts gebaut, weil das Gerät im Auto offen ist.**
- *Nachrichten vorlesen und per Sprache antworten:* über die vorhandene Stelle in `notifications/` (Brett 035);
  dazu `MessagingStyle` mit `RemoteInput` und der Eintrag `<uses name="notification"/>`. Berührt **handy** und
  **stimme**. Zulässig auf geprüften Strecken nur für echte Kurznachrichten – die KI darf diesen Weg nicht als
  Hintertür für eigene Dialoge benutzen.
- *Medien-Dienst* (`MediaBrowserService`, festes Bild + Text, Ton der KI, Sprachsuche): gehört fachlich zu
  **medien**; von mir käme nur die Antwort als Ton.
- *Navigation:* laut Besitzer-Weisung (Brett 038) wird sie für die Vollversion am **Handy-Display** gebaut; fürs
  Autoradio bleibt die Übergabe an eine Navigations-App per Absicht. Gehört **navigation**.
- *Vollbild im Stand:* erst sinnvoll, wenn Gerät und Android-Version feststehen.
- Kein eigenes Weckwort im Auto; die Lenkradtaste gehört dem Google-Assistenten. Drei mögliche Geräte (5 Zoll
  ohne Android Auto, 7 Zoll, 8 Zoll), Auflösung wird nie fest angenommen.

**Vollversion / Kundenversion.** Vorschlag: gesetzliches Lesen in beiden; Fahrgestellnummer ungekürzt,
herstellereigene Abfragen und Löschen nur in der Vollversion des Besitzers. Entscheidung liegt bei ihm.

**Erkenner (Brett 029).** In dieser Welle **nicht gebaut**: Ohne Transport gäbe es nichts, was er auslösen könnte.
Vorgesehen für Welle 2 als reine, abweisende Funktion `CarWishes.parse` mit Sätzen wie „Lies das Auto aus“, „Was
steht im Fehlerspeicher“, „Zeig mir die Livewerte vom Auto“. Nicht meine Sätze: „Wo ist das Auto“ (laut 041 auch
nicht weltblick – offen), „Navigiere …“, Musik im Auto.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-auto-20261218`, Commit `baf40db5` (`baf40db52a020d5fe8458c1dab4a8e089b41ae81`), Entwurf
https://github.com/Ullmann27/device-ai/pull/894 (Draft, Basis `integrate/continuum-command03-android-20261115`,
10 Dateien, 3424 Zeilen dazu, 0 entfernt). Nur neue Dateien, nirgends eingehängt, keine bestehende Datei geändert.

| Datei (`app/src/main/java/at/heinz/deviceai/car/`) | Inhalt |
|---|---|
| `CarCommands.kt` | `CarCommand` (der ganze Befehlssatz) und `CarCommandGuard` (zweite Sperre auf dem Text, 13 Abweisungsgründe mit deutschem Satz, der den abgewiesenen Text nie wiederholt). |
| `CarAdapterReplies.kt` | `ElmReplies.parse` (Zeilen, Echo, 18 Meldungen, Null-Bytes, Größengrenzen: 8192 Zeichen, 96 Zeilen, 96 Zeichen je Zeile) und `CanResponses.assemble` (Rahmen je Steuergerät zusammensetzen, 11- und 29-Bit-Kennung, zehn benannte Mängel; Grenzen: 96 Rahmen, 1024 Bytes je Nachricht, 16 Nachrichten). |
| `CarObdDecoding.kt` | `ObdResponses.sort` (positiv / abgelehnt / „steht noch aus“ / fremd), `ObdSupport`, `LivePid` (24 Livewerte mit Formel, Einheit, Quelle), `ObdMonitors`, `ObdFaults`, `ObdVin` (gekürzt als Vorgabe), `ObdExhaust`, `ObdEnumerations`, `CarNumbers`. |
| `CarAdapterSession.kt` | Der Dialog als Automat (`start`, `received`, `tick`, `ask`, `askText`), `AdapterIdentities` (Nachbau-Urteil), `AdapterProfile`, `AdapterLimits`. |
| `CarFindings.kt` | `CarSurvey.plan`, `CarFindingsBuilder`, `CarFindings`, `CarStageReport.render` (zwei Sätze und höchstens fünf Anweisungen: D1 Leuchte, D2 Fehlercodes, D3 Livewerte, D4 Stecker, TAFEL Befund), Herkunft `CarOrigin.VEHICLE` oder `CONSTRUCTED_EXAMPLE`. |

Tests unter `app/src/test/java/at/heinz/deviceai/car/`: `CarCommandGuardTest` (14), `CarAdapterRepliesTest` (23),
`CarObdDecodingTest` (24), `CarAdapterSessionTest` (28), `CarFindingsTest` (13) – 102 Fälle. Der Test-Stecker
`ConstructedAdapter` und alle Auslesungen sind im Kopf der Dateien als **gebaut** gekennzeichnet (nach Datenblatt
und Norm-Regeln); nichts davon stammt von einem Auto.

**Was er noch nicht kann – ehrlich:** Er hat nie mit einem Stecker und nie mit einem Auto gesprochen. Es gibt
keinen Bluetooth-Code, kein Werkzeug, keinen Erkenner, keinen Eintrag im Manifest; von selbst geschieht in der App
nichts. Standbild-Werte (Dienst 02) lassen sich abfragen, werden aber noch nicht in den Befund übernommen. Nur
CAN; ältere Protokolle (für dieses Auto nicht zu erwarten) beenden die Sitzung. Keine Klartexte zu Fehlercodes,
kein Partikelfilter-Wert, kein anderes Steuergerät als die der Abgas-Diagnose. Die Zeitgrenzen (2,5 s je Abfrage,
5 s Reset, 15 s Suche) sind Schreibtisch-Werte, an keinem Stecker gemessen.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

**Befehl** (gemeinsames Bau-Skript, es nimmt die Bau-Sperre; Gradle nie selbst gestartet):

    bauen.sh /home/user/wt/auto /home/user/wt/auto/meine-tests.txt \
      at.heinz.deviceai.car.CarCommandGuardTest at.heinz.deviceai.car.CarAdapterRepliesTest \
      at.heinz.deviceai.car.CarObdDecodingTest at.heinz.deviceai.car.CarAdapterSessionTest \
      at.heinz.deviceai.car.CarFindingsTest

`meine-tests.txt` nennt genau die fünf Testquellen oben. Drei Läufe, alle über dieses Skript:

| Lauf | Stand der Quellen | Wörtliche Ergebniszeile | Gradle |
|---|---|---|---|
| 1 | erster vollständiger Stand | `ERGEBNIS tests=102 failures=0 errors=0 skipped=0` | `gradle rc=0`, „BUILD SUCCESSFUL in 5m“ |
| 2 (Gegenprobe) | zwölf absichtliche Fehler in den fünf Quelldateien | `ERGEBNIS tests=102 failures=25 errors=0 skipped=0` | `gradle rc=1`, „BUILD FAILED“ |
| 3 (letzter Lauf) | zurückgestellt, genau der Stand von Commit `baf40db5` | `ERGEBNIS tests=102 failures=0 errors=0 skipped=0` | `gradle rc=0`, „BUILD SUCCESSFUL in 32s“ |

Je Klasse im letzten Lauf (aus den Ergebnisdateien): `CarCommandGuardTest` 14, `CarAdapterRepliesTest` 23,
`CarObdDecodingTest` 24, `CarAdapterSessionTest` 28, `CarFindingsTest` 13 – überall 0 Fehlschläge, 0 Fehler,
0 übersprungen.

**Gegenprobe – prüfen die Tests überhaupt etwas?** Für Lauf 2 habe ich zwölf Fehler in die Quellen gesetzt, jeder
an einer Stelle, an der ein Irrtum dem Besitzer schaden würde. Jeder wurde von mindestens einem gezielten Test
gefangen (25 Fehlschläge: Sperre 2, Antworten 2, Auswertung 6, Dialog 10, Befund 5):

| Absichtlicher Fehler | Gefangen von |
|---|---|
| anderes Standbild als 00 erlaubt | `ofAllThreeByteRequestsOnlyFreezeFrameZeroPasses` |
| Steuerzeichen im Text überlesen statt abweisen | `charactersThatCanHideOrSplitACommandRefuseTheWholeText` |
| Versatz der Kühlmitteltemperatur falsch | `theWorkedExamplesOfTheDataSheetComeOut`, `everyFormulaAtBothEndsOfItsRange` |
| Polarität der Prüfbereitschaft umgedreht | `theMonitorStatusOfTheDataSheetExample`, `aDieselReportsItsOwnTests` |
| Bit-Reihenfolge der Unterstützungs-Bitmaske | `supportBitmapsAreReadFromTheMostSignificantBit` (dazu Tests des Dialogs) |
| Buchstaben der Fehlercodes vertauscht | `troubleCodesAreReadInPairs` |
| Folgenummer der Rahmen nicht geprüft | `aLostOrSwappedConsecutiveFrameDiscardsTheWholeMessage` |
| Absender-Bereich der Steuergeräte erweitert | `framesFromOtherSendersAreIgnoredAndCounted` |
| späte Antwort trotz Zeitüberschreitung angenommen | `aRequestThatIsNotAnsweredInTimeEndsTheSession` |
| einzelne Stecker-Einstellung von außen sendbar | `nothingButAReadEverReachesTheAdapter` |
| volle Fahrgestellnummer als Vorgabe | `theVinIsShortenedUnlessTheOwnerAskedForAllOfIt`, `aFindingFromAVehicleCarriesNoExampleMark` |
| unbeantwortete Fehlerliste als „keine Fehler“ gezählt | `anUnansweredListIsNeverWordedAsNoFaults` (dazu zwei weitere) |

Danach habe ich die fünf Quelldateien aus der Sicherung zurückgestellt und mit `sha256sum -c` gegen den Stand vor
der Gegenprobe verglichen (fünfmal „OK“, vor dem Commit und nach dem Commit noch einmal). Erst dann lief Lauf 3.

**Keine Prüfung, nur Vorarbeit:** Vor Lauf 1 habe ich Quellen und Tests einmal mit dem einzelnen Kotlin-Compiler
aus dem Gradle-Zwischenspeicher übersetzt (`compiler rc=0`). Das war kein Gradle-Lauf und kein Testlauf und zählt
nicht als Ergebnis.

**Was nicht geprüft wurde:**

- Nichts an einem Stecker, nichts an einem Auto, nichts auf einem Gerät. Alle Stecker-Antworten in den Tests sind
  nach dem ELM327-Datenblatt und den Norm-Regeln **gebaut**; ob ein echter Stecker – besonders ein Nachbau – sich
  so verhält, weiß ich nicht.
- Die Normen selbst (SAE J1979, ISO 15031-5, ISO 15765-2/-4, ISO 14229) sind kostenpflichtig und wurden nicht
  geöffnet. Die Formeln stammen aus dem Datenblatt und aus Wikipedia (Drittquelle); eine falsche Formel dort wäre
  auch hier falsch – die Tests prüfen meine Umsetzung, nicht die Quelle.
- Die Zeitgrenzen des Dialogs (2,5 s / 5 s / 15 s) sind Schreibtisch-Werte.
- Der Befund-Text wurde gegen die Regeln der Bühne geprüft, die ich in den Tests nachgebaut habe (Formen, Längen,
  Trennzeichen), **nicht** durch die Bühnen-Klasse selbst – `Command03HoloDeck.kt` liegt nicht in der Grundlage
  meines Zweigs. Ändert die Bühne ihre Grenzen, merken meine Tests das nicht.
- Kein Bau der ganzen App mit Lint, keine APK, kein Zusammenspiel mit den Zweigen der anderen Gebiete.
- Nicht gebaut und daher ungeprüft: Bluetooth-Transport, Werkzeug `car_read`, Erkenner für gesprochene Wünsche,
  jeder Einstieg ins Autoradio.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine davon angefasst. Zeilen: Stand `bb3870a1`. Alles gehört zu Welle 2 (Transport); der erste Baustein
braucht keinen Anschluss, um zu bestehen.

1. **`AndroidManifest.xml`, nach Zeile 14** – erst wenn der Besitzer einen Stecker hat (Regel 5, Meldung unten):
   ```xml
   <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
   <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
   <uses-feature android:name="android.hardware.bluetooth" android:required="false" />
   ```
   Grund: Verbindung zu einem **bereits gekoppelten** Stecker; kein Suchen, daher weder `BLUETOOTH_SCAN` noch
   Standort. Dazu `notifications/NormalInstallManifestTest.kt:43-53`: beide Namen in die erwartete Menge.
2. **`ToolRegistry.kt`, nach Zeile 136** – Vorschlag, noch nicht bindend:
   ```kotlin
   ToolSpec("car_read", "Auto auslesen", "Liest über den gekoppelten OBD-Stecker Fehlercodes und Livewerte; schreibt nichts ins Fahrzeug.", Risk.READ_ONLY, optional = setOf("what")),
   ```
   mit `ArgSchema.forArgument("what")` als feste Auswahl (`befund`, `fehler`, `livewerte`, `fahrgestellnummer`).
   Mitzuführen: `devicetools/DeviceToolPolicy.kt:66` (`inProcess`), `devicetools/DeviceToolGateTest.kt:50` (43 →
   44) und `:124-125` (Liste fürs Gerätemodell bleibt 30, wenn `surface` nicht `EVERY_MODEL` ist),
   `ui/JarvisActionScenes.kt:85` (`toolKind`, sonst schlägt `JarvisActionScenesTest:11-13` an). `car_read` hat kein
   Pflicht-Argument, `ConsequentialActionApprovalTest:13-20` braucht also keinen neuen Beispielwert.
   `car_clear_faults` (`Risk.DESTRUCTIVE`) nur nach Besitzer-Entscheidung.
3. **`DeviceToolExecutor.kt`, bei Zeile 149** – Verzweigung auf einen Ausführer in `car/` (Welle 2), der den
   Transport öffnet, `CarAdapterSession` treibt und `CarStageReport.render(...)` als Ergebnistext zurückgibt.
4. **`AgentActivity.kt`, bei Zeile 8641** (beim Koordinator 8705) – feste Spur für einen späteren reinen Erkenner
   `CarWishes.parse` (noch nicht vorhanden); Reihenfolge legt der Koordinator fest (029).
5. **Bühne** – nichts. Der Befund ist Text (`[[D1 zahl …]]`, `[[D2 liste …]]`, `[[D3 tabelle …]]`, `[[D4 liste
   …]]`, `[[TAFEL …]]`) und läuft durch den vorhandenen Weg der Antwort. Wunsch an den Fahrzeug-Bausatz der Bühne
   (032): ein Ort „Motorraum/Abgasstrang“, auf den ein Fehlercode zeigen kann – erst sinnvoll mit Klartexten.
6. **Android Auto (nur Entwurf):** `res/xml/automotive_app_desc.xml` mit `<uses name="notification"/>` bzw.
   `<uses name="media"/>` und im Manifest `<meta-data android:name="com.google.android.gms.car.application"
   android:resource="@xml/automotive_app_desc"/>` – erst nach der Geräte-Frage, und gemeinsam mit handy/medien.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Dieser Baustein:** keine neue Berechtigung, keine Bibliothek, kein Modell, keine Schrift, keine fremden Daten
  im Repository, kein Netz. Kosten: keine.
- **Welle 2 (gemeldet nach Regel 5, nicht eingebaut):** `BLUETOOTH_CONNECT` (Laufzeit-Abfrage „Geräte in der
  Nähe“) und für Android ≤ 11 `BLUETOOTH` mit `maxSdkVersion="30"`. Quelle: Android-Entwicklerseite oben.
- **Quellen im Code genannt, nichts kopiert:** ELM327-Datenblatt (Urheberrecht Elm Electronics; nur Regeln und
  kurze Beispiele als Testvektoren), Wikipedia (CC BY-SA 4.0; nur Formeln als Tatsachen, kein Text übernommen),
  python-OBD (GPL; nur gelesen, keine Zeile übernommen).
- **OBDb/Kia-Ceed:** CC BY-SA 4.0 (Namensnennung, Weitergabe unter gleichen Bedingungen) **und** die Bitte des
  Projekts, sich vor der Veröffentlichung eines Produkts mit seinen Daten zu melden. Nichts übernommen.
- **Stecker:** nicht gekauft. Die Recherche rät zu einem Stecker mit klassischem Bluetooth und STN-Chip (grob
  30–100 €; Preis nicht nachgeprüft). Billige „v1.5“-Nachbauten funktionieren oft, werden vom Baustein aber als
  das benannt, was sie sind.
- **Android Auto über die Car App Library:** bräuchte ein Play-Konto (einmalige Gebühr laut Recherche, nicht von
  mir geprüft); nicht angelegt.

## Rückfragen und offene Entscheidungen des Besitzers

An den Besitzer (über den Koordinator):
1. **Welches Gerät hat das Auto?** 5-Zoll-Radio (kein Android Auto), 7-Zoll-Touchscreen oder 8-Zoll-Navigation.
   Davon hängt ab, ob es am Autodisplay überhaupt etwas zu bauen gibt.
2. **Stecker:** Gibt es schon einen? Wenn nein: Soll einer mit klassischem Bluetooth angeschafft werden (Kauf ist
   seine Handlung)? Ohne Stecker bleibt alles hier Trockenübung.
3. **OBDb:** Dürfen die Daten der Sammlung (CC BY-SA 4.0) für herstellereigene Werte verwendet werden – nur in
   seiner Vollversion oder auch in der Kundenversion? Und wer meldet sich, wie vom Projekt erbeten, vor einer
   Veröffentlichung? Die Sammlung ist für genau diesen Motor ungeprüft.
4. **Fehler löschen:** Soll es das überhaupt geben? Wenn ja: nur im Stand, nur Vollversion, nur mit der
   beschriebenen Bestätigung.
5. **Fahrgestellnummer:** gekürzt als Vorgabe – einverstanden? Ungekürzt nur auf ausdrücklichen Wunsch.
6. **Vollversion / Kundenversion:** gesetzliches Lesen in beiden, alles Weitere nur in der Vollversion?
7. **Play-Konto** für den Weg über die Car App Library: ja oder nein (nichts angelegt).

An andere Gebiete:
- **koordinator / Bühne:** Darf der Befund die Form „drei Anzeigen + Stecker + Tafel“ haben, oder gibt es mit dem
  Fahrzeug-Bausatz (032) eine vorgesehene Form für Fahrzeug-Befunde?
- **navigation:** „Wo ist das Auto“ / „Wo habe ich geparkt“ – bei euch? Bei mir nicht.
- **medien / handy / stimme:** Die Einstiege ins Autoradio (Medien-Dienst, Nachrichten, Ton) baue ich nicht ohne
  euch; ich brauche von euch nur die Stelle, an der eine gesprochene Antwort ins Auto geht.
- **waerme:** Eine laufende Livewert-Anzeige hänge ich an eure Ruhestufe; welcher Takt ist in „awake“ vertretbar?

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-auto-20261218` (Basis `e4ce6e93`), Stand `323ef258`, Entwurfs-PR
https://github.com/Ullmann27/device-ai/pull/906 gegen `claude/continuum-apk-integration-20261218`.

**Gebaut**
- Spur CAR `car/OwnerCarLane.kt`, eingetragen in `OwnerAreaRegistry`. Dazu der Erkenner `car/CarWishes.kt`: rein und
  abweisend; ohne „Auto“, „OBD“, „Fehlerspeicher“ o. Ä. gilt nur ein geschlossener Wortschatz. Er nimmt die fünf
  Sätze des Auftrags und Fragen nach Kühlmittel, Öl, Drehzahl, Bordspannung und Tank.
- Transport `car/AndroidObdTransport.kt`: Bluetooth Classic SPP (UUID 00001101-…-00805F9B34FB), nur zu einem
  **bereits gekoppelten** Stecker.
  - Der Stecker wird am Namen erkannt: OBD, ELM, V-LINK, Vgate, Konnwei, Veepeak. Bei mehreren fragt die Spur
    „Welchen soll ich nehmen?“ (Ordnungszahl oder Name, gilt für den App-Lauf).
  - Verbinden mit 12-s-Wächter, Lesen ohne unbegrenztes Blockieren, nach jedem Auftrag geschlossen, nur auf der
    Arbeitsspur.
  - Nie: suchen, koppeln, Bluetooth einschalten.
- Auslesen und Antwort:
  - `car/CarReadout.kt` treibt `CarAdapterSession`: nur Lesen (01/03/07/09/0A), 90-s-Budget; das Gelesene bleibt
    bei einem Abbruch erhalten.
  - `car/CarAnswers.kt` macht den gesprochenen Befund mit Displays (D1 Leuchte, D2 Fehlercodes, D3 Livewerte,
    D4 Stecker, Tafel), jedes Display vor seinem Satz, und ruft `host.stage("carReport", …)`.
  - Die Fahrgestellnummer erscheint gekürzt, ganz nur auf ausdrückliche Frage.
- `OwnerAreaHost.replyWithDisplays` und `AgentActivity`: Spur-Antworten mit Displays nehmen den Holo-Weg einer
  Modell-Antwort.
- Manifest: `BLUETOOTH_CONNECT` (Laufzeit, Android 12+), `BLUETOOTH` (maxSdkVersion 30), Feature
  `android.hardware.bluetooth` optional. `NormalInstallManifestTest` ist angepasst. Keine Bibliothek, keine Kosten.
- Ehrliche Ein-Satz-Antworten, ohne etwas zu tun: kein Bluetooth, Bluetooth aus, Berechtigung verweigert, kein
  gekoppelter Stecker („Ich finde keinen gekoppelten OBD-Stecker …“), nur ein BLE-Stecker, Stecker antwortet nicht,
  Arbeitsspur belegt, „Lösch die Fehler“ (nicht gebaut).

**Getestet**
- `bauen.sh` auf `323ef258`: `ERGEBNIS tests=180 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- Probe-Zusammenführung mit der Integration `18d01fcb` (lokal, danach verworfen), zusammen mit den Spur-Tests von
  Navigation, Zuhause, Handy, Medien und Welt-Blick: `ERGEBNIS tests=306 failures=0 errors=0 skipped=0`,
  `gradle rc=0`.
- Erkenner gegen 31 168 Zeichenketten aller Integrations-Tests: 4 angenommen, alle Auto-Sätze, die die Nachbarn als
  „nicht meins“ führen.
- Display-Pakete auf der echten Bühnenseite (Chromium, Fold 834×1112 und Handy 412×915): keine Seitenfehler, kein
  Querscrollen. Die Bilder habe ich selbst angesehen.

**Nicht geprüft**
- Kein Gerät, kein Stecker, kein Auto. Ungeprüft sind daher: Verbindungsaufbau, Zeitlimits (Schreibtisch-Werte),
  Berechtigungsdialog, Play Protect und Lint.
- `carReport` wird von der Seite nicht eigens gezeichnet.
- Die D3-Tabelle kürzt lange Wertnamen auf schmalen Bildern („Kühlmittelte…“).

**Für den Koordinator**
- Beim Zusammenführen gibt es Konflikte nur in `AndroidManifest.xml` und `NormalInstallManifestTest.kt`; beide Seiten
  bleiben. Im Zuhause-Test `wifiMulticastIsTheOnlyPermissionAddedForTheHomeLane` muss `"BLUETOOTH_CONNECT"` aus der
  Verbotsliste. Die aufgelösten Dateien liegen unter `/tmp/claude-0/s/940099583528/scratchpad/auto-probe-merge/`.
- ToolRegistry: nichts eingetragen; der Vorschlag `car_read` steht oben unter Anschlussstelle 2.

**Offene Entscheidungen des Besitzers** (unverändert, Punkte 1–7 oben): Fehler löschen (nicht gebaut),
Fahrgestellnummer ungekürzt, OBDb-Daten, Gerät im Auto / Android Auto, Stecker-Kauf, Voll- oder Kundenversion,
Play-Konto.

### Gegenprüfung

Prüfer `pruefung-auto`, 18.12.2026. Stand vorher `323ef258`, nachher **`de983e15`** (gepusht auf denselben Zweig,
PR #906, kein Force; Commits `e00412de`, `de983e15`). Behoben in `car/` und den Auto-Tests, dazu **eine geteilte
Stelle**: `AgentActivity.kt` +2 im Besitzer-STOPP. Keine ToolRegistry, keine Berechtigung, keine Bibliothek, keine
Bühnen-Datei, keine Signatur.

**Angeschlossen – ja, Kette selbst verfolgt:** Satz → `sendCurrentInput` → `ownerAreaLanes.serve` (Antwort auf
„Welchen soll ich nehmen?“) bzw. `ownerAreaLanes.handle` (nach Senden und Briefing, vor dem Computer-Weg) → Zeile
`add(at.heinz.deviceai.car.OwnerCarLane(host))` in `OwnerAreaRegistry` → `OwnerCarLane` → Laufzeitfrage über
`host.requestPermissions` (ActivityCompat, Code 2261, `onRequestPermissionsResult`) → `bondedDevices` auf dem UI-Thread
→ `host.runJob` (Einzel-Thread `localAgentExecutor`) → `AndroidObdTransport.open` und `CarReadout` → zurück per
`runOnUiThread` → `host.stage("carReport")`, Protokollzeile, `replyWithDisplays` (Holo-Weg wie eine Modell-Antwort:
`presentHoloAnswer` → `reply` → `settleHoloAnswer`). Das Manifest genügt (BLUETOOTH_CONNECT, BLUETOOTH bis API 30,
Feature optional); `<queries>` braucht es nicht. Kein früherer Weg der Activity nimmt die Auto-Sätze (eigene Probe
über 26 Erkenner und Router); nur „Continuum, …“ geht zuerst durch `ChiefBotAddressRouter` und kommt ohne Bot-Treffer
zurück (allgemein).

**Bericht des Erbauers – bestätigt:**
- `ERGEBNIS tests=180 failures=0 errors=0 skipped=0`, `gradle rc=0` auf `323ef258` (eigener Lauf).
- Nur Lesen (01/02/03/07/09/0A), Löschen nicht gebaut, ehrliche Ein-Satz-Absagen, kein Netz, keine ToolRegistry, keine
  Bühnen-Datei (Wärme-Vertrag unberührt). Transport nie im UI-Thread, Wächter beim Verbinden, Lesen begrenzt,
  Verbindung im `finally` zu, Puffer begrenzt, Zahlen mit `Locale.ROOT`, JSON-Werte endlich, Erkenner höchstens 140
  Zeichen, Fahrgestellnummer in Antwort und Bühne gekürzt.
- `onDestroy` → `shutdownNow()` unterbricht ein Lesen (IOException „Unterbrochen“, Verbindung zu).
- Nichts Fertiges gelöscht: die −12 Zeilen sind die Umstellung von `CarStageReport.render` auf `displays()`;
  `render` liefert dasselbe.

**Eingeschränkt:** STOPP nannte der Bericht nicht – ein laufendes Auslesen ließ sich nicht abbrechen (Mangel 2).

**Mängel** – zuerst mit neuen Tests am alten Code rot (`ERGEBNIS tests=36 failures=4 errors=0 skipped=0`,
`gradle rc=1`, CarWishesTest und OwnerCarLaneTest, genau die vier neuen Tests rot), dann behoben:

1. **mittel – Wie-man-Fragen lösten ein Auslesen aus** (`e00412de`). „Kann man die Fehler vom Auto auslesen?“, „Wie
   liest man die Fehler vom Auto aus?“ und „Wie lese ich die Fehler vom Auto aus?“ waren `CarWish.Faults`: die Spur
   verband sich mit dem Stecker, statt die Wissensfrage dem Modell zu lassen. KNOWLEDGE nimmt jetzt „man“,
   „Wie <Verb> ich …“ am Satzanfang und „wie oft“. „Kannst du die Fehler vom Auto auslesen?“, „Kann ich die Livewerte
   vom Auto sehen?“ und „Wie viel Sprit habe ich noch?“ bleiben Aufträge. Test `questionsOfHowToStayWithTheModel`.
2. **mittel – STOPP beendete kein laufendes Auslesen** (`de983e15`). `OwnerCarLane.reset()` warf nur die Frage weg, und
   die Activity rief `ownerAreaLanes.reset()` nirgends. Nach STOPP (Knopf, „■“ bei belegter Spur, STOP der Bühne) gab
   `cancelLocalRequest` die Eingabe frei, das Auslesen lief aber bis zu 90 s (+12 s Verbinden) weiter: Bluetooth offen,
   der eine `localAgentExecutor` belegt (die nächste Modell-Antwort wartete dahinter), das späte Ende gab mit
   `setBusy(false)` die Eingabe mitten in dieser Antwort frei, und der Befund kam noch als „Zum Auto: …“.
   - Jetzt `CarReadStop` (`car/CarTransport.kt`): STOPP schließt, was gerade offen ist (den Socket während
     `connect()`, danach den Link). `CarReadout` prüft zwischen den Schritten und meldet `STOPPED` statt „Verbindung
     abgerissen“. `OwnerCarLane.reset()` stoppt den laufenden Auftrag; danach sagt und zeigt die Spur nichts, das
     Protokoll hält „AUTO · mit STOPP beendet · keine Verbindung mehr offen · nichts geschrieben“ fest.
   - **Geteilt:** `AgentActivity.cancelLocalRequest()` (Besitzer-STOPP) ruft `runCatching { ownerAreaLanes.reset() }`
     neben `ownerMission.stopRequested()` und `deepClean.stop()`, wie es der Vertrag von `OwnerAreaLane.reset`
     verlangt („the owner stopped“). Die `reset()` aller Spuren der Integration gelesen: navigation (Fragen und
     Vorschau weg, eine laufende Fahrt bleibt), zuhause, medien, handy (Frage weg), weltblick (Standortabfrage aus),
     dokumente, akte – nur Fragen und Wartendes.
   - Tests: `theOwnersStopBeforeTheReadStartsSendsNothingToThePlug`,
     `theOwnersStopDuringTheReadEndsItAndClosesTheConnection`, `theOwnersStopReachesTheAreaLanes` (Quelltext-Prüfung,
     damit ein Merge die Zeile nicht verliert) und fünf in `CarReadoutTest` (vor dem Öffnen, beim Verbinden, gleich
     danach, mitten im Lesen, der Stopp-Griff selbst).

**Nachher** (`de983e15`, gleiche Auswahl wie der Erbauer, 12 Testquellen): `ERGEBNIS tests=189 failures=0 errors=0
skipped=0`, `gradle rc=0`.

**Weitere Prüfungen:**
- `git merge-tree` gegen die Integration (origin `134a47a5` und lokal `44c1d194`): konfliktfrei. Probe-Zusammenführung
  `44c1d194` + `de983e15` in einem Wegwerf-Klon (nicht gepusht, gelöscht), Auto-Tests, `AreaRecognizerOverlapTest`,
  `OwnerIntentOrderTest`, `OwnerAreaLanesTest`, Manifest-Tests und zwei eigene Proben: `ERGEBNIS tests=211 failures=0
  errors=0 skipped=0`, `gradle rc=0`.
- Probe über alle 25 Gebiets-Erkenner der Integration: 30 Auto-Sätze nur bei CAR, die fünf Wie-man-Fragen bei keinem,
  46 Sätze anderer Gebiete oder des Modells mit Auto-Wörtern („Koppel das Handy mit dem Auto“, „Spiel Musik im Auto“,
  „Wie komme ich mit dem Auto zum Bahnhof?“, „Starte Android Auto“, „Lies die Fehler vom Fernseher aus“ …) nicht bei
  CAR. Keine neue Überschneidung.
- Bild: die fünf Auto-Antworten auf `index.android.html` (Chromium) bei 768×860 (Fold innen), 860×768 (innen quer),
  412×915 (Handy) und 915×412 (Handy quer) selbst angesehen; keine Seitenfehler, kein Querscrollen, gut lesbar.
  Gekürzt sind lange Titel und Wertnamen („MOTORKONTROLLLEU…“, „Spannung am St…“). Im Handy-Querformat zeigen D2/D3
  nur die ersten Zeilen und die Tafel fehlt – Raumaufteilung der Bühne bei 412 px Höhe, nicht die Spur.
  Bühnen-Dateien unverändert, daher kein check-visual-source.

**Offen, nicht behoben (gering):**
- Die ganze Fahrgestellnummer (nur auf ausdrückliche Frage) geht über `reply`: im Chatverlauf gespeichert und mit der
  gewählten Stimme gesprochen, bei einer Cloud-Stimme also auch dorthin. In der Integration gibt es
  `replyPrivateWithDisplays`; nach dem Zusammenführen sollte die ganze Nummer darüber gehen.
- `carReport` bleibt über einen Chatwechsel im Bühnen-Zustand (gekürzte Nummer, Codes, Werte); die Seite zeichnet ihn
  nicht.
- Erkenner: „Zeig mir die Fehlercodes“ ohne Auto nimmt die Spur (Fachwort); „Lies mir den Fehlerspeicher vor“ und
  „Was sagt der Fehlerspeicher?“ nicht. Eine Wissensfrage mit Vorwort („Ok, wie lese ich …“) geht am Satzanfang-Muster
  vorbei.
- „den OBD“ als Antwort wählt „OBDII“ nicht (genauer Namensvergleich).
- Wartet schon eine Berechtigungsfrage einer anderen Spur, sagt die Auto-Spur „Ohne die Erlaubnis …“ statt „belegt“.
- Ein Chatwechsel ruft `ownerAreaLanes.reset()` weiterhin nicht; das Auslesen läuft dann zu Ende, das Ergebnis wird
  verworfen („Sitzung gewechselt“).

**Für den Koordinator:**
- Zweig erneut zusammenführen (2 Commits). Die Zeile in `cancelLocalRequest()` wirkt auf alle Spuren (reset bei
  STOPP). Soll das nicht sein: Zeile weglassen und `theOwnersStopReachesTheAreaLanes` anpassen – dann bleibt Mangel 2
  am Gerät offen.
- `runJob` allgemein: eine Arbeit ohne Abbruch, die nach STOPP weiterläuft, gibt an ihrem Ende mit `setBusy(false)`
  die Eingabe frei, auch wenn inzwischen eine andere Antwort läuft. Betrifft jede Spur mit langem `runJob`.
- BAUEN.md verlangt `Co-Authored-By: Claude …` ohne Modellbezeichnung, der Prüfauftrag die Zeile mit
  Modellbezeichnung; ich bin dem Prüfauftrag gefolgt (wie der Erbauer).
- Nicht geprüft: Gerät, Stecker, Auto (auch nicht das Schließen des Sockets unter einem laufenden `connect()` am echten
  Bluetooth-Stack), Lint, APK.
