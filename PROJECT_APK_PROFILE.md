# APK-Projektprofil: CONTINUUM / Device AI

Stand: 30.11.2026. Zusammen mit dem [gemeinsamen APK-Produktions- und Auslieferungsstandard](docs/APK_PRODUCTION_AND_DELIVERY.md) und den vollständigen Schutz- und Qualitätsregeln des aktiven Produktzweigs lesen.

## Quelle und richtiger Einstieg

Dieser PR richtet sich an den unten genannten aktiven Produktzweig. Er bleibt
unzusammengeführt; die aktive Quellrevision und vorhandene Kandidatenpins werden
nicht verschoben. Die separate Dokumentationsübernahme in `main` ersetzt diesen
aktuellen Produktstand nicht.

- GitHub: https://github.com/Ullmann27/device-ai
- GitLab-Quellen: https://gitlab.com/continuum-devicce-ai-group1/device-ai (88341387) und https://gitlab.com/continuum-devicce-ai-group/device-ai (88344346). Repository-Identitäten und abweichende Historien getrennt sichern; vor jedem konkreten Abnahmelauf die im Produktstand erlaubte Zuordnung prüfen.
- Geprüfter aktiver Arbeitszweig: `integrate/continuum-command03-android-20261115`, Kopf `bb3870a1373931c007389d41a5365265c56b31c4`.
- `main` stand vor der separaten Dokumentationsübernahme in main auf `44bdd0a64c8a03ef5650483b1f05413e101b9396` und repräsentierte einen historischen Workflowstand. Er ist kein automatischer Ersatz für den aktuellen Produktzweig.
- Dieser Dokumentations-PR führt keine Produktänderungen zusammen und bewegt keinen gepinnten aktiven Kandidaten. Vor weiterer Arbeit aktuelle Branchköpfe, veröffentlichte APKs und tatsächliche Geräteversion erneut prüfen.

## Bestehendes Bau- und Signierprofil

Der vorhandene [Workflow `continuum-einfach-apk.yml`](https://github.com/Ullmann27/device-ai/blob/bb3870a1373931c007389d41a5365265c56b31c4/.github/workflows/continuum-einfach-apk.yml) enthält den tatsächlichen Android-/Gradle-Bau, Quellbindung, ARM64- und Paketprüfung, gesonderte Originalsignierung, Signaturprüfung und Release-Ausgabe. Vor einem späteren Build seine aktuelle Fassung und alle zugehörigen Pflichtprüfungen lesen; diese Dokumentation löst ihn nicht aus.

Paketkennung: `at.heinz.deviceai.continuumlocal`. Der Originalsignierer bleibt im bestehenden geschützten Environment bzw. autorisierten Originalhost. Zertifikat-SHA-256: `6354e91dc0ca8df9173885f32402fd817f46e798f369206d4fd710ff3d03ee23`. Schlüssel, Passwörter oder Secretwerte niemals öffentlich ausgeben, in Protokolle schreiben oder im Repository speichern. Autorisierte verschlüsselte Sicherungen bleiben erlaubt. Eine neue Downloadplattform benötigt keine neue APK-Signatur.

Ein künstlicher neuer manueller Schlüssel-/Freigabeworteingabeschritt wird nicht als Routine eingeführt. Tatsächlicher Environment-/Branchschutz und die maßgeblichen Qualitäts- und Signaturgates bleiben bestehen.

## Vorhandene Referenz und ehrlicher Status

Die bekannte Code73-Veröffentlichung ist ein eigener historischer Kandidat: [Release `continuum-einfach-code73-44549818595`](https://github.com/Ullmann27/device-ai/releases/tag/continuum-einfach-code73-44549818595), Quellcommit `5f7ccf298460e23c3786dee61215adb757ef4869`. Sie darf nicht als Bau des neueren Arbeitskopfs `bb3870a...` ausgegeben werden. Verfügbarkeit, Originalbytes, SHA-256 und Signatur vor einer erneuten Auslieferung vollständig prüfen.

Der ursprüngliche Render-Host `continuum-owner-v23-release-preflight.onrender.com` war bei der Bestandsaufnahme an einen älteren Stand gebunden. Seine Existenz beweist keinen aktuellen CONTINUUM-Bau. Keine historische APK über einen neueren Stand installieren oder einen vorbereiteten Adapter als ausgeführt bezeichnen.

Durch diesen Dokumentationsauftrag wurde keine neue CONTINUUM-APK gebaut, kein Signierhost verändert und keine Fold7-Abnahme durchgeführt. Build-, Veröffentlichungs-, Download- und Geräteergebnisse bleiben getrennt.

## Download und unabhängige Sicherung

Eine bereits passende signierte Original-APK zuerst prüfen und nach vollständigem Rückdownload direkt bereitstellen. Render kann gemäß gemeinsamem Standard den Download übernehmen; eine auf LUMO 2110 festgelegte Referenz benötigt zuvor ein eigenes geprüftes CONTINUUM-Profil. Keine Zugangstokens in öffentliche Dateien.

Quellhistorie, originale APK-Bytes, Provenienz und Signierschlüssel getrennt nach den bestehenden Zugriffsregeln sichern. Fünf neueste geprüfte APK-Versionen verwalten; fehlgeschlagene oder ungesicherte neue Versuche verdrängen keine funktionierende Version. Ein vorbereiteter Code-Studio-Sicherungsablauf ist kein Nachweis, dass er auf dem Handy bereits läuft.
