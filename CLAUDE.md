> **BESITZER-AUSNAHME NUR FÜR CODE 50 (08.11.2026) – KANAL GITHUB STATT RENDER.** Der Besitzer hat für Code 50 (`0.3.49` / `versionCode 50`, `at.heinz.deviceai.continuumlocal`) ausdrücklich entschieden: „Über GitHub soll er es machen, wie vorher auch. Render haben wir ausgelassen.“ Für **Code 50 allein** gilt deshalb: QA und Originalsignierung laufen über GitHub Actions (Präzedenz Code 48, Environment `continuum-original-signing`) und das Ergebnis wird als GitHub-Release veröffentlicht; Render wird für Code 50 nicht verwendet. Der nachfolgende P0-Hinweis (31.10.2026) bleibt für alle **anderen** Aufgaben unverändert gültig. Diese Ausnahme hebt **nicht** auf: Release-Freeze, die ausdrückliche SHA-spezifische Besitzerfreigabe (Kanalwahl ist keine Signaturfreigabe), Test-/Sicherheits-/Signaturgates, das Verbot, die P12-/Passwortwerte zu lesen, zu drucken oder zu kopieren, und das Verbot eines Main-Merges. Eine unsignierte QA-APK ist kein Update. GitHub-Ergebnisse zählen erst als offizielle Code-50-Abnahme für exakt den Commit, auf dem der Workflow `continuum-code50-github-qa.yml` per `workflow_dispatch` mit passender `expected_sha` vollständig grün lief; ältere Läufe (z. B. 42478725998 auf `8bc695f`) sind nur Diagnose. Details: `docs/release/CODE50-GITHUB-RELEASE-KANAL-20261108.md`.
>
> **P0 BUILD-UMGEBUNG: GITHUB ACTIONS FUNKTIONIERT HIER DERZEIT NICHT ZUVERLÄSSIG (Besitzerbestätigung, 31.10.2026).** Keine GitHub-Actions-Workflows für APK-/CI-Abnahme anlegen, auslösen oder als Erfolg/Fehlschlag der App werten. GitHub nur für Quellcode, Branches und PRs verwenden. Echte Node-/Gradle-/Android-Abnahme ausschließlich über den vorhandenen **Render-Android-QA-Host** oder einen nachweislich funktionierenden lokalen Build durchführen; immer exakten Branch und SHA prüfen. Der vorhandene Render-QA-Dienst `continuum-m8-android-qa-20261031` steht momentan noch auf dem **älteren M8-Branch** und muss für v31 kontrolliert auf `release/continuum-local-complete-v31-20261031` umgestellt werden, bevor sein Ergebnis die kombinierte v31 bestätigt. Release/Signierung separat über originalen P12-Host; ohne tatsächliches v31-QA-Ergebnis **kein** Veröffentlichungsversprechen. Der zuvor neu angelegte Actions-Workflow wurde wieder gelöscht.

> **P0 RELEASE-FREEZE 31.10.2026:** Die **neueste gemeinsame Source-of-Truth für eine nächste Besitzer-APK** ist **`release/continuum-local-complete-v31-20261031`**, siehe [Release-V31-Matrix](docs/release/CONTINUUM-COMBINED-OWNER-RELEASE-V31.md). Der ältere Render-Release `0.3.29/versionCode30` ist **veröffentlicht**, aber enthält nicht sämtliche späteren Forschungs-/JARVIS-/CDX1-Änderungen. Ziel: `0.3.30/versionCode31`, `at.heinz.deviceai.continuumlocal`, **Originalsignatur**, kompletter QA/Gradle-/Fold7-Test. **Nicht fertig, nicht signiert, nicht online!** **KEINE WEITERE FUNKTIONSFORSCHUNG VOR DEM KOMBINIEREN, TESTEN UND PUBLIKATIONSGATE.** Auch Node-Forschungsskripte erzeugen keine Android-Rechenkapazität. Frühere Statusangaben in dieser Datei sind historisch und nicht der Release-Cutoff.

