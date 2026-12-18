# Gebiet: Handy-Fähigkeiten, Vollversion und Kundenversion

## Auftrag des Besitzers

- „Wie wenn ich die KI jetzt mein Handy in die Hand gebe“: Musik, Anrufe, SMS, Anrufliste, WhatsApp, Facebook und
  andere Apps bedienen, immer mit seiner Bestätigung.
- Aus Videos, SMS und E-Mails: zusammenfassen, recherchieren, antworten, vorlesen; live melden mit einer höflichen
  Unterbrechung („hey, darf ich stören?“).
- Lokale Fähigkeiten so weit wie möglich, auch über das hinaus, was öffentlich ginge. Seine Vollversion und eine
  Kundenversion: Das Weitreichende muss „leicht abtrennbar“ sein; gebaut wird immer die Vollversion, die
  Kundenversion ist die veröffentlichte.

## Bekannt und Grenzen

- Karte der Bauvarianten: `recherche/variants-signing.md` (es gibt keine Produktvarianten, nur Gradle-Schalter; eine
  Überlagerung `app/src/notificationAccess` mit `-PcontinuumNotificationAccess=true`).
- `NormalInstallManifestTest` verbietet im normalen Bau u. a. SMS-, Anruflisten-, Anruf- und
  Benachrichtigungs-Berechtigungen. Weitreichendes gehört in eine Überlagerung (Vorschlag `app/src/vollversion`).
- Bedienung fremder Apps geht für eine selbst installierte Vollversion über Bedienungshilfen, Absichten (Intents)
  und Benachrichtigungszugriff. Der Play Store erlaubt selbsttätige Bedienungshilfen-Agents nicht – deshalb nie in
  der Kundenversion.
- Alle Werkzeuge mit Wirkung laufen über `ToolGate` mit Bestätigung. `DeviceToolGateTest` schreibt den Bestand von
  43 Werkzeugen fest; neue Werkzeuge werden als Anschlussstelle gemeldet, nicht selbst eingetragen.

## Vorschlag für den ersten Baustein

Reine Logik mit Tests: Regel, wann eine Meldung den Besitzer unterbrechen darf (Wichtigkeit, Absender, Ruhezeiten,
Fahrt, laufendes Gespräch), Handlungsplan mit Bestätigungsstufen, Bau von Absichten für Anruf, SMS, WhatsApp und
Musik als geprüfte Datensätze. Dazu der Entwurf der Überlagerung „Vollversion“ mit Liste der Berechtigungen und
Dienste.

## Bestand (vom Agent auszufüllen: was es im Code schon gibt, mit Datei und Zeile)

Stand: Integrationszweig `integrate/continuum-command03-android-20261115`, Commit bb3870a1. Pfade ab
`app/src/main/java/at/heinz/deviceai/`. Alles nur gelesen.

**Schon fertig – von mir nicht noch einmal gebaut:**

- Eingehende Meldungen ansagen, samt höflicher Frage. Einstufung, was wichtig ist:
  `notifications/IncomingMessageClassifier.kt:5-22` und `:73ff`. Einstellungen des Besitzers (Absender, Ruhezeiten):
  `notifications/IncomingMessageSettings.kt:23-50`, `:116`. Zurückhalten, wenn er beschäftigt, weg, in der Ruhezeit
  oder auf „Nicht stören“ ist: `notifications/IncomingMessageInbox.kt:16-31` (`IncomingHold`). Wann gesprochen werden
  darf: `notifications/IncomingMessageDialogue.kt:28-64` (`IncomingMessageHost`, umgesetzt in `AgentActivity.kt:13631`
  `quiet()`). Fester Wortlaut einschließlich „Hey, darf ich dich kurz stören?“:
  `notifications/IncomingMessageDialogue.kt:122-185`. Regel der Ansage: `notifications/NotificationAnnouncementPolicy.kt:103-109`,
  `:490-491`. Dienst: `notifications/ContinuumNotificationListener.kt`; ob er in dieser Installation vorhanden ist:
  `notifications/NotificationAnnouncementSettings.kt:80-93`; Manifest-Überlagerung dazu:
  `app/src/notificationAccess/AndroidManifest.xml:8-11`.
  Der im Vorschlag genannte Punkt „Regel, wann eine Meldung unterbrechen darf“ ist damit **Bestand**. Ich habe ihn
  nicht gebaut (Brett 035, 042).
- Senden über WhatsApp und Gmail mit Bestätigung und Tagesgrenze: `sending/OwnerSendFlow.kt`,
  `sending/OwnerSendGrants.kt` (30 je Tag), `sending/AndroidOwnerSend.kt:181`, Empfänger:
  `sending/OwnerSendRecipientResolver.kt:103` (`dial`), `:153` (`split`), Erkenner:
  `sending/OwnerSendIntentParser.kt:8-11` (`SendChannel { WHATSAPP, GMAIL }`), `:123` (`parse`), `:230-233`,
  `:297` (`IndirectSpeech.toDirect`). Antwortkanal im Meldungs-Dialog nur WhatsApp und Gmail:
  `notifications/IncomingMessageDialogue.kt:612-616`.
- Anrufen: nur der Wähler (`ACTION_DIAL`), der Besitzer tippt selbst auf „Anrufen“:
  `briefing/AndroidContinuumBriefing.kt:137-158`; Erkenner „Ruf … an“: `briefing/ContinuumBriefingCommand.kt:43`,
  `:215-220`, `:297`, Notrufwörter `:343`; Aufruf `AgentActivity.kt:14299`.
- Fremde App bedienen: Bedienungshilfe `ContinuumScreenObservationService.kt:14-65`,
  `res/xml/continuum_screen_observation.xml` (ohne `canPerformGestures`); geprüfter Einzelschritt
  `cognitive/LiveComputerActions.kt:190` (`NodeActionKind`), `:211` (`NodeSelector`), `:226` (`NodeActionRequest`,
  Text höchstens 500 Zeichen); Schutz vor Senden `:140-154` (`SendActionGuard.isSendLike`), Freigabe `:157-186`
  (`SendApproval`, Liste `SEND_TOOLS` in `:173` ist **leer**); Klick nur nach Beschriftung
  `cognitive/VerifiedNodeClick.kt:13`; Erkenner `cognitive/OwnerComputerIntentParser.kt:5-20` (SMS-App: nur öffnen).
  `chief/DeviceControl.kt:9-76` ist nicht angeschlossen.
- Werkzeugschicht: `ToolRegistry.kt:92-137` (43 Einträge, `launch_app` Zeile 110, `read_app_screen` 111),
  Argumentprüfung `:69-87`, Sichtbarkeit je Modell `:22-29`; Einstufung `devicetools/DeviceToolPolicy.kt:55-73`;
  Bestätigungstext `devicetools/DeviceToolAccess.kt:105-124`; Ausführung `DeviceToolExecutor.kt:130`.
- Bauvarianten: Schalter `-PcontinuumNotificationAccess=true` in `app/build.gradle.kts:270-275`.
  `notifications/NormalInstallManifestTest.kt` schreibt genau 14 Berechtigungen im Hauptmanifest fest.

