package at.heinz.deviceai.legal.casefile

import at.heinz.deviceai.legal.casefile.CaseRecords.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The reader of the strict line format. All replies in here are made up for the test. */
class CaseRecordsTest {
    private val format = CaseRecords.Format("BLOCK", listOf("A", "B"), "NICHTS", 3)

    private fun read(reply: String) = CaseRecords.read(reply, format)
    private fun texts(reply: String) = read(reply).problems.map { it.line to it.text }

    @Test fun readsWellFormedBlocks() {
        val reading = read("""
            BLOCK
            A: eins
            B: zwei: mit Doppelpunkt, "Anführungszeichen" und | Strich
            ENDE

            BLOCK
            A:drei
            B:    vier
            ENDE
            FERTIG
        """.trimIndent())
        assertTrue(reading.clean)
        assertTrue(reading.finished)
        assertFalse(reading.declaredEmpty)
        assertEquals(listOf(1, 6), reading.records.map { it.line })
        assertEquals(listOf("A" to "eins", "B" to "zwei: mit Doppelpunkt, \"Anführungszeichen\" und | Strich"), reading.records[0].fields.toList())
        assertEquals(mapOf("A" to "drei", "B" to "vier"), reading.records[1].fields)
    }

    @Test fun lineEndsAndIndentationAreLayout() {
        val reading = read("  BLOCK\r\n\tA: x \r\nB: y\rENDE\r\n\r\nFERTIG\r\n")
        assertTrue(reading.clean)
        assertEquals(mapOf("A" to "x", "B" to "y"), reading.records.single().fields)
    }

    @Test fun theNothingFoundLine() {
        read("NICHTS").let {
            assertTrue(it.clean); assertTrue(it.declaredEmpty); assertFalse(it.finished); assertTrue(it.records.isEmpty())
        }
        // Saying it twice is no fault.
        read("NICHTS\nFERTIG\n").let { assertTrue(it.clean); assertTrue(it.finished) }
        assertEquals(listOf(3 to "Text nach der Schlusszeile"), texts("NICHTS\nFERTIG\nFERTIG"))
        assertEquals(listOf(2 to "Text nach der Schlusszeile"), texts("NICHTS\nnoch etwas"))
        // "Nothing" beside a block contradicts itself.
        read("BLOCK\nA: x\nB: y\nENDE\nNICHTS").let {
            assertFalse(it.clean)
            assertEquals(listOf(0 to "„NICHTS“ steht neben Blöcken"), it.problems.map { p -> p.line to p.text })
        }
    }

    @Test fun aReplyThatWasCutOffIsRecognised() {
        read("BLOCK\nA: x\nB: y\nENDE").let {
            assertFalse(it.clean); assertFalse(it.finished)
            assertEquals(1, it.records.size)
            assertEquals(listOf(0 to "Schlusszeile FERTIG fehlt – die Antwort ist möglicherweise abgeschnitten"), it.problems.map { p -> p.line to p.text })
        }
        read("BLOCK\nA: x\nB: abgeschn").let {
            assertFalse(it.clean)
            assertTrue(it.records.isEmpty())
            assertEquals(listOf(1 to "Block ist nicht mit ENDE abgeschlossen", 0 to "Schlusszeile FERTIG fehlt – die Antwort ist möglicherweise abgeschnitten"),
                it.problems.map { p -> p.line to p.text })
        }
        read("").let { assertFalse(it.clean); assertEquals(1, it.problems.size) }
        read("   \n\n \t ").let { assertFalse(it.clean); assertTrue(it.records.isEmpty()) }
    }

    @Test fun everyFieldOnceInItsOrder() {
        assertEquals("wrong order", listOf(2 to "Feld A erwartet"), texts("BLOCK\nB: y\nA: x\nENDE\nFERTIG"))
        assertEquals("missing", listOf(1 to "Feld B fehlt"), texts("BLOCK\nA: x\nENDE\nFERTIG"))
        assertEquals("twice", listOf(3 to "Feld B erwartet"), texts("BLOCK\nA: x\nA: y\nB: z\nENDE\nFERTIG"))
        assertEquals("one too many", listOf(4 to "Zeile nach dem letzten Feld, ENDE erwartet"), texts("BLOCK\nA: x\nB: y\nC: z\nENDE\nFERTIG"))
        assertEquals("empty", listOf(2 to "Feld A ist leer"), texts("BLOCK\nA:\nB: y\nENDE\nFERTIG"))
        assertEquals("blank only", listOf(3 to "Feld B ist leer"), texts("BLOCK\nA: x\nB:   \nENDE\nFERTIG"))
        assertEquals("other spelling of the name", listOf(2 to "Feld A erwartet"), texts("BLOCK\na: x\nB: y\nENDE\nFERTIG"))
        assertEquals("a value over two lines", listOf(3 to "Feld B erwartet"), texts("BLOCK\nA: x\nund weiter\nB: y\nENDE\nFERTIG"))
        assertEquals("empty block", listOf(1 to "Feld A fehlt"), texts("BLOCK\nENDE\nFERTIG"))
        // None of these blocks is read, and nothing is repaired.
        listOf("BLOCK\nB: y\nA: x\nENDE\nFERTIG", "BLOCK\nA: x\nENDE\nFERTIG", "BLOCK\nA: x\nA: y\nB: z\nENDE\nFERTIG",
            "BLOCK\nA: x\nB: y\nC: z\nENDE\nFERTIG", "BLOCK\nA:\nB: y\nENDE\nFERTIG", "BLOCK\nA: x\nund weiter\nB: y\nENDE\nFERTIG")
            .forEach { assertTrue(it, read(it).records.isEmpty()) }
        // A spoiled block costs only itself.
        read("BLOCK\nB: y\nENDE\nBLOCK\nA: gut\nB: auch gut\nENDE\nFERTIG").let {
            assertFalse(it.clean)
            assertEquals(listOf(4), it.records.map { r -> r.line })
        }
        // Words of the format inside a value are just text.
        read("BLOCK\nA: ENDE\nB: FERTIG BLOCK NICHTS\nENDE\nFERTIG").let {
            assertTrue(it.clean)
            assertEquals(mapOf("A" to "ENDE", "B" to "FERTIG BLOCK NICHTS"), it.records.single().fields)
        }
    }

    @Test fun nothingButBlocksIsAccepted() {
        read("Hier sind die Blöcke:\nBLOCK\nA: x\nB: y\nENDE\nFERTIG").let {
            assertFalse(it.clean)
            assertEquals(1, it.records.size)
            assertEquals(listOf(Problem(1, "Zeile gehört nicht zum Format")), it.problems)
        }
        assertEquals(listOf(1 to "Zeile gehört nicht zum Format", 7 to "Text nach der Schlusszeile"),
            texts("```\nBLOCK\nA: x\nB: y\nENDE\nFERTIG\n```"))
        assertEquals(listOf(6 to "Text nach der Schlusszeile"), texts("BLOCK\nA: x\nB: y\nENDE\nFERTIG\nIch hoffe, das hilft."))
        // A block that starts before the last one ended.
        read("BLOCK\nA: x\nBLOCK\nA: p\nB: q\nENDE\nFERTIG").let {
            assertEquals(listOf(Problem(1, "Block ist nicht mit ENDE abgeschlossen")), it.problems)
            assertEquals(listOf(3), it.records.map { r -> r.line })
        }
        read("BLOCK\nA: x\nFERTIG").let {
            assertTrue(it.finished); assertFalse(it.clean); assertTrue(it.records.isEmpty())
            assertEquals(listOf(Problem(1, "Block ist nicht mit ENDE abgeschlossen")), it.problems)
        }
        read("BLOCK\nA: x\nNICHTS").let { assertFalse(it.clean); assertTrue(it.records.isEmpty()) }
        assertEquals(listOf(1 to "Zeile gehört nicht zum Format"), texts("ENDE\nFERTIG"))
        assertEquals("the closing word in small letters is not the closing line", 2, texts("BLOCK\nA: x\nB: y\nENDE\nfertig").size)
    }

    @Test fun limitsAreKept() {
        val block = "BLOCK\nA: x\nB: y\nENDE\n"
        read(block.repeat(3) + "FERTIG").let { assertTrue(it.clean); assertEquals(3, it.records.size) }
        read(block.repeat(5) + "FERTIG").let {
            assertFalse(it.clean)
            assertEquals(3, it.records.size)
            assertEquals(listOf(Problem(0, "Mehr als 3 Blöcke; die überzähligen wurden nicht gelesen")), it.problems)
        }

        val filler = "x".repeat(CaseRecords.MAX_LINE - 3)
        read("BLOCK\nA: $filler\nB: y\nENDE\nFERTIG").let { assertTrue(it.clean); assertEquals(filler, it.records.single().fields["A"]) }
        read("BLOCK\nA: ${filler}x\nB: y\nENDE\nFERTIG").let {
            assertTrue(it.records.isEmpty())
            assertEquals(listOf(Problem(2, "Zeile länger als ${CaseRecords.MAX_LINE} Zeichen")), it.problems)
        }

        val head = "BLOCK\nA: x\nB: y\nENDE\nFERTIG"
        val atLimit = head + "\n".repeat(CaseRecords.MAX_REPLY - head.length)
        assertEquals(CaseRecords.MAX_REPLY, atLimit.length)
        assertTrue(read(atLimit).clean)
        read(atLimit + "\n").let {
            assertTrue(it.records.isEmpty()); assertFalse(it.clean)
            assertEquals(listOf(Problem(0, "Antwort länger als ${CaseRecords.MAX_REPLY} Zeichen")), it.problems)
        }
        read("x".repeat(5_000_000)).let { assertTrue(it.records.isEmpty()); assertEquals(1, it.problems.size) }

        listOf("\u0000", "\u001B[2J", "\u0007", "\u2028", "\u2029", "\u0085").forEach { control ->
            read("BLOCK\nA: x${control}y\nB: y\nENDE\nFERTIG").let {
                assertTrue(it.records.isEmpty()); assertFalse(it.clean)
                assertEquals(listOf(Problem(0, "Steuerzeichen in der Antwort")), it.problems)
            }
        }

        read("Unsinn\n".repeat(500)).let {
            assertEquals(CaseRecords.MAX_PROBLEMS, it.problems.size)
            assertFalse(it.clean)
        }
        assertFalse(runCatching { CaseRecords.Format("X", emptyList(), "N", 1) }.isSuccess)
        assertFalse(runCatching { CaseRecords.Format("X", listOf("A"), "N", 0) }.isSuccess)
        assertFalse(runCatching { CaseRecords.Format("X", listOf("A"), "N", 65) }.isSuccess)
    }

    @Test fun theCorrectionIsShortAndNamesTheLines() {
        assertEquals("", CaseRecords.summary(emptyList()))
        assertEquals("Zeile 3: erstes; zweites", CaseRecords.summary(listOf(Problem(3, "erstes"), Problem(0, "zweites"))))
        val many = (1..9).map { Problem(it, "Fehler $it") }
        assertEquals("Zeile 1: Fehler 1; Zeile 2: Fehler 2; Zeile 3: Fehler 3; Zeile 4: Fehler 4; und 5 weitere", CaseRecords.summary(many))
        val long = CaseRecords.summary((1..4).map { Problem(it, "y".repeat(400)) })
        assertEquals(480, long.length)
    }

    /** Whatever arrives: no exception, never more records than allowed, every record complete and in order. */
    @Test fun arbitraryRepliesNeverBreakTheReaderOrItsPromises() {
        val pieces = listOf("BLOCK", "ENDE", "FERTIG", "NICHTS", "A: x", "B: y", "A:", "B: ", "", " ", "\r", "Text", "A: BLOCK", "ENDE ENDE",
            "C: z", "block", "A: " + "z".repeat(1_300), "\t", "- A: x", "A : x")
        val random = Random(20311218L)
        repeat(4_000) {
            val reply = (0 until random.nextInt(40)).joinToString("\n") { pieces[random.nextInt(pieces.size)] }
            val reading = read(reply)
            assertTrue(reading.records.size <= format.maxRecords)
            reading.records.forEach { record ->
                assertEquals(reply, format.fields, record.fields.keys.toList())
                assertTrue(reply, record.fields.values.all { it.isNotEmpty() && it == it.trim() && it.length <= CaseRecords.MAX_LINE })
            }
            assertTrue(reading.problems.size <= CaseRecords.MAX_PROBLEMS)
            if (reading.clean) assertTrue(reply, reading.problems.isEmpty() && (reading.finished || reading.declaredEmpty))
            if (reading.declaredEmpty && reading.records.isNotEmpty()) assertFalse(reply, reading.clean)
        }
    }
}
