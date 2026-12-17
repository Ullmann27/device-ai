# Lokales Sprachmodell: Schalter „Schneller schreiben“ (Entwurfsmodell / MTP) – 17.12.2026

Basis: Commit `bb3870a1` auf `integrate/continuum-command03-android-20261115`.
Zweig dieser Arbeit: `claude/continuum-gemma4-mtp-20261217`.
Zielgerät: Samsung Galaxy Z Fold7. **Am Gerät wurde nichts gemessen (NOT_RUN).**

Auslöser: Besitzerauftrag vom 17.12.2026 – nach einem besseren Sprachmodell suchen und eine Verbesserung ohne
weitere Rückfrage einbauen. Vorarbeit: [`LOCAL-MODEL-SPEED-20261118.md`](LOCAL-MODEL-SPEED-20261118.md) hatte das
Entwurfsmodell als „nicht eingebaut“ geführt, weil die Host-Probe keinen belegbaren Gewinn zeigte und kein Gerätelauf
vorlag. Dieser Stand ändert das auf Wunsch des Besitzers; die Messlücke am Gerät bleibt bestehen und ist unten benannt.

## 1. Stand in drei Stufen

| Stufe | Stand | Beleg |
|---|---|---|
| PORTIERT (eingebaut) | ja | Dateien in Abschnitt 3 |
| VERIFIZIERT (Host) | App-Quelltext übersetzt (`compileDebugKotlin`); 303 JVM-Tests in 33 Klassen, 0 Fehler, davon 13 neue | Abschnitt 5 |
| GERÄTEBESTÄTIGT | **nein** – weder Laden, Tempo, Speicher noch Wärme am Fold7 | Abschnitt 6 |

Keine APK gebaut, kein Workflow ausgelöst, nichts signiert, kein Merge.

## 2. Suche nach einem besseren Modell (Stand 17.12.2026)

| Kandidat | Befund | Klasse |
|---|---|---|
| Qwen4-35B-A3B (`litert-community/Qwen4-35B-A3B` auf Hugging Face) | Dateien 21,99 / 26,76 / 29,4 GB – auf dem Telefon nicht ladbar. Ein kleines Qwen 4 für Telefone habe ich nicht gefunden. | Hersteller (Dateiliste) |
| Gemma 4 12B (`.litertlm`) | 6,2–6,9 GB, vom Anbieter für Desktop ausgewiesen | Hersteller |
| Gemma 4 E4B (heutiges Modell) | bleibt die beste auf dem Telefon ladbare Wahl; die Datei trägt ein Entwurfsmodell | Hersteller / Code |

Ergebnis: Kein besseres, auf dem Fold7 ladbares Modell. Die Verbesserung liegt deshalb im **vorhandenen** Modell.

## 3. Was eingebaut ist

Das Entwurfsmodell (speculative decoding, „MTP“) steckt in der Modelldatei. Die bereits verwendete Laufzeit
`litertlm-android:0.18.0` kann es über `ConversationConfig.enableSpeculativeDecoding` einschalten (Code, per `javap`
am AAR geprüft). **Die Laufzeitversion wurde nicht angehoben.** Ein Sprung auf 0.21.0 hätte die native Paketierung
geändert (neue Abhängigkeiten, andere JNI-Bibliothek) – das ist ohne Gerätelauf nicht verantwortbar.

- `localmodel/LocalSpeculativeDecoding.kt` – Schalterlogik, Schutzmarken, Besitzertexte (reine Logik).
- `localmodel/LocalSpeculativeDecodingHost.kt` – Ablage in `SharedPreferences` (`commit()`, nicht `apply()`).
- `localmodel/LiteRtLmLocalModelRuntime.kt` – fragt die Modelldatei nach dem Entwurfsmodell und übergibt den
  Schalter an alle vier `ConversationConfig`-Stellen. Ausgeschaltet oder ohne Entwurfsmodell wird wie bisher `null`
  übergeben, also exakt das alte Verhalten.
- `localmodel/LocalModelCatalog.kt` – `NativeLiteRtModelInspector.hasSpeculativeDecodingSupport` (liest nur Metadaten).
- `localmodel/LocalModelHost.kt`, `localmodel/ClaudeBrain.kt` – Verdrahtung.
- `AgentActivity.kt` – Modellzentrum: Abschnitt „SCHNELLER SCHREIBEN · ENTWURFSMODELL (MTP)“ mit Statustext und
  Schalter. Eine Änderung wirkt beim nächsten Laden des Modells.

Voreinstellung: **ein** (Besitzerauftrag). Nicht verändert: `app/build.gradle.kts`, `ContinuumSelectedModels.kt`
(Prüfsumme der Modelldatei), gespeicherte Modelle und Gewichte.