**Gibt es nicht** (in `app/src/main/java` gesucht, kein Treffer): Anrufliste (`CallLog`), SMS lesen oder senden
(`Telephony.Sms`, `content://sms`, `SmsManager`, `smsto:`), direkter Anruf (`ACTION_CALL`), Anruf annehmen oder
beenden (`TelecomManager`), Erkennen eines laufenden Telefonats, Gesten oder globale Aktionen der Bedienungshilfe
(`dispatchGesture`, `performGlobalAction`), Medientasten. Das Paket `phone/` und `app/src/vollversion/` gab es nicht.

## Recherche (Aussage, Quelle mit Link, Abrufdatum; Unsicheres als unsicher kennzeichnen)

Alle Quellen am 18.12.2026 abgerufen. Zitate wörtlich aus der Quelle. In keiner Anfrage standen Daten des Besitzers.

| Aussage | Quelle |
|---|---|
| Wähler ohne Berechtigung: `ACTION_DIAL` mit `tel:`; „the user must tap the Call button“. Direkter Anruf: „The ACTION_CALL action requires that you add the CALL_PHONE permission“. | https://developer.android.com/guide/components/intents-common |
| SMS-Entwurf ohne Berechtigung: `ACTION_SENDTO`, Schema `smsto:`, Zusatz `"sms_body"`; „If you want to make sure that your intent is handled only by a text messaging app … use the ACTION_SENDTO action and include the "smsto:" data scheme“. Vor dem Start `resolveActivity()` prüfen. | https://developer.android.com/guide/components/intents-common |
| `ACTION_CALL`: „this Intent cannot be used to call emergency numbers. Applications can dial emergency numbers using ACTION_DIAL, however.“ | https://developer.android.com/reference/android/content/Intent |
| READ_CALL_LOG, READ_SMS, RECEIVE_SMS, SEND_SMS: „Protection level: dangerous. This is a hard restricted permission which cannot be held by an app until the installer on record allowlists the permission“. CALL_PHONE (gefährlich; kann auch MMI-Codes wie Rufumleitung auslösen), ANSWER_PHONE_CALLS, READ_PHONE_STATE: dangerous. BIND_NOTIFICATION_LISTENER_SERVICE, BIND_ACCESSIBILITY_SERVICE: signature. | https://developer.android.com/reference/android/Manifest.permission |
| `SmsManager.sendTextMessage` braucht SEND_SMS; lange Texte mit `divideMessage` teilen; bei mehreren SIM-Karten zählt die gewählte Karte. | https://developer.android.com/reference/android/telephony/SmsManager |
| Anrufliste: `CallLog.Calls`, `LIMIT_PARAM_KEY` = „limit“, `MISSED_TYPE` = 3. | https://developer.android.com/reference/android/provider/CallLog.Calls |
| `TelecomManager.acceptRingingCall()` und `endCall()` brauchen ANSWER_PHONE_CALLS und sind seit API 29 als veraltet markiert; `endCall` beendet keine Notrufe. **UNSICHER:** ob sie auf dem Gerät des Besitzers noch wirken – nur am Gerät zu klären. | https://developer.android.com/reference/android/telecom/TelecomManager |
| Laufendes Telefonat ohne Berechtigung erkennbar über `AudioManager.getMode()` (`MODE_IN_CALL`, `MODE_IN_COMMUNICATION`); `TelephonyCallback.CallStateListener` dagegen braucht READ_PHONE_STATE. | https://developer.android.com/reference/android/media/AudioManager , https://developer.android.com/reference/android/telephony/TelephonyCallback.CallStateListener |
| Antworten aus einer Benachrichtigung: `Notification.Action` mit `RemoteInput`, ausgelöst über den Benachrichtigungsdienst. | https://developer.android.com/reference/android/app/RemoteInput , https://developer.android.com/reference/android/app/Notification.Action , https://developer.android.com/reference/android/service/notification/NotificationListenerService |
| Gesten der Bedienungshilfe (`dispatchGesture`) nur mit `canPerformGestures` in der Dienst-Beschreibung. | https://developer.android.com/reference/android/accessibilityservice/AccessibilityService |
| CALL_PHONE, READ_SMS usw. setzen stillschweigend das Merkmal `android.hardware.telephony` voraus; mit `android:required="false"` abschaltbar. | https://developer.android.com/guide/topics/manifest/uses-feature-element |
| Play Store: SMS- und Anruflisten-Berechtigungen nur für die Standard-App für SMS, Telefon oder Assistent, mit Prüfung. | https://support.google.com/googleplay/android-developer/answer/10208820 |
| Play Store: „Any use of the Accessibility API that enables an app to autonomously initiate, plan, and execute actions or decisions is strictly prohibited. This does not prohibit deterministic, rule-based automation, where behavior follows a static, human-defined script“. | https://support.google.com/googleplay/android-developer/answer/10964491 |
| Play Protect: bei Apps aus anderen Quellen, die RECEIVE_SMS, READ_SMS, Benachrichtigungszugriff oder Bedienungshilfe verlangen, „Google Play Protect will automatically block the installation“ – laut Quelle in ausgewählten Märkten. **UNSICHER:** ob das am Gerät des Besitzers greift; ADB-Installation ist der schon genutzte Weg. | https://developers.google.com/android/play-protect/warning-dev-guidance , https://security.googleblog.com/2024/02/piloting-new-ways-to-protect-Android-users-from%20financial-fraud.html |
| „Eingeschränkte Einstellungen“ ab Android 13: Bedienungshilfe und Benachrichtigungszugriff einer seitlich installierten App erst nach „Eingeschränkte Einstellungen zulassen“ in den App-Infos. **UNSICHER:** die strengere Bestätigung ab Android 15 – dazu keine Erstquelle gefunden (Adresse auf source.android.com lieferte 404). | https://support.google.com/android/answer/12623953 |
| WhatsApp-Link `wa.me/<Nummer>` mit Text (schon im Bestand verwendet, nichts Neues gebaut). | https://faq.whatsapp.com/5913398998672934 |
| Österreich: (0)900, (0)901, (0)930, (0)931, (0)939 sind Mehrwertnummern, 118 Auskunftsdienste. **NICHT recherchiert:** Bereiche anderer Länder (auch Deutschland). | https://www.rtr.at/TKP/was_wir_tun/telekommunikation/anbieterservice/rufnummern/Rufnummern.en.html |

Folgerungen: (1) Wähler und SMS-Entwurf brauchen keine Berechtigung und sind Play-tauglich – sie sind die
Kundenversion. (2) Anrufliste, SMS lesen und senden sind „hard restricted“ und im Play Store nur einer Standard-App
erlaubt – sie gehören allein in die Vollversion. (3) Bedienen fremder Apps ist nach dem Wortlaut der Play-Regel nur
als feste, vom Menschen festgelegte Schrittfolge zulässig; genau so ist es entworfen, und trotzdem nur für die
Vollversion vorgesehen.

## Entwurf

**Grundsatz.** Nichts Vorhandenes wird ersetzt. Der Baustein ergänzt das, was fehlt (Telefon, SMS, Anrufliste,
Schrittfolge), als reine Daten und Prüfungen. Die Ausführung läuft später durch die vorhandene Werkzeugschicht
(`ToolRegistry`, `ToolGate`, `DeviceToolPolicy`, `DeviceToolExecutor`) – kein zweiter Planer, keine zweite Bestätigung.

**Zwei Ausgaben, leicht abtrennbar.** Die Trennung liegt an genau einer Stelle: der Manifest-Überlagerung
`app/src/vollversion/AndroidManifest.xml`. Die App erkennt zur Laufzeit am eigenen installierten Manifest, was sie
ist (voll nur, wenn alle fünf Berechtigungen und der Benachrichtigungsdienst deklariert sind) – so wie die Ansage es
für ihren Dienst schon tut. Kein eigener Code-Zweig, keine Bau-Konstante; fehlt ein Teil der Überlagerung, ist die
Installation „Kunde“ und bietet nichts Halbes an.

| Fähigkeit (vorgeschlagener Werkzeugname) | Ausgabe | Braucht | Bestätigung |
|---|---|---|---|
| Wähler mit Nummer öffnen (`phone_dial`) | Kunde | nichts | einmal |
| SMS-Entwurf in der SMS-App öffnen (`phone_sms_draft`) | Kunde | nichts | einmal |
| Direkt anrufen (`phone_call`) | Voll | CALL_PHONE | einmal je Anruf |
| Anruf annehmen oder beenden (`phone_call_control`) | Voll | ANSWER_PHONE_CALLS | einmal |
| Anrufliste lesen (`phone_call_log`) | Voll | READ_CALL_LOG | einmal; Ergebnis gilt als Inhalt |
| SMS lesen (`phone_sms_read`) | Voll | READ_SMS | einmal; Ergebnis gilt als Inhalt |
| SMS direkt senden (`phone_sms_send`) | Voll | SEND_SMS | einmal je SMS |
| Über die Antwort-Aktion einer Benachrichtigung antworten (`phone_notification_reply`) | Voll | Benachrichtigungszugriff | einmal je Antwort |
| Feste Schrittfolge in einer anderen App (`phone_app_script`) | Voll | Bedienungshilfe | einmal; **stark**, wenn der letzte Schritt nach Senden aussieht |

Bewusst **nicht** in der Überlagerung: RECEIVE_SMS (neue SMS kommen schon als Benachrichtigung an),
READ_PHONE_STATE (das laufende Telefonat ist ohne Berechtigung erkennbar), Kontakte schreiben.

**Sicherheitsregeln des Entwurfs.**

- Jede Handlung entsteht nur über eine Prüfung; ungeprüfte Daten kann niemand zu einer Handlung machen. Nichts wird
  still gekürzt oder geändert – zu lang oder unzulässig heißt Absage mit einem Satz für den Besitzer.
- Direkter Anruf und direkte SMS nie an Kurznummern (also auch keine Notrufe – die gehen laut Android ohnehin nur
  über den Wähler) und nie an Mehrwertnummern. `*` und `#` werden abgelehnt (Rufumleitungs-Codes).
- Der Bestätigungstext zeigt Nummer und ganzen Text; Namen und Texte in Protokollen sind geschwärzt (`toString()`).
- Plan: höchstens drei Schritte, davor nur Lesen, höchstens **eine** Wirkung und die am Ende. Kann ein Schritt hier
  nicht laufen (Ausgabe, Gerät, Berechtigung, Zugriff), wird der ganze Plan vor der Bestätigung abgesagt.
- Schrittfolge für fremde Apps: reine Daten, von außen aufrufbar (Antwort auf Brett 014/029(4) – das Gebiet zuhause
  liefert nur Daten). Höchstens zwölf Schritte in einer App, keine Verzweigung, keine Koordinaten. Gesperrt: eigene
  App, Einstellungen, Systemoberfläche, Play Store, Berechtigungsdialog, Paket-Installer. Kein Tippen in Passwort-,
  PIN- oder Code-Felder. Senden-artiger Druck nur als letzter Schritt und mit starker Bestätigung.
- Erkenner nach Brett 029: rein, abweisend, nirgends eingehängt. Ob aus „Schreib Anna eine SMS“ ein Entwurf (Kunde)
  oder ein direkter Versand (Voll) wird, entscheidet der Aufrufer aus der Ausgabe, nicht das Verb.

**Was in späteren Wellen dazukommt** (nichts davon ist gebaut): der Ausführer mit Android-Klassen; SMS als
Antwortkanal im Meldungs-Dialog; verpasste Anrufe als Meldung; Vorlesen und Zusammenfassen von SMS über die
vorhandene Inhalts-Einwilligung; Schrittfolgen für bestimmte Apps (WhatsApp, Facebook) als geprüfte Daten.

**Zu Brett 056 (eigene Handys über WLAN sichern, Welle 2+).** Nicht gebaut. Der Entwurf passt dazu: Eine
Companion-Sicherung wäre eine weitere Fähigkeit der Vollversion mit eigener Bestätigung je Gerät, und was sie lesen
kann, ist genau das, was die Überlagerung freigibt (Anrufliste, SMS) plus Dateien und Kontakte. Ein nicht
eingerichtetes oder gesperrtes Handy lässt sich damit nicht auslesen; das bleibt so.

## Erster Baustein (Dateien, was er kann, was noch nicht)

Zweig `claude/continuum-handy-20261218`, Commit `5d4f3e1a`, Entwurf
[#892](https://github.com/Ullmann27/device-ai/pull/892) (Draft, Basis
`integrate/continuum-command03-android-20261115`). 16 neue Dateien, 2345 Zeilen, keine vorhandene Datei geändert.

Quellen unter `app/src/main/java/at/heinz/deviceai/phone/`:

| Datei | Was sie kann |
|---|---|
| `PhoneNumber.kt` | Prüft eine gesprochene oder getippte Rufnummer (höchstens 40 Zeichen, 3 bis 15 Ziffern, international ab 7). Lehnt Buchstaben, Steuer- und unsichtbare Zeichen, `*`/`#`, Pausenzeichen und fremde Ziffern ab. Schreibweisen wie „+43 (0) 660 …“ und „0043 …“ werden auf eine Form gebracht; die eingeklammerte Null fällt nur direkt hinter der Landesvorwahl weg. Kennt Kurznummern und österreichische Mehrwertnummern. |
| `PhoneAbilities.kt` | Die neun Fähigkeiten der Tabelle oben, die Ausgabe aus dem installierten Manifest, und `status(...)`: sagt in fester Reihenfolge (Ausgabe, Gerät, Berechtigung, Zugriff), was fehlt und wo man es einschaltet. |
| `PhoneText.kt` | Prüft SMS-Text (höchstens 1000 Zeichen, 30 Zeilen), Antworttext (2000) und Anzeigenamen (60); unsichtbare und Richtungs-Zeichen werden abgelehnt. |
| `PhoneActions.kt` | Baut die geprüften Handlungen: Wähler, Direktanruf, SMS-Entwurf, SMS-Versand, Anrufliste (höchstens 50 Einträge), SMS-Eingang (höchstens 20), Anruf annehmen/beenden, Antwort auf eine Benachrichtigung, Schrittfolge. `PhoneLaunch` beschreibt die Absicht (Aktion, Adresse, Paket, Zusätze) – gleiche Felder wie `MediaLaunch` des Gebiets medien. |
| `PhoneAppScript.kt` | Feste Schrittfolge für eine fremde App mit allen Sperren aus dem Entwurf; übersetzt jeden Schritt in den vorhandenen `NodeActionRequest`. |
| `PhonePlan.kt` | Handlungsplan mit stärkster Bestätigungsstufe, Offenlegung und einem Text, der jeden Schritt vollständig zeigt. |
| `PhoneWishes.kt` | Erkenner `parse(Text, Name des Assistenten) -> PhoneWish | null` für: Anrufliste („Zeig mir die verpassten Anrufe“, „Wer hat angerufen?“), SMS lesen („Lies mir die neuen SMS vor“), SMS schreiben („Schreib Anna eine SMS: Komme später“, „Schick eine SMS an 0660 …, dass ich später komme“, „SMS an Anna: …“), Anruf annehmen/beenden („Geh ran“, „Leg auf“ – nur als ganze Äußerung, keine Frage). |

Entwurf der Überlagerung: `app/src/vollversion/AndroidManifest.xml`.

Tests unter `app/src/test/java/at/heinz/deviceai/phone/`: `PhoneNumberTest`, `PhoneTextTest`, `PhoneAbilitiesTest`,
`PhoneAppScriptTest`, `PhoneActionsTest`, `PhonePlanTest`, `PhoneWishesTest`, `PhoneOverlayManifestTest`.

**Was er noch nicht kann – ehrlich:**

- Er ruft niemanden an, sendet nichts, liest keine Anrufliste und keine SMS, bedient keine App. Es gibt keinen
  Ausführer und keine Zeile Android-Code. Kein Werkzeug ist eingetragen, der Erkenner ist nirgends eingehängt.
- Die Überlagerung wird von keinem Bau gelesen. Es gibt deshalb heute keine Vollversion mit diesen Fähigkeiten.
- Vom ursprünglichen Vorschlag nicht gebaut: die Unterbrechungs-Regel (ist Bestand), WhatsApp (ist Bestand), Musik
  (Gebiet medien, Brett 036).
- Der Erkenner versteht nur die aufgezählten Formen. „Schreib eine SMS: Hallo“ ohne Empfänger, „Schick die letzte
  SMS an Anna weiter“ oder ein Wunsch mitten in einem längeren Satz werden abgewiesen (dann sind die anderen Spuren
  dran). Bei „Schreib <Wort> eine SMS …“ gilt als Empfänger, was dort steht, außer Wörtern, die nie ein Name sind –
  ob es eine Person ist, entscheiden danach die Kontakte und die Bestätigung des Besitzers.
- Die Zahl der SMS-Teile wird nicht geschätzt; das kann erst `SmsManager.divideMessage` am Gerät.
- Mehrwertnummern nur für Österreich.

## Prüfung (Befehl, wörtliche Ergebniszeile; was nicht geprüft wurde)

Befehl (Hintergrund, Ausgabe nach `/home/user/wt/handy/lauf-5.out`):

    /home/user/continuum-raum/docs/handoff/raum/bauen.sh /home/user/wt/handy /home/user/wt/handy/meine-tests.txt \
      'at.heinz.deviceai.phone.PhoneNumberTest' 'at.heinz.deviceai.phone.PhoneTextTest' \
      'at.heinz.deviceai.phone.PhoneAbilitiesTest' 'at.heinz.deviceai.phone.PhoneAppScriptTest' \
      'at.heinz.deviceai.phone.PhoneActionsTest' 'at.heinz.deviceai.phone.PhonePlanTest' \
      'at.heinz.deviceai.phone.PhoneWishesTest' 'at.heinz.deviceai.phone.PhoneOverlayManifestTest'

Letzter Lauf, 18.12.2026 11:27 UTC, auf genau dem Dateistand des Commits `5d4f3e1a` (Prüfsummen vor und nach dem Lauf
gleich), wörtlich:

    ERGEBNIS tests=87 failures=0 errors=0 skipped=0
    gradle rc=0

Je Klasse: PhoneNumberTest 11, PhoneTextTest 9, PhoneAbilitiesTest 11, PhoneAppScriptTest 13, PhoneActionsTest 13,
PhonePlanTest 9, PhoneWishesTest 16, PhoneOverlayManifestTest 5.

Verlauf der Läufe: Lauf 1 nur `PhoneNumberTest` (11, grün). Lauf 2 alle acht Klassen: **rot**,
`ERGEBNIS tests=87 failures=1 errors=0 skipped=0` – mein Test hatte falsch vorausgesagt, wie der vorhandene
`OwnerComputerIntentParser` auf „Schick … per SMS …“ antwortet (er kennt „schicke“, nicht „schick“); der Test wurde
an das wirkliche Verhalten angepasst, der vorhandene Code nicht berührt. Läufe 3, 4 und 5 grün (87/0/0/0); zwischen
3 und 5 wurden Rufnummern-Prüfung und Erkenner noch verschärft und um Fälle ergänzt.

Was die Tests abdecken: jede Schranke am Grenzwert und eins darüber; feindliche Eingaben (Steuerzeichen,
Richtungs-Umkehr, Nullbreite, halbe Ersatzzeichen, fremde Ziffern, MMI-Codes, Listen mit 100 000 Einträgen, Texte
mit einer Million Zeichen); Schwärzung in `toString()`; die Sätze der Nachbarspuren (WhatsApp, Mail, „Ruf Anna an“,
Musik, Fernseher, Lautstärke, App öffnen, Meldung vorlesen) als Gegenbeispiele des Erkenners, zusätzlich gegen die
drei vorhandenen Erkenner gehalten; die Überlagerung als XML gegen die Fähigkeitenliste und gegen das Hauptmanifest.

**Nicht geprüft:**

- Nichts auf einem Gerät. Kein Anruf, keine SMS, keine Anrufliste, keine Bedienung – dafür gibt es noch keinen Code.
- Kein Bau mit der Überlagerung, kein Manifest-Merge, kein Lint, keine APK. Ob AGP neben `notificationAccess` eine
  zweite `manifest.srcFile`-Zuweisung annimmt, ist ungeprüft; deshalb enthält die Überlagerung den Dienst selbst und
  die beiden Schalter schließen sich aus.
- Play Protect, „hard restricted“ und „eingeschränkte Einstellungen“ am Gerät des Besitzers bei ADB-Installation.
- Ob die veralteten `TelecomManager`-Aufrufe am Zielgerät wirken.
- Der Erkenner gegen echte Sprach-Mitschnitte und gegen die neuen Erkenner der anderen Gebiete (zuhause, medien,
  auto, verstehen) – nur gegen deren auf dem Brett genannte Beispielsätze.
