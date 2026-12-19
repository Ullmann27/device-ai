package at.heinz.deviceai.coding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class CodingStyleFingerprintTest {
    private val kotlin = """
        |package sample
        |
        |// The registry is only used when the cache is empty.
        |/** Returns the value that was stored for the key. */
        |class ValueRegistry {
        |    private val storedValues = HashMap<String, Int>()
        |
        |    // Each entry is checked before it is written.
        |    fun readValue(key: String): Int {
        |        if (storedValues.containsKey(key)) {
        |            return storedValues.getValue(key)
        |        }
        |        return DEFAULT_VALUE
        |    }
        |
        |    fun writeValue(key: String, value: Int) {
        |        storedValues[key] = value
        |    }
        |
        |    fun <T> List<T>.secondOrNull(): T? {
        |        return if (size > 1) this[1] else null
        |    }
        |
        |    companion object {
        |        const val DEFAULT_VALUE = 0
        |        const val MAX_ENTRY_COUNT = 64
        |        const val MIN_ENTRY_COUNT = 1
        |    }
        |}
        |
        |interface ValueListener {
        |    fun onValueChanged(key: String)
        |}
        |
        |object RegistryHolder {
        |    val sharedRegistry = ValueRegistry()
        |}
        |""".trimMargin()

    private val gdscript = listOf(
        "extends CharacterBody2D",
        "class_name PlayerController",
        "",
        "# Die Geschwindigkeit wird nur beim Start gesetzt.",
        "const MAX_SPEED = 300.0",
        "const JUMP_FORCE = -420.0",
        "const WALL_SLIDE_SPEED = 60.0",
        "",
        "@export var move_speed: float = 200.0",
        "var jump_count = 0",
        "var is_on_wall_now = false",
        "",
        "",
        "# Bewegt die Figur und prüft, ob sie auf dem Boden steht.",
        "func _physics_process(delta):",
        "\tif not is_on_floor():",
        "\t\tvelocity.y += 980.0 * delta",
        "\tvar input_direction = Input.get_axis(\"move_left\", \"move_right\")",
        "\tvelocity.x = input_direction * move_speed",
        "\tmove_and_slide()",
        "",
        "",
        "# Der Sprung ist nicht möglich, wenn die Figur fällt.",
        "func try_jump():",
        "\tif jump_count < 2:",
        "\t\tvelocity.y = JUMP_FORCE",
        "\t\tjump_count += 1",
        "",
        "",
        "func reset_jump_count():",
        "\tjump_count = 0",
        "\tprint(\"zurückgesetzt\")",
        "\tprint(\"fertig\")",
        "\tprint(\"ok\")",
        "\tprint(\"bereit\")",
        ""
    ).joinToString("\n")

    private val javascript = """
        |import { readFile } from 'node:fs/promises'
        |import path from 'node:path'
        |
        |const defaultName = 'settings.json'
        |const maxRetries = 3
        |
        |export async function loadSettings(baseDir) {
        |  const filePath = path.join(baseDir, defaultName)
        |  const text = await readFile(filePath, 'utf8')
        |  return JSON.parse(text)
        |}
        |
        |const formatEntry = (entry) => {
        |  const label = entry.label ?? 'unnamed'
        |  return `${'$'}{label}: ${'$'}{entry.value}`
        |}
        |
        |function printAll(entries) {
        |  for (const entry of entries) {
        |    console.log(formatEntry(entry))
        |  }
        |}
        |""".trimMargin()

    private val java = """
        |public class Counter
        |{
        |    private static final int MAX_VALUE = 10;
        |    private int currentValue;
        |
        |    public int nextValue()
        |    {
        |        if (currentValue < MAX_VALUE)
        |        {
        |            currentValue++;
        |        }
        |        else
        |        {
        |            currentValue = 0;
        |        }
        |        return currentValue;
        |    }
        |
        |    public void resetValue()
        |    {
        |        currentValue = 0;
        |    }
        |
        |    public static String describeValue(int value)
        |    {
        |        return "value " + value;
        |    }
        |}
        |""".trimMargin()

    // ── What is measured ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun kotlinWithFourSpacesCamelCaseAndEnglishComments() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, kotlin)
        assertEquals(1, style.files)
        assertEquals(CodingIndentKind.SPACES, style.indentKind)
        assertEquals(4, style.indentWidth)
        assertEquals(CodingBraceStyle.SAME_LINE, style.braceStyle)
        assertEquals(0, style.braceNextLine)
        assertEquals(CodingCase.LOWER_CAMEL, style.dominantCase(CodingNameKind.FUNCTION))
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 4), style.names[CodingNameKind.FUNCTION])
        assertEquals(CodingCase.UPPER_CAMEL, style.dominantCase(CodingNameKind.TYPE))
        assertEquals(mapOf(CodingCase.UPPER_CAMEL to 3), style.names[CodingNameKind.TYPE])
        assertEquals(CodingCase.SCREAMING_SNAKE, style.dominantCase(CodingNameKind.CONSTANT))
        // Two variables are not enough to call a style.
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 2), style.names[CodingNameKind.VARIABLE])
        assertNull(style.dominantCase(CodingNameKind.VARIABLE))
        assertEquals(CodingCommentLanguage.ENGLISH, style.commentLanguage)
        assertEquals(3, style.englishComments)
        assertEquals(CodingLineEnding.LF, style.lineEnding)
        assertEquals(1, style.filesWithFinalNewline)
        assertEquals(0, style.trailingWhitespaceLines)
        assertEquals(0, style.incompleteFiles)
        // Kotlin has one kind of string quote; it is not a style choice.
        assertNull(style.preferredQuote)
        assertNull(style.semicolons)
        val text = style.describe()
        assertTrue(text, text.startsWith("Measured style of the existing Kotlin code (1 file(s), "))
        assertTrue(text, text.contains("- Indentation: 4 spaces, no tabs."))
        assertTrue(text, text.contains("- Braces: the opening brace ends the line that starts the block."))
        assertTrue(text, text.contains("- Names: functions lowerCamelCase, constants SCREAMING_SNAKE_CASE, types UpperCamelCase."))
        assertTrue(text, text.contains("- Comments are written in English."))
    }

    @Test
    fun gdscriptWithTabsSnakeCaseAndGermanComments() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.GDSCRIPT, gdscript)
        assertEquals(CodingIndentKind.TABS, style.indentKind)
        assertNull(style.indentWidth)
        assertEquals(13, style.tabIndentedLines)
        assertEquals(0, style.spaceIndentedLines)
        assertEquals(CodingCase.SNAKE, style.dominantCase(CodingNameKind.FUNCTION))
        assertEquals(mapOf(CodingCase.SNAKE to 3), style.names[CodingNameKind.FUNCTION])
        assertEquals(mapOf(CodingCase.SNAKE to 4), style.names[CodingNameKind.VARIABLE])
        assertEquals(mapOf(CodingCase.SCREAMING_SNAKE to 3), style.names[CodingNameKind.CONSTANT])
        assertEquals(mapOf(CodingCase.UPPER_CAMEL to 1), style.names[CodingNameKind.TYPE])
        assertEquals(CodingCommentLanguage.GERMAN, style.commentLanguage)
        assertEquals('"', style.preferredQuote)
        assertEquals(CodingBraceStyle.UNKNOWN, style.braceStyle)
        // A tab counts four columns: "\t\tvelocity.y += 980.0 * delta" is 8 + 27.
        assertEquals(1, style.columnHistogram[35])
        val text = style.describe()
        assertTrue(text, text.contains("- Indentation: tabs."))
        assertTrue(text, text.contains("- Comments are written in German."))
        assertTrue(text, text.contains("- Strings: double quotes."))
    }

    @Test
    fun javascriptWithTwoSpacesSingleQuotesAndNoSemicolons() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.JAVASCRIPT, javascript)
        assertEquals(CodingIndentKind.SPACES, style.indentKind)
        assertEquals(2, style.indentWidth)
        assertEquals('\'', style.preferredQuote)
        assertEquals(5, style.singleQuoted)
        assertEquals(0, style.doubleQuoted)
        assertEquals(false, style.semicolons)
        assertEquals(0, style.semicolonLines)
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 3), style.names[CodingNameKind.FUNCTION])
        assertEquals(CodingCase.LOWER_CAMEL, style.dominantCase(CodingNameKind.VARIABLE))
        val text = style.describe()
        assertTrue(text, text.contains("- Indentation: 2 spaces, no tabs."))
        assertTrue(text, text.contains("- Strings: single quotes."))
        assertTrue(text, text.contains("- Statements have no semicolon."))

        val other = CodingStyleFingerprint.measure(CodingLanguage.JAVASCRIPT,
            (1..6).joinToString("") { "const value$it = \"text\";\n" })
        assertEquals(true, other.semicolons)
        assertEquals('"', other.preferredQuote)
        // Both together are no longer clear, and the fingerprint says so by saying nothing.
        val both = style + other
        assertNull(both.semicolons)
        assertNull(both.preferredQuote)
        assertEquals(2, both.files)
    }

    @Test
    fun javaWithBracesOnTheirOwnLine() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.JAVA, java)
        assertEquals(CodingBraceStyle.NEXT_LINE, style.braceStyle)
        assertEquals(6, style.braceNextLine)
        assertEquals(0, style.braceSameLine)
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 3), style.names[CodingNameKind.FUNCTION])
        assertEquals(mapOf(CodingCase.UPPER_CAMEL to 1), style.names[CodingNameKind.TYPE])
        assertEquals(mapOf(CodingCase.SCREAMING_SNAKE to 1), style.names[CodingNameKind.CONSTANT])
        assertTrue(style.describe().contains("- Braces: the opening brace stands on its own line."))
    }

    @Test
    fun namesInsideStringsAndCommentsAreNotCounted() {
        val text = listOf(
            "class NameHolder {",
            "    val message = \"fun bad_name() { val other_bad = 1 }\" // fun also_bad() and class lower_type",
            "    /* fun block_bad() { class another_bad } */",
            "    val raw = \"\"\"",
            "        fun raw_bad() {",
            "        class raw_type",
            "    \"\"\"",
            "    fun goodName() = message",
            "}",
            ""
        ).joinToString("\n")
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, text)
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 1), style.names[CodingNameKind.FUNCTION])
        assertEquals(mapOf(CodingCase.UPPER_CAMEL to 1), style.names[CodingNameKind.TYPE])
        assertEquals(mapOf(CodingCase.LOWER to 2), style.names[CodingNameKind.VARIABLE])
        // Only the class line ends a block opener; the braces inside the string and the comment do not count.
        assertEquals(1, style.braceSameLine)
    }

    @Test
    fun cssSelectorsAndCustomProperties() {
        val css = """
            |:root {
            |  --panel-glow: #3df;
            |  --panel-edge: 2px;
            |  --text-main: #fff;
            |}
            |.holo-panel,
            |.holo-panel .panel-title {
            |  margin: .5em;
            |  background: url(img/back.png);
            |}
            |.panel-body {
            |  padding: 4px;
            |}
            |.panel-title:hover { color: var(--text-main); }
            |""".trimMargin()
        val style = CodingStyleFingerprint.measure(CodingLanguage.CSS, css)
        // The values `.5em` and `back.png` are no class selectors.
        assertEquals(mapOf(CodingCase.KEBAB to 5), style.names[CodingNameKind.SELECTOR])
        assertEquals(mapOf(CodingCase.KEBAB to 3), style.names[CodingNameKind.VARIABLE])
        assertEquals(CodingCase.KEBAB, style.dominantCase(CodingNameKind.SELECTOR))
        assertEquals(2, style.indentWidth)
    }

    @Test
    fun lineEndingsFinalNewlineTrailingBlanksAndLength() {
        assertEquals(CodingLineEnding.CRLF, CodingStyleFingerprint.measure(CodingLanguage.JSON, "{\r\n\"a\": 1\r\n}\r\n").lineEnding)
        assertEquals(CodingLineEnding.MIXED, CodingStyleFingerprint.measure(CodingLanguage.JSON, "{\r\n\"a\": 1\n}\n").lineEnding)
        assertEquals(CodingLineEnding.UNKNOWN, CodingStyleFingerprint.measure(CodingLanguage.JSON, "{}").lineEnding)
        val open = CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, "a\nb")
        assertEquals(0, open.filesWithFinalNewline)
        assertEquals(1, open.filesWithoutFinalNewline)
        assertEquals(1, open.lfLines)
        assertEquals(2, CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, "a \nb\t\nc\n \n").trailingWhitespaceLines)

        val lines = "0123456789\n".repeat(100) + "x".repeat(150) + "\n"
        val style = CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, lines)
        assertEquals(10, style.columnsP95)
        assertEquals(150, style.maxColumns)
        assertEquals(101, style.lines)
        val long = CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, "y".repeat(300) + "\n")
        assertEquals(1, long.columnHistogram[CodingStyleFingerprint.HISTOGRAM_COLUMNS])
        // Beyond the histogram the 95 % column is not known: it is not replaced by the longest line (review finding).
        assertNull(long.columnsP95)
        assertTrue(long.longLines)
        assertFalse(style.longLines)
        assertNull(CodingStyleFingerprint(CodingLanguage.KOTLIN).columnsP95)
        assertFalse(CodingStyleFingerprint(CodingLanguage.KOTLIN).longLines)
        val wide = CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, "z".repeat(250) + "\n" + "short line\n".repeat(9))
        assertTrue(wide.describe(), wide.describe().contains("- Line length: more than 5 % of the lines are longer than 200 columns " +
            "(longest: 250); keep the length of the lines around your change."))
        assertFalse(wide.describe().contains("95 %"))
    }

    @Test
    fun belowTheMinimumNothingIsClaimed() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "class A {\n    fun b() = 1\n}\n")
        assertEquals(CodingIndentKind.UNKNOWN, style.indentKind)
        assertNull(style.indentWidth)
        assertEquals(CodingBraceStyle.UNKNOWN, style.braceStyle)
        CodingNameKind.entries.forEach { assertNull(style.dominantCase(it)) }
        assertEquals(CodingCommentLanguage.UNKNOWN, style.commentLanguage)
        val text = style.describe()
        assertFalse(text, text.contains("Indentation") || text.contains("Names") || text.contains("Braces") || text.contains("Comments"))
        assertEquals("", CodingStyleFingerprint(CodingLanguage.KOTLIN).describe())
        assertEquals("", CodingStyleFingerprint.measureAll(CodingLanguage.KOTLIN, emptyList()).describe())
    }

    @Test
    fun mixedIndentationAndMixedNamesAreReportedAsMixed() {
        val mixed = (1..6).joinToString("") { "\tline$it()\n    other$it()\n" }
        val style = CodingStyleFingerprint.measure(CodingLanguage.GDSCRIPT, mixed)
        assertEquals(CodingIndentKind.MIXED, style.indentKind)
        assertTrue(style.describe().contains("tabs and spaces are both in use"))
        val names = "func snake_name():\n\tpass\nfunc camelName():\n\tpass\nfunc other_name():\n\tpass\nfunc nextName():\n\tpass\n"
        assertNull(CodingStyleFingerprint.measure(CodingLanguage.GDSCRIPT, names).dominantCase(CodingNameKind.FUNCTION))
        // A tab followed by spaces within one line is its own kind.
        assertEquals(1, CodingStyleFingerprint.measure(CodingLanguage.GDSCRIPT, "a\n\t  b\n").mixedIndentedLines)
    }

    // ── Adding up ────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun fingerprintsOfSeveralFilesAddUpExactly() {
        val a = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, kotlin)
        val b = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "class Other {\n    fun snake_one() {}\n}\n")
        val sum = a + b
        assertEquals(2, sum.files)
        assertEquals(a.lines + b.lines, sum.lines)
        assertEquals(a.spaceIndentedLines + b.spaceIndentedLines, sum.spaceIndentedLines)
        assertEquals(a.columnHistogram.indices.map { a.columnHistogram[it] + b.columnHistogram[it] }, sum.columnHistogram)
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 4, CodingCase.SNAKE to 1), sum.names[CodingNameKind.FUNCTION])
        assertEquals(maxOf(a.maxColumns, b.maxColumns), sum.maxColumns)
        assertEquals(sum, CodingStyleFingerprint.measureAll(CodingLanguage.KOTLIN, listOf(kotlin, "class Other {\n    fun snake_one() {}\n}\n")))
        assertEquals(a, a + CodingStyleFingerprint(CodingLanguage.KOTLIN))
        assertThrows(IllegalArgumentException::class.java) { a + CodingStyleFingerprint(CodingLanguage.PYTHON) }
    }

    @Test
    fun countsSaturateInsteadOfOverflowing() {
        val huge = CodingStyleFingerprint(CodingLanguage.KOTLIN, files = Int.MAX_VALUE, lines = Int.MAX_VALUE,
            tabIndentedLines = Int.MAX_VALUE, braceSameLine = Int.MAX_VALUE, lfLines = Int.MAX_VALUE,
            names = mapOf(CodingNameKind.FUNCTION to mapOf(CodingCase.SNAKE to Int.MAX_VALUE)),
            columnHistogram = List(CodingStyleFingerprint.HISTOGRAM_COLUMNS + 1) { Int.MAX_VALUE })
        val sum = huge + huge + huge
        assertEquals(Int.MAX_VALUE, sum.files)
        assertEquals(Int.MAX_VALUE, sum.lines)
        assertEquals(Int.MAX_VALUE, sum.names.getValue(CodingNameKind.FUNCTION).getValue(CodingCase.SNAKE))
        assertTrue(sum.columnHistogram.all { it == Int.MAX_VALUE })
        assertEquals(CodingIndentKind.TABS, sum.indentKind)
        assertEquals(CodingBraceStyle.SAME_LINE, sum.braceStyle)
        assertEquals(CodingLineEnding.LF, sum.lineEnding)
        assertEquals(CodingCase.SNAKE, sum.dominantCase(CodingNameKind.FUNCTION))
        assertTrue(sum.columnsP95!! in 0..CodingStyleFingerprint.HISTOGRAM_COLUMNS)
        assertThrows(IllegalArgumentException::class.java) { CodingStyleFingerprint(CodingLanguage.KOTLIN, columnHistogram = listOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { CodingStyleFingerprint(CodingLanguage.KOTLIN, indentWidthVotes = emptyList()) }
    }

    @Test
    fun aFingerprintCarriesNoSourceText() {
        val text = "// Geheimwort Zauberformel und der Rest ist nicht wichtig\nclass ZzUniqueTypeQq {\n" +
            "    fun zzUniqueIdentifierQq() = \"zzStringLiteralQq\"\n}\n"
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, text)
        val everything = style.toString() + style.describe(CodingStyleFingerprint.MAX_DESCRIPTION_CHARS)
        listOf("Geheimwort", "Zauberformel", "ZzUniqueTypeQq", "zzUniqueIdentifierQq", "zzStringLiteralQq").forEach {
            assertFalse(it, everything.contains(it))
        }
        assertEquals(1, style.germanComments)
    }

    @Test
    fun theDescriptionIsNeverCutInsideALine() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, kotlin)
        val full = style.describe(CodingStyleFingerprint.MAX_DESCRIPTION_CHARS)
        val fullLines = full.lines()
        assertTrue(fullLines.size >= 6)
        var shortestNonEmpty = Int.MAX_VALUE
        for (budget in 0..full.length) {
            val text = style.describe(budget)
            assertTrue(text.length <= budget)
            if (text.isEmpty()) continue
            shortestNonEmpty = minOf(shortestNonEmpty, text.length)
            val lines = text.lines()
            assertTrue(lines.size >= 2)
            assertEquals(fullLines.take(lines.size), lines)
        }
        assertEquals(full, style.describe(full.length))
        assertEquals(fullLines.take(2).joinToString("\n").length, shortestNonEmpty)
        assertThrows(IllegalArgumentException::class.java) { style.describe(-1) }
        assertThrows(IllegalArgumentException::class.java) { style.describe(CodingStyleFingerprint.MAX_DESCRIPTION_CHARS + 1) }
    }

    // ── Lexer ────────────────────────────────────────────────────────────────────────────────────────────────

    private fun lex(language: CodingLanguage, text: String): CodingLexed {
        val lexed = CodingLexer.lex(text, CodingLanguageExperts.of(language).syntax)
        assertEquals(text.length, lexed.code.length)
        assertEquals(text.indices.filter { text[it] == '\n' }, lexed.code.indices.filter { lexed.code[it] == '\n' })
        return lexed
    }

    @Test
    fun theLexerBlanksCommentsAndStringContentsAndKeepsEveryLineBreak() {
        val k = lex(CodingLanguage.KOTLIN, "val a = \"x // not a comment\" // real\nval b = 1 /* c1 /* nested */ still */ + 2\n")
        assertEquals(listOf(" real", " c1 /* nested */ still "), k.comments)
        assertFalse(k.code.contains("real") || k.code.contains("not a comment") || k.code.contains("still"))
        assertTrue(k.code.contains("val a = \"") && k.code.contains("val b = 1") && k.code.trimEnd().endsWith("+ 2"))

        assertEquals(setOf(1, 2, 3), lex(CodingLanguage.KOTLIN, "/*\n a\n b\n*/\nval x = 1\n").continuationLines)
        assertEquals(listOf(" d"), lex(CodingLanguage.KOTLIN, "val r = \"\"\"a \\ b // c\"\"\" // d\n").comments)
        // Java has no nested block comments: the first closer ends the comment.
        assertTrue(lex(CodingLanguage.JAVA, "/* a /* b */ int x; */\n").code.contains("int x;"))

        val p = lex(CodingLanguage.PYTHON, "s = 'a # b'  # c\n")
        assertEquals(listOf(" c"), p.comments)
        assertFalse(p.code.contains("# b"))
        assertEquals(listOf(" end"), lex(CodingLanguage.PYTHON, "s = \"\"\"a \\\"\"\" still\"\"\"  # end\n").comments)

        assertEquals(listOf(" tail"), lex(CodingLanguage.SHELL, "echo \$# \"a # b\" # tail\nx=\${#arr[@]}\n").comments)
        assertEquals(listOf(" key"), lex(CodingLanguage.YAML, "url: http://x/#frag # key\n").comments)

        val h = lex(CodingLanguage.HTML, "<p>don't</p><!-- note --><b>\"x\"</b>")
        assertEquals(listOf(" note "), h.comments)
        assertTrue(h.code.contains("don't") && h.code.contains("\"x\""))

        val t = lex(CodingLanguage.JAVASCRIPT, "const t = `line1\nline2 // not comment\n`; // yes\n")
        assertEquals(listOf(" yes"), t.comments)
        assertEquals(setOf(1, 2), t.continuationLines)
    }

    @Test
    fun anUnterminatedStringCostsOnlyItsOwnLine() {
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "val s = \"abc\nfun realName() {}\nfun otherName() {}\n")
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 2), style.names[CodingNameKind.FUNCTION])
        // An apostrophe in a JavaScript regular expression does not swallow the next line either.
        val js = CodingStyleFingerprint.measure(CodingLanguage.JAVASCRIPT, "const re = /don't/\nfunction realName() {}\n")
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 1), js.names[CodingNameKind.FUNCTION])
    }

    @Test
    fun commentLanguageIsDecidedFromUnambiguousWordsOnly() {
        assertEquals(CodingCommentLanguage.GERMAN, CodingCommentWords.classify(" Das ist nur ein Test für die Prüfung"))
        assertEquals(CodingCommentLanguage.ENGLISH, CodingCommentWords.classify(" the value is not used when the list is empty"))
        assertEquals(CodingCommentLanguage.UNKNOWN, CodingCommentWords.classify(" TODO 123"))
        assertEquals(CodingCommentLanguage.UNKNOWN, CodingCommentWords.classify(" in an also was die war so"))
        assertEquals(CodingCommentLanguage.UNKNOWN, CodingCommentWords.classify(""))
        assertEquals(CodingCommentLanguage.GERMAN, CodingCommentWords.classify("ä".repeat(100_000)))
    }

    // ── Hostile and oversized input ──────────────────────────────────────────────────────────────────────────

    @Test
    fun emptyAndBinaryTextIsNotMeasured() {
        assertEquals(CodingStyleFingerprint(CodingLanguage.KOTLIN), CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, ""))
        val binary = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "fun a() {}\u0000\u0001\u0002")
        assertEquals(1, binary.files)
        assertEquals(1, binary.incompleteFiles)
        assertEquals(0, binary.lines)
        assertTrue(binary.names.isEmpty())
        assertEquals("", binary.describe())
    }

    @Test
    fun oversizedFilesAreMeasuredUpToTheLimitsAndCountedAsIncomplete() {
        val big = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "val a = 1\n".repeat(100_000))
        assertEquals(1, big.incompleteFiles)
        assertEquals(CodingStyleFingerprint.MAX_LINES, big.lines)
        // A cut file says nothing about its real end.
        assertEquals(0, big.filesWithFinalNewline + big.filesWithoutFinalNewline)

        val manyLines = CodingStyleFingerprint.measure(CodingLanguage.MARKDOWN, "a\n".repeat(30_000))
        assertEquals(CodingStyleFingerprint.MAX_LINES, manyLines.lines)
        assertEquals(1, manyLines.incompleteFiles)

        val oneLine = CodingStyleFingerprint.measure(CodingLanguage.JAVASCRIPT, "x".repeat(CodingStyleFingerprint.MAX_FILE_CHARS))
        assertEquals(1, oneLine.lines)
        assertEquals(0, oneLine.incompleteFiles)
        assertEquals(CodingStyleFingerprint.MAX_FILE_CHARS, oneLine.maxColumns)
        assertEquals(1, oneLine.columnHistogram[CodingStyleFingerprint.HISTOGRAM_COLUMNS])
        assertTrue(oneLine.names.isEmpty())

        val longDeclaration = "fun " + "a".repeat(CodingStyleFingerprint.MAX_ANALYSED_LINE_CHARS) + "() {}\n"
        assertTrue(CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, longDeclaration).names.isEmpty())
    }

    @Test
    fun unterminatedConstructsRunToTheEndWithoutCountingWhatTheyHide() {
        val comment = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "/* never closed\n" + "fun hidden_name() {}\n".repeat(100))
        assertTrue(comment.names.isEmpty())
        assertEquals(101, comment.lines)
        val raw = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "val s = \"\"\"abc\n" + "fun hidden_name() {}\n".repeat(5))
        assertEquals(null, raw.names[CodingNameKind.FUNCTION])
        val nested = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, "/*".repeat(50_000) + "\nfun hidden_name() {}\n")
        assertTrue(nested.names.isEmpty())
        // A string delimiter that never closes is given up at its first line end: one stray backtick or quote must
        // not hide the rest of a file.
        val template = CodingStyleFingerprint.measure(CodingLanguage.JAVASCRIPT, "const t = `open\n" + "function visible_name() {}\n".repeat(5))
        assertEquals(mapOf(CodingCase.SNAKE to 5), template.names[CodingNameKind.FUNCTION])
        val shell = "msg='oops\n" + "real_name() {\n  :\n}\n" + "x".repeat(CodingStyleFingerprint.MAX_STRING_CHARS + 10) + "\n"
        assertEquals(mapOf(CodingCase.SNAKE to 1), CodingStyleFingerprint.measure(CodingLanguage.SHELL, shell).names[CodingNameKind.FUNCTION])
    }

    @Test(timeout = 120_000)
    fun patternsStayFastOnTextBuiltAgainstThem() {
        val attacks = mapOf(
            CodingLanguage.KOTLIN to listOf("fun " + "a.".repeat(900), "fun <" + "T,".repeat(900), "val ".repeat(450), "fun a".repeat(350)),
            CodingLanguage.JAVA to listOf("public ".repeat(250) + "x", "static final " + "a<".repeat(800), "public static " + "a.".repeat(900)),
            CodingLanguage.JAVASCRIPT to listOf("const a = (" + "(".repeat(1900), "const a = " + "b ".repeat(900) + "=>", "function ".repeat(200)),
            CodingLanguage.TYPESCRIPT to listOf("type ".repeat(380), "const a = async " + "(".repeat(1900)),
            CodingLanguage.GDSCRIPT to listOf("@a(".repeat(600), "@a ".repeat(600) + "x", "static ".repeat(280)),
            CodingLanguage.PYTHON to listOf("a" + ":".repeat(1900), "async ".repeat(300) + "def"),
            CodingLanguage.SHELL to listOf("function " + "a-".repeat(900), "export ".repeat(280)),
            CodingLanguage.CSS to listOf(".a".repeat(900) + "{", "--a".repeat(600) + ":")
        )
        val limit = CodingStyleFingerprint.MAX_FILE_CHARS
        for ((language, lines) in attacks) {
            for (line in lines) {
                assertTrue(line.length <= CodingStyleFingerprint.MAX_ANALYSED_LINE_CHARS)
                val text = (line + "\n").repeat(limit / (line.length + 1))
                val style = CodingStyleFingerprint.measure(language, text)
                assertEquals(1, style.files)
                assertTrue(style.lines > 0)
            }
        }
    }

    @Test(timeout = 120_000)
    fun randomTextNeverBreaksMeasuringOrLexing() {
        val alphabet = "\"'`/*#\n\n\t {}()=<>-_.:;,\\\r\u00e4aBc1\$@!|[]"
        val words = listOf("fun ", "val ", "class ", "const ", "func ", "def ", "function ", "var ", "/*", "*/", "\"\"\"", "'''", "<!--", "-->", "//", "\n    ")
        val random = Random(20261218L)
        repeat(400) { round ->
            val text = buildString {
                repeat(random.nextInt(600)) {
                    if (random.nextInt(4) == 0) append(words[random.nextInt(words.size)]) else append(alphabet[random.nextInt(alphabet.length)])
                }
            }
            for (language in CodingLanguage.entries) {
                lex(language, text)
                val style = CodingStyleFingerprint.measure(language, text)
                val counts = listOf(style.files, style.lines, style.tabIndentedLines, style.spaceIndentedLines, style.mixedIndentedLines,
                    style.braceSameLine, style.braceNextLine, style.singleQuoted, style.doubleQuoted, style.semicolonLines,
                    style.noSemicolonLines, style.lfLines, style.crlfLines, style.trailingWhitespaceLines, style.germanComments,
                    style.englishComments, style.otherComments, style.incompleteFiles, style.maxColumns)
                assertTrue("round $round $language", counts.all { it >= 0 })
                assertEquals(style.lines, style.columnHistogram.sum())
                assertTrue(style.tabIndentedLines + style.spaceIndentedLines + style.mixedIndentedLines <= style.lines)
                assertTrue(style.describe().length <= CodingStyleFingerprint.DEFAULT_DESCRIPTION_CHARS)
                // Measuring is a pure function of the text.
                assertEquals(style, CodingStyleFingerprint.measure(language, text))
            }
        }
    }

    // ── Review findings of wave 2 ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun anIndentationStepNeedsAMajorityNotJustThePlurality() {
        fun votes(vararg pairs: Pair<Int, Int>) = List(CodingStyleFingerprint.MAX_INDENT_WIDTH + 1) { width ->
            pairs.firstOrNull { it.first == width }?.second ?: 0
        }
        fun style(vararg pairs: Pair<Int, Int>) = CodingStyleFingerprint(CodingLanguage.KOTLIN, files = 2, lines = 9000,
            spaceIndentedLines = 9000, indentWidthVotes = votes(*pairs))
        // The case the review measured: 4426 votes for one step against 4016 for another is no majority.
        assertNull(style(1 to 4426, 4 to 4016).indentWidth)
        assertNull(style(2 to 500, 4 to 500).indentWidth)
        val unclear = style(1 to 4426, 4 to 4016).describe()
        assertTrue(unclear, unclear.contains("- Indentation: spaces (step width not clear; copy the surrounding lines)."))
        assertFalse(unclear, unclear.contains("1 spaces"))
        // A clear majority is stated; one column is "1 space".
        assertEquals(4, style(4 to 900, 8 to 80, 2 to 20).indentWidth)
        assertEquals(1, style(1 to 70, 2 to 30).indentWidth)
        assertTrue(style(1 to 70, 2 to 30).describe().contains("- Indentation: 1 space, no tabs."))
        assertEquals(2, style(2 to 60, 4 to 40).indentWidth)
        assertNull(style(2 to 59, 4 to 41).indentWidth)
    }

    @Test
    fun composableFunctionsDoNotDecideHowTheOtherFunctionsAreNamed() {
        val compose = """
            |@Composable
            |fun Greeting(name: String) {
            |    Text(name)
            |}
            |
            |@Preview
            |@Composable
            |fun GreetingPreview() {
            |    Greeting("Probe")
            |}
            |
            |@Composable fun Header() {
            |    Text("Kopf")
            |}
            |
            |fun formatName(raw: String): String = raw.trim()
            |
            |fun loadUserName(id: Int): String = "x"
            |
            |private fun countWords(text: String) = text.split(" ").size
            |""".trimMargin()
        val style = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, compose)
        assertEquals(mapOf(CodingCase.LOWER_CAMEL to 3), style.names[CodingNameKind.FUNCTION])
        assertEquals(CodingCase.LOWER_CAMEL, style.dominantCase(CodingNameKind.FUNCTION))
        // Without the annotation the same names count as usual.
        val plain = CodingStyleFingerprint.measure(CodingLanguage.KOTLIN, compose.replace("@Composable", "@Suppress(\"x\")"))
        assertEquals(mapOf(CodingCase.UPPER_CAMEL to 3, CodingCase.LOWER_CAMEL to 3), plain.names[CodingNameKind.FUNCTION])
    }
}
