# Gebiet: Wächter – österreichische Fristen und eigene Vorhaben

## Stand

- Zweig `claude/continuum-waechter-20261218`, Arbeitsverzeichnis `/home/user/wt/waechter`.
- Basis `e92a67f7` (APK-Integration), Kopf `b9660f8d` (gepusht, kein Merge). Erbauer bis `0052f812`, Gegenprüfung Recht bis `018e7d30`, Gegenprüfung Technik `56a9c291..b9660f8d`.
- Entwurf: https://github.com/Ullmann27/device-ai/pull/914 (Ziel `claude/continuum-apk-integration-20261218`).
- Spezifikation: `/tmp/claude-0/s/940099583528/scratchpad/beste-idee-spec.md`.
- Paket `at.heinz.deviceai.duewatch`, Spur `OwnerIntentLane.DUE_WATCH`.

Grundsätze:
- Empfohlen wird immer der früheste sichere Tag. Eine spätere Variante gibt es nur mit ausgesprochener Bedingung.
- Fristlänge und Rechtsmittel kommen nur vom Besitzer.
- Fristen und Vorhaben gehen an kein Modell.
- „Keine Rechtsberatung“ steht im Tafeltitel und wird einmal je Gespräch gesagt.

## Gebaut

| Datei | Zweck |
|---|---|
| `duewatch/law/AustrianHolidays.kt` | Gesetzliche Feiertage (Feiertagsruhegesetz) mit RIS-Namen; Werktage; nächster offener Tag für Gericht und AVG |
| `duewatch/law/AustrianDeadlines.kt` | Zustelltag, Rohende, Verschiebung, Hemmung als Alternative mit Bedingung, Vorfrist, Rechenweg (je Regel NOR und Paragraph im Kommentar) |
| `duewatch/SpokenDates.kt` | Gesprochene Tage („ab Montag“, „am 1. Dezember“, „Jänner“), Uhrzeiten, Fristlängen |
| `duewatch/DueWishes.kt` | Erkenner: Fristfall, Vorhaben, Liste, Rechenweg, Kalender, Pflege; harte Ablehnungen (Wissensfragen, fremde Gebiete) |
| `duewatch/DueBook.kt`, `DueFileStore.kt` | Merkbuch JSON v1, atomar geschrieben; ein kaputtes Buch wird nie überschrieben; `replace` für neu gerechnete Fristen |
| `duewatch/DueText.kt` | Alle Sätze und Bühnenanzeigen (D2 zahl, TAFEL Rechenweg, D3 zeitachse); jede Anzeige steht vor einem gesprochenen Satz |
| `duewatch/DueCalendar.kt`, `AndroidDueCalendar.kt` | Entwurf für den Kalender-Editor (`ACTION_INSERT`), Marker; Rückprüfung nur mit vorhandenem READ_CALENDAR |
| `duewatch/DueBriefing.kt` | Briefing-Satz und Kartenzeilen; Begrüßungshinweis DUE_SOON (nur Stufe „Aktiv“) |
| `duewatch/OwnerDueLane.kt` | Die Spur: Rückfragen (Zustellart, Tag, Länge), Vorhaben, Liste, Rechenweg, Erledigt/Verschieben/Löschen, Kalender nur nach Ja |

- Code: 3 412 Zeilen, Tests: 2 095 Zeilen.
- Kein Wecker, kein Hintergrunddienst, kein Netz zur Laufzeit, keine neue Berechtigung.
- Keine Manifest-, Gradle- oder Web-Datei geändert.
- Wiederkehrende Erinnerungen (Koordinator-Entscheidung 2):
  - Die Spur nimmt den Satz an und sagt ehrlich, dass sie wiederkehrende Erinnerungen nicht führt.
  - Nur nach Ja öffnet sie den Kalender-Editor mit dem ersten Termin.
- Nachtrag Gegenprüfung Technik (Einzelheiten unten):
  - Erkenner: keine Verneinung, Bedingung, Ort, Rückblick, keine zwei Aufträge in einem Satz; Fristfall nur aus dem eigenen Bericht über ein Schreiben (keine Frage ohne „?“, kein Auftrag eines anderen Gebiets); „noch nicht abgeholt“ gilt nicht als abgeholt.
  - Erinnerungen in Minuten oder Stunden: ein ehrlicher Satz (kein Wecker, Timer in der Uhr-App), nichts gemerkt.
  - Jede Antwort geht mit leerer Anfrage (`OwnerDueLane.NO_CONTEXT`) an den Host: nichts davon kommt in den Modellkontext. Die Bühnen-Überschrift ist dadurch leer.
  - Ganztägige Kalendervorschläge von UTC-Mitternacht bis UTC-Mitternacht.
  - Gescheitertes Ändern/Löschen wird ehrlich gesagt; nach dem Editor keine Aussage über den Kalender.
- Jede Rückfrage wartet nur auf den unmittelbar nächsten Zug des Besitzers im selben Chat (`host.ownerTurn`):
  - höchstens 2 Minuten, nach dem Öffnen des Kalenders 10 Minuten;
  - nimmt ein anderer Weg den Zug (Modell, frühere Spur), ist die Frage vorbei; ein späteres „Ja“ öffnet keinen Kalender und löscht nichts;
  - Anlass: derselbe Mangel bei Zuhause, Handy und Medien (Brett 093, 095, 097).

## Getestet

Stand nach der Gegenprüfung Technik (`b9660f8d`): 97 Testquellen (die 94 unten, `DueLegalReviewTest`,
`AustrianDeadlinesCrossCheckTest`, `DueTechReviewTest`) und 91 Klassen, alle 91 in den Ergebnisdateien:

    ERGEBNIS tests=1144 failures=0 errors=0 skipped=0
    gradle rc=0

- `git merge-tree` gegen die APK-Integration `8e991b53`: ohne Konflikt (nicht gebaut im zusammengeführten Stand).
- Überschneidungsbericht unverändert „Überschneidungen (3)“; waechter nur bei der bekannten Wassertrinken-Zeile.

Stand des Erbauers – Befehl:

    bauen.sh /home/user/wt/waechter meine-tests.txt <88 Klassen>

Die 94 Testquellen und 88 Testklassen:
- alle Tests unter `duewatch/`, `understanding/`, `lanes/` und `briefing/`;
- `ClaudeAbilityCatalogueTest`;
- alle Tests, die OwnerInitiative oder OwnerContextSuggestions nennen (darunter `OwnerTalkSituationTest` und `DialogueBenchmarkTest`);
- alle Tests unter `smarthome/`, `car/`, `navigation/`, `media/hub/`, `phone/` und `worldview/`.

Ergebnis am Kopf `0052f812` (BUILD SUCCESSFUL, alle 88 Klassen in den Ergebnisdateien):

    ERGEBNIS tests=1117 failures=0 errors=0 skipped=0
    gradle rc=0

Am Stand davor (`29f93dac`) war es `ERGEBNIS tests=1116 failures=0 errors=0 skipped=0`, gradle rc=0.

Probe-Zusammenführung mit der APK-Integration `cc7292de` (62 Commits nach der Basis; darin die Spuren Dokumente,
Akte und Figur in der Registry):
- `git merge-tree` ohne Konflikt; AgentActivity.kt und OwnerAreaRegistry.kt mischen sich selbst.
- Dieselben 94 Testquellen und 88 Klassen im zusammengeführten Stand (nur als Kopie im Notizordner, nicht gepusht,
  danach gelöscht): `ERGEBNIS tests=1129 failures=0 errors=0 skipped=0`, gradle rc=0. Damit auch dort keine neue
  Überschneidung und der Katalog unter 7 500 Zeichen.
- Ein erster Lauf ohne `docs/evaluation/` in der Kopie hatte 13 Fehler (Benchmark-, Briefing-Regressions- und
  Nachrichten-Testdaten fehlten); das lag an der Kopie, nicht am Code.

Zug-Bindung: Der neue Test `OwnerDueLaneTest.aQuestionWaitsOnlyForTheVeryNextTurn` lief zuerst am alten Stand der Spur:
`ERGEBNIS tests=26 failures=1 errors=0 skipped=0`, gradle rc=1 (die Frage wartete nach einem fremden Zug noch). Mit der
Änderung ist er grün.

Neue Tests, 84:

| Test | Zahl | Inhalt |
|---|---|---|
| AustrianHolidaysTest | 8 | |
| AustrianDeadlinesTest | 9 | Prüfvektoren aus der Spezifikation, vor dem Einbau mit eigener Referenzrechnung nachgerechnet |
| SpokenDatesTest | 9 | |
| DueWishesTest | 8 | |
| DueBookTest | 10 | |
| DueTextTest | 11 | |
| OwnerDueLaneTest | 26 | alle Fälle aus § 12.7 und mehr, dazu die Zug-Bindung |
| DueHoloReplayTest | 1 | |
| ContinuumBriefingDueTest | 2 | |

Gegenprobe: drei Regeln absichtlich falsch gesetzt, danach zurückgestellt. Ergebnis `ERGEBNIS tests=17 failures=5`, gradle rc=1.
- Hemmung ohne „einschließlich“: V1 ergibt als Alternative 14.01. statt 15.01.; auch der Fall „elektronisch und Rekurs“ fällt.
- Samstag bei § 26 ZustG ausgeschlossen: Z6 ergibt als Zustelltag 21.12. statt 19.12.
- 24.12. bei Gericht verschoben: Bei V3 fehlt die AVG-Bedingung; die Invariante „Minimum“ ist verletzt (24.12. → 28.12.).

Überschneidungen (`AreaRecognizerOverlapTest`):
- Keine neue Überschneidung. Die sechs neuen Sätze nimmt nur waechter.
- „Erinnere mich jeden Morgen um 7 Uhr ans Wassertrinken“ (gedacht routinen, vorher von keinem Erkenner genommen) geht jetzt an waechter. Das ist nur eine Zeile im Bericht, kein Fehler.

Bühne im echten Browser (Chromium, Playwright):
- Sieben echte Antworten der Spur aus `DueHoloReplayTest` → `app/build/holo-replay/waechter.json`: Frist, Rechenweg, Liste, Liste-lang, Behörde, Elektronisch, Vorbei.
- Je Antwort ist geprüft:
  - die Sprech-Positionen sind nie leer;
  - vor der Stimme ist nichts sichtbar;
  - jede Anzeige erscheint vor dem letzten Wort.
- `tools/command03-native-qa/holo-deck.checks.mjs` mit dieser Wiedergabe:
  - Für Fold und Telefon grün: alle Antworten im Gleichlauf, der Endzustand ändert nichts, kein Querscrollen, keine Seitenfehler. Ebenso der verlorene Lichtimpuls, der fremde Impuls und die Bewegungsregeln, soweit sie vor der D1–D4-Prüfung stehen.
  - Abbruch in Zeile 279 bei `report.shown == ['D1','D2','D3','D4']` (gezeigt waren D2, D3, D4). Diese Prüfung erwartet die vier Anzeigen der Bühnen-Themen; meine Antworten nutzen D2/D3/TAFEL.
  - Deshalb nicht erreicht: die Prüfung, ob das Stylesheet gelesen wurde, die Musterprüfung von `holo-deck.js` und die Zeitgrenzen (Bild nach dem Lichtimpuls). Laut Brett 098 reißt diese Maschine die Zeitgrenzen auch beim Basis-Stand.
