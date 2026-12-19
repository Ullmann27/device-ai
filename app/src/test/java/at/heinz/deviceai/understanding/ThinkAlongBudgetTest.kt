package at.heinz.deviceai.understanding

import org.junit.Assert.*
import org.junit.Test

class ThinkAlongBudgetTest {

    private fun hint(id: String, imp: HintImportance = HintImportance.NORMAL, text: String = "Hinweis $id") =
        ThinkAlongHint(id, text, imp)

    private fun calm(now: Long = 10_000_000L) = ThinkAlongState(nowMs = now)

    private fun reasons(d: ThinkAlongDecision) = d.suppressed.associate { it.id to it.reason }

    @Test fun emptyCandidatesYieldNothing() {
        val d = ThinkAlongBudget.decide(emptyList(), calm())
        assertTrue(d.surfaced.isEmpty())
        assertTrue(d.suppressed.isEmpty())
    }

    @Test fun oneHintSurfacesWhenCalm() {
        val d = ThinkAlongBudget.decide(listOf(hint("a")), calm())
        assertEquals(listOf("a"), d.surfaced.map { it.id })
    }

    @Test fun maxAtOnceOneByDefault() {
        val d = ThinkAlongBudget.decide(listOf(hint("a"), hint("b"), hint("c")), calm())
        assertEquals(1, d.surfaced.size)
        assertEquals(HintSuppression.BUDGET, reasons(d)["b"])
        assertEquals(HintSuppression.BUDGET, reasons(d)["c"])
    }

    @Test fun conversationActiveSuppressesEverythingIncludingHigh() {
        val d = ThinkAlongBudget.decide(
            listOf(hint("a", HintImportance.HIGH)),
            calm().copy(conversationActive = true)
        )
        assertTrue(d.surfaced.isEmpty())
        assertEquals(HintSuppression.CONVERSATION_ACTIVE, reasons(d)["a"])
    }

    @Test fun driveModeSuppressesNormalButLetsHighThrough() {
        val d = ThinkAlongBudget.decide(
            listOf(hint("n", HintImportance.NORMAL), hint("h", HintImportance.HIGH)),
            calm().copy(driveMode = true)
        )
        assertEquals(listOf("h"), d.surfaced.map { it.id })
        assertEquals(HintSuppression.DRIVE, reasons(d)["n"])
    }

    @Test fun quietHoursSuppressesLowAndNormal() {
        val d = ThinkAlongBudget.decide(
            listOf(hint("l", HintImportance.LOW), hint("n", HintImportance.NORMAL)),
            calm().copy(quietHours = true)
        )
        assertTrue(d.surfaced.isEmpty())
        assertEquals(HintSuppression.QUIET_HOURS, reasons(d)["l"])
        assertEquals(HintSuppression.QUIET_HOURS, reasons(d)["n"])
    }

    @Test fun cooldownBlocksNormalButNotHigh() {
        val state = calm(now = 1_000_000L).copy(lastHintMs = 1_000_000L - 60_000L) // 1 min ago, cooldown 10 min
        val d = ThinkAlongBudget.decide(
            listOf(hint("n", HintImportance.NORMAL), hint("h", HintImportance.HIGH)), state
        )
        assertEquals(listOf("h"), d.surfaced.map { it.id })
        assertEquals(HintSuppression.COOLDOWN, reasons(d)["n"])
    }

    @Test fun cooldownExpiredAllowsNormal() {
        val state = calm(now = 2_000_000L).copy(lastHintMs = 2_000_000L - 11L * 60_000L) // 11 min ago
        val d = ThinkAlongBudget.decide(listOf(hint("n")), state)
        assertEquals(listOf("n"), d.surfaced.map { it.id })
    }

    @Test fun busyBlocksOnlyLow() {
        val d = ThinkAlongBudget.decide(
            listOf(hint("l", HintImportance.LOW), hint("n", HintImportance.NORMAL)),
            calm().copy(ownerBusy = true), ThinkAlongPolicy(maxAtOnce = 5)
        )
        assertEquals(listOf("n"), d.surfaced.map { it.id })
        assertEquals(HintSuppression.BUSY, reasons(d)["l"])
    }

    @Test fun windowBudgetExhausted() {
        val state = calm(now = 5_000_000L).copy(windowStartMs = 5_000_000L - 10_000L, hintsInWindow = 3)
        val d = ThinkAlongBudget.decide(listOf(hint("a")), state)
        assertTrue(d.surfaced.isEmpty())
        assertEquals(HintSuppression.BUDGET, reasons(d)["a"])
    }

    @Test fun expiredWindowResetsBudget() {
        val state = calm(now = 5_000_000L).copy(
            windowStartMs = 5_000_000L - (2L * 60L * 60L * 1000L), hintsInWindow = 3
        )
        val d = ThinkAlongBudget.decide(listOf(hint("a")), state)
        assertEquals(listOf("a"), d.surfaced.map { it.id })
    }

    @Test fun duplicateIdsSuppressSecond() {
        val d = ThinkAlongBudget.decide(listOf(hint("a"), hint("a")), calm(), ThinkAlongPolicy(maxAtOnce = 5))
        assertEquals(1, d.surfaced.size)
        assertEquals(HintSuppression.DUPLICATE_ID, d.suppressed.single().reason)
    }

    @Test fun alreadyShownSkipped() {
        val d = ThinkAlongBudget.decide(listOf(hint("a")), calm().copy(recentHintIds = setOf("a")))
        assertTrue(d.surfaced.isEmpty())
        assertEquals(HintSuppression.ALREADY_SHOWN, reasons(d)["a"])
    }

    @Test fun blankAndTooLongRejected() {
        val long = "x".repeat(201)
        val d = ThinkAlongBudget.decide(
            listOf(hint("blank", text = "   "), hint("long", text = long)), calm(), ThinkAlongPolicy(maxAtOnce = 5)
        )
        assertTrue(d.surfaced.isEmpty())
        assertEquals(HintSuppression.BLANK, reasons(d)["blank"])
        assertEquals(HintSuppression.TOO_LONG, reasons(d)["long"])
    }

    @Test fun scanCapOverflowIsDeferred() {
        val policy = ThinkAlongPolicy(maxCandidatesScanned = 4, maxAtOnce = 10)
        val cands = (1..6).map { hint("h$it") }
        val d = ThinkAlongBudget.decide(cands, calm(), policy)
        assertEquals(HintSuppression.DEFERRED, reasons(d)["h5"])
        assertEquals(HintSuppression.DEFERRED, reasons(d)["h6"])
    }

    @Test fun hugeListStaysBounded() {
        val cands = (1..10_000).map { hint("h$it") }
        val d = ThinkAlongBudget.decide(cands, calm())
        assertEquals(1, d.surfaced.size)
    }

    @Test fun higherImportanceSurfacesFirstAndStableWithin() {
        val cands = listOf(
            hint("low", HintImportance.LOW),
            hint("hi", HintImportance.HIGH),
            hint("n1", HintImportance.NORMAL),
            hint("n2", HintImportance.NORMAL)
        )
        val d = ThinkAlongBudget.decide(cands, calm(), ThinkAlongPolicy(maxAtOnce = 3, maxPerWindow = 10))
        assertEquals(listOf("hi", "n1", "n2"), d.surfaced.map { it.id })
        assertEquals(HintSuppression.BUDGET, reasons(d)["low"])
    }

    @Test fun invalidPolicyRejected() {
        assertThrows(IllegalArgumentException::class.java) { ThinkAlongPolicy(maxAtOnce = 0) }
        assertThrows(IllegalArgumentException::class.java) { ThinkAlongPolicy(windowMs = 0) }
        assertThrows(IllegalArgumentException::class.java) { ThinkAlongPolicy(maxTextLen = 0) }
    }

    @Test fun invalidStateRejected() {
        assertThrows(IllegalArgumentException::class.java) { ThinkAlongState(nowMs = 0, hintsInWindow = -1) }
    }

    @Test fun invalidHintRejected() {
        assertThrows(IllegalArgumentException::class.java) { ThinkAlongHint("", "text") }
    }
}
