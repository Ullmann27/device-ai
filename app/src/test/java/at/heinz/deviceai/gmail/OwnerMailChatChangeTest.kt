package at.heinz.deviceai.gmail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The real harness, but a Gmail job waits until [release]: the owner can open another chat or say STOP meanwhile. */
internal class HeldMailHost(val inner: MailHarness) : OwnerMailHost by inner {
    private val held = ArrayList<() -> Unit>()
    val waiting: Int get() = held.size

    override fun <T> runJob(request: String, label: String, work: (OwnerMailJob) -> T, done: (Result<T>) -> Unit) {
        held += { inner.runJob(request, label, work, done) }
    }

    fun release() {
        val jobs = held.toList()
        held.clear()
        jobs.forEach { it() }
    }
}

/**
 * A Gmail job that ends after the owner opened another chat. AgentActivity hands the end to the lane now (before, the
 * lane never heard of it: it stayed „running“ and swallowed a typed „Stopp“ in the new chat, and the log said
 * „EXPORT · Sitzung gewechselt“). The lane is free again, says nothing in the chat now open, and a send leaves a log
 * line that tells whether it was sent – without recipient, subject or text. Addresses and texts are invented.
 */
class OwnerMailChatChangeTest {
    private val now = Instant.parse("2026-11-19T09:00:00Z")

    private fun lane(vararg rights: GmailCapability): Pair<HeldMailHost, OwnerMailDirector> {
        val inner = MailHarness(now = now).also { it.connected(*rights) }
        inner.gmail.add(Mails.message("m1", "Anna Beispiel <anna@example.org>", "Rechnung November", now.toEpochMilli() - 3_600_000L,
            body = "Hallo,\nbitte zahle die Rechnung bis Freitag."))
        val host = HeldMailHost(inner)
        return host to OwnerMailDirector(host)
    }

    private fun OwnerMailDirector.say(text: String): Boolean = handles(text) && handle(text)

    @Test fun aReadThatEndsInAnotherChatSaysNothingThereAndFreesTheLane() {
        val (host, lane) = lane(GmailCapability.READ)
        assertTrue(lane.say("Zeig mir neue Mails"))
        assertEquals(1, host.waiting)
        val shown = host.inner.chat.size
        val spoken = host.inner.spoken.size
        host.inner.sessionId = "chat-2"
        host.release()
        assertEquals("nothing is said in the chat now open", shown, host.inner.chat.size)
        assertEquals(spoken, host.inner.spoken.size)
        assertTrue(host.inner.outcomes.isEmpty())
        assertEquals("GMAIL · Gmail durchsuchen · Gespräch gewechselt · Ergebnis nicht gemeldet", host.inner.activities.last())
        // The lane knows the job is over: a typed „Stopp“ in the new chat is not swallowed.
        assertFalse(lane.intercept("Stopp"))
        // And it works again in the new chat.
        assertTrue(lane.say("Zeig mir neue Mails"))
        host.release()
        assertTrue(host.inner.privateAnswers.last(), host.inner.privateAnswers.last().contains("Rechnung November"))
    }

    @Test fun aSendThatEndsInAnotherChatLeavesOneTrueLineWithoutItsContent() {
        val (host, lane) = lane(GmailCapability.READ, GmailCapability.DRAFTS, GmailCapability.SEND)
        lane.say("Schreib einen Entwurf an anna@example.org: Bis morgen.")
        host.release()
        assertTrue(lane.say("Schick die Mail ab"))
        assertTrue(lane.say("Ja, senden"))
        val shown = host.inner.chat.size
        host.inner.sessionId = "chat-2"
        host.release()
        assertEquals(1, host.inner.gmail.sends)
        assertEquals(shown, host.inner.chat.size)
        val line = host.inner.activities.last()
        assertEquals("GMAIL · Mail senden · Gespräch gewechselt · gesendet", line)
        assertTrue(host.inner.activities.none { it.contains("anna@example.org") || it.contains("Bis morgen") })
        assertFalse(lane.intercept("Stopp"))
    }

    @Test fun aRefusedSendInAnotherChatIsLoggedAsNotSent() {
        val (host, lane) = lane(GmailCapability.READ, GmailCapability.DRAFTS, GmailCapability.SEND)
        lane.say("Schreib einen Entwurf an anna@example.org: Bis morgen.")
        host.release()
        lane.say("Schick die Mail ab")
        lane.say("Ja, senden")
        host.inner.gmail.failures["messages/send"] = ArrayDeque(listOf(403))
        val shown = host.inner.chat.size
        host.inner.sessionId = "chat-2"
        host.release()
        assertEquals(shown, host.inner.chat.size)
        assertEquals("GMAIL · Mail senden · Gespräch gewechselt · nicht gesendet", host.inner.activities.last())
    }
}
