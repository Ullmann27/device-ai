package at.heinz.deviceai.sending

import at.heinz.deviceai.sending.FakeContacts.Companion.phone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A send order that ends after the owner opened another chat. AgentActivity hands the end to the lane now (before, the
 * lane never heard of it and the log said „EXPORT · Sitzung gewechselt“): nothing is said or asked in the chat now
 * open, and the log keeps whether something was sent – without recipient or text. Fictional contacts only.
 */
class OwnerSendChatChangeTest {
    private val book = listOf(
        phone(1, "Anna Beispiel", "+43 000 555 0101"),
        phone(2, "Anna Muster", "+43 000 555 0102"),
        phone(3, "Thomas Muster", "+43 000 555 0103"))

    /** The fake phone, whose address book is read while the owner opens another chat. */
    private class SwitchingHost(val inner: FakeSendHost) : OwnerSendHost by inner {
        var switchOnRead = false
        override fun contacts(): OwnerSendContactSource = object : OwnerSendContactSource {
            override fun phones(): List<OwnerContactPhone> = inner.contacts.phones().also { switch() }
            override fun mails(): List<OwnerContactMail> = inner.contacts.mails().also { switch() }
        }
        private fun switch() { if (switchOnRead) inner.sessionId = "chat-2" }
    }

    private fun host(vararg granted: SendChannel): FakeSendHost =
        FakeSendHost(contacts = FakeContacts(book)).also { it.device.whatsAppWorks(); it.grant(*granted) }

    @Test fun aMessageSentAfterTheChangeIsLoggedAsSentAndNotReportedThere() {
        val host = host(SendChannel.WHATSAPP)
        val lane = OwnerSendDirector(host)
        // The owner opens another chat while WhatsApp sends.
        val sent = host.device.afterClick
        host.device.afterClick = { plan, millis -> host.sessionId = "chat-2"; sent(plan, millis) }
        assertTrue(lane.handle("Schreib Thomas auf WhatsApp, ich komme später"))
        assertEquals(1, host.device.pressed.size)
        assertTrue("nothing is said in the chat now open", host.replies.isEmpty())
        assertEquals(listOf("SENDEN · WhatsApp · geprüft und gesendet", "SENDEN · WhatsApp · Gespräch gewechselt · gesendet"),
            host.activities)
        assertTrue(host.activities.none { it.contains("Thomas") || it.contains("später") })
        assertFalse(lane.awaitingAnswer)
    }

    @Test fun aQuestionOfTheOrderIsDroppedWithTheChat() {
        val inner = host(SendChannel.WHATSAPP)
        val host = SwitchingHost(inner)
        val lane = OwnerSendDirector(host)
        host.switchOnRead = true
        // Two contacts are called Anna: the order would ask which one – in the chat that is no longer open.
        assertTrue(lane.handle("Schreib Anna auf WhatsApp, ich komme später"))
        assertTrue("nothing is asked in the chat now open", inner.replies.isEmpty())
        assertFalse(lane.awaitingAnswer)
        assertTrue(inner.device.opened.isEmpty())
        assertEquals("SENDEN · Gespräch gewechselt · Rückfrage entfällt · nichts gesendet", inner.activities.last())
        assertTrue(inner.activities.none { it.contains("Anna") || it.contains("später") })
    }
}
