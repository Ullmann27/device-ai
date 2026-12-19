# Gebiet: Dokumente, PDF, Präsentationen

## Auftrag des Besitzers

- „Bestmögliche Technik“ für PDFs: hochgrafisch, wie PowerPoint-Präsentationen, mit Diagrammen, sauberen Schriften,
  „tiptop und auf neuestem Stand“.
- Bei juristischen Angelegenheiten ein juristisches Layout mit passenden Schriften und Formulierungen.
- Projektmappen mit Bildern, Diagrammen und Beschreibungen.
- „Speicher es mir in den und den Ordner oder lade es mir in Google Drive hoch“ – Speichern funktioniert schon und
  soll damit verbunden werden.

## Bekannt und Grenzen

- Es gibt bereits Dokument-Funktionen in der App (Dokument-Entwurf der Bühne, Speichern). Erst den Bestand lesen.
- Speichern in Google Drive geht ohne eigenen Schlüssel über den Speicherzugriff von Android (der Besitzer wählt
  den Zielordner; Drive ist dort ein Anbieter). Ob das schon so gelöst ist, prüfen.
- Schriften und Bibliotheken nur mit geklärter Lizenz (z. B. SIL OFL, Apache-2.0); AGPL-Bibliotheken nicht einbauen.
- Österreichische Formvorgaben für Schriftsätze nur aus amtlichen Quellen (RIS, justiz.gv.at) übernehmen, nichts
  erfinden.
- Andere Gebiete geben Inhalte über das Dokument-Modell dieses Gebiets aus; es gibt nur einen PDF-Weg.

## Vorschlag für den ersten Baustein

Ein Dokument-Modell (Titel, Abschnitt, Absatz, Liste, Tabelle, Diagramm, Bild, Zitat, Fundstelle, juristische
Elemente) und daraus erzeugte Seiten in mehreren Vorlagen (Präsentation, Bericht, juristischer Schriftsatz,
Projektmappe) mit Diagrammen als Vektorgrafik. Tests für die Erzeugung; die Seiten mit Chromium als PDF ausgeben
und die Bilder der Seiten selbst kritisch ansehen.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen am 18.12.2026 in `/home/user/device-ai` (nur lesend); alle genannten Dateien sind dort und auf meiner Basis
`origin/integrate/continuum-command03-android-20261115` (bb3870a1) inhaltsgleich, ausgenommen `AgentActivity.kt` – dort
gelten die Zeilennummern meiner Basis. Pfade ab `app/src/main/java/at/heinz/deviceai/`.

- `cognitive/OwnerDeliverable.kt` (139 Zeilen): das heutige „Dokument“ – Datenklasse Z. 12–21 (Art, Titel, Datum,
  Absätze, Quellen `NewsSourceRef`, Vermerk, Zeit), Arten Z. 26–32, Prüfung Z. 34, `plainText` Z. 39, Erzeuger
  `ofDocumentDraft` Z. 59, `ofMailSummary` Z. 83, `ofResearch` Z. 96, `ofReply` Z. 110. Nur Text, keine Tabelle, kein
  Diagramm, kein Bild.
- `cognitive/OwnerDocumentLayout.kt` (116): reines Text-Blockmodell für A4 – 7 Stile Z. 11–19, `TextBlock` Z. 22, A4
  595×842 pt mit Rand 56 Z. 30–38, Grenzen `MAX_SOURCES=40`, `MAX_BODY_CHARACTERS=60_000`, `blocks` Z. 42,
  `paginate` Z. 71.
- `OwnerDocumentPdf.kt` (89): PDF über `android.graphics.pdf.PdfDocument` und `StaticLayout`, nur Systemschrift ohne
  Serifen; `plan` Z. 25, `drawPage` Z. 34, `render` Z. 52. Keine Tabellen, Diagramme, Bilder, eigene Schriften.
- `cognitive/OwnerDocumentDocx.kt` (84): kleinstes gültiges .docx.
- `OwnerDocumentStore.kt` (154): speichert ausschließlich nach `MediaStore.Downloads` – `save` Z. 39, `readBack`
  Z. 77, `open` Z. 104, `composeMail` Z. 115. **Kein** gewählter Ordner, **kein** Drive.
- `devicetools/DeviceDocument.kt` (177): `DeviceDocumentMarkup.parse` Z. 33 (Überschrift / Absatz / Listenpunkt; ein
  nummerierter Punkt behält seine Nummer im Text), `layout` Z. 74, `DeviceDocumentWriter.create` Z. 132 (höchstens
  8 MB).
- `ToolRegistry.kt` Z. 129: Werkzeug `create_document` („Dokument erstellen“, `Risk.CONFIRM`, Argumente title,
  content, format, name).
- `cognitive/OwnerExportCommand.kt` (181): `parse` Z. 70; die Wortliste `foreign` Z. 53–56 enthält „cloud“, „drive“,
  „hochladen“ – ein Auftrag „lade es in Google Drive hoch“ wird damit heute **abgewiesen**.
- `OwnerWorkTools.kt` (638): Gastgeber `renderPdf` Z. 89, `saveDownload` Z. 93, `export` Z. 474.
- `OwnerDocumentDesk.kt` (1169): Gastgeber-Schnittstelle Z. 73–143 (Dokument-Entwurf der Bühne).
- `AgentActivity.kt` (Zeilen meiner Basis): `saveDraft` Z. 3659–3670 nutzt bereits den Speicherdialog von Android
  (`ACTION_CREATE_DOCUMENT`), aber nur für den Entwurf als `text/markdown`; Ergebnis Z. 19800. Übergaben `renderPdf`
  Z. 13148 und Z. 13390, `saveDownload` Z. 13153. Weitere Aufrufe von `ACTION_CREATE_DOCUMENT`: Z. 10036, 10442,
  10639, 16556, 20007 (andere Zwecke).
- `systemintelligence/SystemStorageInspector.kt` Z. 181: `ACTION_OPEN_DOCUMENT_TREE` (Ordnerwahl) ist im Bestand
  schon einmal verwendet.
- `connections/ContinuumConnections.kt` Z. 15 und Z. 147: „Google Drive: noch nicht gebaut“.
- `PdfDocumentIntake.kt` (190): Lesen von PDF (Eingang, nicht Ausgabe). `ui/DocumentBlueprintProjection.kt` (134):
  Darstellung des Dokument-Entwurfs auf der Bühne.
- `cognitive/NewsSelector.kt` Z. 12: `NewsSourceRef(outlet, title, link)` – wird von meiner Brücke übernommen.
- `ui/ContinuumCommand03OriginalStage.kt` Z. 39: die Bühne ist eine WebView – die System-WebView ist also ohnehin
  Bestandteil der App.
- `app/src/main/assets/fonts/`: Manrope, Space Grotesk, Exo 2, Montserrat, Roboto mit Lizenzdateien und
  `COMMAND03-FONTS.txt`. Keine Serifenschrift, keine Festbreitenschrift.

Ergebnis zu „Bekannt und Grenzen“: Speichern in einen **gewählten** Ordner oder nach Drive ist **nicht** gelöst; der
Speicherdialog wird nur für den Markdown-Entwurf benutzt, PDF und DOCX landen fest im Download-Ordner.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Abrufe am 18.12.2026, ohne persönliche Angaben.

**Seite zu PDF am Gerät**

- `WebView.createPrintDocumentAdapter(String)`: „Creates a PrintDocumentAdapter that provides the content of this
  WebView for printing. The adapter works by converting the WebView contents to a PDF stream. … It is recommended to
  use a dedicated off screen WebView for the printing.“ – https://developer.android.com/reference/android/webkit/WebView
- Anleitung zum Drucken von HTML: `PrintManager.print` mit dem Adapter der WebView. Dort genannte Grenzen: „You
  cannot add headers or footers, including page numbers, to the document.“, keine Seitenbereiche, „An HTML document
  containing CSS print attributes, such as landscape properties, is not supported.“ –
  https://developer.android.com/training/printing/html-docs – **Unsicher:** Der Text ist alt. Ob die heutige WebView
  Randfelder und `@page size` beachtet (Chrome kann es, siehe unten), ist am Gerät nicht geprüft.
- Chrome ab 131 druckt Randfelder: „From Chrome 131 you can use CSS to add content to the margins of pages when they
  are printed.“ – https://developer.chrome.com/blog/print-margins
- Stiller Weg ohne Druckdialog: Die Konstruktoren von `PrintDocumentAdapter.LayoutResultCallback` und
  `WriteResultCallback` sind `@hide` und `@UnsupportedAppUsage` –
  https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/print/PrintDocumentAdapter.java
  Dazu Google: „…these interfaces are unsupported and subject to change without notice…“ und „using any non-SDK
  method or field always carries a high risk of breaking your app“ –
  https://developer.android.com/guide/app-compatibility/restrictions-non-sdk-interfaces – **Unsicher:** ob diese
  Konstruktoren auf dem Gerät des Besitzers gesperrt sind (Liste nicht geprüft).
- `android.graphics.pdf.PdfDocument` erzeugt PDF seitenweise aus eigener Zeichnung (heutiger Weg des Bestands) –
  https://developer.android.com/reference/android/graphics/pdf/PdfDocument
- `WebSettings.setAllowFileAccess`: Standard seit Ziel-API 30 aus; „Assets and resources are still accessible using
  file:///android_asset and file:///android_res“ – https://developer.android.com/reference/android/webkit/WebSettings

**Speichern in einen Ordner, Google Drive**

- `ACTION_CREATE_DOCUMENT`: der Besitzer wählt Ort und Namen, die App erhält Schreibrecht nur auf diese Datei;
  `ACTION_OPEN_DOCUMENT_TREE` gibt einen Ordner frei, `takePersistableUriPermission` hält die Freigabe über Neustarts –
  https://developer.android.com/training/data-storage/shared/documents-files
- Ob ein Anbieter die Freigabe eines ganzen Ordners trägt, sagt er selbst (`FLAG_SUPPORTS_IS_CHILD`) –
  https://developer.android.com/reference/android/provider/DocumentsContract.Root – **Unsicher:** Für Google Drive
  als Ordner-Freigabe gibt es nur Berichte aus Foren, keine amtliche Zusage. Belegt ist nur der Weg je Datei über
  den Speicherdialog.

**Schrift**

- Source Serif 4, SIL Open Font License 1.1, „Reserved Font Name 'Source'“ –
  https://github.com/adobe-fonts/source-serif (Zweig release, Ordner TTF, LICENSE.md)
- OFL: Einbetten in Dokumente ist erlaubt und berührt deren Lizenz nicht; beim Bündeln in einer App müssen
  Urheberhinweis und Lizenztext beiliegen – https://openfontlicense.org/ofl-faq/

**Österreichische Formvorgaben (nur RIS)**

- § 75 ZPO: „Jeder Schriftsatz hat zu enthalten: 1. die Bezeichnung des Gerichtes, dann der Parteien nach Namen
  (Vor- und Zuname), soweit bekannt Beschäftigung und Geburtsdatum oder bei Rechtsträgern, die im Firmenbuch
  eingetragen sind, die Firmenbuchnummer, Wohnort und Parteistellung, die Angabe der für die Parteien handelnden
  Vertreter und die Bezeichnung des Streitgegenstandes; 2. die Bezeichnung der Beilagen und ihrer Zahl sowie die
  Angabe, ob die Beilagen in Urschrift oder Abschrift angeschlossen sind; 3. die Unterschrift …“ –
  https://www.ris.bka.gv.at/NormDokument.wxe?Abfrage=Bundesnormen&Gesetzesnummer=10001699&Paragraf=75
  Gelesen auch §§ 74, 76 Abs. 1, 77, 78, 84, 226 Abs. 1 ZPO.
- § 58 Geo: Abs. 1 Papier 210 × 297 mm; Abs. 2 gut lesbar; Abs. 4 Unterschrift; Abs. 5 „Auf der ersten Seite der
  Eingabe ist oberhalb der Schrift Raum für die Geschäftszahl und den Eingangsvermerk freizulassen. Die Angaben zur
  Bezeichnung des Gerichtes und der Rechtsache … sind an die Spitze zu stellen. Unterhalb dieser Angaben muß Raum
  für eine kurze Erledigung … freibleiben.“ –
  https://www.ris.bka.gv.at/GeltendeFassung.wxe?Abfrage=Bundesnormen&Gesetzesnummer=10000240
  **Wichtig:** Schriftart, Schriftgröße, Zeilenabstand und Randmaße sind dort **nicht** vorgeschrieben. Meine Werte
  (Serifenschrift 12 pt, Zeilenabstand 1,5, Ränder 25/25/27/30 mm, Höhe der freien Flächen) sind Gestaltung, keine Vorschrift.
- ERV 2021: § 1 Abs. 1 Wege der Übermittlung; § 7 Abs. 1 verweist für Formate und Größe auf die
  Schnittstellenbeschreibung – https://www.ris.bka.gv.at/GeltendeFassung.wxe?Abfrage=Bundesnormen&Gesetzesnummer=20011774
  **Nicht gelesen:** die Schnittstellenbeschreibung selbst und § 5. Der Schriftsatz aus dem Studio ist eine
  Druckvorlage, keine Einbringung im elektronischen Rechtsverkehr.

**Diagramme**

- Die Farben der Reihen wurden mit dem Prüfskript der Diagramm-Richtlinie dieser Arbeitsumgebung gerechnet
  (`validate_palette.js`, heller Grund): Helligkeitsband, Farbigkeit, Abstand bei Farbsehschwäche (schlechtestes Paar
  ΔE 11,8) und bei normalem Sehen (ΔE 20,5) bestanden; Warnung „Kontrast zur Fläche unter 3:1“ für vier Farben – das
  verlangt sichtbare Beschriftung, die jedes Diagramm hat (Legende, Achse, Endwerte).

## Entwurf

**Ein Weg für alle Gebiete:** Dokument-Modell → eine in sich geschlossene Seite (HTML, Druck-CSS, Diagramme als SVG)
→ PDF über den Druck der System-WebView. Die WebView ist schon Teil der App (Bühne), es kommt keine Bibliothek
dazu; iText und andere AGPL-Bibliotheken scheiden aus. Der vorhandene Textweg `OwnerDocumentPdf` bleibt unberührt
und dient als Rückfall, falls die WebView auf einem Gerät fehlt.

Warum HTML statt selbst zeichnen: Umbruch, Silbentrennung, Tabellen über Seiten, eingebettete Schriften,
Seitenränder mit Fußzeile – das kann die Druckmaschine von Chromium; mit `PdfDocument` müsste alles neu gebaut
werden. Am Schreibtisch druckt dieselbe Seite mit Chromium, deshalb lässt sich das Aussehen ohne Gerät am Bild prüfen.

**Wiederverwendet:** `OwnerDeliverable` und `NewsSourceRef` (über `StudioBridge.of`), das Textformat von
`create_document` (`DeviceDocumentMarkup`, über `StudioBridge.ofMarkup`), Manrope und Space Grotesk aus
`assets/fonts`, `OwnerDocumentStore.save` für den Download-Ordner, der Speicherdialog wie in `saveDraft`.
Kein zweiter Planer, kein eigenes Modell: Was im Dokument steht, kommt von den vorhandenen Wegen (`AiContextCompiler`,
`LocalModelRuntime`, `BoundedAgentOrchestrator`); das Schreiben einer Datei bleibt hinter `ToolGate`
(`create_document`, `Risk.CONFIRM`).

