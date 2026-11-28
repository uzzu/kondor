package co.uzzu.kondor.markup

import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser

/** Converts Markdown to HTML. */
fun interface MarkdownRenderer {
    fun render(markdown: String): String
}

/**
 * Interim renderer based on JetBrains' markdown library.
 * Its HTML is not byte-identical to Goldmark's; that is tracked as an open question in docs/plan.md.
 */
class GfmMarkdownRenderer : MarkdownRenderer {
    private val flavour = GFMFlavourDescriptor()

    override fun render(markdown: String): String {
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(markdown)
        val html = HtmlGenerator(markdown, tree, flavour).generateHtml()
        return html.removePrefix("<body>").removeSuffix("</body>")
    }
}
