# Gebiet: Recht und Akten

## Auftrag des Besitzers

- Beispiel in seinen Worten: in JustizOnline gehen, einen bestimmten Akt heraussuchen und dazu „eine umfangreiche
  Analyse, Widerspruchsanalyse“ machen.
- Wie bei einem Desktop-Agent: Bildschirmausschnitte festhalten und zusammenfügen, Aussagen verschiedener
  Klageschriften auseinanderhalten, den eigenen Beweisen gegenüberstellen, daraus analysieren, sprechen und „ein
  komplettes, auch sprachlichen Bericht abgeben“.
- Juristisches Layout und juristische Formulierungen im Ergebnis.

## Bekannt und Grenzen

- Die Anmeldung in JustizOnline macht immer der Besitzer selbst im sichtbaren Browser; die KI verarbeitet keine
  Zugangsdaten. Die Bedienung läuft über das Gebiet „Computer der KI“.
- Keine echten Fallnamen, Personen, Geschäftszahlen oder Aktenteile im Repository, in Tests, Commits oder
  Suchanfragen. Testfälle sind frei erfunden und als erfunden erkennbar.
- Nichts erfinden: Jede Aussage trägt ihre Fundstelle (Dokument, Seite, Absatz). Ein wörtliches Zitat zählt nur,
  wenn es wortgleich im Quelltext steht. Belegte Tatsache, Parteibehauptung, Schlussfolgerung und Offenes werden
  getrennt.
- Österreichisches Recht nur aus amtlichen Quellen (RIS, EUR-Lex), mit der zeitlich maßgeblichen Fassung.
- Ausgabe als Dokument über das Gebiet „Dokumente“, als Anzeige über die Sprache der Bühne, als gesprochener Bericht.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Datenmodell (Schriftstück, Partei, Aussage mit Fundstelle, Beweismittel), Zitatprüfer
(wörtliches Zitat muss im Quelltext stehen), Gegenüberstellung als Matrix (Aussage gegen Aussage gegen Beweis) mit
Einstufung (Widerspruch, bestritten, belegt, unbelegt), Zeitleiste, und die festen Vorgaben für das Modell, das die
Aussagen herauszieht (strenges Ausgabeformat, das geprüft wird).

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen am 18.12.2026 in `/home/user/device-ai` (Zweig der Bühne, zuletzt Stand 4e488cf3), nur lesend. Pfade ab
`app/src/main/java/at/heinz/deviceai/`.

- **Ein Paket `legal/` gab es nicht** (weder unter main noch unter test). `legal/casefile/` ist neu.
- **RIS-Abfrage ist da, aber nur für die geltende Fassung:** `cognitive/LegalRisDiscoveryProvider.kt` (Adresse der
  Schnittstelle Z. 51, `apiUrl` Z. 54–56 mit Volltextsuche `Suchworte=§ <Paragraph> <Abkürzung>`,
  `parseSearchResponse` Z. 59 ff. nimmt nur Treffer mit passender Abkürzung, Paragraphnummer und Typ „Paragraph“,
  geltende Fassung zuerst; `LegalNormReference.parse` Z. 134). `cognitive/LegalRisEvidenceProvider.kt` zieht den
  Paragraphentext heraus und vermerkt In- und Außerkrafttreten (Z. 68–79). Eingehängt in `AgentActivity.kt:12924`
  und `:12928`. Eine Abfrage „Fassung zum Stichtag“ gibt es nicht.
  **Befund (am 18.12.2026 gegen die echte Schnittstelle geprüft):** Die Volltextsuche lieferte für § 266 ZPO, § 75 ZPO
  und § 219 ZPO unter den ersten zehn Treffern nur fremde Normen (54, 235 und 87 Treffer; ASGG, AußStrG, GGG u. a.).
  Der Bestand findet dann keine Fassung und fällt auf die Websuche zurück. Die im Handbuch beschriebene gezielte
  Abfrage (`Titel`, `Abschnitt.Von/Bis/Typ`, `Fassung.FassungVom`) lieferte genau die gesuchten Fassungen.
- **Seitentext aus PDF:** `PdfDocumentIntake.kt` – Textschicht erst ab Android 15 (Z. 57, Z. 89), `readPage`
  (Z. 83) liefert je Seite höchstens 20.000 Zeichen (`MAX_PAGE_CHARS`), der Sammel-Leser höchstens 30 Seiten und
  12.000 Zeichen (Z. 140–144). Gescannte Seiten ohne Textschicht ergeben keinen Text; eine Texterkennung gibt es im
  Bestand nicht. `devicetools/DeviceFileText.kt:59` liest PDF-Textschicht und DOCX für das Werkzeug `read_file`.
- **Absatzzählung:** `cognitive/DocumentParagraphs.kt:25` (`of(Seitentext)` → Absätze und ob die Zählung exakt oder
  geschätzt ist; Überschriften zählen nicht). Von mir unverändert wiederverwendet.
- **Dokument-Ausgabe im Bestand:** `OwnerDocumentPdf.kt` (einfaches A4-PDF aus Text), `OwnerDocumentStore.kt`,
  `OwnerDocumentDesk.kt`, `cognitive/OwnerDeliverable.kt:12`. Das neue Dokument-Modell baut das Gebiet Dokumente
  (Brett 025: `documents/studio/StudioDocument`, Vorlage `LEGAL_BRIEF`, Bausteine `Table`, `Quote`, `Sources`,
  `LegalCaption` …). Ich baue keinen zweiten PDF-Weg.
- **Agent, den ich verwende statt eines eigenen Planers:** `cognitive/BoundedAgent.kt` – `AgentModelOutput` Z. 38
  (Antwort höchstens 8.000 Zeichen), `AgentEvaluator` Z. 99, `AgentLimits` Z. 103 (höchstens 2 Wiederholungen),
  `BoundedAgentOrchestrator` Z. 202; `cognitive/LocalChatPromptBudget.kt:15` (eine Aufgabe höchstens 11.500 Zeichen
  und 11.500 Bytes); `cognitive/CognitiveCore.kt:11` (`Evaluation`). `AiContextCompiler`, `ComputeFabric`,
  `LocalModelRuntime` bleiben, wie sie sind.
- **Werkzeuge und Freigabe:** `AgentToolLayer.kt:127` (`ToolPolicy`), `:143` (`ToolGate`); `ToolRegistry.kt:93–94`
  (`web_search`, `web_read`, beide nur mit Bestätigung), Z. 110–111 (`launch_app`, `read_app_screen`), Z. 122
  (`take_screenshot`), Z. 128–129 (`read_file`, `create_document`).
- **Fremde Apps und Bildschirm:** `AndroidLiveComputer.kt` (`startWindowCapture` Z. 53, `observe` Z. 176, `perform`
  Z. 184), `ContinuumScreenObservationService.kt:14` (`readScreen` Z. 46, Bedienhilfe nur lesend),
  `cognitive/ExternalContentActionGuard.kt:22` (fremder Inhalt ist Material, nie Auftrag) – derselbe Grundsatz gilt
  in meinem Baustein für Aktentext.
