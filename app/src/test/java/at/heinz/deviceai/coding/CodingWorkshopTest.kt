package at.heinz.deviceai.coding

import at.heinz.deviceai.ToolExecutionStatus
import at.heinz.deviceai.codingagents.CodingAgentPlanEnd
import at.heinz.deviceai.codingagents.CodingAgentRepositoryFiles
import at.heinz.deviceai.codingagents.CodingAgentRepositoryReader
import at.heinz.deviceai.codingagents.CodingAgentWorkshop
import at.heinz.deviceai.cognitive.AgentModel
import at.heinz.deviceai.cognitive.AgentModelOutput
import at.heinz.deviceai.cognitive.AgentReflection
import at.heinz.deviceai.cognitive.AgentToolObservation
import at.heinz.deviceai.cognitive.ContinuumReasoningAdapter
import at.heinz.deviceai.cognitive.ReasoningPassRequest
import at.heinz.deviceai.cognitive.ReasoningPassResult
import at.heinz.deviceai.cognitive.ReasoningPassRole
import at.heinz.deviceai.localmodel.LocalModelRuntime
import at.heinz.deviceai.localmodel.LocalTurnModelBinding
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CancellationException

/**
 * The coding workshop in front of the cloud run: which files an order names, what it reads (only file beginnings,
 * never a protected file, within its budget), the separately labelled section for the run (whole or absent, within the
 * limit), the plan loop on the existing orchestrator (only a clean plan goes out) and the on-device plan model.
 * The repository and its files are invented.
 */
class CodingWorkshopTest {
    private val repository = "beispiel/spielwiese"
    private val sha = "1a2b3c4d5e6f708192a3b4c5d6e7f80912345678"

    private val kotlin = """
        package com.example.ui

        import android.view.View

        /** Zeigt den Punktestand des Spielers. */
        class ScoreView(private val view: View) {
            private var score = 0

            fun show(points: Int) {
                if (points < 0) {
                    return
                }
                score = points
                view.contentDescription = "Punkte: " + points
            }

            fun reset() {
                score = 0
                view.contentDescription = "Punkte: 0"
            }
        }
    """.trimIndent() + "\n"

    private val gdscript = "extends CharacterBody2D\n\nconst SPEED = 200.0\n\n# Bewegt den Spieler.\nfunc _physics_process(delta):\n" +
        "\tvar direction = Input.get_axis(\"left\", \"right\")\n\tif direction:\n\t\tvelocity.x = direction * SPEED\n" +
        "\telse:\n\t\tvelocity.x = 0\n\tmove_and_slide()\n\nfunc jump():\n\tif is_on_floor():\n\t\tvelocity.y = -400\n"

    private val paths = listOf(
        "game/player.gd", "game/enemy.gd", "game/Player.tscn", "game/ui/hud.gd",
        "web/index.html", "web/site.css", "docs/index.html", "tools/index.html", "site/index.html",
        "app/src/main/java/com/example/MainActivity.kt", "app/src/main/java/com/example/ui/ScoreView.kt",
        "app/src/main/java/com/example/ui/ScoreModel.kt",
        ".github/workflows/ci.yml", "keystore.properties", "README.md")

    private val heads = mapOf(
        "game/player.gd" to gdscript, "game/enemy.gd" to gdscript, "game/ui/hud.gd" to gdscript,
        "app/src/main/java/com/example/MainActivity.kt" to kotlin, "app/src/main/java/com/example/ui/ScoreView.kt" to kotlin,
        "app/src/main/java/com/example/ui/ScoreModel.kt" to kotlin,
        "web/index.html" to "<!doctype html>\n<html>\n<body>\n  <p id=\"score\"></p>\n</body>\n</html>\n",
        // Never asked for: the reader would hand them out, the workshop must not ask.
        ".github/workflows/ci.yml" to "on: push\n", "keystore.properties" to "storePassword=not-real\n")

    /** Records every read; hands out what [heads] holds. */
    private class Reader(private val listing: CodingAgentRepositoryFiles?, private val heads: Map<String, String>) :
        CodingAgentRepositoryReader {
        val reads = ArrayList<Pair<String, Int>>()
        var listings = 0
        override fun files(): CodingAgentRepositoryFiles? { listings++; return listing }
        override fun head(path: String, maxBytes: Int): String? { reads += path to maxBytes; return heads[path] }
    }

    private fun reader(complete: Boolean = true, listing: List<String>? = paths) =
        Reader(listing?.let { CodingAgentRepositoryFiles(it, complete) }, heads)