- Eigenes Skript `scratchpad/waechter-holo-look.mjs`: 14 Bilder (7 × Fold 834x1112, 7 × Telefon 412x915), alle Prüfungen grün.
- Bilder: `/tmp/claude-0/s/940099583528/scratchpad/waechter-bilder/` (`holo-*.png` aus dem Prüfskript, `waechter-*-{fold,phone}.png`).
- Was man auf den Bildern sieht:
  - D2 „Letzter sicherer Tag 17 Tage, bis Mo 04.01.2027“.
  - D3 Fristverlauf: 21.12. zugestellt, 28.12. Vorfrist, 04.01. letzter Tag, 18.01. nur mit Hemmung.
  - TAFEL „So habe ich gerechnet · keine Rechtsberatung“ mit allen acht Zeilen samt Paragraphen.
  - Bei „Vorbei“ zeigt D2 „vorbei, bis Di 15.12.2026“.
- Befunde für die Bühne (kein Fehler der Spur, auf dem Gerät prüfen):
  - Auf dem Telefon bricht die D3-Zeitachse nach zwei bis drei Punkten ab. Beim Fristergebnis fehlt dort „04.01. letzter Tag“; er steht aber in D2 und auf der Tafel.
  - Auf dem Fold verteilt die Tafel die Zeilen zeilenweise auf zwei Spalten. Die Überschrift „Ergebnis“ steht dadurch rechts neben der Rechenzeile. In Zeilenrichtung ist das lesbar, spaltenweise nicht.
  - Lange Titel werden auf dem Telefon gekürzt („LETZTER SICHERER T…“, „FRISTEN UND VORHA…“).
  - Auf dem Fold-Bild sind die Punkte der Zeitachse blasser als der übrige Text.

## Nicht geprüft (nur auf dem Gerät, Fold7)

1. Samsung-Kalender: Der Editor zeigt Titel, Beschreibung und ganztägig am richtigen Tag, in Winter und Sommer. Der Beginn steht seit der Gegenprüfung Technik auf UTC-Mitternacht (AOSP-Editor, CalendarContract). In Wien ist das 01:00 bzw. 02:00 Ortszeit, also derselbe Tag, ob der Kalender UTC oder Ortszeit liest. Ob Samsung dann einen zweiten Tag zeigt, nur auf dem Gerät.
2. Timed-Vorhaben: 15-Minuten-Termin zur richtigen Uhrzeit; die Kalender-Erinnerung kommt auch bei geschlossener App.
3. READ_CALENDAR: Der Dialog erscheint; die Rückprüfung findet den Marker in der Beschreibung. Auch nach frisch erteilter Freigabe kommt die Antwort (die Freigabe kommt vor onResume zurück, vgl. Brett 100).
4. Rückkehr aus dem Kalender: Die Frage „gespeichert“ besteht noch, auch nach Auf- und Zuklappen.
5. Spracheingabe: „am achtzehnten Dezember“, „vierzehn Tage“, „Jänner“, „RSa“, „Rekurs“ und Ziffern.
6. Bühne:
   - Tafel mit 8 Zeilen innen und außen lesbar.
   - In rest und light bewegt sich nichts.
   - Keine messbare Wärme.
   - Die Bühnen-Befunde oben (D3 auf dem Telefon, Tafel und blasse Zeitachse auf dem Fold, gekürzte Titel).
7. Briefing: gesprochener Fristsatz und Kartenzeile; Begrüßungshinweis nur in „Aktiv“.
8. Antwortzeit unter 300 ms (ohne Kalenderabfrage).
9. Bühne ohne Überschrift für dieses Gebiet (Folge der Behebung zum Modellkontext): wirkt das richtig?
10. „Stopp“ per Stimme während einer offenen Rückfrage oder während der Kalender gelesen wird.
11. Der Satz zu Erinnerungen in Minuten oder Stunden, gesprochen.

## Quellen (RIS, geltende Fassungen, gelesen am 18.12.2026, Abfragen ohne persönliche Daten)

