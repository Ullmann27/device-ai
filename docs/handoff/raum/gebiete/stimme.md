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

Gelesen am 18.12.2026, nur lesend. Zeilen auf dem Stand `bb3870a1` (Basis aller Gebietszweige). Im Verzeichnis des
Koordinators liegen die hinteren Zeilen von `AgentActivity.kt` um rund 137 höher (dort `onChatMicrophoneTap` 19290).

**Freisprech-Modus (streng abwechselnd, durch Tests festgeschrieben)**

- `cognitive/ContinuousConversationMode.kt` (401 Zeilen): Zustände `OFF, LISTENING, THINKING, SPEAKING, RESUMING,
  PAUSED` (15), Entscheidungen (16), Hörfenster `silenceWindowMs` (40), `suspendForBackground` (84), `sendRejected`
  (204), `stopAssistantSpeech` (234), `ownerTap` (269), Grenzen 326–353 (`DEFAULT_SILENCE_WINDOW_S = 120`,
  `MAX_SILENCE_WINDOW_MS = 600_000`, `FOREGROUND_GRACE_MS = 15_000`), Stopp-Wörter 382–385, Pause-Wörter 386
  (`pause, pause bitte, warte, warte kurz, kurz warten`), `command()` 389: nur eine ganze Äußerung ist ein Befehl.
- `AgentActivity.kt`: feste Wartezeiten 170–172 (450, 300, 900 ms); Modus-Objekt 399; `ownerTurnAssembler` 414;
  langes Drücken 19147; Tipp 19153; `toggleContinuousConversation` 19176 (verweigert bei `busy ||
  botLookupPending`); `applyConversationSpeech` 19223; `deliverConversationSpeech` 19243;
  `onConversationListenFailed` 19298; `speakConversationLatencyCue` 19348; `onVoiceBargeIn` 19381;
  `checkConversationReplyIdle` 19388; `onConversationSpeechFinished` 19398; `recoverForegroundConversation` 19567;
  `resumeConversationAfterReply` 19588; `startVoiceInput` 19602; `cancelSpeechInputScope` 19107;
  `stopConversationState` 19121.
- Der Modus wird nie von selbst gestartet und nicht gemerkt: Er beginnt nur in `onChatMicrophoneTap`.

**Wo der Modus heute endet oder bis zum nächsten Tipp pausiert** (`AgentActivity.kt`)

| Zeile | Anlass | heute |
|---|---|---|
| 19148, 19178 | langes Drücken, erneutes Umschalten | aus |
| 19283 | Stopp-Wort („Stopp“, „Halt“, „Ende“ …) | aus |
| 19172, 19580, 19596 | neue Chat-Sitzung | aus |
| 19268 | Auftrag läuft in einem eigenen Dialog weiter | aus |
| 19646 | Recherchefreigabe geändert | aus |
| 19744 | Mikrofon nicht freigegeben | aus |
| 15181 | Wärmemessung | aus |
| 19211, 19569 | Activity wird beendet oder ist nicht mehr vorn | aus |
| 19286 | Pause-Wort („Pause“, „Warte“ …) | Pause bis Tipp |
| 19271 | Nachricht nicht gesendet, bleibt als Entwurf | Pause bis Tipp |
| 11988, 19408 | Antwort wurde unterbrochen | Pause bis Tipp |
| 19594 | offener Dialog oder Entwurf | Pause bis Tipp |
| 19319 | Hörfenster ohne Worte abgelaufen, oder Erkenner-Fehler nach den Wiederholungen | Pause bis Tipp |
| 1076–1079, 19582 | App im Hintergrund (15 s Schonfrist, danach Pause) | Pause bis Tipp |

**Sprach-Eingang**

- `AndroidOnDeviceSpeechInput.kt`: Fabrik `createOnDeviceSpeechRecognizer` (45); Zeitgrenze 30 s je Runde (59);
  `EXTRA_PARTIAL_RESULTS = false` (74); `EXTRA_PREFER_OFFLINE` (75); beide Pausen-Extras mit
  `SENTENCE_END_SILENCE_MS = 3_000` (76–77, 200); `onBeginningOfSpeech`, `onEndOfSpeech` und `onPartialResults` sind
  leer (94, 97, 127); `onResults` liefert genau einen Text (125). Beginn und Ende der Sprache sowie Teiltexte kommen
  also heute nirgends an.
- `cognitive/OwnerTurnCompletion.kt`: `looksUnfinished` (31) ist die Text-Regel „Satz wirkt unfertig“;
  `OwnerTurnAssembler` (57) hält ein unfertiges Stück und fügt es mit dem nächsten zusammen.
- Unterbrechen per Stimme: `AndroidBargeInMonitor.kt` (133) mit `cognitive/VoiceBargeInDetector.kt` (23). Es ist
  über `voiceBargeInEnabled()` (`AgentActivity.kt` 426–427, Einstellung `voice_barge_in`, Standard aus) abgeschaltet;
  der Schalter liegt in `showConversationSettings` (6951, 6977).
- `AndroidManifest.xml`: `RECORD_AUDIO` (7), `FOREGROUND_SERVICE` (17). `FOREGROUND_SERVICE_MICROPHONE` fehlt.

**Sprachausgabe und Stimme**

- `voice/VoiceProfiles.kt`: `FORMER_VOICE_ID` (87; der Kommentar in 86 nennt die Stimme „Maya – Warm Californian“),
  `MODEL_ID` (94), `elevenLabs(selection)` (124), `requestBody` (127), `TEST_SENTENCE` (186).
- `AndroidMayaSpeech.kt` (23, 29): Aufruf `…/with-timestamps?output_format=pcm_24000`. In dieser Datei und in
  `voice/` habe ich keinen Zwischenspeicher für erzeugte Sätze gefunden; jeder Satz wird neu erzeugt.
- `voice/VoiceFallbackNotice.kt` (9): vier Ursachen der Ersatzstimme; der Wechsel wird einmal je Ursache gemeldet.
- `voice/SpeechTextShaper.kt` (18) `shape`; `cognitive/ConversationRegister.kt` (93, 124): 16 kurze Lebenszeichen
  („Mhm, Moment.“), heute nur mit der Gerätestimme.
- `AgentActivity.kt`: `speakReplyText` 12085, `speakNextChunk` 12134, `onMayaPieceFailed` 12183,
  `interruptReplySpeech` 11982, `elevenAvailable` 489, `showVoicePicker` 6922, `showMayaVoiceSettings` 7101.

**Ansagen aus Apps (Bestand, gehört nicht mir; siehe Brett 035 und 042)**

- `notifications/IncomingMessageDialogue.kt`: `quiet()` (40) sagt, ob gerade Ruhe ist; `IncomingMessageWording.offer`
  (65, 136) formuliert „Hey, darf ich dich kurz stören? …“ mit eingesetztem Inhalt. Umgesetzt in `AgentActivity.kt`
  13631.
- `notifications/NotificationAnnouncementPolicy.kt` (101) `AnnouncementState`, gefüllt in `AgentActivity.kt`
  19418–19422.
- `presentNotificationAnnouncement` (`AgentActivity.kt` 19447) spricht bewusst nur mit der Stimme des Geräts:
  „private notification content never goes to a network voice“ (19462–19464).

**Was es nicht gibt:** kein Weckwort, keine Rückfrage, keine einstellbare Denkpause, kein Selbststart, keine
Teilergebnisse, keinen Speicher der festen Stimme, keine Regel für ein laufendes Telefonat.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Abrufdatum überall 18.12.2026. In keinem Abruf standen Daten des Besitzers. „Selbst geöffnet“ heißt: Ich habe die
Seite in diesem Lauf abgerufen. Die Android-Seiten kamen als ganzer Text an; die Seiten von GitHub und ElevenLabs
las ich über einen zusammenfassenden Abruf, der wörtliche Stellen herausgibt. Alles Übrige stammt aus
`recherche/conversation-voice.md` mit den Berichtigungen aus `recherche/gegenpruefung-2.md` und ist so gekennzeichnet.

**Zuhören (selbst geöffnet)**

- Android nennt den Erkenner ungeeignet für Dauerbetrieb: „As such this API is not intended to be used for continuous
  recognition, which would consume a significant amount of battery and bandwidth.“ Alle Aufrufe gehören auf den
  Haupt-Faden. Die heute benutzte Fabrik trägt den Vermerk „This method was deprecated in API level 10000. Use
  SpeechRecognizer.createSpeechRecognizer(Context) with RecognizerIntent.EXTRA_PREFER_OFFLINE instead.“ (10000 ist
  der Platzhalter für eine noch nicht erschienene Stufe.) Die Sicherheit je Ergebnis ist freiwillig:
  „This value is optional and might not be provided.“
  https://developer.android.com/reference/android/speech/SpeechRecognizer
- Die Pausen-Einstellungen sind nicht zugesichert: „Depending on the recognizer implementation, these values may have
  no effect.“ Teilergebnisse ebenso: „The server may ignore a request for partial results in some or all cases.“
  https://developer.android.com/reference/android/speech/RecognizerIntent
- Mikrofon-Dienst im Vordergrund: Berechtigung `FOREGROUND_SERVICE_MICROPHONE`, Typ `microphone`, dazu erteiltes
  `RECORD_AUDIO`. „you cannot create a microphone foreground service while your app is in the background and you
  cannot launch a microphone foreground service from a BOOT_COMPLETED receiver, with a few exceptions“.
  https://developer.android.com/develop/background-work/services/fgs/service-types
- Mikrofon teilen: „Two ordinary apps can never capture audio at the same time.“ „Ordinary“ sind vom Nutzer
  installierte Apps, „privileged“ vorinstallierte. Wer stummgeschaltet wird, erfährt es über
  `AudioRecordingConfiguration.isClientSilenced()`; der Rückruf muss vor dem Start der Aufnahme angemeldet sein.
  Bei einem Telefonat gilt: „The call always receives audio.“
  https://developer.android.com/media/platform/sharing-audio-input
  UNSICHER: Wie Android zwischen einem eigenen Tonstrom und dem vorinstallierten System-Erkenner teilt, steht dort
  nicht. Das ist geräteabhängig und muss zur Laufzeit erkannt werden.

**Ende der Äußerung, Unterbrechen (selbst geöffnet)**

- Silero VAD (Sprache ja oder nein): „Published under permissive license (MIT)“, „JIT model is around two megabytes
  in size“, „One audio chunk (30+ ms) takes less than 1ms to be processed on a single CPU thread“.
  https://github.com/snakers4/silero-vad
  Die Zeitangabe stammt vom Projekt selbst und ist keine Messung am Telefon.
- Smart Turn v3.2 (ist der Satz fertig, aus dem Ton): „This is a truly open model (BSD 2-clause license).“ Deutsch
  ist gelistet. Eingang „16kHz mono PCM audio“, höchstens 8 Sekunden, 8 MB in der CPU-Fassung.
  https://github.com/pipecat-ai/smart-turn
  UNSICHER: Für die heutigen Gewichte ist weder eine Trefferquote für Deutsch noch eine Laufzeit am Telefon
  veröffentlicht (Berichtigung der Gegenprüfung: Die 96,14 % gelten für v3.0 auf Server-Prozessoren).

**Weckwort (selbst geöffnet)**

- microWakeWord steht unter Apache 2.0. https://raw.githubusercontent.com/kahrendt/microWakeWord/main/LICENSE
- Die fertigen Modelle ebenso: „Apache License 2.0“, „There are no separate or additional terms for the model
  binaries.“ https://raw.githubusercontent.com/esphome/micro-wake-word-models/main/README.md
- Die Modelldatei für „Hey Jarvis“ nennt `trained_languages: en`, Schwelle 0,97.
  https://raw.githubusercontent.com/esphome/micro-wake-word-models/main/models/v2/hey_jarvis.json
  UNSICHER: Wie gut ein mit Englisch trainiertes Modell die deutsche Aussprache trifft, ist nirgends gemessen. Ein
  Modell für das bloße „Jarvis“ ohne „Hey“ habe ich nicht gefunden.

**Stimme (selbst geöffnet)**

- Erzeugte Sprache darf außerhalb des Dienstes benutzt werden: „you are permitted to use such Output outside of the
  Services but always subject to these Terms“ (Abschnitt 4(a), Stand 09.10.2026).
  https://elevenlabs.io/terms-of-use-eu
- Verboten ist „Using our Services or Output to develop, train, fine-tune, or improve any AI model or service“ und
  „including Output in a dataset used for any of those purposes“ (Abschnitt 12, Stand 09.10.2026).
  https://elevenlabs.io/use-policy
  Genauer als bisher auf dieser Seite: Das Verbot steht in der Nutzungsrichtlinie, nicht im Vertragstext selbst.
- „All our Default voices will expire on December 31, 2026“; die Seite listet 19 Namen (Roger bis Bill). „Maya“ ist
  nicht darunter. Ich habe nach dem Namen aus dem Code-Kommentar verglichen, nicht nach der Kennung.
  https://elevenlabs.io/docs/help-center/product/voices/my-voices/what-are-default-voices.md
  Diese Seite enthielt eine eingebettete Aufforderung, per Befehlszeile eine Rückmeldung zu senden. Nicht befolgt.

**Aus der gegengeprüften Recherche übernommen, von mir nicht erneut geöffnet**

- Ab Ziel-Stufe Android 14 wirft das Anlegen eines Mikrofon-Dienstes aus dem Hintergrund eine `SecurityException`;
  Ausnahmen nur für Systemteile, Widget- und Benachrichtigungs-Tipp und die Standard-Assistenz-App.
  https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Moonshine: deutsche Streaming-Erkennung unter MIT (123 Mio. Parameter 7,5 % Fehlerquote, 34 Mio. 12,0 %; das sind
  Parameterzahlen, keine Dateigrößen). https://moonshine-voice.readthedocs.io/en/latest/models/available-models/
- openWakeWord: Code Apache 2.0, die Modelle samt „hey jarvis“ aber CC BY-NC-SA 4.0 (nicht kommerziell).
  https://raw.githubusercontent.com/dscripka/openWakeWord/main/README.md
- Picovoice (Porcupine): keine Tarife für private Nutzung. https://picovoice.ai/docs/faq/general/
- Home Assistant zeigt ein offenes Weckwort im Hintergrund nur als Standard-Assistenz-App, als „experimental“, mit
  dauernd laufendem Prozessor. https://www.home-assistant.io/voice_control/android/
- Echo: Android bindet die Echo-Unterdrückung an die Tonquelle `VOICE_COMMUNICATION`.
  https://developer.android.com/reference/android/media/audiofx/AcousticEchoCanceler
  WebRTC (AEC3) steht unter BSD-3. https://webrtc.googlesource.com/src/+/refs/heads/main/LICENSE
  UNSICHER: Ob das Gerät die eigene Stimme der App aus dem Mikrofon herausrechnet, ist nicht belegt.
- ElevenLabs: Gleiches Ergebnis bei gleicher Eingabe ist nicht zugesichert („Determinism is not guaranteed.“).
  https://elevenlabs.io/docs/api-reference/text-to-speech/convert-with-timestamps.md
- Voice Library: „If the owner of a voice without a notice period decides to stop sharing their voice, you'll lose
  access to the voice immediately.“ Höchste Kündigungsfrist 2 Jahre.
  https://elevenlabs.io/docs/eleven-creative/voices/voice-library.md
- Veröffentlichte Wartezeiten anderer Sprach-Plattformen: 0,2 bis 0,5 s nach „Satz fertig“, 2,5 bis 3 s als
  Rückfall, 5 s Standard und 7 bis 10 s „for users with frequent pauses“ (Fundstellen in
  `recherche/conversation-voice.md`).

**Folgen für den Entwurf**

1. Dauerhaftes Zuhören über den System-Erkenner ist ein Notbehelf: Runde für Runde, Pausen nicht zugesichert. Das
   Ziel ist ein eigener Tonstrom mit Sprach-, Pausen- und Weckwort-Erkennung am Gerät. Der Automat ist so gebaut,
   dass er mit beidem läuft; er verlangt nur Ereignisse.
2. Die Denkpause des Besitzers (Sekunden) ist viel länger als jede veröffentlichte Voreinstellung. Sie ist deshalb
   eine eigene, einstellbare Größe und kein Wert des Erkenners.
3. Die Sicherheit des Erkenners kann fehlen. Fehlend zählt als „nicht sicher“, nie als „sicher“.
4. Ein nie erzeugter Satz kann ohne Netz nicht in der festen Stimme klingen, und dieselbe Eingabe klingt online
   nicht garantiert gleich. Ein Speicher erzeugter Sätze ist der einzige erlaubte Weg zu „immer dieselbe Stimme“.
5. Ein Weckwort bei gesperrtem Bildschirm oder aus dem Hintergrund geht nur als Standard-Assistenz-App. Bei
   sichtbarer App geht es ohne.

## Entwurf

**Grundgedanke.** Der Ablauf des Gesprächs ist eine reine Zustandsmaschine (`DialogFlow`). Sie bekommt Ereignisse
mit der Zeit des Aufrufers und gibt Aktionen zurück. Sie hat keinen eigenen Takt, liest keine Uhr und kennt kein
Android. Wer sie einhängt, hält die Geräte im Gleichschritt: `microphone(now)` sagt, was das Mikrofon gerade darf
(`CLOSED`, `WAKE_WORD`, `MONITOR`, `OPEN`), `nextDeadlineMs(now)` sagt, wann `tick(now)` spätestens fällig ist. Das
Mikrofon ist aus Zustand UND Zeit abgeleitet: Vergisst der Aufrufer den Takt, ist es zu, nicht offen.

**Ablauf.** `OFF` → `LISTENING` (Tipp, oder beim Öffnen der App, wenn der Besitzer „dauerhaft zuhören“ gewählt hat) →
`HEARING` (er spricht) → `PAUSE` (er schweigt, die Denkpause läuft) → `WORKING` (übergeben) → `SPEAKING` (Antwort) →
wieder `LISTENING`. Ruhe heißt `STANDBY` (nur das Weckwort hört) oder `HALTED` (wartet auf den Besitzer oder auf das
Ende eines Hindernisses). `PROMPTING` ist ein kurzer eigener Satz mitten im Zug des Besitzers: eine Rückfrage oder
eine Ansage.

**Wann ist er fertig (`EndOfUtterance`).** Drei Dinge zusammen: wie lange es still ist, ob der Satz fertig klingt
(von außen hereingereicht; heute kann die vorhandene Text-Regel `OwnerTurnCompletion.looksUnfinished` „klingt
unfertig“ liefern, später ein Modell auf dem Ton), und die Denkpause des Besitzers.

