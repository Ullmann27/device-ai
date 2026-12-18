package at.heinz.deviceai.smarthome

import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Counter-check of the Zuhause connection (wave 3): cases the first tests left out. The owner's yes to a pairing
 * belongs to the conversation and the turn in which he was asked – the app never resets the area lanes when the chat
 * changes, and some sentences are taken before the area lanes see them. Names, addresses and keys are made up.
 */
class HomeCounterCheckTest {
    private val host = FakeAreaHost()
    private val net = FakeHomeNet()
    private val store = MemoryTvStore()
    private val lane = OwnerHomeLane(host, { store }, { net })
    private val samsung = FakeSamsungTv("192.168.1.20")

    /** The lane has asked „Soll ich mich mit ihm koppeln?“; nothing has been opened on the television yet. */
    private fun offered() {
        net.devices[samsung.address] = samsung
        net.answers = listOf(ssdpAnswer(samsung.address, HomeDeviceCatalog.SAMSUNG_REMOTE))
        assertTrue(lane.accepts("Koppel den Fernseher") && lane.handle("Koppel den Fernseher"))
        assertTrue(lane.awaitingAnswer())
        assertEquals(listOf("search"), net.outward)
    }

    private fun nothingPaired() {
        assertEquals(listOf("search"), net.outward)
        assertEquals(0, samsung.prompts)
        assertTrue(store.tvs.isEmpty())
    }

    // ── consent: the very next sentence, in the same conversation ───────────────────────────────────────────

    @Test fun aYesInAnotherConversationPairsNothing() {
        offered()
        host.sessionId = "sitzung-2"
        assertFalse(lane.awaitingAnswer())
        assertFalse(OwnerAreaLanes(listOf(lane)).serve("Ja"))
        nothingPaired()
    }

    @Test fun aYesAfterASentenceOfAnotherRoutePairsNothing() {
        offered()
        // „Systemcheck“ is taken before the area lanes (AgentActivity.sendCurrentInput); the app counts it as the
        // owner's turn, the home lane never sees it. The „Ja“ after it answers something else.
        host.acceptOwnerTurn("Systemcheck")
        assertFalse(lane.awaitingAnswer())
        assertFalse(OwnerAreaLanes(listOf(lane)).serve("Ja"))
        nothingPaired()
    }

    @Test fun aStaleQuestionLeavesTheYesToTheLaneThatAskedIt() {
        offered()
        host.sessionId = "sitzung-2"
        // In the new chat the media lane (later in the fixed order) asked something; the yes is its answer.
        val media = AskingLane(OwnerIntentLane.MEDIA).apply { asked = true }
        assertTrue(OwnerAreaLanes(listOf(lane, media)).serve("Ja"))
        assertEquals(listOf("Ja"), media.answers)
        nothingPaired()
    }

    @Test fun theNextSentenceInTheSameConversationIsStillTheAnswer() {
        offered()
        assertTrue(OwnerAreaLanes(listOf(lane)).serve("Ja"))
        assertEquals(1, samsung.prompts)
        assertEquals(1, store.tvs.size)
        assertFalse(lane.awaitingAnswer())
    }
}

/** A lane of another area that has just asked the owner something. */
private class AskingLane(override val lane: OwnerIntentLane) : OwnerAreaLane {
    var asked = false
    val answers = mutableListOf<String>()
    override fun accepts(request: String): Boolean = false
    override fun handle(request: String): Boolean = false
    override fun awaitingAnswer(): Boolean = asked
    override fun answer(request: String): Boolean {
        answers += request
        asked = false
        return true
    }
    override fun reset() {
        asked = false
    }
}
