package at.heinz.deviceai.avatar.stagecraft

import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Occasion
import at.heinz.deviceai.avatar.stagecraft.MeshyClipCatalog.Way
import at.heinz.deviceai.avatar.stagecraft.MeshyShoppingList.MotionMode
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The order list counts what is missing with Meshy's prices – and orders nothing. */
class MeshyShoppingListTest {
    private val all = Occasion.entries.toSet()

    @Test fun pricesAreThoseOfMeshysPriceList() {
        assertEquals(3, MeshyShoppingList.CREDITS_LIBRARY_ACTION)
        assertEquals(5, MeshyShoppingList.CREDITS_RIGGING)
        assertEquals(3, MeshyShoppingList.CREDITS_MOTION_SWIFT)
        assertEquals(10, MeshyShoppingList.CREDITS_MOTION_PRIME)
        assertEquals(3, MeshyShoppingList.CREDITS_APPLY_MOTION)
        assertEquals(10, MeshyShoppingList.MAX_ACTIONS_PER_REQUEST)
        assertEquals(3, MotionMode.SWIFT.credits)
        assertEquals(10, MotionMode.PRIME.credits)
    }

    @Test fun withNothingBoughtEveryOccasionIsOnTheList() {
        val plan = MeshyShoppingList.plan(emptySet(), rigAlive = true)
        assertEquals(Occasion.entries.toList(), plan.items.map { it.occasion })
        assertEquals(listOf(3, 3, 3, 6, 6, 6, 6, 6, 6, 6), plan.items.map { it.credits })
        assertEquals(0, plan.rigCredits)
        assertEquals(36, plan.requiredCredits)
        assertEquals(15, plan.optionalCredits)
        assertEquals(51, plan.totalCredits)
        assertEquals(listOf(listOf(0, 47, 313)), plan.libraryRequests)
        assertEquals(18, plan.alternativesCredits)
    }

    @Test fun todayNothingIsCoveredBecauseNoBoughtClipServesTheStage() {
        assertEquals(emptySet<Occasion>(), MeshyShoppingList.covered())
        assertEquals(51, MeshyShoppingList.plan(MeshyShoppingList.covered(), rigAlive = true).totalCredits)
    }

    @Test fun anExpiredRigCostsRiggingOnceMore() {
        val plan = MeshyShoppingList.plan(emptySet(), rigAlive = false)
        assertEquals(5, plan.rigCredits)
        assertEquals(41, plan.requiredCredits)
        assertEquals(15, plan.optionalCredits)
        assertEquals(56, plan.totalCredits)
    }

    @Test fun theBetterMotionModelCostsMorePerGeneratedClip() {
        val plan = MeshyShoppingList.plan(emptySet(), rigAlive = true, mode = MotionMode.PRIME)
        assertEquals(listOf(3, 3, 3, 13, 13, 13, 13, 13, 13, 13), plan.items.map { it.credits })
        assertEquals(71, plan.requiredCredits)
        assertEquals(29, plan.optionalCredits)
        assertEquals(100, plan.totalCredits)
        // Presets cost the same in both modes.
        assertEquals(MeshyShoppingList.plan(emptySet(), true).libraryRequests, plan.libraryRequests)
        assertEquals(18, plan.alternativesCredits)
    }

    @Test fun whenEverythingIsThereNothingIsOrderedNotEvenARig() {
        for (rigAlive in listOf(true, false)) for (mode in MotionMode.entries) {
            val plan = MeshyShoppingList.plan(all, rigAlive, mode)
            assertTrue(plan.items.isEmpty())
            assertEquals(0, plan.rigCredits)
            assertEquals(0, plan.totalCredits)
            assertEquals(0, plan.alternativesCredits)
            assertTrue(plan.libraryRequests.isEmpty())
            assertEquals(listOf("Nötig: 0 Credits · Zugaben: 0 Credits · zusammen: 0 Credits"), plan.lines())
        }
    }

