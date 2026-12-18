package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.ContinuumWorkerChatCommand
import at.heinz.deviceai.ContinuumWorkerChatRouter
import at.heinz.deviceai.briefing.ContinuumBriefingCommands
import at.heinz.deviceai.chief.ChiefBotAddressRouter
import at.heinz.deviceai.codingagents.CodingAgentOrderParser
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
import at.heinz.deviceai.cognitive.OwnerMissionPlanner
import at.heinz.deviceai.cognitive.OwnerNameCommand
import at.heinz.deviceai.cognitive.OwnerPageJobCommand
import at.heinz.deviceai.cognitive.OwnerPageSummaryCommand
import at.heinz.deviceai.cognitive.OwnerSharedWorkCommand
import at.heinz.deviceai.cognitive.OwnerSmallTalk
import at.heinz.deviceai.cognitive.OwnerToneCommand
import at.heinz.deviceai.deepclean.DeepCleanCommands
import at.heinz.deviceai.devicetools.DeviceToolCommand
import at.heinz.deviceai.localmodel.ClaudeServerToolCommand
import at.heinz.deviceai.notifications.IncomingMessageCommands
import at.heinz.deviceai.notifications.ReadOffer
import at.heinz.deviceai.routines.OwnerRoutineCommands
import at.heinz.deviceai.sending.OwnerSendIntentParser
import at.heinz.deviceai.systemintelligence.SystemIntelligenceCommands
import at.heinz.deviceai.voice.VoiceCommands
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Counter-examples of the cross-check of the figure lane (area avatar, 18.12.2026): what AgentActivity.sendCurrentInput
 * runs BEFORE the area switch must leave the owner's figure wishes alone – otherwise the lane FIGURE is never reached on
 * the device although its own tests are green. Only the pure recognisers are checked, each the way the Activity calls
 * it; the intercepts bound to an open question of their own (mission, desk, mail, incoming message, a pending approval)
 * act only while that question is open, and the figure lane asks nothing back.
 */
class FigureLaneRouteTest {
    private val wishes = listOf("Zeig dich ganz", "Zeig dich bitte ganz.", "Zeige dich mir bitte vollständig",
        "Zeig dich in voller Größe", "Zeig dich als ganze Figur", "Zeig dich im Ganzkörper", "Zeig mir deinen Körper",
        "Zeig mir deinen ganzen Körper", "Ich will dich ganz sehen", "Ich möchte deinen ganzen Körper sehen",
        "Kannst du dich ganz zeigen?", "Kann ich dich ganz sehen?", "Lass mich dich ganz sehen", "Jarvis zeig dich ganz",
        "Zeig nur deinen Kopf", "Zeig dich nur als Kopf", "Nur dein Kopf reicht", "Nur dein Kopf genügt mir",
        "Bleib du nur mit deinem Kopf da", "Geh wieder zurück zu deinem Kopf", "Schalte zurück auf deinen Kopf",
        "Ich will nur noch deinen Kopf sehen", "Entscheide wieder selbst, wie du dich zeigst",
        "Entscheide selbst, ob Kopf oder Körper", "Bestimme automatisch, wie du erscheinst",
        "Wähle wieder allein zwischen Kopf und Ganzkörper")

    @Test fun everySentenceHereIsAFigureWish() {
        for (wish in wishes) assertNotNull(wish, FigureWishes.parse(wish))
    }

    @Test fun theInterceptsBeforeTheSwitchLeaveTheWishesAlone() {
        for (said in wishes) {
            assertNull(said, VoiceCommands.parse(said))
            assertFalse(said, OwnerCorrectionIntent.interruptsWork(said))
            assertNull(said, OwnerCorrectionIntent.parse(said))
            assertNull(said, DeviceToolCommand.parse(said))
            assertNull(said, ClaudeServerToolCommand.parse(said))
            assertNull(said, OwnerInternetAccess.parse(said))
            assertNull(said, IncomingMessageCommands.parse(said))
            assertFalse(said, ReadOffer.accepts(said))
            assertNull(said, CodingAgentOrderParser.parse(said, null, emptyList()))
            assertNull(said, DeepCleanCommands.parse(said))
            assertNotEquals(said, OwnerChatLocalIntent.CAPABILITIES, OwnerChatIntentRouter.route(said))
            assertFalse(said, OwnerDeviceRequestSafety.inspect(said).roleManipulation)
            assertNotEquals(said, ContinuumWorkerChatCommand.ChiefStatus, ContinuumWorkerChatRouter.parse(said))
            assertNull(said, OwnerRoutineCommands.parse(said))
            assertFalse(said, SystemIntelligenceCommands.isCachePreviewRequest(said))
            assertFalse(said, SystemIntelligenceCommands.isDiagnosisRequest(said))
            assertFalse(said, ChiefBotAddressRouter.parse(said) is ChiefBotAddressRouter.Address.Select)
        }
    }

    @Test fun theWholeSentenceLanesBeforeTheAreaLanesLeaveTheWishesAlone() {
        for (wish in wishes) {
            assertNull(wish, OwnerToneCommand.parse(wish))
            assertNull(wish, OwnerGreetingSwitchCommand.parse(wish))
            assertNull(wish, OwnerNameCommand.parse(wish))
            assertNull(wish, OwnerInitiativeCommand.parse(wish))
            for (afterRecall in listOf(false, true)) assertNull(wish, OwnerSharedWorkCommand.parse(wish, afterRecall = afterRecall))
            assertFalse(wish, OwnerGreeting.isGreeting(wish))
            for (afterGreeting in listOf(false, true)) for (offerOpen in listOf(false, true))
                assertNull(wish, OwnerSmallTalk.parse(wish, afterGreeting = afterGreeting, offerOpen = offerOpen))
            for (noBriefingYet in listOf(false, true)) assertNull(wish, OwnerMissionPlanner.plan(wish, null, noBriefingYet))
            assertNull(wish, OwnerPageJobCommand.parse(wish))
            assertNull(wish, OwnerPageSummaryCommand.parse(wish))
            assertNull(wish, OwnerLibraryCommand.parseOpen(wish))
            assertNull(wish, OwnerDeskCorrection.parse(wish))
            assertNull(wish, OwnerSendIntentParser.parse(wish))
            assertNull(wish, ContinuumBriefingCommands.parse(wish))
        }
    }
}