- Die Zeilennummern der Anschlussstellen gelten für den Stand bb3870a1, nicht für den Zweig des Koordinators.

## Anschlussstellen in gemeinsamen Dateien (Datei, Stelle, Code, Grund)

Ich habe keine dieser Dateien geändert. Zeilen: Stand bb3870a1.

1. **`app/build.gradle.kts`, nach 270–275.** Grund: Die Überlagerung in den Bau der Vollversion nehmen.

       val continuumVollversion = providers.gradleProperty("continuumVollversion").orNull == "true"
       require(!(continuumVollversion && providers.gradleProperty("continuumNotificationAccess").orNull == "true")) {
           "continuumVollversion enthält den Benachrichtigungsdienst schon; nicht beide Schalter setzen."
       }
       if (continuumVollversion) for (buildType in listOf("debug", "release"))
           sourceSets.getByName(buildType).manifest.srcFile("src/vollversion/AndroidManifest.xml")

   Ungebaut und ungeprüft. `NormalInstallManifestTest` bleibt unverändert gültig, weil das Hauptmanifest unberührt
   bleibt.
2. **`ToolRegistry.kt`, nach Zeile 110/111.** Grund: die neun Werkzeuge aus der Tabelle im Entwurf. Vorschlag:
   `ToolSpec("phone_dial", "Wähler öffnen", …, Risk.CONFIRM, required = setOf("number"))`, entsprechend
   `phone_sms_draft` (`number`, `text`), `phone_call` (`number`), `phone_call_control` (`command`), `phone_call_log`
   (optional `filter`, `limit`), `phone_sms_read` (optional `limit`), `phone_sms_send` (`number`, `text`),
   `phone_notification_reply` (`key`, `text`), `phone_app_script` (`packageOrName`, `name`, `text`). Risikoklasse je
   Werkzeug aus `PhoneAbility.confirmation.risk`. Neue Argumentnamen in `ArgSchema.forArgument` (`:69-87`):
   `"number" -> Text(40)`, `"command" -> Text(16)`, `"key" -> Text(300)`. `surface`: Vorschlag
   `LARGE_CONTEXT_MODEL`, damit die Erklärung für das Gerätemodell bei 30 Werkzeugen und in ihrer Byte-Grenze bleibt.
   **Dazu gehören die Tests, die den Bestand festschreiben:** `devicetools/DeviceToolGateTest.kt:50` (43 Werkzeuge)
   und `:124-125` (30 Werkzeuge, Byte-Grenze), `ConsequentialActionApprovalTest.kt:13-24` (Beispielwert je
   Pflichtargument), `ui/JarvisActionScenesTest.kt:12-13` mit `ui/JarvisActionScenes.kt:85-99` (jedes Werkzeug
   braucht eine Szenenart).
3. **`devicetools/DeviceToolPolicy.kt:55-73`.** Grund: Einstufung. `phone_call_log` und `phone_sms_read` in die
   Menge `content` (`:73`), damit die vorhandene Inhalts-Einwilligung gilt; Absage vor der Bestätigung über
   `PhoneAbilities.status(PhoneAbilities.byTool(name)!!, installation)`.
4. **`DeviceToolExecutor.kt:130`.** Grund: Ausführung (Welle 2). `if (call.name.startsWith("phone_"))` an einen
   neuen Ausführer im Paket `phone/` geben, den ich liefere: `PhoneActions.*` prüft, danach `ContentResolver`
   (Anrufliste, SMS), `SmsManager`, `TelecomManager` oder ein Intent aus `PhoneLaunch` nach `resolveActivity`.
5. **`devicetools/DeviceToolAccess.kt:105-124` (`confirmationText`).** Grund: Der Besitzer soll genau den geprüften
   Text sehen – `PhoneAction.summary` bzw. `PhonePlan.summary`.
6. **`AgentActivity.kt:13631` (`quiet()`).** Grund: Während eines Telefonats nicht hineinsprechen. Zusatz
   `&& audioManager.mode == AudioManager.MODE_NORMAL` (keine Berechtigung nötig). Der Zeitpunkt sonst gehört dem
   Gebiet stimme (Brett 037/042).
7. **`AgentActivity.kt`, Weiche vor dem Modell (bei 7919, 8311, 8641).** Grund: Erkenner einhängen.
   `PhoneWishes.parse(text, assistantName)` **vor** `OwnerComputerIntentParser.parse` (`:7919`), weil dieser
   „schreib/sende/schicke … per SMS …“ sonst als eigene, nicht angeschlossene Nachricht beantwortet; **nach** dem
   Meldungs-Dialog, solange dieser eine Frage offen hat. Reihenfolge der Weiche insgesamt: Gebiet verstehen (Brett 058).
8. **`notifications/IncomingMessageDialogue.kt:612-616`.** Grund: SMS als Antwortkanal neben WhatsApp und Gmail;
   verpasste Anrufe als weitere Quelle der Meldungen.
9. **`cognitive/LiveComputerActions.kt:173` (`SendApproval.SEND_TOOLS`, heute leer)** müsste `phone_app_script`
   enthalten (Argumente `packageOrName`, `text`), sonst kann eine Schrittfolge mit Senden-Schritt nie freigegeben
   werden. **`cognitive/VerifiedNodeClick.kt:13`** klickt nur nach Beschriftung; ein Druck nach View-Kennung, den
   `PhoneAppTarget.viewId` beschreibt, braucht dort eine Erweiterung.
10. **Gemeinsamer Ausführer für Absichten.** `PhoneLaunch` und `MediaLaunch` (medien) haben dieselben Felder; ein
    Ausführer mit `resolveActivity`-Prüfung genügt für beide.
11. **`res/xml/continuum_screen_observation.xml`.** `canPerformGestures` nur, wenn Besitzer und Koordinator Gesten
    wollen; der Baustein braucht sie nicht.
12. **Füllen von `PhoneInstallation`** in der App: `PackageManager.getPackageInfo(..., GET_PERMISSIONS | GET_SERVICES)`
    (deklarierte und erteilte Berechtigungen, Dienst), Einstellungen (Bedienungshilfe, Benachrichtigungszugriff),
    `hasSystemFeature(FEATURE_TELEPHONY)`.
13. **Empfänger und Länge.** `PhoneWish.SmsWrite.unsplit` an den vorhandenen
    `OwnerSendRecipientResolver.split(unsplit, names)`, Namen an den vorhandenen Kontakt-Auflöser; Zahl der SMS-Teile
    über `SmsManager.divideMessage` in den Bestätigungstext.

## Berechtigungen, Bibliotheken, Lizenzen, Kosten

- **Neue Berechtigungen (Meldung nach Regel 5), nur in der Überlagerung, nie im Hauptmanifest:**
  `android.permission.CALL_PHONE`, `ANSWER_PHONE_CALLS`, `READ_CALL_LOG`, `READ_SMS`, `SEND_SMS`. Alle fünf
  „dangerous“ (der Besitzer erteilt sie einzeln); READ_CALL_LOG, READ_SMS und SEND_SMS laut Android-Referenz
  zusätzlich „hard restricted“. Dazu `<uses-feature android:name="android.hardware.telephony"
  android:required="false"/>` und die Deklaration des vorhandenen Dienstes `ContinuumNotificationListener`.
  Sonderzugriffe, die der Besitzer selbst in den Einstellungen einschaltet: Benachrichtigungszugriff, Bedienungshilfe.