**Sicherheit der Seite:** kein Skript; Inhaltsrichtlinie `default-src 'none'; style-src 'unsafe-inline'; img-src
data:; font-src file: data:`; jeder Text wird für XML maskiert, Text in CSS (Fußzeile) Zeichen für Zeichen;
Verweise nur http, https, mailto und nur ASCII; Bilder nur als `data:` nach Prüfung der Dateikennung (PNG, JPEG,
WEBP). Die Seite ist wohlgeformtes XML und wird in den Tests streng geparst.

**Zwei Wege zum PDF am Gerät (Entscheidung offen):**

- **Weg A – amtlich:** `PrintManager.print` mit dem Adapter der WebView. Es erscheint der Druckdialog von Android;
  der Besitzer wählt „Als PDF speichern“ und den Ort – auch Google Drive, wenn die Drive-App installiert ist. Kein
  Schlüssel, keine Berechtigung. Nachteil: ein Dialog je Dokument, die App erfährt den Ort nicht.
- **Weg B – still:** dieselbe WebView, aber die PDF-Daten direkt abholen und selbst speichern (Download-Ordner
  oder Speicherdialog). Das geht nur über nicht unterstützte Konstruktoren (siehe Recherche) und kann mit einem
  Update von Android brechen. Nur nach Entscheidung des Besitzers und Probe am Gerät.

**Speichern:** Download-Ordner wie bisher (`OwnerDocumentStore.save`); „in den Ordner X“ und „in Google Drive“ über
den Speicherdialog je Datei (`ACTION_CREATE_DOCUMENT`, `application/pdf`). Eine dauerhafte Ordner-Freigabe
(`ACTION_OPEN_DOCUMENT_TREE`) nur für lokale Ordner; für Drive nicht belegt.

**Nächste Bausteine (nicht gebaut):** (1) Druck-Gastgeber für Android in meinem Paket (unsichtbare WebView,
Seitenformat, Vergleich der Seitenzahl mit `StudioRender.Page.slides`, damit eine übergelaufene Folie gemeldet
wird), (2) strenger Leser für die Ausgabe des Modells (JSON → `StudioDocument`, ganz oder gar nicht), (3) Erkennen
des Speicherziels im Satz („in den Ordner …“, „in Google Drive“), (4) Bausteine für Quelltext und Änderungen
(Anfrage coding, Brett 023/025) und eine Einstufungs-Marke für Tabellen (akte), (5) Inhaltsverzeichnis und
Kopfzeile für lange Berichte.

