# Gebiet: Zuhause – Geräte im WLAN, Fernseher

## Auftrag des Besitzers

- Eine eigene Smart-Home-KI, „so wie Alexa, nur meine eigene“.
- Geräte per WLAN bedienen: „schalte den Fernseher ein“, auf einen Sender schalten („schalte auf 4, auf 5“, Sender
  beim Namen), aus- und einschalten.

## Bekannt und Grenzen

- Marke und Modell seines Fernsehers sind nicht bekannt; der Entwurf findet Geräte selbst (SSDP, mDNS) und hat je
  Hersteller einen Adapter. Als Brücke für alles Übrige kommt eine vorhandene Zentrale in Frage (z. B. Home
  Assistant über dessen lokale Schnittstelle) – nur als Möglichkeit, nichts voraussetzen.
- Protokolle nur aus Hersteller-Dokumentation oder gut belegten offenen Umsetzungen, mit Lizenz und Quelle.
- Schalten ist eine Wirkung nach außen: über `ToolGate`; was ohne Rückfrage gehen darf (Fernseher), entscheidet der
  Besitzer.
- Neue Berechtigungen (z. B. für Multicast oder Geräte in der Nähe) aufs Brett melden; `NormalInstallManifestTest`
  beachten.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Auswerten von Such-Antworten (SSDP, mDNS), Gerätemodell, Befehlsmodell (ein, aus, Sender,
Lautstärke, Quelle), Zuordnung gesprochener Sendernamen und Zahlen zu Sendern, Aufbau der Nachrichten für zwei
verbreitete Fernseher-Schnittstellen nach Dokumentation.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers
