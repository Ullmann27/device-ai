# Continuum Kommando 03 – Fremdmaterial (Credits)

Diese Notiz hält fest, woher Material in diesem Ordner stammt und unter welcher
Lizenz es verwendet wird. Sie ist eine Arbeits-/Nachweisnotiz, kein Release-Beleg.

## holo-erde.jpg

- **Was:** Equirektangulare Welt-Textur (2048×1024, JPEG), wird in `holo-scene.js`
  (`mapImage.src = BASE + 'holo-erde.jpg'`) als Oberflächen-Textur der Erd-Kugel
  im Hologramm benutzt.
- **Beabsichtigte Quelle/Lizenz:** gemeinfreie Welt-Rasterdaten. Dafür kommen
  ausschließlich Quellen in Frage, die ausdrücklich Public Domain sind und keine
  Namensnennung verlangen, insbesondere **Natural Earth** (naturalearthdata.com,
  Public Domain) oder **NASA Blue Marble** (nasa.gov, frei verwendbar). Beide
  erlauben kommerzielle Nutzung ohne Zustimmung.
- **Offener Punkt (Release-Gate):** Die genaue Byte-Herkunft dieser konkreten
  Datei ist in dieser Sitzung **nicht abschließend verifiziert**. Vor einer
  signierten Veröffentlichung ist die Datei nachweislich gegen eine der genannten
  Public-Domain-Quellen zu belegen (oder durch einen belegten Public-Domain-Download
  zu ersetzen). Bis dahin: nur Entwicklungs-/QA-Zweig, keine Kundenversion.

## Übrige Vorlagen/Assets

- Die ursprünglichen Kommando-03-Vorlagen und Bühnenquellen liegen im
  Unterordner `assets/` mit eigener `LICENSE.ASSETS.md` (CC0) und sind durch
  `tools/command03-native-qa/check-visual-source.mjs` gegen Veränderung gesperrt.
- `holo-scene.js` ist Eigenentwicklung (kein Fremdmaterial).

## Navigation – Live-Karte (holo-map.js, vendor/)

- **MapLibre GL JS 5.24.2** – `vendor/maplibre-gl.js` (UMD-Build, Web-Worker als Blob
  eingebettet) und `vendor/maplibre-gl.css`, unverändert aus dem npm-Paket
  `maplibre-gl@5.24.2` (registry.npmjs.org, Tarball sha256
  `9acd4870b0f816917054f45f2a8bf9525712a04bd3c1f75ed1c48a8ec0d1c00b`, npm-shasum
  `bbc36e865029d30800a7369e7d7d8adfcc9f8b40`). Datei-Prüfsummen (sha256):
  `maplibre-gl.js` `e9981d3455ab05bc493f11b7ec16148d4445335722dc1f48effb8abccf896db9`,
  `maplibre-gl.css` `ab1e70d59ec40465bae7e7030da2f3ccf28133fd502e62bd598eefbadfd7a732`.
  **Lizenz:** BSD-3-Clause (MapLibre contributors; Teile © Mapbox, ebenfalls
  BSD-3-Clause), vollständiger Text in `vendor/LICENSE.maplibre-gl.txt`. Version 5
  statt 6, weil 6 nur noch als ES-Modul ausgeliefert wird.
- **Kartendaten:** Vektorkacheln von **OpenFreeMap** (tiles.openfreemap.org,
  öffentliche Instanz, ohne Schlüssel und ohne Konto) im Schema **OpenMapTiles**,
  Daten **© OpenStreetMap-Mitwirkende** (ODbL). Bedingungen gelesen am 2026-12-18
  (Terms of Service „Last Updated: December 17, 2026“): kostenlos, auch kommerziell;
  Namensnennung Pflicht – die Karte zeigt sie unten rechts
  („© OpenFreeMap · © OpenMapTiles · Kartendaten © OpenStreetMap-Mitwirkende“);
  automatisiertes Sammeln nur im Rahmen der beschriebenen Offline-Downloads.
  Die App holt deshalb nur, was die sichtbare Karte anfragt (kein Vorausladen
  einer Route, kein Massen-Download), höchstens 240 Anfragen je Minute.
  Schrift-Glyphen (Noto Sans) kommen vom selben Dienst.
- Die Kacheln holt **nicht die Bühne** (ihr WebView bleibt ohne Netz), sondern der
  native Kartenkanal `navigation/bild/MapTileChannel.kt` – nur während einer Fahrt
  mit Karte und nur nach dem Internet-Schalter des Besitzers.
- `holo-map.js` (Holo-Kartenstil, Kamera-Ansicht) ist Eigenentwicklung.
- Prüfbild-Daten `tools/command03-native-qa/fixtures/navigation-a2-graz.json`:
  erfundene Beispielfahrt; Geometrie © OpenStreetMap-Mitwirkende (ODbL), einmalig
  über den OSRM-Demodienst ermittelt.