| Regel | NOR |
|---|---|
| § 125 ZPO | NOR12020258 |
| § 126 ZPO | NOR40138482 |
| § 222 ZPO | NOR40124564 |
| § 23 AußStrG | NOR40124990 |
| § 32 AVG | NOR12063019 |
| § 33 AVG | NOR40254631 |
| § 89 GOG | NOR40243585 |
| § 89a GOG | NOR40137949 |
| § 89d GOG | NOR40137951 |
| § 13 ZustG | NOR40096028 |
| § 16 ZustG | NOR40096030 |
| § 17 ZustG | NOR40096031 |
| § 26 ZustG | NOR40096041 |
| § 35 ZustG | NOR40211388 |
| § 1 Feiertagsruhegesetz | NOR40213432 |

Adresse jeweils `https://ogd.ris.bka.gv.at/Dokumente/Bundesnormen/<NOR>/<NOR>.html`.

- Die abgerufenen Wortlaute liegen nur als Prüfhilfe in `/tmp/claude-0/s/940099583528/scratchpad/waechter-ris/` und
  `/tmp/claude-0/s/940099583528/scratchpad/waechter-ris2/`, nicht im Repo.
- § 13, § 16 ZustG und § 89a GOG kamen gegenüber § 16 der Spezifikation dazu (persönliche Übergabe; Zustelldienste
  auch für Gerichte).
- Eigene Nachrechnung der Prüfvektoren: `/tmp/claude-0/s/940099583528/scratchpad/waechter-ref/ref.py` (nur Prüfhilfe).
- Technik (Gegenprüfung Technik), ohne Gerät: Android `CalendarContract.Events` – ein ganztägiger Termin hat die Zeitzone
  UTC und Beginn und Ende auf Mitternacht; der AOSP-Kalender liest ganztägige Zeiten aus `ACTION_INSERT` in UTC.
  Samsung ist nicht geprüft.

## Anschlussstellen (geteilte Dateien, nur hinzugefügt)

Sieben bestehende Zeilen bekamen nur ein Komma oder eine Verlängerung.

| Datei | Änderung |
|---|---|
| `understanding/OwnerIntentOrder.kt` | `DUE_WATCH` im Enum; in PROPOSED nach NAVIGATION, vor CASEFILE (vom Koordinator bestätigt) |
| `lanes/OwnerAreaRegistry.kt` | `add(at.heinz.deviceai.duewatch.OwnerDueLane(host))` |
| `cognitive/OwnerInitiative.kt` | `DUE_SOON(ACTIVE, CONTEXT)` |
| `cognitive/OwnerLaneCatalogue.kt` | `Ability("due_watch", …, mapped = false)`, gekürzt (siehe unten) |
| `briefing/ContinuumBriefingHost.kt` | `ContinuumDueSummary` und `fun due(today): ContinuumDueSummary? = null` |
| `briefing/ContinuumBriefing.kt` | `ContinuumBriefingParts.due`; Satz nach dem Terminsatz; Zeilen vorne in „Offene Arbeit“; `due = runCatching { host.due(date) }.getOrNull()` |
| `AgentActivity.kt` | Briefing-Adapter `override fun due(...)` über `DueBriefing.summary`; zweiter `OwnerSuggestionProvider` mit `DueBriefing.greeting` |
| `OwnerContextSuggestions.kt` | ein Satz im Kommentar |
| Tests | `AreaRecognizerOverlapTest` (when-Zweig `DUE_WATCH -> "waechter"`, sechs Sätze); `ClaudeAbilityCatalogueTest` (Zweig `due_watch` und Schlüssel) |

Die Gegenprüfungen Recht und Technik haben keine geteilte Datei geändert (nur `duewatch/` und dessen Testdaten).