    @Test fun whatIsInstalledLeavesTheList() {
        val plan = MeshyShoppingList.plan(setOf(Occasion.STAND, Occasion.EXPLAIN), rigAlive = true)
        assertEquals(listOf(Occasion.LISTEN) + Occasion.entries.filter { it.pointing } + Occasion.ENTER + Occasion.LEAVE,
            plan.items.map { it.occasion })
        assertEquals(30, plan.requiredCredits)
        assertEquals(15, plan.optionalCredits)
        assertEquals(listOf(listOf(47)), plan.libraryRequests)
        assertEquals(0, plan.alternativesCredits)

        val onlyNiceties = MeshyShoppingList.plan(all - Occasion.LISTEN - Occasion.LEAVE, rigAlive = false)
        assertEquals(5, onlyNiceties.requiredCredits)
        assertEquals(9, onlyNiceties.optionalCredits)
        assertEquals(14, onlyNiceties.totalCredits)
    }

    @Test fun theShelfSaysWhatIsInstalled() {
        assertEquals(setOf(Occasion.STAND, Occasion.LISTEN), MeshyShoppingList.covered(StagecraftFixtures.shelf(Occasion.STAND, Occasion.LISTEN)))
        assertEquals(all, MeshyShoppingList.covered(StagecraftFixtures.FULL_SHELF))
        assertEquals(emptySet<Occasion>(), MeshyShoppingList.covered(FigureShelf.EMPTY))
        assertTrue(MeshyShoppingList.plan(MeshyShoppingList.covered(StagecraftFixtures.FULL_SHELF), rigAlive = false).items.isEmpty())
    }

    @Test fun everyItemNamesItsWayAndTheOtherPresetsToChooseFrom() {
        val items = MeshyShoppingList.plan(emptySet(), rigAlive = true).items.associateBy { it.occasion }
        assertEquals(Way.Library(MeshyClipCatalog.LIBRARY.first { it.id == 0 }), items.getValue(Occasion.STAND).way)
        assertEquals(listOf(11, 243, 336), items.getValue(Occasion.STAND).alternatives.map { it.action.id })
        assertEquals(listOf(314, 310, 56), items.getValue(Occasion.EXPLAIN).alternatives.map { it.action.id })
        assertTrue(items.getValue(Occasion.LISTEN).alternatives.isEmpty())
        for (occasion in Occasion.entries.filter { it.pointing || it == Occasion.ENTER || it == Occasion.LEAVE }) {
            assertTrue(occasion.name, items.getValue(occasion).way is Way.Generate)
            assertTrue(occasion.name, items.getValue(occasion).alternatives.isEmpty())
        }
        for (item in items.values) {
            assertEquals(item.occasion.required, item.required)
            assertEquals(MeshyClipCatalog.WAYS.getValue(item.occasion).first(), item.way)
        }
    }

    @Test fun everyCombinationOfInstalledClipsAddsUp() {
        val occasions = Occasion.entries
        for (mask in 0 until (1 shl occasions.size)) {
            val covered = occasions.filterIndexed { index, _ -> mask and (1 shl index) != 0 }.toSet()
            for (rigAlive in listOf(true, false)) for (mode in MotionMode.entries) {
                val plan = MeshyShoppingList.plan(covered, rigAlive, mode)
                assertEquals(occasions.filter { it !in covered }, plan.items.map { it.occasion })
                assertEquals(if (plan.items.isEmpty() || rigAlive) 0 else 5, plan.rigCredits)
                assertEquals(plan.items.sumOf { it.credits } + plan.rigCredits, plan.totalCredits)
                assertEquals(plan.requiredCredits + plan.optionalCredits, plan.totalCredits)
                assertTrue(plan.items.all { it.credits > 0 })
                val ids = plan.libraryRequests.flatten()
                assertEquals(ids.size, ids.toSet().size)
                assertTrue(plan.libraryRequests.all { it.isNotEmpty() && it.size <= MeshyShoppingList.MAX_ACTIONS_PER_REQUEST })
                assertEquals(plan.items.mapNotNull { (it.way as? Way.Library)?.action?.id }, ids)
                assertEquals(plan.items.sumOf { it.alternatives.size } * 3, plan.alternativesCredits)
                // One more installed clip never makes the list dearer.
                for (more in occasions.filter { it !in covered })
                    assertTrue(MeshyShoppingList.plan(covered + more, rigAlive, mode).totalCredits <= plan.totalCredits)
            }
        }
    }