- **Bibliotheken:** keine neue. **Schriften, Modelle, fremde Quellen:** keine.
- **Lizenzen:** nichts Fremdes übernommen; nur Android-Schnittstellen laut Referenz.
- **Kosten:** keine für den Bau. Im Betrieb kosten direkte Anrufe und SMS, was der Tarif des Besitzers verlangt;
  Mehrwertnummern sind für direkte Anrufe und SMS gesperrt.
- **Veröffentlichung:** Eine App mit dieser Überlagerung ist nach den Play-Regeln nicht veröffentlichbar (SMS und
  Anrufliste nur für Standard-Apps). Die Kundenversion enthält davon nichts.

## Rückfragen und offene Entscheidungen des Besitzers

**Entscheidungen des Besitzers:**

1. Umfang der Vollversion: So wie gebaut (Direktanruf, Anruf annehmen/beenden, Anrufliste, SMS lesen, SMS senden,
   Antwort aus der Benachrichtigung, feste Schrittfolgen)? Bewusst weggelassen: RECEIVE_SMS, READ_PHONE_STATE,
   Kontakte schreiben.
2. Bestätigung bei Anruf und SMS: jedes Mal ein Ja (so gebaut) – oder für bestimmte Kontakte eine stehende Freigabe
   wie beim vorhandenen Senden (dort 30 je Tag)?
3. Gilt ein gesprochenes „Geh ran“ oder „Leg auf“ selbst schon als Bestätigung? Eine zweite Frage, während es
   klingelt, wäre unpraktisch; ohne sie kann ein falsch verstandenes Wort ein Gespräch beenden.
4. Dürfen Anrufliste und SMS-Inhalte an das Cloud-Modell gehen, hinter der vorhandenen Inhalts-Einwilligung – oder
   bleiben sie grundsätzlich am Gerät?
5. Installation der Vollversion dauerhaft per ADB? Play Protect und „hard restricted“ können eine Installation aus
   einer Datei behindern; am Gerät nicht geprüft.
6. Kundenversion: Wähler und SMS-Entwurf genügen? Als Standard-Assistent könnte sie im Play Store SMS und
   Anrufliste beantragen (mit Prüfung durch Google) – gewünscht?
7. Schrittfolgen: Sollen auch Knöpfe ohne Beschriftung bedient werden (braucht Gesten, `canPerformGestures`)?
8. Mehrwertnummern: nur Österreich bekannt. Reicht das, oder Deutschland und weitere Länder ergänzen?
9. Zu Brett 056 (eigene Handys sichern): Soll die Companion-Sicherung ins Gebiet handy (Vollversion) – und welche
   Daten zuerst (Fotos, Kontakte, SMS, Anrufliste, Dateien)?

**Rückfragen an andere Gebiete (auch auf dem Brett):**

- **koordinator:** Schalter und Manifest-Merge (Anschluss 1) – ein eigener Schalter `continuumVollversion`, der den
  Dienst mitbringt, oder soll die Vollversion `notificationAccess` voraussetzen? Paketname der Kundenversion?
- **verstehen:** Reihenfolge der Weiche – `PhoneWishes` vor `OwnerComputerIntentParser` (Überschneidung „… per SMS …“).
- **stimme:** Zusatz „kein Telefonat läuft“ in `quiet()` (Anschluss 6) – dort oder in eurem `DialogFlow.mayAnnounce`?
- **computer:** Erweiterung von `VerifiedNodeClick` um die View-Kennung und `SEND_TOOLS` (Anschluss 9) – wer baut sie?
- **zuhause, medien:** Reicht euch `PhoneAppScripts.checked(packageName, title, steps)` in dieser Form (Brett 036)?

## Anschluss Welle 3

Zweig `claude/continuum-anschluss-handy-20261218` (Basis e4ce6e93), Commits 1219cbc5, b8cfbc2f, 59f730a8, 7d985faa;
Entwurfs-PR https://github.com/Ullmann27/device-ai/pull/900 gegen `claude/continuum-apk-integration-20261218`.

**Gebaut (in der App angeschlossen):**

- `phone/OwnerPhoneLane.kt`, Spur PHONE. Registriert mit der einen Zeile
  `add(at.heinz.deviceai.phone.OwnerPhoneLane(host))` in `lanes/OwnerAreaRegistry.kt`. Läuft vor dem Modell, nach
  Briefing („Ruf Anna an“ bleibt dort) und Senden (WhatsApp, Mail), vor dem Computer-Weg.
- Wählen („Wähl 0660 1234567“, „Wähl die Nummer von Anna“):
  - Namen löst der vorhandene `OwnerSendRecipientResolver.dial` auf; bei mehreren Treffern fragt die Spur zurück.
  - Kunde: Die Wähltastatur öffnet sich (ACTION_DIAL).
  - Vollversion: Die Spur fragt „Soll ich … jetzt direkt anrufen?“ und ruft erst nach einem Ja an (ACTION_CALL).
  - Kurznummern, Notrufe und Mehrwertnummern öffnen immer nur die Wähltastatur.
- SMS schreiben:
  - Fehlen Empfänger oder Text, fragt die Spur nach.
  - Kunde: Ein Entwurf öffnet sich (ACTION_SENDTO smsto:).
  - Vollversion: Die Frage zeigt Empfänger, Nummer, den ganzen Text und die Zahl der Teile. Erst nach einem Ja
    sendet SmsManager. Die Spur meldet je Teil, was Android zurückgibt: gesendet, einen Grund, oder nach 90 s, dass
    nichts gemeldet wurde.
  - Kurz- und Mehrwertnummern bekommen nur einen Entwurf.
  - Eine gespeicherte Nummer mit `*` oder `#` lehnt die Spur ab; sie bereinigt sie nicht.
- Anrufliste und SMS lesen:
  - Kunde: Die Spur öffnet die Anrufliste der Telefon-App bzw. die SMS-App.
  - Vollversion: Sie liest mit READ_CALL_LOG (höchstens 10 Einträge) und READ_SMS (höchstens 5) und antwortet über
    das neue `OwnerAreaHost.replyPrivate`. Das wird nicht gespeichert, nur mit der Gerätestimme gesprochen und kommt
    nicht in den Modellkontext. SMS-Texte merkt sich zusätzlich `DeviceLocalOnlyText`.
- Annehmen und Auflegen:
  - Den Gesprächszustand liest die Spur aus `AudioManager.getMode()`, ohne Berechtigung.
  - Ohne Gespräch heißt es „Gerade läuft kein Telefonat, und es klingelt auch nichts.“
  - Vollversion: Die Spur fragt vorher (Entscheidung 3 offen), prüft den Zustand vor der Ausführung erneut und
    sieht nach 2,5 s nach, ob es noch klingelt.
