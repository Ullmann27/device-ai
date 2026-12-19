package at.heinz.deviceai.vision

import at.heinz.deviceai.cognitive.InternetAccessMode
import at.heinz.deviceai.localmodel.LocalImageInput
import at.heinz.deviceai.localmodel.LocalModelThermalGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When video frames may even be offered to the cloud model, the dialog text and the honest sentences. */
class CloudImageAdmissionTest {
    private val ready = CloudImageAdmission.State(ownerVeto = false, internetMode = InternetAccessMode.ASK, online = true,
        consentGiven = true, hasKey = true, spendLimitReached = false)

    @Test fun theOfferNeedsEveryExistingCloudPrerequisite() {
        assertNull(CloudImageAdmission.refusal(ready))
        assertNull(CloudImageAdmission.refusal(ready.copy(internetMode = InternetAccessMode.ALWAYS_ON)))
        assertEquals(CloudImageAdmission.Refusal.OWNER_VETO, CloudImageAdmission.refusal(ready.copy(ownerVeto = true, online = false)))
        assertEquals(CloudImageAdmission.Refusal.INTERNET_OFF, CloudImageAdmission.refusal(ready.copy(internetMode = InternetAccessMode.OFF)))
        assertEquals(CloudImageAdmission.Refusal.OFFLINE, CloudImageAdmission.refusal(ready.copy(online = false)))
        assertEquals(CloudImageAdmission.Refusal.NO_CONSENT, CloudImageAdmission.refusal(ready.copy(consentGiven = false)))
        assertEquals(CloudImageAdmission.Refusal.NO_API_KEY, CloudImageAdmission.refusal(ready.copy(hasKey = false)))
        assertEquals(CloudImageAdmission.Refusal.SPEND_LIMIT, CloudImageAdmission.refusal(ready.copy(spendLimitReached = true)))
    }

    @Test fun everyRefusalSaysThatNothingGoesToTheCloud() {
        CloudImageAdmission.Refusal.entries.forEach {
            assertTrue(it.name, CloudImageAdmission.ownerMessage(it).contains("Cloud-Modell"))
        }
    }

    @Test fun theDialogSaysWhatGoesWhereHowMuchAndWhatIsKept() {
        val text = CloudImageAdmission.approvalText(12, 125_000, "Testmodell Cloud", "etwa 0,05 US-Dollar")
        assertTrue(text.contains("dauert 2:05"))
        assertTrue(text.contains("12 Einzelbilder"))
        assertTrue(text.contains("ohne Ton"))
        assertTrue(text.contains("Anthropic"))
        assertTrue(text.contains("etwa 0,05 US-Dollar"))
        assertTrue(text.contains("einmalig"))
        assertTrue(text.contains("nicht im Chatverlauf gespeichert"))
        assertTrue(CloudImageAdmission.approvalText(4, null, "M", "K").startsWith("Das Video ist lang –"))
    }

    @Test fun failureSentencesAreTheImageInputsOwnBeforeTheGenericModelCopy() {
        assertEquals(LocalImageInput.ownerMessage(LocalImageInput.RUNTIME_WITHOUT_IMAGES),
            ImageAnswerText.failure(LocalImageInput.RUNTIME_WITHOUT_IMAGES))
        assertEquals(LocalModelThermalGuard.ownerMessage(LocalModelThermalGuard.PAUSED_THERMAL),
            ImageAnswerText.failure(LocalModelThermalGuard.PAUSED_THERMAL))
        assertTrue(ImageAnswerText.failure("LOCAL_MODEL_CONTEXT_UNVERIFIED_OR_FULL").contains("Kontextfenster"))
        assertEquals("Hinweis\n\nAntwort", ImageAnswerText.answer("  Antwort ", "Hinweis"))
        assertEquals("Antwort", ImageAnswerText.answer("Antwort", null))
        assertTrue(ImageAnswerText.IDENTIFY_REFUSAL.contains("identifiziere ich nicht"))
    }
}