    @Test fun theRigLivesUntilItsLastMillisecond() {
        assertTrue(MeshyShoppingList.rigAlive(1_000, 999))
        assertFalse(MeshyShoppingList.rigAlive(1_000, 1_000))
        assertFalse(MeshyShoppingList.rigAlive(1_000, 1_001))
        assertFalse(MeshyShoppingList.rigAlive(Long.MIN_VALUE, Long.MIN_VALUE))
        assertTrue(MeshyShoppingList.rigAlive(Long.MAX_VALUE, Long.MIN_VALUE))
        assertFalse(MeshyShoppingList.rigAlive(Long.MIN_VALUE, Long.MAX_VALUE))
        assertFalse(MeshyShoppingList.rigAlive(Long.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(MeshyShoppingList.rigAlive(0, 0))
    }

    @Test fun theBoughtRigEndsOnTheMorningOfTheTwentyFirst() {
        val expires = MeshyClipCatalog.FIGURE.rigExpiresAtEpochMillis
        assertTrue(MeshyShoppingList.rigAlive(expires, Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()))
        assertTrue(MeshyShoppingList.rigAlive(expires, Instant.parse("2026-12-21T06:22:56Z").toEpochMilli()))
        assertFalse(MeshyShoppingList.rigAlive(expires, Instant.parse("2026-12-21T06:22:57Z").toEpochMilli()))
        val late = MeshyShoppingList.plan(MeshyShoppingList.covered(),
            MeshyShoppingList.rigAlive(expires, Instant.parse("2026-12-22T00:00:00Z").toEpochMilli()))
        assertEquals(56, late.totalCredits)
    }

    @Test fun theListIsWrittenInTheOwnersLanguage() {
        val lines = MeshyShoppingList.plan(emptySet(), rigAlive = true).lines()
        assertEquals(12, lines.size)
        assertEquals("Ruhig stehen: Bibliothek Nr. 0 „Idle“ – 3 Credits", lines[0])
        assertEquals("Zuhören: Bibliothek Nr. 47 „Listening Gesture“ – 3 Credits (Zugabe)", lines[1])
        assertEquals("Erklären mit den Händen: Bibliothek Nr. 313 „Talk with Hands Open“ – 3 Credits", lines[2])
        assertEquals("Zeigen nach links oben: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits", lines[3])
        assertEquals("Abgang: vom ganzen Körper zum Kopf: von Meshy aus Text erzeugen und auf die Figur übertragen – 6 Credits (Zugabe)", lines[9])
        assertEquals("Nötig: 36 Credits · Zugaben: 15 Credits · zusammen: 51 Credits", lines[10])
        assertEquals("Alle Auswahl-Clips zum Vergleichen dazu: 18 Credits", lines[11])
        assertEquals(3, lines.count { it.endsWith("(Zugabe)") })
    }

    @Test fun anExpiredRigIsItsOwnLine() {
        val lines = MeshyShoppingList.plan(emptySet(), rigAlive = false).lines()
        assertEquals(13, lines.size)
        assertEquals("Figur erneut mit Skelett versehen (das alte ist bei Meshy gelöscht) – 5 Credits", lines[10])
        assertEquals("Nötig: 41 Credits · Zugaben: 15 Credits · zusammen: 56 Credits", lines[11])
        for (line in lines) assertFalse(line, line.any { it.isISOControl() })
    }
}
