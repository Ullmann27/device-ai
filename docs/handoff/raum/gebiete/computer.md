# Gebiet: Computer der KI und Desktop-Fassung

## Auftrag des Besitzers

- „vielleicht schaffst du das, einen virtuellen Computer zu bauen“, Linux als Betriebssystem, „die 1000-fache
  Maschinierung und Arbeiten von kleinen Rechenleistungen“ – „Überleg dir was, experimentier, bau selbst“. Er
  will ohne eigenen PC und ohne mehr Arbeitsspeicher auskommen.
- Vorbild: Man sitzt davor, redet, und sieht zu, wie die KI den Computer bedient. Wenn JustizOnline bedient wird,
  muss man zuschauen können. Bedienung schneller und flüssiger – „nicht 10 Sekunden warten“ vor einem Klick.
- „immer 2 Versionen bauen, einmal App-Version und einmal für den Desktop“ – die Desktop-Fassung kann er selbst
  derzeit nicht testen.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/desktop-computer.md` und `recherche/gegenpruefung-2.md` (Berichtigungen gehen vor).

- Vorbild geprüft (Koordinator, 18.12.2026): OpenAI „Skydive in ChatGPT for Mac“, angekündigt 14.12.2026 – die
  KI sieht den Bildschirm, klickt und tippt, zwei Arten „zeigen“ und „machen“, flache Markierungen über dem
  Bildschirm (keine Hologramme), nur macOS. Quellen: https://openai.com/index/meet-skydive/ ,
  https://help.openai.com/en/articles/20001745-using-skydive-on-your-mac . Mitzunehmen: sichtbare Markierung
  dessen, was gleich geklickt wird; zeigen statt machen; ein Halt-Knopf, der sofort wirkt.
- Linux direkt auf dem Fold7 scheidet aus (die nötige Technik fehlt auf Snapdragon-Geräten von Samsung; Termux
  ohne Root ist langsam und heizt). Der Weg der Recherche: ein Linux-Desktop als Container in der Cloud, den die
  KI bedient und den der Besitzer in der App sieht; das Handy ist Zuschauer und Freigeber. Kosten laut Recherche
  rund 6–9 € im Monat oder Startguthaben – nichts buchen, kein Konto anlegen: Kostenliste für den Besitzer.
- Viele kleine Rechner ergeben keinen schnellen Rechner (jedes Wort läuft durch jeden Knoten). Das wird dem
  Besitzer ehrlich gesagt. Die Projektregeln verlangen außerdem, vorhandene Teile zu nutzen (`ComputeFabric`,
  `BoundedAgentOrchestrator`, `ToolGate`, der M8-Arbeiter) – kein zweiter Planer.
- Im Bestand zu lesen: `AndroidLiveComputer`, der Dienst zur Bildschirm-Beobachtung, die Termux- und
  Shizuku-Anbindung, die Web-Werkzeuge. Dort liegt auch die Antwort, warum ein Klick heute lange dauert – mit
  Datei und Zeile belegen, nichts schätzen.
- Anmeldungen macht immer der Besitzer selbst im sichtbaren Browser; die KI verarbeitet keine Zugangsdaten. Jede
  Handlung mit Wirkung nach außen läuft über `ToolGate`.
- Desktop-Fassung laut Recherche: dieselbe Bühne (HTML) in einer schlanken Hülle (Tauri 2) oder im Browser, mit
  einer schmalen Brücke zum Gastgeber. Die vorhandenen Dateien unter `assets/continuum-command03/` sind gesperrt
  (nur lesen, nicht kopieren-und-ändern); Grafikstufe WebGPU nur mit getestetem Rückweg auf WebGL 2.

## Vorschlag für den ersten Baustein

1. Reine Logik mit Tests in `computer/desk/`: Schritt-Modell (ansehen, klicken, tippen, rollen, Taste, warten,
   Ausschnitt festhalten), Ablauf „ansehen → Schritt vorschlagen → Freigabe-Regel → ausführen → prüfen“,
   schnelle Spur (mehrere ungefährliche Schritte ohne neue Rückfrage bündeln, klare Liste was ungefährlich ist),
   Sitzungs-Protokoll als Text für die Bühne und als geordnete Erfassung (Seitentext, Bildausschnitte) für das
   Gebiet akte. Ein Anbieter-Vertrag für „Bildschirm des Handys“ und „entfernter Linux-Desktop“ – ohne Netz-Code.
2. Unter `desktop/` (neu, außerhalb der App): ein Gastgeber im Browser, der die unveränderte Bühne aus dem
   Assets-Ordner lädt und über eine nachgebildete Brücke mit Zuständen füttert, samt Bildprüfung bei 1920×1080.
   Die Hülle (Tauri) nur, wenn die Werkzeuge hier vorhanden sind – sonst als Entwurf mit Kosten und Schritten.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers

