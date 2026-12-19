package at.heinz.deviceai.phone

import at.heinz.deviceai.ContinuumWorkerChatCommand
import at.heinz.deviceai.ContinuumWorkerChatRouter
import at.heinz.deviceai.chief.ChiefBotAddressRouter
import at.heinz.deviceai.cognitive.OwnerChatIntentRouter
import at.heinz.deviceai.cognitive.OwnerChatLocalIntent
import at.heinz.deviceai.cognitive.OwnerCorrectionIntent
import at.heinz.deviceai.cognitive.OwnerDeskCorrection
import at.heinz.deviceai.cognitive.OwnerDeviceRequestSafety
import at.heinz.deviceai.cognitive.OwnerGreeting
import at.heinz.deviceai.cognitive.OwnerGreetingSwitchCommand
import at.heinz.deviceai.cognitive.OwnerInitiativeCommand
import at.heinz.deviceai.cognitive.OwnerInternetAccess
import at.heinz.deviceai.cognitive.OwnerLibraryCommand
import at.heinz.deviceai.cognitive.OwnerNameCommand
import at.heinz.deviceai.cognitive.OwnerPageJobCommand
import at.heinz.deviceai.cognitive.OwnerPageSummaryCommand
import at.heinz.deviceai.cognitive.OwnerSharedWorkCommand
import at.heinz.deviceai.cognitive.OwnerSmallTalk
import at.heinz.deviceai.cognitive.OwnerToneCommand
import at.heinz.deviceai.devicetools.DeviceToolCommand
import at.heinz.deviceai.localmodel.ClaudeServerToolCommand
import at.heinz.deviceai.notifications.IncomingMessageCommands
import at.heinz.deviceai.notifications.ReadOffer
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.systemintelligence.SystemIntelligenceCommands
import at.heinz.deviceai.voice.VoiceCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Counter-examples of the cross-check of the phone lane (area handy): what AgentActivity.sendCurrentInput runs BEFORE
 * the area switch must leave the phone orders and the answers to the lane's own questions alone – otherwise the lane is
 * never reached on the device although its own tests are green. Only the pure recognisers are checked, each the way the
 * Activity calls it; the intercepts bound to their own open question (mission, desk, mail, incoming message, a pending
 * approval) act only while that question is open, and the phone lane's question ends with the next turn anyway.
 * All names and numbers are invented.
 */
class PhoneLaneRouteTest {
    private val orders = listOf("Wähl 0660 1234567", "Wähl die Nummer 112", "Wähl die Nummer von Anna",
        "Schreib Anna eine SMS: Komme später", "Schick eine SMS an 0660 1234567: Bin gleich da", "Schreib eine SMS",
        "Schreib eine SMS an Anna ich komme später", "Zeig mir die verpassten Anrufe", "Wer hat versucht, mich anzurufen?",
        "Zeig mir die Anrufliste", "Lies mir die neuen SMS vor", "Habe ich neue SMS?", "Lies mir meine SMS vor",
        "Geh ran", "Leg auf", "Lehn den Anruf ab")

    /** Answers to „Soll ich … anrufen/senden/annehmen?“, „An wen …?“, „Welche meinst du?“, „Was soll … stehen?“. */
    private val answers = listOf("Ja", "Nein", "Ruf an", "Ja, ruf an", "Nimm an", "Geh ran", "Leg auf", "Ablehnen",
        "Abbrechen", "Stopp", "Doch nicht", "Vergiss es", "Die zweite", "Anna", "0660 1234567", "Bin gleich da",
        "Ja, schick sie ab", "Senden")

    @Test fun everyOrderHereIsAPhoneOrder() {
        for (order in orders) assertNotNull(order, PhoneWishes.parse(order))
    }

    @Test fun theInterceptsBeforeTheSwitchLeaveOrdersAndAnswersAlone() {
        for (said in orders + answers) {
            assertNull(said, VoiceCommands.parse(said))
            assertFalse(said, OwnerCorrectionIntent.interruptsWork(said))
            assertNull(said, OwnerCorrectionIntent.parse(said))
            assertNull(said, DeviceToolCommand.parse(said))
            assertNull(said, ClaudeServerToolCommand.parse(said))
            assertNull(said, OwnerInternetAccess.parse(said))
            assertNull(said, IncomingMessageCommands.parse(said))
            assertFalse(said, ReadOffer.accepts(said))
            assertNotEquals(said, OwnerChatLocalIntent.CAPABILITIES, OwnerChatIntentRouter.route(said))
            assertFalse(said, OwnerDeviceRequestSafety.inspect(said).roleManipulation)
            assertNotEquals(said, ContinuumWorkerChatCommand.ChiefStatus, ContinuumWorkerChatRouter.parse(said))
            assertNull(said, OwnerRoutineCommands.parse(said))
            assertFalse(said, SystemIntelligenceCommands.isCachePreviewRequest(said))
            assertFalse(said, SystemIntelligenceCommands.isDiagnosisRequest(said))
        }
    }

    @Test fun theConversationAndDeskLanesBeforeTheAreaLanesLeaveThePhoneOrdersAlone() {
        for (order in orders) {
            assertNull(order, OwnerToneCommand.parse(order))
            assertNull(order, OwnerGreetingSwitchCommand.parse(order))
            assertNull(order, OwnerNameCommand.parse(order))
            assertNull(order, OwnerInitiativeCommand.parse(order))
            for (afterRecall in listOf(false, true)) assertNull(order, OwnerSharedWorkCommand.parse(order, afterRecall = afterRecall))
            assertFalse(order, OwnerGreeting.isGreeting(order))
            for (afterGreeting in listOf(false, true)) for (offerOpen in listOf(false, true))
                assertNull(order, OwnerSmallTalk.parse(order, afterGreeting = afterGreeting, offerOpen = offerOpen))
            assertNull(order, OwnerPageJobCommand.parse(order))
            assertNull(order, OwnerPageSummaryCommand.parse(order))
            assertNull(order, OwnerLibraryCommand.parseOpen(order))
            assertNull(order, OwnerDeskCorrection.parse(order))
        }
    }

    @Test fun anAddressedSentenceTakesTheBotLookupDetourAndComesBackUnchanged() {
        // „Jarvis, leg auf“ comes back as „leg auf“. A colon or comma head („Schreib Anna eine SMS: …“, „Ja, ruf an“)
        // is looked up as a bot name; when no bot carries exactly that name, routeBotInput sends the whole sentence on
        // unchanged and without counting a turn – the lane and its open question still get it. Never a bot selection.
        assertEquals(ChiefBotAddressRouter.Address.Jarvis("leg auf"), ChiefBotAddressRouter.parse("Jarvis, leg auf"))
        assertNotNull(PhoneWishes.parse("leg auf"))
        for (said in orders + answers)
            assertFalse(said, ChiefBotAddressRouter.parse(said) is ChiefBotAddressRouter.Address.Select)
    }
}