| Der Satz … | gewartet wird | danach |
|---|---|---|
| klingt fertig | die Denkpause (Standard 2 s; wählbar 1, 2, 3, 4, 6, 8 s) | übergeben |
| unklar | Denkpause + 1 s, höchstens 10 s | übergeben |
| klingt unfertig („… weil“, „und“) | doppelte Denkpause, mindestens 6 s, höchstens 10 s | nachfragen „War das schon alles?“; sind Rückfragen aus oder verbraucht: übergeben |
| „Warte“, „Moment“ | 20 s Geduld | nachfragen, wenn schon Worte da sind; sonst löst sich der Zug auf |
| Geräusch ohne ein Wort | Denkpause + 1 s | „Wie bitte?“; sind Rückfragen aus oder verbraucht: still weiter zuhören, ohne das Hörfenster zu verlängern |

Harte Grenzen: eine Äußerung höchstens 120 s und 4000 Zeichen; das offene Mikrofon wartet höchstens das Hörfenster
(Standard 120 s) auf ein erstes Wort und nie länger als 600 s, auch wenn Geräusche oder Ansagen dazwischenkommen;
eine rückwärts laufende Uhr zählt als abgelaufen.

**Unterbrechen.** Solange die Assistentin spricht oder arbeitet, hört das Mikrofon nur mit (`MONITOR`): Pegel und
Stopp-Wort, nichts davon wird ein Auftrag. Ton in den ersten 300 ms der eigenen Sprache zählt erst ab dem Ende
dieser Schutzzeit, denn der Einsatz der eigenen Stimme ist nicht der Besitzer. Danach senkt ein Geräusch die eigene
Stimme (`DuckSpeech`); hält es 300 ms an, bricht die Antwort ab (`StopSpeaking`) und der Besitzer ist dran, sonst
geht die Stimme wieder hoch (`RestoreSpeech`). Brachte die Unterbrechung kein Wort, wird der Rest der Antwort
angeboten (`OfferResume`). „Stopp“ beendet die Antwort oder die Arbeit
sofort, das Gespräch bleibt offen. Eine laufende ARBEIT bricht bloßes Hineinsprechen nicht ab (Schalter
`speechCancelsWork`, Standard aus), denn die Lebenszeichen der Assistentin könnten sonst als Echo die eigene Arbeit
abbrechen. Ohne Unterbrechen (`bargeIn = false`) ist das Mikrofon in dieser Zeit zu; dann hilft nur der Tipp.

**Steuerwörter (`SpokenControl`).** Nur ganze kurze Äußerungen, wahlweise mit „bitte“ oder dem Namen davor.
„Stopp“, „Halt“, „Sei still“: Antwort beenden, weiter zuhören. „Gespräch beenden“, „Schluss“: Ruhe. „Pause“: Ruhe.
„Warte“, „Moment“: Geduld. Das ist bewusst anders als heute, wo „Stopp“ den ganzen Modus beendet und „Warte“ bis zum
nächsten Tipp pausiert. „Stopp die Musik“ oder „Warte auf den Bus“ bleiben gewöhnliche Aufträge.

**Rückfrage (`AskBack`).** Vier Arten: nichts verstanden („Wie bitte?“), Satz unfertig („War das schon alles?“),
Angabe fehlt („Mir fehlt noch …“), unsicher gehört bei Wirkung nach außen („Ich hab verstanden: „…“. Stimmt das?“).
Höchstens zwei Fragen hintereinander. Danach geht reines Reden mit dem weiter, was da ist; alles, was nach außen
wirkt, unterbleibt, und das wird einmal gesagt. Ein Ja zählt nur als erste Antwort auf die Frage und beim Vorlesen
nur, wenn das Vorlesen zu Ende gesprochen war. Ein Ja ist nie eine Freigabe: Jede Wirkung nach außen hält weiter am
`ToolGate` und an der Bestätigung des Besitzers.

**Hindernisse.** Jeder Grund, aus dem der Modus heute endet oder pausiert (Tabelle im Bestand), ist ein eigener
Übergang (`DialogFlow.Reason`, 18 Einträge, je mit „was heute geschieht“ und „was stattdessen“). Neu ist: Was von
selbst vorbeigeht (Freigabe-Abfrage offen, Fenster ohne Fokus, Entwurf offen, App kurz im Hintergrund), hält das
Zuhören nur an und gibt es von selbst zurück. Solange ein solches Hindernis besteht, ist das Mikrofon in jeder Phase
zu, nichts Gehörtes zählt, und ein Selbststart öffnet es nicht. Eine Freigabe-Abfrage kann so nie per Stimme
beantwortet werden. Nach mehr als 15 s im Hintergrund kommt das Gespräch nicht von selbst zurück.

**Ansagen.** Der Automat entscheidet nur den Zeitpunkt: `announceSlot(now)` = `NOW`, `LATER` oder `NO`. Ob eine
Meldung stören darf und wie sie lautet, bleibt beim Bestand in `notifications/` (Brett 035, 042). Eine Ansage in der
Ruhe öffnet kein Mikrofon für Gerede im Raum.

**Feste Stimme (`VoiceStore`).** Ein Speicher erzeugter Sätze, kein Nachbau der Stimme (das Nachbauen verbietet die
Nutzungsrichtlinie). Der Schlüssel eines Satzes ist SHA-256 über Text, Stimme, Stimm-Modell, Einstellungen und
Tonformat; ändert sich eines davon, ist es ein anderer Schlüssel. Das Satzpaket enthält, was die Assistentin immer
wieder sagt: 10 Rückfrage-Sätze, 3 Ansagen der Ersatzstimme, die 16 vorhandenen Lebenszeichen und den Testsatz.
Für eine Antwort gilt:

- Sind alle Stücke gespeichert, klingt sie in der festen Stimme, ohne Netz und ohne Kosten.
- Fehlen Stücke und der Dienst ist erreichbar, werden sie online erzeugt. Behalten wird nur, was zum Satzpaket
  gehört; frei formulierte Antworten werden nicht gespeichert.
- Fehlen Stücke und der Dienst ist nicht erreichbar oder nicht erlaubt, spricht die GANZE Antwort die Gerätestimme,
  einmal je Ursache angesagt („Meine Stimme erreiche ich gerade nicht. Das hier liest dir die Gerätestimme vor.“).
  Eine Antwort wird nie auf zwei Stimmen verteilt, und was das Gerät nicht verlassen darf, wird nie online erzeugt.

**Was ich wiederverwende statt neu zu bauen:** `OwnerTurnCompletion.looksUnfinished`, die Grenzen von
`OwnerTurnAssembler` und `ContinuousConversationMode` (20 s, 4000 Zeichen, 450 ms, 15 s, 600 s), die Schutzzeit des
`VoiceBargeInDetector` (300 ms), `VoiceProfiles` und `ElevenLabsSpec`, `VoiceFallbackNotice.Cause`,
`SpeechTextShaper.shape`, `ConversationalLatencyCue.ALL`. Kein zweiter Planer, kein zweiter Wortlaut für Ansagen,
keine zweite Unterbrechungs-Regel.

**Vollversion und Kundenversion (Vorschlag, Entscheidung beim Besitzer).** Nur Vollversion: dauerhaft zuhören schon
beim Öffnen, Weckwort mit dem Namen „Jarvis“, Mikrofon-Dienst im Vordergrund und Rolle als Standard-Assistenz-App,
feste Stimme mit dem Schlüssel und dem Speicher des Besitzers. Kundenversion: Gespräch nach Tipp mit Denkpause,
Rückfrage und Unterbrechen, Gerätestimme, kein fremder Figurenname.

