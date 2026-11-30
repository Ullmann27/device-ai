# Verbindlicher Standard für Entwicklung, Synchronisierung und Auslieferung

Stand: 30. November 2026. Gilt für alle Komponenten dieses Repositorys und alle Agenten, die im Auftrag von Heinz daran arbeiten.

## 1. Verantwortliche Quellen

GitHub ist das führende Quellrepository. GitLab ergänzt eine unabhängige Prüfung und kann autorisierte Buildaufgaben ausführen. Ein Hostingwechsel verbessert Code nicht von selbst: Ein zusätzlicher Befund entsteht durch ausgeführte Prüfungen oder andere Buildbedingungen. Die jeweilige Ursache muss im Originalprotokoll erkennbar sein.

Änderungen bleiben in den bestehenden Projektarchitekturen. Vor einer Implementierung aktuelle Integrationszweige, PRs, lokale ungesicherte Änderungen, Importzustand und laufende Prüfungen lesen. Frühere Originalmodelle, Lernstände, Signaturidentität und bestehende Schutzgrenzen bewahren.

## 2. Sicherung und Konsolidierung

Vor einer Repository-Konsolidierung ein unveränderliches Inventar anlegen:

- Repository-URL, Projekt-ID, Zeitpunkt, Defaultbranch und alle Branch-/Tag-Spitzen mit vollständiger Commit-ID.
- Commit-Abstammung und Dateibäume; gleiche Zweignamen mit unterschiedlichen Spitzen ausdrücklich erfassen.
- Ressourcenbestand einschließlich Originalmodellen, Texturen, Audio, Importmetadaten und benötigter abgeleiteter Modelle.
- LFS-Objekte, Submodule, gepinnte Fremdquellen, Generatoren, Lockfiles, Lizenzen und Werkzeugversionen.
- Eigenständige Reparaturen mit Ursprungscommit, konkretem Fehler, Abhängigkeiten, ausgeführten Prüfungen und Integrationsentscheidung.

Bestehende Repositories und Branches bleiben erhalten, solange vollständiger Sicherungs-, Inhalts- und Abhängigkeitsnachweis fehlt. Kein Force-Push, kein fremdes Zurücksetzen und keine Löschung als vermeintliche Reparatur. Ein vollständigerer Import ersetzt eigenständige Arbeiten eines älteren Repositories nicht automatisch.

Einen eigenen Integrationszweig aus dem belegten gemeinsamen Ausgangspunkt erstellen. Wertvolle Änderungen nach Quellenvergleich integrieren; Konflikte inhaltlich lösen. Eine abgelehnte Änderung braucht einen nachvollziehbaren Grund. Nicht alle Branches blind zusammenführen.

## 3. Erster vollständiger Prüflauf auf GitHub

Den finalen Kandidaten auf eine vollständige Commit-ID und Tree-ID festlegen. Verbindliche Prüffälle, Engine/SDK-Versionen und Abhängigkeiten versionieren. Die vollständige relevante Prüfung umfasst die bestehenden Produkt-, Import-, Ressourcen-, Speicher-, Runtime-, Darstellungs- und Exportgates des Projekts. Ein gezielter Reparaturtest ergänzt die gesamte Prüfung.

Fehlgeschlagene Starts ohne Runner sind keine ausgeführten Tests. Fehlende Berechtigungen, Billingblockaden, Ressourcenmangel, Netz- und Werkzeugausfälle werden als Infrastrukturproblem ausgewiesen. Ein Buildversuch ist kein gebautes Artefakt.

## 4. Unveränderte Übertragung nach GitLab

Nach bestandener erster Prüfung exakt denselben Git-Commit übertragen. Vor dem zweiten Lauf Commit-ID, Tree-ID, Quellenmanifest, Ressourcen und Abhängigkeiten erneut lesen und vergleichen. Kein Neuaufbau des Commits per Datei-API mit anschließender Behauptung identischer Commit-Provenienz. Identische Trees bei unterschiedlichen Commits belegen ausschließlich Inhaltsgleichheit und müssen so bezeichnet werden.

Die Übertragung erweitert vorhandene Referenzen. Sie überschreibt weder Entwicklung noch Sicherung. Fehlende Originalobjekte müssen nach ihren bekannten Git-/SHA-256-Identitäten beschafft werden; keine stillen Ersatzassets oder Umgehung privater Zugriffsrechte.

## 5. Zweite unabhängige Prüfung auf GitLab

GitLab verwendet einen frischen Checkout und einen neu ausgeführten Import. Vorhandene GitHub-Importcaches, fertige PCKs oder frühere PASS-Berichte ersetzen die zweite Ausführung nicht. Gemeinsam deklarierte Abhängigkeiten bleiben exakt gebunden; providerabhängige Einrichtung und zusätzliche GitLab-Prüfungen werden separat dokumentiert.

