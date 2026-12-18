# Gebiet: Android Auto und Fahrzeugdaten

## Auftrag des Besitzers

- Das Auto „komplett auslesen“ (OBD, Steuergeräte) und die Daten auswerten.
- Die KI am Autodisplay, dazu Uhrzeit; sie antwortet per Sprache; Google-Maps-Navigation per Sprache starten;
  Spotify, YouTube, Netflix über die Apps am Handy steuern.
- Fahrzeug: Kia Ceed 1,6 CRDi, 6-Gang-Schaltgetriebe, Baujahr 2018, Erstzulassung 2019.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/auto-obd.md` und `recherche/gegenpruefung-1.md` (Berichtigungen gehen vor).

- Android Auto ist Handy-Projektion. Laut Kia-Unterlagen 2018 gab es drei Geräte: 5-Zoll-Radio (OHNE Android
  Auto), 7-Zoll-Touchscreen und 8-Zoll-Navigation (beide mit Android Auto, nur per USB-Kabel). Welches Gerät das
  Auto des Besitzers hat, ist offen – Besitzer-Frage.
- Während der Fahrt darf eine App nur die Kartenfläche einer Navigations-/POI-App selbst zeichnen; freie Grafik
  (Kopf der KI, Uhr, Tafeln) verstößt gegen die Play-Regeln NF-2/SA-1. Apps der Car App Library lassen sich nicht
  direkt aufs echte Autoradio installieren (nur über Play: interne Teststrecke oder Internal App Sharing).
- Ohne Play-Konto gehen laut Dokumentation: Nachrichten-Benachrichtigungen (vorlesen, per Sprache antworten),
  eine Medien-App (festes Bild + Text, Ton der KI, Sprachsuche) und ein Vollbild im Stand. Der Nachrichten-Weg
  ist auf geprüften Strecken nur für echte Kurznachrichten zulässig.
- Kein dokumentierter Weg, im Auto ein eigenes Weckwort zu benutzen; das Lenkrad-Sprachsymbol gehört dem
  Google-Assistenten.
- OBD: Ein üblicher Stecker liefert die gesetzlich geregelte Abgas-Diagnose des Antriebs (Livewerte Dienst 01,
  Fehlercodes 03/07/0A, Fahrgestellnummer 09). Was dieser Motor wirklich liefert, zeigt erst die Abfrage der
  Unterstützungs-Bitmasken am Auto. Partikelfilter und andere Steuergeräte brauchen herstellereigene Abfragen;
  die offene Sammlung OBDb/Kia-Ceed (CC BY-SA 4.0) ist für genau diesen Motor ungeprüft, und ihr Projekt bittet
  darum, sich vor einer Veröffentlichung mit seinen Daten zu melden.
- Sicherheit: nur lesen. Kein Schreiben, kein Codieren, keine Stellglied-Tests. Fehler löschen (Dienst 04) nur im
  Stand, nur mit ausdrücklicher Bestätigung über `ToolGate`, mit dem Hinweis, dass Prüfbereitschaften
  zurückgesetzt werden.
- Bluetooth-Berechtigungen, Manifest-Einträge für Android Auto und jede Bibliothek sind Anschlussstellen für den
  Koordinator (Regel 5). Kein Kauf eines Steckers, kein Play-Konto anlegen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests in `car/`, kein Bluetooth, kein Netz:

1. Stecker-Dialog als Automat: Einrichtungsfolge, Erkennen von Nachbauten an ihren Antworten, Zeitüberschreitung,
   „NO DATA“, „SEARCHING…“, mehrteilige Antworten zusammensetzen.
2. Auswertung: Unterstützungs-Bitmasken, Livewerte mit Einheit und Formel (jede Formel mit Quelle), Fehlercodes
   (P/C/B/U), Fahrgestellnummer. Strenge Sperrliste: alles außer den lesenden Diensten wird abgewiesen.
3. Fahrzeug-Steckbrief und Befund in der Sprache der Bühne (Anzeigen, Balken, Tafel) – ohne erfundene Werte:
   Beispiel-Antworten sind nach Norm gebaut und als gebaut gekennzeichnet.
4. Entwurf (nicht gebaut) der Einstiege ins Auto: Nachrichten-Schleife, Medien-Dienst, Übergabe der Navigation.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers

