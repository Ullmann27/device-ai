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
