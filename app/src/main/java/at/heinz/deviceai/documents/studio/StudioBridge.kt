package at.heinz.deviceai.documents.studio

import at.heinz.deviceai.cognitive.OwnerDeliverable
import at.heinz.deviceai.devicetools.DeviceDocumentMarkup
import java.time.LocalDate

/**
 * What the app already produces, as studio documents – so that the existing ways to a file („Speichere das als
 * PDF“ on an [OwnerDeliverable], the tool „Dokument erstellen“ with its small markup) can be printed with a
 * template without being rewritten. Nothing is added to the content: title, date, text, how it came about and the
 * sources are exactly those of the source.
 */
internal object StudioBridge {
    /**
     * The deliverable as a document of [template]. Its text is read with the same small markup as „Dokument
     * erstellen“ (a line with `# ` is a heading, with `- ` a list item), its note becomes the line under the title
     * and its sources the list of sources with outlet, headline and link.
     */
    fun of(deliverable: OwnerDeliverable, template: StudioTemplate = StudioTemplate.REPORT): StudioDocument {
        val blocks = ArrayList<StudioBlock>()
        val note = deliverable.note?.let { StudioMarkup.clean(it) }.orEmpty()
        // A long note does not fit the subtitle line; it is printed as the first paragraph instead, in italics.
        if (note.length > StudioRules.MAX_LINE) chunks(note).forEach {
            blocks += StudioBlock.Paragraph(StudioText(listOf(StudioText.Run(it, StudioText.Emphasis.ITALIC))))
        }
        blocks += body(deliverable.paragraphs.joinToString("\n\n"), deliverable.title)
        val sources = deliverable.sources.distinctBy { it.link }
        if (sources.isNotEmpty()) blocks += StudioBlock.Sources(sources.map { StudioBlock.Sources.Entry(it.outlet, it.title, it.link) })
        return StudioDocument(template, deliverable.title, deliverable.date, blocks,
            subtitle = note.takeIf { it.isNotEmpty() && it.length <= StudioRules.MAX_LINE })
    }

    /**
     * Title and content as „Dokument erstellen“ receives them, as a document of [template]; null when the title or
     * the content is empty (the tool then writes no file, as before).
     */
    fun ofMarkup(title: String, date: LocalDate, content: String, template: StudioTemplate = StudioTemplate.REPORT): StudioDocument? {
        val shown = StudioMarkup.clean(title)
        val blocks = body(content, shown)
        if (shown.isEmpty() || blocks.isEmpty()) return null
        return StudioDocument(template, shown, date, blocks)
    }

    /** The markup's blocks; neighbouring list items become one list, a first heading that repeats [title] is dropped. */
    private fun body(content: String, title: String): List<StudioBlock> {
        var parsed = DeviceDocumentMarkup.parse(content)
        if ((parsed.firstOrNull() as? DeviceDocumentMarkup.Block.Heading)?.text?.equals(StudioMarkup.clean(title), ignoreCase = true) == true)
            parsed = parsed.drop(1)
        val blocks = ArrayList<StudioBlock>()
        var index = 0
        while (index < parsed.size) {
            when (val block = parsed[index]) {
                is DeviceDocumentMarkup.Block.Heading -> {
                    // A „heading“ longer than a heading line is running text; it is printed in full, in bold.
                    if (block.text.length <= StudioRules.MAX_LINE) blocks += StudioBlock.Heading(block.text)
                    else chunks(block.text).forEach {
                        blocks += StudioBlock.Paragraph(StudioText(listOf(StudioText.Run(it, StudioText.Emphasis.STRONG))))
                    }
                    index++
                }
                is DeviceDocumentMarkup.Block.Paragraph -> { chunks(block.text).forEach { blocks += StudioBlock.Paragraph(it) }; index++ }
                is DeviceDocumentMarkup.Block.Item -> {
                    var end = index
                    while (end < parsed.size && (parsed[end] as? DeviceDocumentMarkup.Block.Item)?.numbered == block.numbered &&
                        end - index < StudioRules.MAX_LIST_ITEMS) end++
                    val items = parsed.subList(index, end).flatMap { chunks(it.text) }.map { StudioText.of(it) }
                    // A numbered item carries its number in its text and is printed as written.
                    blocks += StudioBlock.Bullets(items, if (block.numbered) StudioBlock.Bullets.Marker.NONE else StudioBlock.Bullets.Marker.BULLET)
                    index = end
                }
            }
        }
        return blocks
    }

    /**
     * [text] in pieces no longer than a paragraph may be, cut after the end of a sentence where there is one and
     * between words otherwise. Every character stays; only an over-long paragraph is continued in the next one.
     */
    internal fun chunks(text: String, limit: Int = StudioRules.MAX_TEXT): List<String> {
        require(limit >= 2)
        val parts = ArrayList<String>()
        var rest = text.trim()
        while (rest.length > limit) {
            val window = rest.substring(0, limit)
            val sentence = SENTENCE_END.findAll(window).lastOrNull()?.range?.last
            val blank = window.lastIndexOf(' ')
            var cut = when {
                sentence != null && sentence >= limit / 2 -> sentence + 1
                blank >= limit / 2 -> blank
                else -> limit
            }
            // Never between the two halves of one character.
            if (cut < rest.length && Character.isLowSurrogate(rest[cut]) && Character.isHighSurrogate(rest[cut - 1])) cut--
            parts += rest.substring(0, cut).trimEnd()
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotEmpty()) parts += rest
        return parts
    }

    private val SENTENCE_END = Regex("[.!?…][\"“”’')\\]]? ")
}