Nicht eingetragen: `understanding/AreaOrders.kt`.
- Die Weiche fragt registrierte Spuren schon über `ownerAreaLanes.winner(it)` (AgentActivity, `otherLaneTakes`).
- `theAnswerGuardKnowsEveryOrderOfTheList` prüft nur Erkenner, die keine Spuren sind.
- Die Zeile wäre also doppelt.

## Abweichungen von der Spezifikation

- Katalogzeile `due_watch` gekürzt:
  - `ClaudeAbilityCatalogueTest` verbietet ein Tagesdatum im Katalog; deshalb „Rechtsstand Dezember 2026“ statt „18.12.2026“.
  - Die Grenze ist 7 500 Zeichen. Mit dem Wortlaut der Spezifikation waren es 7 539, jetzt sind es 7 452.
- `AreaOrders.kt`: nicht eingetragen (siehe oben).
- Wiederkehrende Erinnerungen werden angenommen und ehrlich beantwortet (Koordinator-Entscheidung 2 statt § 14).
- Elektronische Zustellung nach § 35 Abs 5 ZustG:
  - Gerechnet wird ab dem Einlangen.
  - Der fiktive Zustelltag (erster Werktag nach der Verständigung, Samstage gelten nicht als Werktage; § 35 Abs 6 ZustG, § 89d Abs 2 GOG) erscheint nur als Alternative mit Bedingung.
- Feiertagsnamen wie im RIS („Weihnachten“, „Stephanstag“).
- Satz zum Postlauf nach § 89 Abs 1 GOG, § 33 Abs 3 AVG und § 89d Abs 1 GOG.
- Ein schon abgeholter Brief: „ab Montag“ liest den vergangenen Montag. Liegt der erste Tag in der Zukunft, wird nachgefragt.
- Eine Frist ohne Namen heißt „Frist“ (nie „Frist Frist“).
- Die Liste nennt zuerst „Du hast …“, dann Tafel, Zahl und Zeitachse, dann die nächsten Einträge. So kommt jede Anzeige mit der Stimme.
- Ein schon vergangener letzter Tag (Satz J) wird nicht gespeichert.
- Die Neuberechnung fragt neu und ersetzt den Eintrag in einem Schreibvorgang.

## Offene Fragen

An den Besitzer:
1. Fristen auch in der Kundenversion? Die Option `deadlines` steht heute auf true (Koordinator-Entscheidung 1).
2. Ist die Kalenderbezeichnung „Frist (Rekurs) – letzter Tag“ recht?
3. Soll die Begrüßung Fristen auch in der Stufe „Normal“ nennen?

An den Koordinator:
1. Der Katalog hat jetzt 7 452 von 7 500 Zeichen. Bei weiteren Fähigkeiten muss die Grenze steigen.
2. Das Prüfskript `holo-deck.checks.mjs` erwartet D1–D4 für fremde Wiedergaben. Soll es über eine Umgebungsvariable abschaltbar werden?
3. Der Schluss des PR-Texts wird auf dem Weg zu GitHub ersetzt (wie Brett 094): gesendet wurde die verlangte Zeile mit „Generated with Claude Code“ und der Sitzungs-Adresse; gespeichert sind die Sitzungs-Adresse und ein angehängtes „Generated by Claude Code“. Bei der Gegenprüfung Technik wieder so (zwei Versuche, `-f body=…` und `--input`).
4. Die Bühnen-Befunde: D3 auf dem Telefon nach zwei bis drei Punkten abgeschnitten; Tafel-Überschriften im Zwei-Spalten-Raster des Fold.
5. `ownerAreaLanes.reset()` wird beim Chatwechsel nie gerufen (Brett 093). Die Spur bindet deshalb selbst: offene Fragen an Chat und Zug; den wartenden Fall, den letzten Rechenweg und den Satz „keine Rechtsberatung“ an den Chat.
6. Gegenprüfung Technik: Eine Spur-Antwort mit Anfrage landet als Zug des Besitzers im Modellkontext
   (`addNonModelReply` → `LocalContextRetentionPolicy.apply` → `recordNonModel`). waechter übergibt deshalb eine leere
   Anfrage; dann fehlt die Bühnen-Überschrift. Wunsch: eine Host-Art, die eine Überschrift zeigt, aber nichts festhält
   (oder eine `NonModelReplyKind`, die die Anfrage nicht aufnimmt). Andere Spuren mit vertraulichen Sätzen haben
   denselben Weg.
7. Ein „Stopp“ per Stimme beendet offene Rückfragen der Spuren nicht und verwirft späte `runJob`-Ergebnisse nicht
   (gemeinsamer Ablauf).
8. Die gemeinsame Satzliste in `AreaRecognizerOverlapTest` ist nicht erweitert; zwei Sätze, die auch dokumente und handy
   erkennen, stehen im Gebietstest („Öffne das PDF mit dem Beschluss, den ich bekommen habe“, „Schreib Anna eine SMS: Ich habe
   einen Beschluss bekommen“). waechter nimmt sie jetzt nicht mehr.

An verstehen: DUE_SOON steht neben THINK_ALONG und fährt nie im Modellzug mit.

## Gegenprüfung Recht (18.12.2026, Stand 018e7d30)

Unabhängige Prüfung gegen den RIS-Wortlaut der geltenden Fassung, Abfragen ohne persönliche Daten.

Nachrechnung:
- Eigene Referenzrechnung in Python ohne Code der App.
- 1066 Fristfälle: 41 Testvektoren und 1025 erzeugte Fälle 2026–2029, alle Zustellarten, Tage, Wochen und Monate, Monatsende, Enden auf Wochenende, Feiertag, Karfreitag, 24.12. und 31.12., Beginn in und vor beiden Hemmungsfenstern.
- 1826 Kalendertage 2026–2030.
- In der App (`AustrianDeadlinesCrossCheckTest`, Tabellen unter `app/src/test/resources/duewatch/`): 0 Abweichungen.
- Sicherheitsinvariante in der Referenz: 0 Verstöße.

Behoben (je zuerst als roter Test in `DueLegalReviewTest`; Rotlauf tests=15, failures=12):
- hoch: Postkasten – ein beliebiger Tag im Satz galt als Datum des Schreibens; der letzte Tag kam zu spät.
- mittel: hinterlegt – Tag des Findens oder Übernehmens galt als Beginn der Abholfrist.
- mittel: elektronisch – Tag des Öffnens galt als Einlangen.
- mittel: „ab Mittwoch“ fünf Tage voraus galt als kommender Mittwoch; jetzt Rückfrage.
- mittel: Hemmung auch beim Arbeits- und Sozialgericht, in Exekution und Insolvenz angeboten (§ 39 Abs 4 ASGG, § 78 Abs 2 Z 3 EO, § 254 Abs 1 Z 4 IO).
- mittel: G3 erkannte zusammengesetzte Wörter nicht (Einkommensteuerbescheid, Landesgericht für Strafsachen, Strafantrag und andere).
- mittel: Rückfrage ohne Übergabe an jemanden aus dem Haushalt (§ 16 Abs 1 ZustG).
- niedrig: Quelle eines empfohlenen 24.12. bei einer Behörde; Satz zum Postlauf bei festen Tagen.

Offen:
- Monate über ein Hemmungsfenster: Die wörtliche Lesart ist nicht monoton (2 Monate ab 28.12.2026 → 09.03.2027, ab 29.12.2026 → 08.03.2027). Das betrifft nur die bedingte Variante.
- „ab Montag“ bis drei Tage voraus gilt weiter als kommender Tag (S1).
- Bühne: Die Tafel des Fold stellt ab fünf Zeilen zeilenweise zwei Spalten; bei S1 steht „Ergebnis“ über der Hemmungszeile. Auf dem Telefon zeigt D3 nur zwei Punkte. Beides liegt in der geteilten Bühne.

