package at.heinz.deviceai.avatar.stagecraft

import android.content.Context
import android.content.Intent
import at.heinz.deviceai.avatar.stagecraft.AvatarPresentationDirector.Reason
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.StageMoment.OwnerWish
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.FIGURE_FILE
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.clipJson
import at.heinz.deviceai.avatar.stagecraft.StagecraftFixtures.manifest
import at.heinz.deviceai.cognitive.ApprovedWebResearchSession
import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.cognitive.WebToolRequest
import at.heinz.deviceai.lanes.OwnerAreaHost
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.lanes.OwnerAreaRegistry
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

/** The host of an area lane without Android: records what the lane does and runs its timers on a hand-moved clock. */
internal class FigureFakeHost(private val figure: FigureStage?) : OwnerAreaHost {
    override val sessionId: String = "sitzung-figur"
    override val ownerTurn: Long = 1L
    override val assistantName: String? = null
    override val context: Context get() = error("kein Android im Test")
    var now = 50_000L
    val accepted = mutableListOf<String>()
    val replies = mutableListOf<String>()
    val log = mutableListOf<String>()
    /** Every record the lane put on the stage, in order. */
    val staged = mutableListOf<Pair<String, JSONObject?>>()
    private class Timer(val due: Long, val order: Int, val action: () -> Unit)
    private val timers = mutableListOf<Timer>()
    private var order = 0
    val timerDues: List<Long> get() = timers.map { it.due }.sorted()

    override fun nowMillis(): Long = now
    override fun acceptOwnerTurn(request: String) { accepted += request }
    override fun reply(request: String, text: String) { replies += text }
    override fun say(text: String) = error("Die Figur meldet sich nicht von selbst")
    override fun activity(line: String) { log += line }
    override fun idle(): Boolean = true
    override fun later(action: () -> Unit) = error("Die Figur braucht kein später")
    override fun afterMillis(millis: Long, action: () -> Unit) { timers += Timer(now + millis, order++, action) }
    override fun internetMode(): InternetAccessMode = InternetAccessMode.OFF
    override fun confirmWeb(call: WebToolRequest, explanation: String?, notGranted: String?,
                            completed: (ApprovedWebResearchSession?) -> Unit) = error("Die Figur geht nicht ins Internet")
    override fun <T> webRead(session: ApprovedWebResearchSession, request: String, label: String, allowedHosts: Set<String>,
                             read: (fetch: (String, String) -> String) -> T, done: (Result<T>) -> Unit) =
        error("Die Figur geht nicht ins Internet")
    override fun <T> runJob(request: String, label: String, work: () -> T, done: (Result<T>) -> Unit) =
        error("Die Figur braucht keine Arbeitsspur")
    override fun stage(key: String, payload: JSONObject?) { staged += key to payload }
    override fun panel(display: JSONObject?) = error("Die Figur stellt keine Anzeige auf")
    override fun launch(intent: Intent): Boolean = error("Die Figur startet nichts")
    override fun requestPermissions(permissions: Array<String>, done: (Boolean) -> Unit) = error("keine Berechtigung")
    override fun hasPermission(permission: String): Boolean = false
    override fun figureStage(): FigureStage? = figure

    /** The last record "figure" on the stage. */
    val figureRecord: JSONObject? get() = staged.lastOrNull { it.first == "figure" }?.second

    /** Lets [millis] pass; every timer due by then runs at its own time, in order. */
    fun pass(millis: Long) {
        val end = now + millis
        while (true) {
            val next = timers.filter { it.due <= end }.minWithOrNull(compareBy<Timer>({ it.due }, { it.order })) ?: break
            timers.remove(next)
            now = maxOf(now, next.due)
            next.action()
        }
        now = end
    }

    /** The Activity was paused and its handler dropped the timers (they never run). */
    fun dropTimers() = timers.clear()
}

/** The stage as AgentActivity has it: the real relay, fed with snapshots and a figure folder of the test's choice. */
internal class FigureBench(var manifestText: String? = null, var files: Set<String> = emptySet()) {
    var shown = true
    var narrow = false
    var opened = 0
    var openFails = false
    val relay = FigureStageRelay(shown = { shown }, narrowNow = { narrow },
        open = { name ->
            opened++
            if (openFails) throw FileNotFoundException(name)
            if (name == FigureStage.MANIFEST) manifestText?.byteInputStream() else null
        },
        list = { files.toTypedArray() })
    val host = FigureFakeHost(relay)
    val lane = OwnerFigureLane(host, wallClock = { BEFORE_RIG_EXPIRY })

    /** The stage is given [snapshot], as in syncCommand03HtmlState. */
    fun present(snapshot: JSONObject = snapshot()) = relay.presented(snapshot)

    companion object {
        /** 18.12.2026 12:00 UTC: Meshy still keeps the rig. */
        const val BEFORE_RIG_EXPIRY = 1_797_595_200_000L

        /** A full figure: every occasion has a clip; the pointing clips last [pointingSeconds]. */
        fun fullManifest(pointingSeconds: Double = 3.0): String =
            manifest(Occasion.entries.map { clipJson(it, if (it.pointing) pointingSeconds else 3.0) })

        fun snapshot(presence: String = "SPEAKING", displays: List<String> = listOf("D1", "D2"), focus: Any? = JSONObject.NULL,
                     open: Boolean = true, mode: String = "talk", quality: String = "FULL", busy: Boolean = false,
                     cloudBrain: Boolean = true, scene: Any? = JSONObject.NULL, rest: Any? = null): JSONObject {
            val snapshot = JSONObject().put("busy", busy).put("presence", presence).put("quality", quality)
                .put("cloudBrain", cloudBrain).put("scene", scene)
                .put("holo", JSONObject().put("open", open).put("mode", mode).put("focus", focus).put("board", JSONObject.NULL)
                    .put("displays", JSONArray(displays.map { JSONObject().put("slot", it).put("live", true) })))
            if (rest != null) snapshot.put("rest", rest)
            return snapshot
        }
    }
}

/** Lane FIGURE: the owner's word, the stage's record "figure", the honest answer while no full figure is installed. */
class OwnerFigureLaneTest {
    private val body = "Zeig dich ganz"
    private val head = "Zeig nur deinen Kopf"
    private val auto = "Entscheide wieder selbst, wie du dich zeigst"

    @Test fun takesExactlyTheThreeWishesOfFigureWishes() {
        val bench = FigureBench()
        assertEquals(OwnerIntentLane.FIGURE, bench.lane.lane)
        for (sentence in listOf(body, head, auto, "Kannst du dich ganz zeigen?", "Zeig mir deinen ganzen Körper",
            "Geh wieder zurück zu deinem Kopf")) {
            assertTrue(sentence, bench.lane.accepts(sentence))
            assertNotNull(sentence, FigureWishes.parse(sentence))
        }
        // Recognising is pure: nothing was shown, said, staged or planned.
        assertTrue(bench.host.accepted.isEmpty() && bench.host.replies.isEmpty() && bench.host.staged.isEmpty())
        assertTrue(bench.host.timerDues.isEmpty())
        assertEquals(OwnerWish.AUTO, bench.lane.wish)
    }

    @Test fun refusesTheSentencesOfTheNeighbouringAreas() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        val neighbours = listOf(
            "Ruf Anna an", "Schreib Anna auf WhatsApp, dass ich später komme", "Fass mir die Nachrichten zusammen",
            "Zeig mir die verpassten Anrufe", "Schalte den Fernseher ein", "Mach das Licht im Wohnzimmer aus",
            "Wie ist der Reifendruck vom Auto?", "Spiel Musik von Queen", "Spiel das Video auf YouTube",
            "Navigiere nach Graz", "Wie weit ist es bis Linz?", "Öffne die Akte Muster", "Fass den Akt zusammen",
            "Mach mir ein PDF aus dem Bericht", "Schreib mir einen Brief an die Versicherung", "Programmiere mir ein Spiel",
            "Wo ist die ISS gerade?", "Wo ist der nächste Supermarkt?", "Wie wird das Wetter morgen?",
            "Was steht heute im Kalender?", "Zeig mir den menschlichen Körper", "Zeig mir nur den Kopf der Statue",
            "Zeig mir deinen Kalender", "Winke mal", "Entscheide selbst", "Entscheide selbst, was wir heute kochen",
            "Warum zeigst du dich nicht ganz?", "Wie viel kostet die Figur?", "Zeig dich nicht ganz", "Stopp")
        for (sentence in neighbours) {
            assertFalse(sentence, bench.lane.accepts(sentence))
            assertFalse(sentence, bench.lane.handle(sentence))
        }
        assertTrue(bench.host.accepted.isEmpty() && bench.host.replies.isEmpty() && bench.host.staged.isEmpty())
        assertEquals(OwnerWish.AUTO, bench.lane.wish)
    }

    @Test fun isRegisteredOnceAndWinsItsSentencesInTheSwitch() {
        val bench = FigureBench()
        val lanes = OwnerAreaRegistry.lanes(bench.host)
        assertEquals(1, lanes.count { it.lane == OwnerIntentLane.FIGURE })
        assertTrue(lanes.single { it.lane == OwnerIntentLane.FIGURE } is OwnerFigureLane)
        val switch = OwnerAreaLanes(lanes)
        assertEquals(OwnerIntentLane.FIGURE, switch.winner(body))
        assertEquals(OwnerIntentLane.FIGURE, switch.winner(head))
        assertEquals(OwnerIntentLane.FIGURE, switch.winner(auto))
        assertNull(switch.winner("Zeig mir den menschlichen Körper"))
        assertTrue(switch.conflicts.isEmpty())
        // Nothing asks the owner anything: an answer never goes to this lane first.
        assertFalse(switch.serve("Ja"))
    }

    @Test fun aHostWithoutTheStageCanBuildTheLaneAndRecognise() {
        // Like the recogniser overlap test: a host that throws on everything but the defaults.
        val host = object : OwnerAreaHost by FigureFakeHost(null) {
            override fun stage(key: String, payload: JSONObject?) = error("Erkennen zeigt nichts")
            override fun afterMillis(millis: Long, action: () -> Unit) = error("Erkennen plant nichts")
            override fun activity(line: String) = error("Erkennen schreibt nichts")
            override fun figureStage(): FigureStage? = null
        }
        val lane = OwnerFigureLane(host)
        assertTrue(lane.accepts(body))
        assertFalse(lane.accepts("Ruf Anna an"))
    }

    @Test fun theWholeFigureIsNotBuiltInYetAndTheAnswerSaysWhatIsMissingAndWhatItCosts() {
        val bench = FigureBench()
        bench.present()
        assertTrue(bench.lane.handle(body))
        assertEquals(listOf(body), bench.host.accepted)
        assertEquals(OwnerWish.BODY, bench.lane.wish)
        val reply = bench.host.replies.single()
        assertTrue(reply, reply.startsWith("Meine Ganzkörper-Figur ist noch nicht eingebaut, deshalb bleibt es beim Kopf."))
        // The order list of MeshyShoppingList, line by line, with the sums the owner approves – nothing is ordered.
        MeshyShoppingList.plan(MeshyShoppingList.covered(), rigAlive = true).lines().forEach { line ->
            assertTrue(line, reply.contains(line))
        }
        assertTrue(reply, reply.contains("Nötig: 36 Credits · Zugaben: 15 Credits · zusammen: 51 Credits"))
        assertTrue(reply, reply.contains("Ruhig stehen: Bibliothek Nr. 0 „Idle“ – 3 Credits"))
        // Finding of the check (pruefung:avatar 2): the price of applying a generated motion is an assumption.
        assertTrue(reply, reply.contains("Die 3 Credits fürs Übertragen einer erzeugten Bewegung auf die Figur sind geschätzt"))
        assertTrue(reply, reply.contains("Das Skelett der Figur hält Meshy bis 21.12.2026, 06:22 Uhr UTC bereit, danach kommen 5 Credits"))
        assertTrue(reply, reply.contains("vorher entscheidest du, ob es bei ihr bleibt"))
        assertTrue(reply, reply.contains("Danach braucht die Bühne noch einen Zeichner für die Figur."))
        assertTrue(reply, reply.endsWith("Bestellt habe ich nichts."))
        // The stage keeps the head, for the reason that is true.
        val record = bench.host.figureRecord!!
        assertEquals("head", record.getString("mode"))
        assertEquals(Reason.NO_FIGURE.name, record.getString("reason"))
        assertTrue(record.isNull("figure") && record.isNull("clip") && record.isNull("transition") && record.isNull("occasion"))
        assertEquals(listOf("FIGUR · Wunsch: ganze Figur · Bühne: Kopf (${Reason.NO_FIGURE.label})"), bench.host.log)
        // Nothing waits: without a figure there is never a recheck.
        assertTrue(bench.host.timerDues.isEmpty())
    }

    @Test fun afterTheRigExpiredTheNewSkeletonIsInTheList() {
        val bench = FigureBench()
        val late = OwnerFigureLane(bench.host, wallClock = { MeshyClipCatalog.FIGURE.rigExpiresAtEpochMillis })
        assertTrue(late.handle(body))
        val reply = bench.host.replies.single()
        assertTrue(reply, reply.contains("Figur erneut mit Skelett versehen (das alte ist bei Meshy gelöscht) – 5 Credits"))
        assertTrue(reply, reply.contains("Nötig: 41 Credits · Zugaben: 15 Credits · zusammen: 56 Credits"))
        assertFalse(reply, reply.contains("hält Meshy bis"))
    }

    @Test fun headAndAutoAreTakenAndSayThatTheFigureIsNotThereYet() {
        val bench = FigureBench()
        bench.present()
        assertTrue(bench.lane.handle(head))
        assertEquals(OwnerWish.HEAD, bench.lane.wish)
        assertEquals("Gut, ab jetzt zeige ich nur meinen Kopf. Das gilt, bis du mich wieder selbst entscheiden lässt " +
            "oder die App neu startet. Die Ganzkörper-Figur ist ohnehin noch nicht eingebaut.", bench.host.replies.last())
        assertEquals(Reason.OWNER_HEAD.name, bench.host.figureRecord!!.getString("reason"))
        assertTrue(bench.lane.handle(auto))
        assertEquals(OwnerWish.AUTO, bench.lane.wish)
        assertEquals("Gut, ich entscheide wieder selbst, wann ich mich ganz zeige. Solange meine Ganzkörper-Figur nicht " +
            "eingebaut ist, bleibt es beim Kopf.", bench.host.replies.last())
        assertEquals(Reason.NO_FIGURE.name, bench.host.figureRecord!!.getString("reason"))
        assertEquals(listOf(head, auto), bench.host.accepted)
    }

    @Test fun withoutAShownStageTheMomentIsUnreadableAndTheHeadStays() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        bench.present()
        bench.shown = false
        assertTrue(bench.lane.handle(body))
        assertEquals(Reason.UNREADABLE.name, bench.host.figureRecord!!.getString("reason"))
        assertEquals("Gut, ich zeige mich ganz, sobald es geht. Gerade kann ich den Zustand der Bühne nicht lesen, " +
            "deshalb bleibt es vorerst beim Kopf.", bench.host.replies.single())
    }

    @Test fun theRecordFollowsEverySnapshotAndOnlyAChangeReachesTheStage() {
        val bench = FigureBench()
        repeat(5) { bench.present() }
        bench.present(FigureBench.snapshot(presence = "IDLE", displays = emptyList()))
        // Five snapshots, one record: the decision did not change.
        assertEquals(1, bench.host.staged.size)
        assertEquals("figure", bench.host.staged.single().first)
        assertEquals(Reason.NO_FIGURE.name, bench.host.figureRecord!!.getString("reason"))
        // No clock of its own: nothing is planned when nothing is pending.
        assertTrue(bench.host.timerDues.isEmpty())
        // The manifest is looked for once.
        assertEquals(1, bench.opened)
    }

    @Test fun anInstalledFigureComesWhenAnAnswerExplainsAndLeavesAfterItsHolds() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        val start = bench.host.now
        bench.present()
        // The need must last 700 ms: the head stays, and the lane asks again exactly then – through the host.
        assertEquals("head", bench.host.figureRecord!!.getString("mode"))
        assertEquals(Reason.SETTLING.name, bench.host.figureRecord!!.getString("reason"))
        assertEquals(listOf(start + 700), bench.host.timerDues)
        repeat(3) { bench.present() }
        assertEquals("Snapshots in the wait plan no second recheck", listOf(start + 700), bench.host.timerDues)
        bench.host.pass(700)
        val shown = bench.host.figureRecord!!
        assertEquals("body", shown.getString("mode"))
        assertEquals(Reason.EXPLAINING.name, shown.getString("reason"))
        assertEquals(FIGURE_FILE, shown.getJSONObject("figure").getString("file"))
        assertEquals(Occasion.EXPLAIN.name, shown.getString("occasion"))
        assertEquals("clip-EXPLAIN", shown.getJSONObject("clip").getString("name"))
        assertTrue(shown.getJSONObject("clip").getBoolean("loop"))
        assertEquals("clip-ENTER", shown.getJSONObject("transition").getString("name"))
        // The answer is over: the body stays its minimum time, then leaves by itself with its exit.
        bench.present(FigureBench.snapshot(presence = "IDLE"))
        assertEquals(Reason.HOLDING.name, bench.host.figureRecord!!.getString("reason"))
        bench.host.pass(10_000)
        val back = bench.host.figureRecord!!
        assertEquals("head", back.getString("mode"))
        assertEquals(Reason.JUST_TALKING.name, back.getString("reason"))
        assertEquals("clip-LEAVE", back.getJSONObject("transition").getString("name"))
        assertTrue(bench.host.timerDues.isEmpty())
    }

    @Test fun aPointingOccasionWithoutItsOwnClipPlaysTheLoopingExplainClip() {
        // Finding of the check (pruefung:avatar 3): the occasion stays the pointing one, the clip is the explain loop;
        // the record carries the clip's own `loop`, which is what the page plays by.
        val bench = FigureBench(manifest(listOf(clipJson(Occasion.STAND), clipJson(Occasion.EXPLAIN))), setOf(FIGURE_FILE))
        bench.present(FigureBench.snapshot(focus = "D1"))
        bench.host.pass(700)
        val record = bench.host.figureRecord!!
        assertEquals("body", record.getString("mode"))
        assertEquals(Occasion.POINT_UP_LEFT.name, record.getString("occasion"))
        assertEquals("clip-EXPLAIN", record.getJSONObject("clip").getString("name"))
        assertTrue(record.getJSONObject("clip").getBoolean("loop"))
    }

    @Test fun theOwnersWordBringsAnInstalledFigureAtOnceAndTakesItAwayAtOnce() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        bench.present(FigureBench.snapshot(presence = "IDLE", displays = emptyList()))
        assertTrue(bench.lane.handle(body))
        assertEquals("Gut, ich zeige mich ganz.", bench.host.replies.last())
        assertEquals("body", bench.host.figureRecord!!.getString("mode"))
        assertEquals(Reason.OWNER_BODY.name, bench.host.figureRecord!!.getString("reason"))
        assertTrue(bench.lane.handle(head))
        assertEquals("Gut, ab jetzt zeige ich nur meinen Kopf. Das gilt, bis du mich wieder selbst entscheiden lässt " +
            "oder die App neu startet.", bench.host.replies.last())
        assertEquals("head", bench.host.figureRecord!!.getString("mode"))
        assertEquals(Reason.OWNER_HEAD.name, bench.host.figureRecord!!.getString("reason"))
        // The head wish holds against an answer that would bring the body by itself.
        bench.present()
        bench.host.pass(10_000)
        assertEquals("head", bench.host.figureRecord!!.getString("mode"))
        assertTrue(bench.lane.handle(auto))
        assertEquals("Gut, ich entscheide wieder selbst, wann ich mich ganz zeige.", bench.host.replies.last())
    }

    @Test fun anInstalledFigureThatCannotComeNowSaysWhy() {
        fun answer(snapshot: JSONObject, narrow: Boolean = false): Pair<String, String> {
            val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
            bench.narrow = narrow
            bench.present(snapshot)
            assertTrue(bench.lane.handle(body))
            return bench.host.figureRecord!!.getString("reason") to bench.host.replies.single()
        }
        val quiet = FigureBench.snapshot(presence = "IDLE", displays = emptyList())
        val cases = listOf(
            answer(quiet, narrow = true) to (Reason.NARROW_STAGE to "Auf dem schmalen Bildschirm ist kein Platz für die ganze Figur – aufgeklappt schon."),
            answer(FigureBench.snapshot(presence = "IDLE", open = false)) to (Reason.DECK_CLOSED to "Dafür muss das Holo-Deck an sein; jetzt ist es aus."),
            answer(FigureBench.snapshot(presence = "IDLE", mode = "cinema")) to (Reason.CINEMA to "Gerade läuft ein Video, danach."),
            answer(FigureBench.snapshot(presence = "IDLE", scene = JSONObject().put("kind", "mail"))) to
                (Reason.WORK_SCENE to "Gerade belegt eine Arbeitsszene die Bühne, danach."),
            answer(FigureBench.snapshot(presence = "THINKING", cloudBrain = false)) to
                (Reason.RESTING to "Gerade ruht die Bühne, damit das Gerät kühl bleibt."),
            // Board 050: the Wärme area's rest level rests the figure at every level but "awake".
            answer(FigureBench.snapshot(presence = "IDLE", rest = JSONObject().put("level", "calm"))) to
                (Reason.RESTING to "Gerade ruht die Bühne, damit das Gerät kühl bleibt."),
            answer(FigureBench.snapshot(presence = "IDLE", quality = "REDUCED")) to
                (Reason.HEAT to "Das Gerät ist warm; bis es abgekühlt ist, bleibt es beim Kopf."),
            answer(FigureBench.snapshot(presence = "IDLE", quality = "BALANCED")) to
                (Reason.WARM to "Das Gerät ist leicht warm, und die Figur bewegt sich nur bei voller Leistung; bis dahin bleibt es beim Kopf."))
        for ((got, expected) in cases) {
            assertEquals(expected.first.name, got.first)
            assertEquals("Gut, ich zeige mich ganz, sobald es geht. " + expected.second, got.second)
        }
        // Awake, the same quiet stage shows the body at once.
        assertEquals(Reason.OWNER_BODY.name to "Gut, ich zeige mich ganz.",
            answer(FigureBench.snapshot(presence = "IDLE", rest = JSONObject().put("level", "awake"))))
    }

    @Test fun theBodyLeavesWhenTheStageComesToRest() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        bench.present(FigureBench.snapshot(presence = "IDLE", displays = emptyList(), rest = JSONObject().put("level", "awake")))
        assertTrue(bench.lane.handle(body))
        assertEquals("body", bench.host.figureRecord!!.getString("mode"))
        bench.present(FigureBench.snapshot(presence = "IDLE", displays = emptyList(), rest = JSONObject().put("level", "calm")))
        assertEquals("head", bench.host.figureRecord!!.getString("mode"))
        assertEquals(Reason.RESTING.name, bench.host.figureRecord!!.getString("reason"))
        // The wish stands: once the stage is awake again, the figure is back.
        bench.present(FigureBench.snapshot(presence = "IDLE", displays = emptyList(), rest = JSONObject().put("level", "awake")))
        bench.host.pass(5_000)
        assertEquals("body", bench.host.figureRecord!!.getString("mode"))
    }

    @Test fun aRecheckTheHostDroppedIsPlannedAgain() {
        val bench = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE))
        bench.present()
        assertEquals(1, bench.host.timerDues.size)
        bench.host.dropTimers()
        bench.host.pass(1_000)
        // Overdue and never run: the next snapshot plans the recheck anew instead of waiting for it forever.
        bench.present()
        assertEquals("body", bench.host.figureRecord!!.getString("mode"))
        bench.present(FigureBench.snapshot(presence = "IDLE"))
        assertEquals(1, bench.host.timerDues.size)
        bench.host.dropTimers()
        bench.host.pass(20_000)
        bench.present(FigureBench.snapshot(presence = "IDLE"))
        assertEquals("head", bench.host.figureRecord!!.getString("mode"))
    }

    @Test fun aManifestThatCannotBeUsedLeavesTheHeadAndSaysSoInTheLog() {
        val broken = FigureBench("{\"schema\":\"continuum.avatar.figure.v0\"}", setOf(FIGURE_FILE))
        broken.present()
        assertEquals(listOf("FIGUR · Verzeichnis der Figur unlesbar · es bleibt beim Kopf"), broken.host.log)
        assertEquals(Reason.NO_FIGURE.name, broken.host.figureRecord!!.getString("reason"))
        assertTrue(broken.lane.handle(body))
        assertTrue(broken.host.replies.single().startsWith("Meine Ganzkörper-Figur ist noch nicht eingebaut"))

        val missing = FigureBench(FigureBench.fullManifest(), emptySet())
        missing.present()
        assertEquals(listOf("FIGUR · Datei $FIGURE_FILE fehlt · es bleibt beim Kopf"), missing.host.log)
        assertEquals(Reason.NO_FIGURE.name, missing.host.figureRecord!!.getString("reason"))

        val unreadable = FigureBench(FigureBench.fullManifest(), setOf(FIGURE_FILE)).apply { openFails = true }
        unreadable.present()
        assertTrue(unreadable.host.log.isEmpty())
        assertEquals(Reason.NO_FIGURE.name, unreadable.host.figureRecord!!.getString("reason"))
    }

    @Test fun theWishOutlivesAConversationChange() {
        val bench = FigureBench()
        val switch = OwnerAreaLanes(listOf(bench.lane))
        assertTrue(switch.handle(head))
        switch.reset()
        assertEquals(OwnerWish.HEAD, bench.lane.wish)
    }

    /**
     * The figure follows the stage's rest (the head while it rests, the body once it speaks): its record must not wake
     * the resting stage again, or the stage never comes to rest and the figure changes every few seconds
     * (Gegenprüfung avatar, board 111). Every other area record still wakes it. Reads the activity source.
     */
    @Test
    fun theFiguresRecordNeverWakesTheRestingStage() {
        val activity = listOf(java.io.File("src/main/java/at/heinz/deviceai/AgentActivity.kt"),
            java.io.File("app/src/main/java/at/heinz/deviceai/AgentActivity.kt")).first { it.isFile }.readText()
        val stage = activity.substringAfter("override fun stage(key: String, payload: org.json.JSONObject?) {")
            .substringBefore("\n        }")
        assertTrue(stage, stage.contains("if (key != at.heinz.deviceai.avatar.stagecraft.OwnerFigureLane.KEY) stageRestChanged()"))
        assertEquals(stage, 1, Regex("stageRestChanged\\(\\)").findAll(stage).count())
        assertEquals("figure", OwnerFigureLane.KEY)
    }
}