Alle identischen Pflichtfälle müssen erneut ausgeführt werden. Zusätzliche GitLab-Prüfungen dürfen den ersten Fehler sichtbar machen; der Befund heißt deshalb nicht automatisch GitLab-spezifischer Produktfehler. Ein Fehler unter einer einzigen Umgebung wird mit Engine-, SDK-, Renderer-, Treiber-, Import- und Ressourcenbedingungen reproduzierbar eingegrenzt.

## 6. Fehlerregister und Rückführung

Jeder Befund hält Quelle, tatsächlichen Lauf, Schritt, Originalfehlermeldung, reproduzierbaren Auslöser und Status fest:

| Klasse | Nachweis | Folge |
| --- | --- | --- |
| Produktfehler | Tatsächlich ausgeführter Test mit ungültigem Produktverhalten | Fehler in führender GitHub-Quelle beheben, gezielt regressieren, final beide Plattformen erneut prüfen. |
| Unterschied der Buildbedingungen | Gleiche Quelle, belegte abweichende Import-/Werkzeug-/Rendererbedingungen | Ursache isolieren; notwendigen kompatiblen Fix und Umgebungsvertrag auf GitHub sichern. |
| Zusätzlicher Prüfbefund | Zusätzlicher GitLab-Test findet zuvor ungeprüften Fehler | Reparatur und sinnvollen Test nach GitHub zurückführen; keine Gesamtabnahme aus dem isolierten PASS. |
| Infrastruktur oder Berechtigung | Kein lauffähiger Runner, fehlendes Werkzeug, Zugriff verweigert oder Hostausfall | Produktstatus bleibt ungeprüft/offen; autorisierte Infrastruktur reparieren oder konkreten Blocker melden. |
| Quellen-/Artefaktabweichung | Falscher Pin, verändertes Asset, anderer Tree, falscher Hash oder falsche Signatur | Artefakt sperren; richtige unveränderte Quelle und Identität wiederherstellen. |

Eine neue Reparatur erzeugt einen neuen Kandidaten. Ältere Belege bleiben an ihren alten Quellstand gebunden. Keine Tests löschen, Grenzwerte lockern, Ausnahmen erfinden oder übersprungene Schritte als PASS zählen.

## 7. Herkunft und Auslieferung

Vor einer PCK-/APK-Übergabe müssen vorliegen:

- Kanonisches Quellrepository, vollständiger Commit und Tree, Quellen-/Ressourcen-/Abhängigkeitsmanifest.
- Originale Provider-Läufe mit nachweislich ausgeführten Pflichtprüfungen auf genau diesem Stand.
- Werkzeugversion und Prüfsumme der tatsächlich verwendeten ausführbaren Werkzeuge.
- Tatsächlich erzeugtes Artefakt mit Bytes, SHA-256, Engine-/Native-Pin und unverändertem Exportumfang.
- Bei APK zusätzlich tatsächliche Paketkennung, Versionsname/-code, ABI, erfolgreich geprüfte Signatur und Zertifikatfingerprint; bei eingebetteten nativen Spielen der Hash des PCK **aus der fertigen APK**.
- Bestehende Android-Tour-, Datenübernahme-, Update- und Gerätekriterien entsprechend ihrem tatsächlichen Umfang.

Keine APK durch Umbenennen eines alten Builds erzeugen. Kein Signierschlüsselwechsel und keine Offenlegung von Geheimnissen. Eine Desktopprüfung, ein Emulatorlauf oder synthetischer Vertragstest beweist keine physische Fold7-Framerate, Thermik oder subjektive Audioqualität.

Der gemeinsame Evidenzvertrag heißt `game.dual-ci-provenance/v1`; die versionierte Prüfvorgabe heißt `game.dual-ci-policy/v1`. Der Prüfumfang kommt aus der unabhängig versionierten Vorgabe, nicht aus einer vom Ergebnis selbst verkürzten Liste. Fehlende, übersprungene oder nur behauptete Checks verhindern eine Freigabe. Lokale Hashprüfung ersetzt nicht die erneute Bestätigung des tatsächlichen Provider-Laufs.

## 8. Fortsetzung und Wahrheitsgrenzen

Jede Übergabe nennt genau den geprüften Pin, die echten Links, Hashes, verbleibenden Befunde und nächsten ausführbaren Schritt. Repositories bleiben unverändert verfügbar. Main-Schutz, vorhandene Signaturfreigaben, Kostengrenzen und Besitzerrechte bleiben bestehen.

Dieser Standard verlangt die technische Verankerung und die reale doppelte Produktprüfung. Das Anlegen dieses Dokuments ist die dauerhafte Arbeitsvorgabe, **keine** Behauptung, dass bestehende Altworkflows schon umgebaut, alle alten Zweige integriert oder beide Plattformen auf einem neuen Produktstand grün seien.

## Projektspezifische Zuordnung

