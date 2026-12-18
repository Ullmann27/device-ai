# Gebiet: Continuum-Coding

## Auftrag des Besitzers (aus seinen Nachrichten vom 17./18.12.2026)

- Eine eigene Seite „Continuum-Coding“, mit GitHub und GitLab verbunden, „wie Codex“.
- Jeder Agent bekommt eine eigene Programmiersprache als Fachgebiet; ein Orchestrator verteilt und führt zusammen.
- „Wenn ich sage, programmiere mir das und das, dann liest er den Code“ – auch den komplexesten – und arbeitet im
  gleichen Stil und mit gleicher Grafik weiter, nahtlos, auf dem heutigen Stand der Technik.
- Planen und neu planen, bis kein besserer Plan mehr gefunden wird.
- „Codierungsstrukturen“, damit er selbst so coden kann wie ein Coding-Agent.
- Er hält das für eine längere Arbeit und will, dass sie sofort beginnt.

## Bekannt und Grenzen

- Vorhandenes wiederverwenden: `cognitive/BoundedAgent.kt` (`BoundedAgentOrchestrator`), `ComputeFabric`,
  `AiContextCompiler`, `LocalModelRuntime`, `ToolGate` (`AgentToolLayer.kt`), der M8-Coding-Worker (Node). Kein
  zweiter Planer.
- Das lokale Modell hat ein kleines Fenster (4 096 Token); starkes Schließen kommt vom Cloud-Gehirn (`ClaudeBrain`).
- Zugang zu GitHub/GitLab nur mit einem Schlüssel, den der Besitzer in der App hinterlegt; nie im Code.
- Seine eigenen Projekte nutzen u. a. Kotlin/Android, JavaScript/HTML/CSS und Godot (GDScript).

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Verzeichnis der Sprach-Experten (Erkennung nach Dateiendung und Inhalt, Bau- und Testbefehle,
Regeln), Stil-Fingerabdruck eines Bestands (Einrückung, Benennung, Zeilenlänge, Klammerstil, Kommentarsprache),
begrenzte Plan-Schleife (planen, prüfen, neu planen, Abbruch wenn keine Verbesserung), Aufteilung eines Auftrags auf
Experten. Dazu ein Entwurf der Seite als eigenständige Datei, noch nicht an die Bühne angeschlossen.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers
