package at.heinz.deviceai.codingagents

import at.heinz.deviceai.coding.CodingWorkshop
import at.heinz.deviceai.cognitive.AgentModel
import at.heinz.deviceai.cognitive.AgentModelOutput
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coding workshop on the existing route of the cloud coding agents: prepared before the owner is asked (GitHub
 * read-only, the plan on the device's model through the screen), its section labelled apart from the owner's words in
 * the run's order, and every other way a preparation ends – „Stopp“, the time limit, no screen that plans, a workshop
 * that fails. Scripted GitHub and Anthropic, invented files; what the real services answer is NOT_RUN here.
 */
class CodingAgentWorkshopFlowTest {
    /** FakeGitHub's head of Ullmann27/device-ai@main. */
    private val head = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
    private val parser = "app/src/main/java/com/example/Parser.kt"
    private val lexer = "app/src/main/java/com/example/Lexer.kt"
    private val order = "Coding-Agent: behebe in device-ai den Fehler im Parser in $parser"
    private val task = "behebe in device-ai den Fehler im Parser in $parser"
    private val kotlin = "package com.example\n\n/** Zählt die Zeichen. */\nclass Parser {\n    fun parse(text: String): Int {\n" +
        "        if (text.isEmpty()) {\n            return 0\n        }\n        return text.length\n    }\n\n" +
        "    fun reset() {\n        val empty = \"\"\n        parse(empty)\n    }\n}\n"
    private val cleanPlan = "{\"schema\":\"continuum-coding-expert-plan\",\"version\":1,\"steps\":[{\"expert\":\"KOTLIN\"," +
        "\"files\":[\"$parser\"],\"action\":\"Count the tokens instead of the characters\"," +
        "\"check\":\"./gradlew test shows the parser test green\"}]}"

    private fun rig(workshop: CodingAgentWorkshop? = CodingWorkshop(newJobId = { "flow" })): Rig = Rig(workshop = workshop).ready().apply {
        github.trees["Ullmann27/device-ai@$head"] = CodingAgentRepositoryFiles(listOf(parser, lexer, ".github/workflows/ci.yml"), true)
        github.files["Ullmann27/device-ai@$head:$parser"] = kotlin
        github.files["Ullmann27/device-ai@$head:$lexer"] = kotlin
        github.files["Ullmann27/device-ai@$head:.github/workflows/ci.yml"] = "on: push\n"
    }

    private fun Rig.planningWith(reply: String) = apply {
        host.planner = { job, done -> done(job.run(AgentModel { _, _, _, _ -> AgentModelOutput("scripted-local", reply) })) }
    }

    private fun Rig.withPull(): Rig = apply {
        github.heads["Ullmann27/device-ai@continuum-agent/run0001"] = "f00dfeedf00dfeedf00dfeedf00dfeedf00dfeed"
        github.pull = CodingAgentGitHub.PullRequest(912, "https://github.com/Ullmann27/device-ai/pull/912", true, "open", false)
    }

    @Test fun theWorkshopPreparesTheOrderBeforeTheOwnerIsAskedAndItsSectionGoesOutApartFromHisWords() {
        val rig = rig().planningWith(cleanPlan).withPull()
        assertTrue(rig.controller.take(order, "Jarvis"))

        // Before the question: GitHub read-only (list and two file beginnings, never the workflow), nothing at Anthropic.
        assertEquals(listOf("repository:Ullmann27/device-ai", "head:Ullmann27/device-ai@main", "tree:Ullmann27/device-ai@$head",
            "file:$parser", "file:$lexer"), rig.github.calls)
        assertTrue(rig.cloud.calls.isEmpty())
        assertFalse(rig.controller.preparing())
        val question = rig.controller.pendingConfirmation()!!
        assertTrue(question, question.contains("\nWerkstatt: 1 Datei in 1 Paket (Kotlin); Stil gemessen an 2 Kotlin-Dateien. " +
            "Plan auf dem Gerät erstellt und nach festen Regeln geprüft"))
        assertTrue(question, question.contains("An Anthropic gehen dafür: dieser Auftrag, getrennt von deinem Wortlaut die Hinweise der Werkstatt,"))
        val page = JSONObject(rig.controller.pendingWorkshopView()!!)
        assertEquals(task, page.getString("goal"))
        assertEquals("DONE_CLEAN", page.getJSONObject("plan").getString("status"))
        assertTrue(page.getJSONObject("plan").getBoolean("sent"))

        rig.cloud.onOutcome = Rig.happyScript(rig.cloud)
        assertTrue(rig.controller.take("Ja", "Jarvis"))
        val run = rig.run
        assertEquals(task, run.task)
        val brief = run.workshopBrief!!
        assertTrue(brief, brief.contains("- P01 Kotlin: $parser"))
        assertTrue(brief, brief.contains("1. Kotlin · P01: Count the tokens instead of the characters – Prüfung: ./gradlew test shows the parser test green"))
        val description = rig.cloud.outcomes.single().first
        // The owner's words stay his words; the workshop's section follows the fixed facts, under its own heading.
        assertTrue(description.startsWith("Auftrag des Besitzers (sein Wortlaut): „$task“\n"))
        assertTrue(description, description.endsWith("\n\n" + CodingAgentPrompt.WORKSHOP_HEADER + "\n" + brief))
        assertTrue(description.indexOf(CodingAgentPrompt.WORKSHOP_HEADER) > description.indexOf("Du darfst nicht:"))
        // Stored with the run and read back as it was confirmed.
        val stored = CodingAgentStore(rig.storage).runs().single()
        assertEquals(brief, stored.workshopBrief)
        assertEquals(run.workshopSummary, stored.workshopSummary)
        assertFalse(rig.emitted().contains(FAKE_GITHUB_TOKEN))
    }

    @Test fun stopWhileTheOrderIsPreparedDropsItAndNothingStarts() {
        val rig = rig()
        var waiting: Pair<CodingAgentPlanJob, (CodingAgentPlanEnd) -> Unit>? = null
        rig.host.planner = { job, done -> waiting = job to done }
        assertTrue(rig.controller.take(order, "Jarvis"))
        assertTrue(rig.controller.preparing())
        assertNull(rig.controller.pendingConfirmation())
        // A second order waits for this one.
        assertTrue(rig.controller.take(order, "Jarvis"))
        assertEquals(CodingAgentFailure.message(CodingAgentFailure.RUN_ACTIVE), rig.host.said.last())

        assertTrue(rig.controller.take("Stopp", "Jarvis"))
        // The plan job was told to stop; the order ends when the model has really come back.
        val (job, done) = waiting!!
        assertSame(CodingAgentPlanEnd.Stopped, job.run(AgentModel { _, _, _, _ -> AgentModelOutput("scripted-local", cleanPlan) }))
        done(CodingAgentPlanEnd.Stopped)
        assertEquals(CodingAgentTexts.PREPARATION_STOPPED, rig.host.said.last())
        assertFalse(rig.controller.preparing())
        assertNull(rig.controller.pendingConfirmation())
        assertTrue(rig.cloud.calls.isEmpty())
        assertTrue(rig.store.runs().isEmpty())
        // „Stopp“ with nothing left to stop is not taken.
        assertFalse(rig.controller.take("Stopp", "Jarvis"))
    }

    @Test fun theHandsFreeStopEndsAPreparationAndNothingElse() {
        // Review: in the hands-free conversation „Stopp“ never reaches the send route (Decision.STOP ends the
        // conversation); without its own call the plan went on for up to four minutes and asked afterwards.
        val rig = rig()
        var waiting: Pair<CodingAgentPlanJob, (CodingAgentPlanEnd) -> Unit>? = null
        rig.host.planner = { job, done -> waiting = job to done }
        assertTrue(rig.controller.take(order, "Jarvis"))
        assertTrue(rig.controller.stopPreparing())
        val (job, done) = waiting!!
        assertSame(CodingAgentPlanEnd.Stopped, job.run(AgentModel { _, _, _, _ -> AgentModelOutput("scripted-local", cleanPlan) }))
        done(CodingAgentPlanEnd.Stopped)
        assertEquals(CodingAgentTexts.PREPARATION_STOPPED, rig.host.said.last())
        assertNull(rig.controller.pendingConfirmation())
        assertTrue(rig.cloud.calls.isEmpty())
        // Nothing prepared: nothing ends and nothing is said.
        val said = rig.host.said.size
        assertFalse(rig.controller.stopPreparing())
        assertEquals(said, rig.host.said.size)

        val main = listOf(java.io.File("src/main/java/at/heinz/deviceai"), java.io.File("app/src/main/java/at/heinz/deviceai"))
            .first { it.isDirectory }
        val activity = main.resolve("AgentActivity.kt").readText()
        val conversation = activity.substringAfter("private fun deliverConversationSpeech(")
        val stop = conversation.substringAfter("ContinuousConversationMode.Decision.STOP -> {").substringBefore("\n            }")
        assertTrue(stop, stop.contains("codingAgents.stopPreparing()"))
    }

    @Test fun theStopWordOfTheDialogueCourseEndsAPreparationToo() {
        // With the dialogue course (on by default) the stop word ends the side jobs through stopDialogSideJobs, both
        // while the dialogue listens on (haltJobs) and when it ends (endConversation); a preparation ends there too.
        val main = listOf(java.io.File("src/main/java/at/heinz/deviceai"), java.io.File("app/src/main/java/at/heinz/deviceai"))
            .first { it.isDirectory }
        val activity = main.resolve("AgentActivity.kt").readText()
        val sideJobs = activity.substringAfter("private fun stopDialogSideJobs(spoken: String) {").substringBefore("\n    }")
        assertTrue(sideJobs, sideJobs.contains("codingAgents.stopPreparing()"))
    }

    @Test fun theTimeLimitAsksWithoutAPlanAndALateEndChangesNothing() {
        val rig = rig()
        var late: Pair<CodingAgentPlanJob, (CodingAgentPlanEnd) -> Unit>? = null
        rig.host.planner = { job, done -> late = job to done }
        rig.controller.take(order, "Jarvis")
        val limit = rig.timers.single { it.first == CodingAgentController.PLAN_TIME_LIMIT_MILLIS }
        limit.second()
        val question = rig.controller.pendingConfirmation()!!
        assertTrue(question, question.contains(CodingAgentTexts.PLAN_TIME_LIMIT))
        // No plan goes out: the page shows the reason and no plan, the list of what is sent has none.
        val page = JSONObject(rig.controller.pendingWorkshopView()!!)
        assertEquals(CodingAgentTexts.PLAN_TIME_LIMIT, page.getString("planNote"))
        assertNull(page.optJSONObject("plan"))
        val sent = page.getJSONArray("sent")
        assertFalse(sent.toString(), (0 until sent.length()).any { sent.getString(it) == "Plan" })
        assertTrue(sent.toString(), (0 until sent.length()).any { sent.getString(it) == "Aufteilung" })
        val (job, done) = late!!
        // The limit cancelled the job; when the model comes back, nothing is asked a second time.
        assertSame(CodingAgentPlanEnd.Stopped, job.run(AgentModel { _, _, _, _ -> AgentModelOutput("scripted-local", cleanPlan) }))
        done(CodingAgentPlanEnd.Ran)
        assertEquals(1, rig.host.said.count { it.startsWith("Coding-Agent – bitte bestätigen") })
        assertTrue(rig.cloud.calls.isEmpty())
    }

    @Test fun withoutAScreenThatPlansTheOrderIsAskedWithoutAPlanAndSaysWhy() {
        val rig = rig()
        rig.controller.take(order, "Jarvis")
        val question = rig.controller.pendingConfirmation()!!
        assertTrue(question, question.contains(CodingAgentTexts.PLAN_NO_SCREEN))
        // The rest of the workshop still goes out: the split and the measured style.
        assertTrue(question, question.contains("Mitgeschickt: Aufteilung, Stil"))
        assertNull(JSONObject(rig.controller.pendingWorkshopView()!!).optJSONObject("plan"))
    }

    @Test fun aWorkshopThatFailsAddsNothingAndTheOrderGoesOutAsTheOwnerSaidIt() {
        val broken = object : CodingAgentWorkshop {
            override fun study(task: String, repository: String, baseSha: String, reader: CodingAgentRepositoryReader): CodingAgentStudy =
                throw IllegalStateException("broken")
        }
        val rig = rig(broken).withPull()
        rig.controller.take(order, "Jarvis")
        val question = rig.controller.pendingConfirmation()!!
        assertTrue(question, question.contains("\nWerkstatt: " + CodingAgentTexts.WORKSHOP_FAILED))
        assertTrue(question.contains("An Anthropic gehen dafür: dieser Auftrag, dein GitHub-Token"))
        assertNull(rig.controller.pendingWorkshopView())
        rig.cloud.onOutcome = Rig.happyScript(rig.cloud)
        assertTrue(rig.controller.take("Ja", "Jarvis"))
        assertNull(rig.run.workshopBrief)
        assertFalse(rig.cloud.outcomes.single().first.contains(CodingAgentPrompt.WORKSHOP_HEADER))
    }

    @Test fun withoutAWorkshopTheRouteIsAsBefore() {
        val rig = rig(workshop = null)
        rig.controller.take(order, "Jarvis")
        assertEquals(listOf("repository:Ullmann27/device-ai", "head:Ullmann27/device-ai@main"), rig.github.calls)
        val question = rig.controller.pendingConfirmation()!!
        assertFalse(question, question.contains("Werkstatt"))
        assertNull(rig.controller.pendingWorkshopView())
        assertFalse(rig.controller.preparing())
    }
}