Pflichtlauf (96 Testquellen, 90 Klassen): `ERGEBNIS tests=1132 failures=0 errors=0 skipped=0`, gradle rc=0.

## Gegenprüfung Technik (18.12.2026, Stand b9660f8d)

Unabhängige Prüfung am Stand 018e7d30: Erkenner (a), Rückfragen (b), Merkbuch (c), Kalender (d), Bühne (e),
Anschlüsse und Weg in den Modellkontext (f), ehrliche Sätze (g), Gegenprobe (h). Jeder Mangel zuerst rot in
`DueTechReviewTest` (am alten Stand tests=12, failures=11, gradle rc=1), dann in vier Commits behoben:

- hoch: Sätze zu Fristen und Vorhaben kamen über die Anfrage jeder Antwort in den Modellkontext und in den gespeicherten
  Gesprächsverlauf. Jetzt leere Anfrage (`NO_CONTEXT`), Test mit dem echten `LocalConversationContext`.
- mittel: Verneinte Erinnerungen und Notizen wurden gemerkt („nicht an die Vignette“).
- mittel: Bedingung, Ort, Rückblick wurden Vorhaben (16 Sätze, etwa „wenn ich in Linz bin“); vage Zeiten im Titel.
- mittel: Zwei Aufträge oder zwei Tage in einem Satz wurden ein Vorhaben.
- mittel: 35 fremde Sätze begannen einen Fristfall (Aufträge anderer Gebiete, Fragen ohne „?“, Verneinungen).
- mittel: „noch nicht abgeholt“ galt als abgeholt; „ab Montag“ wurde der vergangene Montag.
- mittel: Ganztägiger Kalendervorschlag begann um Mitternacht Ortszeit (für 04.01.2027 also 2027-01-03T23:00Z); jetzt
  UTC-Mitternacht.
- niedrig: Gescheiterte Änderung sagte „in meiner Liste steht es nicht“; jetzt „meine Liste ist unverändert“.
- niedrig: `DueFileStore.delete` übersah eine nicht löschbare Datei; „Gelöscht“ kam trotzdem.
- niedrig: „nein“/„passt schon“ nach dem Editor behauptete „kein Kalendereintrag“.
- niedrig: „in zehn Minuten“ fragte „Wann?“; jetzt ein ehrlicher Satz, nichts gemerkt.

Gegenprobe: neun Regeln absichtlich falsch, `ERGEBNIS tests=109 failures=14 errors=0 skipped=0`, gradle rc=1; jede
falsche Regel wurde rot (Zug-Bindung, kaputtes Buch, Nein öffnet Kalender, Verneinung, Modellkontext, UTC, fremde
Sätze, „noch nicht abgeholt“, Löschfehler). Danach zurückgestellt.

Bild (Chromium, Fold und Telefon, selbst angesehen): D2 „17 Tage, bis Mo 04.01.2027“, D3 mit vier Punkten (Telefon:
zwei), Tafel 8/8 mit Paragraphen; Liste lang 7/7 mit richtigen Resttagen; oben „Dein Raum · Deine Intelligenz“ statt
des Satzes des Besitzers. Bilder: `/tmp/claude-0/s/940099583528/scratchpad/waechter-bilder/technik-*.png`.

Offen (niedrig, nicht behoben): kein `fsync` beim Schreiben; Zeitzone beim Bau festgehalten; `"v": 1.5` gilt als
Version 1; G12 bietet gemeinsames Ansehen ohne Weg dazu; Sätze Dritter und Sätze in geraden Anführungszeichen beginnen
einen Fall; „Stopp“ (gemeinsam); Abwägung: „Kam heute ein Brief vom Gericht“ ohne „?“ gilt als Frage, „falls ich es
vergesse“ als Bedingung.

Pflichtlauf (97 Testquellen, 91 Klassen): `ERGEBNIS tests=1144 failures=0 errors=0 skipped=0`, gradle rc=0.
