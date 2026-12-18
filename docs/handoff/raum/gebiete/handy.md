# Gebiet: Handy-Fähigkeiten, Vollversion und Kundenversion

## Auftrag des Besitzers

- „Wie wenn ich die KI jetzt mein Handy in die Hand gebe“: Musik, Anrufe, SMS, Anrufliste, WhatsApp, Facebook und
  andere Apps bedienen, immer mit seiner Bestätigung.
- Aus Videos, SMS und E-Mails: zusammenfassen, recherchieren, antworten, vorlesen; live melden mit einer höflichen
  Unterbrechung („hey, darf ich stören?“).
- Lokale Fähigkeiten so weit wie möglich, auch über das hinaus, was öffentlich ginge. Seine Vollversion und eine
  Kundenversion: Das Weitreichende muss „leicht abtrennbar“ sein; gebaut wird immer die Vollversion, die
  Kundenversion ist die veröffentlichte.

## Bekannt und Grenzen

- Karte der Bauvarianten: `recherche/variants-signing.md` (es gibt keine Produktvarianten, nur Gradle-Schalter; eine
  Überlagerung `app/src/notificationAccess` mit `-PcontinuumNotificationAccess=true`).
- `NormalInstallManifestTest` verbietet im normalen Bau u. a. SMS-, Anruflisten-, Anruf- und
  Benachrichtigungs-Berechtigungen. Weitreichendes gehört in eine Überlagerung (Vorschlag `app/src/vollversion`).
- Bedienung fremder Apps geht für eine selbst installierte Vollversion über Bedienungshilfen, Absichten (Intents)
  und Benachrichtigungszugriff. Der Play Store erlaubt selbsttätige Bedienungshilfen-Agents nicht – deshalb nie in
  der Kundenversion.
- Alle Werkzeuge mit Wirkung laufen über `ToolGate` mit Bestätigung. `DeviceToolGateTest` schreibt den Bestand von
  43 Werkzeugen fest; neue Werkzeuge werden als Anschlussstelle gemeldet, nicht selbst eingetragen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Regel, wann eine Meldung den Besitzer unterbrechen darf (Wichtigkeit, Absender, Ruhezeiten,
Fahrt, laufendes Gespräch), Handlungsplan mit Bestätigungsstufen, Bau von Absichten für Anruf, SMS, WhatsApp und
Musik als geprüfte Datensätze. Dazu der Entwurf der Überlagerung „Vollversion“ mit Liste der Berechtigungen und
Dienste.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers
