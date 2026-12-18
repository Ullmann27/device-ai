package at.heinz.deviceai.lanes

import at.heinz.deviceai.understanding.OwnerIntentLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerAreaLanesTest {
    private class Fake(override val lane: OwnerIntentLane, private val words: Set<String>,
                       private val asks: Boolean = false) : OwnerAreaLane {
        val handled = mutableListOf<String>()
        val answered = mutableListOf<String>()
        var asking = asks
        var resets = 0
        override fun accepts(request: String) = words.any { request.contains(it, ignoreCase = true) }
        override fun handle(request: String): Boolean { handled += request; return true }
        override fun awaitingAnswer() = asking
        override fun answer(request: String): Boolean {
            if (request.trim().lowercase() != "ja") return false
            answered += request; asking = false; return true
        }
        override fun reset() { resets++; asking = false }
    }

    @Test fun firstLaneInOrderWinsRegardlessOfRegistration() {
        val world = Fake(OwnerIntentLane.WORLDVIEW, setOf("wo ist"))
        val phone = Fake(OwnerIntentLane.PHONE, setOf("anruf", "wo ist"))
        val lanes = OwnerAreaLanes(listOf(world, phone))
        assertEquals(listOf(OwnerIntentLane.PHONE, OwnerIntentLane.WORLDVIEW), lanes.lanes)
        assertTrue(lanes.handle("Wo ist mein letzter Anruf"))
        assertEquals(1, phone.handled.size)
        assertTrue(world.handled.isEmpty())
        assertEquals(1, lanes.conflicts.size)
        assertEquals(listOf(OwnerIntentLane.PHONE, OwnerIntentLane.WORLDVIEW), lanes.conflicts.single().second)
    }

    @Test fun nothingAcceptedKeepsTheRouteToTheModel() {
        val lanes = OwnerAreaLanes(listOf(Fake(OwnerIntentLane.MEDIA, setOf("spiel"))))
        assertFalse(lanes.handle("Erklär mir die Relativitätstheorie"))
        assertNull(lanes.winner("Erklär mir die Relativitätstheorie"))
        assertTrue(lanes.conflicts.isEmpty())
    }

    @Test fun anOpenQuestionGetsItsAnswerFirstAndAnOtherSentenceDropsIt() {
        val phone = Fake(OwnerIntentLane.PHONE, setOf("anruf"), asks = true)
        val lanes = OwnerAreaLanes(listOf(phone))
        assertTrue(lanes.serve("Ja"))
        assertEquals(listOf("Ja"), phone.answered)
        phone.asking = true
        assertFalse(lanes.serve("Wie spät ist es?"))
        assertEquals(1, phone.resets)
        assertFalse(phone.awaitingAnswer())
        assertFalse(lanes.serve("Ja"))
    }

    @Test fun aThrowingRecogniserIsSkipped() {
        val broken = object : OwnerAreaLane {
            override val lane = OwnerIntentLane.CAR
            override fun accepts(request: String): Boolean = error("kaputt")
            override fun handle(request: String) = true
        }
        val media = Fake(OwnerIntentLane.MEDIA, setOf("spiel"))
        val log = mutableListOf<String>()
        val lanes = OwnerAreaLanes(listOf(broken, media), log = { log += it })
        assertTrue(lanes.handle("Spiel Musik"))
        assertEquals(1, media.handled.size)
        assertTrue(log.single().contains("CAR"))
    }

    @Test fun aLaneThatThrowsOnResetDoesNotKeepTheOthersOpen() {
        // STOP and a change of conversation reset every lane: one broken lane must not leave the lanes after it with
        // their question or their read under way. Logged like a throwing recogniser.
        val broken = object : OwnerAreaLane {
            override val lane = OwnerIntentLane.CAR
            override fun accepts(request: String) = false
            override fun handle(request: String) = false
            override fun reset() { error("kaputt") }
        }
        val media = Fake(OwnerIntentLane.MEDIA, setOf("spiel"), asks = true)
        val log = mutableListOf<String>()
        val lanes = OwnerAreaLanes(listOf(media, broken), log = { log += it })
        assertEquals(listOf(OwnerIntentLane.CAR, OwnerIntentLane.MEDIA), lanes.lanes)
        lanes.reset()
        assertEquals(1, media.resets)
        assertFalse(media.awaitingAnswer())
        assertEquals("Spur CAR warf beim Zurücksetzen: IllegalStateException", log.single())
    }

    @Test(expected = IllegalArgumentException::class)
    fun twoLanesOfOneAreaAreRefused() {
        OwnerAreaLanes(listOf(Fake(OwnerIntentLane.MEDIA, setOf("a")), Fake(OwnerIntentLane.MEDIA, setOf("b"))))
    }

    @Test fun theOrderPlacesNewAreasBetweenTheirNeighbours() {
        val order = at.heinz.deviceai.understanding.OwnerIntentOrder.PROPOSED
        assertTrue(order.indexOf(OwnerIntentLane.CAR) in (order.indexOf(OwnerIntentLane.DEVICE_HOME) + 1) until order.indexOf(OwnerIntentLane.MEDIA))
        assertTrue(order.indexOf(OwnerIntentLane.NAVIGATION) < order.indexOf(OwnerIntentLane.WORLDVIEW))
        assertTrue(order.indexOf(OwnerIntentLane.DOCUMENT) < order.indexOf(OwnerIntentLane.CODING))
        assertEquals(OwnerIntentLane.WORLDVIEW, order.last())
    }
}