## 4. Schutz gegen Absturzschleifen

Gleiches Muster wie beim Schalter CPU/Grafik (`LocalModelAcceleration`):

1. Vor dem nativen Start wird eine Marke dauerhaft geschrieben. Liegt sie beim nächsten Start noch, war der Prozess
   beim Laden beendet worden: Der Schalter geht aus, der Besitzer liest den Grund.
2. Wirft der Start mit Entwurfsmodell eine Ausnahme, folgt genau ein Start ohne. Gelingt der, geht der Schalter aus.
   Scheitert auch der, bleibt der Schalter an – dann war das Entwurfsmodell nicht die Ursache.
3. Die erste Antwort einer Modelldatei läuft ebenfalls unter einer Marke; erst eine vollständig beendete Antwort
   gilt als Nachweis für diese Datei (gebunden an ihre SHA-256).
4. Lässt sich die Marke nicht schreiben, wird ohne Entwurfsmodell gestartet.
5. Trägt die Datei kein Entwurfsmodell (z. B. E2B, falls so ausgeliefert), bleibt der Schalter stehen und der
   Statustext sagt das.

## 5. Host-Prüfung

Umgebung: Linux-Container, Gradle 8.14.3 (Projekt-Wrapper: 8.11.1), Android-Plattform 36.

- `:app:compileDebugKotlin` – erfolgreich (gesamter App-Quelltext einschließlich `AgentActivity.kt`).
- `:app:testDebugUnitTest` mit auf 37 Testquellen eingeschränkter Übersetzung (alle 33 Dateien aus
  `app/src/test/.../localmodel/`, dazu `ContinuumSelectedModelsTest`, `ContinuumGemmaRestorePolicyTest` und zwei
  Hilfsdateien): **303 Tests, 0 Fehler, 0 übersprungen.** Darin `LocalSpeculativeDecodingTest` 13/13 und
  `LocalModelAccelerationTest` 18/18.
- Grund der Einschränkung: Die volle Testübersetzung braucht Robolectric; dessen Laufzeitpakete lieferte Maven
  Central hier wiederholt mit HTTP 429 nicht aus. **Nicht gelaufen:** die übrigen Unit-Tests, die Robolectric-
  Widget-Tests (`-PcontinuumUiWidgetTests=true`), Lint, APK-Bau.

## 6. Was offen ist (Gerät)

| Frage | Stand |
|---|---|
| Lädt Gemma 4 E4B mit Entwurfsmodell auf dem Fold7 (CPU, experimentell Grafik)? | NOT_RUN |
| Tempo vorher/nachher | NOT_RUN. Herstellerangabe für ein **anderes** Telefon (Galaxy S26 Ultra): CPU 17,0 → 21,1–29,5 Token/s, Grafik 21,9 → 36,7–49,4 Token/s |
| Mehrbedarf an Arbeitsspeicher | NOT_RUN. Herstellerangabe: +120 bis +320 MB |
| Wärme / Hitzeschutz | NOT_RUN |
| Antwortqualität | NOT_RUN. Das Verfahren prüft jeden Entwurf mit dem Hauptmodell; ob die Ausgabe Wort für Wort gleich bleibt, ist hier nicht gemessen |

Messweg am Gerät: Modellzentrum → Schalter aus → eingebaute Kurzmessung → Schalter ein → Modell neu laden →
dieselbe Kurzmessung. Beide Berichte einchecken, erst dann eine Aussage zum Tempo treffen.

## 7. Hinweis: Modelldatei beim Anbieter ersetzt

`litert-community/gemma-4-E4B-it-litert-lm` wurde am 14.12.2026 geändert (Hugging-Face-Commit `80a37bb0`,
„Update the gemma-4-E4B-it.litertlm“, u. a. ausgelagerte Gewichte für Web/WASM):

| | Größe | SHA-256 |
|---|---|---|
| bisher (Revision `f254b5ba`), entspricht `ContinuumSelectedModels.LOCAL_SHA256` | 3 659 530 240 Byte | `0b2a8980…d52e0` |
| neu (ab `80a37bb0`) | 3 486 040 064 Byte | `5fe10535…bd1d` |

Folge: Wer die Datei **heute neu** lädt, bekommt die neue Fassung; die App weist sie beim Import wegen der
festgelegten Prüfsumme ab. Die bereits importierte Datei auf dem Gerät ist nicht betroffen. Ob die neue Fassung mit
Laufzeit 0.18.0 lädt, ist ungeprüft; deshalb wurde die Prüfsumme **nicht** geändert. Besitzerentscheidung offen:
neue Fassung zusätzlich zulassen (nach Ladeprobe am Gerät) oder die alte Revision als Bezugsquelle festschreiben.
