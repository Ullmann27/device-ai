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

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers
