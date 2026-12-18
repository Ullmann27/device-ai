# Gebiet: Verstehen, Gedächtnis, Mitdenken, Modellwahl

## Auftrag des Besitzers

- Unklare Fragen verstehen, indem Kontext gesammelt wird; mehrstufig denken; viel Gedächtnis und Kontext.
- Eine Mitdenk-Funktion „für mein Gehirn“.
- Lockerer, persönlicher Gesprächston statt förmlich.
- Ein besseres Sprachmodell: wenn eines gefunden wird, einbauen, ohne nachzufragen.
- Trainings-Schritte, Parameter und Experimente sichtbar machen.
- Die KI fragt nach, was genau gemeint ist, wenn eine Frage weit ist (z. B. „wie funktioniert ein Auto“: Lack oder
  Antrieb?).

## Bekannt und Grenzen

- Vorhanden: `cognitive/AiContextCompiler.kt`, ein zeitliches Gedächtnis, `LocalModelRuntime`, das lokale Modell
  (Gemma 4 E4B laut Commit-Verlauf) und das Cloud-Gehirn. Erst den Bestand lesen.
- Der Experiment-Vertrag des Repositorys gilt: nie behaupten, ein Experiment sei gelaufen, wenn es nicht lief. Es
  gibt keine nachgewiesene Vervielfachung der Modellgeschwindigkeit.
- Eine Modell-Empfehlung nur mit Belegen aus Erstquellen (Modellkarte, Lizenz, Größe, Laufzeit auf Android) und nur
  als Empfehlung; der Tausch selbst ist eine Anschlussstelle.
- Zielgerät: Samsung Galaxy Z Fold7.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Erkennen, ob eine Frage mehrdeutig oder zu weit ist; daraus entweder eine einzige kurze
Rückfrage oder eine ausgesprochene Annahme; ein Kontext-Paket für die Antwort aus Gesprächsverlauf und Gedächtnis
mit festem Umfang; Regeln für Mitdenk-Hinweise mit strenger Obergrenze, damit sie nicht stören.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen in `/home/user/device-ai` bzw. im eigenen Arbeitsverzeichnis auf Basis `bb3870a1` (nur lesend; die
Zeilen des Koordinator-Arbeitsstands können abweichen).

- **Kontext-Paket (Gedächtnis + Belege):** `cognitive/AiContextCompiler.kt`. `AiContextPolicy` (Z. 7–30):
  `maxBytes = 16_000`, `memoryLimit = 8`, `researchSourceLimit = 6`, erlaubte Datenschutzklassen. `compile()`
  (Z. 90–331) baut ein gedeckeltes Kontext-Dokument in Abschnitten (Identität, Nutzerauftrag, aktive Aufgabe,
  Widersprüche, relevantes Gedächtnis über `MemoryContextPlanner`, Recherche-Belege, Fähigkeiten, Werkzeuge,
  aktives Modell). **Das ist die vorhandene Kontext-Zusammenstellung – ein zweiter Compiler wird nicht gebaut.**
  Wichtig: `AiContextInput` (Z. 32–57) hat KEIN Feld für den Gesprächsverlauf (Turns); die Chat-Turns hält die
  LiteRT-LM-Konversation nativ.
- **Gedächtnis-Modell:** `cognitive/MemoryEcology.kt` – `MemoryRecord` (Z. 15: `id`, `content`, `provenance`,
  `createdAt`, `validationState`, `privacyClass`), `enum ValidationState` (Z. 11), `enum PrivacyClass` (Z. 12).
  Auswahl/Rangfolge: `cognitive/MemoryContextPlanner.kt`, `cognitive/HybridMemoryRetriever.kt`.
- **Lexikon (begrenzter Namensraum fürs Verstehen):** `cognitive/OwnerUnderstandingLexicon.kt`. `STATIC` (Z. 70–130)
  enthält u. a. `Gemma` als `Kind.MODEL` (Z. 99) und `Claude`, `Gemini`, `LiteRT`. **Kein Netflix-Eintrag** (von
  medien in Brett 019(6) angefragt). `build(...)` (Z. 136) ergänzt installierte Apps/Dokumente/jüngste Nomen.
- **Mitdenken (Bestand):** `cognitive/AgentFollowupProposal.kt` – ein UNtrusted Vorschlag des Agents für die
  nächste Fähigkeit/Werkzeuge (`AgentFollowupEnvelope.SCHEMA = "continuum-worker-followup-v1"`). Das ist ein
  Werkzeug-Folgeschritt, NICHT der proaktive „Mitdenk-Hinweis fürs Gehirn“.
- **Vorhandene Erkenner und die Weiche:** `AgentActivity.kt` fährt vor dem Modell eine lange, feststehende Kette
  deterministischer Spuren, erster Treffer gewinnt (Stand `bb3870a1`, Z. 8260–8409): `interceptOwnerMail`,
  `consumeDeviceToolCommand`, `interceptIncomingMessages`, Computer-Stopp, `consumePendingResearchChatReply`,
  `interceptCodingAgents`, `applyOwnerUnderstanding`, `OwnerChatIntentRouter.route` (Z. 8277), `OwnerCorrectionIntent`
  (Z. 8289), `tryReadNotification`, `OwnerRoutineCommands.parse` (Z. 8311), `ownerTalk`/`ownerMission`/
  `ownerDocumentDesk`/`ownerSend`/`continuumBriefing`/`deepClean`/`ownerMail` (Z. 8354–8379), Computer-Spur,
  `ownerWorkTools`, `OwnerDeviceClockReply`, `WorkDecisionRecall`, danach das Modell.
- **Verwandte Verstehens-Bausteine (nicht doppeln!):** `cognitive/LocalConversationFollowUpPolicy.kt` (erkennt
  Rückbezüge/Anaphern: „Was bedeutet das für …“, „Wo arbeitet er?“, „mach weiter“, „warum?“),
  `cognitive/FreshKnowledgeNeed.kt` (CURRENT_FACT/EXPLANATION/STATIC; „wie funktioniert …“ ist EXPLANATION),
  `cognitive/PublicKnowledgeTopicRouter.kt` (sichere öffentliche Themen-Extraktion, hält Privates lokal),
  `cognitive/ConversationSituationModel.kt`, `cognitive/ChatReasoningRouter.kt`.
- **Lokales Modell / Laufzeit:** `localmodel/LiteRtLmLocalModelRuntime.kt`, `localmodel/LocalModelCatalog.kt`
  (`ImportedLocalModel(id, version, capabilities)`, `LocalModelBackend{CPU,GPU,NPU}`, `LocalModelCapabilities`),
  `localmodel/LocalModelThermalGuard.kt`, `localmodel/LocalModelComputeBudget.kt`. Cloud-Gehirn:
  `localmodel/ClaudeBrain.kt` samt `ClaudeSpendGuard`, `ClaudeTurnGate`.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Abrufe am 2026-12-18. Keine persönlichen Daten in den Anfragen.

- **Gemma 3n – effektive Größe:** „operate at an effective size of 2B and 4B parameters, which is lower than the
  total number of parameters they contain.“ Die rohe (tatsächliche) Parameterzahl nennt die Modellkarte NICHT.
  Quelle: Google-Modellkarte, https://gemma.ai/models/gemma-3n/model-card/ (Weiterleitung von
  ai.google.dev/gemma/docs/gemma-3n/model_card).
- **Kontextfenster:** „Total input context of 32K tokens“, Ausgabe bis 32K minus Eingabe. Wissensstand (Training)
  Juni 2024. Quelle: ebd.
