package at.heinz.deviceai.documents.studio

import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** What the studio tests share: the real asset files, an XML parser for the print page and a reader for CSS strings. */
internal object StudioTestSupport {
    /** The app's asset directory, whether the test runs from the module or from the repository root. */
    val assets: File = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }.absoluteFile

    val studioAssets: File = File(assets, StudioTemplate.ASSET_DIRECTORY)

    fun asset(path: String): String = File(assets, path).readText(Charsets.UTF_8)

    /** The sheets that ship with the app – the tests render with them, not with stand-ins. */
    fun styles(template: StudioTemplate): StudioStyles = StudioStyles.load(template, ::asset)

    fun page(document: StudioDocument, baseHref: String? = null): StudioRender.Page {
        val render = StudioHtmlRenderer.render(document, styles(document.template), baseHref)
        check(render is StudioRender.Page) { "refused: " + (render as StudioRender.Refused).problems.joinToString() }
        return render
    }

    /** Parses [xml] strictly; a page that is not well-formed fails the test here. */
    fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isExpandEntityReferences = false
        val builder = factory.newDocumentBuilder()
        builder.setErrorHandler(null)
        return builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    /** Every element below [node], in document order. */
    fun elements(node: Node): List<Element> {
        val out = ArrayList<Element>()
        fun walk(current: Node) {
            val children = current.childNodes
            for (index in 0 until children.length) {
                val child = children.item(index)
                if (child is Element) { out += child; walk(child) }
            }
        }
        walk(node)
        return out
    }

    fun Element.classes(): Set<String> = getAttribute("class").split(' ').filter { it.isNotEmpty() }.toSet()

    fun byClass(document: Document, name: String): List<Element> = elements(document).filter { name in it.classes() }

    fun byTag(document: Document, name: String): List<Element> = elements(document).filter { it.tagName == name }

    /**
     * Reads the content of a CSS string the way a CSS parser does: a backslash, one to six hexadecimal digits and
     * one optional blank stand for one character.
     */
    fun cssUnescape(text: String): String {
        val out = StringBuilder()
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char != '\\') { out.append(char); index++; continue }
            var end = index + 1
            while (end < text.length && end - index <= 6 && text[end].isHex()) end++
            check(end > index + 1) { "backslash without a hexadecimal number at $index" }
            out.appendCodePoint(text.substring(index + 1, end).toInt(16))
            index = if (end < text.length && text[end] == ' ') end + 1 else end
        }
        return out.toString()
    }

    private fun Char.isHex(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** Strings a hostile document, mail or web page might carry to break out of where its text is printed. */
    val HOSTILE: List<String> = listOf(
        "<script>alert(1)</script>",
        "\"><img src=x onerror=alert(1)>",
        "' onload='alert(1)",
        "</style><script>alert(2)</script>",
        "</title></head><body onload=alert(3)>",
        "]]><!-- --><svg onload=alert(4)>",
        "&lt;b&gt; &amp;amp; &#x3C;script&#x3E;",
        "\\\"; } body { display: none } @import url(https://example.org/x.css); \"",
        "javascript:alert(5)",
        "a\u0000b\u0007c\u001Bd\u007Fe\u0085f",
        "kehrt\u202Eum \u2066isoliert\u2069 \uFEFFmarke \u00ADweich \u200Bnull",
        "\uD800 einzeln \uDC00 und ganz \uD83D\uDE00",
        "\uFFFE \uFFFF \uFDD0",
        "Zeile eins\r\nZeile zwei\rZeile drei\n\n\n\n\nZeile vier\tTab"
    )
}
