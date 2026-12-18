# Gebiet: Zuhause – Geräte im WLAN, Fernseher

## Auftrag des Besitzers

- Eine eigene Smart-Home-KI, „so wie Alexa, nur meine eigene“.
- Geräte per WLAN bedienen: „schalte den Fernseher ein“, auf einen Sender schalten („schalte auf 4, auf 5“, Sender
  beim Namen), aus- und einschalten.

- **Nachtrag des Besitzers vom 18.12.2026 (wörtlich im Kern):** Beim Fernseher soll die KI „mit der Steuerkonsole des
  Fernsehers interagieren, mit dem Softwareprogramm“, sich „auslesen, was für Apps installiert sind“. „Die
  Zugriffsberechtigung gebe ich sowieso. Ich meine das wirklich ernst. Also die Bedienhilfe ist sowieso
  eingeschaltet.“ Beispiel: Netflix ist installiert und mit seinem Konto verbunden; sagt er „such Green Mile“, dann
  „gibt er das halt eben ein und sucht mir Green Mile und spielt es ab“. „Das sollte beim Radio genauso
  funktionieren. Also wie ein Smart Home System, nur halt eben auf einem ganz anderen Level.“
  Daraus folgt für den Entwurf (Welle 2):
  1. Je Fernseher-Plattform die dokumentierte Fernbedien-Schnittstelle nutzen, nicht nur Ein/Aus/Sender: Liste der
     installierten Apps lesen, App starten (wenn möglich direkt mit Inhalt), Text eingeben, Tasten senden, Wiedergabe
     steuern, Zustand lesen. Zu prüfen aus Erstquellen: Samsung (Tizen, Fernbedien-WebSocket), LG (webOS, SSAP),
     Android TV / Google TV (Fernbedien-Protokoll mit Kopplung), Roku (ECP), Fire TV, dazu DIAL für den App-Start.
     Jede Aussage mit Quelle; was ein Hersteller nicht dokumentiert, als unsicher kennzeichnen.
  2. „Titel suchen und abspielen“ als Ablauf: App starten -> Suche öffnen -> Text eingeben -> Treffer wählen ->
     abspielen; wo die Plattform einen direkten Verweis auf den Inhalt annimmt, diesen Weg bevorzugen (schneller,
     ohne blindes Tasten). Den Dienst und den Titel liefert `medien` (siehe Brett 010), den Transport liefert `zuhause`.
  3. Rückweg, wenn ein Gerät keine offene Schnittstelle im Netz hat: die Fernbedien-App des Herstellers auf dem
     Handy über die Bedienhilfe bedienen (nur in der Vollversion des Besitzers; mit `handy` abstimmen).
  4. Radio und Lautsprecher genauso: Geräte finden, Sender/Favoriten lesen, Sender beim Namen wählen, Lautstärke,
     Quelle. Zu prüfen: UPnP/DLNA (AVTransport), Frontier-Silicon-Radios (FSAPI), Sonos, Google Cast,
     MusicCast, HEOS – jeweils nur dokumentierte oder gut belegte lokale Wege, mit Lizenz und Quelle.
  5. Einmalige Kopplung am Gerät (Freigabe am Fernseher bestätigen) als geführter Schritt; danach ohne Nachfrage,
     soweit der Besitzer das für dieses Gerät freigibt. Alles über `ToolGate`.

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