**Nur Vollversion des Besitzers (Vorschlag):** die Vorlage „Juristischer Schriftsatz“ samt Prüfung nach § 75 ZPO
(Nähe zur Rechtsberatung, eigene Fälle des Besitzers) und Weg B. Kundenversion: Präsentation, Bericht, Projektmappe
über Weg A.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-dokumente-20261218`, Commit `acf84b0b`, Entwurf
https://github.com/Ullmann27/device-ai/pull/888. Nur neue Dateien, keine bestehende geändert, nirgends eingehängt.

**Quellen** in `app/src/main/java/at/heinz/deviceai/documents/studio/` (alles `internal`, reine JVM-Logik ohne
Android-Klassen):

- `StudioDocument.kt` – `StudioDocument(template, title, date, blocks, subtitle?, author?, reference?)`;
  `StudioTemplate` (PRESENTATION 338,67 × 190,5 mm; REPORT, LEGAL_BRIEF, PROJECT_FOLDER 210 × 297 mm); `StudioText`
  (Läufe mit fett/kursiv/Verweis); `StudioImage` (PNG/JPEG/WEBP mit Prüfung der Dateikennung); Bausteine `Heading`,
  `Paragraph`, `Bullets`, `Table`, `Chart`, `Image`, `Quote`, `KeyFigures`, `Sources`, `PageBreak`, `LegalCaption`,
  `LegalRequests`, `LegalEnclosures`, `LegalSignature`; `StudioRules.problems` (Grenzen: 400 Bausteine, Titel 200,
  Zeile 300, Absatz 20.000, gesamt 600.000 Zeichen, Liste 200, Tabelle 10 × 300, Zelle 2.000, Kennzahlen 6,
  Quellen 200, Verweis 2.000, 40 Bilder je höchstens 4 MiB und zusammen 16 MiB, 40 Diagramme, 20 Parteien,
  200 Beilagen; höchstens 40 Meldungen); `StudioLegalCheck.findings` (was nach § 75 Z 1, 2, 3 ZPO fehlt).
  Die Teile eines Schriftsatzes werden nur in der Vorlage LEGAL_BRIEF angenommen.
- `StudioMarkup.kt` – Säubern von Text (Steuerzeichen, einzelne Ersatzzeichen, unsichtbare Formatzeichen),
  Maskieren für XML und für CSS-Zeichenketten, Prüfung von Verweisen, `data:`-Adressen; `StudioNumbers` (deutsche
  Zahlenschreibweise).
- `StudioChart.kt` – `StudioChart(kind COLUMN|BAR|LINE|SHARE, title, categories, series, unit?, note?)` mit Regeln;
  `StudioAxis` (runde Schritte 1/2/5 × 10ⁿ, Kurzformen Tsd./Mio./Mrd./Bio. nur, wo sie Striche noch unterscheiden);
  `StudioChartSvg.draw` (drei Größen, feste Farbfolge, Legende ab zwei Reihen, Lücken bleiben Lücken, Anteile als
  gegliederter Balken statt Torte, kleinste Teile bleiben sichtbar).
- `StudioHtmlRenderer.kt` – `render(document, styles, baseHref?)` → `StudioRender.Page(html, notes, slides)` oder
  `StudioRender.Refused(problems)`; `StudioStyles.load`; `CONTENT_SECURITY_POLICY`, `ANDROID_BASE`.
- `StudioBridge.kt` – `of(OwnerDeliverable, template)` und `ofMarkup(title, date, content, template)`; lange Absätze
  werden an Satzgrenzen geteilt.

**Vorlagen** in `app/src/main/assets/continuum-documents/`: `studio-base.css`, `studio-report.css`,
`studio-presentation.css`, `studio-legal.css`, `studio-project.css` (reines ASCII, laden nichts von außen, keine
Bewegung, kein `filter`), `fonts/SourceSerif4-{Regular,It,Semibold,Bold}.ttf`, `fonts/OFL-SourceSerif4.txt`,
`fonts/FONTS.txt` (Herkunft, Lizenz, SHA-256).

**Tests** in `app/src/test/java/at/heinz/deviceai/documents/studio/`: `StudioMarkupTest` (26), `StudioDocumentRulesTest`
(29), `StudioChartSvgTest` (44), `StudioHtmlRendererTest` (30), `StudioBridgeTest` (17), `StudioAssetsTest` (8),
`StudioSampleDocumentsTest` (6); Hilfen `StudioTestSupport.kt`, `StudioSamples.kt` (vier erfundene Musterdokumente,
überall als Muster gekennzeichnet), `proben-drucken.js` (Druck der Musterseiten mit Playwright am Schreibtisch).

**Was er kann:** aus einem `StudioDocument` eine fertige, sichere Druckseite in vier Gestaltungen erzeugen – mit
Titelseite bzw. Titelfolie, Kennzahlen, Tabellen (Zahlenspalten rechts, Tabellenziffern), vier Diagrammarten,
Bildern (einzeln oder zu zweit nebeneinander, in der Präsentation neben dem Text), Zitaten, Quellenliste,
Fußzeile mit Seitenzahl; Schriftsatz mit Kopf nach § 75 Z 1 ZPO, freien Flächen nach § 58 Abs. 5 Geo,
Beilagenverzeichnis mit Zählung nach Urschrift/Abschrift und Unterschriftsfeld, das bei dem bleibt, was es zeichnet
(ein Seitenwechsel unmittelbar davor wird vermieden; im Muster am Bild geprüft).

**Was noch nicht:** kein PDF am Gerät (Druck der WebView nicht gebaut), kein Speichern, kein Leser für die Ausgabe
des Modells, keine Bausteine für Quelltext/Änderungen, kein Inhaltsverzeichnis, keine Kopfzeile, keine
Notizen zu Folien, kein Hochformat für Folien, keine Tabellen mit Hervorhebung in Zellen. Die Teile eines
Schriftsatzes (auch das Unterschriftsfeld) gibt es nur in der Vorlage Schriftsatz. Ein Diagramm, das nicht mehr auf
die Seite passt, wandert als Ganzes auf die nächste – die Seite davor bleibt unten leer (im Muster-Bericht Seite 1).
Folien sind oben ausgerichtet; bei wenig Inhalt bleibt das untere Drittel frei. Eine Folie mit zu viel Inhalt läuft
auf eine zweite Seite über; erkannt wird das erst später über den Vergleich mit `Page.slides`.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

**Über `bauen.sh` (zählt):**

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/dokumente /home/user/wt/dokumente/meine-tests.txt \
      'at.heinz.deviceai.documents.studio.StudioMarkupTest' 'at.heinz.deviceai.documents.studio.StudioDocumentRulesTest' \
      'at.heinz.deviceai.documents.studio.StudioChartSvgTest' 'at.heinz.deviceai.documents.studio.StudioHtmlRendererTest' \
      'at.heinz.deviceai.documents.studio.StudioBridgeTest' 'at.heinz.deviceai.documents.studio.StudioAssetsTest' \
      'at.heinz.deviceai.documents.studio.StudioSampleDocumentsTest'

Wörtlich: `ERGEBNIS tests=160 failures=0 errors=0 skipped=0` (`BUILD SUCCESSFUL`, `gradle rc=0`), Ausgabe in
`/home/user/wt/dokumente/bauen-ausgabe-3.txt`. Davor zwei Läufe: ein früher Lauf mit zwei Klassen
(`ERGEBNIS tests=54 failures=0 errors=0 skipped=0`) und ein **gescheiterter** Lauf (`ERGEBNIS tests=0 …`,
`gradle rc=1`): Die Musterbilder der Tests waren mit `java.awt` gezeichnet, das es beim Übersetzen der Tests eines
Android-Moduls nicht gibt. Behoben, die Bilder werden jetzt Pixel für Pixel gerechnet und als PNG gepackt.

Was die Tests prüfen: feindliche Texte in jedem Feld jeder Vorlage (Markup, Skript, CSS-Ausbruch, Steuerzeichen,
Umkehrzeichen, übergroße Eingaben) bleiben Text; die Seite ist wohlgeformt und enthält nur erlaubte Elemente und
Attribute; jede Grenze einschließlich und eins darüber; Achsen über 4.000 Zufallsbereiche (Striche rund, aufsteigend,
Daten liegen innen, Beschriftungen verschieden); jedes Diagramm bleibt in seiner Zeichenfläche; Vorlagen laden
nichts von außen; Prüfsummen der Schriften; jede verwendete Klasse hat eine Regel in ihrer Vorlage.

**Am Schreibtisch, nicht über `bauen.sh`:**

- Druck der vier Musterdokumente mit Chromium 158.0.8127.88 über Playwright (`page.pdf` mit `preferCSSPageSize` und
  `printBackground`): Schriftsatz 3 Seiten, Präsentation 8 (Titel + 7 Folien), Projektmappe 3, Bericht 4; A4
  594,96 × 841,92 pt bzw. 960 × 540 pt; Schriften geladen 4/7/6/7, fehlgeschlagen 0; Anfragen nach außen 0;
  Meldungen der Seite 0; laut `pdffonts` alle Schriften eingebettet.
- **Alle 18 Seitenbilder selbst angesehen**, zweimal: Beim ersten Durchgang gefunden und behoben – eine Folie lief
  über (Anmerkung stand allein auf einer Extraseite), Einheit fehlte bei mehreren Reihen, „0 Tsd. €“, Legende der
  Anteile uneinheitlich, Diagrammschrift zu klein, Überschrift ohne Abstand, Beilagenverzeichnis zu schmal,
  „3 Beilagen, davon 3 in Abschrift“, Trennreste mit zwei Buchstaben, Zahlenspalte klebte an der Textspalte,
  Farbbalken der Titelseite endete zu früh. Beim zweiten Durchgang: die Unterschrift stand allein auf Seite 3 des
  Schriftsatzes – behoben (kurzes Beilagenverzeichnis bleibt beisammen, die Unterschrift bleibt bei dem, was sie
  zeichnet); Betrag und „EUR“ wurden getrennt – im Muster mit geschütztem Leerzeichen.
- Bilder des letzten Drucks (nicht im Git): `/home/user/wt/dokumente-bilder/bericht-seite-2.png`,
  `bericht-seite-3.png`, `schriftsatz-seite-1.png`, `praesentation-folie-3.png`, `projektmappe-seite-1.png`,
  `projektmappe-seite-2.png`; dazu die vier PDF `report.pdf`, `legal.pdf`, `presentation.pdf`, `project.pdf`.
- Gegenprobe in einer Kopie der Quellen mit fünf absichtlichen Fehlern (Maskierung von „&“ entfernt,
  Inhaltsrichtlinie geöffnet, Mindestbreite der Anteile 0, Grenze der Bausteine 401, Unterschrift außerhalb des
  Schriftsatzes erlaubt): 13 von 160 Tests schlagen fehl, jeder Fehler wird gefunden. Lokal mit dem Kotlin-Übersetzer
  gerechnet, das Arbeitsverzeichnis blieb unverändert.
- Der strenge Klassen-Test hat einen echten Fehler aufgedeckt: Anträge, Beilagen und Unterschrift wurden in jeder
  Vorlage angenommen, hatten aber nur im Schriftsatz Gestaltungsregeln (Unterschriftslinie wäre unsichtbar gewesen).
  Jetzt lehnt `StudioRules` sie außerhalb des Schriftsatzes ab.

**Nicht geprüft:**

- Nichts auf einem Gerät; kein Lauf in der WebView von Android.
- Ob die WebView beim Drucken Randfelder (Fußzeile, „Seite x von y“), `@page size`, benannte Seiten (Titelfolie,
  Titelseite ohne Rand), Silbentrennung und Schriften aus `file:///android_asset/` so umsetzt wie Chromium am
  Schreibtisch. Die Anleitung von Google nennt dazu ältere Grenzen (siehe Recherche).
- Der stille Weg B und ob die nötigen Konstruktoren am Gerät gesperrt sind.
- Ordner-Freigabe für Google Drive; überhaupt jedes Speichern.
- Schnittstellenbeschreibung des elektronischen Rechtsverkehrs und § 5 ERV 2021; ob eine Einbringungsstelle das PDF
  annimmt. Keine rechtliche Prüfung der Vorlage durch eine Fachperson.
- Die übrigen Testklassen der App; ein Lauf mit echtem Modell; große Dokumente am Gerät (Speicher, Dauer).
- Dunkle Fassung der Diagramme (es gibt nur die helle für Papier); Druck in Graustufen.
- Auf GitHub startet beim Anlegen eines Entwurfs von selbst ein fremder Prüflauf (siehe Brett 022); nicht von mir
  angelegt, nicht gewertet.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Nichts davon ist eingebaut. Zeilen nach meiner Basis (bb3870a1).

1. **`ToolRegistry.kt` Z. 129, Werkzeug `create_document`** – Vorlage wählbar machen:

       ToolSpec("create_document", "Dokument erstellen", "Legt aus Titel und Inhalt (Zeile mit # = Überschrift, mit - = Listenpunkt) eine neue Datei im Download-Ordner an; format pdf oder docx; template presentation, report, legal oder project gestaltet das PDF.", Risk.CONFIRM, required = setOf("title", "content"), optional = setOf("format", "name", "template")),

   Grund: Heute entsteht nur das schlichte Text-PDF. Mit `template` baut die Ausführung
   `StudioBridge.ofMarkup(title, LocalDate.now(), content, StudioTemplate.byId(template) ?: StudioTemplate.REPORT)`;
   ohne `template` bleibt alles wie bisher. `ofMarkup` liefert `null`, wenn Titel oder Inhalt leer sind (dann entsteht wie bisher keine Datei).
   Ein zweites Werkzeug mit gegliedertem Inhalt (Tabellen, Diagramme) folgt mit dem Leser für die Modellausgabe.

2. **`AgentActivity.kt`, neue Methode neben den Übergaben `renderPdf` (Z. 13148 und Z. 13390)** – Druck-Gastgeber,
   Weg A. Entwurf, am Gerät nicht gelaufen:

       private fun printStudioDocument(document: StudioDocument) {
           val styles = StudioStyles.load(document.template) { path -> assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }
           when (val result = StudioHtmlRenderer.render(document, styles)) {
               is StudioRender.Refused -> addAssistantMessage(result.problems.joinToString("\n"), true)
               is StudioRender.Page -> {
                   val web = WebView(this)                       // nie angezeigt
                   web.settings.javaScriptEnabled = false
                   web.settings.blockNetworkLoads = true
                   web.webViewClient = object : WebViewClient() {
                       override fun onPageFinished(view: WebView, url: String) {
                           val size = if (document.template == StudioTemplate.PRESENTATION)
                               PrintAttributes.MediaSize("studio-16-9", "Folie 16:9", 13333, 7500) else PrintAttributes.MediaSize.ISO_A4
                           val attributes = PrintAttributes.Builder().setMediaSize(size)
                               .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
                           (getSystemService(PRINT_SERVICE) as PrintManager)
                               .print(document.title, view.createPrintDocumentAdapter(document.title), attributes)
                       }
                   }
                   web.loadDataWithBaseURL(StudioHtmlRenderer.ANDROID_BASE, result.html, "text/html", "UTF-8", null)
               }
           }
       }

   Grund: Nur eine Activity darf drucken. Die Klasse dahinter (Seitenformat, Zählung der Seiten gegen
   `result.slides`, Aufräumen der WebView) liefere ich in Welle 2 als neue Datei in meinem Paket, sodass in
   `AgentActivity.kt` ein Aufruf bleibt. `allowFileAccess` bleibt aus – laut Google sind Dateien unter
   `file:///android_asset/` trotzdem lesbar (am Gerät zu prüfen, sonst fehlen die Schriften).

3. **`AgentActivity.kt`, Speichern** (Muster `saveDraft` Z. 3659–3670, Ergebnis Z. 19800): für fertige PDF-Daten
   (Weg B oder Rückfall `OwnerDocumentPdf`) ein Speicherdialog mit `type = "application/pdf"`:

       val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
           addCategory(Intent.CATEGORY_OPENABLE); type = "application/pdf"; putExtra(Intent.EXTRA_TITLE, "$name.pdf")
       }
       startActivityForResult(picker, STUDIO_SAVE_REQUEST)   // im Ergebnis: contentResolver.openOutputStream(uri)?.use { it.write(bytes) }

   Grund: So wählt der Besitzer „den und den Ordner“ oder Google Drive selbst; kein Schlüssel, keine Berechtigung.
   Bei Weg A übernimmt das der Druckdialog von Android.

4. **`cognitive/OwnerExportCommand.kt` Z. 53–56** (nicht mein Paket): die Wörter „cloud“, „drive“, „hochladen“ in
   `foreign` lassen „lade es mir in Google Drive hoch“ heute scheitern. Vorschlag: diese drei Wörter aus `foreign`
   nehmen und als Ziel `PICKER` erkennen, das auf Anschluss 3 führt. Grund: Auftrag des Besitzers. Wer das Paket
   `cognitive/` in dieser Welle führt, bitte melden – ich fasse es nicht an.

5. **`THIRD_PARTY_NOTICES.md`** (Wurzel des Repos): neuer Abschnitt

       # Document studio: Source Serif 4

       The template "Juristischer Schriftsatz" bundles four static TrueType instances of Source Serif 4 (Regular, Italic, Semibold, Bold), unchanged, from https://github.com/adobe-fonts/source-serif (branch release). Copyright 2014 - 2023 Adobe, Reserved Font Name "Source". SIL Open Font License 1.1; the licence text is app/src/main/assets/continuum-documents/fonts/OFL-SourceSerif4.txt, checksums in fonts/FONTS.txt.

   Grund: Lizenzpflicht beim Bündeln (Urheberhinweis und Lizenztext liegen schon neben den Dateien).

6. **`AndroidManifest.xml`, `build.gradle*`**: nichts. Keine neue Berechtigung, keine neue Bibliothek.

7. **Bühne** (`ui/ContinuumCommand03OriginalStage.kt`, `Command03Holo*.kt`): in dieser Welle nichts. Später ein
   Zustandstext „Dokument wird gesetzt / Seite x von y / gespeichert unter …“ – den liefere ich als reinen Text.

**Für andere Gebiete (akte, coding, alle):** Inhalte als `StudioDocument` liefern, kein eigener PDF-Weg. Die Form
steht auf dem Brett (Eintrag 025).

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Berechtigungen:** keine neue. Drucken und der Speicherdialog brauchen keine.
- **Bibliotheken:** keine neue. Verwendet wird die System-WebView (schon Teil der App) und reines Kotlin.
- **Schrift (gemeldet nach Regel 5, Brett 009):** Source Serif 4, vier Schnitte, zusammen 993.332 Byte (rund
  0,99 MB mehr in der APK), SIL OFL 1.1, Quelle https://github.com/adobe-fonts/source-serif, unverändert,
  Prüfsummen in `fonts/FONTS.txt`. Manrope und Space Grotesk kommen aus dem Bestand (SIL OFL 1.1).
- **Fremde Quellen im Code:** keine übernommen. Die Regeln für Diagramme (Farbfolge, Markenmaße) folgen der
  Diagramm-Richtlinie dieser Arbeitsumgebung; kein fremder Code.
- **Kosten:** keine. Kein Dienst, kein Schlüssel, kein Konto, nichts gekauft. Der Druck läuft am Gerät.
- **Play-Store (Kundenversion):** nichts Auffälliges; Weg B (nicht unterstützte Schnittstelle) gehört nicht in eine
  Kundenversion.

## Rückfragen und offene Entscheidungen des Besitzers

An den Besitzer (über koordinator):

1. **Weg A oder Weg B zum PDF?** A: amtlich, mit dem Druckdialog von Android („Als PDF speichern“, Ort wählbar
   einschließlich Drive), ein Dialog je Dokument. B: ohne Dialog, die App speichert selbst – nur über eine nicht
   unterstützte Schnittstelle, kann mit einem Android-Update brechen. Vorschlag: A für alle, B höchstens in der
   Vollversion und erst nach Probe am Gerät.
2. **Google Drive nur über den Speicherdialog je Datei** (ohne Schlüssel, Drive-App muss installiert sein) –
   reicht das? Ein stilles Hochladen in einen festen Drive-Ordner bräuchte Googles Schnittstelle mit Anmeldung
   und Schlüssel; nicht geplant.
3. **Serifenschrift für Schriftsätze:** Source Serif 4, rund 1 MB mehr in der APK – einverstanden?
4. **Vorlage Schriftsatz nur in der Vollversion?** Sie setzt nur Form (§ 75 ZPO, § 58 Geo) und prüft
   Vollständigkeit; sie formuliert nichts und ersetzt keine Rechtsberatung. Schriftgröße, Ränder und freie Flächen
   sind Gestaltung, keine Vorschrift – bitte am Bild `schriftsatz-seite-1.png` sagen, ob das so passt
   (z. B. Raum für Geschäftszahl und Eingangsvermerk oben).
5. **Aussehen:** Die Musterseiten liegen unter `/home/user/wt/dokumente-bilder/`. Farben (Blau im Bericht, Grün in
   der Projektmappe, dunkle Titelfolie) und Schriften sind mein Vorschlag – Änderungswünsche bitte am Bild.
6. **Briefkopf/Logo:** Soll es einen festen Kopf des Besitzers geben (Name, Anschrift, Logo)? Dann brauche ich die
   Angaben als Einstellung in der App; im Code steht davon nichts.

An Gebiete: coding – Form der Bausteine für Quelltext und Änderungen bestätigen (Brett 025). akte – braucht ihr
eine Einstufungs-Marke in Tabellenzellen (Brett 025)? koordinator – wem gehört `cognitive/OwnerExportCommand.kt`
(Anschluss 4)?

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-dokumente-20261218` (ab `e4ce6e93`), Kopf `be28913c`, fünf Commits.
Entwurfs-PR https://github.com/Ullmann27/device-ai/pull/910 (Basis `claude/continuum-apk-integration-20261218`).
Spur `documents/studio/OwnerDocumentLane.kt`, Gebiet `OwnerIntentLane.DOCUMENT`.
Registry-Zeile: `add(at.heinz.deviceai.documents.studio.OwnerDocumentLane(host))`.

### Gebaut

- **Zahlen → Diagramm/Tabelle → PDF.**
  - Beispiele: „Mach ein Balkendiagramm: Jänner 3, Februar 5, März 4“, „Erstelle eine Tabelle mit den Werten Wien 12, Graz 7 und Linz 5“, „Mach ein Kreisdiagramm mit dem Titel Musterhaushalt: Miete 800, Essen 300, Freizeit 150 in Euro“.
  - Ablauf: `StudioWishes` → `StudioCompose` → `StudioDocument` → `StudioHtmlRenderer` (Welle 1) → Vorschau auf der Bühne → Druckdialog.
  - Form: Zeitreihen werden Säulen, sonst Balken. Ein „Kreis“ wird als Anteilsbalken gezeichnet, viele Werte als Linie. Weicht die Form vom Wunsch ab, sagt die Antwort in einem Satz warum. Unter jedem Diagramm steht „Zahlen: deine Angaben, Datum“.
  - Zahlen werden als Ziffern oder Zahlwörter gelesen, in deutscher Schreibweise, mit einer Einheit für die ganze Liste.
  - Nicht geraten wird, nachgefragt wird bei: ungefähren Werten („über 3“), zwei Einheiten und einer Größenordnung, die nur bei einem Wert steht („Wien 2 Mio., Graz 300.000“).
  - Zu viele Werte für eine Form: ein Satz, warum es nicht geht. Es entsteht kein Dokument.
- **Letztes Ergebnis → Dokument.**
  - Beispiele: „Mach daraus ein schönes PDF“, „Mach aus der letzten Antwort eine Präsentation“, „Mach daraus eine Projektmappe“, „Druck das aus“.
  - „Mach daraus ein Diagramm“ geht nur, wenn die Antwort eine Zahlenliste hat. Aus Fließtext werden keine Zahlen geraten.
  - Was „das“ ist, entscheidet `OwnerWorkTools.subjectFor` – dieselbe Wahl wie bei „Speichere das als PDF“.
  - Die erste Überschrift einer Antwort wird zum Titel, wenn die Arbeitswerkzeuge nur „Continuum Notiz“ hätten.
- **Thema → Bericht/Präsentation.**
  - Beispiel: „Mach mir einen Bericht über die Geschichte der Eisenbahn“.
  - Den Text schreibt das lokale Modell über den vorhandenen Weg des Schreibtischs (`OwnerDocumentDeskAdapter.runJob` + `job.generate`, mit STOPP, Wärmeschutz und 150 s). Es wurde kein neuer Modellweg gebaut.
  - Der Auftrag an das Modell verbietet erfundene Zahlen, Namen, Zitate und Quellen.
  - Das Dokument trägt „Entwurf, geschrieben vom Sprachmodell auf dem Gerät · vor der Verwendung prüfen“. Ist der Text abgeschnitten, steht das zusätzlich da.
  - Themen, die nur ein anderes Gebiet oder der Besitzer kennt, nimmt die Spur nicht an: Nachrichten, Termine, Akte, Auto, Mails, „über mich“, heute/gestern/diese Woche, dieses Gespräch.
- **Präsentationen:** Die Folien werden so geteilt, dass die große Schrift sie trägt. Lange Folien gehen unter „… (Fortsetzung)“ weiter, eine Tabelle bekommt eine eigene Folie. Kein Wort geht verloren. Text vor der ersten Überschrift steht unter „Überblick“.
- **Vorschau auf der Bühne** über das Holo-Deck, auf demselben Weg wie eine Modellantwort:
  - ein Diagramm mit bis zu 6 Werten als Balken im Großbild, bis 48 Werte als Verlauf
  - eine Tabelle auf D4
  - sonst die Gliederung oder die Zahlen auf der Tafel
  - Jede Anweisung bleibt unter der 600-Zeichen-Grenze des Decks.
- **PDF über Weg A** (Brett 031): `AndroidStudioPrinter` druckt aus einer unsichtbaren WebView (ohne JavaScript, Netz und Datei-/Content-Zugriff), im Format A4 oder als Folie 16:9.
  - Der Besitzer wählt im Druckdialog „Als PDF speichern“ und den Ort, auch Drive, oder einen Drucker.
  - Gemeldet wird, was Android meldet: abgeschlossen, abgebrochen (mit der Frage „noch einmal?“), noch in Arbeit, fehlgeschlagen oder Dialog nicht verfügbar.
- **Das Dokument wird zum Ergebnis „das“ der Arbeitswerkzeuge** (`adoptDeliverable`). Danach nehmen „Speichere das als Word“ und „Schick das per Mail“ dieses Dokument (Text, ohne Diagrammbild).
- **Rückfragen** über `awaitingAnswer`/`answer`, an das Gespräch gebunden, 3 Minuten lang: Zahlen fehlen, Thema fehlt, Dialog noch einmal öffnen. Läuft gerade ein anderer Auftrag, sagt die Spur das und tut nichts.
- **Abgrenzung:**
  - Die reinen Dateiaufträge bleiben bei den Arbeitswerkzeugen und beim Schreibtisch, z. B. „Speichere das als PDF“, „Mach mir daraus ein PDF“, „Erstelle bitte eine pdf“, „Öffne das PDF …“. Dafür gibt es den Wächter `OwnerExportCommand.parse/parseMake` im Erkenner.
  - Getestet ist das mit allen Sätzen der Nachbargebiete, mit der gemeinsamen Satzliste aus Brett 029 (87 Sätze) und gegen jeden Erkenner, der vor der Weiche läuft (Stimme, Unterbrechung, Schalter, Coding-Agent, Bot-Anrede, Gesprächsbefehle).

### Geteilte Dateien (nur hinzugefügt, `git diff --numstat`: 0 Zeilen entfernt)

- `AgentActivity.kt` (+45):
  - `OwnerAreaAdapter.documentStudio()`
  - ein eigener Abschnitt `OwnerDocumentStudioAdapter` vor „Owner send lane“: Ergebnis der Arbeitswerkzeuge, Modellweg des Schreibtischs, Holo-Vorschau, Druckdialog
- `OwnerWorkTools.kt` (+8): `subjectFor(unpointed)`.
- `lanes/OwnerAreaHost.kt` (+6): `documentStudio()` mit Vorgabe `null`.
- `lanes/OwnerAreaRegistry.kt` (+1): die Registry-Zeile.
- Keine Berechtigung, keine Bibliothek, kein Eintrag in Manifest oder Gradle, kein `ToolRegistry`-/`DeviceToolPolicy`-Eintrag.

### Getestet

- `bauen.sh` mit 20 Testquellen (alle Studio-Tests, `OwnerAreaLanesTest`, `OwnerWorkToolsSubjectTest`, `OwnerExportCommandTest` und der neue `OwnerWorkToolsStudioSubjectTest`): `ERGEBNIS tests=240 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- `OwnerWorkToolsStudioSubjectTest` (neue Datei im Wurzelpaket neben den Tests der Arbeitswerkzeuge) prüft `subjectFor`/`adoptDeliverable` am echten `OwnerWorkTools`:
  - Eine Absage der App oder eine vorgelesene Nachricht ist kein Ergebnis, die Modellantwort schon.
  - Nach `adoptDeliverable` speichert „Speichere das als PDF“ das Studio-Dokument.
  - Ein Zug einer anderen Spur beendet das wieder.
- Bild:
  - Die 10 Seiten, die der Test `theLanesPagesAreWrittenForPrintingOnTheDesk` genau so schreibt, wie die Spur sie dem Druckdialog gibt, mit Chromium als PDF gedruckt und selbst angesehen. Alle Schriften waren geladen, es gab keine Anfrage nach draußen.
  - Die Bühnen-Vorschau (`*.stage.json` aus demselben Test) im echten `index.android.html` in Fold- und Handygröße angesehen: Großbild-Balken, Verlauf, D4-Tabelle, Tafel. Kein seitliches Scrollen.
  - Dabei gefunden und behoben: Eine Folie ohne Überschrift bekommt jetzt „Überblick“.
- `git merge-tree` gegen die Integration (`1b177a0b`, lokal `e92a67f7`): kein Konflikt.

### Nicht geprüft

- Gerät:
  - Druckdialog und WebView-Druck
  - ob die Schriften geladen sind, bevor gedruckt wird
  - ob die Druckdienste das Folienformat 16:9 anbieten
  - Bühne am Fold, Gleichlauf mit der Stimme
- Echtes Modell: Inhalt und Länge der Entwürfe.
- Kein Probe-Merge mit Bau auf der Integration.
- Lint.

### Ehrlich nicht möglich (die Spur sagt es in einem Satz)

- Ohne bereites Modell schreibt die Spur keinen Bericht. Ist das Thema zu lang für das Modell, ebenfalls nicht.
- Ohne Druckdialog entsteht kein PDF: Ein stilles Speichern (Weg B) gibt es nicht.
- Was der Besitzer im Dialog abbricht, ist nicht gespeichert. Die Spur sagt das so.

### Offene Entscheidungen und Hinweise

- An den Besitzer:
  - Weg B (Speichern ohne Dialog) und Drive bleiben wie oben offen (Punkte 1 und 2).
  - Die Vorlage Schriftsatz bietet die Spur per Sprache nicht an.
  - Mehrspaltige Tabellen per Sprache gibt es nicht.
  - Word aus einem Studio-Dokument geht über die Arbeitswerkzeuge und enthält kein Diagramm.
- An den Koordinator:
  - Nach dem Zusammenführen tut `OwnerDocumentStudioAdapter.show()` dasselbe wie `replyWithDisplays` der Integration und kann darauf umgestellt werden.
  - „Mach ein Balkendiagramm: …“ liest `ChiefBotAddressRouter` erst als Anrede an einen Bot namens „Mach ein Balkendiagramm“. Die Suche findet keinen, und der Satz kommt zur Weiche zurück. Das ist ein allgemeiner Umweg der Bot-Anrede für jeden Satz „X: …“.
  - `applyOwnerUnderstanding` läuft vor der Weiche.
- ToolRegistry-Vorschlag (nicht eingetragen):

      ToolSpec("studio_document", "Dokument gestalten", "Gestaltet genannte Zahlen als Diagramm oder Tabelle oder das letzte Ergebnis als Bericht/Präsentation und öffnet den Druckdialog von Android (Als PDF speichern oder drucken); ohne den Dialog wird nichts gespeichert.", Risk.CONFIRM, required = setOf("kind"), optional = setOf("title", "data", "template"))

  Die Ausführung ruft `StudioWishes`/`StudioCompose` wie die Spur auf. Der Vorschlag `create_document` + `template` aus Welle 1 bleibt gültig.

### Gegenpruefung

Prüfer `pruefung-dokumente`, 18.12.2026. Stand vorher `be28913c`, nachher **`6b74ddbc`** (gepusht auf denselben Zweig,
kein Force, PR #910; Commits `9dd37951`, `e3835cfc`, `91ba1f84`, `0c92a805`, `6b74ddbc`). Geändert: nur
`documents/studio/` (Spur, Erkenner, Wörter, Gestaltung, Geräteseite, Drucker), deren Tests und in `AgentActivity.kt` der
Abschnitt `OwnerDocumentStudioAdapter` (+30). Gegen die Basis `e4ce6e93` weiter nur hinzugefügt: `AgentActivity.kt`
75/0, `OwnerWorkTools.kt` 8/0, `OwnerAreaHost.kt` 6/0, `OwnerAreaRegistry.kt` 1/0. Keine Bühnendatei, keine
ToolRegistry, keine Berechtigung, keine Bibliothek, keine Signatur.

**Angeschlossen – Kette selbst verfolgt:** Satz → `ownerAreaLanes.serve` (offene Rückfrage der Spur) bzw.
`ownerAreaLanes.handle` (DOCUMENT in `OwnerIntentOrder.PROPOSED`) → Zeile in `OwnerAreaRegistry` → `OwnerDocumentLane` →
`host.documentStudio()` = `OwnerDocumentStudioAdapter`:

- „das“ über `OwnerWorkTools.subjectFor`/`adoptDeliverable`;
- Text über den Modellweg des Schreibtischs (`runJob` + `job.generate`, Rückruf auf dem UI-Thread, STOPP über
  `cancelLocalRequest`);
- Vorschau über die Holo-Anweisungen der Antwort;
- PDF über `AndroidStudioPrinter`: unsichtbare WebView ohne JavaScript, Netz, Datei- und Content-Zugriff →
  `PrintManager.print`.

Das Gestalten läuft im Arbeitsfaden, alles andere auf dem UI-Thread. Kein Manifest-Eintrag, kein `<queries>`, kein
Laufzeitrecht nötig: Den Ort wählt der Besitzer im Systemdialog.

**Bericht des Erbauers – bestätigt:**

- `ERGEBNIS tests=240 failures=0 errors=0 skipped=0`, `gradle rc=0` auf `be28913c` (eigener Lauf über `bauen.sh`,
  dieselben 20 Testquellen).
- Registry-Zeile; geteilte Dateien nur hinzugefügt wie angegeben; kein Eintrag in ToolRegistry, Manifest oder Gradle;
  kein neuer Modellweg; nichts geht ins Netz (WebView `blockNetworkLoads`, die Spur ruft nie `confirmWeb`/`webRead`).
- Erkenner: eigene Probe mit 96 Sätzen gegen die Spuren der Integration, jede einzeln. Fragen („Was ist ein
  Balkendiagramm?“, „Kannst du Diagramme zeichnen?“, „Hast du den Bericht schon fertig?“) nimmt das Studio nicht, die
  Sätze von Schreibtisch, Arbeitswerkzeugen, Akte, Zeichner/Hologramm, Mail, Zuhause und Coding auch nicht. Als
  Gegenbeispiele festgehalten in `StudioWishesReviewTest`.

**Widerlegt oder eingeschränkt:**

- „Vorschau auf der Bühne → Druckdialog“: Der Dialog ging gleich mit der Antwort auf, während sie noch gesprochen wurde.
  Android pausiert die App darunter; `onPause` stoppt die Stimme mitten im Satz, und der Dialog deckt die Vorschau zu
  (Mangel 1).
- „Den Text schreibt das lokale Modell“ und „Entwurf, geschrieben vom Sprachmodell auf dem Gerät“ stimmen nur ohne
  Cloud-Gehirn. `job.generate` läuft über `SelectableModelRuntime`. Ist unter „Modelle → Gehirn“ Claude gewählt, schreibt
  das Cloud-Gehirn, und Antwort wie Dokument sagten trotzdem „auf dem Gerät“ (Mangel 2).
- „Gemeldet wird, was Android meldet … oder Dialog nicht verfügbar“: Gab `PrintManager.print` keinen Auftrag zurück, kam
  nie eine Meldung, und jeder spätere Druck hieß „Ein Druckauftrag ist noch offen“ (Mangel 3).
- „Rückfragen …, an das Gespräch gebunden, 3 Minuten lang“ stimmt, galt aber über fremde Züge hinweg (Mangel 4).

**Mängel.** Behoben, jeder mit eigenem Test außer Mangel 3 (Android-Klasse):

1. **mittel – Druckdialog mitten in der gesprochenen Antwort** (`9dd37951`).
   - Jetzt wartet er wie der erste Schritt einer Auftragsfolge, bis die Antwort gesprochen ist
     (`StudioDevice.afterSpeech`; im Adapter `voiceSpeaking`/`voiceUtteranceId` alle 300 ms, höchstens
     `OWNER_MISSION_ANNOUNCEMENT_POLLS`, also etwa 12 s). Ohne Stimme sofort.
   - Ein neuer Besitzer-Zug, ein anderer Chat, „Stopp“ oder das Schließen der App dazwischen: Der Dialog bleibt zu
     („DOKUMENT · Druckdialog nicht geöffnet – inzwischen ein neuer Auftrag“). „Druck das aus“ öffnet ihn weiter.
   - Ist Continuum nicht im Vordergrund, öffnet der Adapter den Dialog nicht über anderen Apps und sagt das, statt auf
     einen Dialog zu warten, der nie endet.
   - Tests `thePrintDialogOpensOnlyOnceTheAnswerHasBeenSpoken`, `aNewOrderOrAnotherChatWhileTheAnswerIsSpokenKeepsTheDialogClosed`.
2. **mittel – Entwurf des Cloud-Gehirns als Gerätemodell ausgegeben** (`e3835cfc`).
   - `StudioDevice.cloudBrain()` (Adapter: `claudeBrain?.claudeSelected == true`). Antwort, Arbeitsprotokoll,
     Untertitel des Dokuments („Entwurf, geschrieben vom Cloud-Gehirn · vor der Verwendung prüfen“), die Absage ohne
     Modell und „Thema zu lang“ nennen dann das Cloud-Gehirn, wie `OwnerPageSummary` und die Nachrichten.
   - Ein Fehler des Cloud-Gehirns kam als roher Code an (`CLAUDE_OFFLINE` u. a.). Jetzt
     `ClaudeBrainFailure.ownerMessage` und „Es wurde kein Dokument erstellt.“
   - Test `withTheCloudBrainTheDraftNamesItAndNeverTheModelOnTheDevice`.
3. **gering bis mittel – Drucker hing, wenn Android keinen Auftrag lieferte** (`91ba1f84`).
   - `PrintManager.print` liefert null, wenn das Gerät keine Druckfunktion hat oder der Dialog nicht startet.
   - Jetzt kommt die Absage „Android hat den Druckdialog nicht geöffnet.“, und der Drucker ist wieder frei.
   - Ohne Unit-Test (Android-Klasse), nur gelesen; am Gerät nicht geprüft.
4. **mittel – Rückfragen galten über fremde Züge hinweg** (`6b74ddbc`).
   - „Worüber soll die Präsentation sein?“, „Welche Zahlen …?“ und „Soll ich ihn noch einmal öffnen?“ galten 3 min im
     selben Chat, egal was dazwischen lag. Ein späterer Satz zum Modell („Ich bin müde“) wurde zum Thema eines Berichts,
     den das Modell bis zu 2 min schrieb, danach ging der Druckdialog auf. Ein späteres „Ja“ öffnete den Dialog wieder.
   - Jetzt gilt nur der unmittelbar nächste Zug (`host.ownerTurn`), wie in Zuhause, Handy, Medien und Wächter.
   - Auch im nächsten Zug: „Moment“, „Warte kurz“, „Hm“, „Alles klar“, „Danke, passt schon“ sind kein Thema
     (`SpokenControl` und Füllwörter). Eine Frage oder ein Auftrag einer anderen Spur mit einer Zahl („Stell einen Timer
     auf 5 Minuten“, „Wie viel ist 3 mal 4?“) ist keine unlesbare Zahlenliste mehr, die das Studio schluckt. „Nimm drei,
     fünf und vier“ bleibt ein Versuch mit Zahlen.
   - Belegt vorher mit einer Probe gegen die Klassen der Integration (Stand des Erbauers): `topicAnswer` machte aus
     „Moment“, „Warte kurz“, „Hm“, „Ich bin müde“ und „Alles klar“ ein Thema.
   - Tests `aQuestionOfTheStudioIsAnsweredOnlyInTheVeryNextTurn`, `thinkingAloudOrAnotherLanesOrderIsNoAnswerToTheStudiosQuestion`,
     `thinkingAloudOrAnotherTurnIsNoAnswerToAQuestion`.
5. **gering – „Grafik/Schaubild von einem Sonnenuntergang“ fragte nach Zahlen** (`0c92a805`).
   - Ein Ding mit unbestimmtem Artikel ist ein Bild, keine Werte; der Satz geht weiter an Zeichner und Modell.
   - „Grafik von den Umsätzen: Q1 3, Q2 5“ und „Diagramm über die Bevölkerung von Wien“ bleiben Diagramme.
   - Test `thePictureOfAThingIsNoChartToAskNumbersFor`.

**Nachher:** eigener Lauf auf dem Stand von `6b74ddbc` über `bauen.sh` mit 21 Testquellen (die 20 des Erbauers und
`StudioWishesReviewTest`): `ERGEBNIS tests=250 failures=0 errors=0 skipped=0` · `gradle rc=0`.

- `git merge-tree` mit der Integration `0696e7df` (darin `be28913c`): konfliktfrei.

**An den Koordinator:**

- Zweig erneut zusammenführen: 5 neue Commits; in der Integration steckt `be28913c`.
- `StudioDevice` hat zwei neue Methoden mit Vorgabe (`afterSpeech`, `cloudBrain`); nur `OwnerDocumentStudioAdapter`
  überschreibt sie.

**Offen, nicht behoben (gering):**

- „Mach mir ein Diagramm vom Motor“, „Mach ein Schaubild vom Wasserkreislauf“, „Zeig mir eine Grafik vom Sonnensystem“,
  „Zeichne eine Grafik“: Rückfrage nach Zahlen statt Zeichnung. Harmlos, es ist nur eine Frage. Mit bestimmtem Artikel
  ist das nicht sicher von „Diagramm vom Umsatz“ zu trennen.
- „Druck den Bericht aus“, „Drucke das Diagramm“, „Druck die Präsentation aus“ nimmt die Spur nicht, nur „Druck das aus“.
- Verlässt der Besitzer die App in der halben Sekunde, in der die WebView lädt, startet `PrintManager.print` aus dem
  Hintergrund. Android hält den Dialog dann zurück, und der Auftrag endet erst beim Schließen der Activity. Stirbt der
  Druckdienst, gibt es keinen Wächter.
- Lange Berichte: Die Ausgabegrenze des Modellwegs (4.000 Bytes) schneidet ab; das Dokument sagt es.
- Allgemein, nicht Dokumente: „X: …“ läuft zuerst durch die Bot-Anrede; ein Chatwechsel ruft `ownerAreaLanes.reset()`
  nicht; der Schreibtisch zeigt Fehlercodes des Cloud-Gehirns roh.

**Nicht geprüft:** Gerät (Druckdialog und WebView-Druck, Schriften vor dem Druck, Folienformat 16:9, Bühne am Fold,
Warten auf das Ende der Stimme, Vordergrundprüfung, Rückgabe null), echtes Modell und Cloud-Gehirn, Lint, APK. Keine
Bühnendatei geändert, deshalb kein check-visual-source; die Bilder des Erbauers wurden nicht neu gerendert.
