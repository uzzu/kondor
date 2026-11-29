package co.uzzu.kondor.markup

import co.uzzu.kondor.markup.kondormark.Goldmark

/** Converts Markdown to HTML. */
fun interface MarkdownRenderer {
    fun render(markdown: String): String
}

/**
 * Renders Markdown the way Hugo's default goldmark configuration does.
 * With [unsafe], raw HTML is written as is (Hugo's `markup.goldmark.renderer.unsafe`).
 */
class HugoMarkdownRenderer(unsafe: Boolean = false) : MarkdownRenderer {
    private val goldmark = Goldmark(unsafe)

    override fun render(markdown: String): String = goldmark.convert(markdown)
}