- GitHub: https://github.com/Ullmann27/device-ai
- Vorhandene GitLab-Repositories: https://gitlab.com/continuum-devicce-ai-group/device-ai (Projekt 88344346) und https://gitlab.com/continuum-devicce-ai-group1/device-ai (Projekt 88341387). Beide bleiben bis zum vollständigen Quellen-/Reparaturvergleich erhalten. Dieser Zusatz wählt keinen ungeprüften Import als aktuelle Auslieferungsquelle.
- Für Continuum gelten die tatsächlichen Android-/Kotlin-/Node-Werkzeuge und deren gepinnte Versionen. Die gemeinsame Qualitätspolitik führt keine Godot-Abhängigkeit oder PC-Pflicht in das Androidprodukt ein.
- Die neue ausdrückliche Plattformvorgabe vom 30.11.2026 aktualisiert frühere pauschale Kanalhinweise für zukünftige Prüfungen. SHA-spezifische Besitzerfreigaben, Originalsignierung, Tenant-/ToolGate-/CCC1-Regeln, Geheimnisschutz und Installationsgrenzen bleiben unberührt. Der Standard allein ist keine Freigabe zur Signierung eines neuen Commits.
- Zielbranch dieses Zusatzes ist die vorhandene gemeinsame Android-Integrationslinie `integrate/continuum-command03-android-20261115`. Produkt- und Releasequellen werden nicht verändert.


## Technische Durchsetzung ab 30. November 2026

`tools/require_dual_platform_release.py` wird vor dem ersten Release-Schreibzugriff des angeschlossenen Publishers ausgeführt. Es ruft `tools/verify_dual_platform_provenance.py verify` erneut auf und prüft die tatsächlichen APK-/PCK-Bytes gegen die frisch verifizierten Artefakte. Eine vorhandene lokale PASS-Datei genügt nicht. Die ursprünglichen Besitzer-, Signatur-, Versions- und Laufzeitprüfungen bleiben zusätzliche Voraussetzungen.

Die Belegpfade müssen als `DUAL_PLATFORM_GITHUB_EVIDENCE` und `DUAL_PLATFORM_GITLAB_EVIDENCE` auf die beiden heruntergeladenen `provenance.json` zeigen. Der zentrale Verifikator liest die tatsächlichen Provider-Läufe erneut, lädt die ursprünglichen Proof-ZIP-Dateien aus genau diesen Läufen und vergleicht deren Inhalte. Er prüft Quelle, Tree, Dateiinventar, Ressourcen, Abhängigkeiten, vollständigen Prüfplan und tatsächliche APK-/PCK-Bytes. Infrastruktur- oder Berechtigungsfehler sperren die Veröffentlichung.

Die neue Workflowdatei `.github/workflows/dual-platform-release-guard.yml` testet ausschließlich diese Sperrlogik mit ausdrücklich synthetischen Fixtures. Ihr Erfolg ist keine Produktabnahme. Sie ersetzt keinen der beiden vollständigen Produktläufe. Der Kern stammt aus dem geprüften Governance-Commit `Ullmann27/lumo-godot@49d500acdaf05142217b469821408772bca1cc96`; die lokale Erweiterung bindet die Dateien unmittelbar an den Veröffentlichungszugriff.

Der aktuelle Anschlussstatus und konkret fehlende Nachweise stehen in `ci/dual-platform-integration-status.json`. Fehlt die verbindliche Policy oder einer der Provider-Nachweise, bleibt der Publisher gesperrt. Fehlende Engine- oder Signiererprüfsummen dürfen nicht durch angenommene Werte ersetzt werden.

## Anschluss der geschützten Originalsignierung

Die vorhandenen manuellen Code50/51/55/59/60- und Code52-Ownerworkflows erhalten die IDs der zusätzlichen GitLab-Prüfung. Vor dem Schritt mit dem Originalschlüssel lädt ein eigener Schritt die ursprünglichen Proofarchive beider abgeschlossenen Provider-Läufe. Nach der Originalsignaturprüfung bindet der gemeinsame Gate das final signierte APK an die auf beiden Plattformen geprüften unsigned APK-Inhalte. Das Originalzertifikat bleibt `6354e91dc0ca8df9173885f32402fd817f46e798f369206d4fd710ff3d03ee23`.

Die bestehenden exakten Besitzer-SHA-Freigaben, Environment-Reviewer, Branch-Beschränkungen, Code-spezifischen Zusatzprüfungen und Draft-/Publish-Grenzen bleiben unverändert. GitLab erhält keinen Signierschlüssel. Ein fehlender oder eingeschränkt zugreifbarer GitLab-Nachweis sperrt den Ablauf. Die Android-Toolchainbindung und vollständige ausführbare projektspezifische Policy müssen aus tatsächlichen Nachweisen ergänzt werden; ein angenommener SHA-Wert wird nicht hinterlegt.
