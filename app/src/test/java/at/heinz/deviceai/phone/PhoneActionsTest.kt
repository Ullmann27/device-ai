package at.heinz.deviceai.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** All numbers and names here are invented. */
class PhoneActionsTest {
    private inline fun <reified T : PhoneAction> ready(result: PhoneActionResult): T =
        ((result as? PhoneActionResult.Ready ?: error("refused: $result")).action) as T

    private fun refused(result: PhoneActionResult): String =
        (result as? PhoneActionResult.Refused ?: error("accepted")).sentence.also { assertTrue(it.isNotBlank()) }

    @Test fun diallingOpensTheDialerWithTheCheckedNumberOnly() {
        val dial = ready<PhoneAction.Dial>(PhoneActions.dial("+43 (0) 660 / 123 45 67", "Anna"))
        assertEquals("android.intent.action.DIAL", dial.launch.action)
        assertEquals("tel:+436601234567", dial.launch.uri)
        assertEquals("", dial.launch.packageName)
        assertTrue(dial.launch.extras.isEmpty())
        assertEquals("Wähltastatur mit der Nummer Anna (+436601234567) öffnen. Auf Anrufen tippst du selbst.", dial.summary)
        assertEquals(PhoneAbility.DIAL, dial.ability)
        assertEquals(PhoneConfirmation.EACH_TIME, dial.confirmation)
        // Without a name the number alone is shown.
        assertEquals("Wähltastatur mit der Nummer 06601234567 öffnen. Auf Anrufen tippst du selbst.",
            ready<PhoneAction.Dial>(PhoneActions.dial("0660 1234567")).summary)
    }

    @Test fun emergencyShortAndPremiumNumbersOnlyEverOpenTheDialer() {
        for (number in listOf("112", "133", "144", "1450", "118 811", "0900 123456", "+43 900 123456", "0930 555 666"))  {
            assertEquals(number, "tel:" + number.filter { it.isDigit() || it == '+' }, ready<PhoneAction.Dial>(PhoneActions.dial(number)).launch.uri)
            assertTrue(number, refused(PhoneActions.call(number)).contains("nicht direkt"))
            assertTrue(number, refused(PhoneActions.smsSend(number, "Hallo")).contains("sende ich keine SMS selbst"))
            // A draft may still be opened: the owner sends it himself.
            assertEquals(number, "android.intent.action.SENDTO", ready<PhoneAction.SmsDraft>(PhoneActions.smsDraft(number, "Hallo")).launch.action)
        }
    }

    @Test fun aDirectCallCarriesTheSameCheckedNumber() {
        val call = ready<PhoneAction.Call>(PhoneActions.call("0660 1234567", "Anna Beispiel"))
        assertEquals("android.intent.action.CALL", call.launch.action)
        assertEquals("tel:06601234567", call.launch.uri)
        assertEquals("Anna Beispiel (06601234567) jetzt direkt anrufen.", call.summary)
        assertEquals(PhoneAbility.CALL, call.ability)
        assertTrue(call.ability.outward)
    }

    @Test fun whatIsNoPlainNumberNeverReachesAnAddress() {
        val hostile = listOf("", " ", "Anna", "*21*06601234567#", "#31#06601234567", "*#06#", "0660123,,123#", "0660 1234567;ext=1",
            "0660 1234567p12", "tel:0660123456", "0660 123456?body=x", "0660 123456&sms_body=x", "0660%20123456", "+43+660123456",
            "06601234567\n112", "0660\u00001234567", "٠٦٦٠١٢٣٤٥٦٧", "０６６０１２３４５６７", "0660 1234567\u202e", "+", "00", "+0 660 1234567",
            "1".repeat(16), "1".repeat(41), "1".repeat(1_000_000), "12", "<script>", "0660-12345'; DROP")
        val address = Regex("(?:tel|smsto):\\+?[0-9]{3,15}")
        for (raw in hostile) {
            for (result in listOf(PhoneActions.dial(raw), PhoneActions.call(raw), PhoneActions.smsDraft(raw, "Hallo"), PhoneActions.smsSend(raw, "Hallo")))
                assertTrue(raw.take(30), result is PhoneActionResult.Refused)
        }
        // And whatever is accepted has exactly that form.
        for (raw in listOf("0660 1234567", "+43 660 1234567", "0043 660 1234567", "(0660) 123-45-67", "123 45 67", "112")) {
            assertTrue(raw, address.matches(ready<PhoneAction.Dial>(PhoneActions.dial(raw)).launch.uri))
            assertTrue(raw, address.matches(ready<PhoneAction.SmsDraft>(PhoneActions.smsDraft(raw, "Hallo")).launch.uri))
        }
        assertTrue(refused(PhoneActions.call("*21*06601234567#")).contains("Steuercodes"))
        assertTrue(refused(PhoneActions.dial("0660 1234567,,12")).contains("Nachwahl"))
    }

    @Test fun anSmsDraftCarriesTheTextUnchanged() {
        val text = "Komme  später – 18:30?\nGrüße 😀"
        val draft = ready<PhoneAction.SmsDraft>(PhoneActions.smsDraft("0660 1234567", "  $text \n", "Anna"))
        assertEquals("android.intent.action.SENDTO", draft.launch.action)
        assertEquals("smsto:06601234567", draft.launch.uri)
        assertEquals(mapOf("sms_body" to text), draft.launch.extras)
        assertEquals(text, draft.text)
        assertEquals("SMS-Entwurf an Anna (06601234567) öffnen: „$text“. Auf Senden tippst du selbst.", draft.summary)
        assertEquals(PhoneAbility.SMS_DRAFT, draft.ability)
        assertFalse(draft.ability.outward)
    }

    @Test fun aSentSmsShowsRecipientNumberAndTheWholeText() {
        val text = "x".repeat(PhoneText.MAX_SMS)
        val send = ready<PhoneAction.SmsSend>(PhoneActions.smsSend("+43 660 1234567", text, "Anna"))
        assertEquals("+436601234567", send.number.dial)
        assertEquals(text, send.text)
        assertTrue(send.summary.startsWith("SMS an Anna (+436601234567) senden: „$text“."))
        assertTrue(send.summary.contains("kosten"))
        assertEquals(PhoneAbility.SMS_SEND, send.ability)
        assertEquals(PhoneConfirmation.EACH_TIME, send.confirmation)
    }

    @Test fun aTextThatCannotBeShownAsItIsIsRefused() {
        for (text in listOf("", "   ", "x".repeat(1_000_000), "Hallo\u202eAnna", "Hallo\u0000", "Hallo\tAnna",
            "Hallo\u200b", "a" + "\n".repeat(40) + "b", "Hallo\ud83d")) {
            assertTrue(refused(PhoneActions.smsDraft("0660 1234567", text)).contains("Text"))
            assertTrue(refused(PhoneActions.smsSend("0660 1234567", text)).contains("Text"))
            assertTrue(refused(PhoneActions.notificationReply("0|com.example.chat|7|null|10123", "Chat", "Anna", text)).contains("Text"))
        }
        val tooLongForAnSms = "x".repeat(PhoneText.MAX_SMS + 1)
        assertTrue(refused(PhoneActions.smsDraft("0660 1234567", tooLongForAnSms)).contains("zu lang"))
        assertTrue(refused(PhoneActions.smsSend("0660 1234567", tooLongForAnSms)).contains("zu lang"))
        // The number is judged first: a bad number is never hidden behind a text problem.
        assertTrue(refused(PhoneActions.smsSend("*21#", "")).contains("Steuercodes"))
    }

    @Test fun aNameIsOnlyEverShownAndCannotMisleadTheReader() {
        val summary = ready<PhoneAction.Call>(PhoneActions.call("0660 1234567", "Mama\u202e [Bank]\n\nJetzt bestätigen " + "x".repeat(500))).summary
        assertFalse(summary.contains('\u202e'))
        assertFalse(summary.contains('['))
        assertFalse(summary.contains('\n'))
        assertTrue(summary.contains("(06601234567) jetzt direkt anrufen."))
        assertTrue(summary.length < 120)
        // A name made of nothing visible leaves the number alone.
        assertEquals("06601234567 jetzt direkt anrufen.", ready<PhoneAction.Call>(PhoneActions.call("0660 1234567", "\u200b\u202e\u0000")).summary)
        // The name never changes what is dialled.
        assertEquals("tel:06601234567", ready<PhoneAction.Call>(PhoneActions.call("0660 1234567", "+43 900 123456")).launch.uri)
    }

    @Test fun readingIsBoundedOnBothSides() {
        for (limit in listOf(1, 10, PhoneActions.MAX_CALLS))
            assertEquals(limit, ready<PhoneAction.CallLog>(PhoneActions.callLog(PhoneCallFilter.MISSED, limit)).limit)
        for (limit in listOf(0, -1, PhoneActions.MAX_CALLS + 1, Int.MAX_VALUE, Int.MIN_VALUE))
            assertTrue(refused(PhoneActions.callLog(PhoneCallFilter.ALL, limit)).contains("höchstens 50"))
        for (limit in listOf(1, 5, PhoneActions.MAX_MESSAGES))
            assertEquals(limit, ready<PhoneAction.SmsInbox>(PhoneActions.smsInbox(true, limit)).limit)
        for (limit in listOf(0, -1, PhoneActions.MAX_MESSAGES + 1, Int.MAX_VALUE, Int.MIN_VALUE))
            assertTrue(refused(PhoneActions.smsInbox(false, limit)).contains("höchstens 20"))
        assertEquals("Aus der Anrufliste die verpassten Anrufe lesen (höchstens 10 Einträge).",
            ready<PhoneAction.CallLog>(PhoneActions.callLog(PhoneCallFilter.MISSED)).summary)
        assertEquals("Aus der Anrufliste die eingegangenen Anrufe, angenommen oder verpasst, lesen (höchstens 3 Einträge).",
            ready<PhoneAction.CallLog>(PhoneActions.callLog(PhoneCallFilter.INCOMING, 3)).summary)
        assertEquals("Die ungelesenen SMS im Eingang lesen (höchstens 5).", ready<PhoneAction.SmsInbox>(PhoneActions.smsInbox(true)).summary)
        assertEquals("Die letzten SMS im Eingang lesen (höchstens 2).", ready<PhoneAction.SmsInbox>(PhoneActions.smsInbox(false, 2)).summary)
        assertEquals(PhoneReveal.CONTENT, ready<PhoneAction.CallLog>(PhoneActions.callLog(PhoneCallFilter.ALL)).ability.reveals)
    }