- Berechtigungen fragt die Spur zur Laufzeit über `host.requestPermissions` an. Bei einer Absage nennt sie den Weg in
  die Einstellungen, auch „Eingeschränkte Einstellungen zulassen“.
- Die Ausgabe (Kunde oder Vollversion) folgt aus dem installierten Manifest (`PhoneInstallation.edition`).
- Schalter `-PcontinuumVollversion=true` in `app/build.gradle.kts`:
  - Er mischt `src/vollversion/AndroidManifest.xml` in debug und release.
  - Er nimmt nur `true` oder `false` an.
  - Er ist nie zusammen mit `continuumNotificationAccess` erlaubt.
  - Signatur-Schalter und `continuumLocalRenderUnsigned` bleiben unberührt; der Release-Overlay greift auch bei
    assembleRelease.

**Getestet:** `bauen.sh` mit `at.heinz.deviceai.phone.*`, `lanes.OwnerAreaLanesTest`,
`notifications.NormalInstallManifestTest`, `sending.OwnerSendBoundaryTest` auf Commit 7d985faa:

    ERGEBNIS tests=150 failures=0 errors=0 skipped=0
    gradle rc=0

Neue und erweiterte Tests:

- Neu ist `OwnerPhoneLaneTest` (34 Tests, Fake-Host und Fake-Telefon). Er deckt ab:
  - jede Frage mit Ja und mit Nein;
  - abgelaufene Fragen und Sitzungswechsel;
  - verspätete Ergebnisse alter Aufträge;
  - Kurz- und Mehrwertnummern;
  - Adressbuch (mehrdeutig, nicht gefunden, kein Zugriff, Steuercode);
  - Absage einer Berechtigung;
  - Gerät ohne Telefonie;
  - Gesprächszustände;
  - SMS-Ergebnis;
  - Nachbarsätze als Gegenbeispiele;
  - die Registry.
- Neu ist `PhoneReadoutsTest`.
- `PhoneWishesTest` prüft zusätzlich Wählen, die Antwort auf die Empfängerfrage und die Erkenner von Briefing,
  Senden, Computer, Zuhause, Medien, Figur, Welt-Blick und Auftragsplaner.
- `NormalInstallManifestTest` und `PhoneOverlayManifestTest` prüfen den Schalter.

**Nicht geprüft:**

- Nichts davon lief auf dem Gerät. Offen ist dort:
  - `getMode()` beim Klingeln;
  - die veralteten `TelecomManager.acceptRingingCall` und `endCall`;
  - ob die „hard restricted“ Berechtigungen ohne Store erteilt werden können;
  - Play Protect;
  - Dual-SIM (es sendet die Standard-SIM);
  - das Öffnen der Anrufliste über ACTION_VIEW mit CONTENT_TYPE bei Samsung.
- Lint (NewApi) und assembleDebug/assembleRelease liefen nicht, auch kein Bau mit `-PcontinuumVollversion=true`.
- Ob Erkenner vor der Weiche (ownerTalk, ownerDocumentDesk, Meldungs-Dialog) einen dieser Sätze nehmen, ist nicht
  getestet.
- Ein Empfänger für die SMS-Meldung bleibt beim App-Kontext registriert, wenn die Activity vor Ablauf der 90 s
  endet; er wird dann erst mit dem Prozess entfernt.

**Geteilte Dateien:**

- `lanes/OwnerAreaHost.kt`: `replyPrivate` mit Standard `reply`.
- `AgentActivity.kt`: Override im OwnerAreaAdapter. Die Zeile ist FOREIGN, wird nicht gespeichert und nur von der
  Gerätestimme gesprochen; in den Kontext kommt nur die Anfrage mit festem Etikett.
- `lanes/OwnerAreaRegistry.kt`: die eine Zeile.
- `app/build.gradle.kts`: der Schalter.
- `NormalInstallManifestTest.kt`: ein Test.

Kein ToolRegistry- oder DeviceToolPolicy-Eintrag. Keine neue Berechtigung im Hauptmanifest, keine neue Bibliothek.

**Offene Entscheidungen:**

- Die Entscheidungen 1–9 oben bleiben offen.
  - Entscheidung 3 (Annehmen/Auflegen) ist so gebaut, dass vorher gefragt wird.
  - Entscheidung 4 (Inhalte an die Cloud) ist so gebaut, dass sie nur am Gerät bleiben.
- Neu:
  - (a) „Ruf Anna direkt an“ liest das Briefing als Namen „Anna direkt“. Den Direktanruf gibt es nur über „Wähl …“.
    Soll das Briefing in der Vollversion fragen und direkt anrufen?
  - (b) Vorschlag `quiet()` (Anschluss 6): Während `PhoneCallStates.of(audioManager.mode)` nicht IDLE ist, nicht
    sprechen. Das gehört dem Gebiet stimme bzw. dem koordinator und ist nicht gebaut.
  - (c) ToolRegistry-Vorschlag: `phone_dial`, `phone_sms_draft`, `phone_call`, `phone_call_control`,
    `phone_call_log`, `phone_sms_read`, `phone_sms_send`. Risiko aus `PhoneAbility.confirmation.risk`;
    `phone_call_log` und `phone_sms_read` in die Inhaltsmenge der DeviceToolPolicy. Nur als Vorschlag.

### Gegenpruefung

Prüfer `pruefung-handy`, 18.12.2026. Stand vorher 7d985faa, nachher **28bcdc1c** (gepusht auf denselben Zweig, PR #900;
Commits 5ef496d6, d0ccbe5d, 41692a6a, 28bcdc1c). Behebungen nur in `phone/` und den Telefon-Tests; keine geteilte Datei,
keine ToolRegistry, keine Signatur.

**Angeschlossen – Kette selbst verfolgt:** Satz → `sendCurrentInput` → `ownerAreaLanes.serve` (offene Frage der Spur)
bzw. `ownerAreaLanes.handle` (nach Senden und Briefing, vor dem Computer-Weg) → Zeile in `OwnerAreaRegistry` →
`OwnerPhoneLane` → `AndroidPhoneDevice` (`host.launch`, SmsManager, TelecomManager, Content-Provider) → Antwort über
`reply`, `replyPrivate` oder `say`. Adressbuch, Anrufliste und SMS werden über `runJob` auf der Arbeitsspur gelesen,
das Ergebnis kommt auf dem UI-Thread zurück; Intents, Laufzeitfrage und Sende-Empfänger laufen auf dem UI-Thread.
Paket-Sichtbarkeit über `QUERY_ALL_PACKAGES`; READ_CONTACTS steht im Hauptmanifest, die fünf gefährlichen
Berechtigungen nur im Overlay.

**Bericht des Erbauers – bestätigt:**

- 150 Tests grün auf 7d985faa (eigener Lauf, s. u.).
- Registry-Zeile und Reihenfolge; „Ruf Anna an“ bleibt beim Briefing.
- Frage vor jeder Wirkung nach außen; Kurz- und Mehrwertnummern bekommen nur Wähltastatur oder Entwurf.
- Lese-Ergebnisse nur über `replyPrivate` (FOREIGN, nicht gespeichert, Gerätestimme, im Kontext nur die Anfrage mit
  festem Etikett, `DeviceLocalOnlyText`). Kein Netz, keine ToolRegistry. NewApi von Hand: alles über API 26 abgesichert.
- Schalter selbst geprüft (Gradle unter der Bau-Sperre):
  - `-PcontinuumVollversion=yes` → rc=1, „continuumVollversion must be true or false.“
  - zusammen mit `-PcontinuumNotificationAccess=true` → rc=1, „continuumVollversion already contains the notification
    listener; set only one of the two switches.“
  - `:app:processDebugMainManifest -PcontinuumVollversion=true` → das gemischte Manifest enthält CALL_PHONE,
    ANSWER_PHONE_CALLS, READ_CALL_LOG, READ_SMS, SEND_SMS, READ_CONTACTS und den Listener; ohne Schalter keine der fünf
    und keinen Listener, READ_CONTACTS bleibt.

**Eingeschränkt:** Der Bericht war ehrlich, aber unvollständig. Seine Punkte „Erkenner vor der Weiche nicht getestet“
und „Empfänger bleibt nach dem Schließen registriert“ sind jetzt geprüft bzw. behoben; Mangel 1 und 2 nannte er nicht.

**Mängel** – jeder zuerst mit einem neuen Test am alten Spur-Code rot belegt (`ERGEBNIS tests=41 failures=3 errors=0
skipped=0`, `gradle rc=1`, nur OwnerPhoneLaneTest und PhoneLaneRouteTest, genau die drei neuen Spur-Tests rot), dann
behoben:

1. **mittel – offene Frage nicht an den Zug gebunden** (5ef496d6). „Soll ich … anrufen / die SMS senden / den Anruf
   annehmen?“ galt 120 s lang, auch wenn ein früherer Weg den nächsten Zug genommen hatte (Fähigkeiten, Routine,
   eingehende Nachricht, Frage einer anderen Spur über `ownerOpenQuestions`). Ein späteres „Ja“, das etwas anderem
   galt, hätte angerufen, gesendet oder abgenommen. Briefing, Mail, Dokumenten-Tisch und Meldungs-Dialog binden ihre
   Frage an `ownerTurn`; jetzt auch die Telefon-Spur. Der Test-Host zählt den Zug beim Übernehmen wie die Activity.
   Test `aTurnAnEarlierLaneTookEndsTheQuestionSoALaterYesDoesNothing` (mit der Kette Empfänger → Auswahl → Text → Ja).
2. **gering – Empfänger-Antwort schluckte Aufträge** (d0ccbe5d). Auf „An wen soll die SMS gehen?“ wurden „Starte
   YouTube“, „Fass das zusammen“ oder „Sag Hallo“ als Name gesucht („finde ich niemanden“); der Auftrag ging verloren.
   Jetzt `OwnerSendIntentParser.addressesContinuum` wie in der Senden-Spur. Test `anOrderOrQuestionToContinuumIsNoRecipient`.
3. **gering – SMS-Meldung nach dem Schließen** (41692a6a). Die 90 s Wartezeit lief über `host.afterMillis`, das nach dem
   Schließen der Activity nichts mehr ausführt: der Empfänger am App-Kontext blieb bis zum Prozessende, `say` hätte
   einen geschlossenen Bildschirm erreicht, `registerReceiver` stand außerhalb des try (Absturz auf dem UI-Thread
   möglich). Jetzt räumt ein Handler am Main-Looper ab (bei früherer Meldung entfernt), die Meldung geht über
   `host.later`, ohne Empfänger wird nichts gesendet und das ehrlich gesagt. Test
   `aReportAfterTheScreenIsGoneReachesNoClosedScreen`.
4. **Gegenbeispiele** (28bcdc1c), neuer `PhoneLaneRouteTest`: Stimme, Korrektur und Unterbrechung, Geräte-, Cloud- und
   Internet-Befehle, Meldungs-Befehle, Vorlese-Angebot, Fähigkeiten, Rollen-Schutz, Chef-Status, Routinen,
   Systemdiagnose, Gesprächston, Name, Gruß, Initiative, gemeinsame Arbeit, Smalltalk und Dokumenten-Tisch nehmen
   keinen Telefon-Auftrag und keine Antwort der Spur. Der Bot-Adress-Umweg („Jarvis, leg auf“, „Ja, ruf an“, „Schreib
   Anna eine SMS: …“) wählt nie einen Bot und gibt den Satz unverändert und ohne Zugzählung zurück (`routeBotInput` →
   `sendCurrentInput(botRoutingChecked = true)`).

**Offen, nicht behoben:**

- gering (Besitzer): Vollversion, CALL_PHONE oder SEND_SMS abgelehnt → „Ausgeführt habe ich nichts.“ Ausweichen auf
  Wähltastatur bzw. Entwurf wäre hilfreicher; das ändert Verhalten und braucht eine Entscheidung.
- gering: Mehrwertnummern kennt `PhoneNumbers` nur für Österreich (Entscheidung 8).
- Koordinator (geteilte Datei, nicht geändert):
  - Scheitert die Bot-Suche in `routeBotInput`, kommt nur der Toast „Bot-Zuordnung unklar …“ und der Satz ist weg;
    das betrifft jede Spur.
  - `ownerAreaLanes.reset()` ruft die Activity nie auf. Die Telefon-Spur deckt den Sitzungswechsel selbst ab.
  - `interceptIncomingMessages` und `quiet()` kennen Fragen der Gebiets-Spuren nicht. Für die Telefon-Spur deckt das
    „?“-Fenster (120 s, gleicher Zug) das ab.
- Die Bestätigungsfrage mit Name, Nummer und SMS-Text geht den normalen Antwortweg (gespeichert, Cloud-Stimme
  möglich), wie in der Senden-Spur; privat sind nur die Lese-Ergebnisse.

**Prüfläufe** (`bauen.sh /home/user/wt/a-handy <liste> 'at.heinz.deviceai.phone.*'
'at.heinz.deviceai.lanes.OwnerAreaLanesTest' 'at.heinz.deviceai.notifications.NormalInstallManifestTest'
'at.heinz.deviceai.sending.OwnerSendBoundaryTest'`; Liste = `meine-tests.txt`, dort jetzt auch `PhoneLaneRouteTest.kt`):

    vorher 7d985faa:  ERGEBNIS tests=150 failures=0 errors=0 skipped=0   gradle rc=0
    nachher 28bcdc1c: ERGEBNIS tests=157 failures=0 errors=0 skipped=0   gradle rc=0

`check-visual-source.mjs` war nicht nötig (keine Bühnen- oder Web-Datei). **Nicht geprüft:** Gerät (`getMode()` beim
Klingeln, `acceptRingingCall`/`endCall`, Erteilen der „hard restricted“ Berechtigungen ohne Store, Sendemeldung mit
FLAG_IMMUTABLE, Dual-SIM, Anrufliste bei Samsung), Lint, assembleDebug/assembleRelease, Release-Manifest mit Schalter
(nur gelesen). Die Zwischen-Commits wurden nicht einzeln gebaut, nur der Endstand.