**Reihenfolge danach.** (1) Einhängen an den vorhandenen Erkenner (Anschlüsse 1 bis 8), am Gerät messen. (2)
Stimmen-Speicher mit Dateien und Kostenanzeige (Anschluss 10). (3) Eigener Tonstrom mit Sprach- und Pausen-Erkennung
(neue Modelle, Regel 5). (4) Weckwort und Mikrofon-Dienst (Manifest, Regel 5).

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-stimme-20261218`, Commit `220e7551`, Entwurf
https://github.com/Ullmann27/device-ai/pull/895 (Draft, Basis `integrate/continuum-command03-android-20261115`).
Elf neue Dateien, nur im eigenen Paket; keine bestehende Datei geändert, nichts eingehängt.

Quellen unter `app/src/main/java/at/heinz/deviceai/voice/dialog/`:

| Datei | Zeilen | Inhalt |
|---|---|---|
| `DialogFlow.kt` | 1061 | Ablauf-Automat: Phasen, Mikrofon-Zustand, Unterbrechen, Ruhe und Weckwort, Rückfragen im Ablauf, Platz für Ansagen, 18 Abbruchgründe |
| `EndOfUtterance.kt` | 132 | Ende der Äußerung als reine Funktion |
| `DialogTiming.kt` | 93 | Denkpause, Hörfenster und alle festen Grenzen |
| `SpokenControl.kt` | 134 | Steuerwörter, Ja oder Nein, Anrede mit dem Namen |
| `AskBack.kt` | 181 | Rückfrage-Entscheidung und Wortlaute |
| `VoiceStore.kt` | 231 | Schlüssel, Satzpaket, Plan je Antwort, Ansage der Ersatzstimme |

Tests unter `app/src/test/java/at/heinz/deviceai/voice/dialog/`: `DialogFlowTest.kt` (61), `EndOfUtteranceTest.kt`
(15), `VoiceStoreTest.kt` (15), `AskBackTest.kt` (13), `SpokenControlTest.kt` (7).

**Was er kann:** Er entscheidet für jede Folge von Ereignissen eindeutig, was Mikrofon und Stimme tun sollen, mit
festen Obergrenzen an jeder Stelle. Er sagt, wann eine Äußerung zu Ende ist, wann nachzufragen ist, wann eine
Ansage Platz hat, und für jede Antwort, ob sie in der festen Stimme klingen kann.

**Was er noch nicht kann:**

- Man hört und sieht nichts davon. Der Automat ist an kein Mikrofon, keinen Erkenner und keine Stimme angeschlossen.
- Kein Weckwort im Ton. `DialogFlow.wakeWord(now)` nimmt das Ereignis nur entgegen; ein Erkenner dafür fehlt.
- Keine Erkennung von Sprache, Pausen oder „Satz fertig“ aus dem Ton; keine Echo-Unterdrückung.
- `VoiceStore` speichert nichts und ruft nichts ab. Es gibt keine Datei und keinen Netzaufruf.
- Kein Grund „Telefonat läuft“ (Brett 062, 064).
- Blankes „Pause“ oder „Stopp“ bei laufender Musik geht an das Gespräch, nicht an die Wiedergabe (Brett 064).
- Die Rückfrage „Angabe fehlt“ nimmt die fehlende Angabe vom Aufrufer; sie findet sie nicht selbst.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (Tests laufen nur über `bauen.sh`, das die gemeinsame Bau-Sperre nimmt):

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/stimme /home/user/wt/stimme/meine-tests.txt \
      'at.heinz.deviceai.voice.dialog.EndOfUtteranceTest' 'at.heinz.deviceai.voice.dialog.SpokenControlTest' \
      'at.heinz.deviceai.voice.dialog.AskBackTest' 'at.heinz.deviceai.voice.dialog.DialogFlowTest' \
      'at.heinz.deviceai.voice.dialog.VoiceStoreTest'

Letzter Lauf (Sperre 11:32:31 UTC, auf genau dem Stand von Commit `220e7551`), wörtlich:

    ERGEBNIS tests=111 failures=0 errors=0 skipped=0

`gradle rc=0`. Je Klasse laut Ergebnisdateien: AskBackTest 13, DialogFlowTest 61, EndOfUtteranceTest 15,
SpokenControlTest 7, VoiceStoreTest 15; je 0 Fehlschläge.

Alle vier Läufe:

| Lauf | Klassen | wörtliche Zeile |
|---|---|---|
| 1 | EndOfUtteranceTest | `ERGEBNIS tests=15 failures=0 errors=0 skipped=0` |
| 2 | vier Klassen | `ERGEBNIS tests=96 failures=1 errors=0 skipped=0` |
| 3 | fünf Klassen | `ERGEBNIS tests=111 failures=0 errors=0 skipped=0` |
| 4 | fünf Klassen | `ERGEBNIS tests=111 failures=0 errors=0 skipped=0` |

Der Fehlschlag in Lauf 2 war eine falsche Erwartung in `DialogFlowTest` (400 statt 399 Ansagen in einer Schleife:
Genau eine fällt in den Augenblick zwischen Ablauf des Hörfensters und dem Takt, der ihn bemerkt, und bekommt
richtig `LATER`). Der Test wurde berichtigt, der Code blieb. Zwischen Lauf 3 und 4 habe ich nur `VoiceStoreTest`
geändert: Die festgeschriebenen Schlüssel hängen jetzt an eigenen Beispielwerten statt an der Stimme der App.

Was die Tests abdecken: ganze Abläufe auf die Millisekunde; jede Denkpause-Einstellung; jeder der 18 Gründe in jeder
der 9 Phasen mit festem Ausgang; Freigabe-Abfrage und andere Hindernisse; Grenzen (120 s, 4000 Zeichen, Übergröße,
Steuerzeichen, rückwärts laufende Uhr, extreme Zeitwerte); Sätze der Nachbargebiete als Gegenbeispiele für die
Steuerwörter; drei unabhängig (mit Python) nachgerechnete Schlüssel; die Regel „eine Antwort, eine Stimme“ über alle
16 × 5 Kombinationen; eine Zufallsfolge von Ereignissen (60 Startwerte, je 2500 Schritte) mit festen Zusagen.

Hilfsprüfung, KEIN Testlauf: Vor den Läufen habe ich die Quellen mit dem Kotlin-Übersetzer aus dem Gradle-Speicher
nur auf Typfehler geprüft (ohne Gradle, ohne Tests auszuführen).

**Nicht geprüft:**

- Nichts am Gerät: kein Mikrofon, kein Erkenner, kein Ton, keine Stimme, keine Wärme, kein Akku.
- Keine Schwelle ist am Gerät eingestellt (Unterbrechen 300 ms, Sicherheit 0,45 und 0,80, Wartezeiten).
- Der übrige Testbestand der App lief nicht mit, nur die fünf Klassen dieses Pakets.
- Der Code der Anschlussstellen unten ist nicht übersetzt.
- Ob die 16 Lebenszeichen und der Testsatz in der festen Stimme gut klingen: Es wurde nichts erzeugt.
- Die nicht erneut geöffneten Quellen (im Abschnitt Recherche gekennzeichnet).

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Nichts davon ist eingebaut; ich habe keine dieser Dateien angefasst. Zeilen auf dem Stand `bb3870a1`. Der Code ist
ein Vorschlag und nicht übersetzt; mit „(neu)“ markierte Namen gibt es noch nicht. Abkürzungen: `Flow` =
`at.heinz.deviceai.voice.dialog.DialogFlow`, `now()` = `android.os.SystemClock.elapsedRealtime()`, `voicePrefs` =
`getSharedPreferences("continuum-voice", MODE_PRIVATE)`.

**1. `AgentActivity.kt`, neben 399 (Modus-Objekt) – der Automat und seine zwei Helfer**

```kotlin
private var dialogFlow = Flow(
    timing = DialogTiming.fromStored(voicePrefs.getInt("dialog_think_pause_s", 2), conversationSilenceWindowSeconds()),
    features = Flow.Features(wakeWord = false, bargeIn = voiceBargeInEnabled(),
        askBack = voicePrefs.getBoolean("dialog_ask_back", true),
        speechCancelsWork = voicePrefs.getBoolean("dialog_speech_cancels_work", false)))
private val dialogTick = Runnable { perform(dialogFlow.tick(now())); syncMicrophone() }

private fun syncMicrophone() {                       // (neu) nach JEDEM Aufruf des Automaten
    when (dialogFlow.microphone(now())) {
        Flow.Microphone.OPEN -> if (!voiceListening) startVoiceInput()                     // 19602
        Flow.Microphone.MONITOR -> Unit              // nur Pegel und Stopp-Wort: AndroidBargeInMonitor
        Flow.Microphone.WAKE_WORD -> Unit            // Weckwort-Erkenner, noch nicht vorhanden
        Flow.Microphone.CLOSED -> if (voiceListening) cancelSpeechInputScope(preserveContinuousMode = true)  // 19107
    }
    mainHandler.removeCallbacks(dialogTick)
    dialogFlow.nextDeadlineMs(now())?.let { mainHandler.postDelayed(dialogTick, (it - now()).coerceAtLeast(0L)) }
    refreshConversationMicPresentation()
}

