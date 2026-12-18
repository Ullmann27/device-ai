package at.heinz.deviceai.smarthome

import at.heinz.deviceai.lanes.OwnerAreaLane
import at.heinz.deviceai.lanes.OwnerAreaLanes
import at.heinz.deviceai.understanding.OwnerIntentLane
import org.json.JSONArray
import org.json.JSONObject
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

    // ── recogniser: gaps the counter-check's sentence probe found ───────────────────────────────────────────

    @Test fun anOrderAddressedByNameIsTakenLikeInTheOtherLanes() {
        listOf("Continuum, schalte den Fernseher ein", "Jarvis, Fernseher aus", "Hey Continuum, mach den TV an",
            "Hallo Jarvis, such meine Geräte im WLAN").forEach { assertTrue(it, lane.accepts(it)) }
        // The name turns no question, no neighbour's sentence and not itself into an order.
        listOf("Continuum, ist der Fernseher an?", "Continuum, wo ist Anna", "Continuum", "Continuum, auf Wiedersehen")
            .forEach { assertFalse(it, lane.accepts(it)) }
    }

    @Test fun tvAfterTheVerbOfAnOrderIsTheTelevision() {
        listOf("Schalte TV ein", "Mach TV aus", "Stell TV leiser").forEach { assertTrue(it, lane.accepts(it)) }
        listOf("Schalte TV nicht ein", "Schalte den TV in zehn Minuten aus", "Mach TV Spielfilm auf")
            .forEach { assertFalse(it, lane.accepts(it)) }
    }

    @Test fun nochLauterRightAfterATelevisionOrder() {
        offered()
        assertTrue(OwnerAreaLanes(listOf(lane)).serve("Ja"))
        val more = listOf("Noch lauter", "Mach noch etwas leiser", "Noch ein bisschen leiser", "Viel lauter")
        more.forEach { assertFalse("ohne Befehl davor: $it", lane.accepts(it)) }
        assertTrue(lane.accepts("Fernseher lauter") && lane.handle("Fernseher lauter"))
        more.forEach { assertTrue(it, lane.accepts(it)) }
        assertTrue(lane.handle("Noch lauter"))
        assertEquals(listOf("KEY_VOLUP", "KEY_VOLUP"), samsung.keys)
        assertFalse(lane.accepts("Noch"))
    }

    // ── LG: the station list comes as one large message ─────────────────────────────────────────────────────

    /**
     * A station as webOS lists it, BUILT after the field names of `getChannelList` replies: some seventy properties
     * per station (flags, favourite slots, tuning data). Values are invented.
     */
    private fun lgStation(index: Int): JSONObject {
        val row = JSONObject().put("channelId", "3_23_${index}_0_1003_${index}_0").put("channelNumber", index.toString())
            .put("channelName", "Sender $index").put("channelMode", "Satellite").put("channelType", "Satellite Digital TV")
            .put("imgUrl", "http://example.invalid/logo/$index.png").put("satelliteName", "Satellit A")
        ('A'..'X').forEach { row.put("favoriteIdx$it", 250) }
        listOf("skipped", "locked", "descrambled", "scrambled", "fineTuned", "HDTV", "Invisible", "TV", "DTV", "ATV", "Data",
            "Radio", "Numeric", "PrimaryCh", "specialService", "payChan", "otuFlag", "satelliteLcn", "waterMarked")
            .forEach { row.put(it, false) }
        listOf("Frequency", "shortCut", "Bandwidth", "serviceType", "physicalNumber", "sourceIndex", "display",
            "CASystemIDListCount").forEach { row.put(it, index % 7) }
        return row
    }

    @Test fun aSatelliteSizedLgStationListIsReadWhole() {
        val stations = JSONArray().apply { (1..3_500).forEach { put(lgStation(it)) } }
        val text = JSONObject().put("type", "response").put("id", "2")
            .put("payload", JSONObject().put("returnValue", true).put("channelList", stations)).toString()
        // Of the order of the 4 316 809-byte message openHAB's LG binding met on webOS 8.
        assertTrue(text.length.toString(), text.length > 3_000_000)
        val reply = LgWebOsMessages.reply(text)
        assertTrue(reply.toString().take(80), reply is LgReply.Response)
        assertEquals(3_500, LgWebOsMessages.channels((reply as LgReply.Response).payload).size)
    }

    @Test fun theTransportKeepsEveryMessageTheLgReaderAccepts() {
        // The socket dropped texts over 256 000 characters before the reader (1 000 000) ever saw them.
        assertTrue(AndroidHomeTransport.MAX_TEXT >= LgWebOsMessages.MAX_REPLY)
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
