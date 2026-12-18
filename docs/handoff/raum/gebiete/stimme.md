# Gebiet: Gespräch und Stimme

## Auftrag des Besitzers

- „Ich muss jedes Mal, wenn ich mit der KI rede, auf das Mikrofon tippen … Ich will halt, dass sie kontinuierlich
  zuhört. Und auch nach gewissen Sekunden erst beginnt zum Arbeiten … wenn die KI unsicher ist, kann sie Rückfrage
  stellen.“ Sie muss sich unterbrechen lassen.
- Weckwort: bei „Jarvis“ oder „Hey Jarvis“ erkennt sie, dass man mit ihr reden will.
- „fixe Stimme … von 11 Labs, die auch bleibt, selbst für den Offline-Betrieb“ – persönlich, warm, natürlich.
- Ton: nicht förmlich. Hinweise aus Apps kündigt sie an („darf ich stören?“) – die Quelle der Hinweise gehört zum
  Gebiet handy, das Ansagen und der Ton hierher.
- Ziel in seinen Worten: „eine richtige Hollywood-KI“.

## Bekannt und Grenzen

Pflichtlektüre: `recherche/voice-input.md` (Karte des heutigen Sprach-Eingangs), `recherche/tts-heat-avatar.md`
Teil A (Sprachausgabe), `recherche/conversation-voice.md` und `recherche/gegenpruefung-2.md` (Berichtigungen
gehen vor).

- Heute startet ein Tipp aufs Mikrofon schon den Freisprech-Modus, er wird aber nie von selbst gestartet oder
  gemerkt und bricht an mehreren Stellen ab (Liste in voice-input.md). Unterbrechen per Stimme gibt es, es ist
  aber abgeschaltet und versteckt. Kein Weckwort, keine Rückfrage. Die Stelle ist streng abwechselnd (halb-duplex)
  und durch Tests festgeschrieben – diese Tests und `AgentActivity.kt` ändert nur der Koordinator.
- Android nennt den `SpeechRecognizer` ausdrücklich „not intended to be used for continuous recognition“; die
  Pausen-Einstellungen wirken „depending on the recognizer implementation“. Die heute benutzte Fabrik
  `createOnDeviceSpeechRecognizer` ist als künftig veraltet markiert (Gegenprüfung).
- Wie Android das Mikrofon zwischen eigenem Tonstrom und System-Erkenner aufteilt, ist geräteabhängig – zur
  Laufzeit erkennen (`AudioRecordingConfiguration.isClientSilenced()`), nicht annehmen.
- Ein Mikrofon-Dienst im Vordergrund muss gestartet werden, solange die App sichtbar ist (Android 14+).
- ElevenLabs: Gespeicherte Ausgabe darf außerhalb des Dienstes benutzt werden (Zwischenspeicher, vorab erzeugte
  Sätze). Verboten ist, mit der Ausgabe ein Modell zu trainieren oder zu verbessern – also KEINE eigene
  Offline-Stimme aus diesen Aufnahmen. Ein nie gesprochener Satz kann ohne Netz nicht in dieser Stimme entstehen;
  die Ersatzstimme muss dann hörbar gekennzeichnet sein.
- ElevenLabs lässt die 19 „Default voices“ am 31.12.2026 auslaufen. Die fest eingestellte Stimme
  (`VoiceProfiles.FORMER_VOICE_ID`) steht nicht in dieser Liste (vom Koordinator am 18.12.2026 an der Seite
  geprüft). Ob sie eine Stimme aus der Voice Library ist, die ihr Anbieter zurückziehen kann, ist ohne das Konto
  des Besitzers nicht prüfbar – als offene Besitzer-Frage führen.
- Kein Schlüssel im Code, keine Aufnahme verlässt das Gerät ohne dass es der bestehende Weg schon tut. Neue
  Modelle (Sprach-Erkennung, Pausen-Erkennung, Weckwort) und Bibliotheken erst nach Meldung mit Lizenz (Regel 5);
  Gradle und Manifest gehören dem Koordinator.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests in `voice/dialog/` (das vorhandene Paket `voice/` bleibt unangetastet), Zeit immer von
außen hereingereicht, damit Abläufe auf die Millisekunde prüfbar sind:

1. Ablauf-Automat des Gesprächs: zuhören → Sprache → Pause → Denkpause abgelaufen → arbeiten → sprechen, mit
   Unterbrechen (kurzes Geräusch zählt nicht, Mindestdauer, Stopp-Wort), Weckwort-Zustand bei Ruhe, und den
   Gründen, aus denen der Modus heute endet, als ausdrückliche, prüfbare Übergänge.
2. Ende-der-Äußerung-Regel: verbindet Stille-Dauer, „Satz wirkt fertig“ (als hereingereichtes Signal) und die vom
   Besitzer einstellbare Denkpause in Sekunden; mit Obergrenze, damit nie endlos gewartet wird.
3. Rückfrage-Entscheidung: aus Erkenner-Sicherheit und fehlenden Angaben (hereingereicht) wird „ausführen“,
   „kurz nachfragen“ oder „wiederholen lassen“ – nie raten bei Wirkung nach außen.
4. Stimmen-Speicher als Modell: Schlüssel aus Text, Stimme, Modell und Einstellungen; Liste der vorab zu
   erzeugenden Sätze; Entscheidung „aus dem Speicher / online erzeugen / Ersatzstimme mit Ansage“. Kein Ton, kein
   Netz, keine Dateien in dieser Welle.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

## Entwurf

## Erster Baustein (Dateien, was er kann, was noch nicht)

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

## Rückfragen und offene Entscheidungen des Besitzers

