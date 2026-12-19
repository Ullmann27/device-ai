# Gebiet: Medien – YouTube, Spotify, Netflix, Video

## Auftrag des Besitzers

- YouTube suchen und in der App abspielen („zeig mir das neueste Video von …“).
- Im Auto und am Handy: Spotify, YouTube und Netflix über die Apps des Handys, per Sprache.
- Videos analysieren und zusammenfassen; später Videos erstellen und animieren.

## Bekannt und Grenzen

- Die Bühne hat bereits einen Kino-Zustand (`Command03HoloDeck.video`, die Seite meldet den Platz des Schirms an
  Android). Die Seite selbst lädt nichts aus dem Netz (`blockNetworkLoads`), ein Abspieler liegt also als eigene
  Android-Fläche über dem gemeldeten Platz.
- Für die YouTube-Datenschnittstelle braucht es einen Schlüssel des Besitzers (offene Entscheidung). Ohne Schlüssel
  denkbar: ~~Kanal-Feeds~~, Übergabe an die YouTube-App. Nutzungsbedingungen aus der Erstquelle prüfen und zitieren.
  **„Kanal-Feeds ohne Schlüssel“ ist widerlegt** (Brett 011, bestätigt vom Koordinator in 013): Die `robots.txt` von
  YouTube sperrt `/feeds/videos.xml`, und die Nutzungsbedingungen verbieten automatisierten Zugriff außer für
  Suchmaschinen nach `robots.txt` oder mit schriftlicher Erlaubnis. Belege mit Zitat unter „Recherche“, Punkt 3.
- Kein Herunterladen von Videos, kein Umgehen von Werbung oder Schutz.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Verstehen von Medienwünschen (Suchbegriff, Kanal, „das neueste“, Dienst), Auswerten eines
Kanal-Feeds, Bau der Absichten und Verweise für YouTube, Spotify und Netflix nach offizieller Dokumentation,
Zustände für den Kino-Schirm.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Gelesen in `/home/user/device-ai` (Zweig des Koordinators `claude/continuum-holo-2050-20261218`, Stand `e123ec8e`,
18.12.2026 gegen 10:04 UTC; die Zeilen wandern, solange dort gearbeitet wird). Pfade ohne Vorsatz liegen unter
`app/src/main/java/at/heinz/deviceai/`.

**Kino-Schirm der Bühne (vorhanden, aber von niemandem benutzt)**

- `ui/Command03HoloDeck.kt:405` – `data class Video(headline, channel = "", state = "LOADING", note = "")`.
- `ui/Command03HoloDeck.kt:529` – `fun video(next: Video?)`: begrenzt Überschrift 120, Kanal 60, Hinweis 140 Zeichen;
  der Zustand muss in `VIDEO_STATES` stehen (`:668`: `READY, LOADING, PLAYING, PAUSED, ERROR`). `:561`: Modus
  `"cinema"`, sobald ein Video gesetzt ist.
- **Kein Aufrufer von `.video(`** im ganzen Quelltext (gesucht mit grep) – das ist die erste Anschlussstelle.
- `assets/continuum-command03/holo-deck.js:25` (`VIDEO_STATES`), `:374` (`drawVideo`), `:657` (`reportScreen`: meldet
  `left,top,width,height` in CSS-Pixeln, wenn der Kino-Modus läuft und der Schirm breiter als 40 px ist).
- `ui/ContinuumCommand03OriginalStage.kt:40` – Parameter `onHoloScreen: (IntArray?) -> Unit = {}`; `:58` Prüfmuster
  `HOLO_SCREEN`; `:519–522` Annahme des Befehls `holo-screen`; `:469` `blockNetworkLoads = true`.
- `AgentActivity.kt:2943` – Aufruf von `ContinuumCommand03OriginalStage(this, …)`; `onHoloScreen` wird dort **nicht**
  übergeben (grep leer) – zweite Anschlussstelle. `:2491` `command03Holo`, `:2520` `holoSpeech`, `:2580`
  `scheduleCommand03HtmlState`.

**Apps öffnen und Dienste beim Namen kennen**

- `DeviceToolExecutor.kt:412` und `CommandInterpreter.kt:400` – Zuordnung `"youtube" → "com.google.android.youtube"`.
- `cognitive/OwnerUnderstandingLexicon.kt:85` – Eintrag „YouTube“ mit gehörten Schreibweisen (`jutjub`, `jutub`,
  `youtub`, `jutube`, `jutiub`, `you tube`, `ju tjub`); `:96` – „Spotify“ (`spotifei`, `spottifei`, `spotifai`).
  **Kein Eintrag für Netflix.**
- `ToolRegistry.kt:110` – Werkzeug `launch_app` (`Risk.CONFIRM`, braucht den vollen Paketnamen); `:93` `web_search`;
  `:130` `open_file`. `ToolRegistry.kt:3` `ToolSpec(name, label, description, risk, required, optional)`.
- `AgentToolLayer.kt:14` `ToolProposal`, `:139` `ToolRunner`, `:143` `ToolGate`.
- `AgentActivity.kt:8705` – interne Navigation (`OwnerInternalNavigationIntent.resolve`), `:7864`
  `runExplicitAppLookup` (App-Spur). Der vorhandene Test
  `app/src/test/java/at/heinz/deviceai/cognitive/OwnerInternalNavigationIntentTest.kt:97` hält fest, dass
  „Öffne Spotify“ und „Öffne Netflix“ in der App-Spur bleiben – mein Erkenner fasst das nicht an.

**Netz lesen mit Freigabe (Vorbild für einen späteren Abruf)**

- `ApprovedNewsFeedToolRunner.kt:29` und `:114` – Feeds nur über `ResearchProviderPolicy(allowedHosts = …)` mit
  Grenzen für Größe, Zeit und Weiterleitungen; `AgentActivity.kt:677` `webToolGate = ApprovedWebToolGate(…)`.
- `cognitive/NewsFeedParser.kt:26` (`internal object`), `:148` `plain(raw, max)`, `:195` `parseDate(value)` – beide
  benutze ich wieder. Der Parser selbst verlangt https-Links; das dokumentierte YouTube-Format nennt
  `http://www.youtube.com/watch?v=…`, deshalb ein eigener, enger Leser.

**Manifest und Bibliotheken**

- `app/src/main/AndroidManifest.xml:5` `INTERNET`, `:21` `QUERY_ALL_PACKAGES` (damit ist die Prüfung „nimmt eine App
  diese Absicht an?“ ohne `<queries>`-Eintrag möglich), `:7` `RECORD_AUDIO`.
- `app/src/notificationAccess/AndroidManifest.xml:8` – der Benachrichtigungs-Dienst
  (`notifications/ContinuumNotificationListener.kt`) ist **nur** mit `-PcontinuumNotificationAccess=true` im Paket
  (`app/build.gradle.kts:272`); der Kommentar dort sagt, dass Play Protect eine solche APK beim Installieren aus
  Browser oder Dateimanager sperrt. Folge für mich: Steuern fremder Wiedergabe über `MediaController` gibt es nur in
  dieser Bau-Variante.
- `app/build.gradle.kts:315` okhttp 4.12.0. **Nicht vorhanden:** media3/ExoPlayer, `androidx.webkit`,
  `androidx.browser` (Custom Tabs). `android.media.MediaPlayer` nur in `voice/VoicePreviewPlayer.kt:4`.
- Ein Paket `media/` gab es nicht.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Seiten abgerufen am 18.12.2026 mit neutralem Abrufprogramm, ohne Angaben zum Besitzer. Zitate wörtlich.

**1. Eingebetteter YouTube-Abspieler – Pflichten** (YouTube API Services, „Required Minimum Functionality“,
Stand der Seite 03.12.2026, https://developers.google.com/youtube/terms/required-minimum-functionality)

- Kennung der App ist Pflicht: „API Clients that use the YouTube embedded player (including the YouTube IFrame Player
  API) must provide identification through the HTTP Referer request header.“ Form: „Specify HTTPS as the protocol.
  Within the URL, the domain name must be your application identifier ("app ID")“. Für WebView nennt die Seite
  „Android loadDataWithBaseURL“ und „Android loadUrl with the Referer HTTP Header added to the additionalHttpHeaders
  parameter“.
- Nur die Ansicht des Systems: „use one of the OS-provided WebView types … Android OS: WebView or CustomTabs“.
- Größe: „Embedded players must have a viewport that is at least 200px by 200px. … We recommend 16:9 players be at
  least 480 pixels wide and 270 pixels tall.“
- Autoplay: „an API Client must not initiate an automatic playback until the player is visible and more than half of
  the player is visible on the page or screen.“ und „A page or screen must not have more than one YouTube player
  that automatically plays content simultaneously.“
- Nichts davor: „You must not display overlays, frames, or other visual elements in front of any part of a YouTube
  embedded player, including player controls.“
- Keine Eingriffe: „You must not make changes to the YouTube player that are not explicitly described by the API
  documentation.“ und „You must not use mouseovers or touch events on a YouTube player to initiate any action on the
  user's behalf“.

**2. YouTube – was verboten ist** (YouTube API Services, „Developer Policies“, Stand 06.11.2026,
https://developers.google.com/youtube/terms/developer-policies)

- Nicht erlaubt: „download, import, backup, cache, or store copies of YouTube audiovisual content without YouTube's
  prior written approval“, „make content available for offline playback“.
- „modify, interfere with, replace, or block advertisements placed or served by YouTube“; „modify, build upon, or
  block any portion or functionality of a YouTube player“.
- „separate, isolate, or modify the audio or video components of any YouTube audiovisual content“ – also kein
  Herausziehen von Bildern oder Ton zum Analysieren.
- Keine Wiedergabe im Hintergrund: „create, include, or promote features that play content, including audio or video
  components, from a background player, meaning a player that is not displayed in the page, tab, or screen that the
  user is viewing“.
- „use any technology other than YouTube API Services to access or retrieve API Data, including to access any portion
  of any YouTube audiovisual content“; kein Auslesen der Seiten („scrape“).
- „API Clients must not charge users to watch content in an embedded YouTube player.“ – wichtig für eine
  Kundenversion gegen Geld.
- Nicht nachbauen: „must not mimic or replicate YouTube's core user experiences … unless they add significant
  independent value“. Suchergebnisse dürfen nicht verändert werden. Nicht autorisierte Daten höchstens 30 Tage
  speichern.
- „The YouTube IFrame Player API service … does not require authorization“ – der Abspieler braucht keinen Schlüssel.

**3. Kanal-Feeds ohne Schlüssel – nicht frei** (widerlegt die frühere Annahme oben)

- https://www.youtube.com/robots.txt enthält für alle Abrufprogramme: `Disallow: /feeds/videos.xml` und
  `Disallow: /results`.
- Nutzungsbedingungen von YouTube (Fassung vom 15.12.2023, https://www.youtube.com/static?template=terms): nicht
  erlaubt ist, „access the Service using any automated means (such as robots, botnets or scrapers) except (a) in the
  case of public search engines, in accordance with YouTube's robots.txt file; or (b) with YouTube's prior written
  permission“.
- Dokumentierter Weg 1, Push: https://developers.google.com/youtube/v3/guides/push_notifications – PubSubHubbub mit
  Thema `https://www.youtube.com/xml/feeds/videos.xml?channel_id=CHANNEL_ID`; die Seite zeigt das Atom-Format mit
  `<yt:videoId>`, `<yt:channelId>`, `<title>`, `<link rel="alternate" href="http://www.youtube.com/watch?v=VIDEO_ID"/>`,
  `<author><name>`, `<published>`, `<updated>`. Braucht einen eigenen, aus dem Netz erreichbaren Empfangs-Server.
- Dokumentierter Weg 2, Data API mit Schlüssel des Besitzers:
  https://developers.google.com/youtube/v3/determine_quota_cost – „default quota allocation of 100 search.list calls,
  100 videos.insert calls, and 10,000 units per day combined for all other endpoints“; `channels.list`,
  `playlistItems.list`, `videos.list` kosten je 1 Einheit. https://developers.google.com/youtube/v3/docs/channels/list
  – Filter `forHandle`; „Public channel data retrieved with the id, forHandle, or forUsername filter doesn't require
  authorization“ (ein Schlüssel genügt, keine Anmeldung). „Neuestes Video von Kanal X“ = `channels.list` +
  `playlistItems.list` = 2 Einheiten; Suche nach einem Namen nur 100 Aufrufe am Tag.
- **Beobachtet, nicht dokumentiert (unsicher):** Ein einzelner Probe-Abruf von
  `https://www.youtube.com/feeds/videos.xml?channel_id=…` lieferte HTTP 200, 15 Einträge, Shorts als `/shorts/ID`,
  die Kanal-Kennung im Kopf ohne das führende „UC“. Die dokumentierte Thema-Adresse liefert beim direkten Abruf nur
  eine feste Hinweisdatei. Der Feed funktioniert technisch, ist aber nach den Quellen oben nicht für Programme frei.

**4. Abspieler: Zustände, Fehler, Adresse**

- https://developers.google.com/youtube/iframe_api_reference (Stand 03.12.2026): Zustände „-1 – unstarted, 0 – ended,
  1 – playing, 2 – paused, 3 – buffering, 5 – video cued“. Fehler: 2 (Kennung hat nicht 11 Zeichen oder ungültige
  Zeichen), 5 (im HTML5-Abspieler nicht abspielbar), 100 („The video requested was not found … removed … or has been
  marked as private“), 101 („The owner of the requested video does not allow it to be played in embedded players“),
  150 („This error is the same as 101“), 153 („The request does not include the HTTP Referer header or equivalent
  API Client identification“).
- https://developers.google.com/youtube/player_parameters: Adresse `https://www.youtube.com/embed/VIDEO_ID`;
  `origin`: „If you are using the IFrame API … you should always specify your domain as the origin parameter value“;
  `enablejsapi`, `autoplay`, `start`.
- https://developers.google.com/youtube/v3/docs/captions/download: „Calling this method requires permission to edit
  the video's captions.“ – Untertitel fremder Videos sind über die Schnittstelle nicht zu haben; Kosten 200 Einheiten.
- https://support.google.com/youtube/answer/11585688: Handle „Is between 3-30 characters“ (Ausnahmen für einige
  Schriften), darf `_ - . ·` enthalten, „but not at the beginning or end“.
- Nicht erreichbar: `developers.google.com/youtube/android/player` (404) – zur früheren Android-Abspieler-Bibliothek
  habe ich keine Aussage.

**5. Android: Übergabe an Apps und Steuern der Wiedergabe**

- https://developer.android.com/guide/components/intents-common, „Play music based on a search query“ (Stand
  16.12.2026): Aktion `INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH`, `MediaStore.EXTRA_MEDIA_FOCUS (required)`, Arten
  Any/Unstructured (`"vnd.android.cursor.item/*"`), Genre, Artist, Album, Song, Playlist; `QUERY` immer dabei.
- https://developer.android.com/reference/android/media/AudioManager: `dispatchMediaKeyEvent` – „Sends a simulated key
  event for a media button.“ Braucht keine Berechtigung.
- https://developer.android.com/reference/android/media/session/MediaSessionManager (Stand 17.12.2026): laufende
  Sitzungen fremder Apps nur mit `MEDIA_CONTENT_CONTROL` (System) oder „an enabled notificationlistener using the
  NotificationListenerService APIs“.
- https://developer.android.com/training/cars und …/training/cars/parked/video (Stand 09.12.2026): „The Media
  category doesn't include video content“; „Video apps let users view streaming videos while the car is parked.“;
  „all video apps must pause playback when user experience restrictions are active“.

**6. Spotify**

- https://developer.spotify.com/documentation/android/tutorials/content-linking: „The Spotify app for Android uses
  the package name com.spotify.music.“; „Start an activity for an ACTION_VIEW Intent, passing your app's package name
  in the EXTRA_REFERRER field.“; „In order for Spotify to attribute traffic to your app, pass your application's
  package name in the utm_campaign query string parameter“; Rückweg: Weblink `open.spotify.com`.
- https://developer.spotify.com/documentation/web-api/concepts/spotify-uris-ids: Beispiel
  `spotify:track:6rqhFgbbKwnb9MLmUQDhG6`; „Spotify ID: The base-62 identifier“.
- **Unsicher:** ob die Spotify-App `MEDIA_PLAY_FROM_SEARCH` annimmt, wenn es gezielt an sie geht; ob
  `open.spotify.com/search/<Text>` in der App eine Suche öffnet. Die Entwickler-Bedingungen von Spotify habe ich
  geladen, aber nicht ausgewertet.

**7. Netflix**

- Netflix veröffentlicht keine Entwickler-Dokumentation; ich habe keine amtliche Quelle für Verweise gefunden.
  Einziger Beleg aus erster Hand: https://www.netflix.com/.well-known/assetlinks.json nennt
  `com.netflix.mediaclient` für `www.netflix.com`.
- Nutzungsbedingungen (https://help.netflix.com/legal/termsofuse, Stand 10.04.2026; die Fassung kann je Land
  abweichen): nicht erlaubt ist, „use any robot, spider, scraper or other automated means to access the Netflix
  service“ und Schutz zu umgehen.
- **Unsicher:** `https://www.netflix.com/title/<Zahl>` und `…/search?q=<Text>` sind die Adressen der Webseite; dass
  die App sie so öffnet, ist nicht dokumentiert.

**8. Welche App zu welchem Dienst gehört** – aus den eigenen Dateien der Dienste:
https://www.youtube.com/.well-known/assetlinks.json → `com.google.android.youtube`;
https://open.spotify.com/.well-known/assetlinks.json → `com.spotify.music`; Netflix siehe 7.

## Entwurf

**Grundsatz.** Das Gebiet liefert Daten, keine Wirkung. Jeder Start einer fremden App und jeder Befehl an ein Gerät
läuft über das gemeinsame `ToolGate` mit Bestätigung des Besitzers. Kein zweiter Planer, kein eigener Netzabruf.

**1. Verstehen.** `MediaWishes.parse(Äußerung)` erkennt abweisend vier Arten von Wünschen: suchen bei einem Dienst,
abspielen (mit oder ohne Dienst), „das neueste Video von <Kanal>“ und Befehle für das, was gerade läuft
(Pause, Weiter, Nächstes, Vorheriges). Die gehörten Schreibweisen der Dienste kommen aus dem vorhandenen
`OwnerUnderstandingLexicon`. Alles, was nicht genau passt, ist kein Medienwunsch und bleibt bei den anderen Spuren
(„Öffne Spotify“ bleibt App-Spur). Eingehängt wird der Erkenner in der Weiche für Besitzer-Äußerungen nach der
internen Navigation und vor dem allgemeinen Modell.

**2. Am Handy an die Apps übergeben.** `MediaHandover` baut für jeden Wunsch die Übergaben, die beste zuerst: gezielt
an die App des Dienstes, dann dieselbe Adresse für irgendeine App (Browser). YouTube, Spotify, Netflix über
`ACTION_VIEW` auf die https-Adressen, für die die Dienste ihre App selbst benennen; Musik ohne genannten Dienst
über Androids dokumentierte Absicht `MEDIA_PLAY_FROM_SEARCH`. Jede Übergabe trägt ein Kennzeichen (`MediaBasis`):
dokumentiert, App-Link oder unbestätigt. Der spätere Ausführer prüft mit dem Paket-Manager, ob eine App die Absicht
annimmt, bevor er sie dem Besitzer zur Bestätigung anbietet.

**3. In der App abspielen (Kino-Schirm).** YouTubes eingebetteter Abspieler in einer System-WebView als eigene
Android-Fläche genau auf dem Platz, den die Bühne über `holo-screen` meldet; die Bühnenseite bleibt ohne Netz. Die
Fläche lädt eine kleine eigene Seite mit `loadDataWithBaseURL("https://<Anwendungs-ID>", …)`, die den Abspieler mit
der Adresse aus `YouTubeEmbed.request` einbindet – so entsteht der verlangte Referer. Die Meldungen des Abspielers
(Zustand, Fehler) gehen als `CinemaScreen.Event` in `CinemaScreen.Showing.after`; dessen `view` wird an
`command03Holo.video(…)` gegeben. Regeln aus den Bedingungen, im Code festgehalten: Platz kleiner als 200 × 200 →
kein Abspieler, sondern Übergabe an die YouTube-App; Autoplay nur, wenn mehr als die Hälfte sichtbar ist und der
Besitzer genau dieses Video verlangt hat; Überschrift und Hinweis der Bühne liegen außerhalb des gemeldeten Platzes
(nichts vor dem Abspieler); bei Fehler 101/150/5 wird die YouTube-App angeboten. Keine Wiedergabe im Hintergrund:
Fläche weg oder App nicht sichtbar → pausieren. Keine Werbung sperren, nichts herunterladen.

**4. „Das neueste Video von …“.** Zwei Schritte: Name → Kanal, Kanal → neuestes Video. Ohne Netz geht der erste
Schritt nur über die eigene Kanal-Liste des Besitzers (`ChannelBook`: gesprochener Name → Kanal-Kennung, nur ganze
und eindeutige Treffer). Der zweite Schritt braucht Daten von YouTube; dokumentiert sind die Data API mit Schlüssel
(2 Einheiten) oder Push. Der Leser `YouTubeChannelFeed.parse` wertet das dokumentierte Atom-Format aus, sobald ein
erlaubter Weg den Text liefert; mit Schlüssel käme ein zweiter Leser für die JSON-Antwort dazu, über den vorhandenen
Weg `ApprovedWebResearchSession`/`ResearchProviderPolicy` mit genau einem erlaubten Rechner
(`www.googleapis.com`). Ohne Entscheidung des Besitzers bleibt es bei: Kanal in der YouTube-App öffnen.

**5. Laufende Wiedergabe steuern.** Pause/Weiter/Nächstes/Vorheriges als Medientaste über
`AudioManager.dispatchMediaKeyEvent` (keine Berechtigung, wirkt auf die App, die gerade spielt). Anzeigen, was läuft,
ginge nur mit Benachrichtigungs-Zugriff (`MediaController`) – den gibt es nur in der Bau-Variante mit
`-PcontinuumNotificationAccess=true`.

**6. Anderes Gerät (Fernseher, Radio) – Vorgabe aus Brett 012.** Nennt die Äußerung ein Gerät als Ort („auf dem
Fernseher im Wohnzimmer“, „am Küchenradio“), wird es zum Ziel des Wunsches (`MediaTarget`) und aus den Worten
genommen. `MediaWishes.order` bzw. `MediaOrders.of` liefern dann eine `MediaOrder`: Ziel, Inhalt als Verweis **oder**
als „Dienst + Suchtext“ (mit dem Vermerk abspielen oder nur suchen), dazu die öffentliche Adresse eines bekannten
Inhalts. Für ein anderes Gerät ist die Liste der Handy-Übergaben mit Absicht leer – nichts startet still auf dem
falschen Gerät. Den Weg zum Gerät baut das Gebiet Zuhause. Unklare Nennungen („über den Fernseher“, zwei Geräte)
werden nicht entschieden. „Starte Netflix auf dem Fernseher“ ohne Inhalt bleibt bei Zuhause (App-Start gilt für jede
App des Fernsehers, nicht nur für meine drei Dienste).

**7. Im Auto.** Musik über dieselben Übergaben (Spotify, Musik-App). Video nur im Stand: Androids Regeln für
Fahrzeuge nehmen Video aus der Medien-Kategorie aus und verlangen Pause, sobald Fahr-Einschränkungen gelten. Der
Spracheinstieg im Auto gehört dem Gebiet `auto`; Medien liefert nur `MediaOrder`/`MediaLaunch`.

**8. Videos analysieren und zusammenfassen.** Für YouTube bleibt nach den Bedingungen nur, was die Schnittstelle
hergibt: Titel, Beschreibung, Kapitel über `videos.list` (mit Schlüssel). Kein Herausziehen von Bild oder Ton, keine
fremden Untertitel. Eigene Videos des Besitzers auf dem Gerät sind davon nicht berührt: Bilder in Abständen an das
vorhandene Bildverständnis, Ton an die vorhandene Spracherkennung, Zusammenfassung über `LocalModelRuntime` und
`AiContextCompiler` – eigener späterer Baustein.

**9. Videos erstellen und animieren.** Später, getrennt, nur Vollversion (kostenpflichtige Dienste). Aus der
Merkliste des Besitzers (ich habe nur die Überschriften der Einträge gesehen, nicht ihren Inhalt) hier zu beachten:
Der Name des Besitzers darf in Videos und Werbung nicht vorkommen; Fertiges wird nicht gelöscht; ein grüner Test
ist kein Beleg dafür, wie etwas aussieht.

**Nur in die Vollversion des Besitzers:** der eigene YouTube-Schlüssel und alles, was ihn braucht (neuestes Video per
Abruf, Suche in der App, Metadaten zum Zusammenfassen); die eigene Kanal-Liste; das Steuern über
Benachrichtigungs-Zugriff; der Rückweg über die Fernbedien-App per Bedienhilfe (Brett 012/014); Videos erstellen.
In eine Kundenversion können: Erkenner, Übergabe an die Apps, eingebetteter Abspieler – dieser aber nicht hinter
einer Bezahlschranke („must not charge users to watch content in an embedded YouTube player“) und mit einer
neutralen Anwendungs-ID, weil die ID als Referer an YouTube geht.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-medien-20261218`, Commit `e1283035`, Entwurf
https://github.com/Ullmann27/device-ai/pull/886 (Entwurf, nicht zusammengeführt). Nur neue Dateien im Paket
`at.heinz.deviceai.media.hub`:

| Datei (`app/src/main/java/at/heinz/deviceai/media/hub/`) | Was sie kann |
|---|---|
| `MediaReference.kt` | `MediaService` (YouTube, Spotify, Netflix mit Paketname). `MediaReference`: Video, Kanal, Handle, Spotify-Inhalt, Netflix-Titel – nur mit gültiger Kennung konstruierbar. `MediaReferences.parse`: liest Links und `spotify:`-Verweise; feste Liste von Rechnernamen, nur http/https, kein Benutzerteil, nur Standard-Port, höchstens 2 048 Zeichen; Startzeit `t=90`, `1m30s`. |
| `MediaHandover.kt` | `MediaLaunch` (Absicht als reine Daten), `MediaBasis`, `MediaHandover.open/search/play`, `YouTubeEmbed.request` (Adresse + Referer, `null` bei ungültiger Anwendungs-ID), `MediaText` (begrenzter Klartext ohne Steuer- und Bühnenzeichen, Prozent-Kodierung nach RFC 3986). |
| `MediaOrder.kt` | `MediaTarget` (Handy, Fernseher, Radio; das Gerät in den Worten des Besitzers), `MediaContent` (Verweis oder Dienst + Suchtext), `MediaOrder`, `MediaOrders.of/query`. |
| `YouTubeChannelFeed.kt` | Liest das dokumentierte Atom-Format aus Text: höchstens 600 000 Zeichen, 50 Videos, ohne XML-Parser (keine externen Entitäten möglich); Eintrag nur mit gültiger Video- und Kanal-Kennung und Titel; Doppelte verworfen; `newest()` nur nach lesbarem Veröffentlichungsdatum. |
| `CinemaScreen.kt` | Platz des Schirms prüfen (`place`, `placement`), Zustände aus den Meldungen des Abspielers (`Showing.after`), deutsche Hinweise zu den Fehlern; `MediaStage.newestVideos` → `[[D4 liste | Neu von … | Titel; Titel]]`. |
| `MediaWish.kt` | `MediaWishes.parse/handovers/order`, `ChannelBook`. |

Tests in `app/src/test/java/at/heinz/deviceai/media/hub/`: `MediaReferenceTest`, `MediaHandoverTest`,
`MediaOrderTest`, `YouTubeChannelFeedTest`, `CinemaScreenTest`, `MediaWishTest`.

**Was er noch nicht kann:** Er wird von der App nirgends aufgerufen. Es gibt keine Android-Fläche für den Abspieler,
keinen Ausführer, der eine `MediaLaunch` startet, keinen Abruf von YouTube-Daten, keine gespeicherte Kanal-Liste,
kein Senden einer Medientaste, keinen Transport zum Fernseher. Analysieren und Erstellen von Videos sind nicht
begonnen.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (im Hintergrund, Ausgabe nach `/home/user/wt/medien/lauf5.out`, Bau-Protokoll `/home/user/wt/medien/bau.log`):

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/medien /home/user/wt/medien/meine-tests.txt \
      at.heinz.deviceai.media.hub.MediaReferenceTest at.heinz.deviceai.media.hub.MediaHandoverTest \
      at.heinz.deviceai.media.hub.YouTubeChannelFeedTest at.heinz.deviceai.media.hub.CinemaScreenTest \
      at.heinz.deviceai.media.hub.MediaWishTest at.heinz.deviceai.media.hub.MediaOrderTest

Wörtliche Ergebniszeile des letzten Laufs (Lauf 5, Bau-Sperre erhalten 10:02:52 UTC, auf dem Stand des Commits
`e1283035`):

    ERGEBNIS tests=63 failures=0 errors=0 skipped=0

`gradle rc=0`. Je Klasse: `MediaReferenceTest` 11, `MediaHandoverTest` 14, `YouTubeChannelFeedTest` 11,
`CinemaScreenTest` 9, `MediaWishTest` 13, `MediaOrderTest` 5. Die ganze App wurde dabei mit dem neuen Paket
übersetzt. Frühere Läufe: Lauf 1 (nur `MediaReferenceTest`) `ERGEBNIS tests=11 failures=0 errors=0 skipped=0`;
Lauf 2 (fünf Klassen) `tests=56`; Lauf 3 `tests=57`; Lauf 4 `tests=63`, alle ohne Fehler.

Die Tests prüfen unter anderem: fremde und nachgemachte Rechnernamen, Benutzerteil und Port im Link, kaputte
Prozent-Kodierung, überlange Eingaben (bis mehrere Millionen Zeichen), Steuer- und unsichtbare Zeichen,
Bühnen-Zeichen in Titeln und Suchtexten (`[[ … ]]` kann nicht in eine Anzeige rutschen), Feed mit externer Entität,
endlosen Feldern, widersprüchlichen Kennungen und Daten jenseits von 2100; dass meine Konstanten Androids eigenen
gleichen (`Intent`, `MediaStore`, `SearchManager`, `KeyEvent`); verneinte und doppelte Wünsche; dass ein Wunsch für
den Fernseher nichts auf dem Handy startet.

**Nicht geprüft:**

- Nichts auf einem Gerät. Keine Übergabe an die YouTube-, Spotify- oder Netflix-App wurde je ausgeführt.
- Ob die Apps die als unbestätigt gekennzeichneten Übergaben annehmen (Suche per Link bei allen drei Diensten,
  `MEDIA_PLAY_FROM_SEARCH` gezielt an Spotify, Kanal per Handle, Netflix-Titel per Link).
- Der eingebettete Abspieler in einer WebView über der Bühne: Referer, Fehler 153, Lage der Fläche, Drehen und
  Falten des Geräts, Wärme.
- Die Anschlüsse in gemeinsamen Dateien (unten) – nicht gebaut, also auch nicht geprüft.
- Die Testdaten des Feed-Lesers sind selbst gebaut nach dem dokumentierten und dem einmal beobachteten Aufbau; kein
  Mitschnitt eines echten Feeds im Test.
- Die Erkennung an echter, diktierter Sprache des Besitzers; nur geschriebene Sätze im Test.
- Das Aussehen: grüne Tests sagen nichts darüber, wie der Kino-Schirm aussieht.
- Die Entwickler-Bedingungen von Spotify (nicht ausgewertet).

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine dieser Dateien angefasst. Die Code-Zeilen sind Vorschläge, nicht gebaut und nicht geprüft.

1. **`AgentActivity.kt`, Aufruf `ContinuumCommand03OriginalStage(this, …)` (derzeit Zeile 2943).**
   Code: `onHoloScreen = { values -> placeCinemaPlayer(CinemaScreen.placement(CinemaScreen.place(values), sichtbarerAnteil)) }`.
   Grund: Nur so erfährt Android den Platz des Schirms. `placement.refusal == null` → WebView-Fläche auf
   `placement.place` legen (CSS-Pixel × Dichte der WebView), sonst Fläche entfernen und bei `TOO_SMALL` die
   YouTube-App anbieten.
2. **`AgentActivity.kt`, bei `command03Holo` (derzeit Zeile 2491 ff.).**
   Code: `val v = showing.view; if (command03Holo.video(Command03HoloDeck.Video(v.headline, v.channel, v.state.name, v.note))) scheduleCommand03HtmlState()`
   und zum Schließen `command03Holo.video(null)`.
   Grund: `video(…)` hat bisher keinen Aufrufer; die fünf Zustandsnamen von `CinemaScreen.State` sind genau die der
   Bühne.
3. **`AgentActivity.kt`, neue Abspieler-Fläche (neue Methode neben der Bühne).**
   Code: `val r = YouTubeEmbed.request(showing.video, packageName, autoplay = placement.mayAutoplay && vomBesitzerVerlangt) ?: return`
   und `player.loadDataWithBaseURL(r.referer, <eigene kleine Seite mit iframe src=r.url und IFrame-API>, "text/html", "utf-8", null)`;
   Meldungen der Seite → `showing = showing.after(CinemaScreen.Event.PlayerState(code))` bzw. `PlayerError(code)`.
   Grund: YouTube verlangt den Referer `https://<Anwendungs-ID>`, sonst Fehler 153. Die Fläche könnte ich in einer
   eigenen neuen Datei im Paket `media/hub` liefern; nur das Einhängen in die Ansicht ist gemeinsame Datei.
4. **`AgentActivity.kt`, Weiche für Besitzer-Äußerungen, nach `OwnerInternalNavigationIntent.resolve` (derzeit Zeile
   8705) und vor dem allgemeinen Modell.**
   Code: `MediaWishes.parse(request)?.let { wish -> … }` – `Transport` mit Ziel Handy →
   `audioManager.dispatchMediaKeyEvent(KeyEvent(ACTION_DOWN/UP, wish.command.keyCode))`; `Search`/`Play` →
   `MediaWishes.order(wish, packageName)` → Werkzeug aus Punkt 5; `NewestFromChannel` → `ChannelBook.find(wish.channel)`,
   sonst Rückfrage an den Besitzer.
   Grund: Medienwünsche sollen nicht erst durch das Modell laufen. Abstimmen mit dem Gebiet `verstehen`, damit es
   nur eine Weiche gibt.
5. **`ToolRegistry.kt`, Werkzeugliste (bei `launch_app`, derzeit Zeile 110).**
   Code: `ToolSpec("media_handover", "Medien öffnen", "Übergibt einen Medienwunsch an YouTube, Spotify oder Netflix (Link oder Suche) und startet dafür eine andere App.", Risk.CONFIRM, required = setOf("service", "query"))`
   samt Ausführung: `MediaLaunch` → `Intent(action, Uri.parse(uri)).setPackage(packageName).putExtra(…)`, vorher
   `packageManager.resolveActivity(…) != null`; erste angenommene Übergabe der Liste nehmen.
   Grund: Start einer fremden App ist Wirkung nach außen und läuft nur über `ToolGate` mit Bestätigung.
6. **`cognitive/OwnerUnderstandingLexicon.kt`, Liste `STATIC` (bei Zeile 96) – gehört dem Gebiet `verstehen`.**
   Code: `Entry("Netflix", Kind.APP, listOf(…))` mit den Schreibweisen, die das Diktat wirklich liefert.
   Grund: Netflix hat keinen Eintrag; mein Erkenner kennt deshalb nur die Schreibweise „Netflix“. Die gehörten
   Formen muss der Besitzer einmal diktieren – ich erfinde keine.
7. **Gebiet Zuhause (`smarthome/`), kein Eingriff in eine gemeinsame Datei.** Eingang für den Transport:
   `MediaOrder` mit `target.kind` Fernseher/Radio, `target.spoken`, `content` (Verweis mit `link` oder
   `MediaContent.Query(service, text, play)`), `summary` für die Bestätigung.
8. **`AndroidManifest.xml`, `build.gradle*`: für diesen Baustein nichts.** Später nur, falls der Besitzer es will:
   Benachrichtigungs-Zugriff für „was läuft gerade“ (bestehende Überlagerung `src/notificationAccess`).

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Dieser Baustein:** keine neue Berechtigung, keine neue Bibliothek, kein Modell, keine Schrift, kein fremder
  Quelltext, keine Kosten. Verwendet nur vorhandenes: `cognitive.NewsFeedParser.plain/parseDate`,
  `cognitive.OwnerUnderstandingLexicon.STATIC/letters`.
- **Abspieler in der App (später):** System-WebView, schon Teil von Android; `INTERNET` ist vorhanden. Keine
  Bibliothek nötig. Bedingungen: YouTube API Services Terms samt Developer Policies und Required Minimum
  Functionality (oben zitiert). Kostenlos; der Abspieler braucht keinen Schlüssel.
- **YouTube Data API (nur mit Entscheidung des Besitzers):** eigener Schlüssel aus einem Google-Cloud-Projekt des
  Besitzers. Kostenlos im Rahmen von 10 000 Einheiten am Tag und 100 Suchen am Tag; mehr nur auf Antrag. Der
  Schlüssel gehört nicht in den Quelltext und nicht auf GitHub.
- **Übergabe an Apps:** keine Berechtigung; `QUERY_ALL_PACKAGES` ist schon da. Spotify, YouTube, Netflix müssen auf
  dem Handy installiert und angemeldet sein; Abos sind Sache des Besitzers.
- **Medientasten:** keine Berechtigung. **„Was läuft gerade“:** Benachrichtigungs-Zugriff, nur in der Bau-Variante
  mit Überlagerung, vom Besitzer in den Android-Einstellungen einzuschalten.
- **Nichts gekauft, kein Konto angelegt.**

## Rückfragen und offene Entscheidungen des Besitzers

1. **Eigener YouTube-Schlüssel – ja oder nein?** (Koordinator hat es in 013 in die Liste aufgenommen.) Ohne
   Schlüssel: kein „neuestes Video“ per Abruf, keine Suche in der App, nur Übergabe an die YouTube-App und Abspielen
   eines bekannten Videos. Meine Empfehlung: Schlüssel, kein direkter Feed-Abruf.
2. **Anwendungs-ID als Kennung nach außen.** YouTube verlangt die Anwendungs-ID als Referer (Pflicht, sonst Fehler
   153); Spotify nimmt sie wahlweise als Referrer und `utm_campaign`. Die heutige ID enthält einen Vornamen. Für die
   Kundenversion eine neutrale ID wählen (Gebiet `handy`/Koordinator); für die Vollversion entscheiden, ob die
   Zuordnung an Spotify überhaupt mitgeschickt wird (im Code abschaltbar: leerer `ownPackage`).
3. **Bestätigung bei jeder Übergabe oder einmalige Dauer-Freigabe je Dienst?** Im Auto ist „jedes Mal bestätigen“
   lästig; ohne Entscheidung bleibt es bei jedes Mal.
4. **Benachrichtigungs-Zugriff für „was läuft gerade“** – nur mit der Bau-Variante, die per adb installiert werden
   muss. Gewünscht?
5. **Eigene Kanal-Liste:** Welche Kanäle sollen beim Namen gehen? Ich brauche je Kanal die Kanal-Kennung oder einen
   Link, und wie der Besitzer den Kanal nennt.
6. **Netflix-Schreibweisen aus dem Diktat** für das Lexikon (Anschlussstelle 6).
7. **Netflix:** nur Übergabe per Link und Suche möglich, nichts Amtliches – so in Ordnung?
8. **An das Gebiet `verstehen`:** eine gemeinsame Weiche für Erkenner (Anschlussstelle 4) – ruft ihr
   `MediaWishes.parse` als Spur auf?
9. **An das Gebiet `zuhause`:** Reicht euch `MediaOrder` so (Ziel in den Worten des Besitzers, Dienst, Suchtext oder
   öffentliche Adresse, Vermerk abspielen), oder braucht euer Transport ein weiteres Feld?

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-medien-20261218` (Basis `claude/continuum-apk-integration-20261218`, e4ce6e93),
Stand 91e07c85 (zwei Commits), Entwurf https://github.com/Ullmann27/device-ai/pull/902 (Draft). Raum-Dateien nicht
eingecheckt.

**Gebaut (in der App angeschlossen):**

- Spur `OwnerMediaLane` (MEDIA, `media/hub/OwnerMediaLane.kt`), eingetragen in `lanes/OwnerAreaRegistry.kt` mit einer
  Zeile. Erkenner = `MediaWishes.parse`, rein und abweisend.
  - Ein Lautstärke-Wunsch für ein anderes Gerät bleibt bei Zuhause.
  - Nacktes „Lauter“, „Pause“ und „Weiter“ nimmt die Spur nicht.
- Suchen und Abspielen in Spotify, YouTube, YouTube Music (neu: `MediaService.YOUTUBE_MUSIC`, Paket aus den
  Asset-Links von music.youtube.com) und Netflix über `MediaWishes.handovers` → `AndroidMediaDevice` (Intent,
  `resolveActivity`).
  - Die erste Übergabe, die eine App annimmt, wird mit „Soll ich …?“ angeboten und erst nach dem Ja gestartet
    (Antwortfenster 120 s, gleiche Sitzung).
  - Ohne die App des Dienstes geht es an den Browser, so gesagt.
  - Nimmt nichts an: ein ehrlicher Satz.
- Wiedergabe steuern:
  - Pause, Weiter, Nächster und Vorheriger Titel sowie Stopp als Medientaste
    (`AudioManager.dispatchMediaKeyEvent`). Die Spur meldet „gesendet“, weil sie ohne Benachrichtigungs-Zugriff
    nicht lesen kann, was die App daraus macht. Pause/Stopp ohne laufende Wiedergabe: „Am Handy spielt gerade
    nichts.“
  - Lauter/Leiser nur mit einem Wort für die Wiedergabe („Mach die Musik lauter“): eine Stufe
    `adjustStreamVolume(STREAM_MUSIC)`, danach angesagt.
  - Keine Berechtigung, keine Rückfrage.
- Ö3 live (`MediaWish.Radio`, `MediaHandover.radio`):
  - Die Spur öffnet die Ö3-App (`at.orf.android.oe3`, genannt in den Asset-Links von oe3.orf.at) auf ihrem
    Startbildschirm, ohne App ersatzweise https://oe3.orf.at/ im Browser (Player des Senders, laut
    orf.at/stories/3448556 vom 18.11.2026).
  - Den Livestream startet der Besitzer dort. Eine vom ORF veröffentlichte Stream-Adresse für fremde Abspieler
    wurde nicht gefunden, nur Adressen in Fremdverzeichnissen; deshalb gibt es keinen eigenen Abspieler und keine
    Aufnahme.
- Kino-Leinwand: Es gab keine YouTube-Wiedergabe in der App. Angeschlossen ist der vorhandene Weg
  `Command03HoloDeck.video` (Modus „cinema“) + `holo-deck.js reportScreen()` → `holo-screen` →
  `ContinuumCommand03OriginalStage.onHoloScreen` (bisher nirgends übergeben).
  - Neu ist nur der Player selbst: `AndroidCinemaSurface`, eine eigene WebView über der Bühne genau auf dem
    gemeldeten Platz. `CinemaPlayerPage` lädt sie mit `loadDataWithBaseURL("https://<App-ID>")`.
  - Die Seite hat genau ein iframe und die IFrame-API. Es gibt keine JavaScript-Schnittstelle; Ereignisse kommen
    über eine abgefangene Navigation `continuum-cinema://event/…`, nach Generation gefiltert.
  - Ablauf: Ein YouTube-Link führt zur Freigabe-Frage (`host.confirmWeb`, Read der Embed-Adresse), danach
    Leinwand.
  - Endet die Freigabe oder wird das Internet abgeschaltet, ist das Video zu. Geht die App in den Hintergrund,
    pausiert der Player; ist die Bühne weg, ist der Player weg.
  - Die YouTube-App wird angeboten bei Fehler 101/150/5, bei zu kleiner Leinwand, wenn nach 8 s kein Platz
    gemeldet ist, wenn das Holo-Deck zu ist, ohne Bühne oder bei Internet AUS.
  - „Schließ das Video“, „Pausiere das Video“ und „Spiel weiter“ wirken auf die Leinwand. Ein Ja zu einer
    anderen App schließt die Leinwand vorher.
- „Neuestes Video von Kanal X“: Die Spur sagt ehrlich, dass sie es nicht selbst nachsehen kann. robots.txt am
  18.12.2026 erneut gelesen: `Disallow: /feeds/videos.xml`, `Disallow: /results`; ein Data-API-Schlüssel ist nicht
  eingetragen. Sie bietet die Suche in der YouTube-App an. Es gibt keinen Feed-Abruf (Brett 013).
- Wunsch für Fernseher oder Radio im Haus: ein ehrlicher Satz, dass das Gebiet Zuhause das baut; nichts startet am
  Handy.
- Prüfung: Befund „Netflix-Lexikon fehlt“ bleibt offen (gemeinsame Datei des Gebiets `verstehen`, siehe 6 unten).
  MediaText-Grenze bleibt bewusst.

**Getestet:** `bauen.sh /home/user/wt/a-medien meine-tests.txt` mit 9 Testklassen (MediaReference, MediaHandover,
YouTubeChannelFeed, CinemaScreen, MediaWish, MediaOrder, OwnerMediaLane, CinemaPlayerPage, OwnerAreaLanes), nur JVM,
Attrappen für Host, Gerät und Leinwand. Letzter Lauf auf genau 91e07c85:
`ERGEBNIS tests=102 failures=0 errors=0 skipped=0` · `gradle rc=0`.

- Gegenbeispiele der Nachbargebiete sind ausdrücklich getestet: „Ruf Anna an“, „Schreib Anna auf WhatsApp …“,
  „Fass mir die Nachrichten zusammen“, „Wo ist Anna?“, Wetter, Kalender, Navigation, „Mach den Fernseher
  lauter“, „Schalte auf Kanal 4“, „Öffne Spotify“, Coding, Akte, Dokument, Figur, Auto, „Pause“, „Lauter“ und
  ein Link zum Verschicken.
- Bild: Bühne im Kino-Zustand mit Playwright/Chromium (`--no-sandbox`, `--enable-unsafe-swiftshader`) auf Fold
  834×1112 und Telefon 412×915 gerendert und selbst angesehen.
  - Die Leinwand meldet 808×564 bzw. 392×220 CSS-px, beides über 200×200.
  - Der Player deckt die Leinwand samt ihrer Zeile „YouTube-Video · …“ ab. Das ist gewollt: Über dem Player
    darf nichts liegen; Fehler sagt die Spur an.

**Nicht geprüft:**

- Nichts am Gerät:
  - keine echte Übergabe an Spotify, YouTube, YouTube Music, Netflix oder die Ö3-App;
  - der echte YouTube-Player in der WebView: Referer/153, Autoplay über die Hälfte, ob die Ereignis-Navigation
    bei jedem Ereignis ankommt, Vollbild;
  - Medientasten an echten Apps; Lautstärke-Stufen am Fold7.
- Kein Lint, kein APK-Bau.
- Kein gemeinsamer Lauf mit den Erkennern der anderen Gebiete; nur deren Sätze als Gegenbeispiele.
- Buehnen-Dateien nicht geändert (check-visual-source.mjs daher nicht nötig).

**Geteilte Dateien:**

- `AgentActivity.kt` (+15):
  - `onHoloScreen = { command03Cinema?.place(it) }` beim Bau der Bühne
  - `command03Cinema?.pause()` in `pauseCommand03Media`
  - `command03Cinema?.stageGone()` in `closeCommand03HtmlStage`
  - Feld und Fabrik `command03Cinema()`, die `command03Holo.video(…)` und `scheduleCommand03HtmlState()` nutzt
  - im `OwnerAreaAdapter` `cinema()` nur bei HTML-Bühne, vorhandener Bühne und offenem Holo-Deck
- `lanes/OwnerAreaHost.kt`: Standard-Methode `fun cinema(): CinemaSurface? = null`; Attrappen der anderen Gebiete
  brauchen keine Änderung.
- `lanes/OwnerAreaRegistry.kt`: eine Zeile.

Keine neue Berechtigung, keine Bibliothek, keine Kosten, keine ToolRegistry-Einträge.

**Offene Entscheidungen:**

1. YouTube-Schlüssel (Besitzer-Entscheidung 039: Eingabe in der App): Es gibt noch keine Eingabestelle. Ohne sie
   bleibt „neuestes Video“ eine Suche in der YouTube-App. `SecretStore` wäre der Ort.
2. App-ID als Referer an YouTube (Pflicht, sonst 153): Sie enthält einen Vornamen und geht beim Kino mit. Für
   Spotify schickt die Spur bewusst keine Kennung (`ownPackage` leer).
3. Rückfrage bei jeder Übergabe an eine andere App: bleibt so, bis der Besitzer eine Dauer-Freigabe je Dienst will.
4. Abweichung zu „Netz nur über webRead“: Ein Streaming-Player kann nicht durch ToolGate laufen. Der Player lädt
   nur nach `confirmWeb` und wird beendet, sobald die Freigabe nicht mehr gilt. Bitte bestätigen.
5. Medientasten wirken auf die App, die zuletzt Medien gespielt hat; ob sie läuft, lässt sich ohne
   Benachrichtigungs-Zugriff nicht lesen.
6. Netflix-Schreibweisen im Lexikon (`OwnerUnderstandingLexicon`, Gebiet `verstehen`).
7. Koordinator: Vorschlag ToolRegistry `media_handover` (CONFIRM) und `media_key` (READ_ONLY/lokal); die Spur läuft
   auch ohne.

### Gegenpruefung

Prüfer `pruefung-medien`, 18.12.2026. Stand vorher 91e07c85, nachher **0972770b** (gepusht auf denselben Zweig, kein
Force, PR #902; Commits 58d3e714, 922f690d, 5d975e26, 786f6786, 0972770b). Geändert: `media/hub/` (Spur, Leinwand,
Erkenner), deren Tests und in der Bühnendatei `holo-deck.js` nur `layout()`/`reportScreen()`. Keine weitere geteilte
Datei, keine ToolRegistry, keine Berechtigung, keine Bibliothek, keine Signatur.

**Angeschlossen – Kette selbst verfolgt:** Satz → `ownerAreaLanes.serve` (offene Frage der Spur) bzw.
`ownerAreaLanes.handle` (MEDIA nach Handy, Zuhause, Auto) → Zeile in `OwnerAreaRegistry` → `OwnerMediaLane` →
`AndroidMediaDevice` (`host.launch` → `startActivity`; `resolveActivity` dank `QUERY_ALL_PACKAGES`; `AudioManager` ohne
Berechtigung) bzw. Leinwand: `host.confirmWeb` (Rückruf auf dem UI-Thread) → `AndroidCinemaSurface.show` →
`Command03HoloDeck.video` → Bühne im Kino-Zustand → `holo-screen` → `onHoloScreen` → `place` → Player-WebView. Alles
auf dem UI-Thread; Zeitgeber über `host.afterMillis` (nach dem Schließen der Activity wirkungslos); im Hintergrund wird
nicht gesprochen. INTERNET und QUERY_ALL_PACKAGES stehen im Manifest; `<queries>` oder ein Laufzeitrecht braucht es nicht.

**Bericht des Erbauers – bestätigt:**

- `ERGEBNIS tests=102 failures=0 errors=0 skipped=0`, `gradle rc=0` auf 91e07c85 (eigener Lauf, dieselben 9 Klassen).
- Registry-Zeile; geteilte Dateien wie angegeben (AgentActivity +15, Vorgabe-Methode in OwnerAreaHost, 1 Zeile Registry).
- Übergabe an andere Apps erst nach „Ja“; Ö3 nur als App oder Website, kein eigener Abspieler, keine Aufnahme;
  „neuestes Video“ ehrlich, ohne Feed-Abruf.
- Erkenner: eigene Probe mit 133 Sätzen. Fragen („Was läuft gerade?“, „Hast du Spotify?“, „Wie laut ist die Musik?“,
  „Wer singt …?“) und nackte Befehle („Pause bitte“, „Mach weiter“, „Zurück“, „Nächste Seite“, „Lauter“) nimmt er
  nicht. Im Sammelstand zeigt der AreaRecognizerOverlapTest der Integration für Medien nur die bekannte
  Fernseher-Überschneidung.

**Widerlegt oder eingeschränkt:**

- „Endet die Freigabe oder wird das Internet abgeschaltet, ist das Video zu“ galt nur beim nächsten Ereignis des
  Players. Die Freigabe endet bei jeder Pause der App (`onPause` → `webToolGate.cancel()`), beim Chatwechsel, bei Stopp
  und bei Internet AUS; der Player lud weiter, bis er zufällig ein Ereignis schickte (Mangel 3).
- „Über dem Player liegt nichts / kein Player ohne seinen Schirm“: Beim Schließen des Raums kam die Meldung nie bei
  Android an (Mangel 1).
- „Ersetzt eine laufende Vorführung“ (KDoc von `CinemaSurface.show`): Ein zweites Video kam nie auf die Leinwand
  (Mangel 2).
- „Bühnendateien nicht geändert“ stimmte. Jetzt ist `holo-deck.js` geändert; deshalb liefen check-visual-source und
  holo-deck.checks.

**Mängel.** Die Mängel 3 bis 6 wurden zuerst mit neuen Tests am alten Stand rot belegt:
`ERGEBNIS tests=44 failures=5 errors=0 skipped=0`, `gradle rc=1`; nur OwnerMediaLaneTest und MediaWishTest liefen, rot
waren genau die neuen bzw. erweiterten Prüfungen. Mangel 1 und 2 wurden mit einem Playwright-Prüfaufbau vorher/nachher
belegt. Danach behoben:

1. **hoch – geschlossener Raum ließ den Player stehen** (58d3e714, `holo-deck.js`).
   - Ursache: `layout()` kehrte bei geschlossenem Raum vor `reportScreen()` zurück. Beim Verlassen des Raums, bei
     Escape, bei „Tippen“ und bei Android open=false bekam Android nie das leere `holo-screen`.
   - Folge: Die WebView mit dem YouTube-Player blieb über der normalen Bühne und spielte weiter. Auf dem Telefon lag
     sie genau über Gespräch/Einstellungen/Dateien, Chats & Projekte und Stimme/KI-Modell/Internet/Hologramm.
   - Jetzt meldet jeder frühe Ausgang den Schirm.
   - Prüfaufbau (Chromium, Fold 834×1112 und Telefon 412×915): vorher bei keinem Schließweg eine Meldung. Nachher `""`
     beim Schließen und beim Wiederöffnen wieder `13,66,808,564` bzw. `10,65,392,220`.
   - check-visual-source PASS, holo-deck.checks PASS (7 Themen, 2 Größen). Bilder angesehen: nur Logik, das Aussehen
     bleibt gleich. Wärme-Vertrag gehalten: keine Bewegung, kein Filter, kein eigener Takt.
2. **mittel – ein zweites Video kam nie auf die Leinwand** (922f690d, `AndroidCinemaSurface`).
   - Lief ein Video und kam ein zweiter Link, blieb die Bühne im Kino-Zustand am selben Platz und meldete darum keinen
     neuen Platz (im Prüfaufbau belegt). Der neue Player wurde nie angelegt; nach 8 s hieß es „Die Leinwand ist gerade
     nicht offen“.
   - Jetzt nimmt der neue Player den zuletzt gemeldeten Platz: nach dem Bühnenwechsel, nur für dieselbe Vorführung,
     und ohne Bühne gilt kein Platz.
   - Dazu gering: Kann Android keine WebView anlegen, gilt das als „keine Leinwand“ statt eines Absturzes.
   - Ohne Unit-Test: Android-Klassen, und Robolectric gehört nicht zum Standardlauf. Geprüft durch Lesen und den
     Prüfaufbau.
3. **mittel – Freigabe erst beim nächsten Player-Ereignis geprüft** (5d975e26).
   - Jetzt alle 2 s, solange das Video auf der Leinwand ist, und vor „Spiel weiter“. Endet sie, ist das Video zu: „Die
     Internetfreigabe gilt nicht mehr; ich habe das Video beendet.“
   - Folge: Geht die App in den Hintergrund, endet das Video, denn die App beendet dabei jede Freigabe. So stimmt die
     Zusage, dass die Netznutzung des Players mit der Freigabe endet.
   - Test `anEndedGrantEndsTheVideoWithoutWaitingForThePlayer`.
4. **mittel – „Spiel weiter“ mit verborgenem Player** (5d975e26).
   - Bei geschlossenem Raum oder App nicht vorn startete `play()` den Player trotzdem. Das ist Ton ohne Bild, und
     YouTubes Regeln verbieten Wiedergabe im Hintergrund. Die Spur sagte dazu „läuft weiter“.
   - Jetzt `CinemaSurface.play(): Boolean`, das nur mit sichtbarem Player startet. Die Spur antwortet ehrlich: „Die
     Leinwand ist gerade nicht offen; das Video bleibt angehalten.“ Vor dem Platz: „Das Video kommt gleich auf die
     Leinwand.“
   - Test `playingOnNeedsAVisiblePlayerAndAGrantThatStillHolds`.
5. **mittel – offene Frage nicht an den Zug gebunden** (786f6786).
   - „Soll ich „Queen“ in Spotify abspielen?“ galt 120 s lang, egal welche Züge dazwischen lagen. Ein späteres „Ja“ zu
     einer Rückfrage des Modells hätte Spotify gestartet.
   - Jetzt gilt wie bei Handy und Zuhause nur der unmittelbar nächste Zug im selben Chat (`host.ownerTurn`).
   - Test `aYesInALaterTurnBelongsToSomethingElse`.
6. **gering – „Spiel das Lied nochmal“ wurde ein Titel „nochmal“** (0972770b).
   - Gleiches galt für „noch einmal“ und „von vorne“. Ein Titel, der nur aus einem Wiederholungswort besteht, ist jetzt
     kein Wunsch; „Spiel das Lied Wieder da“ bleibt ein Titel.

**Nachher:** eigener Lauf auf 0972770b über `bauen.sh` mit 11 Klassen (die 9 des Erbauers sowie Command03HoloDeckTest
und Command03HoloTopicsTest): `ERGEBNIS tests=145 failures=0 errors=0 skipped=0` · `gradle rc=0`. Die 9 Medien- und
Weichen-Klassen allein haben 105 Tests.

- `git merge-tree` mit der Integration 134a47a5: konfliktfrei.
- Mit navigation-bild (f3598000, ändert ebenfalls `holo-deck.js`) mischt sich `holo-deck.js` ohne Konflikt. Der
  Konflikt in `AgentActivity.kt` zwischen beiden Zweigen bestand schon vor der Gegenprüfung (auch mit 91e07c85).

**Offen, nicht behoben:**

- gering: „Kannst du Videos auf YouTube abspielen?“ (eine Fähigkeitsfrage) wird zum Angebot „Soll ich „Videos“ …?“.
  Harmlos, weil erst nach einem Ja etwas startet.
- gering: „Spiel Musik im Auto“, „Mach das Video aus“, „Halt die Musik an“ und „Schalte die Musik aus“ nimmt keine Spur;
  sie gehen ans Modell.
- gering: „Nächstes Lied“ bei laufendem Kino geht als Medientaste an die zuletzt spielende App, nicht an das Video.
- gering: Ein späteres Angebot der Spur (nach 8 s oder einem Player-Fehler) kann neben der offenen Frage einer früheren
  Spur stehen; ein „Ja“ geht dann an die erste in der Reihenfolge.
- Koordinator: Ob native Arbeitsfenster der App über der Bühne (Einstellungen u. a.) den Player verdecken, während der
  Ton weiterläuft, ist nicht geprüft (nur am Gerät sichtbar).
- Besitzer: Offene Entscheidungen 2 (App-ID als Referer) und 4 (Player-Netz nicht durch ToolGate) bleiben.

**Nicht geprüft:** Gerät (echter Player und sein Freigabe-Takt am Fold, Vorder- und Hintergrundwechsel, Medientasten,
Lautstärke), Lint, APK.
