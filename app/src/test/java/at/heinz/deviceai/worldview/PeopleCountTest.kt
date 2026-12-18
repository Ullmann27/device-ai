package at.heinz.deviceai.worldview

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleCountTest {
    private fun box(left: Double, top: Double, width: Double = 0.1, height: Double = 0.3, score: Double = 0.9) =
        PersonBox(left, top, left + width, top + height, score)

    /** [count] persons side by side in rows of thirty, none touching another; up to 480 fit into the picture. */
    private fun crowd(count: Int, width: Double = 0.02, height: Double = 0.06, score: Double = 0.9): List<PersonBox> {
        require(count <= 480 && width <= 0.025 && height <= 0.055 || count <= 360 && width <= 0.025 && height <= 0.07)
        val pitch = if (height <= 0.055) 0.06 else 0.08
        return (0 until count).map { index -> box(0.01 + (index % 30) * 0.03, 0.01 + (index / 30) * pitch, width, height, score) }
    }

    @Test fun `three persons apart are three`() {
        val result = PeopleCount.count(listOf(box(0.1, 0.2), box(0.4, 0.2), box(0.7, 0.2)))
        assertEquals(3, result.count)
        assertEquals(3, result.boxes.size)
        assertFalse(result.uncertain)
        assertFalse(result.atLeast)
        assertEquals("Ich zähle auf dem Bild 3 Personen.", PeopleCount.spoken(result))
        assertEquals("[[D2 zahl | Personen im Bild | 3 | nur gezählt, niemand erkannt]]", PeopleCount.stageDirective(result))
    }

    @Test fun `nobody and one person are said as such`() {
        val nobody = PeopleCount.count(emptyList())
        assertEquals(0, nobody.count)
        assertFalse(nobody.uncertain)
        assertEquals("Ich sehe auf dem Bild keine Person.", PeopleCount.spoken(nobody))
        assertEquals("[[D1 zahl | Personen im Bild | 0 | nur gezählt, niemand erkannt]]", PeopleCount.stageDirective(nobody, "D1"))
        val one = PeopleCount.count(listOf(box(0.3, 0.3)))
        assertEquals("Ich sehe auf dem Bild eine Person.", PeopleCount.spoken(one))
        val weakOne = PeopleCount.count(listOf(box(0.3, 0.3, score = 0.4)))
        assertTrue(weakOne.uncertain)
        assertEquals("Ich sehe auf dem Bild eine Person, bin mir aber nicht sicher.", PeopleCount.spoken(weakOne))
        assertEquals("[[D2 zahl | Personen im Bild | 1 | geschätzt · nur gezählt, niemand erkannt]]", PeopleCount.stageDirective(weakOne))
    }

    @Test fun `several rectangles on the same person count once and the most confident stays`() {
        val result = PeopleCount.count(listOf(box(0.30, 0.20, score = 0.6), box(0.31, 0.21, score = 0.95), box(0.29, 0.20, score = 0.5),
            box(0.70, 0.20, score = 0.8)))
        assertEquals(2, result.count)
        assertEquals(listOf(0.95, 0.8), result.boxes.map { it.score })
    }

    @Test fun `two persons standing close stay two`() {
        // Shoulder to shoulder: the rectangles share a third of their width – less than half of their union.
        val result = PeopleCount.count(listOf(box(0.30, 0.2, width = 0.12), box(0.38, 0.2, width = 0.12)))
        assertEquals(2, result.count)
        assertEquals(0.2, PeopleCount.overlap(box(0.30, 0.2, width = 0.12), box(0.38, 0.2, width = 0.12)), 0.001)
    }

    @Test fun `overlap is the shared share of two rectangles`() {
        val a = PersonBox(0.0, 0.0, 0.4, 0.4, 0.9)
        assertEquals(1.0, PeopleCount.overlap(a, a), 1e-9)
        assertEquals(0.0, PeopleCount.overlap(a, PersonBox(0.4, 0.0, 0.8, 0.4, 0.9)), 1e-9)       // touching edges
        assertEquals(0.0, PeopleCount.overlap(a, PersonBox(0.6, 0.6, 0.9, 0.9, 0.9)), 1e-9)
        assertEquals(1.0 / 3.0, PeopleCount.overlap(a, PersonBox(0.2, 0.0, 0.6, 0.4, 0.9)), 1e-9)
        assertEquals(0.25, PeopleCount.overlap(a, PersonBox(0.1, 0.1, 0.3, 0.3, 0.9)), 1e-9)       // one inside the other
        assertEquals(PeopleCount.overlap(a, PersonBox(0.2, 0.1, 0.6, 0.5, 0.9)), PeopleCount.overlap(PersonBox(0.2, 0.1, 0.6, 0.5, 0.9), a), 1e-12)
    }

    @Test fun `weak detections are dropped at the threshold`() {
        val detections = listOf(box(0.1, 0.2, score = 0.35), box(0.4, 0.2, score = 0.3499), box(0.7, 0.2, score = 0.0))
        assertEquals(1, PeopleCount.count(detections).count)
        assertEquals(2, PeopleCount.count(detections, minScore = 0.3).count)
        assertEquals(0, PeopleCount.count(detections, minScore = 0.99).count)
    }

    @Test fun `rectangles that are none are left out and edges are held inside the picture`() {
        val broken = listOf(
            PersonBox(Double.NaN, 0.1, 0.2, 0.4, 0.9), PersonBox(0.1, 0.1, Double.POSITIVE_INFINITY, 0.4, 0.9),
            PersonBox(0.1, 0.1, 0.2, 0.4, Double.NaN), PersonBox(0.1, 0.1, 0.2, 0.4, 1.01), PersonBox(0.1, 0.1, 0.2, 0.4, -0.1),
            PersonBox(0.5, 0.1, 0.2, 0.4, 0.9),          // right of left
            PersonBox(0.1, 0.5, 0.2, 0.4, 0.9),          // bottom above top
            PersonBox(0.1, 0.1, 0.1, 0.4, 0.9),          // no width
            PersonBox(0.1, 0.1, 0.1005, 0.4, 0.9),       // a hair's breadth
            PersonBox(-0.5, 0.1, 0.2, 0.4, 0.9),         // far outside
            PersonBox(0.1, 0.1, 0.2, 1.5, 0.9),
            PersonBox(120.0, 80.0, 240.0, 400.0, 0.9))   // pixels instead of shares
        assertEquals(0, PeopleCount.count(broken).count)
        for (item in broken) assertNull(item.toString(), PeopleCount.clean(item))
        // A rectangle that sticks out by a rounding error is kept and cut at the edge.
        val cut = PeopleCount.clean(PersonBox(-0.01, 0.2, 0.3, 1.015, 0.9))!!
        assertEquals(PersonBox(0.0, 0.2, 0.3, 1.0, 0.9), cut)
    }

    @Test fun `a crowd is counted but called an estimate`() {
        val result = PeopleCount.count(crowd(40))
        assertEquals(40, result.count)
        assertTrue(result.uncertain)
        assertFalse(result.atLeast)
        assertEquals("Ich zähle auf dem Bild ungefähr 40 Personen. Die Figuren sind klein oder undeutlich, die Zahl ist geschätzt.",
            PeopleCount.spoken(result))
        assertEquals("[[D2 zahl | Personen im Bild | ≈ 40 | geschätzt · nur gezählt, niemand erkannt]]", PeopleCount.stageDirective(result))
        assertFalse(PeopleCount.count(crowd(PeopleCount.CROWD - 1)).uncertain)
        assertTrue(PeopleCount.count(crowd(PeopleCount.CROWD)).uncertain)
    }

    @Test fun `small or weak figures make a small count an estimate too`() {
        // Seen from a far camera: figures less than four percent of the picture high.
        assertTrue(PeopleCount.count(crowd(6, width = 0.01, height = 0.03)).uncertain)
        assertFalse(PeopleCount.count(crowd(6, width = 0.02, height = 0.06)).uncertain)
        // More than a third of the detections just above the threshold.
        val mixed = crowd(4) + crowd(6, score = 0.4).map { it.copy(top = it.top + 0.5, bottom = it.bottom + 0.5) }
        assertTrue(PeopleCount.count(mixed).uncertain)
    }

    @Test fun `beyond the limit the figure is a floor`() {
        val result = PeopleCount.count(crowd(450, width = 0.012, height = 0.05))
        assertEquals(PeopleCount.MAX_PEOPLE, result.count)
        assertTrue(result.atLeast)
        assertTrue(result.uncertain)
        assertEquals("Auf dem Bild sind mindestens 300 Personen – es sind zu viele, um sie einzeln sicher zu zählen.", PeopleCount.spoken(result))
        assertEquals("[[D2 zahl | Personen im Bild | ≥ 300 | geschätzt · nur gezählt, niemand erkannt]]", PeopleCount.stageDirective(result))
        // Exactly at the limit nothing was left out.
        val exact = PeopleCount.count(crowd(PeopleCount.MAX_PEOPLE, width = 0.012, height = 0.05))
        assertEquals(PeopleCount.MAX_PEOPLE, exact.count)
        assertFalse(exact.atLeast)
    }

    @Test fun `a flood of detections is bounded and answered quickly`() {
        val random = java.util.Random(7)
        val flood = (0 until 200_000).map {
            val left = random.nextDouble() * 0.9
            val top = random.nextDouble() * 0.7
            PersonBox(left, top, left + 0.02 + random.nextDouble() * 0.05, top + 0.05 + random.nextDouble() * 0.2, random.nextDouble())
        }
        val started = System.nanoTime()
        val result = PeopleCount.count(flood)
        assertTrue("took too long", System.nanoTime() - started < 20_000_000_000L)
        assertTrue(result.count in 1..PeopleCount.MAX_PEOPLE)
        assertTrue(result.uncertain)
        // No two counted rectangles cover each other by more than the limit.
        for (i in result.boxes.indices) for (j in i + 1 until result.boxes.size)
            assertTrue(PeopleCount.overlap(result.boxes[i], result.boxes[j]) <= PeopleCount.DEFAULT_OVERLAP)
    }

    @Test fun `the count does not depend on the order of the detections`() {
        val detections = crowd(12) + listOf(box(0.011, 0.012, 0.02, 0.06, 0.5), box(0.5, 0.5, 0.2, 0.4, 0.7), box(0.52, 0.52, 0.2, 0.4, 0.7))
        val expected = PeopleCount.count(detections)
        repeat(25) { round ->
            assertEquals(expected, PeopleCount.count(detections.shuffled(java.util.Random(round.toLong()))))
        }
    }

    @Test fun `thresholds outside a sane range are refused`() {
        for (score in listOf(0.0, 0.04, 1.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY))
            assertThrows(score.toString(), IllegalArgumentException::class.java) { PeopleCount.count(emptyList(), minScore = score) }
        for (limit in listOf(0.0, 0.05, 0.95, 1.0, Double.NaN))
            assertThrows(limit.toString(), IllegalArgumentException::class.java) { PeopleCount.count(emptyList(), maxOverlap = limit) }
    }

    @Test fun `an unknown slot shows nothing`() {
        val result = PeopleCount.count(listOf(box(0.1, 0.2)))
        for (slot in listOf("", "D5", "D0", "TAFEL", "GROSS", "d2", "D2]] [[D1", "SZENE")) assertEquals("", PeopleCount.stageDirective(result, slot))
        for (slot in listOf("D1", "D2", "D3", "D4")) assertTrue(PeopleCount.stageDirective(result, slot).startsWith("[[$slot zahl | "))
    }

    @Test fun `the marks hold rectangles and nothing that tells persons apart`() {
        val result = PeopleCount.count(listOf(box(0.70001, 0.2, score = 0.99), box(0.1, 0.25, score = 0.5), box(0.4, 0.123456789, score = 0.8)))
        val marks = JSONObject(PeopleCount.marks(result))
        assertEquals(setOf("count", "estimate", "atLeast", "boxes"), marks.keys().asSequence().toSet())
        assertEquals(3, marks.getInt("count"))
        assertFalse(marks.getBoolean("estimate"))
        assertFalse(marks.getBoolean("atLeast"))
        val boxes = marks.getJSONArray("boxes")
        assertEquals(3, boxes.length())
        // Left to right, four numbers each, four decimals, no score.
        assertEquals("[0.1,0.25,0.2,0.55]", boxes.getJSONArray(0).toString())
        assertEquals("[0.4,0.1235,0.5,0.4235]", boxes.getJSONArray(1).toString())
        assertEquals(4, boxes.getJSONArray(2).length())
        assertEquals(0.7, boxes.getJSONArray(2).getDouble(0), 1e-9)
        assertFalse(PeopleCount.marks(result).contains("score") || PeopleCount.marks(result).contains("0.99"))
        // Empty and bounded.
        assertEquals("{\"count\":0,\"estimate\":false,\"atLeast\":false,\"boxes\":[]}".length, PeopleCount.marks(PeopleCount.count(emptyList())).length)
        val many = JSONObject(PeopleCount.marks(PeopleCount.count(crowd(450, width = 0.012, height = 0.05))))
        assertEquals(PeopleCount.MAX_PEOPLE, many.getJSONArray("boxes").length())
        assertTrue(many.getBoolean("atLeast"))
    }

    @Test fun `a confident person late in a long list is not cut off before the choice`() {
        // More weak detections than are looked at, all on one spot, and then one clear person elsewhere.
        val weak = List(PeopleCount.MAX_DETECTIONS * 5) { PersonBox(0.10, 0.10, 0.20, 0.50, 0.40) }
        val late = PersonBox(0.70, 0.20, 0.80, 0.60, 0.97)
        val result = PeopleCount.count(weak + late)
        assertEquals(2, result.count)
        assertEquals(late, result.boxes.first())
    }
}