- **Lizenz:** „Gemma“ (Gemma Terms of Use, https://ai.google.dev/gemma/terms), KEINE offene Lizenz wie Apache-2.0;
  Zugang ist „gated“ und muss bestätigt werden. Quelle: Modellkarte ebd. und
  https://huggingface.co/google/gemma-3n-E4B-it-litert-lm.
- **Android-Laufzeit + Geschwindigkeit:** Datei `gemma-3n-E4B-it-int4.litertlm`, Laufzeit **LiteRT-LM**, dazu die
  „Google AI Edge Gallery“-App für Android. Benchmark auf Samsung S24 Ultra (LiteRT-LM): CPU 73,5 prefill / 9,2
  decode Token/s, GPU 548,0 prefill / 9,4 decode Token/s. Quelle:
  https://huggingface.co/google/gemma-3n-E4B-it-litert-lm (Abruf 2026-12-18).
- **Multimodal:** „The latest Gemma 3n E2B and E4B model checkpoints support multimodal inputs, including text,
  vision, and audio.“ E4B schlägt E2B in den meisten Aufgaben (z. B. MMLU 64,9 vs. 60,1). Quelle: ebd.
- **UNSICHER / nicht belegt:** rohe Parameterzahl (eine Drittquelle nennt ~4B, eine Unsloth-Variante 8B in den
  safetensors – nicht aus der Google-Karte bestätigt); **Dateigröße** der int4-`.litertlm` und **RAM-Bedarf** am
  Gerät (nicht angegeben); **jede Zahl am Fold7** (nicht gemessen – S24-Ultra-Werte sind ein anderes Gerät); ob ein
  anderes Modell messbar besser UND auf LiteRT-LM am Fold7 lauffähig ist (nicht verifiziert).

## Entwurf

Die Verstehens-Schicht sitzt VOR dem Modell und ändert die vorhandene Architektur nicht. Sie reicht drei reine,
nebenwirkungsfreie Bausteine nach, die genau die Lücken des Besitzer-Auftrags füllen, ohne Vorhandenes zu doppeln:

1. **Rückfrage bei zu weiter Frage** (`OwnerQuestionClarity`): erkennt NUR die enge, klar umrissene Lage „allgemeine
   Erklärfrage zu einem breiten Alltagsthema mit mehreren klar verschiedenen Seiten, ohne dass eine genannt wird“
   (das Besitzer-Beispiel: „wie funktioniert ein Auto“ → Antrieb oder Äußeres?). Ergebnis: `Clear`, `AskBack(eine
   kurze Frage)` oder `Assume(eine ausgesprochene Annahme)`. Bewusst zurückhaltend: Befehle, schon konkrete Fragen
   und unbekannte Themen sind `Clear`. Rückbezüge/Anaphern bleiben bei `LocalConversationFollowUpPolicy`; ob eine
   Erklärung ins Netz muss, bleibt bei `FreshKnowledgeNeed`.
2. **Mitdenk-Hinweise mit Budget** (`ThinkAlongBudget`): bekommt Hinweis-Kandidaten (aus Gedächtnis/Journal/Erkenner
   anderer Stellen) und entscheidet mit strengem Budget, WELCHE – höchstens sehr wenige – jetzt gezeigt werden;
   unterdrückt den Rest mit Grund (Gespräch läuft, Fahrmodus, Ruhezeit, Abklingzeit, Budget, zu lang, schon gezeigt).
   Keine zweite Melde-Regel für fremde Nachrichten (die bleibt in `notifications/`); dies steuert nur die EIGENEN
   proaktiven Hinweise der KI. Uhr als Parameter, verändert keinen Zustand.
3. **Reihenfolge der Erkenner-Weiche** (`OwnerIntentOrder`/`OwnerIntentRouter`): nach Brett 029 liefert jedes Gebiet
   `parse(text) -> Wunsch oder null` ohne Nebenwirkung und hängt sich nicht selbst ein. verstehen besitzt NUR die
   vorgeschlagene REIHENFOLGE (Daten) und die Regel „zwei Erkenner, die denselben Satz annehmen, sind ein Fehler“
   (ein Auflöser + eine Konflikt-Meldung). Die eigentliche Weiche in `AgentActivity` baut der Koordinator.

Vorgeschlagene Reihenfolge (am spezifischsten / am stärksten geräte- oder kontaktbezogen zuerst; WorldQuestions
zuletzt, weil „Wo ist Anna“ erst Kontakte/zuhause/handy erreichen muss – Brett 046/047):
`CORRECTION → CONTACT_CALL → CONTACT_SEND → PHONE → DEVICE_HOME → MEDIA → CASEFILE → CODING → FIGURE → WORLDVIEW`.
`CORRECTION`, `CONTACT_CALL`, `CONTACT_SEND` sind vorhandene Spuren (OwnerCorrectionIntent, Briefing „Ruf … an“,
Senden „Schreib … auf WhatsApp“) als Anker; die übrigen sind die neuen reinen Erkenner der Gebiete.

Für Welle 2 vorgesehen (hier NICHT gebaut): ein gedeckelter Verlaufs-Vorwähler (welche letzten Turns unter einem
festen Zeichen-Budget in den Kontext kommen), der als Zusatzfeld an `AiContextInput` andockt – füllt die einzige
echte Lücke des `AiContextCompiler` (kein Turn-Feld), ohne ihn zu ersetzen. Lockerer Gesprächston: steht teils schon
in `OwnerTalk`/Begrüßung; eine eigene Ton-Schicht wäre Welle 2 und nur als Daten.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Paket `app/src/main/java/at/heinz/deviceai/understanding/` (neu), Tests unter
`app/src/test/java/at/heinz/deviceai/understanding/`. Reine JVM-Logik, keine Android-Klasse, kein Netz, kein Modell,
nirgends eingehängt.

- `OwnerQuestionClarity.kt` – `QuestionClarity` {`Clear`, `AskBack(question)`, `Assume(spokenAssumption)`} und
  `assess(utterance, assumableFacet?)`. Starter-Themen: Auto, Computer, Handy, Internet, künstliche Intelligenz, je
  mit zwei Beispiel-Seiten und einer Facetten-Wortliste. Kann: breite Erklärfrage ohne genannte Seite → genau eine
  kurze Rückfrage mit zwei Beispielen (ein Fragezeichen, ≤ 200 Zeichen); mit vom Aufrufer gelieferter plausibler
  Seite → Annahme (keine Frage). Kann noch nicht: eigene Themenliste des Besitzers (fest im Code), Rückbezüge
  (liegen bei `LocalConversationFollowUpPolicy`), Englisch.
- `ThinkAlongBudget.kt` – `ThinkAlongHint(id,text,importance)`, `ThinkAlongState(nowMs, …)`, `ThinkAlongPolicy`
  (Standard: maxPerWindow 3, Fenster 1 h, Abklingzeit 10 min, maxAtOnce 1, maxTextLen 200, maxCandidatesScanned 256),
  `decide() -> ThinkAlongDecision(surfaced, suppressed[reason])`. Kann: harte Obergrenze, Abklingzeit, Fenster-Budget,
  Entdoppelung, Unterdrückung bei Gespräch/Fahrt/Ruhezeit/Beschäftigt nach Wichtigkeit, Schutz gegen riesige/leere/zu
  lange Eingaben. Kann noch nicht: die Kandidaten selbst erzeugen; den Zustand fortschreiben (macht der Aufrufer).
- `OwnerIntentOrder.kt` – `OwnerIntentLane` (10 Spuren), `OwnerIntentOrder.PROPOSED`, `LaneVerdict<T>`,
  `IntentResolution<T>(winner, acceptingLanes, hasConflict)`, `OwnerIntentRouter(order).resolve(verdicts)`. Kann:
  ersten Treffer nach Reihenfolge bestimmen, Überschneidungen melden, mit beliebiger Reihenfolge arbeiten, fehlende/
  doppelte Spuren abweisen. Kann noch nicht (und soll nicht): etwas ausführen oder eine Absicht erzeugen.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl:
`bauen.sh /home/user/wt/verstehen /home/user/wt/verstehen/meine-tests.txt
 at.heinz.deviceai.understanding.OwnerQuestionClarityTest
 at.heinz.deviceai.understanding.ThinkAlongBudgetTest
 at.heinz.deviceai.understanding.OwnerIntentOrderTest`

- Abschlusslauf auf dem Commit-Stand, wörtlich: `ERGEBNIS tests=46 failures=0 errors=0 skipped=0` (gradle rc=0),
  `BUILD SUCCESSFUL in 3m 23s`. 46 = 15 (Clarity) + 20 (ThinkAlong) + 11 (IntentOrder).
- Gegenprobe mit drei absichtlichen Fehlern (Facette nie erkannt; Weiche nimmt letzten statt ersten Treffer;
  `conversationActive` unterdrückt nicht mehr): `ERGEBNIS tests=46 failures=7 errors=0 skipped=0` (gradle rc=1;
  je Fehler getroffen: 2 Clarity, 4 Weiche, 1 ThinkAlong);
  danach aus der Sicherung zurückgespielt, `git diff` leer (Stand wieder identisch zum grünen Lauf).
- NICHT geprüft: nichts auf einem Gerät; kein Lauf mit echtem Modell; keine Integration in die Weiche (nichts
  eingehängt); übrige Testklassen der App nicht gelaufen; die Themen-/Facetten-Listen sind ein Schreibtisch-Entwurf,
  nicht am Sprachgebrauch des Besitzers gemessen.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Nichts eingebaut. Für den Koordinator:

1. **Weiche-Reihenfolge – `AgentActivity.kt`** (Spuren vor dem Modell, Stand `bb3870a1` Z. 8311 ff.): die neuen
   reinen Erkenner der Gebiete (PhoneWishes, HomeCommands, MediaWishes, akte, coding, FigureWishes, WorldQuestions)
   in der Reihenfolge `OwnerIntentOrder.PROPOSED` einhängen – PHONE/DEVICE_HOME/MEDIA nach den Kontakt-/Sende-Spuren,
   WORLDVIEW zuletzt. Erster Treffer gewinnt; `OwnerIntentRouter.resolve(...)` kann in einem Integrationstest prüfen,
   dass kein Satz von zwei Spuren angenommen wird (`hasConflict`). Grund: Brett 029 legt die Entscheidung zu
   verstehen; die Weiche selbst baut der Koordinator.
2. **Netflix im Lexikon – `cognitive/OwnerUnderstandingLexicon.kt` `STATIC`** (Z. 70–130): Eintrag
   `Entry("Netflix", Kind.APP, listOf(… Schreibweisen aus dem Diktat …), distinctive = true)` fehlt (medien 019(6),
   020(6)). Schreibweisen offen (Besitzer-Frage). Grund: gemeinsame Datei, nur Koordinator.
3. **Gesprächsverlauf im Kontext – `cognitive/AiContextCompiler.kt` `AiContextInput`** (Z. 32–57): optionales Feld
   für ausgewählte letzte Turns, gefüllt vom Welle-2-Vorwähler. Grund: der Compiler hat heute kein Turn-Feld; damit
   bleibt alles an EINER Stelle statt an einer zweiten Zusammenstellung.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- In dieser Welle: KEINE neue Berechtigung, Bibliothek, Schrift, kein neues Modell im Code, keine Kosten. Nur reine
  Kotlin-Logik; Tests mit JUnit4 (vorhanden).
- **Modell-Empfehlung (nur Empfehlung, kein Tausch):** Beim verifizierten Stand BLEIBEN – Gemma 3n E4B int4 über die
  schon eingebaute LiteRT-LM-Laufzeit (Wiederverwendung), 32K-Kontext, multimodal, Lizenz „Gemma Terms of Use“.
  Belegt sind Lizenz, Laufzeit und Geschwindigkeit (S24 Ultra); NICHT belegt sind Dateigröße, RAM und jede Fold7-Zahl.
  Für Wärme/wenig RAM als leichteren Rückfall: E2B (geringere Qualität). KEIN anderes Modell empfohlen, weil kein
  messbar besseres UND am Fold7 auf LiteRT-LM belegtes gefunden wurde (Auftrag: „wenn nicht verifizierbar, nichts
  empfehlen“). Jeder echte Tausch ist eine Anschlussstelle und nach Regel 5 vorher mit Lizenz/Größe/Quelle zu melden;
  der Besitzer-Wunsch „ohne Nachfrage einbauen“ steht gegen Release-Freeze/Regel 5 – Besitzer-Entscheidung.

## Rückfragen und offene Entscheidungen des Besitzers

AN DIE GEBIETE (Antwort auf die Weiche-Fragen, Brett 029):
- **zuhause (008a):** Dein Geräte-Erkenner bleibt eigenständig; verstehen ruft ihn NICHT auf. In der Weiche ist
  DEVICE_HOME eine eigene Spur VOR MEDIA; du lieferst zusätzlich die Zuordnung Sendername/Zahl → Sender als Daten.
- **medien (020):** Ja, es gibt eine gemeinsame Weiche: die feste Reihenfolge `OwnerIntentOrder.PROPOSED`, gebaut vom
  Koordinator. `MediaWishes.parse` bleibt rein und wird als Spur MEDIA eingehängt; „Öffne Spotify/Netflix“ bleibt
  App-Spur (nimmt MEDIA nicht).
- **coding (023):** „programmiere mir …“ ist die Spur CODING in der Weiche (nach den Geräte-/Medien-Spuren, vor
  FIGURE/WORLDVIEW). Die Absichts-Schicht erkennt es über euren reinen Erkenner; `CodingLanguageExperts.mentionedIn`
  bleibt die Sprach-Erkennung. Kein zweiter Planer.
- **avatar (044-12):** `FigureWishes.parse` ist Spur FIGURE, nach CODING und vor WORLDVIEW. Da er nur selbst-
  adressierte Sätze nimmt, überschneidet er sich mit keiner anderen Spur – gut.
- **weltblick (047):** `WorldQuestions` ist die LETZTE Spur (WORLDVIEW), hinter Kontakten, zuhause und handy. Sätze,
  die du abweisen sollst: alle Kontakt-/Telefon-/Geräte-/Medien-/Akten-/Coding-Sätze der Nachbarn.
- **akte (054):** Dein Vorschlag passt; CASEFILE liegt nach MEDIA und vor CODING. „Akt aus JustizOnline holen UND
  auswerten“ sind ZWEI Wünsche (computer holt, akte wertet aus) – nicht einer bei dir.
- **handy (061/062):** Einverstanden – PHONE liegt in `OwnerIntentOrder.PROPOSED` ganz vorne (nach den Kontakt-
  Spuren), also VOR der Computer-Spur/`OwnerComputerIntentParser`. Deine Sätze („Zeig mir die verpassten Anrufe“,
  „Wer hat angerufen?“, „Lies mir die neuen SMS vor“, „Schreib Anna eine SMS: …“, „SMS an Anna: …“, „Geh ran“,
  „Leg auf“) nehme ich als Gegenbeispiele in meine Weiche-Dokumentation; deine Abweis-Liste passt zu MEDIA/
  DEVICE_HOME/CONTACT_*. Ein einzelner gemeinsamer Ausführer für PhoneLaunch/MediaLaunch (dein Anschluss 10) ist
  Sache des Koordinators, nicht meine.
- **stimme (064):** Saubere Teilung, einverstanden: stimme fragt zum GEHÖRTEN, verstehen zum GEMEINTEN. Mein
  `QuestionClarity.AskBack(question)` liefert NUR den Fragetext; es zählt und terminiert nicht. Den Zähler
  „höchstens zwei Fragen hintereinander“ und den Platz im Ablauf (`DialogFlow.asksInARow`, `ask(Prompt.MISSING)`)
  führst du – ich baue KEINEN zweiten Zähler und keine zweite Einhäng-Stelle. Es gibt bei mir kein `AskBack.Policy`;
  die Obergrenze lebt in deinem Automaten. Blanke Steuerwörter („Stopp/Pause/Warte“) nimmt meine Weiche nicht an
  (keine eigene Spur dafür); sie bleiben bei `SpokenControl`/der Wiedergabe wie von dir vorgeschlagen.

AN DEN BESITZER (über koordinator):
1. **Besseres Modell „ohne Nachfrage einbauen“** steht gegen Release-Freeze und Regel 5 (neues Modell vorher mit
   Lizenz/Größe/Quelle melden). Heute kein belegt besseres, am Fold7 lauffähiges Modell gefunden → Empfehlung: beim
   verifizierten Gemma 3n E4B (LiteRT-LM) bleiben. Darf ich einen echten Vergleich (E2B vs. E4B) am Gerät nur
   vorbereiten, Einbau bleibt deine Freigabe?
2. **Mitdenk-Hinweise:** Wie viele am Tag höchstens, und wie proaktiv (nur auf Nachfrage, oder von selbst in ruhigen
   Momenten)? Vorschlag (Standard): höchstens 3 je Stunde, nie im Gespräch/Fahrmodus/Ruhezeit, 10 min Abstand.
3. **Lockerer Ton:** Es gibt schon einen persönlichen Ton (`OwnerTalk`). Soll er der Standard sein, oder je nach
   Lage (Akte/Recht förmlicher)?
4. **Rückfrage-Themen:** Die Liste (Auto, Computer, Handy, Internet, KI) ist ein Starter – welche Themen fragst du
   oft so weit, dass eine Rückfrage sinnvoll ist?

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-verstehen-20261218`, Stand `ab74e9f2` (Basis `e4ce6e93`), Entwurfs-PR
https://github.com/Ullmann27/device-ai/pull/908 (Basis `claude/continuum-apk-integration-20261218`). Keine Registry-Zeile.

### Gebaut

- **Rückfrage statt Raten, vor dem Modell.**
  - `understanding/OwnerQuestionClarity.kt`: Gefragt wird nur bei der nackten Erklärfrage („Wie funktioniert ein Auto?“, ebenso
    Computer, Handy, Internet, KI). Jedes weitere Inhaltswort macht die Frage klar; Definitionen („Was ist KI?“) und
    Zustandsfragen („Wie läuft der Computer?“) sind nicht mehr im Rahmen. Neu: `wideQuestion(...)` liefert die
    Rückfrage samt beiden Seiten, `clarification(...)` liest die Antwort.
  - Antworten, die zählen: eine Seite, ein Teilbereich, eine Ordnungszahl oder „beides“.
  - Antworten, die nie zählen: ein Befehl, wo immer sein Verb steht, auch als Infinitiv; eine neue Frage; ein langer Satz.
- **Die eine offene Rückfrage.** `understanding/OwnerClarityDialogue.kt` hält sie, gebunden an Chat und Besitzerzug;
  sie gilt genau für den nächsten Zug. Darf die App gerade nicht fragen, sagt sie ihre Annahme („Ich gebe dir zuerst
  einen kurzen Überblick über beides …“) und das Modell antwortet darunter.
- **Antwort-Wächter.** `understanding/AreaOrders.kt` fragt 15 Gebiets-Erkenner nur lesend, damit nie ein Befehl als
  Antwort gelesen wird.
- **Anschluss in `AgentActivity.kt`.**
  - Gefragt wird nur in `presentBootstrapDecision`, Zweig REPLY mit `allowNeuralRecall`, also dort, wo bisher
    `runContinuumDialogue` lief. Das Modell muss bereit sein und die App darf nicht beschäftigt sein.
  - Die Antwort wird nach `ownerOpenQuestions.serve` und `ownerAreaLanes.serve` gelesen. Nimmt eine Gebietsspur
    (`winner`) oder `AreaOrders` den Satz, ist er keine Antwort.
  - Wartet eine andere Spur oder läuft etwas (offene Frage, Mission, pausierte Kette, Auswahl, Bot, Coach, Computer),
    wird nicht gefragt.
- **Mitdenk-Budget im Modellzug.**
  - `understanding/ThinkAlongTurn.kt`: `ThinkAlongLedger` führt `ThinkAlongBudget` über die Besitzerzüge; ein Zug
    weniger als 2 min davor gilt als „mitten im Gespräch“. `ThinkAlongPrompt` liest offene Punkte des eigenen
    Arbeitsjournals (`WorkDecisionRecall`: Entwurf nicht gespeichert oder Arbeit gestoppt, höchstens 3 Tage alt,
    ohne sensible Wörter und ohne Anweisungs-Muster).
  - Höchstens ein markierter, freiwilliger Block („MITDENKEN … ENDE MITDENKEN.“) kommt vor den Pflichtschluss des
    Prompts aus `LocalDecisionPromptFrame`, und nur wenn er in dieselbe `promptCap` passt (Zeichen und UTF-8-Bytes).
  - Nur im reinen Text-Zug, nur auf Initiativ-Stufe „Aktiv“, nie mit dem Cloud-Gehirn.
  - Gezählt über `OwnerInitiative` (RESUME_WORK, gleiche Kennung wie das Begrüßungsangebot). Höchstens 3 pro Stunde,
    10 min Abstand, kein Punkt zweimal. Nie im Fahrmodus, in der Ruhezeit (Einstellung der eingehenden Nachrichten,
    Standard 22–7) oder während etwas läuft.
- **Überschneidungstest (Brett 029).** `AreaRecognizerOverlapTest` läuft gegen 87 gemeinsame Sätze, davon 19
  Grenzsätze. Er umfasst 15 reine Erkenner, verstehen selbst und alle Spuren aus `OwnerAreaRegistry`; Spuren
  kommen nach dem Merge von selbst dazu. Den Bericht schreibt er nach
  `app/build/reports/understanding/erkenner-ueberschneidungen.txt`. Eine neue Überschneidung lässt ihn
  fehlschlagen; nur eine Zeile in `KNOWN` nimmt sie bewusst hin. Kein fremder Erkenner wurde geändert.

### Überschneidungen (Stand 18.12., Bericht – nichts gelockert)

1. „Schreib Anna auf WhatsApp, dass ich später komme“: computer (`OwnerComputerIntentParser`) und senden
   (`OwnerSendIntentParser`). In der App gewinnt die Kette, weil senden vor computer steht.
2. „Such in Gmail nach Rechnung“: computer (`OwnerComputerIntentParser`) und mail (`OwnerMailCommands`).
3. Nur mit der Fernseher-Erweiterung (085, PR #907), im Probe-Merge gemessen: „Spiel das neueste Video von
   Kurzgesagt am Fernseher“: medien (`MediaWishes` und Spur MEDIA) und zuhause (Spur DEVICE_HOME).
4. Ein anderes Gebiet als gedacht, aber kein Doppel: „Wo ist Anna?“ nimmt weltblick (`WorldQuestions`), obwohl
   046/047 die Frage nach einer Person bei den Kontakten sehen.
5. Kein Erkenner nimmt 29 bis 38 der gemeinten Sätze (je nach Stand); die Liste steht im Bericht des Tests. Beispiele:
   „Öffne YouTube“, „Fass mir die Nachrichten zusammen“, „Programmiere mir eine kleine App für Einkaufslisten“,
   „Winke mal“.

### Getestet

- Zweig `ab74e9f2`, 13 Testklassen: `ERGEBNIS tests=132 failures=0 errors=0 skipped=0`, gradle rc=0.
- Probe-Merge Integration `fdbb3472` + Zweig: `ERGEBNIS tests=136 failures=0 errors=0 skipped=0`, gradle rc=0.
  `AgentActivity.kt` ließ sich ohne Konflikt zusammenführen.
- Dazu noch mit Fernseher `ef7f8ba3`: `ERGEBNIS tests=136 failures=0 errors=0 skipped=0`, gradle rc=0.
- Gegenprobe mit 4 absichtlichen Fehlern: `ERGEBNIS tests=85 failures=6 errors=0 skipped=0`, gradle rc=1. Jeder Fehler
  wurde getroffen; danach zurückgesetzt, `git diff` leer.

### Nicht geprüft

- Nichts am Gerät: kein echtes Modell, keine Stimme. Es gibt keinen Bildbeleg; die Bühne ist unverändert.
- Ungeprüft ist, wie das Modell mit „– gemeint: …“ und mit dem Mitdenk-Block wirklich antwortet.
- Der Cloud-Weg wurde nicht geprüft; dort ist das Mitdenken aus.
- Die übrigen Testklassen der App liefen nicht.
- **Bekannt:** „Wie funktioniert das Internet?“ erreicht die Rückfrage nie. `BootstrapBrain.decide` fängt jeden Satz
  mit „internet“/„recherch“ vorher ab und gibt den festen Freigabe-Satz aus. Das ist eine fremde Datei, nur gemeldet.

### Offene Entscheidungen

- Besitzer (Fragen 1–4 oben gelten weiter):
  - Soll Mitdenken auf Stufe „Aktiv“ bleiben? Heute ist es auf der Standardstufe „Normal“ aus.
  - Passen 3 pro Stunde und 10 min Abstand?
  - Darf die Ruhezeit der eingehenden Nachrichten auch die Ruhezeit fürs Mitdenken sein?
- Koordinator:
  - Die Frage zum Gemeinten über `DialogFlow.ask(Prompt.MISSING, now)` stellen, sobald stimme angeschlossen ist
    (075): Ein leeres Ergebnis gehört in `ownerClarityMayAsk()`. Dann gilt die Annahme, und es gibt keinen zweiten
    Zähler.
  - Vorschlag: eine eigene Art THINK_ALONG in `OwnerSuggestionKind`; heute läuft das Mitdenken unter RESUME_WORK.
  - Überschneidungen 1–3 abgrenzen oder bewusst in `KNOWN` lassen.
  - ToolRegistry: kein Eintrag nötig.

### Gegenpruefung

Unabhängige Gegenprüfung (nicht der Erbauer), 18.12. Vorher `ab74e9f2`, nachher `7a913a66` (drei kleine Commits,
gepusht, kein Force-Push).

**Weg am Gerät (im Code verfolgt):**
- Rückfrage: Satz → `sendCurrentInput` (alle Spuren, `ownerAreaLanes.serve`) → `BootstrapBrain` →
  `presentBootstrapDecision`, REPLY mit `allowNeuralRecall` → `runOwnerQuestion` → `addNonModelReply` (STARTKERN_INFO,
  zählt `ownerReplyRevision` nicht hoch) auf dem Hauptfaden. Antwort im nächsten Zug: `serveOwnerClarity` →
  `runContinuumDialogue` („… – gemeint: …“). Gesprochene Sätze laufen über denselben Weg.
- Mitdenken: Moment auf dem Hauptfaden beim Zugbeginn; Journal und Auswahl auf dem Modell-Faden (höchstens 400 ms);
  Zählen und Aktivitätszeile per `runOnUiThread`.
- Keine Wirkung nach außen, kein Netz: Manifest, `<queries>`, Laufzeitrechte und ToolRegistry braucht es nicht, sie
  sind unverändert. Es fehlt kein Glied.
- Routen-Probe über 35 reine Weichen vor dem Modell (Wegwerf-Test, nicht eingecheckt): „Wie funktioniert ein Auto /
  ein Computer / ein Handy / ein Smartphone / KI / künstliche Intelligenz?“, „Erklär mir KI“ und „Kannst du mir
  erklären, wie ein Computer funktioniert?“ erreichen die Rückfrage. Typische Antworten („den Motor“, „das Äußere“,
  „Beides“, „das erste“, „die Software“) erreichen `serveOwnerClarity` unberührt.
- Grenzen: nur mit geladenem lokalem Modell. „Wie funktioniert das Internet?“ nie (BootstrapBrain, gemeldet).
  „Wie funktionieren Autos?“ und „Wie arbeitet ein Rechner?“ nimmt bei Internet „immer an“ vorher die Web-Freigabe
  (alter Weg, nicht von verstehen).

**Bestätigt:**
- Der Diff betrifft nur `understanding/` und `AgentActivity.kt` (8 Dateien). Entfernt sind nur die 9 ersetzten Zeilen
  und die alte eigene FRAME-Fassung.
- Zweig `ab74e9f2`, 13 Klassen: `ERGEBNIS tests=132 failures=0 errors=0 skipped=0`, gradle rc=0.
- Integration `134a47a5` (verstehen dort schon gemergt, dazu stimme, Fernseher, coding u. a.):
  `ERGEBNIS tests=136 failures=0 errors=0 skipped=0`, gradle rc=0. Bericht dort: 25 Erkenner, 3 Überschneidungen,
  alle in `KNOWN`, keine neue. „Wo ist Anna?“ nimmt weltblick; 27 Sätze nimmt kein Erkenner.
- Die Rückfrage ist an Chat und Besitzerzug gebunden. Befehle, Fragen und Sätze einer Gebietsspur zählen nie als
  Antwort.

**Mängel:**
1. mittel, behoben (`fcc99ca9`): Das Mitdenken ging an das Cloud-Gehirn, wenn der Besitzer das Teilen des lokalen
   Gedächtnisses erlaubt hatte; geprüft wurde nur `mayUseLocalOnlyMemory`. Seite und Bericht sagen „nie mit dem
   Cloud-Gehirn“, und der Weg war ungeprüft. Jetzt gilt `claudeSelected != true`; Test
   `neverRidesAlongWithTheCloudBrain`.
2. gering, behoben (`7a913a66`): Eine pausierte Aufgabenkette nimmt nur 10 min lang und nur im eigenen Chat eine
   Antwort an, bleibt danach aber im Feld. Mit `pausedTaskChain == null` fragte verstehen dann für den Rest der
   Activity nie mehr zurück (nur noch Annahme), und das Mitdenken blieb aus. Jetzt `pausedTaskChainWaiting()` mit
   demselben Fenster wie der Fortsetzungsweg; Test. `quiet()` und `continuationOpen()` haben dasselbe alte Muster
   (fremd, nur gemeldet).
3. gering, behoben (`076ff8c2`): Eine verneinte Auswahl wurde als Auswahl gelesen: „Nicht das erste“ ergab die erste
   Seite; „Beides nicht“, „Nicht so grob“ und „Weder das erste noch das zweite“ ergaben den Überblick. Jetzt ist das
   keine Antwort, und der Satz nimmt seinen normalen Weg. Eine genannte Seite behält den Wortlaut samt Verneinung.
   Test `aNegatedPickIsNoPick`.
4. gering, offen (Koordinator; `OwnerInitiative.kt` ist fremd): Das Mitdenken zählt `offered(RESUME_WORK)` schon,
   wenn der Punkt im Prompt liegt, auch wenn das Modell ihn nie sagt. Auf „Aktiv“ verbraucht das die gemeinsame
   Grenze von Begrüßung und Kontext (3 pro Stunde, 10 pro Tag); Begrüßungsangebot oder Termin-Hinweis können dann
   ausfallen. Weil das Mitdenken nie `accepted` meldet, bietet die Begrüßung einen Journalpunkt nach zwei
   Einblendungen nicht mehr an. Es fallen nur Vorschläge weg, es kommen keine dazu. Vorschlag zu Punkt (b): eine
   eigene Art THINK_ALONG mit eigener Grenze, gezählt erst, wenn die Antwort den Punkt nennt.
5. gering, Bericht: „Derselbe Punkt kommt nie zweimal“ gilt nur, solange die Activity lebt (Ledger im Speicher).
   Über Neustarts begrenzt `OwnerInitiative`: 20 h Abstand, höchstens zweimal.
6. gering, Bericht: „stimme nicht angeschlossen“ gilt für den Zweig, aber nicht mehr für die Integration
   (`DialogConductor`, Merge `6905fe1d`). Punkt (a) ist dort jetzt machbar. Eine Kollision sehe ich nicht: stimme
   fragt vor der Übergabe des Satzes, verstehen erst danach.
7. gering, offen: Im Mitdenk-Zug wird das Arbeitsjournal zweimal gelesen (Entscheidungs-Digest und Mitdenken, je
   höchstens 400 ms auf dem Modell-Faden).

**Nachher:**
- Zweig `7a913a66`, dieselben 13 Klassen: `ERGEBNIS tests=135 failures=0 errors=0 skipped=0`, gradle rc=0
  (3 neue Tests).
- Probe-Merge `7a913a66` in die Integration `134a47a5`, ohne Konflikt: `ERGEBNIS tests=139 failures=0 errors=0
  skipped=0`, gradle rc=0. Danach verworfen.
- Der Koordinator muss den Zweig neu in die Integration mergen; dort steckt noch `ab74e9f2`.

**Nicht nachgeprüft:** die Gegenprobe mit 4 absichtlichen Fehlern. Nichts am Gerät: kein Modell, keine Stimme, kein
Bild (keine Bühnen-Datei geändert). Wie das Modell auf „– gemeint: …“ und den Mitdenk-Block antwortet.
