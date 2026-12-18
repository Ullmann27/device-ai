package at.heinz.deviceai

import at.heinz.deviceai.cognitive.NewsTestFeeds
import at.heinz.deviceai.cognitive.OwnerDeliverable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The document studio (area dokumente, documents/studio/OwnerDocumentLane) asks the work tools what „das“ means before
 * it shapes „Mach daraus ein schönes PDF“ ([OwnerWorkTools.subjectFor]) and hands its document back
 * ([OwnerWorkTools.adoptDeliverable]): the same choice as „Speichere das als PDF“, and „Speichere das als PDF“
 * afterwards takes the studio's document. The texts are made up.
 */
class OwnerWorkToolsStudioSubjectTest {
    private fun tools(): Pair<OwnerWorkToolsHarness, OwnerWorkTools> {
        val host = OwnerWorkToolsHarness()
        return host to OwnerWorkTools(host, now = { NewsTestFeeds.NOW }, zone = { NewsTestFeeds.ZONE })
    }

    private val answer = "Die Photosynthese wandelt Lichtenergie in chemische Energie um. " +
        "Pflanzen bilden dabei aus Wasser und Kohlendioxid Zucker und geben Sauerstoff ab."

    @Test fun theStudioIsGivenWhatSaveAsPdfWouldTake() {
        val (host, tools) = tools()
        assertNull(tools.subjectFor(unpointed = false))
        assertNull(tools.subjectFor(unpointed = true))
        // A refusal of the app or a message read out is no result – for the studio neither.
        host.systemTurn("Öffne bitte WhatsApp", "Der zusätzliche App-Schritt wird noch nicht sicher verstanden.")
        assertNull(tools.subjectFor(unpointed = false))
        host.readOut("Anna Beispiel schreibt auf WhatsApp: Der Schlüssel liegt unter der Matte.")
        assertNull(tools.subjectFor(unpointed = false))
        // The model's answer is; asking changes nothing in the chat.
        host.foreignTurn("Erklär mir die Photosynthese", answer)
        val shown = host.log.toList()
        val turn = host.ownerTurn
        val subject = tools.subjectFor(unpointed = false)!!
        assertTrue(subject.paragraphs.joinToString("\n").contains("Lichtenergie"))
        assertEquals(subject.paragraphs, tools.subjectFor(unpointed = true)!!.paragraphs)
        assertEquals(shown, host.log)
        assertEquals(turn, host.ownerTurn)
        assertTrue(host.downloads.isEmpty())
    }

    @Test fun theStudiosDocumentIsDasAfterwards() {
        val (host, tools) = tools()
        host.foreignTurn("Erklär mir die Photosynthese", answer)
        // The studio's turn as the lane runs it: the owner's sentence is shown, the lane reports, the document goes back.
        host.acceptOwnerTurn("Mach daraus ein schönes PDF")
        host.log += "REPLY:Ich habe die Antwort als Bericht gesetzt: „Photosynthese“."
        val made = OwnerDeliverable(OwnerDeliverable.Kind.ASSISTANT_REPLY, "Photosynthese",
            NewsTestFeeds.NOW.atZone(NewsTestFeeds.ZONE).toLocalDate(), listOf("# Überblick", answer),
            note = "Gestaltet im Dokumentstudio von Continuum", createdAtMillis = NewsTestFeeds.NOW.toEpochMilli())
        tools.adoptDeliverable(made)
        assertSame(made, tools.subjectFor(unpointed = false))
        assertSame(made, tools.subjectFor(unpointed = true))
        // „Speichere das als PDF“ on the next turn saves the studio's document, not the answer before it.
        assertTrue(tools.handle("Speichere das als PDF"))
        assertEquals(1, host.downloads.size)
        assertTrue(host.downloads.keys.single(), host.downloads.keys.single().startsWith("Photosynthese"))
        // Another lane's turn in between ends that: then „das“ is the chat's last answer again.
        host.foreignTurn("Und wie atmen Pflanzen?", "Pflanzen atmen auch: Sie nehmen Sauerstoff auf und geben Kohlendioxid " +
            "ab, vor allem in der Nacht, wenn keine Photosynthese stattfindet.")
        assertTrue(tools.subjectFor(unpointed = false)!!.paragraphs.joinToString("\n").contains("atmen"))
    }
}
