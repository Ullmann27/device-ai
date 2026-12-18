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

Gelesen am Integrationsstand (`integrate/continuum-command03-android-20261115`, Commit `bb3870a1`); alle Zeilen
beziehen sich darauf. Pfade ohne Vorsatz liegen unter `app/src/main/java/at/heinz/deviceai/`.

- **Es gibt noch nichts zum Thema.** Kein Paket `smarthome/` (weder Quellen noch Tests), nirgends SSDP, mDNS, UPnP,
  `NsdManager`, `MulticastLock`, Home Assistant oder eine Fernseher-Schnittstelle. Einziges Netz-Werkzeug ist
  `get_network_summary` (`ToolRegistry.kt:125`, ausgeführt in `DeviceToolExecutor.kt:149`, Daten aus
  `DeviceNetworkProbe.kt:1–48`): eine reine Übersicht aus dem `ConnectivityManager`, bewusst ohne Geräte-Suche.
- **Schalten mit Bestätigung** gibt es als fertigen Weg: `ToolGate` (`AgentToolLayer.kt:143–507`; Prüfung vor der
  Ausführung Zeile 171, Ausführung 198–491), `ToolProposal` (14–51: höchstens 16 Argumente, Werte nur Text, ganze
  Zahl, Wahrheitswert oder Textliste), `ToolPolicy` (127–137), `ToolRunner` (139–141). Die Stufen stehen in
  `CommandInterpreter.kt:6` (`READ_ONLY`, `CONFIRM`, `DESTRUCTIVE`); `CONFIRM` verlangt die Bestätigung des
  Besitzers. In der App entsteht die Schranke in `AgentActivity.kt:14651` (`createToolGate`).
- **Werkzeug-Verzeichnis:** `ToolRegistry.kt` – `ToolSpec` (3–15), Argument-Typen nach Namen (`forArgument`,
  69–87; unbekannte Namen sind Text bis 1 000 Zeichen), Liste der Werkzeuge (92–137), Prüfung (159ff). Jedes
  Werkzeug muss außerdem in `devicetools/DeviceToolPolicy.kt` eingeordnet sein (Mengen 55–71, `classified` 95–96).
  Beides ist durch `app/src/test/java/at/heinz/deviceai/devicetools/DeviceToolGateTest.kt:49–50` festgenagelt
  (alle eingeordnet, genau 43 Werkzeuge).
- **Feste Spuren vor dem Modell:** `AgentActivity.kt:8310–8332` (Benachrichtigung vorlesen, Routinen über
  `OwnerRoutineCommands.parse`, System-Werkzeuge). Muster für eine abweisende Spur: `cognitive/OwnerNewsCommand.kt`;
  Muster für Gastgeber und Speicher: `briefing/ContinuumBriefingHost.kt`. In
  `cognitive/OwnerUnderstandingLexicon.kt` kommen „lauter/leiser“ schon vor – deshalb meldet mein Erkenner zu
  solchen Sätzen nur eine Stärke und entscheidet nichts.
- **Geheimnisse:** `SecureTokenStore.kt` (AES-GCM mit Schlüssel im Android-Keystore) – Vorbild für den
  Kopplungs-Schlüssel des Fernsehers und einen Home-Assistant-Schlüssel.
- **Bedienhilfe:** Dienst `ContinuumScreenObservationService` (`ContinuumScreenObservationService.kt:14`,
  `AndroidManifest.xml:54–58`), Einstellung `res/xml/continuum_screen_observation.xml` (Fensterinhalt lesen,
  Bildschirmfoto; **kein** `canPerformGestures`), dazu `AndroidLiveComputer.click` (`AndroidLiveComputer.kt:204`)
  und die Werkzeuge `launch_app`/`read_app_screen` (`DeviceToolExecutor.kt:130`). Das ist die Grundlage für den
  Rückweg über die Fernbedien-App des Herstellers (Nachtrag, Punkt 3) – Gebiet `handy`.
- **Manifest:** Berechtigungen `AndroidManifest.xml:5–40` (u. a. `INTERNET` 5, `ACCESS_NETWORK_STATE` 14); keine
  Multicast-Berechtigung. `android:usesCleartextTraffic="false"` (Zeile 47), keine Netz-Sicherheits-Einstellung
  (`res/xml/` enthält nur `continuum_screen_observation.xml` und `continuum_training_widget_info.xml`). Die genaue
  Menge der Berechtigungen ist in `app/src/test/java/at/heinz/deviceai/notifications/NormalInstallManifestTest.kt:44–53`
  festgenagelt.
- **Bau:** `app/build.gradle.kts` – `compileSdk 36` (183), `minSdk 26` (188), `targetSdk 36` (189); OkHttp 4.12.0
  ist schon da (315, kann WebSocket); `org.json` für Tests (324), JUnit 4.13.2 (323).
- **Bühne:** Die Anzeige-Sprache `[[D1..D4 liste | Titel | Punkt; Punkt]]` steht nur im Verzeichnis des
  Koordinators (`ui/Command03HoloDeck.kt`, Zweig der Bühne); ich liefere dafür nur Text.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Abrufe am 18.12.2026. „Unsicher“ heißt: nicht aus Hersteller-Dokumentation belegt oder von mir nicht im
Wortlaut geprüft.

### Android: lokales Netz, Multicast, Klartext

- Ab Android 17 (API 37) ist der Zugriff aufs lokale Netz für Apps mit targetSdk 37 geschützt; neue Berechtigung
  `ACCESS_LOCAL_NETWORK` (gefährlich, Gruppe „Geräte in der Nähe“). Wörtlich: „If your app targets SDK 36 or
  lower, local network access is implicitly granted using the INTERNET permission. For these lower target SDKs,
  don't add ACCESS_LOCAL_NETWORK to your manifest or request it at runtime.“ Betroffen sind alle Verbindungen im
  LAN (TCP, UDP, mDNS, SSDP). Für „home automation or IoT“ nennt Google die Laufzeit-Berechtigung als Weg.
  https://developer.android.com/privacy-and-security/local-network-permission
  → Die App hat targetSdk 36: heute **nicht** eintragen; Pflicht beim Wechsel auf targetSdk 37.
- `CHANGE_WIFI_MULTICAST_STATE`: „Allows applications to enter Wi-Fi Multicast mode. Protection level: normal“.
  https://developer.android.com/reference/android/Manifest.permission
- `WifiManager.MulticastLock`: ohne sie filtert das WLAN Pakete an Multicast-Adressen; „Processing these extra
  packets can cause a noticeable battery drain and should be disabled when not needed.“
  https://developer.android.com/reference/android/net/wifi/WifiManager.MulticastLock
  → Sperre nur für die Dauer einer Suche (wenige Sekunden) halten, nie dauerhaft (Wärme-Vertrag).
- Klartext: seit API 28 ist Klartext-Verkehr abgeschaltet, Freigabe je Adresse über die
  Netz-Sicherheits-Einstellung; rohe Sockets sind davon nicht erfasst („no expectation that the Socket API will
  honor this flag“), OkHttp hält sich daran. https://developer.android.com/privacy-and-security/security-config ,
  https://developer.android.com/reference/android/security/NetworkSecurityPolicy
  → Mit `usesCleartextTraffic="false"` gehen `http://` und `ws://` über OkHttp nicht. LG geht über `wss://`,
  Sony über einen rohen TCP-Socket; Home Assistant, DIAL, UPnP-Steuerung und Radios sprechen meist Klartext-HTTP.

### Geräte finden

- SSDP: Suchnachricht `M-SEARCH * HTTP/1.1` an 239.255.255.250:1900 mit `MAN: "ssdp:discover"`, `MX` (mindestens
  1, sollte unter 5 liegen) und `ST`; Feldnamen ohne Groß-/Kleinschreibung; Antwort per Unicast-UDP mit
  `LOCATION`, die eine an dieser Schnittstelle erreichbare Adresse nennen muss; TTL sollte 2 sein; Suche mehrfach
  senden. UPnP Device Architecture 2.0 (17.04.2020), Abschnitte 1.3.2/1.3.3:
  https://openconnectivity.org/upnp-specs/UPnP-arch-DeviceArchitecture-v2.0-20200417.pdf
- mDNS: 224.0.0.251, UDP 5353, Antworten bis 9 000 Byte, TTL 0 heißt „Dienst weg“, Antworten mit Opcode/Rcode
  ungleich 0 ignorieren – RFC 6762 https://www.rfc-editor.org/rfc/rfc6762.txt ; Dienste als
  `<Instanz>.<Dienst>.<Domäne>` über PTR/SRV/TXT – RFC 6763 https://www.rfc-editor.org/rfc/rfc6763.txt ;
  Namens-Kompression über Zeiger – RFC 1035 §4.1.4 https://www.rfc-editor.org/rfc/rfc1035.txt

### Fernseher

- **LG webOS (SSAP über WebSocket).** Quelle ist das Connect SDK von LG Electronics (Apache-2.0), Zweig `master`
  (die Commit-Kennung konnte ich nicht abrufen):
  https://raw.githubusercontent.com/ConnectSDK/Connect-SDK-Android-Core/master/src/com/connectsdk/service/WebOSTVService.java ,
  `…/service/webos/WebOSTVServiceSocketClient.java`, `…/service/webos/WebOSTVDeviceService.java`,
  `…/service/webos/WebOSTVKeyboardInput.java`, `…/service/webos/WebOSTVMouseSocketConnection.java`.
  Danach: Ankündigung per SSDP als `urn:lge-com:service:webos-second-screen:1`; Verbindung `wss://<ip>:3001`;
  Anmeldung mit `{"type":"register", …, "payload":{"client-key"?, "manifest":{…"permissions":[…]}}}`, beim ersten
  Mal bestätigt der Besitzer am Fernseher, die Antwort `registered` bringt den `client-key` für später.
  Aufrufe als `{"type":"request","id":…,"uri":"ssap://…","payload":…}`:
  aus `ssap://system/turnOff`; Sender `ssap://tv/getChannelList`, `openChannel` (`channelId`), `channelUp`,
  `channelDown`, `getCurrentChannel`; Ton `ssap://audio/setVolume`, `volumeUp`, `volumeDown`, `setMute`,
  `getVolume`; Quelle `ssap://tv/getExternalInputList`, `switchInput` (`inputId`).
  **Für den Nachtrag:** installierte Apps `ssap://com.webos.applicationManager/listApps` (Antwort `apps[{id,
  title}]`) und `listLaunchPoints`; App starten `ssap://system.launcher/launch` mit `id` und wahlweise
  `contentId`/`params` (das SDK startet Netflix mit der Kennung `netflix` und einem `contentId`, YouTube mit
  `youtube.leanback.v4`); laufende App `ssap://com.webos.applicationManager/getForegroundAppInfo`; Text
  `ssap://com.webos.service.ime/insertText` (`text`, `replace`), `deleteCharacters` (`count`), `sendEnterKey`;
  Tasten über einen zweiten Socket aus `ssap://com.webos.service.networkinput/getPointerInputSocket`
  (`type:button\nname:HOME|BACK|UP|DOWN|LEFT|RIGHT|ENTER\n\n`); Wiedergabe `ssap://media.controls/play`, `pause`,
  `stop`, `rewind`, `fastForward`.
  Einschalten: im SDK ist `powerOn` „not supported“ – geht nur über Wake-on-LAN (MAC-Adresse nötig, am Fernseher
  einzuschalten). *Unsicher:* Welche Netflix-Kennung ein heutiger Fernseher als `contentId` annimmt (das SDK baut
  eine alte Katalog-Adresse); Verhalten bei abgelehnter Kopplung; das Zertifikat des Fernsehers ist selbst
  ausgestellt (Vertrauen beim ersten Koppeln festhalten).
- **Sony BRAVIA (Simple IP Control).** Hersteller-Seite:
  https://pro-bravia.sony.net/remote-display-control/simple-ip-control/ – TCP-Port 20060, feste 24 Byte: `*S`, Art
  (`C` Befehl, `E` Abfrage, `A` Antwort, `N` Meldung), vier Zeichen Befehl, 16 Zeichen Wert, Zeilenende. `POWR`
  0/1, `VOLU` (Beispiel `0000000000000029`), `AMUT`, `INPT` (HDMI = Art 1), `IRCC` mit Tastentabelle (Num1 18 …
  Num0 27, Lautstärke 30/31, Sender 33/34); Antwort lauter `0` = gut, `F` = Fehler, `N` = nicht vorhanden. Am
  Gerät einzuschalten unter „IP control → Simple IP control“. *Unsicher:* Die Seite gilt für BRAVIA Professional
  Displays; ob ein Heim-Gerät das anbietet und ob Zifferntasten allein den Sender wechseln, ist nicht belegt.
  Für Apps und Text nennt Sony die REST-Schnittstelle (`POST /sony/…` mit Kopf `X-Auth-PSK`):
  https://pro-bravia.sony.net/remote-display-control/rest-api/guide/ – nicht gebaut, Einzelheiten (App-Liste,
  Texteingabe) von mir noch nicht im Wortlaut gelesen (*unsicher*).
- **Samsung (Tizen).** Keine Hersteller-Dokumentation der Fernbedien-Schnittstelle gefunden (*unsicher, ob es eine
  gibt*). Einzige gut belegte offene Umsetzung: `xchwarze/samsung-tv-ws-api` (LGPL-3.0),
  https://raw.githubusercontent.com/xchwarze/samsung-tv-ws-api/master/samsungtvws/remote.py , `connection.py`,
  `rest.py`: WebSocket auf Port 8001 bzw. 8002 (TLS), Pfad `/api/v2/channels/samsung.remote.control?name=<base64>`
  (bei TLS mit `token`); Tasten über `ms.remote.control` mit `Cmd: Click`; Text über `SendInputString` (base64);
  App-Liste `ed.installedApp.get`, App-Start `ed.apps.launch` (`NATIVE_LAUNCH` oder `DEEP_LINK`); daneben REST
  `…/api/v2/applications/<id>` (GET Zustand, POST starten, DELETE beenden). Die Beschreibung dort: der Besitzer
  muss am Fernseher zustimmen; „Samsung Smart TVs do not allow WebSocket connections across different subnets or VLANs.“.
  → Nur die Protokoll-Tatsachen würden verwendet, kein Code übernommen; trotzdem vor dem Bau als Entscheidung
  gemeldet (Lizenz der Quelle LGPL-3.0).
- **Android TV / Google TV.** Google dokumentiert das Fernbedien-Protokoll (Version 2) nicht öffentlich
  (*unsicher*). Offiziell liegt nur das Kopplungs-Protokoll als Quelltext vor (Apache-2.0-Kennzeichnung im Baum):
  https://android.googlesource.com/platform/external/google-tv-pairing-protocol/+/refs/heads/master . Gut belegte
  offene Umsetzung: `tronikos/androidtvremote2` (Apache-2.0),
  https://raw.githubusercontent.com/tronikos/androidtvremote2/main/README.md , `src/androidtvremote2/androidtv_remote.py`,
  `pairing.py`, `remotemessage.proto`: „the same protocol the Google TV mobile app is using“, braucht weder ADB
  noch Entwickler-Einstellungen, nur den vorinstallierten „Android TV Remote Service“; TLS mit eigenem
  Zertifikat, Kopplung auf Port 6467 mit sechsstelligem Hex-Code vom Bildschirm, Befehle auf Port 6466;
  Tasten (`RemoteKeyCode`), Text ins gerade aktive Feld, App-Start über Verweis oder Paketname
  (`market://launch?id=`), dazu Zustand: an/aus, laufende App, Lautstärke. Grenzen laut Home Assistant
  (https://www.home-assistant.io/integrations/androidtv_remote/): keine Angaben zum laufenden Inhalt, App-Start
  über die Paket-Kennung geht bei vielen Apps derzeit nicht, „Commands don't work on Netflix“, nicht für Fire TV.
  Eine Liste der installierten Apps liefert das Protokoll nach diesen Quellen **nicht**.
- **Roku (ECP).** Hersteller-Seite:
  https://developer.roku.com/docs/developer-program/dev-tools/external-control-api.md – HTTP auf Port 8060,
  Suche per SSDP `roku:ecp`, `keypress/<Taste>`, Text über `keypress/Lit_<Zeichen>`, `launch/<Kennung>?contentId=…`,
  `query/media-player`, `query/device-info`. Aber wörtlich: „ECP commands may not be sent from 3rd-party
  platforms (for example, mobile applications).“ und „As of Roku OS 12.0, the "search" command is no longer
  available.“ → Roku ist für diese App **vom Hersteller untersagt**; ich erkenne solche Geräte nur und baue
  keinen Adapter. (Wiedergabe der Seite durch das Abruf-Werkzeug; die Sätze standen dort in Anführungszeichen.)
- **Fire TV.** Amazon dokumentiert für fremde Apps im Netz nur DIAL: „Amazon Fire TV devices support the DIAL
  (Discovery-and-Launch) protocol through the Whisperplay service“ – starten und beenden von Apps, die sich dafür
  eingetragen haben, mit optionalem Wert (`com.amazon.extra.DIAL_PARAM`).
  https://developer.amazon.com/docs/fire-tv/dial-integration.html . ADB übers Netz (Port 5555, Bestätigung am
  Gerät) ist als Werkzeug für Entwickler beschrieben, nicht als Fernbedienung:
  https://developer.amazon.com/docs/fire-tv/connecting-adb-to-device.html → Tasten, Text und App-Liste hat Fire TV
  im Netz nicht dokumentiert; dafür bleibt nur der Rückweg (Punkt 3) oder ADB als ausdrückliche Entscheidung.
- **DIAL (App-Start).** Die Spezifikation selbst (dial-multiscreen.org) verlangt inzwischen eine Google-Anmeldung
  und war nicht abrufbar. Belegt über die Referenz-Umsetzung von Netflix (BSD-artige Lizenz):
  https://raw.githubusercontent.com/Netflix/dial-reference/master/server/dial_server.c und das Connect SDK
  (`…/service/DIALService.java`, Apache-2.0): Suche per SSDP `urn:dial-multiscreen-org:service:dial:1`; die
  Geräte-Beschreibung liefert den Kopf `Application-URL`; `GET <Application-URL>/<AppName>` nennt den Zustand
  (`running`/`stopped`), `POST` startet (Antwort `201 Created`, Wert im Rumpf), `DELETE` beendet. App-Namen sind
  fest vergeben („YouTube“, „Netflix“); eine Liste der installierten Apps gibt es nicht. Klartext-HTTP.

### Aufwecken, Zentrale

- Wake-on-LAN: sechs Byte `FF`, danach sechzehnmal die Hardware-Adresse – AMD „Magic Packet Technology“
  (Veröffentlichung 20213): https://www.amd.com/content/dam/amd/en/documents/archived-tech-docs/white-papers/20213.pdf .
  Port 9 ist nur Brauch, steht nicht im Papier.
- Home Assistant (Kern unter Apache-2.0): REST unter `/api/` (üblich Port 8123) mit `Authorization: Bearer <Token>`
  (langlebiger Schlüssel aus dem Profil), `GET /api/states`, `POST /api/services/<domain>/<service>` –
  https://developers.home-assistant.io/docs/api/rest/ ; Ankündigung per mDNS als `_home-assistant._tcp.local.` –
  https://raw.githubusercontent.com/home-assistant/core/dev/homeassistant/components/zeroconf/const.py

### Radio und Lautsprecher (Nachtrag, Punkt 4)

- **UPnP/DLNA.** AVTransport:1 (`SetAVTransportURI`, `Play`, `Pause`, `Stop`, `Next`, `Previous`, `GetTransportInfo`):
  https://upnp.org/specs/av/UPnP-av-AVTransport-v1-Service.pdf ; RenderingControl:1 (`SetVolume`, `SetMute` mit Kanal
  `Master`): https://upnp.org/specs/av/UPnP-av-RenderingControl-v1-Service.pdf . Damit lässt sich ein Strom abspielen
  und die Lautstärke stellen; **Sender-Favoriten des Geräts** kennt der Standard nicht. Klartext-HTTP (SOAP).
- **HEOS (Denon/Marantz).** Hersteller-Dokument „HEOS CLI Protocol Specification“ 1.17:
  https://rn.dmglobal.com/usmodel/HEOS_CLI_ProtocolSpecification-Version-1.17.pdf – Suche per SSDP
  `urn:schemas-denon-com:device:ACT-Denon:1`, Verbindung per TCP auf Port 1255, Befehle wie
  `heos://player/get_players`, `set_volume?pid=…&level=…`, `set_mute`, `set_play_state`, `heos://browse/play_preset?pid=…&preset=…`,
  `play_input`, `play_stream`. Roher Socket, vom Klartext-Verbot nicht erfasst.
- **Frontier-Silicon-Radios (FSAPI).** Keine Hersteller-Dokumentation gefunden (*unsicher*). Offene Umsetzung
  `zhelev/python-afsapi` (Apache-2.0): https://raw.githubusercontent.com/zhelev/python-afsapi/master/afsapi/api.py –
  Einstieg `http://<ip>:80/device` nennt den Endpunkt, Sitzung über `CREATE_SESSION` mit PIN (Beispiel 1234),
  Knoten `netRemote.sys.power`, `netRemote.sys.audio.volume`, `…audio.mute`, `netRemote.sys.mode`,
  `netRemote.nav.presets` (Liste über `LIST_GET_NEXT`), `netRemote.nav.action.selectPreset`. Klartext-HTTP.
- **Yamaha MusicCast.** Von Yamaha gibt es ein Dokument „Yamaha Extended Control API Specification“; ich habe es
  nicht von einer Yamaha-Adresse abrufen können (*unsicher*). Aus der offenen Umsetzung `vigonotion/aiomusiccast`
  (Lizenz nicht geprüft): Adressen der Form `http://<ip>/YamahaExtendedControl/v1/system/getDeviceInfo`,
  `…/system/getFeatures`. Klartext-HTTP.
- **Sonos.** Dokumentiert ist nur die Steuerung über die Cloud: Anfragen an `api.ws.sonos.com/control/api` mit
  `Authorization: Bearer <Access-Token>`, Freigabe durch den Besitzer im Sonos-Konto –
  https://docs.sonos.com/docs/control-sonos-players , https://docs.sonos.com/docs/discover . Lokale Steuerung nennt
  die Dokumentation nicht. Die offene Umsetzung SoCo (MIT) findet Geräte per SSDP
  `urn:schemas-upnp-org:device:ZonePlayer:1` auf Port 1400:
  https://raw.githubusercontent.com/SoCo/SoCo/master/soco/discovery.py (*lokaler Weg vom Hersteller nicht zugesagt*).
- **Google Cast.** Dokumentierter Weg ist das Cast SDK: „The Google Cast SDK for Android is part of the Google Play
  services SDK“, Abhängigkeit `com.google.android.gms:play-services-cast-framework` –
  https://developers.google.com/cast/docs/android_sender . Das wäre eine neue, nicht quelloffene Bibliothek und
  setzt Google Play-Dienste auf dem Handy voraus. Das Protokoll darunter ist nicht dokumentiert; es gibt eine
  offene Umsetzung (pychromecast, MIT) – *unsicher, nicht geprüft*.

### Bedienhilfe als Rückweg (Nachtrag, Punkt 3)

- Android: „Accessibility services should only be used to assist users with disabilities in using Android devices
  and apps.“; der Dienst läuft nur, wenn der Nutzer ihn selbst in den Einstellungen einschaltet; er muss
  `BIND_ACCESSIBILITY_SERVICE` verlangen. https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- Google Play: über die Bedienhilfe verboten ist, „to autonomously initiate, plan, and execute actions“; erlaubt
  bleibt „deterministic, rule-based automation, where behavior follows a static, human-defined script“ mit engem,
  klar verständlichem Zweck, samt eigener, gut sichtbarer Einwilligung in der App.
  https://support.google.com/googleplay/android-developer/answer/10964491
  → Für die selbst signierte Vollversion des Besitzers gilt die Play-Richtlinie nicht; für eine Kundenversion im
  Play Store käme der Rückweg höchstens als fest vorgegebene Schrittfolge in Frage.

## Entwurf

**Grundsatz.** Alles, was aus dem Netz kommt, ist nicht vertrauenswürdig: begrenzt, geprüft, nie als Anweisung
gelesen. Gesucht und gesprochen wird nur mit Adressen im eigenen Netz (private IPv4). Es wird nichts geraten –
weder ein Gerät noch ein Sender noch eine App.

**Schichten (alle im Paket `smarthome`, bestehende Bausteine werden benutzt, kein zweiter Planer):**

1. *Suche* – zwei kurze Suchläufe auf Wunsch („such meine Geräte“) oder vor dem ersten Befehl: SSDP und mDNS,
   je wenige Sekunden mit `MulticastLock`, danach Sperre frei. Kein Dauer-Lauschen (Wärme). Ergebnis geht durch
   `SsdpMessages`/`MdnsMessages` in den `HomeDeviceCatalog`. Findet die Suche nichts (manche Router trennen
   WLAN-Geräte), nennt der Besitzer die Adresse („mein Fernseher hat die Adresse …“) – `byOwner`.
2. *Geräte* – `HomeDevice` mit Art und Adapter. Ein Gerät ohne bekannten Adapter wird gezeigt, nicht bedient.
   Gemerkt werden gekoppelte Geräte in einem eigenen kleinen Speicher (Name, Adresse, Adapter, MAC-Adresse fürs
   Aufwecken); Schlüssel aus der Kopplung liegen verschlüsselt nach dem Muster von `SecureTokenStore`.
3. *Befehl* – `HomeCommandParser` als feste, abweisende Spur vor dem Modell: Er liefert Befehl und Stärke.
   `NAMED` (Fernseher oder Sender genannt) gilt immer; `SWITCH` („schalte auf 4“) nur, wenn ein Fernseher
   gekoppelt ist; `FOLLOW_UP` („auf 5“, „lauter“) nur kurz nach einem Fernseher-Befehl. Ein Sendername gilt erst
   als Fernseher-Befehl, wenn `TvChannels.byName` ihn in der Senderliste des Geräts findet. Kommt die Absicht
   stattdessen vom Gebiet `verstehen`, bleibt meine Seite gleich: Befehl hinein, Nachricht heraus (Frage 008a).
4. *Adapter* – je Schnittstelle eine reine Übersetzung Befehl → Nachricht und Antwort → Ergebnis (heute LG webOS
   und Sony Simple IP), getrennt vom Transport.
5. *Transport* (Welle 2) – LG: OkHttp-WebSocket auf `wss://<ip>:3001`; das selbst ausgestellte Zertifikat des
   Fernsehers wird beim ersten Koppeln festgehalten und danach verlangt, kein „allem vertrauen“. Sony: roher
   TCP-Socket auf 20060. Wake-on-LAN: ein UDP-Paket ans Netz. Zeitgrenzen, eine Verbindung je Befehl oder kurz
   gehalten, kein Hintergrund-Dienst.
6. *Schranke* – jedes Schalten ist ein Werkzeug der Stufe `CONFIRM` über `ToolGate`, mit Beleg im Journal; Suchen
   und Listen-Lesen sind `READ_ONLY`. Ob der Fernseher nach der einmaligen Kopplung **ohne** Nachfrage schalten
   darf, ist eine Entscheidung des Besitzers je Gerät (er hat es im Nachtrag so gewünscht; die Umsetzung braucht
   eine Freigabe-Regel in `ToolPolicy`, die der Koordinator setzt).
7. *Anzeige* – nur Text in der Sprache der Bühne (`HomeDeviceCatalog.stageDirective` liefert
   `[[D4 liste | Geräte im WLAN | …]]`); eine Senderliste oder App-Liste käme genauso.

**Kopplung als geführter Schritt (Nachtrag, Punkt 5).** Einmal je Gerät: „Ich habe einen LG-Fernseher gefunden.
Bitte bestätige jetzt am Fernseher.“ → Anmeldung senden → auf `registered` warten → Schlüssel verschlüsselt
ablegen → Senderliste und Eingänge einmal lesen. Bei Android TV: sechsstelligen Code vom Bildschirm ansagen oder
eintippen lassen. Bei Sony: Einstellung am Gerät erklären. Scheitert die Kopplung, wird das gesagt, nichts wird
stillschweigend wiederholt.

**Über Ein/Aus/Sender hinaus (Nachtrag, Punkte 1 und 2) – Welle 2, noch nicht gebaut.** Das Befehlsmodell wächst
um: App-Liste lesen, App starten (mit Inhalt), Text eingeben, Taste senden, Wiedergabe, Zustand lesen. Je
Plattform nach der Recherche:

| Plattform | Apps lesen | App starten | Inhalt direkt | Text | Tasten | Quelle |
|---|---|---|---|---|---|---|
| LG webOS | ja (`listApps`) | ja (`launch`) | ja (`contentId`), je App unsicher | ja (`insertText`) | ja | Connect SDK (LG), Apache-2.0 |
| Android TV / Google TV | nein | ja (Verweis/Paket), mit Lücken | ja (Verweis der App) | ja (aktives Feld) | ja | offene Umsetzung, Apache-2.0; Google dokumentiert es nicht |
| Samsung Tizen | ja (`ed.installedApp.get`) | ja | ja (`DEEP_LINK`) | ja | ja | nur offene Umsetzung (LGPL-3.0) |
| Sony BRAVIA | über REST (unsicher) | über REST (unsicher) | unsicher | unsicher | ja (IRCC) | Hersteller-Seiten |
| Fire TV | nein | nur DIAL-Apps | Wert an die App | nein | nein | Amazon (DIAL) |
| Roku | – | – | – | – | – | vom Hersteller für fremde Apps untersagt |

„Titel suchen und abspielen“ ist ein Ablauf mit zwei Wegen. *Bevorzugt:* Die Plattform nimmt einen Verweis auf den
Inhalt an (LG `contentId`, Android TV Verweis der App, Samsung `DEEP_LINK`, DIAL-Wert) – dann liefert `medien`
Dienst und Kennung, `zuhause` startet die App damit. *Sonst:* App starten → Suche öffnen (Tasten) → Text senden →
Treffer wählen → abspielen. Dieser zweite Weg tastet blind: Der Fernseher meldet über diese Schnittstellen nicht,
was auf dem Bildschirm steht. Er wird deshalb als feste, je App hinterlegte Schrittfolge gebaut, mit Pausen, und
sagt am Ende ehrlich „eingegeben, bitte prüfen“, statt Erfolg zu behaupten. Ob Netflix auf einem bestimmten Gerät
über einen Verweis direkt abspielt, lässt sich nur am Gerät klären. Die Übergabeform kommt von `medien`
(`MediaLaunch`: Dienst + Kennung oder Dienst + Suchtext, Ziel = Gerät im Netz; Brett 010/012).

**Rückweg ohne offene Schnittstelle (Punkt 3).** Hat ein Gerät nichts Dokumentiertes im Netz (Fire TV für Tasten
und Text, manche Radios), bedient die App die Fernbedien-App des Herstellers auf dem Handy über die Bedienhilfe.
Das gehört zu `handy`; aus `smarthome` käme nur die Beschreibung des Ablaufs als Daten. Nur Vollversion. Offen bis
zur Antwort auf Brett 014.

**Radio und Lautsprecher (Punkt 4).** Dieselben Schichten: finden (SSDP/mDNS), einordnen, Adapter. Reihenfolge
nach Güte der Quelle: HEOS (Hersteller-Dokument, roher Socket), UPnP-Wiedergabe (Standard; Lautstärke und Strom
abspielen, aber keine Geräte-Favoriten), Frontier-Silicon (nur offene Umsetzung, PIN), MusicCast (Hersteller-Dokument
noch zu beschaffen). Sonos nur über die Cloud dokumentiert (Konto des Besitzers), Cast nur über die
Google-Bibliothek – beides Entscheidungen. Der Sender-Abgleich (`TvChannels`) passt unverändert auf
Radio-Favoriten.

**Vollversion und Kundenversion.** Kundenversion: Suche, Kopplung und die Adapter mit dokumentierter lokaler
Schnittstelle, alles mit Bestätigung. Nur Vollversion des Besitzers: Schalten ohne Nachfrage je Gerät, Brücke zu
Home Assistant mit seinem Schlüssel, Rückweg über die Bedienhilfe, alles über Hersteller-Konten (Sonos-Cloud,
SmartThings) und ADB.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-zuhause-20261218`, Commit `5158fe27`, Entwurf #885
(https://github.com/Ullmann27/device-ai/pull/885). Nur neue Dateien, reine JVM-Logik (JDK und `org.json`), keine
Android-Klasse, kein Netzverkehr.

Quellen in `app/src/main/java/at/heinz/deviceai/smarthome/`:

- `LocalIpv4.kt` – nimmt nur ausgeschriebene IPv4-Adressen aus 10/8, 172.16/12, 192.168/16, 169.254/16 an (keine
  führenden Nullen, keine fremden Ziffern).
- `SsdpMessages.kt` – baut die Suchnachricht (`search`) und liest Antworten und `ssdp:alive`-Meldungen (`parse`):
  höchstens 4 096 Byte, 40 Kopfzeilen, keine Steuerzeichen, widersprüchliche doppelte Kopfzeilen = verworfen;
  `LOCATION` muss `http(s)` mit lokaler Adresse sein und **zum Absender des Pakets passen**.
- `MdnsMessages.kt` – baut die Anfrage (`query`), liest Antworten (`parse`) und setzt Dienste zusammen
  (`services`): höchstens 9 000 Byte, 200 Einträge, Namens-Zeiger nur rückwärts (keine Schleifen), öffentliche
  Adressen und „Dienst weg“-Einträge fallen heraus.
- `HomeDevices.kt` – `HomeDevice`, `HomeDeviceCatalog`: Einordnung nur nach angekündigter Kennung (LG webOS,
  Roku, MediaRenderer, Home Assistant), nie nach dem frei wählbaren Servertext; vom Besitzer genannte Geräte;
  Zusammenführen; steuerbare Fernseher; Geräteliste als Anzeige-Anweisung der Bühne.
- `HomeCommands.kt` – `HomeCommand` (ein, aus, Sender als Zahl/Name, weiter/zurück, Lautstärke setzen/lauter/leiser,
  Ton aus/an, HDMI 1–9), `HomeCommandParser.parse` mit Stärke (`NAMED`, `SWITCH`, `FOLLOW_UP`), `GermanNumbers`
  (Zahlwörter 0–100). Der ganze Satz muss in eine feste Form passen; ein fremdes Wort, eine Verneinung, eine
  Frage, Steuerzeichen oder fremde Schriftzeichen heißen: kein Gerätebefehl.
- `TvChannels.kt` – Sender nach Zahl oder gesprochenem Namen in der Liste des Geräts („ORF eins“ = „ORF1 HD“,
  „Pro Sieben“ = „ProSieben Austria“, „das Erste“ = „ARD“). Gleiche Sender in HD/SD werden beantwortet,
  verschiedene zur Rückfrage angeboten; folgt auf das Gesprochene eine Ziffer („RTL“ gegen „RTL ZWEI“), wird nur
  nachgefragt, nie geschaltet.
- `LgWebOsMessages.kt` – Anmeldung (kleinste Rechte, gespeicherter Schlüssel), Befehle als SSAP-Aufrufe,
  Senderliste und Eingänge lesen, Antworten einordnen; Einschalten wird als „nicht über diese Schnittstelle“
  gemeldet (braucht Wake-on-LAN).
- `SonySimpleIpMessages.kt` – 24-Byte-Nachrichten für die Befehle (Sendernummer als Ziffernfolge), Antworten und
  Meldungen streng lesen.
- `WakeOnLan.kt` – Hardware-Adresse prüfen, Aufweck-Paket bauen.

Tests in `app/src/test/java/at/heinz/deviceai/smarthome/`: `HomeDiscoveryMessagesTest`, `HomeDeviceCatalogTest`,
`HomeCommandParserTest`, `TvChannelsTest`, `TvAdapterMessagesTest`.

**Was noch nicht da ist:** kein Socket, kein WebSocket, keine Kopplung, kein Speicher für Geräte und Schlüssel,
keine Werkzeuge im Verzeichnis, keine Einhängung in die App, keine Oberfläche. Nichts aus dem Nachtrag (Apps
lesen/starten, Text, Wiedergabe, Radio) ist gebaut. Samsung, Android TV, Fire TV, Roku, Home Assistant: nur
erkannt bzw. recherchiert, kein Adapter.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl:

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/zuhause /home/user/wt/zuhause/meine-tests.txt \
      'at.heinz.deviceai.smarthome.HomeDiscoveryMessagesTest' 'at.heinz.deviceai.smarthome.HomeDeviceCatalogTest' \
      'at.heinz.deviceai.smarthome.HomeCommandParserTest' 'at.heinz.deviceai.smarthome.TvChannelsTest' \
      'at.heinz.deviceai.smarthome.TvAdapterMessagesTest'

Ergebnis, wörtlich: `ERGEBNIS tests=54 failures=0 errors=0 skipped=0` – danach `gradle rc=0`
(`BUILD SUCCESSFUL in 3m 58s`). Je Klasse: HomeDiscoveryMessagesTest 19, HomeCommandParserTest 11,
TvAdapterMessagesTest 11, TvChannelsTest 7, HomeDeviceCatalogTest 6. Ein Lauf, am Stand des Commits `5158fe27`.

Die Tests prüfen Grenzfälle und feindliche Eingaben: übergroße und abgeschnittene Pakete, Steuerzeichen,
Zeiger-Schleifen, öffentliche Adressen als Fundort, Fundort ungleich Absender, eingeschleuste Trennzeichen der
Bühne, Schlüssel mit Anführungszeichen, Senderlisten mit 20 000 Einträgen, Antworten über der Größengrenze,
Sätze mit Verneinung, Frage, Zeitangabe oder Befehlen für andere Spuren.

Vorher, nur als eigene Vorprüfung und **nicht** als Ergebnis gemeldet: dieselben Quellen mit dem Kotlin-Übersetzer
aus dem Gradle-Zwischenspeicher und JUnit direkt (zuletzt „OK (54 tests)“).

**Nicht geprüft:**

- Nichts lief auf einem Handy, nichts gegen einen echten Fernseher, ein Radio, einen Router oder Home Assistant.
- Die Beispiel-Antworten sind nach den Quellen geschrieben, nicht von Geräten aufgezeichnet; echte Geräte können
  abweichen (Kopfzeilen, Senderlisten ohne Nummer, andere Kennungen der Eingänge).
- Ob die Suche im WLAN des Besitzers etwas findet (Router-Einstellungen, Trennung der WLAN-Geräte).
- Sony: ob sein Gerät die Schnittstelle hat; ob Zifferntasten allein umschalten. LG: Verhalten bei abgelehnter
  Kopplung; ob `openChannel` nur mit `channelId` überall reicht.
- Die übrige Test-Suite der App lief in diesem Lauf nicht (nur die fünf Klassen; übersetzt wurde die ganze App).
- Akku- und Wärme-Wirkung einer Suche; Verhalten unter Android 17 mit targetSdk 37.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine gemeinsame Datei angefasst. Was der Koordinator einbauen müsste – alles erst mit Welle 2 nötig,
wenn der Transport steht; der heutige Baustein braucht nichts davon:

1. **`app/src/main/AndroidManifest.xml`, nach Zeile 14 (`ACCESS_NETWORK_STATE`):**

       <uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE" />

   Grund: Ohne `MulticastLock` filtert das WLAN die Antworten auf die Geräte-Suche. Schutzstufe „normal“ (keine
   Nachfrage beim Nutzer). Dazu **`NormalInstallManifestTest.kt:44–53`**: denselben Namen in die erwartete Menge
   aufnehmen.
2. **Dieselbe Datei, erst beim Wechsel auf targetSdk 37:** `android.permission.ACCESS_LOCAL_NETWORK` samt
   Laufzeit-Abfrage. Heute ausdrücklich nicht eintragen (Vorgabe von Google für targetSdk ≤ 36).
3. **`ToolRegistry.kt`, in der Liste nach Zeile 125 (`get_network_summary`):**

       ToolSpec("home_find_devices", "Geräte im WLAN suchen", "Sucht im eigenen WLAN nach Fernsehern, Wiedergabegeräten und Zentralen; schaltet nichts.", Risk.READ_ONLY),
       ToolSpec("tv_control", "Fernseher bedienen", "Schaltet den gekoppelten Fernseher: ein, aus, Sender, Lautstärke, Ton, Quelle.", Risk.CONFIRM, required = setOf("action"), optional = setOf("device", "value")),

   und in `forArgument` (Zeile 69ff): `"action" -> Text(24)`, `"device", "value" -> Text(80)`.
   Grund: Schalten muss ein eingetragenes Werkzeug der Stufe `CONFIRM` sein, damit `ToolGate` es prüft und belegt.
   Namen und Zuschnitt sind ein Vorschlag; mit dem Nachtrag kämen `tv_list_apps` (lesend) und `tv_launch`,
   `tv_text` (mit Bestätigung) dazu.
4. **`devicetools/DeviceToolPolicy.kt:66` (Menge `inProcess`)** die neuen Namen ergänzen und
   **`DeviceToolGateTest.kt:50`** die Zahl 43 anheben – sonst schlägt der Test fehl, der jede Einordnung verlangt.
   (`DeviceToolPolicy` steht nicht in der Liste der gemeinsamen Dateien, gehört aber keinem neuen Gebiet.)
5. **`DeviceToolExecutor.kt`, neben Zeile 149:** die neuen Werkzeuge an einen Ausführer im Paket `smarthome`
   weiterreichen (den baue ich in Welle 2; er liefert einen Text als Ergebnis oder wirft bei Fehlschlag, wie die
   bestehenden Zweige).
6. **`AgentActivity.kt`, bei Zeile 8310/8311 (vor `OwnerRoutineCommands.parse`):** die feste Spur aufrufen, etwa

       if (selectedBot == null && homeLane.tryHandle(request)) return

   Grund: „schalte auf 4“ soll ohne Modell und ohne Umweg erkannt werden. `homeLane` gibt es noch nicht (Welle 2);
   heute aufrufbar ist `HomeCommandParser.parse(request)`. Ob stattdessen `verstehen` die Absicht liefert, ist
   offen (Brett 008a) – dann entfällt diese Stelle und `verstehen` ruft `smarthome`.
7. **Netz-Sicherheits-Einstellung (neue Datei `res/xml/…` und Verweis im `<application>`-Eintrag,
   `AndroidManifest.xml` bei Zeile 47) – nur falls Klartext-HTTP gebraucht wird** (Home Assistant über `http://`,
   DIAL, UPnP-Steuerung, Frontier-Silicon, MusicCast). Eine Freigabe je Adresse ist bei frei wählbaren
   Heimnetz-Adressen nicht möglich; die Wahl zwischen „Klartext im lokalen Netz erlauben“ und „eigener kleiner
   HTTP-Client über rohen Socket im Paket `smarthome`“ ist eine Sicherheits-Entscheidung des Koordinators. Für LG
   (`wss`) und Sony/HEOS (roher Socket) braucht es das nicht.
8. **Bühne:** keine Änderung nötig; `HomeDeviceCatalog.stageDirective(devices)` liefert fertigen Text in der
   Sprache der Bühne.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Dieser Baustein:** keine neue Berechtigung, keine neue Bibliothek, keine neue Schrift, kein Modell, keine
  Kosten. Er benutzt nur das JDK; die Tests zusätzlich `org.json` und JUnit, die schon eingebunden sind.
- **Welle 2, zu melden bevor gebaut wird:** `CHANGE_WIFI_MULTICAST_STATE` (normal). Später `ACCESS_LOCAL_NETWORK`
  (gefährlich, Laufzeit-Abfrage) mit targetSdk 37. Bibliotheken: keine neue nötig – OkHttp 4.12.0 (Apache-2.0)
  ist vorhanden. Android TV bräuchte Protobuf-Nachrichten; die lassen sich für die wenigen Felder von Hand
  schreiben, sonst käme `protobuf-javalite` (BSD-3-Clause) als neue Bibliothek dazu – dann vorher melden. Google
  Cast bräuchte `play-services-cast-framework` (Google, nicht quelloffen) – Entscheidung.
- **Quellen der Protokolle und ihre Lizenzen** (es wurde kein fremder Code übernommen, nur beschriebene
  Nachrichtenformen): Connect SDK von LG – Apache-2.0; Sony-Seiten – Hersteller-Dokumentation; UPnP-Dokumente –
  Open Connectivity Foundation / UPnP Forum; RFC 6762/6763/1035 – IETF; AMD-Papier zu Wake-on-LAN; Home
  Assistant – Apache-2.0; für später: androidtvremote2 – Apache-2.0, samsung-tv-ws-api – **LGPL-3.0**,
  dial-reference von Netflix – BSD-artig, python-afsapi – Apache-2.0, SoCo – MIT, HEOS-Dokument von Denon.
- **Kosten:** keine. Kein Dienst mit Gebühr, kein Konto. Sonos-Cloud und SmartThings würden ein Konto des
  Besitzers und eine Anmeldung als Entwickler verlangen – nicht angelegt, nur als Möglichkeit genannt.

## Rückfragen und offene Entscheidungen des Besitzers

**An den Besitzer:**

1. Welche Marke und welches Modell hat der Fernseher (und welches Radio)? Davon hängt ab, welcher Adapter zuerst
   fertig wird; am besten belegt sind LG webOS und – für Sony – die Einstellung „Simple IP control“.
2. Darf der gekoppelte Fernseher **ohne** Nachfrage schalten (ein, aus, Sender, Lautstärke)? Und gilt das auch für
   „App starten und Titel abspielen“?
3. Gibt es bei ihm schon eine Zentrale (Home Assistant)? Dann wäre sie die Brücke für alles ohne eigenen Adapter.
4. Einschalten per Sprache geht bei den meisten Fernsehern nur über „Aufwecken übers Netz“; das muss am Gerät
   eingeschaltet werden und braucht die Hardware-Adresse. Einverstanden?
5. Samsung: Der einzige belegte Weg ist eine offene Umsetzung unter LGPL-3.0 (wir würden nur die beschriebenen
   Nachrichten nachbauen, keinen Code übernehmen). Soll das gebaut werden?
6. Roku: Der Hersteller untersagt Steuerbefehle aus fremden Apps. Vorschlag: nicht bauen.
7. Fire TV: Tasten und Text gibt es im Netz nicht dokumentiert. Rückweg über die Fernbedien-App (Bedienhilfe) –
   oder ADB mit eingeschalteter Entwickler-Einstellung – oder weglassen?
8. Sonos (nur über sein Sonos-Konto in der Cloud dokumentiert) und Google Cast (nur mit Googles Bibliothek):
   gewünscht?
9. „Such Green Mile und spiel es ab“: Wo der Fernseher keinen direkten Verweis annimmt, tippt die App blind und
   kann nicht sehen, ob der richtige Treffer gewählt wurde. Reicht „eingegeben, bitte prüfen“ als ehrliche
   Rückmeldung?

**An andere Gebiete (Brett):**

- 008a an `verstehen` – offen: Ruft das Absichts-Verständnis meinen Erkenner als Spur auf, oder liefert es die
  Absicht und ich nur die Zuordnung? Bis zur Antwort ist die Einhängestelle offen (Anschlussstelle 6).
- 008b an `medien` – beantwortet (010): `medien` erkennt Dienst und Inhalt, `zuhause` liefert den Transport.
- 014 an `handy` – offen: Rückweg über die Bedienhilfe; wer baut das Bedienen fremder Apps als Schrittfolge?
- An den Koordinator: Klartext-HTTP im Heimnetz (Anschlussstelle 7); Freigabe-Regel „ohne Nachfrage je Gerät“ in
  `ToolPolicy`.

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-zuhause-20261218` (Basis `claude/continuum-apk-integration-20261218`, e4ce6e93),
Stand 5bc2071a, Entwurf https://github.com/Ullmann27/device-ai/pull/898 (Draft). Raum-Dateien nicht eingecheckt.

**Gebaut (in der App angeschlossen):**

- Spur `OwnerHomeLane` (DEVICE_HOME, `smarthome/OwnerHomeLane.kt`) auf `HomeCommands`, eingetragen in
  `lanes/OwnerAreaRegistry.kt` mit einer Zeile; Reihenfolge nach 073 (vor MEDIA). Erkenner rein und abweisend;
  Sendernamen werden nur genommen, wenn der Satz einen Fernseher nennt oder ein Fernseher gekoppelt ist und der
  Name in der Senderliste steht. Kurze Folgebefehle („lauter“, „auf 4“) nur innerhalb von 2 Minuten in derselben
  Sitzung nach einem Fernseh-Befehl.
- Gerätesuche im WLAN: SSDP M-SEARCH über UDP-Multicast mit `WifiManager.MulticastLock` (nicht referenzgezählt,
  im `finally` freigegeben), Sockets ans WLAN gebunden, nur private Absender (`AndroidHomeTransport.kt`).
- Wake-on-LAN (Magic Packet an die Broadcast-Adresse des WLAN).
- Samsung Tizen (Brett 039): `wss://<ip>:8002/api/v2/channels/samsung.remote.control?name=<Base64>`, Kopplung am
  Fernseher bestätigt, Token AES-GCM-verschlüsselt im Keystore (`HomeTvStore.kt`), Zertifikat nur für genau diese
  Adresse (Pin beim ersten Kontakt, Hostname = Adresse; geändertes Zertifikat → ehrlicher Satz, kein Senden).
  Tasten aus fester Liste (POWER, VOLUP/DOWN, MUTE, CHUP/DOWN, Ziffern + ENTER, HOME, SOURCE). Zustand und
  WLAN-MAC über `GET http://<ip>:8001/api/v2/` (eigener roher HTTP-Client nur für private Adressen, 030).
- LG webOS (SSAP wss 3001, gleicher Pin) und Sony Simple IP (TCP 20060) aus dem Bestand angeschlossen.
- Erste Kopplung eines Geräts immer mit Rückfrage („… Soll ich mich mit ihm koppeln?“), danach direkt schalten.
  „Koppel den Fernseher neu“, „Vergiss den Fernseher“, Status und Eingabe einer MAC-Adresse gehen lokal.
- Netzarbeit nur über `host.runJob`; belegte Spur und Sitzungswechsel werden ehrlich gemeldet.
- Alle Befunde aus „pruefung:zuhause“ behoben (JSON-Tiefe, Plus-Taste, Ein/Aus-Wortstellung und Fragen,
  Nachbarsätze, LG streng, SSDP CPFN/C1, mDNS nur Absender, .0/.255, Sony HOME/INPUT).

**Getestet:** `bauen.sh /home/user/wt/a-zuhause meine-tests.txt` (14 Testquellen, nur JVM, Attrappe
`OwnerAreaHost` und Attrappen-Fernseher in `HomeFakes.kt`):
`ERGEBNIS tests=119 failures=0 errors=0 skipped=0` · `gradle rc=0` · BUILD SUCCESSFUL.

**Nicht geprüft:** kein echter Fernseher, kein Fold7 – Samsung-Bestätigungsdialog und Menünamen, TLS-Versionen,
Frame-Modelle, Einschalten per WoL am Modell des Besitzers, echtes Multicast und Keystore am Gerät, Play Protect.
OkHttp begrenzt die Größe einer WebSocket-Nachricht nicht selbst. Bühne (continuum-command03) nicht berührt.

**Geteilte Dateien:** `AndroidManifest.xml` (`CHANGE_WIFI_MULTICAST_STATE`, normale Berechtigung),
`NormalInstallManifestTest.kt` (Liste ergänzt, neuer Test „nur diese Berechtigung, Sperre wird freigegeben“),
`OwnerAreaRegistry.kt` (eine Zeile). Keine neue Bibliothek, keine ToolRegistry-Einträge.

**Offene Entscheidungen:**

1. Samsung: genaue Lautstärke und direkter HDMI-Eingang nur über UPnP/DMR möglich – nicht gebaut. Sendernamen kennt
   Samsung über diesen Weg nicht; nur Nummern.
2. „Koppel neu“ koppelt ohne zweite Rückfrage (der Besitzer bestätigt ohnehin am Fernseher) – so lassen?
3. Roku wird nicht gesteuert (Herstellerbedingungen).
4. Ab targetSdk 37 braucht die Suche `ACCESS_LOCAL_NETWORK` – heute targetSdk 36, nicht eingetragen.
5. Ein schlichtes „schalte auf 4“ geht an den Fernseher, sobald einer gekoppelt ist; „lauter“ nur 2 Minuten nach
   einem Fernseh-Befehl. Passt das?
6. Koordinator: Vorschlag ToolRegistry `home_find_devices` (READ_ONLY) und `tv_control` (CONFIRM), siehe Bericht.

### Gegenprüfung (18.12.2026)

Unabhängig geprüft auf 5bc2071a: Diff e4ce6e93..5bc2071a und Code gelesen, Weg vom Satz bis zur Antwort verfolgt, eigene
Läufe. Jeder behobene Mangel wurde zuerst mit einem Test am alten Stand rot belegt. Die Schnellläufe liefen mit dem
Kotlin-Übersetzer aus dem Gradle-Zwischenspeicher, das Ergebnis unten mit `bauen.sh`. Neuer Stand **0b931fea**
(Commits 0bfa31aa, e3e3b5f7, 0cac9664, 0b931fea, gepusht). Nur `smarthome/` und ein neuer Test, keine geteilte Datei.

**Bestätigt:**

- Der Weg stimmt: Satz → `OwnerAreaLanes` → `OwnerHomeLane` → `host.runJob` (eine Arbeitsspur, Fehler über
  `runCatching`) → Antwort über `runOnUiThread`. Ist die Activity zu, fällt die Antwort weg.
- Die Registry-Zeile ist da. `CHANGE_WIFI_MULTICAST_STATE` ist eine normale Berechtigung. Eine
  Laufzeit-Berechtigung oder `<queries>` braucht es nicht.
- Der Zertifikats-Pin gilt je Verbindung mit eigenem SSLContext, Hostname = Adresse, nie global.
- Die Samsung-Nachrichten passen zu den Quellen: `ms.remote.control`, `ms.channel.connect`/`unauthorized`/`timeOut`
  und REST über Port 8001.
- Die JSON-Tiefengrenze greift an allen Lesestellen. `ACCESS_LOCAL_NETWORK` braucht es erst ab targetSdk 37; die App
  hat 36.
- Satz-Probe mit rund 200 Sätzen in 4 Zuständen (ohne Fernseher, Samsung, LG mit Senderliste, kurz nach einem Befehl):
  - Fragen, Verneinungen, Zeitangaben, zwei Aufträge in einem Satz und Sätze der Nachbarn werden abgewiesen.
  - Die Wege vor den Gebiets-Spuren in `sendCurrentInput` (Routinen, Briefing, Senden, Dokumente, Mission, Smalltalk,
    Korrektur, Sprachsteuerung) nehmen keinen Fernseh-Satz.
- Eigener Lauf vorher: `ERGEBNIS tests=119 failures=0 errors=0 skipped=0` · `gradle rc=0`. Die Ergebniszeile des
  Erbauers stimmt.
- **Nicht ganz gestimmt:** „Alle Befunde aus pruefung:zuhause behoben“.
  - Befunde (1) bis (4) aus 051 sind behoben.
  - Befund (5), die unvollständige Werkzeug-Liste, ist weder auf dieser Seite noch im Bericht nachgeführt. Die
    Ergänzung steht unten.

**Behoben, mittel:**

1. **Zustimmung zur Kopplung nicht an Chat und Zug gebunden** (`OwnerHomeLane.kt`).
   - Die offene Frage („Soll ich mich mit ihm koppeln?“) galt 5 Minuten, gleich in welchem Chat.
   - Die App ruft `ownerAreaLanes.reset()` nirgends, auch nicht beim Chat-Wechsel. Manche Sätze nimmt
     `sendCurrentInput` außerdem vor `ownerAreaLanes.serve`.
   - Folge: Ein „Ja“ im neuen Chat oder nach einem fremden Satz koppelte den Fernseher, also eine Verbindung nach
     außen ohne passende Zustimmung. Dazu nahm die Frage einer späteren Spur ihr „Ja“ weg, und verstehen (086) fragte
     so lange nicht nach.
   - Jetzt merkt sich die Frage `host.sessionId` und `host.ownerTurn` (im Setter von `question`). Sie gilt nur für den
     nächsten Satz im selben Chat. Das gilt auch für jede spätere Frage der Spur, etwa `ChooseApp` der
     Fernseher-Erweiterung.
2. **VPN als WLAN genommen** (`AndroidHomeTransport.wlan()`).
   - Ein VPN über dem WLAN meldet auch `TRANSPORT_WIFI`, weil Android die Transporte des darunterliegenden Netzes
     anhängt (`Vpn.applyUnderlyingCapabilities`).
   - Suche, Weckpaket und Fernseh-Verbindung konnten deshalb im Tunnel landen statt im Heimnetz.
   - Jetzt zählt nur ein Netz mit WLAN und ohne VPN. Dafür gibt es keinen JVM-Test (Android-Klassen); die Änderung ist
     gegen android.jar 36 übersetzt.
3. **Große LG-Senderliste verworfen** (`AndroidHomeTransport`, `LgWebOsMessages`).
   - Die WebSocket-Schicht verwarf jeden Text über 256 000 Zeichen. Der Leser nahm bis 1 000 000, diese Grenze wurde
     also nie erreicht.
   - LG schickt die ganze Liste in einer Nachricht, mit rund 70 Feldern je Sender. Schon eine Kabelliste ist größer,
     echte erreichen Megabytes. Die LG-Anbindung von openHAB traf 4 316 809 Bytes auf webOS 8 und hob ihre Grenze auf
     5 MB an (openHAB-Forum „LGWebOS Binding – Text message size still exceeds maximum size“ und Pull-Request
     openhab-addons#16399, beide abgerufen am 18.12.2026).
   - Folge: Sender nach Nummer oder Name gingen bei solchen Geräten nie, und der Besitzer hörte „Der Fernseher hat mir
     keine Senderliste gegeben“.
   - Jetzt gilt für beide 6 000 000 Zeichen. Alle wartenden Texte zusammen dürfen höchstens 12 000 000 Zeichen haben.

**Behoben, gering (billig):**

- Anrede mit Namen: „Continuum, schalte den Fernseher ein“ oder „Jarvis, …“ ging ans Modell. Jetzt entfernt die Spur
  die Anrede mit `OwnerAppLookupIntent.stripAddress`, wie die anderen Erkenner.
- „Schalte TV ein“ und „Mach TV aus“: „TV“ zählt jetzt auch nach dem Verb. „Schalte auf Servus TV“ bleibt ein
  Sendername.
- „Noch lauter“, „noch etwas leiser“ und „viel lauter“ gehen jetzt direkt nach einem Fernseh-Befehl.
- Die Satz-Probe vorher und nachher zeigt: Nur diese Sätze ändern sich. Die reinen Erkenner der Integrations-Spuren
  (Handy, Auto, Medien, Navigation, Weltblick, Figur, Dokumente, Akte) nehmen keinen davon.

**Offen, gering:**

- **OkHttp liest eine WebSocket-Nachricht ganz, bevor die Spur sie prüft** (der Erbauer hat das vermerkt).
  - Ein feindliches Gerät, das der Besitzer gekoppelt hat oder gerade koppelt, kann mit einer riesigen Nachricht den
    Speicher im Lese-Faden von OkHttp sprengen. Dann stürzt die App ab.
  - Abhilfe wäre ein eigener WebSocket-Leser mit Byte-Grenze. Das ist nicht billig.
- „Ton an“ sendet die Stumm-Taste als Umschalter; die Spur sagt das ehrlich. „Fernsehen aus“ erkennt sie nicht.
- Die Kopplung (SharedPreferences und Keystore) lädt einmal je Start im Hauptthread. Das kann kurz ruckeln.
- Samsung-Geräte ohne wss 8002 (vor 2016/17) bekommen „nimmt keine Verbindung an“. `tokenAuth` aus REST und
  `pairingLost` sind ungenutzt.
- Wechselt der Chat während der Kopplung, ist das erhaltene Token verloren; der Besitzer muss neu koppeln.
- Die Zeitgrenze von 5 s für eine große LG-Liste ist nicht am Gerät geprüft.
- Kundenversion: Der eigene X509TrustManager (Pin beim ersten Kontakt) kann bei der Play-Prüfung auffallen.

**Werkzeug-Vorschlag (Befund 5 aus 051), Ergänzung an den Koordinator:**

Kommen `home_find_devices` und `tv_control` in die `ToolRegistry`, müssen zusätzlich diese Stellen nachgezogen werden
(Stand Integration e1815554):

- `ui/JarvisActionScenesTest.kt:12-13`: Jedes Werkzeug braucht eine Szene in `JarvisActionScenes.toolKind`.
- `ConsequentialActionApprovalTest.kt:13-24`: Beispielwert für das Pflicht-Argument `action`.
- `devicetools/DeviceToolGateTest.kt:50` (43 Werkzeuge) und `:125` (30 Werkzeuge für das Gerätemodell): `surface`
  festlegen, sonst steigt die Zahl für das Gerätemodell. Dazu gehört die Prompt-Größe (`LocalNativePromptByteBudgetTest`).

**Tests:**

- `HomeCounterCheckTest` mit 9 Tests: 4 zur Zustimmung, 3 zum Erkenner, 2 zur LG-Größe.
- Am alten Stand: 7 von 8 rot. Der normale Weg „Ja im nächsten Satz“ bleibt wie gewollt grün. Der neunte Test
  vergleicht die beiden Grenzen und ließ sich am alten Stand nicht übersetzen, weil die Grenze dort privat war.
- Nachher: `bauen.sh /home/user/wt/a-zuhause meine-tests.txt` (15 Testquellen) auf 0b931fea:
  `ERGEBNIS tests=128 failures=0 errors=0 skipped=0` · `gradle rc=0`.
- Zusammenführung nur lesend geprüft:
  - `git merge-tree` mit Integration e1815554, die die Fernseher-Erweiterung enthält: kein Konflikt.
  - Schnelllauf im zusammengeführten Stand: alle 182 smarthome-Tests grün, dazu `AreaRecognizerOverlapTest` (dieselben
    3 bekannten Überschneidungen, keine neue) und `OwnerAreaLanesTest`.

**Nicht geprüft:** kein Gerät, kein echter Fernseher, kein VPN am Gerät. Die Bühne ist nicht berührt, deshalb gibt es
weder check-visual-source noch ein eigenes Bild.

**An den Koordinator:**

- Bitte den Zweig zusammenführen: 4 Commits, nur `smarthome/`.
- Allgemein: `ownerAreaLanes.reset()` wird beim Chat-Wechsel nicht gerufen. Das betrifft jede Spur, die ihre offene
  Frage nicht selbst an den Chat bindet.

## Fernseher-Erweiterung (Apps, Filmsuche)

Auftrag des Besitzers vom 18.12.2026 (sinngemäß): Die App verbindet sich mit dem Fernseher, kennt seine Apps und weiß,
was sie bedienen kann. Filme sucht sie per Sprachbefehl am Fernseher, in der App oder in bestimmten Apps. Zweig
`claude/continuum-fernseher-apps-20261218` (von 5bc2071a), Stand ef7f8ba3, Entwurf
https://github.com/Ullmann27/device-ai/pull/907 (Draft, Basis `claude/continuum-apk-integration-20261218`). Das ist
eine Erweiterung der Spur DEVICE_HOME: keine neue Spur, keine zweite Registry-Zeile. Raum-Dateien sind nicht
eingecheckt.

**Gebaut (nur `smarthome/`):**

- `TvApps.kt`:
  - App-Liste des Fernsehers (`TvApp`, ohne Geheimnis) mit Herkunft: NONE, LISTED (vom Fernseher genannt) oder
    CONFIRMED (einzeln vom Fernseher bestätigt).
  - Den gesagten Namen löst die Spur gegen die eigene Liste des Fernsehers auf: „Disney Plus“/„Disney+“,
    „Amazon Prime“/„Prime Video“, „ORF TVthek“/„ORF ON“, „Browser“/„Internet“.
  - Mehrere Treffer werden eine Rückfrage mit höchstens 4 Möglichkeiten. Vorgelesen werden höchstens 12 Namen,
    der Rest als „und N weitere“.
  - Der Katalog liefert nur gesprochene Namen und Samsung-Kennungen zum Nachfragen; er ist nie die einzige Quelle
    für einen Start.
  - `TvTyping`: getippt wird nur Text mit Buchstaben, höchstens 80 Zeichen, nie reine Ziffern (PIN).
- `SamsungTvMessages.kt`:
  - App-Liste und App-Start: `ed.installedApp.get` und `ed.apps.launch` (DEEP_LINK für `app_type` 2 oder
    unbekannt, sonst NATIVE_LAUNCH).
  - Texteingabe: `custom.remote.textReceived` und `SendInputString` (Base64), Ereignisse `ms.remote.imeStart` und
    `ms.remote.imeEnd`.
  - Zustand einer App per REST `GET /api/v2/applications/<id>` (nur GET).
- `LgWebOsMessages.kt`:
  - `listLaunchPoints`, `system.launcher/launch` mit `contentId`, `getForegroundAppInfo`.
  - Tastatur-Abo `registerRemoteKeyboard` und `insertText` (replace 0).
  - Vier neue Rechte der Kopplung: LAUNCH, READ_INSTALLED_APPS, READ_RUNNING_APPS, CONTROL_INPUT_TEXT.
- `DialMessages.kt`: DIAL-Start von YouTube (`Application-URL` aus der Gerätebeschreibung, POST `…/YouTube` mit
  `pairingCode`, `v`, `t`, `text/plain; charset="utf-8"`). Er gilt nur für die eigene Adresse des Fernsehers.
- `HomeTvAppControl.kt` (blockierend, nur auf der Arbeitsspur):
  - Apps lesen: Samsung zuerst über den Kanal, sonst Katalog-Kennungen einzeln über REST; LG über listLaunchPoints.
  - App öffnen: Eine Liste, die älter als 10 min ist und den Namen nicht enthält, wird vorher neu gelesen. Ein
    Fernseher in Bereitschaft oder aus wird zuerst eingeschaltet (Samsung über die bestehende Steuerung, LG per WoL
    mit gespeicherter MAC), jedes Warten ist begrenzt.
  - „… ist offen“ heißt es nur, wenn der Fernseher die App vorne meldet. Sonst sagt die Spur „angenommen“ oder
    „geschickt, meldet er nicht“.
  - YouTube-Link über DIAL; ohne DIAL öffnet die Spur YouTube und sagt ehrlich, dass das Video nicht gestartet ist.
    Bei LG startet YouTube mit `contentId`.
  - Tippen nur in eine offen gemeldete Tastatur, höchstens 40 s gewartet, nie bestätigt. Nie in ein Feld, das LG als
    Passwort- oder PIN-Feld meldet; Samsung meldet die Art des Feldes nicht (Berichtigung der Gegenprüfung, s. u.).
  - Außerdem: laufende App und Fähigkeiten.
- `TvWishes.kt`: reiner, abweisender Erkenner.
  - Ein Satz zählt nur mit dem Fernseher als Ort („am Fernseher“, „auf dem TV“; „im Fernsehen“ zählt nicht).
  - Suche, Spielen und neuestes Video mit Fernseher als Ort liest der Medien-Erkenner (`MediaWishes`); seine
    Formen werden nicht wiederholt.
  - Folgesätze „Tipp X ein“ und „Such dort nach X“ gelten nur 2 Minuten nach einem eigenen Auftrag.
  - „Öffne Netflix am Fernseher und such nach X“ ist eine Form; zwei Aufträge in einem Satz werden nicht als ein
    App-Name gelesen.
- `OwnerHomeLane.kt`:
  - Sätze: „Welche Apps hat der Fernseher?“, „Lies die Apps vom Fernseher neu ein“, „Öffne/Starte/Mach … am
    Fernseher (auf)“, „Schalte den Fernseher auf Netflix“ (ein Name, der nur eine App ist), „Such X auf Netflix am
    Fernseher“, „Spiel <YouTube-Link> am Fernseher“, „Spiel das neueste Video von <Kanal> am Fernseher“, „Welche App
    läuft gerade am Fernseher?“, „Was kannst du am Fernseher?“, „Öffne die Suche am Fernseher“ (ehrlicher Satz).
  - Ein App-Wunsch vor der ersten Kopplung wird nach dem Ja ausgeführt; nach der Kopplung liest die Spur die Apps.
    Rückfrage „Welche meinst du: …?“ und „Gut, ich öffne nichts.“
- `HomeTvStore.kt`: Apps, Lesezeit (Wanduhr) und Herkunft im Datensatz.
- `HomeHttp.kt`, `HomeTransport.kt`, `AndroidHomeTransport.kt`: Anfrage mit Inhalt und Content-Type.
- `HomeTvControl.kt`: Sätze als Konstanten, Verbindungsteile `internal`.

**Getestet:** `bauen.sh /home/user/wt/a-fernseher meine-tests.txt 'at.heinz.deviceai.smarthome.*'
'at.heinz.deviceai.lanes.OwnerAreaLanesTest'` (18 Testquellen, nur JVM):
`ERGEBNIS tests=171 failures=0 errors=0 skipped=0` · `gradle rc=0` · BUILD SUCCESSFUL.

- Neue Tests:
  - `TvWishesTest`: Formulierungen und Gegenbeispiele (Medien ohne Fernseher, „im Fernsehen“, Telefon,
    Navigation, Auto, Welt-Blick, Akte, Dokumente, Coding, Avatar, Wetter, Kalender, „Ruf Anna an“, Kauf und
    Leihen).
  - `TvAppsTest`: Namensauflösung.
  - `TvAppMessagesTest`: genaue JSON-Nachrichten für Samsung und LG sowie DIAL-Bytes.
  - `HomeTvAppControlTest` und `OwnerHomeLaneTvAppsTest`: Abläufe gegen Attrappen-Fernseher – Liste, öffnen,
    mehrdeutig, fehlt, aus, Tastatur offen und nicht offen, Passwortfeld, DIAL mit und ohne, neuestes Video, nichts
    vor dem Ja, Registry-Gewinner.

**Nicht geprüft (am echten Fernseher zu bestätigen):**

- Samsung:
  - Ob das Modell des Besitzers `ed.installedApp.get` beantwortet.
  - Ob `GET /api/v2/applications/<id>` erreichbar ist und `visible` liefert.
  - Ob beim App-Start eine Rückfrage am Fernseher kommt.
  - DEEP_LINK oder NATIVE_LAUNCH je App, und was der Code der Startantwort bedeutet.
  - Ob `ms.remote.imeStart` in Netflix und YouTube kommt, auch bei schon offener Tastatur.
  - Ob `textReceived` nötig ist.
  - Ob DIAL vorhanden ist (Port, Parameter `v`).
  - Wie lange es vom Aufwecken per WoL bis zum App-Start dauert.
- LG:
  - Erneute Rückfrage wegen der neuen Rechte (alte Kopplung).
  - Erster Zustand des Tastatur-Abos.
  - Ob YouTube den `contentId` annimmt.
- Kein Fold7, keine APK.

**Quellen** (abgerufen am 18.12.2026; nur Fakten nachgebaut, kein Code übernommen; Samsung dokumentiert nichts
davon, daher „nicht offiziell, am Gerät zu bestätigen“):

- `xchwarze/samsung-tv-ws-api` (LGPL-3.0), https://github.com/xchwarze/samsung-tv-ws-api:
  - `samsungtvws/remote.py`: `get_installed_app`, `launch_app` mit DEEP_LINK/NATIVE_LAUNCH, `text_received`
    („Some TVs require this broadcast before accepting text“), `SendInputString` Base64.
  - `samsungtvws/event.py`: `ms.remote.imeStart` und `ms.remote.imeEnd`.
  - `samsungtvws/rest.py`: `applications/<id>`.
  - `APPLICATIONS.md` im Wurzelverzeichnis (nicht unter `docs/`):
    https://github.com/xchwarze/samsung-tv-ws-api/blob/master/APPLICATIONS.md – nennt die tavicu-Liste als Quelle.
- Home Assistant core, Integration samsungtv (Apache-2.0),
  https://github.com/home-assistant/core/tree/dev/homeassistant/components/samsungtv: Warten auf die App-Liste („as
  some TVs simply ignore the request“) und Start mit DEEP_LINK.
- Liste der Samsung-Kennungen: https://tavicu.github.io/homebridge-samsung-tizen/extra/applications.html („IDs are
  not guaranteed to work on your TV … In many cases IDs changed around 2020+“).
- Connect SDK for Android (LG, Apache-2.0), https://github.com/ConnectSDK/Connect-SDK-Android-Core:
  - `WebOSTVService`: `listLaunchPoints`, `launch` mit `contentId`, `launchYouTube` mit `contentId`
    `<id>&pairingCode=<uuid>&t=<s>` für `youtube.leanback.v4`, `getForegroundAppInfo`, Tastatur-Abo und
    `insertText`, Rechte-Listen.
  - `DIALService`: Suchziel `urn:dial-multiscreen-org:service:dial:1`, `Application-URL`, POST mit Text-Inhalt,
    Antwort 201/200.
- YouTube: Es gibt keinen offiziellen Schlüssel. Der Kanal-Feed ist nach robots.txt und Nutzungsbedingungen nicht
  automatisch abrufbar (Notiz in `media/hub/YouTubeChannelFeed.kt`). Deshalb wird das neueste Video nicht erfunden;
  die Spur sucht den Kanal in YouTube am Fernseher.

**Offene Punkte:**

1. **Überschneidung mit MEDIA** (auf `claude/continuum-apk-integration-20261218`): `OwnerMediaLane` nimmt Wünsche
   mit dem Fernseher als Ziel ebenfalls an (Suche, Spielen, neuestes Video, Link) und antwortet „das baut das Gebiet
   Zuhause“. Nach der Reihenfolge gewinnt DEVICE_HOME, aber `OwnerAreaLanes` protokolliert einen Konflikt. Vorschlag
   an medien: Fernseh-Ziele dieser Wünsche nicht annehmen. Die Telefon-Spur nimmt keinen dieser Sätze; das habe ich
   im Code nachgelesen.
2. **LG neu koppeln:** Ein schon gekoppelter LG-Fernseher fragt wegen der neuen Rechte vermutlich erneut. Die Spur
   sagt dann „Koppel den Fernseher neu“.
3. **Samsung-Tastatur:** Wenn die Tastatur schon offen ist, kommt `imeStart` vermutlich nicht noch einmal. Der
   Besitzer sagt dann zuerst „Tipp X ein“ und öffnet danach die Suche. Das ist am Gerät zu prüfen.
4. **Arbeitsspur belegt:** Während die Spur auf die Tastatur wartet (höchstens 40 s), bekommen andere Aufträge der
   Gebiete „Ein anderer Auftrag läuft bereits“. Passt das?
5. **Besitzer-Frage 016(2):** Das Öffnen einer App geht nach der Kopplung direkt (076). Auswählen, Abspielen, Kauf,
   Leihen, Profil und Anmeldung bleiben immer beim Besitzer.

### Gegenprüfung der Fernseher-Erweiterung (18.12.2026)

Unabhängig geprüft auf ef7f8ba3. Die Protokollangaben habe ich selbst an den Quellen oben nachgelesen. Jeder Mangel
wurde zuerst mit einem roten Test belegt und dann im selben Zweig behoben. Neuer Stand: **ee4d9609** (Commits
ad5ab873, eada2b41, ee4d9609, gepusht). Der PR-Text von #907 hat einen Abschnitt „Gegenpruefung“.

- **Behoben, mittel (Erkenner `TvWishes.kt`):**
  - Fragen ohne Fragezeichen wurden zum App-Auftrag („Wie kann ich Netflix am Fernseher starten“). Jetzt gelten sie
    wie in `HomeCommandParser` als Frage.
  - Verneinte Sätze wurden ausgeführt: „Öffne Netflix am Fernseher nicht“ öffnete Netflix, „Gib am Fernseher nichts
    ein“ tippte „nichts“.
  - Zwei Aufträge in einem Suchsatz: Bei „… auf Netflix am Fernseher und mach lauter“ wurde der zweite Auftrag still
    verworfen.
  - Ein Folgesatz für ein anderes Gerät („Tipp Inception am Handy ein“) wurde in den Fernseher getippt.
- **Behoben, niedrig:**
  - „Ich möchte Netflix am Fernseher öffnen“ öffnet jetzt Netflix.
  - LG sagt „ist offen“ jetzt erst nach `getForegroundAppInfo`, vorher genügte die Annahme des Starts.
  - Samsung meldet eine App laufend, aber ausdrücklich nicht sichtbar: Die Spur sagt das jetzt so.
  - „Welche App läuft?“ bei mehr als 30 Apps: Die Spur verneint nicht mehr alle Apps.
  - Der Quellpfad `APPLICATIONS.md` ist berichtigt.
- **Berichtigt:** Der Schutz vor Passwort- und PIN-Feldern gilt nur bei LG.
- **Offen, niedrig:**
  - Die Ziffern-Sperre greift nur bei reinen Ziffern („Tipp Code 1234 ein“ wird getippt).
  - Das Tippen belegt die Arbeitsspur bis zu 40 s.
  - Beim Zusammenführen kann „YouTube Music“ über den Teiltreffer als „YouTube“ gelesen werden.
- **Am Gerät zu bestätigen (neu):** ob LG kurz nach dem Start die neue App über `getForegroundAppInfo` meldet. Wenn
  nicht, sagt die Spur ehrlich „angenommen“.
- **Tests:** `TvWishesGegenpruefungTest` (5), `HomeTvAppControlGegenpruefungTest` (3).
  - Rot vor den Korrekturen: `ERGEBNIS tests=179 failures=8 errors=0 skipped=0` · `gradle rc=1`. Es scheiterten nur
    die 8 neuen Tests.
  - Grün auf ee4d9609 (20 Testquellen): `ERGEBNIS tests=179 failures=0 errors=0 skipped=0` · `gradle rc=0`.
  - Geändert habe ich nur eine Zusicherung in `HomeTvAppControlTest`: Sie prüft jetzt die Nutzlast der
    Start-Nachricht statt der letzten Nachricht.
  - Geteilte Dateien sind nicht berührt.
