package at.heinz.deviceai.gmail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The owner's STOP in AgentActivity (button, „■“ while busy, the stage's STOP) frees the lane at once and calls
 * [OwnerMailDirector.stop]: a running Gmail job ends at its next check, nothing is reported as done, and the lane says
 * that it stopped. Without a running job nothing happens. Addresses and texts are invented.
 */
class OwnerMailStopTest {
    private val now = Instant.parse("2026-11-19T09:00:00Z")

    private fun lane(vararg rights: GmailCapability): Pair<HeldMailHost, OwnerMailDirector> {
        val inner = MailHarness(now = now).also { it.connected(*rights) }
        inner.gmail.add(Mails.message("m1", "Anna Beispiel <anna@example.org>", "Rechnung November", now.toEpochMilli() - 3_600_000L,
            body = "Hallo,\nbitte zahle die Rechnung bis Freitag."))
        val host = HeldMailHost(inner)
        return host to OwnerMailDirector(host)
    }

    private fun OwnerMailDirector.say(text: String): Boolean = handles(text) && handle(text)

    @Test fun theOwnersStopEndsARunningGmailJobAtItsNextCheck() {
        val (host, lane) = lane(GmailCapability.READ)
        assertTrue(lane.say("Zeig mir neue Mails"))
        assertTrue(lane.stop())
        assertEquals("GMAIL · Stopp angefordert", host.inner.activities.last())
        host.release()
        assertTrue("no request goes out after the stop", host.inner.gmail.requests.isEmpty())
        assertEquals(MailLaneOutcome.Stopped, host.inner.mailOutcomes.last())
        assertTrue(host.inner.chat.last(), host.inner.chat.last().startsWith("Gestoppt."))
        // Nothing runs any more: a second STOP ends nothing and says nothing.
        val lines = host.inner.activities.size
        assertFalse(lane.stop())
        assertEquals(lines, host.inner.activities.size)
    }

    @Test fun aStopWithoutARunningJobDoesNothing() {
        val (host, lane) = lane(GmailCapability.READ)
        assertFalse(lane.stop())
        assertTrue(host.inner.activities.isEmpty())
        // The next job is not stopped by the earlier STOP.
        assertTrue(lane.say("Zeig mir neue Mails"))
        host.release()
        assertTrue(host.inner.privateAnswers.last(), host.inner.privateAnswers.last().contains("Rechnung November"))
    }

    @Test fun aSendStoppedBeforeItsRequestIsNotSent() {
        val (host, lane) = lane(GmailCapability.READ, GmailCapability.DRAFTS, GmailCapability.SEND)
        lane.say("Schreib einen Entwurf an anna@example.org: Bis morgen.")
        host.release()
        lane.say("Schick die Mail ab")
        lane.say("Ja, senden")
        assertTrue(lane.stop())
        host.release()
        assertEquals(0, host.inner.gmail.sends)
        assertTrue(host.inner.chat.last(), host.inner.chat.last().startsWith("Gestoppt."))
    }
}