# Continuum — Claude Opus / coding agents: current binding handoff (2026-10-31)

**Mandatory first reads:** [canonical current state](docs/CONTINUUM-CURRENT-STATE-20261031.md), [all-agent policy](AGENTS.md), [frontier research handoff](docs/handoff/CONTINUUM_FRONTIER_COMPUTE_20261031.md), [experiment contract](docs/CONTINUUM-EXPERIMENTVERTRAG.md), and **actual current branch HEAD**.

Owner's product specification: NOT a JARVIS mockup. Build real **Continuum Lokal** (`at.heinz.deviceai.continuumlocal`) with real local model, voice/tools, temporal memory, CRE1/EWM/SWB neuro-biological experiments, independently verified M8 autonomous code repair, and an original-certificate-compatible **„Updates prüfen und laden“** feature. DAN/Mythos/Astra are vision/reference roles, never proven weights or evidence of superintelligence. Owner videos are in PR #263, separate branch; reuse documented legitimate capabilities only.

**Current research:** PR #287 implements 50–3000 **logical** roles, bounded compute reservations, pure deterministic cached intermediate stages, 3000→30 heavy stage calculations on a synthetic repeat-work benchmark, negative control 3000→3000 for unique stages, and **43/43 V8-shim logic checks**. There is **no** 100x LLM speedup, real GPU cluster, APK release, or deployed always-on agent. The bridge must reuse Kotlin `ComputeFabric`, `AiContextCompiler`, `LocalModelRuntime`, `BoundedAgentOrchestrator`, `ToolGate` and existing M8 Node coding worker. Do not duplicate a product scheduler.

**Priority:** full real Node/Kotlin/Android regression → read-only evidence- and memory-epoch-bound compute artifact storage → realistic real-Coding-Agent cache-hit/latency comparisons → true model RED→GREEN repair → higher owner-signed APK (previously reported installed 0.3.28/code29, next code>=30 only if current device confirms) → Fold7 updater/voice/memory/thermal tests. PR #286 code29 is not an in-place upgrade over code29. Existing Render release-gate static service proves contracts only; no signed APK.

Never overwrite working user data/weights, claim an experiment was executed when not, put signing P12/password on GitHub, or auto-merge research into main. Commit real proof and report open blockers with exact links.
> **CODE 51: EXPLICIT OWNER CHANNEL APPROVAL (09.11.2026).** The owner approved the GitHub QA/signing channel for #663 on `copilot/code51-master-integrator-20261108`. Reuse the registered `continuum-code50-*` workflow paths, but bind this branch's runs/artifacts to Code 51. Required owner review and exact-SHA signing approval remain mandatory. No main merge, installation, secret disclosure or downgrade. See `AGENTS.md` and the Code51 master handoff.

## APK-Produktion und direkte Auslieferung – 30.11.2026

Vor APK-, Download- oder Sicherungsaufgaben den [gemeinsamen Produktions- und
Auslieferungsstandard](docs/APK_PRODUCTION_AND_DELIVERY.md) und das
[konkrete Projektprofil](PROJECT_APK_PROFILE.md) lesen. Der dort dokumentierte
Ablauf gehört zur Projektgrundlage: vorhandenen geeigneten Bauweg und Signierer
verwenden, unveränderte Originalbytes prüfen, den direkten APK-Download vollständig
zurücklesen und Herkunft sowie unabhängige Sicherung nachvollziehbar festhalten.

Bauanbieter, Downloadanbieter, Archivierung und Geräte-/Produktabnahme getrennt
nachweisen. Eine Dateibereitstellung erklärt offene Entwicklungs- oder
Qualitätsaufträge nicht für abgeschlossen. Alle bisherigen Quell-, Ressourcen-,
Daten-, Signatur-, Kosten- und Branchschutzregeln bleiben erhalten. Dieser
Dokumentationszusatz startet keinen Build, ändert keine Kandidatenpins und
bewirkt keinen automatischen Merge oder eine automatische Handyinstallation.