    private fun workshop() = CodingWorkshop(newJobId = { "job-1" })

    private val order = "Gib dem Spieler in player.gd einen Sprint, zeig den Punktestand in ScoreView und pass " +
        ".github/workflows/ci.yml und keystore.properties an"

    private fun step(expert: String, files: List<String>, action: String, check: String): String =
        "{\"expert\":\"$expert\",\"files\":[" + files.joinToString(",") { "\"$it\"" } + "],\"action\":\"$action\",\"check\":\"$check\"}"

    private fun plan(vararg steps: String): String =
        "{\"schema\":\"continuum-coding-expert-plan\",\"version\":1,\"steps\":[" + steps.joinToString(",") + "]}"

    private val sprint = step("GDSCRIPT", listOf("game/player.gd"), "Add a sprint move to the player",
        "godot --check-only on the player script")
    private val score = step("KOTLIN", listOf("app/src/main/java/com/example/ui/ScoreView.kt"), "Show the score in the score view",
        "A unit test shows three points in the view")

    private fun model(vararg replies: String): AgentModel {
        val queue = ArrayDeque(replies.toList())
        return AgentModel { _, _, _, _ -> AgentModelOutput("scripted-model", if (queue.size > 1) queue.removeFirst() else queue.first()) }
    }

    // ── Which files an order names ──────────────────────────────────────────────────────────────────────────────

    @Test fun theNamedFilesAreFoundByPathByPathEndingAndByName() {
        val found = CodingNamedFiles.find("Gib dem Spieler in player.gd einen Sprint, zeig den Punktestand in ScoreView und pass " +
            "web/index.html an", CodingAgentRepositoryFiles(paths, true), repository)
        assertEquals(listOf("game/player.gd", "app/src/main/java/com/example/ui/ScoreView.kt", "web/index.html"), found.paths)
        assertEquals(emptyList<String>(), found.notes)
        // After „Datei“, „Klasse“, „Szene“ … a plain word is a base name, in any case – here the script and its scene.
        assertEquals(listOf("game/player.gd", "game/Player.tscn"),
            CodingNamedFiles.find("Ändere in der Datei player den Sprung", CodingAgentRepositoryFiles(paths, true)).paths)
    }

    @Test fun aNameThatFitsTooManyFilesIsNotGuessed() {
        val found = CodingNamedFiles.find("Ändere die index.html", CodingAgentRepositoryFiles(paths, true))
        assertEquals(emptyList<String>(), found.paths)
        assertEquals(listOf("„index.html“ passt auf 4 Dateien – zu viele für eine Zuordnung; ein genauerer Pfad hilft."), found.notes)
    }

    @Test fun librariesDirectoriesAndTheRepositoryItselfAreNoFiles() {
        val found = CodingNamedFiles.find("Bau in beispiel/spielwiese die Seite mit Next.js und three.js um, auch in game/ui",
            CodingAgentRepositoryFiles(paths, true), repository)
        assertEquals(emptyList<String>(), found.paths)
        assertEquals(emptyList<String>(), found.notes)
    }

    @Test fun aMissingFileIsReportedOnlyWhenTheListIsComplete() {
        assertEquals(listOf("„game/boss.gd“ steht nicht in der Dateiliste des Ausgangsstands."),
            CodingNamedFiles.find("Ändere game/boss.gd", CodingAgentRepositoryFiles(paths, true)).notes)
        assertEquals(emptyList<String>(), CodingNamedFiles.find("Ändere game/boss.gd", CodingAgentRepositoryFiles(paths, false)).notes)
    }

    @Test fun anOrderNamesAtMostAsManyFilesAsOnePlanCanCover() {
        val many = (1..40).map { "lib/part$it.js" }
        val found = CodingNamedFiles.find("Ändere " + many.joinToString(" "), CodingAgentRepositoryFiles(many, true))
        assertEquals(CodingNamedFiles.MAX_NAMED, found.paths.size)
        assertEquals(36, CodingNamedFiles.MAX_NAMED)
        assertEquals(listOf("Der Auftrag nennt mehr als 36 Dateien; 4 weitere bleiben außen vor."), found.notes)
    }

    // ── What it reads ───────────────────────────────────────────────────────────────────────────────────────────

