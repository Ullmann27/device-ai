# Gebiet: Continuum-Navigation

## Auftrag des Besitzers

- „ein eigenes Navigationssystem, ein Continuum-Navigationssystem für Autos. Mit holographischer Darstellung, mit
  Spurenvisualisierung“, genaue Spurführung, möglichst 3D-Draufsicht wie bei Tesla; es muss am Android-Auto-Display
  laufen.
- „wirklich was Extravagantes, auch angepasst auf Kia Ceed, also auf mein Display“ – Größe, Auflösung und Rechner
  des Displays klären und alles darauf abstimmen.
- „live ist mit den Satelliten“, „nach dem besten Standard, was heute möglich ist, noch einen besseren Standard“.
- Routen mit laufender Aktualisierung; „wenn ein Unfall passiert, sofort aus den Nachrichten eruieren, scannen und
  in die Route einplanen und sofort, wenn möglich, umleiten“.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/navigation.md` und `recherche/gegenpruefung-1.md` (Berichtigungen gehen vor).

- Machbar mit offenen Bausteinen (Karte MapLibre, Daten OpenStreetMap, Routen Valhalla, Führung Ferrostar, Auto
  über die Car App Library); jede Bibliothek erst nach Meldung mit Lizenz, Gradle gehört dem Koordinator.
- Display: 2018 gab es 5-Zoll-Radio (ohne Android Auto), 7-Zoll-Touchscreen und 8-Zoll-Navigation. Die Auflösung
  steht in keiner geöffneten Hersteller-Quelle. Android Auto liefert 800×480, 1280×720 oder 1920×1080, wie es das
  Autoradio anfordert – Breite, Höhe und Dichte also zur Laufzeit lesen und nie fest annehmen; sichere und
  sichtbare Fläche können sich ändern oder leer sein.
- Spurführung, Abbiegetext und Ankunftszeit gehören in die Vorlagen von Android Auto (Spurbild 500×74 dp,
  Lane/LaneDirection), nicht auf die Kartenfläche. Bewegte Grafik während der Fahrt ist auf geprüften Strecken
  untersagt (eine Ausnahme im Stand). Auf dem Handy-Bildschirm und im Stand gelten diese Auto-Regeln nicht – dort
  ist der Platz für die „extravagante“ Darstellung.
- Die App kann früh zeigen, welche Spur zu nehmen ist; in welcher Spur das Auto fährt, kann sie mit Handy-GPS
  (rund 5 m) nicht wissen. Spurdaten in Österreich: Autobahnen fast vollständig mit Spurzahl, Abbiegespuren nur
  auf etwa 30 % der Autobahn- und 4–9 % der Hauptstraßen-Abschnitte.
- „Live mit Satelliten“ heißt: Position über Satelliten-Ortung, Verkehr, Sperren. Satellitenbilder in Echtzeit
  gibt es nicht – das wird dem Besitzer so gesagt, nicht vorgetäuscht.
- Kartengrundlage wird mit dem Gebiet weltblick geteilt; die Wahl trifft dieses Gebiet und meldet sie aufs Brett.
- Installation aufs echte Autoradio nur über Play (interne Teststrecke). Kein Konto anlegen, nichts kaufen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests in `navigation/`, keine Karte, kein Netz:

1. Spurlogik: `turn:lanes`/`lanes` aus den Kartendaten lesen (auch fehlerhafte und unvollständige Angaben),
   für das nächste Manöver die erlaubten Spuren bestimmen, Lücken ehrlich als „keine Spurdaten“ ausgeben; Abbild
   auf die Formen von Android Auto als reine Tabelle.
2. Anzeige-Zuschnitt: aus Breite, Höhe, Dichte und sicherer Fläche die Maße der eigenen Kartenelemente berechnen
   (drei Auflösungen plus Sonderfälle), mit der 24-dp-Regel für Text.
3. Ereignis-Modell: Verkehrsmeldung → betroffener Routenabschnitt → Entscheidung „umleiten / beobachten /
   ignorieren“ mit Begründungstext. Dazu Recherche: amtliche und offene Quellen für Verkehrsmeldungen in
   Österreich mit Nutzungsbedingungen (keine Nachrichtenseiten automatisiert abgreifen ohne erlaubte Schnittstelle).
4. Text für die Bühne (Orte nach Breite/Länge, Schritte) – die Kugel und die Szene zeichnet die Bühne.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers

