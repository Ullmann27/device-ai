package at.heinz.deviceai.localmodel

import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaMessageParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Approval rules, limits, request blocks and the cost estimate of the cloud path (nothing is sent here). */
class ClaudeImageRequestTest {
    private fun frames(count: Int, question: String = "Was passiert im Video?") = LocalImageRequest(
        List(count) { index -> LocalImage(ByteArray(16) { index.toByte() }, 1_280, 720, LocalImage.JPEG) },
        question, LocalImageSource.VIDEO_FRAMES, List(count) { 10_000L * it + 5_000L })

    @Test fun withoutApprovalNothingMayBeSent() {
        assertEquals(LocalImageInput.CLOUD_NOT_APPROVED,
            ClaudeImageRequest.refusal(frames(3), ClaudeImageApprovals(), nowMillis = 1_000L))
    }

    @Test fun anApprovalSendsExactlyOnce() {
        val approvals = ClaudeImageApprovals()
        val request = frames(3)
        val approved = request.withApproval(ClaudeImageRequest.approve(request, nowMillis = 1_000L))
        assertNull(ClaudeImageRequest.refusal(approved, approvals, nowMillis = 2_000L))
        assertEquals(LocalImageInput.CLOUD_NOT_APPROVED, ClaudeImageRequest.refusal(approved, approvals, nowMillis = 3_000L))
    }

    @Test fun anApprovalNamesOneContentAndExpires() {
        val approvals = ClaudeImageApprovals()
        val request = frames(3)
        val approval = ClaudeImageRequest.approve(request, nowMillis = 1_000L)
        assertEquals(LocalImageInput.CLOUD_NOT_APPROVED,
            ClaudeImageRequest.refusal(frames(3, "Wie viele Autos?").withApproval(approval), approvals, 2_000L))
        assertEquals(LocalImageInput.CLOUD_NOT_APPROVED, ClaudeImageRequest.refusal(request.withApproval(approval),
            approvals, 1_000L + ClaudeImageRequest.APPROVAL_VALID_MILLIS + 1))
    }

    @Test fun cloudLimitsApplyEvenWithApproval() {
        val tooMany = frames(ClaudeImageRequest.CLOUD_MAX_IMAGES + 1)
        assertEquals(LocalImageInput.TOO_MANY, ClaudeImageRequest.refusal(
            tooMany.withApproval(ClaudeImageRequest.approve(tooMany, 0L)), ClaudeImageApprovals(), 1L))
    }

    @Test fun picturesComeFirstAsBase64ThenTheQuestionWithTheRules() {
        val request = frames(2)
        val blocks = ClaudeImageRequest.blocks(request)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0].isImage() && blocks[1].isImage() && blocks[2].isText())
        val source = blocks[1].asImage().source().asBase64()
        assertEquals(Base64.getEncoder().encodeToString(request.images[1].bytes), source.data())
        assertEquals(BetaBase64ImageSource.MediaType.IMAGE_JPEG, source.mediaType())
        val text = blocks[2].asText().text()
        assertTrue(text.contains("Identifiziere keine Personen"))
        assertTrue(text.endsWith("Frage des Besitzers: Was passiert im Video?"))
        assertEquals(BetaMessageParam.Role.USER, ClaudeImageRequest.message(request).role())
        assertTrue(ClaudeImageRequest.SYSTEM.contains("Identifiziere niemals Personen"))
    }

    @Test fun visualTokensAndCostAreEstimatedForTheDialog() {
        assertEquals(46L * 26L, ClaudeImageRequest.visualTokens(1_280, 720))
        assertEquals(ClaudeImageRequest.MAX_VISUAL_TOKENS_PER_IMAGE.toLong(), ClaudeImageRequest.visualTokens(10_000, 10_000))
        val twenty = ClaudeImageRequest.estimatedFramesCostNanoUsd(20, 1_920, 1_080, "Was passiert?",
            List(20) { it * 10_000L }, ClaudeModel.DEFAULT)
        val two = ClaudeImageRequest.estimatedFramesCostNanoUsd(2, 1_920, 1_080, "Was passiert?",
            listOf(0L, 10_000L), ClaudeModel.DEFAULT)
        assertTrue(twenty > two && two > 0)
        assertEquals("unter 1 US-Cent", ClaudeImageRequest.costLabel(1_000_000L))
        assertEquals("etwa 0,12 US-Dollar", ClaudeImageRequest.costLabel(120_000_000L))
        assertTrue(ClaudeImageRequest.approximateCharacters(frames(2)) > 0)
    }
}
