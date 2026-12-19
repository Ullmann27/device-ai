package at.heinz.deviceai.phone

import at.heinz.deviceai.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** All numbers and names here are invented. */
class PhonePlanTest {
    private val overlay = PhoneAbilities.overlayPermissions

    private fun full(granted: Set<String> = overlay, access: Set<PhoneAccess> = PhoneAccess.entries.toSet(), telephony: Boolean = true) =
        PhoneInstallation(overlay, granted, listenerDeclared = true, accessOn = access, telephony = telephony)

    private val customer = PhoneInstallation(emptySet(), emptySet(), listenerDeclared = false, accessOn = emptySet(), telephony = true)

    private fun action(result: PhoneActionResult): PhoneAction = (result as PhoneActionResult.Ready).action
    private val dial get() = action(PhoneActions.dial("0660 1234567", "Anna"))
    private val call get() = action(PhoneActions.call("0660 1234567", "Anna"))
    private val draft get() = action(PhoneActions.smsDraft("0660 1234567", "Komme später", "Anna"))
    private val send get() = action(PhoneActions.smsSend("0660 1234567", "Komme später", "Anna"))
    private val missed get() = action(PhoneActions.callLog(PhoneCallFilter.MISSED))
    private val unread get() = action(PhoneActions.smsInbox(unreadOnly = true))
    private val answer get() = action(PhoneActions.callControl(PhoneCallCommand.ANSWER))
    private val reply get() = action(PhoneActions.notificationReply("0|com.example.chat|7", "Chat", "Anna", "Bin unterwegs"))

    private fun script(vararg steps: PhoneAppStep): PhoneAction = action(PhoneActions.runScript(
        (PhoneAppScripts.checked("com.example.remote", "Fernseher", steps.toList()) as PhoneAppScriptResult.Ready).script))

    private fun ready(actions: List<PhoneAction>, installation: PhoneInstallation): PhonePlan =
        when (val result = PhonePlans.of(actions, installation)) {
            is PhonePlanResult.Ready -> result.plan
            is PhonePlanResult.Refused -> error("refused: " + result.reasons)
        }

    private fun refused(actions: List<PhoneAction>, installation: PhoneInstallation): List<String> =
        when (val result = PhonePlans.of(actions, installation)) {
            is PhonePlanResult.Ready -> error("accepted")
            is PhonePlanResult.Refused -> result.reasons.also { assertTrue(it.isNotEmpty()) }
        }

    @Test fun theCustomerEditionPlansTheDialerAndTheDraftAndNothingElse() {
        val plan = ready(listOf(dial), customer)
        assertEquals(Risk.CONFIRM, plan.risk)
        assertEquals(PhoneConfirmation.EACH_TIME, plan.confirmation)
        assertEquals(PhoneReveal.NOTHING, plan.reveals)
        assertEquals(listOf("phone_dial"), plan.tools)
        assertEquals("Wähltastatur mit der Nummer Anna (06601234567) öffnen. Auf Anrufen tippst du selbst.", plan.summary)
        assertEquals(listOf("phone_sms_draft"), ready(listOf(draft), customer).tools)
        for (fullOnly in listOf(call, send, missed, unread, answer, reply, script(PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("Lauter"))))) {
            val reasons = refused(listOf(fullOnly), customer)
            assertEquals(fullOnly.ability.name, 1, reasons.size)
            assertTrue(fullOnly.ability.name, reasons.single().contains("in dieser Installation nicht enthalten"))
        }
    }

    @Test fun theFullEditionPlansEveryAbility() {
        for (one in listOf(dial, call, draft, send, missed, unread, answer, reply))
            assertEquals(one.ability.name, listOf(one.ability.tool), ready(listOf(one), full()).tools)
    }

    @Test fun readingMayComeFirstAndOneEffectStandsAtTheEnd() {
        val plan = ready(listOf(missed, unread, call), full())
        assertEquals(listOf("phone_call_log", "phone_sms_read", "phone_call"), plan.tools)
        assertEquals(PhoneReveal.CONTENT, plan.reveals)
        assertEquals(Risk.CONFIRM, plan.risk)
        assertEquals("1. Aus der Anrufliste die verpassten Anrufe lesen (höchstens 10 Einträge).\n" +
            "2. Die ungelesenen SMS im Eingang lesen (höchstens 5).\n" +
            "3. Anna (06601234567) jetzt direkt anrufen.", plan.summary)
        assertEquals(listOf("phone_call_log", "phone_sms_read"), ready(listOf(missed, unread), full()).tools)
    }

    @Test fun nothingRunsAfterAStepThatLeavesTheAppOrActsOutside() {
        for (wrong in listOf(listOf(call, missed), listOf(dial, draft), listOf(send, call), listOf(dial, missed),
            listOf(missed, answer, unread), listOf(reply, send), listOf(draft, send))) {
            val reasons = refused(wrong, full())
            assertEquals(wrong.map { it.ability.name }.toString(), 1, reasons.size)
            assertTrue(reasons.single().contains("Vor dem letzten Schritt darf nur gelesen werden"))
        }
    }

    @Test fun theSameAbilityComesOnlyOnce() {
        assertTrue(refused(listOf(missed, action(PhoneActions.callLog(PhoneCallFilter.OUTGOING))), full())
            .contains("Jede Fähigkeit kommt in einem Plan höchstens einmal vor."))
        // Two calls are refused for both reasons.
        assertEquals(2, refused(listOf(call, call), full()).size)
    }

    @Test fun thePlanIsBounded() {
        assertEquals(listOf("Der Plan enthält keinen Schritt."), refused(emptyList(), full()))
        assertEquals(PhonePlans.MAX_STEPS, ready(listOf(missed, unread, dial), full()).actions.size)
        assertEquals(listOf("Der Plan hat 4 Schritte; erlaubt sind höchstens 3."), refused(listOf(missed, unread, dial, call), full()))
        val one = missed
        assertEquals(listOf("Der Plan hat 100000 Schritte; erlaubt sind höchstens 3."), refused(List(100_000) { one }, full()))
    }

    @Test fun theOwnerIsNeverAskedToConfirmWhatCannotRun() {
        val noCall = refused(listOf(call), full(granted = overlay - PhonePermissions.CALL_PHONE))
        assertTrue(noCall.single().contains("Telefon (Anrufe starten)"))
        assertTrue(refused(listOf(reply), full(access = emptySet())).single().contains("Benachrichtigungszugriff"))
        assertTrue(refused(listOf(dial), customer.copy(telephony = false)).single().contains("kann nicht telefonieren"))
        // Everything in the way is listed, each reason once.
        val several = refused(listOf(missed, unread, send), full(granted = emptySet()))
        assertEquals(3, several.size)
        assertTrue(several[0].contains("Anrufliste"))
        assertTrue(several[1].contains("SMS (lesen)"))
        assertTrue(several[2].contains("SMS (senden)"))
        // A reading plan still works on a device that cannot phone.
        assertEquals(2, ready(listOf(missed, unread), full(telephony = false)).actions.size)
    }

    @Test fun aSendingScriptLiftsThePlanToTheStrongConfirmation() {
        val sending = script(PhoneAppStep(PhoneAppStepKind.ENTER_TEXT, PhoneAppTarget.label("Text"), "Hallo"),
            PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("Senden")))
        val plan = ready(listOf(missed, sending), full())
        assertEquals(PhoneConfirmation.STRONG, plan.confirmation)
        assertEquals(Risk.DESTRUCTIVE, plan.risk)
        assertTrue(plan.summary.contains("den Text „Hallo“ eingeben"))
        val plain = ready(listOf(script(PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("Lauter")))), full())
        assertEquals(Risk.CONFIRM, plain.risk)
        assertTrue(refused(listOf(sending), full(access = setOf(PhoneAccess.NOTIFICATION_LISTENER))).single().contains("Bedienungshilfe"))
    }

    @Test fun aLaterChangeOfTheCallersListDoesNotChangeThePlanAndNothingPrivateShows() {
        val actions = mutableListOf(missed)
        val plan = ready(actions, full())
        actions += call
        assertEquals(1, plan.actions.size)
        val text = ready(listOf(send), full()).toString() + PhonePlanResult.Ready(ready(listOf(send), full())).toString()
        assertFalse(text, text.contains("0660"))
        assertFalse(text, text.contains("Anna"))
        assertFalse(text, text.contains("Komme"))
    }
}