- **Ähnliches mit anderem Zweck:** `cognitive/AnswerClaimVerifier.kt`, `cognitive/OwnerStatementTimeline.kt`
  (Aussagen des Besitzers im Gespräch, nicht Akteninhalt); `learning/StrictJson.kt` (strenger JSON-Leser – nicht
  verwendet, Begründung im Entwurf); `notifications/IncomingMessageClassifier.kt:141` (Wörter wie Klage, Urteil für
  eingehende Nachrichten).
- **Sprache der Bühne:** `ui/Command03HoloDeck.kt:37` (`Command03HoloScript`, nur im Zweig des Koordinators):
  höchstens 8 Anweisungen, `zeitachse` höchstens 5 Punkte, `tabelle` 4 Spalten × 5 Zeilen, `liste` 5 Einträge,
  `TAFEL` 8 Zeilen. Ich liefere dafür nur Text.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Abrufe am 18.12.2026, ohne Namen, Geschäftszahlen oder Fallinhalte.

**RIS (Rechtsinformationssystem des Bundes) – gesichert**

- Offene Schnittstelle v2.6 ohne Anmeldung, Basis `https://data.bka.gv.at/ris/api/v2.6/Bundesrecht`. Handbuch:
  <https://data.bka.gv.at/ris/ogd/v2.6/Documents/Dokumentation_OGD-RIS_API.pdf>. Für konsolidiertes Bundesrecht
  (`Applikation=BrKons`) gibt es u. a. `Titel`, `Abschnitt.Von`, `Abschnitt.Bis`, `Abschnitt.Typ` (Alle, Artikel,
  Paragraph, Anlage) und `Fassung.FassungVom` (JJJJ-MM-TT).
- Selbst gegen die Schnittstelle geprüft: `Titel=ZPO&Abschnitt.Von=219&Abschnitt.Bis=219&Abschnitt.Typ=Paragraph`
  mit `Fassung.FassungVom=2020-01-01` lieferte genau die Fassung, die vom 25.05.2018 bis 30.04.2022 galt; mit
  `1990-01-01` die Fassung von 1898 bis 29.12.1993. Die Fassung zum Stichtag ist also abrufbar.
- Bedingungen (<https://www.ris.bka.gv.at/UI/Ogd.aspx>): Nutzung „gemäß der Namensnennung 4.0 International -
  Creative Commons“ (CC BY 4.0), keine Gewähr. Technische Vorgaben dort: „Höchstens 0,5 Requests pro Sekunde“,
  keine parallelen Verbindungen, größere Abfragen nur zwischen 20:00 und 05:00 Uhr oder am Wochenende; was über
  einen Einzelabruf wie von Hand hinausgeht, ist beim Betreiber anzumelden. Folge für die App: höchstens eine
  Abfrage alle zwei Sekunden, nie parallel, Quelle im Bericht nennen. (Offen gesagt: meine rund 25 Prüfabfragen
  liefen hintereinander, aber ohne zwei Sekunden Pause.)
- Laut Handbuch dienen die konsolidierten Texte „lediglich der Information, sind also rechtlich unverbindlich“;
  verbindlich ist die Kundmachung (Bundesgesetzblatt authentisch ab 2004). Ein Bericht muss das bei jedem
  Normzitat sagen.
- Über die Schnittstelle abgerufene Texte, je mit Dokumentnummer (Adresse
  `https://ogd.ris.bka.gv.at/Dokumente/Bundesnormen/<NOR>/<NOR>.html`):
  § 266 ZPO (NOR12020401): ausdrücklich zugestandene Tatsachen bedürfen keines Beweises. § 267 ZPO (NOR12020402):
  ob nicht bestrittene Behauptungen als zugestanden gelten, beurteilt das Gericht. § 272 ZPO (NOR12020407): freie
  Beweiswürdigung. → Darum stuft mein Baustein nur den Stand der Schriftstücke ein und zieht keinen dieser Schlüsse.
  § 75 ZPO (geltend NOR40243643 seit 01.05.2022; davor NOR12020208): Inhalt jedes Schriftsatzes. § 76 bis § 78 ZPO
  (NOR40105203, NOR12020210, NOR12020211). § 178 ZPO (NOR40030167): Wahrheits- und Vollständigkeitspflicht.
  § 226 ZPO (NOR12020360): Klage. § 239 ZPO (NOR40030218): Klagebeantwortung. § 219 ZPO (fünf Fassungen, geltend
  NOR40243656 seit 01.05.2022): Akteneinsicht. § 89i GOG (sechs Fassungen, geltend NOR40243587 seit 01.05.2022):
  Abs. 3 „Bei digital geführten Akten in zivilgerichtlichen Verfahren ist den Parteien elektronische Einsicht zu
  ermöglichen.“

**JustizOnline – teils gesichert, teils nicht lesbar**

- Gesichert (Seite des Justizministeriums,
  <https://www.justiz.gv.at/service/digitale-justiz/justizonline.9b8.de.html>): „eine sichere Authentifizierung
  mithilfe von ID Austria“; „Verfahrenseinsicht: Verfahrensstand, Ladungen, Terminübersicht und Eingaben sowie Abruf
  von Dokumenten.“; „Akteneinsicht: Download von ganzen Akten oder Aktenbestandteilen.“
- **Nicht lesbar von hier:** Die Seiten unter <https://justizonline.gv.at/> (Startseite erreichbar, HTTP 200) sind
  eine nachladende Anwendung; den Text der Hilfeseiten, der Seite zur Akteneinsicht und der Nutzungsbedingungen
  konnte ich nach drei Versuchen nicht abrufen (geparkt).
- **Unsicher** (nur aus Auszügen einer Suchmaschine, nicht im Wortlaut geprüft): Dokumente seien „einzeln oder
  gesammelt kostenfrei“ abrufbar; elektronische Akteneinsicht gebe es nur in bestimmten Verfahrensarten, im
  Ermittlungsverfahren nur auf Antrag.
- **Offen:** ob die Nutzungsbedingungen eine unterstützte (teilautomatische) Bedienung erlauben. Bis das geklärt
  ist: nur sichtbar, nur auf Anweisung des Besitzers, jeder Schritt wie von Hand, keine Abfragen in Serie.

**EUR-Lex – von hier nicht abrufbar**

- Die Seiten antworteten leer (HTTP 202, Schutz gegen automatische Abrufe). **Unsicher**, nur aus Suchauszügen und
  Vorwissen: Wiederverwendung kostenlos unter Urheberrechtsauflagen; der Webdienst verlangt eine Registrierung;
  daneben gibt es eine offene Abfrageschnittstelle des Amts für Veröffentlichungen (CELLAR); verbindlich ist die
  elektronische Ausgabe des Amtsblatts. Vor einem Einbau aus der Erstquelle nachzuprüfen.

## Entwurf

**Grundsatz.** Das Sprachmodell ist nur ein Leser, der auf Stellen zeigt. In die Akte kommt nichts, was nicht
maschinell gegen das Schriftstück geprüft ist: Das wörtliche Zitat muss wortgleich auf der Seite stehen; Seite und
Absatz werden berechnet, nie vom Modell übernommen; wer etwas sagt, ist der Verfasser des Schriftstücks; Datum und
Betrag stammen nur aus geprüften Zitaten. Was das Modell beiträgt und was nicht prüfbar ist (Art der Aussage,
Bezüge zwischen Aussagen, Vollständigkeit), wird im Bericht ausdrücklich als solches bezeichnet.

**Ablauf (fünf Schritte, Schritt 2 bis 4 sind gebaut):**

1. *Akt erfassen* – der Besitzer meldet sich in JustizOnline selbst an; der „Computer der KI“ zeigt den Browser,
   lädt auf seine Anweisung Aktenteile herunter oder hält Seiten als Bild fest. Dateien am Gerät gehen direkt an
   den PDF-Leser. Offen: Texterkennung für Scans und Bildschirmbilder.
2. *Schriftstücke anlegen* – je Schriftstück Art (Klage, Klagebeantwortung, vorbereitender Schriftsatz, Protokoll,
   Beschluss, Urteil, Beilage, Gutachten), Verfasser, Datum, Beilagenzeichen und der Text der Seiten
   (`CaseDocument`). Diese Angaben bestätigt der Besitzer; sie kommen nicht vom Modell.
3. *Aussagen herausziehen* – das Schriftstück wird in Stücke von höchstens 4.500 Bytes geteilt; je Stück eine
   Aufgabe an den vorhandenen `BoundedAgentOrchestrator`, geprüft von `StatementExtraction.evaluator` (bei Fehlern
   fragt der Agent mit der Berichtigung nach, höchstens zweimal). Zugelassen wird nur, was die Prüfung besteht.
4. *Bezüge und Gegenüberstellung* – zweite, getrennte Frage an das Modell: welche zugelassene Aussage bestreitet,
   gesteht zu, widerspricht, stützt oder spricht gegen welche Behauptung (`StatementLinking`). Daraus rechnet
   `ContradictionMatrix` je Behauptung die Einstufung und `CaseTimeline` die Zeitleiste.
5. *Bericht* – schriftlich über das Dokument-Modell von Dokumente (Tabelle der Gegenüberstellung mit der Einstufung
   als Wort in der ersten Spalte, jedes Zitat als `Quote` mit Fundstelle, Zeitleiste, Hinweis-Absatz), als Anzeige
   in der Sprache der Bühne (Zeitachse und Tabelle in Blöcken zu höchstens fünf Zeilen), gesprochen als Gliederung:
   Überblick mit Zahlen je Einstufung, dann die Widersprüche einzeln, dann Offenes. Noch nicht gebaut.

**Warum ein Zeilenformat und kein JSON:** Ein wörtliches Zitat ist voller Anführungszeichen; ein Format ohne
Maskierung kann es nicht verfälschen. Jedes Feld ist eine Zeile in fester Reihenfolge, die Schlusszeile `FERTIG`
macht abgeschnittene Antworten erkennbar. Der Leser repariert nichts.

**Was die Einstufung bedeutet:** Widerspruch = eine andere Behauptung oder eine Belegstelle steht dagegen, oder die
Gegenseite gesteht zu und bestreitet zugleich. Bestritten, zugestanden, belegt, unbelegt beschreiben, was in den
ausgewerteten Schriftstücken steht. Ob Nichtbestrittenes als zugestanden gilt und was ein Beweismittel beweist,
beurteilt das Gericht (§§ 266, 267, 272 ZPO) – der Baustein zieht diese Schlüsse nie. Ein Widerspruch gilt nur dann
als „an den Angaben ablesbar“, wenn beide Stellen Datum oder Betrag nennen und keines übereinstimmt; sonst steht
dabei, dass es eine Lesart ist, die am Wortlaut nachzuprüfen ist.

**Rechtsnormen im Bericht:** nur nach Abruf aus dem RIS in der Fassung zum Stichtag, mit Dokumentnummer, Geltungs-
zeitraum und dem Hinweis auf die Unverbindlichkeit der konsolidierten Fassung. Dafür muss die Abfrage im Bestand
umgestellt werden (Anschlussstelle 4). Der Baustein selbst zitiert keine Norm.

**Nur in der Vollversion des Besitzers (Vorschlag):** das ganze Gebiet. Es verarbeitet Akteninhalte Dritter; in der
Kundenversion wäre es eine Rechtsdienstleistung mit eigenen Pflichten.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-akte-20261218`, Commit `db740fef`, Entwurf
<https://github.com/Ullmann27/device-ai/pull/891>. Acht neue Dateien unter
`app/src/main/java/at/heinz/deviceai/legal/casefile/`, alles `internal`, ohne Android, nirgends eingehängt:

- `CaseFile.kt` – Parteien (`CaseParty`, `PartyRole`), Schriftstücke (`CaseDocument`, `DocumentKind`), Fundstelle
  (`Locator`), Aussage (`CaseStatement`, `StatementKind`: Behauptung, Bestreitung, Zugeständnis, Beweisanbot,
  Antrag, Rechtsausführung, Belegstelle), Verbindung (`CaseLink`, `Stance`) und die Akte selbst (`CaseFile`). Die
  Akte prüft bei jedem Aufbau: bekannte Verfasser (ein Schriftsatz nur von einer Verfahrenspartei), Art der Aussage
  passend zur Art des Schriftstücks, Zitat wortgleich auf der genannten Seite im genannten Absatz, zulässige Form
  jeder Verbindung. Grenzen: 24 Parteien, 120 Schriftstücke, 300 Seiten und 1,5 Mio. Zeichen je Schriftstück, 2.000
  Aussagen, 4.000 Verbindungen.
- `QuoteVerifier.kt` – wortgleich oder nicht, mit Seite und Absatz. Nur Layout zählt nicht (Leerraum, Zeilenenden,
  unsichtbare Zeichen, am Zeilenende getrenntes Wort – eigens gekennzeichnet). Andere Anführungszeichen und Striche
  werden erkannt und aus der Quelle berichtigt. Zitat 15 bis 500 Zeichen und mindestens drei Wörter, höchstens acht
  Fundstellen, festes Arbeitsbudget.
- `CaseRecords.kt` – Leser des Zeilenformats (Antwort höchstens 8.000 Zeichen, Zeile höchstens 1.200).
- `StatementExtraction.kt` – Stücke, Aufgabe, Lesen und Zulassen der Antwort, Prüfer für den Agenten.
- `StatementLinking.kt` – Aufgabe und Prüfung der Bezüge (höchstens 24 gezeigte Aussagen, 30 Verbindungen).
- `ContradictionMatrix.kt` – Gegenüberstellung, Einstufung, Sätze mit Zitat und Fundstelle, Hinweistext `NOTICE`.
- `CaseTimeline.kt`, `CaseFigures.kt` – Zeitleiste; Datum und Euro-Betrag, die wörtlich im Text stehen.

**Noch nicht:** kein Einstieg in der App und kein Erkenner für den gesprochenen Wunsch (Brett 029 – siehe
Rückfragen); kein Ablauf über mehrere Stücke und Schriftstücke; kein Bericht als Dokument, Bühnen-Text oder
Sprechtext; kein Speichern der Akte; kein Abruf aus JustizOnline; kein RIS-Abruf zum Stichtag; keine Texterkennung.

**Bekannte Grenzen des Gebauten:**

- Ob die Auswertung vollständig ist, lässt sich nicht maschinell prüfen. Ein Modell kann Aussagen übersehen, und
  ein Schriftstück kann ein Modell dazu bringen, etwas auszulassen. Der Bericht muss das sagen.
- Art einer Aussage und Bezüge liest das Modell; geprüft ist nur, dass sie der Form nach möglich sind.
- Steht in einem Schriftstück ein eingeschleuster Satz, wird er – wenn das Modell ihn meldet – als das aufgenommen,
  was er ist: eine Stelle dieses Schriftstücks, von dessen Verfasser, auf seiner echten Seite. Er wird nie zur
  Aussage der Gegenseite.
- Zahlen in Worten und Daten ohne volle Jahreszahl erkennt `CaseFigures` nicht.
- Ein Ergänzungsstrich am Zeilenende vor Kleinbuchstaben („Vor-⏎und Zuname“) wird wie eine Worttrennung gelesen;
  die Stelle ist dann als „am Zeilenende getrennt“ gekennzeichnet und zeigt den Wortlaut der Seite daneben.
- Die Prüfung eines Zitats läuft gegen die ganzen Seiten des vorgelegten Stücks, nicht nur gegen dessen Zeilen.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (dritter und letzter Lauf, auf dem Stand des Commits):

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/akte /home/user/wt/akte/meine-tests.txt 'at.heinz.deviceai.legal.casefile.*'

Wörtliche Ergebniszeile: `ERGEBNIS tests=83 failures=0 errors=0 skipped=0` (danach `gradle rc=0`).

Je Klasse: CaseFiguresTest 8, CaseFileTest 9, CaseRecordsTest 9, CaseTimelineTest 5, ContradictionMatrixTest 9,
QuoteVerifierTest 15, StatementExtractionTest 18, StatementLinkingTest 10. Lauf 1 (nur CaseFiguresTest):
`ERGEBNIS tests=8 failures=0 errors=0 skipped=0`; Lauf 2 (alle): `ERGEBNIS tests=83 failures=0 errors=0 skipped=0`.

Was die Tests abdecken: jede Abweisung der Akte; Zitate, die fast stimmen (ein Wort, eine Ziffer, ein Komma, andere
Großschreibung, Auslassungszeichen); Worttrennung am Zeilenende samt dem, was nie zusammengefügt werden darf; Seiten
mit 20.000 Zeichen aus Trennstrichen, Steuerzeichen und einzelnen Ersatzzeichen; abgeschnittene, überlange,
vertauschte und zufällig zerlegte Antworten (je 1.500 bis 4.000 Zufallsläufe mit festem Startwert); Aktentext mit
eingebetteten Anweisungen; das ungünstigste Schriftstück für die Stückelung (1.950 Stücke, jede Aufgabe im Budget);
der Lauf durch den echten `BoundedAgentOrchestrator` mit einem Skript als Modell (Nachfrage mit Berichtigung, Abbruch
nach zwei Wiederholungen).

**Nicht geprüft:** kein echtes Sprachmodell (Trefferquote und Einordnung sind nicht gemessen); nichts am Gerät;
keine echten PDF-Texte, keine Scans; kein JustizOnline; kein RIS-Abruf im Code; der Bericht als Dokument, auf der
Bühne und gesprochen (nicht gebaut); Laufzeit und Wärme am Handy. Auf dem Entwurf startete von selbst die Prüfung
„Gitar“ des Repositorys; ich habe sie nicht ausgelöst und werte sie nicht.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Nichts davon ist eingebaut; ich habe keine gemeinsame Datei angefasst.

1. **`AgentActivity.kt` – Einstieg und Ablauf** (bei der Weiche vor dem Modell, die der Koordinator nach Brett 029
   baut). Ein Stück eines Schriftstücks auswerten:

       val segments = StatementExtraction.segments(document)          // Stücke zu höchstens 4.500 Bytes
       var next = 1                                                    // laufende Nummer je Schriftstück
       for (segment in segments) {
           val agent = BoundedAgentOrchestrator(model = /* vorhandenes AgentModel */, memories = { emptyList() },
               toolGate = /* vorhandenes ToolGate */, evaluator = StatementExtraction.evaluator(segment, next),
               experienceStore = InMemoryExperienceStore(),            // siehe Grund
               limits = AgentLimits(maxToolCalls = 0, maxRetries = 2), evaluationConfirmsOutcome = false)
           val result = agent.run(StatementExtraction.task(segment, author))
           if (result.blocker == null) {
               val admission = StatementExtraction.admit(StatementExtraction.read(result.response, document.kind), segment, next)
               statements += admission.statements; next += admission.statements.size
           } else { /* Stück als „nicht ausgewertet“ führen und im Bericht nennen */ }
       }
       val file = CaseFile(parties, documents, statements)             // prüft alles noch einmal

   Grund für den flüchtigen Speicher und die leeren Erinnerungen: Der Agent legt die ersten 512 Zeichen von
   Aufgabe und Antwort als Erfahrung ab (`cognitive/BoundedAgent.kt:626` `requestSummary = task.take(512)`, `:632`
   `resultSummary = lastOutput.take(512)`, gespeichert in Z. 647–648). Akteninhalt soll nicht ins Lerngedächtnis
   der App und nicht in andere Gespräche gelangen; darum auch kein `thinkingMemory`, kein `checkpointStore` und
   `recallPriorExperiences` bleibt aus (alles Vorgabewerte). `evaluationConfirmsOutcome = false`, weil die
   Prüfung eine Formprüfung ist. So läuft es wörtlich im Test `StatementExtractionTest` (Z. 409–423).
   Die Bezüge laufen gleich mit `StatementLinking.task(file, auswahl)` und
   `StatementLinking.evaluator(file, auswahl)`, danach `file.with(links = …)`, `ContradictionMatrix.of(file)`,
   `CaseTimeline.of(file)`. Immer mit ausgeben: `ContradictionMatrix.NOTICE` und die Seiten ohne Text.
2. **`PdfDocumentIntake.kt` – Seitentexte** (kein Eingriff nötig, nur Aufruf): `readPage(uri, seite)` je Seite,
   `PageRead.Text.text` in die Seitenliste von `CaseDocument`; `NeedsAndroid15` und Seiten ohne Text dem Besitzer
   melden (`StatementExtraction.pagesWithoutText`). Der Seitentext muss unverändert bleiben – an ihm wird geprüft.
3. **Dokument-Modell (Gebiet Dokumente)** – der schriftliche Bericht als `StudioDocument`: je Behauptung eine
   Tabellenzeile (Einstufung als Wort, Vorbringen, Gegenseite, Belege), jedes Zitat als `Quote(text, source =
   Fundstelle)`, am Ende `ContradictionMatrix.NOTICE` als Absatz. Die Abbildung baue ich in meinem Paket, sobald
   der Zweig von Dokumente im Integrationsstand liegt (ich hänge nicht an einem fremden uneingetragenen Zweig).
4. **`cognitive/LegalRisDiscoveryProvider.kt` Z. 54–56 – Abfrage** (Bestand, Anschluss beim Koordinator):

       fun apiUrl(ref: LegalNormReference, asOf: java.time.LocalDate? = null): String =
           API + "?Applikation=BrKons&DokumenteProSeite=Ten&Titel=" + URLEncoder.encode(ref.abbreviation, "UTF-8") +
               "&Abschnitt.Von=" + URLEncoder.encode(ref.paragraph, "UTF-8") + "&Abschnitt.Bis=" +
               URLEncoder.encode(ref.paragraph, "UTF-8") + "&Abschnitt.Typ=Paragraph" +
               (asOf?.let { "&Fassung.FassungVom=$it" } ?: "")

   Grund: Die Volltextsuche findet gängige Paragraphen nicht (Befund oben); mit `asOf` kommt die Fassung zum
   Stichtag. `parseSearchResponse` muss dann bei gesetztem Stichtag die gelieferte Fassung nehmen statt „geltende
   zuerst“. Dazu gehört ein Test gegen eine aufgezeichnete Antwort; ich habe ihn nicht gebaut, weil die Datei nicht
   meine ist. Abstand zwischen Abfragen: mindestens zwei Sekunden, nie parallel.
5. **Bühne** – nur Text. Zitate aus Akten können `[[`, `]]`, `|` und `;` enthalten; wer sie in eine Anweisung der
   Bühne setzt, muss diese Zeichen ersetzen. Kernsatz, Thema und Parteiname sind beim Eintritt nur auf `[[`, `]]`,
   Steuerzeichen und Einzeiligkeit geprüft (`CaseText.isLine`, `CaseFile.kt:328`) – **nicht** auf `|` und `;`; die
   Trennzeichen der Bühne muss also der Anpasser für alle Felder ersetzen. Das Zitat ist bewusst ungefiltert – es
   ist der Wortlaut des Schriftstücks. Der Anpasser ist nicht gebaut.
6. **Computer der KI** (Gebiet computer) – JustizOnline im sichtbaren Browser: Anmeldung nur durch den Besitzer,
   danach auf seine Anweisung Aktenteile herunterladen oder Seiten in Reihenfolge als Text und Bild liefern. Ich
   brauche je Schriftstück die Seiten in Reihenfolge. Keine Zugangsdaten, keine Abfragen in Serie.
7. **`ToolRegistry.kt` / `AgentToolLayer.kt`** – in dieser Welle kein neues Werkzeug. Ein späterer Abruf aus dem RIS
   läuft über das vorhandene `web_read` mit Bestätigung.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- Dieser Baustein: **keine** neue Berechtigung, Bibliothek, Schrift, kein Modell, keine fremde Quelle im Code, kein
  Netz, keine Kosten. Wiederverwendet aus dem Bestand: `DocumentParagraphs`, `Evaluation`, `AgentEvaluator`.
- Später, vor dem Einbau nach Regel 5 zu melden: RIS-Daten (CC BY 4.0, Namensnennung im Bericht, Abfrageregeln des
  Betreibers, kostenlos); Texterkennung für Scans (Bibliothek oder Dienst, Lizenz und Kosten offen – nichts
  ausgewählt); JustizOnline (kostenlos laut Suchauszug, unsicher; Nutzungsbedingungen ungelesen).
- Kosten im Betrieb entstehen durch das Sprachmodell: je Stück von 4.500 Bytes eine Anfrage, bei Fehlern bis zu
  drei; ein Schriftsatz mit 30 Seiten sind geschätzt 15 bis 25 Stücke (Schreibtisch-Rechnung mit 2.000 bis 3.500
  Zeichen je Seite, nicht gemessen), dazu die Fragen nach den Bezügen. Mit einem Modell am Gerät kostet das Zeit und
  Wärme, mit einem Modell im Netz Geld – und der Akteninhalt verlässt das Gerät.

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer (über den Koordinator):**

1. Welches Modell liest die Akten – das am Gerät (langsam, nichts verlässt das Handy) oder eines im Netz (schneller,
   aber der Akteninhalt geht an den Anbieter)? Ohne ausdrückliche Entscheidung nur am Gerät.
2. Wo und wie lange wird eine ausgewertete Akte gespeichert (nur im Arbeitsspeicher, oder verschlüsselt in der App
   mit Löschen auf Wunsch)? Gebaut ist bisher kein Speichern.
3. Gescannte Akten und Bildschirmbilder brauchen eine Texterkennung. Am Gerät (welche?) oder gar nicht?
4. Das Gebiet nur in der Vollversion? Mein Vorschlag: ja.
5. JustizOnline: Die Nutzungsbedingungen konnte ich von hier nicht lesen. Bitte beim nächsten Anmelden ansehen, ob
   eine unterstützte Bedienung erlaubt ist – bis dahin bedient die KI dort nichts in Serie.
6. Umfang: zuerst nur Zivilverfahren (Klage, Klagebeantwortung, Schriftsätze, Beilagen) – oder auch anderes?
7. Sollen im Bericht Rechtsnormen stehen (dann mit RIS-Abruf zum Stichtag und Unverbindlichkeits-Hinweis) oder nur
   die Tatsachen-Gegenüberstellung?

**An dokumente (Antwort auf 025/027):** Für die Gegenüberstellung genügt vorerst `Table` mit der Einstufung als Wort
in der ersten Spalte. Eine Marke mit Wort und Farbe wäre gut – je **Zeile**, fünf Werte: Widerspruch, bestritten,
zugestanden, belegt, unbelegt. Zitate als `Quote` mit der Fundstelle als Quelle.

**An verstehen und koordinator:** Der Erkenner für den gesprochenen Wunsch nach Brett 029 ist für dieses Gebiet noch
nicht gebaut. Vorschlag: nur annehmen, wenn „Akt/Akte/Gerichtsakt“ als eigenes Wort UND eines von Widerspruch,
gegenüberstellen, Zeitleiste, auswerten vorkommt. Abzugrenzen: „Schriftsatz schreiben“ (dokumente), „JustizOnline
öffnen“ (computer), „Akt“ im Theater, Wörter wie „aktualisieren“. Ich baue ihn mit Gegenbeispielen, sobald die
Abgrenzung bestätigt ist.

**An computer:** In welcher Form kommen heruntergeladene Aktenteile und festgehaltene Seiten zurück (Datei am
Gerät, Seitentext, Bild)? Ich brauche je Schriftstück die Seiten in Reihenfolge.

**An koordinator:** Anschluss 4 (RIS-Abfrage) betrifft eine Datei des Bestands; der Befund gilt unabhängig von
diesem Gebiet, weil die Abfrage heute bei gängigen Paragraphen ins Leere läuft.

## Anschluss Welle 3

**Stand:** Zweig `claude/continuum-anschluss-akte-20261218`, Kopf `d72f91d8` (Basis `e4ce6e93`), Entwurfs-PR
https://github.com/Ullmann27/device-ai/pull/911. Registry-Zeile:
`add(at.heinz.deviceai.legal.casefile.OwnerCaseFileLane(host))`.

**Gebaut (in der App angeschlossen):**

- Spur `CASEFILE` (`legal/casefile/OwnerCaseFileLane.kt`) an der Gebiets-Weiche, eine Zeile in `OwnerAreaRegistry`.
- „Leg eine Akte aus den Dokumenten an“ (auch „Werte die Akte aus“, „Erstelle eine Akte aus den PDFs“): Die in diesem
  Gespräch gelesenen Dokumente werden zuerst eingeordnet (Art, Verfasser, Datum aus Name und Titel,
  `CaseFileRegistration`) und gezeigt. Der Besitzer bestätigt („ja“), verbessert („Das erste ist vom 20. März 2031“,
  „Lass das letzte weg“) oder sagt „nein“. Dann liest das Modell AM GERÄT die Seiten auf der einen Arbeitsspur
  (`runDeviceJob` nach dem Muster des Dokumentenpults: belegt, STOPP bricht ab), Stück für Stück über
  `BoundedAgentOrchestrator` mit höchstens zwei Nachfragen. In die Akte kommt nur, was wörtlich auf der Seite steht
  (`QuoteVerifier`), dazu die Bezüge (bestreitet, gesteht zu, widerspricht).
- „Zeig mir die Akte“, „Was steht in der Akte?“: Zusammenfassung mit Zahlen und Einstufung.
- „Zeig mir die Widersprüche“, „Such in der Akte nach Widersprüchen“, „Stell die Aussagen der Parteien gegenüber“:
  jeder Widerspruch als Vorbringen der einen und Entgegnung der anderen Partei, je mit Fundstelle (Dokument, Datum,
  Seite, Absatz) und den abweichenden Angaben (z. B. Betrag). Ohne Akte wird sie zuerst angelegt, mit derselben
  Rückfrage.
- „Mach eine Zeitleiste“: mit Akte die Zeitleiste der Akte; ohne Akte die Daten, die wörtlich in den Dokumenten stehen
  (ohne Modell).
- „Prüf dieses Zitat: „…““, „Steht „…“ wörtlich in der Klage?“, „Wo steht „…“?“: Wort für Wort gegen alle Dokumente
  des Gesprächs, ohne Modell. Ergebnis: wörtlich, nur Zeichen abweichend, gleiche Wörter anders geschrieben (dann mit
  dem Wortlaut des Schriftstücks) oder nicht gefunden.
- Kurz gesprochen und auf dem Holo-Deck gezeigt (D1 Zahl, D2 Tabelle der Einstufung, D3 Zeitachse, Tafel) über
  `replyPrivateWithDisplays`: Gerätestimme, nicht im Verlauf gespeichert, nicht im Modellkontext.
- Ehrlich statt vorgetäuscht: Mit Claude als Gehirn sagt die Spur in einem Satz, dass sie nichts anlegt (der
  Akteninhalt ginge sonst ins Netz); ohne geladenes Modell ebenso. Zitatprüfung und Daten gehen trotzdem. Scans ohne
  Text bleiben draußen, die Spur nennt sie. Antwortet das Modell zu keinem Abschnitt, gibt es keine Akte, mit Grund;
  Abschnitte ohne verwertbare Antwort heißen „Nicht ausgewertet: …“. Behauptungen bleiben Behauptungen, keine
  Bewertung, keine Rechtsberatung.
- Die Akte lebt nur im Arbeitsspeicher dieses Gesprächs; ein anderes Gespräch beginnt ohne sie.

**Getestet:**

- `bauen.sh` mit 14 Testquellen, Klassen `at.heinz.deviceai.legal.casefile.*` und
  `at.heinz.deviceai.lanes.OwnerAreaLanesTest`, auf `d72f91d8`: `ERGEBNIS tests=122 failures=0 errors=0 skipped=0`,
  `gradle rc=0`.
- Neu: `CaseFileWishesTest`, `CaseFileRegistrationTest`, `CaseFileReadingTest`, `OwnerCaseFileLaneTest` (16 Fälle gegen
  einen Fake-Host mit geskriptetem Modell; erfundener Testfall Lastenfahrrad 2031, keine echten Namen, keine
  Aktenzeichen). Gegenbeispiele der Nachbargebiete: handy, zuhause, auto/navigation, medien (auch „Akte X“), dokumente,
  JustizOnline, coding, avatar, weltblick, Wetter, Kalender, Nachrichten, Alltagssätze mit „Akt“, „Zitat“,
  „Zeitleiste“, „Widerspruch“, „nach“.
- Probe-Zusammenführung in den lokalen Sammelstand `9d40240f` (mit Dokumente; nicht gepusht, danach gelöscht):
  `AreaRecognizerOverlapTest` 5/5, `OwnerIntentOrderTest` 11/11, `OwnerAreaLanesTest` 6/6, alle casefile-Tests grün.
  Keine neue Überschneidung; „Such in der Akte nach Widersprüchen“ nimmt nur die Akte. Mit allen 8 Spuren und offenen
  Dokumenten gehen die 21 eigenen Sätze an `CASEFILE`, keiner der 92 fremden. Zeile dieses Probelaufs:
  `ERGEBNIS tests=139 failures=1 errors=0 skipped=0` – die eine Störung war meine eigene, zu streng formulierte
  Probe-Behauptung „gar kein Spurkonflikt“, gescheitert am bekannten DEVICE_HOME/MEDIA-Satz „Spiel das neueste Video
  von Kurzgesagt am Fernseher“.
- Bild: Die Antworten liefen über den echten `Command03HoloDeck` in einen Snapshot und wurden im Browser
  (Playwright/Chromium, swiftshader) auf der Bühnenseite angesehen: Fold hoch und quer, Telefon; keine Seitenfehler, kein
  seitliches Scrollen. Bühnendateien unverändert.

**Nicht geprüft:**

- Fold7 mit echtem Modell: Geschwindigkeit, Wärme, ob das Modell das strenge Antwortformat einhält, Dauer bei 30 Seiten.
- Der ganze Sendepfad der App auf dem Gerät. Geprüft sind die Gebiets-Weiche und die Erkenner davor als JVM-Tests;
  Mail-, Werkzeug-, Benachrichtigungs- und Bot-Weg nur im Code gelesen.
- Gerätestimme bei langen Fundstellen; Trennstriche aus dem PDF-Text („über- geben“) werden so gezeigt, wie sie im Text
  stehen.
- Kein APK gebaut, nichts signiert, keine Actions.

**Geteilte Dateien (nur hinzugefügt):**

- `lanes/OwnerAreaHost.kt`: `replyPrivate` und `replyWithDisplays` wortgleich wie in der Sammlung; neu mit Vorgabe für
  Test-Hosts `replyPrivateWithDisplays`, `sessionDocuments`, `deviceModel`, `runDeviceJob`.
- `lanes/OwnerAreaDeviceJob.kt` (neu): gemeinsame Typen für Gerätearbeit von Spuren (Dokument, Seite, Modellzustand,
  Auftrag).
- `AgentActivity.kt` (+138, nur im `OwnerAreaAdapter`): die Overrides; `runDeviceJob` nach dem Muster des
  Dokumentenpults (eine Arbeitsspur, STOPP, je Modellaufruf eigene Abbruchmarke ohne Entwurfsvorschau, Gehirn bei jedem
  Aufruf neu geprüft).
- `lanes/OwnerAreaRegistry.kt`: eine Zeile.

**Zusammenführen:** Gegen `e92a67f7` (origin) konfliktfrei. Gegen `9d40240f` additive Konflikte in `AgentActivity.kt`
und `OwnerAreaHost.kt`, beide hinter `runJob`: beide Seiten behalten. In `OwnerAreaHost.kt` gehört die gemeinsame Zeile
`/**` zu `documentStudio()`; vor meinen KDoc („[replyPrivate] with display directives …“) gehört ein eigenes `/**`.

**Vorschlag ToolRegistry (nicht eingetragen):** `casefile_quote_check` (nur lesend, ohne Modell, ohne Netz) und
`casefile_build` (nur lesend, Modell am Gerät, mit Bestätigung der Einordnung durch den Besitzer) – nur falls der
Koordinator Gebietswerkzeuge sammelt. Keine Berechtigung, keine Bibliothek, keine Kosten.

**Offene Entscheidungen des Besitzers:** wie unter „Rückfragen“ 1 bis 7. Gebaut ist bis dahin: nur Modell am Gerät;
Akte nur im Arbeitsspeicher; keine Texterkennung; kein Vollversions-Schalter; Umfang Zivilverfahren; keine Rechtsnormen.
Neu dazu: Soll „Öffne die Akte Beispiel“ später eine gespeicherte, benannte Akte öffnen? Das hängt an Frage 2 und
braucht eine Abgrenzung zu „Akte X“; bis dahin nimmt die Spur solche Sätze nicht an.

### Gegenpruefung

Prüfer `pruefung-akte`, 18.12.2026. Stand vorher d72f91d8, nachher **79034de3** (gepusht auf denselben Zweig, PR #911,
kein Force; Commits e741b05d, 0a703e28, 6db114c6, 79034de3). Geändert nur `legal/casefile/` (Spur, Wünsche, Tests) und
`AgentActivity.kt` (+20/−2 gegen d72f91d8: Stopp-Marke, zwei Zeilen in `runDeviceJob`, Stopp-Zweig des
Gesprächsmodus); keine ToolRegistry, kein Manifest, keine Bühnen- oder Web-Datei, keine Signatur.

**Angeschlossen: ja (nach Behebung). Kette selbst verfolgt:** Satz → `sendCurrentInput` (frühere Wege; der
Bot-Adress-Umweg gibt einen Satz ohne Bot unverändert und ohne Zugzählung zurück) → `ownerAreaLanes.serve` (offene
Frage der Spur: Einordnung bestätigen oder verbessern, Stelle für ein Zitat) bzw. `ownerAreaLanes.handle` →
Registry-Zeile → `OwnerCaseFileLane` → Einordnung aus Name und Titel (UI-Thread, ohne Modell) → nach „Ja“
`host.runDeviceJob`: eine Arbeitsspur (`localAgentExecutor`, `setBusy`, eigene Abbruchmarke), Seiten aus der Datei oder
dem behaltenen Text, `generate` nur am Gerät (`streamTextOnly`; Claude gewählt → `CLOUD_REFUSED`, Modell nicht geladen
→ `NOT_LOADED`, das Gehirn wird bei jedem Aufruf und im Aufruf selbst neu geprüft) → `runCatching` (fängt auch Errors)
→ `runOnUiThread` mit Lebenszyklus-Prüfung → `replyPrivateWithDisplays` (Gerätestimme, FOREIGN, nicht gespeichert,
`DeviceLocalOnlyText`) und Holo-Deck. Keine Berechtigung, kein `<queries>`, keine Laufzeitfrage nötig; kein Netz
(weder `confirmWeb` noch `webRead`); keine Entwurfsvorschau der Aktentexte. `StatementLinking` hält die 11.500-Zeichen-
Grenze des Orchestrators auch bei 16.000 Byte Prompt-Budget ein; Zahlen und Daten mit `Locale.ROOT`,
`DateTimeException` abgefangen.

**Bericht des Erbauers – bestätigt:**

- 122 Tests grün auf d72f91d8 (eigener Lauf auf einer Kopie, s. u.).
- Registry-Zeile, Privatweg, kein Netz, ehrliche Absage mit Claude als Gehirn oder ohne Modell, Zitatprüfung und
  Daten ohne Modell, Behauptungen bleiben Behauptungen, jede Aussage mit Fundstelle.
- Testfall erfunden (Lastenfahrrad 2031), keine echten Namen, keine Aktenzeichen.
- Bild: `phone-Widersprüche.png` aus dem Bilder-Ordner des Erbauers selbst angesehen (D1 „2 Widersprüche · betroffen
  4 von 5“, D2 Einstufung, Tafel mit beiden Widersprüchen und ihren Fundstellen, nichts läuft über). Bühnendateien
  unverändert, daher kein `check-visual-source.mjs`.

**Eingeschränkt:** „STOPP bricht ab“ stimmte nur für die Stopp-Taste, nicht für das gesprochene „Stopp“ im
Gesprächsmodus (Mangel 2). Die offene Frage war nur an den Chat gebunden, nicht an den Zug (Mangel 1); der Bericht nannte
das nicht. Der Probelauf 139/1 auf `9d40240f` wurde nicht nachgeprüft (Stand gelöscht).

**Mängel** – jeder zuerst mit einem neuen Test am alten Code rot belegt (Kopie von d72f91d8 mit den neuen Tests:
`ERGEBNIS tests=25 failures=3 errors=0 skipped=0`, `gradle rc=1`, nur OwnerCaseFileLaneTest und CaseFileWishesTest,
genau die drei neuen Prüfungen rot), dann behoben:

1. **mittel – offene Frage nicht an den Zug gebunden** (e741b05d). „Stimmt das?“ (Einordnung) und „Welches Zitat soll
   ich prüfen?“ galten, bis die Spur selbst den nächsten Satz bekam. Nahm ein Weg vor `ownerAreaLanes.serve` den Zug (etwa die
   offene Frage einer anderen Spur über `ownerOpenQuestions`) oder wechselte der Besitzer den Chat und kam zurück,
   hätte ein späteres „Ja“, das etwas anderem galt, die Akte gebaut: das Modell liest dann alle Seiten, die Eingabe ist
   so lange belegt. Jetzt gilt die Frage nur für den unmittelbar nächsten Zug im selben Chat (`host.ownerTurn`,
   `host.sessionId`), wie bei Handy, Dokumente und Wächter; auch eine angenommene Verbesserung bindet die neue Frage an
   den neuen Zug. Test `aTurnAnEarlierRouteTookEndsTheQuestionSoALaterYesBuildsNothing`.
2. **mittel – „Stopp“ im Gesprächsmodus beendete die Gerätearbeit nicht** (0a703e28). Während die Akte gebaut wird,
   hört das Mikrofon nicht zu; der Besitzer tippt und sagt „Stopp“. Dieser Zweig (`deliverConversationSpeech`,
   `Decision.STOP`) hielt nur Mission und Dokumentenpult an; die Spur arbeitete weiter, die Eingabe blieb belegt. Jetzt
   merkt sich `runDeviceJob` die Marke der laufenden Arbeit (`ownerAreaDeviceCancellation`), `stopOwnerAreaDeviceJob()`
   bricht sie und ruft den allgemeinen STOPP (`cancelLocalRequest`, der Gesprächsmodus bleibt). Nach dem Ende des Arbeiters
   sagt die Spur „Gestoppt – die Akte ist nicht angelegt.“ Quelltext-Test `theStopWordOfTheHandsFreeConversationEndsTheJobToo`.
3. **gering – Wie-Fragen als Auftrag** (6db114c6). Mit Dokumenten im Gespräch startete etwa „Wie mache ich eine
   Zeitleiste?“ oder „Wie erstelle ich eine Chronologie?“ die Spur. Jetzt nimmt sie
   „wie … ich“ nur mit Akten- oder Dateiwort an („Wie finde ich die Widersprüche in der Akte?“ bleibt ein Auftrag).
   Neue Gegenbeispiele (auch „Wie finde ich Widersprüche?“, „Was ist eine Zeitleiste?“, „Zeig mir die Widersprüche in deiner Antwort“, „Kannst du
   Zitate prüfen?“, ein Zitat „aus dem Internet“) und sechs weitere eigene Sätze gegen die früheren Erkenner der
   Activity (u. a. „Fass die Akte zusammen“, „Gibt es Widersprüche?“, „Zeig mir die Chronologie der Ereignisse“).
4. **Zusammenführen** (79034de3): reine Verschiebung der Marke und von `stopOwnerAreaDeviceJob()` hinter
   `ownerAreaPermissionResult`. Direkt hinter `ownerAreaLanes` fügt die Integration die Figuren-Bühne ein; dort gab
   der Probe-Merge einen Konflikt. Jetzt `git merge-tree` gegen die Integration 0696e7df ohne Konflikt.

**Offen, nicht behoben (gering):**

- Berichte einer fertigen Akte (Widersprüche, Zeitleiste, Zusammenfassung) rechnet die Spur auf dem UI-Thread (linear,
  bei Gesprächsmengen klein).
- Fehlercodes der Laufzeit stehen roh in der Antwort (z. B. „(TIMEOUT)“).
- `say(STARTED)` kommt vor einer möglichen Absage „Ein anderer Auftrag läuft bereits“; der BUSY-Text der Spur ist am
  Gerät nicht erreichbar, weil `sendCurrentInput` bei belegter Eingabe vorher zurückkehrt.
- „Kannst du mir bitte dieses Zitat prüfen?“ gilt als Auftrag (Höflichkeitsform, so gewollt).
- Eine `RejectedExecutionException` beim Start des Arbeiters ließe die Eingabe belegt (nur beim Herunterfahren denkbar).

**An den Koordinator (geteilte Datei, nicht weiter geändert):**

- Zweig erneut zusammenführen (4 Commits; in der Integration steckt d72f91d8).
- **Offen, mittel, nicht sicher – Gesprächsführung (`DialogConductor`, nur in der Integration bzw. stimme 779ded25):**
  Mit eingeschalteter Gesprächsführung geht ein gehörtes „Stopp“ nicht an den klassischen Zweig. Je nach Runde endet
  es bei `cancelWork()` (beendet die Arbeit), bei `haltJobs` → `stopDialogSideJobs(spoken)` (hält nur Mission und
  Dokumentenpult an) oder gar nicht (106: beim Denken läuft keine Erkennerrunde, `CancelWork` sei unerreichbar). Nur im
  Code gelesen, nicht am Gerät. Damit „Stopp“ überall gilt: nach dem Zusammenführen von stimme und akte in
  `stopDialogSideJobs` dieselbe Regel wie im klassischen Zweig,
  `if (!ownerMission.intercept(spoken.trim()) && !ownerDocumentDesk.stop(spoken.trim())) stopOwnerAreaDeviceJob()`.
  Im Zweig der Akte geht das nicht, die Stelle gibt es dort nicht. Die Stopp-Taste beendet die Arbeit in jeder Art.
- Verträgt sich mit 102 (Auto: `ownerAreaLanes.reset()` in `cancelLocalRequest`): `reset()` der Akte-Spur verwirft nur
  die offene Frage, eine laufende Arbeit endet über ihre Marke.
- Allgemein: Ein Chatwechsel bricht eine laufende Spur-Arbeit nicht ab (sie läuft zu Ende, die Eingabe bleibt so lange
  belegt, das Ergebnis wird verworfen); scheitert die Bot-Suche im Bot-Adress-Umweg, ist der Satz weg (089/095).

**Prüfläufe** (`bauen.sh /home/user/wt/a-akte /home/user/wt/a-akte/meine-tests.txt 'at.heinz.deviceai.legal.casefile.*'
'at.heinz.deviceai.lanes.OwnerAreaLanesTest'`; Liste unverändert, 14 Testquellen):

    vorher d72f91d8 (Kopie):          ERGEBNIS tests=122 failures=0 errors=0 skipped=0   gradle rc=0
    neue Tests am alten Code (Kopie): ERGEBNIS tests=25 failures=3 errors=0 skipped=0    gradle rc=1
    Zwischenstand 6db114c6:           ERGEBNIS tests=124 failures=0 errors=0 skipped=0   gradle rc=0
    nachher 79034de3:                 ERGEBNIS tests=124 failures=0 errors=0 skipped=0   gradle rc=0

**Nicht geprüft:** Fold7 mit echtem Modell (Dauer, Wärme, Antwortformat, „Stopp“ mitten im Modellaufruf), der ganze
Sendepfad am Gerät, ein gebauter Zusammenschluss mit der Integration (nur `git merge-tree`), Lint, APK.