    @Test fun callControlSaysWhatItDoes() {
        val answer = ready<PhoneAction.CallControl>(PhoneActions.callControl(PhoneCallCommand.ANSWER))
        assertEquals("Den klingelnden Anruf annehmen.", answer.summary)
        assertEquals(PhoneAbility.CALL_CONTROL, answer.ability)
        assertEquals("Den laufenden oder klingelnden Anruf beenden.",
            ready<PhoneAction.CallControl>(PhoneActions.callControl(PhoneCallCommand.END)).summary)
    }

    @Test fun aNotificationReplyNeedsAKeyAnAppARecipientAndAText() {
        val key = "0|com.example.chat|7|null|10123"
        val reply = ready<PhoneAction.NotificationReply>(PhoneActions.notificationReply(key, "Chat\u202e", " Anna [Arbeit] ", " Bin unterwegs "))
        assertEquals(key, reply.notificationKey)
        assertEquals("Bin unterwegs", reply.text)
        assertEquals("Anna (Arbeit) über die Benachrichtigung von Chat antworten: „Bin unterwegs“.", reply.summary)
        assertEquals(PhoneAbility.NOTIFICATION_REPLY, reply.ability)
        ready<PhoneAction.NotificationReply>(PhoneActions.notificationReply("k".repeat(PhoneActions.MAX_KEY), "Chat", "Anna", "x".repeat(PhoneText.MAX_REPLY)))
        for (bad in listOf("", "k".repeat(PhoneActions.MAX_KEY + 1), "key\nzwei", "key\u0000", "key\u202e", "k".repeat(1_000_000)))
            assertTrue(refused(PhoneActions.notificationReply(bad, "Chat", "Anna", "Hallo")).contains("nicht mehr zuordnen"))
        assertTrue(refused(PhoneActions.notificationReply(key, "", "Anna", "Hallo")).contains("fehlt"))
        assertTrue(refused(PhoneActions.notificationReply(key, "Chat", "\u200b", "Hallo")).contains("fehlt"))
        assertTrue(refused(PhoneActions.notificationReply(key, "Chat", "Anna", "x".repeat(PhoneText.MAX_REPLY + 1))).contains("Text"))
    }

    @Test fun aScriptKeepsItsOwnConfirmationLevel() {
        fun script(vararg steps: PhoneAppStep) =
            (PhoneAppScripts.checked("com.example.remote", "Fernseher", steps.toList()) as PhoneAppScriptResult.Ready).script
        val plain = script(PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("Lauter")))
        val sending = script(PhoneAppStep(PhoneAppStepKind.ENTER_TEXT, PhoneAppTarget.label("Text"), "Hallo"),
            PhoneAppStep(PhoneAppStepKind.PRESS, PhoneAppTarget.label("Senden")))
        val run = ready<PhoneAction.RunScript>(PhoneActions.runScript(plain))
        assertSame(plain, run.script)
        assertEquals(plain.summary, run.summary)
        assertEquals(PhoneConfirmation.EACH_TIME, run.confirmation)
        assertEquals(PhoneConfirmation.STRONG, ready<PhoneAction.RunScript>(PhoneActions.runScript(sending)).confirmation)
        assertEquals(PhoneAbility.APP_SCRIPT, run.ability)
    }

    @Test fun nothingPrivateShowsInDebugText() {
        val results = listOf(PhoneActions.dial("0660 1234567", "Anna"), PhoneActions.call("0660 1234567", "Anna"),
            PhoneActions.smsDraft("0660 1234567", "Geheimer Inhalt", "Anna"), PhoneActions.smsSend("0660 1234567", "Geheimer Inhalt", "Anna"),
            PhoneActions.notificationReply("0|com.example.chat|7", "Chat", "Anna", "Geheimer Inhalt"))
        for (result in results) {
            val action = (result as PhoneActionResult.Ready).action
            val texts = listOf(result.toString(), action.toString()) +
                listOfNotNull((action as? PhoneAction.Dial)?.launch, (action as? PhoneAction.Call)?.launch, (action as? PhoneAction.SmsDraft)?.launch)
                    .map { it.toString() }
            for (text in texts) {
                assertFalse(text, text.contains("0660"))
                assertFalse(text, text.contains("Anna"))
                assertFalse(text, text.contains("Geheimer"))
            }
        }
    }
}