private fun perform(actions: List<Flow.Action>) = actions.forEach { action ->   // (neu)
    when (action) {
        is Flow.Action.StartWork -> handOver(action)                 // Anschluss 4
        is Flow.Action.Say -> sayPrompt(action.prompt)               // Anschluss 4
        is Flow.Action.StopSpeaking -> stopReplySpeechNow()          // (neu) der Kern von interruptReplySpeech 11982
        Flow.Action.DuckSpeech -> setReplyVolume(0.3f)               // (neu)
        Flow.Action.RestoreSpeech -> setReplyVolume(1f)              // (neu)
        Flow.Action.CancelWork -> cancelLocalRequest(preserveContinuousMode = true, announceDraftStop = false)  // 16894
        Flow.Action.OfferResume -> Unit                              // voice/ResumableReplySpeech: Rest anbieten
        Flow.Action.Acknowledge -> Unit                              // kurzes Zeichen auf der Bühne
    }
}
```

Grund: Ein Wecker auf `nextDeadlineMs` ersetzt die drei festen Wartezeiten (170–172). Das Mikrofon folgt allein
`microphone(now)`; so kann es nie offen bleiben, wenn der Automat es zu haben will.

**2. `AgentActivity.kt` 19153 `onChatMicrophoneTap`, 19147 `onChatMicrophoneLongPress`, 945 `onResume`**

```kotlin
perform(dialogFlow.start(now(), byOwner = true)); syncMicrophone()                      // Tipp
perform(dialogFlow.interrupt(Flow.Reason.OWNER_LONG_PRESS, now())); syncMicrophone()    // langes Drücken
if (voicePrefs.getBoolean("dialog_always_listen", false)) {                             // onResume
    perform(dialogFlow.start(now(), byOwner = false)); syncMicrophone()
}
```

Grund: Der Besitzer will nicht jedes Mal tippen. `byOwner = false` startet nur aus `OFF` und nie über einem offenen
Hindernis.

**3. `cognitive/LocalSpeechSession.kt` 14–18 und `AndroidOnDeviceSpeechInput.kt` 74, 94, 97, 125, 127**

```kotlin
// LocalSpeechSession.Callbacks, drei Rückrufe dazu (mit leerem Standard, damit der Bestand unverändert läuft):
fun speechBegan() {}
fun speechEnded() {}
fun partial(text: String) {}
// AndroidOnDeviceSpeechInput.kt:
putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)                                    // 74
override fun onBeginningOfSpeech() = callbacks.speechBegan()                               // 94
override fun onEndOfSpeech() = callbacks.speechEnded()                                     // 97
override fun onPartialResults(partialResults: Bundle?) = callbacks.partial(                // 127
    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
// AgentActivity, in den Rückrufen der Sprach-Sitzung (heute applyConversationSpeech 19223):
perform(dialogFlow.speechStarted(now())); syncMicrophone()
perform(dialogFlow.heard(now(), text, final = false))
perform(dialogFlow.speechEnded(now())); syncMicrophone()
perform(dialogFlow.heard(now(), text, final = true)); syncMicrophone()
```

Grund: Heute kommen Beginn und Ende der Sprache und Teiltexte nirgends an. Ohne sie lässt sich weder die Denkpause
messen noch ein „Stopp“ während der Antwort hören. Zwei Dinge dazu: Der System-Erkenner beendet jede Runde selbst
(heute nach 3 s Stille, 76–77 und 200); solange `microphone(now) == OPEN` ist, muss die nächste Runde gestartet
werden. Und `onResults` (125) sollte `SpeechRecognizer.CONFIDENCE_SCORES` mitgeben, damit `AskBack` die Sicherheit
kennt; fehlt sie, zählt das als „nicht sicher“.

**4. `AgentActivity.kt` 19243 `deliverConversationSpeech` – Übergabe und Rückfrage**

```kotlin
private fun handOver(work: Flow.Action.StartWork) {                  // (neu)
    val decision = AskBack.decide(AskBack.Input(
        text = work.text, heardSpeech = true, confidence = lastRecognizerConfidence,   // (neu) aus Anschluss 3
        unfinished = false,                          // das klärt der Automat schon selbst
        missing = emptyList(), effect = effectOf(work.text),   // (neu) beides weiß die Weiche (Gebiet verstehen)
        asksInARow = dialogFlow.asksInARow, confirmed = work.confirmed))
    when (decision) {
        AskBack.Decision.Proceed -> { input.setText(work.text); sendCurrentInput() }   // 8245, wie heute 19262–19263
        is AskBack.Decision.Ask -> {
            lastAsk = decision                                                           // (neu)
            val actions = dialogFlow.ask(Flow.Prompt.valueOf(decision.kind.name), now())
            if (actions.isEmpty()) standDown() else perform(actions)   // leer: die zwei Fragen sind verbraucht
        }
        is AskBack.Decision.StandDown -> standDown()
        AskBack.Decision.StayQuiet -> perform(dialogFlow.replyWithoutSpeech(now()))
    }
    syncMicrophone()
}

private fun sayPrompt(prompt: Flow.Prompt) {                           // (neu)
    if (prompt == Flow.Prompt.NOTICE) return                           // die Ansage spricht Anschluss 7
    val ask = lastAsk?.takeIf { it.kind.name == prompt.name } ?: AskBack.Decision.Ask(AskBack.Kind.valueOf(prompt.name))
    lastPromptText = AskBackWording.question(ask, promptVariation++, lastPromptText)
    speakShortPrompt(lastPromptText) { perform(dialogFlow.promptFinished(now())); syncMicrophone() }   // (neu)
}

// standDown() (neu): AskBackWording.standDown(promptVariation++, lastPromptText) über den gewöhnlichen
// Antwort-Sprechweg sprechen; der meldet replySpeechStarted und replySpeechFinished (Anschluss 5).
```

Grund: Die Übergabe bleibt der vorhandene Sendeweg; es entsteht kein zweiter Weg zum Modell. `Proceed` gibt nichts
frei, jede Wirkung nach außen hält weiter am `ToolGate`.

**5. `AgentActivity.kt` 12085 `speakReplyText`, 19398 `onConversationSpeechFinished`, 8245 `sendCurrentInput`**

```kotlin
perform(dialogFlow.replySpeechStarted(now())); syncMicrophone()   // sobald der erste Ton der Antwort läuft
perform(dialogFlow.replySpeechFinished(now())); syncMicrophone()  // Antwort von selbst zu Ende gesprochen
perform(dialogFlow.replyWithoutSpeech(now())); syncMicrophone()   // Antwort ohne Ton: Stimme aus, nur Anzeige, Fehler
dialogFlow.workStarted(now()); syncMicrophone()                   // getippt gesendet, während das Gespräch zuhört
```

Grund: Nur so weiß der Automat, wann die eigene Stimme läuft, und hält das Mikrofon in dieser Zeit auf Mithören
statt auf Aufnehmen. Sonst nimmt die Assistentin sich selbst für den Besitzer.

**6. `AgentActivity.kt`, jede Stelle, an der der Modus heute endet oder pausiert**

| Stelle | Aufruf |
|---|---|
| 19268 eigener Dialog | `interrupt(Reason.BOT_DIALOG_OPENED, now())` |
| 19172, 19580, 19596 neue Sitzung | `interrupt(Reason.SESSION_CHANGED, now())` |
| 19646 Recherchefreigabe | `interrupt(Reason.RESEARCH_APPROVAL_CHANGED, now())` |
| 19744 Mikrofon verweigert | `interrupt(Reason.MICROPHONE_DENIED, now())` |
| 15181 Wärmemessung | `interrupt(Reason.HEAT_MEASUREMENT, now())` |
| 1149 `onDestroy` | `interrupt(Reason.ACTIVITY_DESTROYED, now())` |
| wo `avatarAwaitingApproval` gesetzt und gelöscht wird | `interrupt(Reason.APPROVAL_PENDING, …)` und `cleared(Reason.APPROVAL_PENDING, …)` |
| `onWindowFocusChanged(false / true)` | `interrupt` und `cleared(Reason.WINDOW_FOCUS_LOST, …)` |
| Eingabefeld nicht leer / wieder leer | `interrupt` und `cleared(Reason.DRAFT_PENDING, …)` |
| 19271 nicht gesendet | `interrupt(Reason.SEND_REJECTED, now())`, `cleared`, sobald der Entwurf gesendet oder gelöscht ist |
| 1076–1079 `onPause`, 945 `onResume` | `interrupt` und `cleared(Reason.BACKGROUND, …)` |
| 19319 Erkenner-Fehler nach den Wiederholungen | `interrupt(Reason.RECOGNISER_FAILED, now())` |

Jeweils `perform(…)` und `syncMicrophone()` darum. Stopp-, Ende- und Pause-Wort und das abgelaufene Hörfenster
erkennt der Automat selbst; die alten Zweige 19283 und 19286 entfallen dann.

Grund: Das ist der Kern des Besitzer-Wunsches. Was von selbst vorbeigeht, soll das Gespräch nicht mehr beenden.

**7. `AgentActivity.kt` 13631 `quiet()`, 19418 `announcementState`, 19447 und 19525 – Ansagen**

```kotlin
// quiet(), zusätzliche Bedingung:
&& dialogFlow.announceSlot(now()) != Flow.AnnounceSlot.LATER
// announcementState:
conversationActive = dialogFlow.phase != Flow.Phase.OFF,
listening = dialogFlow.microphone(now()) == Flow.Microphone.OPEN,
// presentNotificationAnnouncement, unmittelbar vor dem Sprechen:
if (dialogFlow.phase != Flow.Phase.OFF && !dialogFlow.announcementStarted(now())) return false
// afterNotificationAnnouncement:
perform(dialogFlow.promptFinished(now())); syncMicrophone()
```

Grund: Die vorhandene Regel braucht nur „spricht gerade jemand, ist jemand dran“. Das weiß der Automat genauer als
die heutigen Wahrheitswerte. Der Zusatz „kein Telefonat läuft“ (Brett 062) gehört ebenfalls in `quiet()`.

**8. `AgentActivity.kt` 6951 `showConversationSettings` – Einstellungen in `continuum-voice`**

`dialog_think_pause_s` (Int; Auswahl `DialogTiming.THINK_PAUSE_CHOICES_S`, Beschriftung
`DialogTiming.thinkPauseLabel`), `dialog_always_listen` (Boolean, Standard aus), `dialog_ask_back` (Boolean,
Standard an), `dialog_speech_cancels_work` (Boolean, Standard aus). Das Hörfenster nimmt die vorhandene Einstellung
`conversation_silence_window_s`, das Unterbrechen die vorhandene `voice_barge_in`.

**9. Bühne (`ui/ContinuumCommand03OriginalStage.kt`, Zustandsbild) – sichtbarer Zustand**

`dialogFlow.phase`, `dialogFlow.lastReason` und `dialogFlow.suspendedBy` in das Zustandsbild. Grund: Der Besitzer
soll sehen, ob sie zuhört, und wenn nicht, warum („Freigabe offen“, „Entwurf offen“, „Ruhe – sag Jarvis“).

**10. `AgentActivity.kt` 12085 und 12134 (Sprechweg), `AndroidMayaSpeech.kt`, 7101 `showMayaVoiceSettings` – feste Stimme**

```kotlin
val rendering = if (mayaSelected()) VoiceStore.Rendering.of(VoiceProfiles.elevenLabs(profile)) else null   // 475
val pack = VoiceStore.phrasePack()
val plan = VoiceStore.plan(
    VoiceStore.Request(pieces = spokenChunks, rendering = rendering, unavailable = cause,   // cause: vorhandene Prüfungen
        speechOn = voiceEnabled, announced = lastAnnouncedCause),
    stored = { key -> voiceFiles.has(key) },                       // (neu) Dateien unter filesDir/voice-store/
    packKeys = rendering?.let { VoiceStore.packKeys(pack, it) } ?: emptySet())
when (plan) {
    VoiceStore.Plan.Silent -> Unit
    VoiceStore.Plan.DeviceVoice -> speakWithDeviceVoice(spokenChunks)
    is VoiceStore.Plan.FixedVoice -> plan.pieces.forEach { piece ->
        if (piece.source == VoiceStore.Source.STORE) play(voiceFiles.read(piece.key!!))
        else renderOnline(piece.spoken) { sound -> if (piece.keep) voiceFiles.write(piece.key!!, sound); play(sound) }
    }
    is VoiceStore.Plan.Substitute -> { plan.notice?.let { sayNotice(it, plan.noticeKey) }; speakWithDeviceVoice(spokenChunks) }
}
// Satzpaket erzeugen, vom Besitzer ausgelöst (7101), nach jedem Wechsel von Stimme oder Stil erneut:
val job = rendering?.let { VoiceStore.toRender(pack, it) { key -> voiceFiles.has(key) } }   // job.characters vorher anzeigen
```

Grund: So klingt alles, was sie immer wieder sagt, mit und ohne Netz gleich. Zu jedem gespeicherten Satz gehört die
Zeit-Tabelle der Zeichen aus `with-timestamps` (für die Lippen der Figur); sie muss mitgespeichert werden.

**11. Später, erst nach Entscheidung: `AndroidManifest.xml` und Gradle**

`FOREGROUND_SERVICE_MICROPHONE` mit einem Dienst vom Typ `microphone`, sobald über das sichtbare Fenster hinaus
zugehört werden soll. Bibliotheken und Modelle für Weckwort, Sprach- und Pausen-Erkennung (Liste im nächsten
Abschnitt). Die als veraltet vorgemerkte Erkenner-Fabrik (`AndroidOnDeviceSpeechInput.kt` 45) ersetzen.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

**In dieser Welle:** keine neue Berechtigung, keine Bibliothek, kein Modell, keine Schrift, keine Kosten, kein Netz.

**Was später dazukäme (nur gemeldet nach Regel 5, nichts davon ist eingebaut oder heruntergeladen):**

| Wofür | Kandidat | Lizenz | Quelle | Bemerkung |
|---|---|---|---|---|
| Sprache ja oder nein | Silero VAD | MIT | https://github.com/snakers4/silero-vad | rund 2 MB; Laufzeit am Telefon nicht gemessen |
| Satz fertig, aus dem Ton | Smart Turn v3.2 | BSD-2 | https://github.com/pipecat-ai/smart-turn | 8 MB; Deutsch gelistet; Güte und Laufzeit am Telefon nicht veröffentlicht |
| Sprach-Erkennung im eigenen Tonstrom | Moonshine, deutsche Streaming-Modelle | MIT | https://moonshine-voice.readthedocs.io/en/latest/models/available-models/ | nicht selbst erneut geöffnet; Dateigröße nicht veröffentlicht |
| Weckwort | microWakeWord „Hey Jarvis“ | Apache 2.0 (Code und Modell) | https://raw.githubusercontent.com/esphome/micro-wake-word-models/main/README.md | nur mit Englisch trainiert |
| Echo-Unterdrückung | WebRTC AEC3 | BSD-3 | https://webrtc.googlesource.com/src/+/refs/heads/main/LICENSE | nicht selbst erneut geöffnet |
| Mikrofon über das sichtbare Fenster hinaus | Berechtigung `FOREGROUND_SERVICE_MICROPHONE` | – | https://developer.android.com/develop/background-work/services/fgs/service-types | Start nur bei sichtbarer App |

Ausgeschieden: openWakeWord (Modelle nur nicht kommerziell, CC BY-NC-SA 4.0), Porcupine (kein Tarif für Private).

**Kosten der festen Stimme:** Das Satzpaket hat 30 Sätze. Der Test hält fest, dass es zwischen 600 und 2500
abgerechneten Zeichen liegt; die genaue Zahl liefert `VoiceStore.toRender(…).characters` vor dem Erzeugen. Es fällt
einmal je Stimme und Stil an und erneut nach jedem Wechsel. Den Preis je Zeichen habe ich nicht nachgeschlagen; er
hängt am Tarif des Besitzers. Erzeugt wurde nichts.

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer**

1. Denkpause: Standard 2 Sekunden, wählbar 1, 2, 3, 4, 6, 8. Passt das?
2. „Stopp“ beendet nur die Antwort, „Warte“ heißt Geduld, „Pause“ und „Gespräch beenden“ führen in die Ruhe. Heute
   beendet „Stopp“ den ganzen Modus und „Warte“ pausiert bis zum Tipp. So gewollt?
3. Darf bloßes Hineinsprechen auch eine laufende Arbeit abbrechen? Vorschlag: nein, nur „Stopp“.
4. Dauerhaft zuhören schon beim Öffnen der App? Dann leuchtet die Mikrofon-Anzeige von Android dauernd. Akku und
   Wärme sind am Gerät nicht gemessen.
5. Weckwort: „Jarvis“ ist der Name einer fremden Filmfigur. Für die eigene Vollversion ist das seine Sache; für eine
   Kundenversion rate ich zu einem eigenen Wort (das ist meine Einschätzung, keine Rechtsauskunft). Das freie Modell
   „Hey Jarvis“ ist nur mit Englisch trainiert. Dieses Wort, oder ein eigenes mit eigenem Training?
6. Ist die eingestellte Stimme (im Code „Maya – Warm Californian“) eine eigene oder eine aus der Voice Library? Eine
   Library-Stimme kann ihr Anbieter zurückziehen, ohne Frist sofort. Das sieht man nur im Konto. Schon erzeugte Sätze
   bleiben nutzbar; das spricht für den Speicher.
7. Ohne Netz: feste Stimme nur für vorab gespeicherte feste Sätze, alles andere Gerätestimme mit einmaliger Ansage.
   Einverstanden? Sollen frei formulierte Antworten überhaupt gespeichert werden? Vorschlag: nein (Privatsphäre).
8. Hinweise aus Apps spricht heute bewusst nur die Gerätestimme, weil ihr Inhalt nicht an einen Netz-Dienst gehen
   soll (`AgentActivity.kt` 19462–19464). Soll das so bleiben? Mein Vorschlag: ja. Nur der feste Vorspann könnte aus
   dem Speicher kommen; dann spräche eine Ansage aber mit zwei Stimmen.
9. Soll die Assistentin auch bei gesperrtem Bildschirm auf das Weckwort hören? Das geht nur, wenn Continuum die
   Standard-Assistenz-App des Telefons wird, und kostet dauernd Strom.

**An andere Gebiete (Brett 064, Antworten stehen aus)**

- verstehen: Abgrenzung der Rückfragen (ich frage zum Gehörten, ihr zum Gemeinten), ein gemeinsamer Zähler,
  ein Platz im Ablauf. Bis zur Antwort bleibt die Art „Angabe fehlt“ bei mir, wie sie ist.
- verstehen, medien, koordinator: blankes „Pause“, „Stopp“, „Weiter“ bei laufender Wiedergabe. Offen; dafür
  bräuchte der Automat das Signal „Wiedergabe läuft“.
- waerme: Soll dauerhaftes Zuhören an die Ruhestufe gebunden werden? Offen, nichts gebaut.
- handy (062): Ein Grund „Telefonat läuft“ fehlt im Automaten. Offen, als nächster Schritt vorgemerkt; die Abfrage
  selbst gehört in `quiet()` beim Koordinator.
- auto (066, beantwortet in Brett 071): Mein Baustein hat keine Tonausgabe und keinen eigenen Weg ins Auto. Eine
  gesprochene Antwort geht weiter durch den einen vorhandenen Sprechweg (`AgentActivity.kt` 12085). „Nur ein kurzer
  Satz“ gibt es im Bestand schon (`cognitive/DriveMode.Effects.maxSpokenSentences`, angewandt in `AgentActivity.kt`
  15569–15572), „die Tafel erst im Stand“ ebenfalls (`deferVisualApproval` 7922, `takeDeferredRequests` 19555). Ob
  ein Fahrzeug-Befund denselben Weg nehmen kann, habe ich nicht geprüft. Im Fahrmodus muss der Automat sein
  Hörfenster aus `DriveMode.Effects.silenceWindowMs` bekommen, so wie heute der alte Modus (19546). Nichts gebaut.

Brett-Einträge dieses Gebiets: 033 (Start), 037 und 064 (Rückfragen), 070 (Abschluss mit Anschlussstellen),
071 (Nachtrag: Antwort an auto, Fragen an den Koordinator, Berichtigung zu Frage 8).

**An den Koordinator**

- `AndroidOnDeviceSpeechInput.kt` und `cognitive/LocalSpeechSession.kt` stehen nicht in der Liste der gemeinsamen
  Dateien, gehören aber keinem Gebiet. Baust du Anschluss 3, oder soll ich ihn in einem Folgezweig mit Tests bauen?
- Die Tests, die den heutigen Modus festschreiben, bleiben gültig, solange der alte Modus neben dem neuen Ablauf
  bestehen bleibt. Soll der neue Ablauf den alten ersetzen oder hinter einem Schalter daneben laufen? Mein Vorschlag:
  daneben, bis er am Gerät gemessen ist.

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-stimme-20261218` (Basis `e4ce6e93`), Kopf `11af0eb4`, drei Commits, Entwurfs-PR
https://github.com/Ullmann27/device-ai/pull/909 (Basis `claude/continuum-apk-integration-20261218`).

**Gebaut (läuft in der App, im Gesprächsmodus)**

Die Schichtung folgt Brett 071 („daneben“). `ContinuousConversationMode` behält Sitzung, Erkenner-Wiederanlauf und
Antwort. Der neue reine `voice/dialog/DialogConductor` führt den Zug des Besitzers innerhalb von LISTENING.
`AgentActivity.DialogHostAdapter` verbindet ihn mit dem vorhandenen Weg. In den Gesprächseinstellungen gibt es vier
neue Einträge (`voice/DialogCourseAndroid`): Gesprächsführung (Vorgabe an; „klassisch“ = Verhalten von vorher),
Denkpause, Rückfragen und eine Info zur festen Stimme.

- Satzende mit Denkpause: Eine Erkenner-Runde ist ein Stück des Zuges. Die Stille am Rundenende ist die Denkpause
  (1–3 s, Vorgabe 2 s). `onEndOfSpeech` markiert das Sprechende.
  - Fertig klingender Satz: Er geht nach der Denkpause ab.
  - Ohne Satzzeichen: Er geht nach der Denkpause plus 1 s ab.
  - Hörbar unfertig: Ich warte bis 6 s, dann „War das schon alles?“.
  - Stücke aus mehreren Runden werden zusammengefügt.
  - Das Zuhörfenster ist das vorhandene Gesprächspausen-Fenster („Kurz“ = 20 s). Ist es verbraucht, ruht das
    Gespräch bis zum Antippen (neues `ContinuousConversationMode.rest()`).
  - Alle 6 stillen Runden startet ein frischer Erkenner.
- Steuerworte:
  - „Stopp“ verwirft den angefangenen Zug und beendet Nebenaufträge wie das klassische Stoppwort (Mission,
    Dokumenten-Tisch). Das Gespräch bleibt an. Arbeitet oder spricht die Antwort gerade, bricht „Stopp“ sie ab.
  - „Warte“/„Moment“ gibt 20 s Geduld.
  - „Pause“ lässt das Gespräch ruhen; „Gespräch beenden“/„Ende“ beendet es.
  - „Weiter“ allein geht sofort ab, auf den vorhandenen Weiter-Weg.
  - „Sprich lauter/leiser“ (auch „ich hör dich nicht“, „du bist zu laut“): eine Stufe STREAM_MUSIC mit Systemregler,
    dazu ein kurzer Satz. Feste Lautstärke oder Grenze sagt der Satz ehrlich.
  - Nacktes „lauter/leiser“ bleibt bei Fernseher/Medien.
  - Während die eigene Stimme spricht, kommen Steuerworte nur über die vorhandene Unterbrechung per Stimme (Vorgabe
    aus) oder durch Antippen an. Eine Unterbrechung ohne Worte bietet „weiter“ an.
- Rückfrage: Der Erkenner liefert jetzt CONFIDENCE_SCORES (`LocalSpeechSession.RoundEvents`).
  - Leer oder niedriger Wert: „Wie bitte?“ bzw. „Sag das bitte nochmal.“
  - Mittlerer Wert und Wirkung nach außen: `SpokenEffect` liest nur die vorhandenen Erkenner (Anruf, Nachricht,
    Fernseher). Dann folgt „Ich hab verstanden: „…“. Stimmt das?“. Erst nach Ja geht der Zug den normalen Weg, wo die
    Spur weiter „Soll ich …?“ fragt.
  - Nach zwei Rückfragen in Folge unterbleibt die Wirkung nach außen.
  - Rückfragen spricht immer die Offline-Gerätestimme. Ist die Stimme aus, erscheinen sie als Hinweis.
- Ansagen zum richtigen Zeitpunkt: Benachrichtigungen und Nachrichten-Angebote kommen im Gespräch nur bei
  `announceSlot == NOW` (niemand spricht, nach stiller Runde). Sonst warten sie in der vorhandenen Warteschlange.
- Feste Stimme: nur der ehrliche Info-Eintrag. Das einmalige Erzeugen kostet ElevenLabs-Zeichen, deshalb ist
  nichts erzeugt und nichts eingeschaltet.

**Anschlussstellen in AgentActivity.kt (Zweig-Zeilen)**

| Zeile | Stelle |
| --- | --- |
| 433 ff. | Felder |
| 7054 | Einstellungen |
| 12325 | speakNextChunk |
| 13919 | quiet() |
| 19485 | onChatMicrophoneTap |
| 19530 | listenForConversationTurn |
| 19546 | applyConversationSpeech |
| 19630 | onConversationListenFailed |
| 19728 | onVoiceBargeIn |
| 19742 | onConversationSpeechFinished |
| 19797 | speakDialogPrompt |
| 19822 | DialogHostAdapter |
| 19943, 19985, 20015, 20039 | Ansagen |
| 20142/20205 | startVoiceInput |

Weitere Dateien: `AndroidOnDeviceSpeechInput.kt` und `LocalSpeechSession.kt` mit optionalen Ereignissen und Stille je
Runde (Diktat unverändert). `ContinuousConversationMode.rest()` und `VoiceCommands.resumePhrases` sind nur
hinzugefügt.

**Getestet**

- `bauen.sh` mit 51 Klassen (neue Tests, alle ContinuousConversation*/Voice*/Speech*-Tests, Ansagen, festschreibende
  Quelltext-Tests, OwnerAreaLanesTest): `ERGEBNIS tests=476 failures=0 errors=0 skipped=0`, `gradle rc=0`.
- Probe-Merge mit der Integration `fdbb3472` (lokal, nicht gepusht): `ERGEBNIS tests=480 failures=0 errors=0
  skipped=0`, `gradle rc=0`.
- `git merge-tree` ohne Konflikt mit der Integration und allen Anschluss-Zweigen.

**Nicht geprüft**

- Kein Gerät: Sprechbeginn/-ende, die Stille-Extras und CONFIDENCE_SCORES hängen vom Erkenner ab. Ohne Wert gibt
  es keine Rückfrage zur Wirkung.
- Die Lücke zwischen zwei Runden kann erste Silben kosten.
- „Wie bitte?“ bei Nebengeräuschen.
- Ob STREAM_MUSIC auch die ElevenLabs-Wiedergabe (USAGE_ASSISTANT) regelt.
- Lint/NewApi nicht gelaufen (nur APIs ≤ 26 verwendet).

**Offene Entscheidungen des Besitzers**

1. Denkpause 2 s (ohne Satzzeichen +1 s): passt das?
2. „Stopp“ bricht ab, das Gespräch bleibt an; „Gespräch beenden“ beendet. Klassisch beendete „Stopp“ alles.
3. Gesprächsführung standardmäßig an (klassisch per Schalter)?
4. Die Rückfrage „Stimmt das?“ kommt nur bei gemessenem mittlerem Wert und Wirkung nach außen. Danach fragt die
   Spur noch „Soll ich …?“. Zwei Fragen sind gewollt doppelt sicher; reicht eine?
5. Ansagen im Gespräch nur nach stiller Runde?
6. Unterbrechen per Stimme bleibt Vorgabe aus.
7. Einmaliges Erzeugen der festen Sätze (kostet Zeichen) – ja oder nein?
8. Rückfragen in der Gerätestimme, Antworten evtl. in der ElevenLabs-Stimme: zwei Stimmen im selben Gespräch.

**An den Koordinator**

- Keine Registry-Zeile, kein ToolRegistry-Eintrag nötig (die Gesprächsführung ist kein Werkzeug), keine
  Berechtigung, keine Bibliothek.
- Kommt ein neuer Halt für das klassische Stoppwort hinzu, gehört er auch in `DialogHostAdapter.haltJobs` (eine
  Stelle). Der Computer-Halt aus 083 läuft schon mit, weil „Stopp“ während der Arbeit `cancelLocalRequest`
  aufruft.

### Gegenpruefung

Prüfer `pruefung-stimme`, 18.12.2026. Stand vorher `11af0eb4`, nachher **`779ded25`** (gepusht auf denselben Zweig,
kein Force, PR #909; Commits `d314d03e` Behebung, `779ded25` Gegenbeispiele). Geändert: in `AgentActivity.kt` nur der
Gesprächs-Kleber (`DialogHostAdapter.haltJobs`/`endConversation`, Schalter `flowOff` der Einstellungen, drei neue private
Helfer; +44/−4) und zwei neue Testdateien. Keine Bühnendatei, keine ToolRegistry, keine Registry-Zeile, keine
Berechtigung, keine Bibliothek, keine Signatur.

**Angeschlossen – Kette selbst verfolgt:** Mikrofon antippen → Gesprächsmodus → `startVoiceInput` startet die Runde mit
`RoundEvents` und der Denkpause als Satzende-Stille → `applyConversationSpeech` → `DialogConductor.recognized`
(Denkpause, Steuerworte, Rückfrage) → fertiger Zug über `DialogHostAdapter.handOver` → `deliverConversationSpeech` →
vorhandener Sendeweg `sendCurrentInput` (Gebiets-Weiche und alle „Soll ich …?“ der Spuren unverändert) → Antwort über
`speakReply`/`speakNextChunk` (bindet an den Modus, `replySpeechStarted`) → Ende → `replySpeechFinished` +
`conversationResume` → nächste Runde. Alle Rückrufe laufen auf dem UI-Thread (TTS über `runOnUiThread`, Erkenner auf dem
Main-Looper, Wecker `dialogTick` über `mainHandler`). Keine Registry-Zeile nötig: Die Gesprächsführung ist keine Spur, sie
sitzt vor der Weiche. `RECORD_AUDIO` gab es schon, es wird wie bisher zur Laufzeit erfragt. `onPause` setzt den Modus in
den Hintergrund und schaltet den Dirigenten ab, `onDestroy` beendet alles.

**Bericht des Erbauers – bestätigt:**

- `ERGEBNIS tests=476 failures=0 errors=0 skipped=0`, `gradle rc=0` auf `11af0eb4` (eigener Lauf über `bauen.sh`,
  dieselben 57 Testquellen, 51 Klassen).
- Geteilte Dateien wie angegeben: `ContinuousConversationMode.rest()` und `VoiceCommands.resumePhrases` nur
  hinzugefügt; Diktat unverändert (Satzende-Stille 3 s wie vorher); „klassisch“ geht den alten Weg; Rückfragen nur in
  der Offline-Gerätestimme mit `maySpeak`-Prüfung, nichts geht ins Netz; kein Eintrag in ToolRegistry, Manifest oder
  Gradle; der Dirigent übergibt nur an den normalen Sendeweg und erteilt nichts selbst.
- Erkenner streng (nur ganze kurze Äußerung). Eigene Gegenbeispiele in `SpokenControlCounterExampleTest`: Fragen über
  Stimme und Gespräch („Warum sprichst du so laut?“, „Ist das schon das Ende?“, „Wie lange soll ich warten?“) sind keine
  Befehle. „Lauter“, „Pause die Musik“, „Halt an der nächsten Tankstelle“, „Stopp den Timer“ bleiben bei Medien,
  Zuhause, Auto und Handy. „Weiter so“ ist kein Fortsetzen. Alles grün ohne Änderung am Erkenner. Keine Überschneidung
  mit den Spuren der Integration gefunden.
- Keine Absturzpfade gefunden: keine Formatierung mit Locale, Lautstärke und Wirkung in `runCatching`, alle Zeiten
  begrenzt, Wiedereintritt des Dirigenten über `flushing` begrenzt.

**Widerlegt oder eingeschränkt** (der Text des Erbauers oben bleibt stehen):

- „Arbeitet oder spricht die Antwort gerade, bricht „Stopp“ sie ab.“ Für die **Arbeit** stimmt das nicht. Solange der
  Modus denkt, läuft keine Erkennerrunde, gesprochenes „Stopp“ wird nicht gehört. `Action.CancelWork` ist in der App
  unerreichbar (`speechCancelsWork = false`). Abbrechen geht wie bisher über die STOP-Taste. Für die **gesprochene
  Antwort** stimmt es nur mit „Unterbrechen per Stimme“ (Vorgabe aus) oder nach Antippen; das sagt der Bericht im
  nächsten Punkt selbst.
- „Der Computer-Halt aus 083 läuft schon mit, weil „Stopp“ während der Arbeit `cancelLocalRequest` aufruft.“ Das stimmt
  so nicht. Gesprochenes „Stopp“ erreicht `cancelLocalRequest` nur über einen laufenden Dokumenten-Auftrag
  (`OwnerDocumentDesk.stop` → `cancelJob`) oder einen laufenden Missionsschritt (`cancelRunning`); nur dann läuft
  `computerDesk.halt()` mit. Ein eigener Computer-Auftrag hält den Modus beim Denken, dann wird „Stopp“ gar nicht
  gehört. In der klassischen Führung war es genauso, verschlechtert ist also nichts. Als Zusage taugt der Satz nicht.
- „„Stopp“ … beendet Nebenaufträge wie das klassische Stoppwort … Das Gespräch bleibt an.“ Das stimmte, aber die Antwort
  des Nebenauftrags ging verloren (Mangel 1).

**Mängel**

1. **Mittel, behoben** (`d314d03e`). Nach „Stopp“ hört das Gespräch weiter zu; das klassische Stoppwort beendete es.
   - Die sofortige Antwort eines Nebenauftrags war nicht an den Modus gebunden: „In Ordnung, ich mache nichts davon.“
     bei vorgeschlagener Auftragsfolge, oder der Bericht einer wartenden Folge. Im Zuhören ignoriert der Modus
     `assistantSpeechQueued`. Die gleichzeitig angesetzte nächste Runde rief nach 300 ms `voiceEngine.stop()`, die
     Antwort brach mitten im Satz ab.
   - Lief ein Dokumenten-Auftrag oder Missionsschritt, beendete `cancelLocalRequest(preserve)` den Sprechbereich samt
     Dirigent und nahm die angesetzte Runde weg. Das Gespräch stand auf „hört zu“, aber kein Erkenner lief, bis zum
     Antippen.
   - Behebung: `haltJobs` fragt die Nebenaufträge wie bisher (`stopDialogSideJobs`). Eine dabei neu begonnene Antwort
     bindet es über den vorhandenen Korrekturweg (`ownerCorrection` + `assistantSpeechQueued`). Der Dirigent schließt
     dafür das Mikrofon (`replySpeechStarted`) und öffnet es nach der Lücke wieder.
   - Ohne Antwort und ohne laufenden Dirigenten setzt `rearmConversationAfterDialogEnded` eine Runde an wie nach einer
     stillen Runde. Nie über eine laufende Runde, nie im Hintergrund, nie wenn der Modus nicht zuhört.
   - „Gespräch beenden“ bindet nichts: Das Gespräch endet, die Antwort wird ganz gesprochen.
2. **Gering, behoben** (`d314d03e`, billig). Wer während einer Rückfrage („Wie bitte?“) oder in der kurzen Lücke nach der
   eigenen Stimme auf „klassisch“ umschaltete, ließ das Mikrofon zu: Der Dirigent war aus, niemand setzte die Runde an.
   Jetzt `flowOff = { dialogConductor.end(); rearmConversationAfterDialogEnded() }`. Eine laufende Rückfrage wird dabei
   abgeschnitten.
3. **Mittel (Bericht), hier berichtigt:** die zwei widerlegten Sätze oben (Arbeit per „Stopp“ abbrechen,
   Computer-Halt 083).

**Tests:** `DialogCourseStopAnswerTest` war vor der Behebung rot (`ERGEBNIS tests=3 failures=1 errors=0 skipped=0`,
`gradle rc=1`), danach grün. Ganze Liste auf `779ded25` (59 Testquellen, 53 Klassen):
`ERGEBNIS tests=482 failures=0 errors=0 skipped=0`, `gradle rc=0`. `git merge-tree` mit der Integration `0696e7df`
(enthält `11af0eb4` schon): ohne Konflikt. Den zusammengeführten Baum `13f8afd9` (nur als Baum, kein Merge-Commit)
habe ich im Notizordner ganz übersetzt und mit derselben Liste geprüft: `ERGEBNIS tests=486 failures=0 errors=0
skipped=0`, `gradle rc=0`.

**Offen (gering, nicht geändert)**

- Vorgabe „Gesprächsführung an“ (Entscheidung 3). Der Erbauer schlug oben selbst „daneben, bis am Gerät gemessen“ vor;
  die Vorgabe ist trotzdem an. Damit ändert sich ohne Zutun: „Stopp“ beendet das Gespräch nicht mehr, und das Mikrofon
  bleibt bis zum Ende des Zuhörfensters offen (Vorgabe 20 s). Erkannt wird nur auf dem Gerät, die Mikrofonanzeige von
  Android ist sichtbar, der Start-Hinweis sagt es. „Warte“ pausiert nicht mehr. Umstellen ist ein Wert in
  `DialogCourseAndroid`; das entscheidet der Besitzer.
- Späte Antworten kommen erst, wenn ein abgebrochener Auftrag wirklich endet: der Bericht einer gestoppten laufenden
  Folge, „Gestoppt. Ich habe nichts geöffnet.“ Dann läuft meist schon die nächste Runde. Die Antwort steht im Chat,
  gesprochen wird sie nicht oder nur angeschnitten. So geht es schon vorher jeder ungebundenen Rede beim Zuhören.
- „Wie bitte?“ kommt auch im reinen Gespräch, wenn der Erkenner einen niedrigen Wert liefert (< 0,45, nicht geeicht).
  Höchstens zwei Rückfragen in Folge.
- Wartezeit vermutlich 4–5 s statt 3 s, falls `onEndOfSpeech` spät kommt: Erkenner-Stille (bis 2 s) plus Denkpause
  (2 s, ohne Satzzeichen +1 s). Am Gerät messen.
- Nacktes „Stopp“ ohne laufenden Auftrag gibt keine Rückmeldung, nur der Zug wird verworfen.
- Commit-Schlusszeile: BAUEN.md verlangt „Co-Authored-By: Claude …“ ohne Modellbezeichnung. Der Prüfauftrag gab
  „Claude Opus 5.5“ vor; ich bin ihm gefolgt, wie der Erbauer. Bitte einheitlich regeln.