    @Test fun onlyBeginningsOfUsableFilesAreReadAndNeverAProtectedOne() {
        val reader = reader()
        val study = workshop().study(order, repository, sha, reader)
        assertEquals(1, reader.listings)
        val read = reader.reads.map { it.first }
        assertFalse(read.toString(), ".github/workflows/ci.yml" in read || "keystore.properties" in read)
        assertTrue(read.all { CodingPathPolicy.usable(it) })
        assertTrue(read.size <= CodingWorkshop.MAX_HEAD_READS)
        // The owner's files first; a file whose style is measured is read further than one that only needs its expert.
        assertEquals("game/player.gd" to CodingWorkshop.STYLE_HEAD_BYTES, reader.reads[0])
        assertEquals("app/src/main/java/com/example/ui/ScoreView.kt" to CodingWorkshop.STYLE_HEAD_BYTES, reader.reads[1])
        assertEquals(read.size, read.distinct().size)

        val result = study.conclude(null)
        val brief = result.brief!!
        assertTrue(brief, brief.contains("Im Auftrag genannt, aber nach den Regeln der App geschützt (von der Werkstatt weder " +
            "gelesen noch aufgeteilt):\n- .github/workflows/ci.yml (Pipeline)\n- keystore.properties (Signatur)"))
        assertTrue(brief.contains("- P01 GDScript (Godot): game/player.gd\n- P02 Kotlin: app/src/main/java/com/example/ui/ScoreView.kt"))
        assertTrue(brief.contains("Measured style of the existing Kotlin code"))
        assertTrue(brief.contains("Measured style of the existing GDScript (Godot) code"))
        assertTrue(result.summary, result.summary.startsWith("2 Dateien in 2 Paketen (GDScript (Godot), Kotlin); Stil gemessen an "))
    }

    @Test fun theReadBudgetHoldsAndTheOwnerIsToldWhatWasNotRead() {
        val many = (1..15).map { "app/src/main/java/com/example/part/Part$it.kt" }
        val reader = Reader(CodingAgentRepositoryFiles(many + paths, true), many.associateWith { kotlin } + heads)
        val study = workshop().study("Ändere " + many.joinToString(", "), repository, sha, reader)
        assertEquals(CodingWorkshop.MAX_HEAD_READS, reader.reads.size)
        val result = study.conclude(null)
        assertTrue(JSONObject(result.view!!).getJSONArray("notes").toString().contains("höchstens 12 Dateianfänge je Auftrag"))
        // A named file that was not read is still the owner's: it is split by its name.
        assertEquals(15, JSONObject(result.view!!).getJSONArray("packages").let { packages ->
            (0 until packages.length()).sumOf { packages.getJSONObject(it).getJSONArray("files").length() } })
    }

    @Test fun withoutTheFileListOnlyNamedPathsThatCouldBeReadCount() {
        val reader = reader(listing = null)
        val study = workshop().study("Ändere game/player.gd und game/boss.gd", repository, sha, reader)
        val result = study.conclude(null)
        val view = JSONObject(result.view!!)
        assertEquals("game/player.gd", view.getJSONArray("packages").getJSONObject(0).getJSONArray("files").getString(0))
        assertEquals(1, view.getJSONArray("packages").length())
        // The notes as the page gets them (JSON escapes the German quotation marks, so compare the strings themselves).
        val notes = view.getJSONArray("notes").let { array -> (0 until array.length()).map(array::getString) }
        assertEquals(listOf(CodingWorkshop.NOTE_NO_LISTING, "„game/boss.gd“ ließ sich im Ausgangsstand nicht lesen und bleibt außen vor."),
            notes)
        assertTrue(result.summary.contains(CodingWorkshop.NOTE_NO_LISTING))
    }

    @Test fun aReaderThatFailsLeavesAnHonestEmptyStudy() {
        val broken = object : CodingAgentRepositoryReader {
            override fun files(): CodingAgentRepositoryFiles? = throw IllegalStateException("offline")
            override fun head(path: String, maxBytes: Int): String? = throw IllegalStateException("offline")
        }
        val study = workshop().study(order, repository, sha, broken)
        assertNull(study.plan)
        val result = study.conclude(null)
        assertTrue(result.summary, result.summary.contains(CodingWorkshop.NOTE_NO_LISTING))
        assertTrue(result.summary, result.summary.startsWith("keine Datei des Auftrags im Ausgangsstand gefunden") ||
            result.summary.contains("keine davon für einen Sprach-Experten"))
    }

    // ── The section for the run ─────────────────────────────────────────────────────────────────────────────────

    @Test fun theSectionIsWholeOrAbsentAndNeverLongerThanTheLimit() {
        val many = (1..36).map { index ->
            when (index % 4) {
                0 -> "app/src/main/java/com/example/feature$index/Screen$index.kt"
                1 -> "web/pages/page$index/index$index.html"
                2 -> "web/styles/theme$index/site$index.css"
                else -> "game/levels/level$index/logic$index.gd"
            }
        }
        val reader = Reader(CodingAgentRepositoryFiles(many, true), many.associateWith { kotlin })
        val result = workshop().study("Überarbeite " + many.joinToString(" ") + " in Kotlin, HTML, CSS und GDScript",
            repository, sha, reader).conclude(null)
        val brief = result.brief!!
        assertTrue(brief.length <= CodingAgentWorkshop.MAX_BRIEF_CHARS)
        val sent = JSONObject(result.view!!).getJSONArray("sent").let { array -> (0 until array.length()).map(array::getString) }
        assertTrue(result.summary, result.summary.endsWith("Mitgeschickt: " + sent.joinToString(", ") + "."))
        // Every part is either in the section as a whole or not at all.
        val parts = brief.split("\n\n")
        assertEquals(sent.size, parts.size)
        listOf(CodingLanguage.KOTLIN, CodingLanguage.HTML, CodingLanguage.CSS, CodingLanguage.GDSCRIPT).forEach { language ->
            val rules = "Regeln des Experten für ${language.label}:" +
                CodingLanguageExperts.of(language).rules.joinToString("") { "\n- $it" }
            assertTrue(language.name, parts.contains(rules) == ("Regeln ${language.label}" in sent))
            assertEquals(language.name, parts.contains(rules), brief.contains("Regeln des Experten für ${language.label}:"))
        }
        // The split of 36 files does not fit as a list; its short form goes whole.
        assertTrue(parts[0], parts[0].startsWith("Arbeitsaufteilung der Sprach-Experten"))
        assertTrue(parts[0].length <= CodingWorkshop.MAX_SPLIT_CHARS)
        assertTrue(parts[0], parts[0].contains("- Kotlin: 9 Dateien in 3 Paketen"))
    }

    @Test fun anOrderWithoutFilesGetsTheStyleOfTheProjectAndSaysThatNoPlanWasMade() {
        val reader = reader()
        val study = workshop().study("Programmiere mir eine kleine App für Einkaufslisten", repository, sha, reader)
        assertNull(study.plan)
        val result = study.conclude(null)
        val view = JSONObject(result.view!!)
        assertEquals(0, view.getJSONArray("packages").length())
        assertTrue(view.getJSONArray("styles").length() > 0)
        assertEquals(CodingWorkshop.PLAN_NO_FILES, view.getString("planNote"))
        assertFalse(view.has("plan"))
        // The project's most frequent languages: HTML (four pages, too little to measure) and Kotlin (one file per folder).
        assertTrue(result.summary, result.summary.startsWith("keine Datei des Auftrags im Ausgangsstand gefunden; "))
        assertTrue(result.summary, result.summary.contains("Stil gemessen an 2 Kotlin-Dateien"))
        assertTrue(result.summary.contains(CodingWorkshop.PLAN_NO_FILES))
        assertTrue(result.brief!!.startsWith("Stil des Bestands – so weiterschreiben"))
    }

    // ── The plan loop on the existing orchestrator ──────────────────────────────────────────────────────────────

    @Test fun aCleanPlanGoesOutWithTheRunAndThePageShowsIt() {
        val study = workshop().study(order, repository, sha, reader())
        val job = study.plan!!
        assertSame(CodingAgentPlanEnd.Ran, job.run(model(plan(sprint, score))))
        val result = study.conclude(CodingAgentPlanEnd.Ran)
        val brief = result.brief!!
        assertTrue(brief, brief.contains("Plan der Werkstatt (auf dem Gerät erstellt; nach festen Regeln geprüft – Form, " +
            "Zuständigkeit, Abdeckung, Mindestinhalt –, nicht auf technische Richtigkeit):\n" +
            "1. GDScript (Godot) · P01: Add a sprint move to the player – Prüfung: godot --check-only on the player script\n" +
            "2. Kotlin · P02: Show the score in the score view – Prüfung: A unit test shows three points in the view"))
        assertTrue(result.summary, result.summary.contains("kein offener Punkt nach 1 Runde."))
        assertTrue(result.summary.contains("Mitgeschickt: Aufteilung, geschützte Dateien, Stil, Plan"))
        val view = JSONObject(result.view!!)
        val shown = view.getJSONObject("plan")
        assertEquals("DONE_CLEAN", shown.getString("status"))
        assertEquals(1, shown.getInt("round"))
        assertEquals(0, shown.getInt("open"))
        assertTrue(shown.getBoolean("sent"))
        assertEquals(2, shown.getJSONArray("steps").length())
        assertEquals("GDScript (Godot)", shown.getJSONArray("steps").getJSONObject(0).getString("expert"))
        // The page's state: the order, where it stands, the experts, the style, what is protected and what goes out.
        assertEquals(order, view.getString("goal"))
        assertEquals("beispiel/spielwiese · Stand 1a2b3c4", view.getString("repository"))
        val packages = view.getJSONArray("packages")
        assertTrue(packages.getJSONObject(0).isNull("chain"))
        assertEquals("ANDROID", packages.getJSONObject(1).getString("chain"))
        assertEquals("PROTECTED_PIPELINE", view.getJSONArray("unassigned").getJSONObject(0).getString("reason"))
        assertEquals("MEASURED", view.getJSONArray("styles").getJSONObject(0).getString("basis"))
        assertTrue(view.getJSONArray("styles").getJSONObject(0).getJSONArray("lines").length() > 0)
        // A second run of the same job plans nothing.
        assertEquals(CodingWorkshop.PLAN_ALREADY_RAN, (job.run(model(plan(sprint, score))) as CodingAgentPlanEnd.NotRun).reason)
    }

    @Test fun aPlanWithOpenPointsStaysAtHomeAndThePageSaysWhy() {
        val study = workshop().study(order, repository, sha, reader())
        // The same unfinished plan twice: nothing better comes, the loop ends after two rounds.
        assertSame(CodingAgentPlanEnd.Ran, study.plan!!.run(model(plan(sprint))))
        val result = study.conclude(CodingAgentPlanEnd.Ran)
        assertFalse(result.brief!!.contains("Plan der Werkstatt"))
        assertTrue(result.summary, result.summary.contains("Plan nicht mitgeschickt: Nach 2 Runden hat der beste Plan noch 1 offenen Punkt."))
        val shown = JSONObject(result.view!!).getJSONObject("plan")
        assertEquals("DONE_NO_BETTER_PLAN", shown.getString("status"))
        assertFalse(shown.getBoolean("sent"))
        assertEquals("UNCOVERED_FILE", shown.getJSONArray("findings").getJSONObject(0).getString("code"))
    }

    @Test fun noPlanAFailingModelAStopAndAPlanThatCouldNotStartAreSaidAsTheyAre() {
        val nothing = workshop().study(order, repository, sha, reader())
        assertSame(CodingAgentPlanEnd.Ran, nothing.plan!!.run(model("Dazu kann ich keinen Plan machen.")))
        assertTrue(nothing.conclude(CodingAgentPlanEnd.Ran).summary.contains(
            "Plan nicht erstellt: Das Modell auf dem Gerät lieferte in 2 Runden keinen Plan im verlangten Format."))

        val failing = workshop().study(order, repository, sha, reader())
        assertSame(CodingAgentPlanEnd.Ran, failing.plan!!.run(AgentModel { _, _, _, _ -> error(LocalTurnModelBinding.CHANGED) }))
        assertTrue(failing.conclude(CodingAgentPlanEnd.Ran).summary.contains(
            "Plan nicht fertig: Die Planung auf dem Gerät brach nach 0 Runden ab."))

        val stopped = workshop().study(order, repository, sha, reader())
        stopped.plan!!.cancel()
        assertSame(CodingAgentPlanEnd.Stopped, stopped.plan!!.run(model(plan(sprint, score))))
        assertTrue(stopped.conclude(CodingAgentPlanEnd.Stopped).summary.contains(CodingWorkshop.PLAN_STOPPED))

        // Stopped in the middle of the first reply: the loop ends at its next checkpoint.
        val midway = workshop().study(order, repository, sha, reader())
        val job = midway.plan!!
        assertSame(CodingAgentPlanEnd.Stopped, job.run(AgentModel { _, _, _, _ ->
            job.cancel()
            AgentModelOutput("scripted-model", plan(sprint, score))
        }))

        val notRun = workshop().study(order, repository, sha, reader())
        val result = notRun.conclude(CodingAgentPlanEnd.NotRun("Auf dem Gerät ist kein Modell geladen."))
        assertTrue(result.summary.contains("Auf dem Gerät ist kein Modell geladen."))
        assertFalse(JSONObject(result.view!!).has("plan"))
        assertFalse(result.brief!!.contains("Plan der Werkstatt"))
    }

    @Test fun anErrorOfTheModelEndsThePlanAndNeverLeavesTheJob() {
        // Review: the plan job promises never to throw. An Error in a pass (stack, memory, a missing native library)
        // would otherwise end the plan thread uncaught – on Android the whole app – and leave the lane taken.
        val broken = workshop().study(order, repository, sha, reader())
        assertSame(CodingAgentPlanEnd.Ran, broken.plan!!.run(AgentModel { _, _, _, _ -> throw StackOverflowError("deep") }))
        assertTrue(broken.conclude(CodingAgentPlanEnd.Ran).summary.contains(
            "Plan nicht fertig: Die Planung auf dem Gerät brach nach 0 Runden ab."))
    }

    // ── The on-device plan model ────────────────────────────────────────────────────────────────────────────────

    private class Adapter : ContinuumReasoningAdapter {
        val requests = ArrayList<ReasoningPassRequest>()
        var cancels = 0
        var reply: (ReasoningPassRequest) -> ReasoningPassResult = { ReasoningPassResult("local-test@1", "{\"plan\":1}", 5) }
        override fun execute(request: ReasoningPassRequest): ReasoningPassResult { requests += request; return reply(request) }
        override fun cancel() { cancels++ }
    }

    @Test fun eachRoundIsOnePassOfTheLocalModelAndTheBindingIsCheckedAroundIt() {
        val adapter = Adapter()
        var bound = true
        val model = CodingPlanModels.passes(adapter, bound = { bound }, clock = { 1_000L }, id = "coding-plan-test")
        val first = model.generate("Plan the work.", emptyList(), null, emptyList())
        assertEquals("local-test@1", first.modelId)
        assertEquals("{\"plan\":1}", first.response)
        val request = adapter.requests.single()
        assertEquals("coding-plan-test-1", request.taskId)
        assertEquals(ReasoningPassRole.CANDIDATE, request.role)
        assertEquals("Plan the work.", request.prompt)
        assertEquals(CodingPlanCodec.MAX_CHARS, request.maxOutputChars)
        assertEquals(1_000L + CodingPlanModels.PASS_MILLIS, request.deadlineMillis)

        // The open points of the last round reach the model with the same task.
        model.generate("Plan the work.", emptyList(), AgentReflection("No step covers web/index.html.", "review", "cover it"), emptyList())
        assertEquals("Plan the work.\nResult of the last round: No step covers web/index.html.", adapter.requests[1].prompt)
        assertEquals("coding-plan-test-2", adapter.requests[1].taskId)

        // The brain switched to the cloud or another model was loaded: no pass, or its reply is discarded.
        bound = false
        assertEquals(LocalTurnModelBinding.CHANGED, assertThrows(IllegalStateException::class.java) {
            model.generate("Plan the work.", emptyList(), null, emptyList())
        }.message)
        assertEquals(2, adapter.requests.size)
        bound = true
        adapter.reply = { bound = false; ReasoningPassResult("local-test@1", "{}", 5) }
        assertThrows(IllegalStateException::class.java) { model.generate("Plan the work.", emptyList(), null, emptyList()) }

        // A failed pass cancels the runtime; a stop reaches it too. A plan model never sees a tool.
        bound = true
        adapter.reply = { throw CancellationException("stopped") }
        assertThrows(CancellationException::class.java) { model.generate("Plan the work.", emptyList(), null, emptyList()) }
        assertEquals(1, adapter.cancels)
        model.cancelGeneration()
        assertEquals(2, adapter.cancels)
        assertThrows(IllegalArgumentException::class.java) {
            model.generate("Plan the work.", emptyList(), null, listOf(AgentToolObservation("find_files", ToolExecutionStatus.REJECTED, null)))
        }
    }

    @Test fun withoutTheOnDeviceBrainOrALoadedModelThereIsNoPlanModel() {
        val touched = ArrayList<String>()
        val runtime = Proxy.newProxyInstance(LocalModelRuntime::class.java.classLoader, arrayOf(LocalModelRuntime::class.java)) { _, method, _ ->
            touched += method.name
            if (method.name == "getLoadedModel") null else throw AssertionError("runtime used: ${method.name}")
        } as LocalModelRuntime
        // The owner chose Claude as the brain: the runtime is not even looked at.
        assertNull(CodingPlanModels.onDevice(runtime) { false })
        assertEquals(emptyList<String>(), touched)
        assertNull(CodingPlanModels.onDevice(runtime) { true })
        assertEquals(listOf("getLoadedModel"), touched)
    }
}
