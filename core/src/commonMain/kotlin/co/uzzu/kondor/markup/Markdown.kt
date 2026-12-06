package co.uzzu.kondor.markup

import co.uzzu.kondor.highlight.Highlighter
import co.uzzu.kondor.markup.kondormark.CodeBlockRenderer
import co.uzzu.kondor.markup.kondormark.Goldmark
import co.uzzu.kondor.markup.kondormark.PlainCodeBlockRenderer
import co.uzzu.kondor.markup.kondormark.RenderHooks

/** Converts Markdown to HTML, rendering links and images with [hooks] where it has them. */
fun interface MarkdownRenderer {
    fun render(markdown: String, hooks: RenderHooks): String
}

/**
 * Renders Markdown the way Hugo's default goldmark configuration does.
 * With [unsafe], raw HTML is written as is (Hugo's `markup.goldmark.renderer.unsafe`).
 */
class HugoMarkdownRenderer(unsafe: Boolean = false) : MarkdownRenderer {
    private val goldmark = Goldmark(unsafe, HighlightingCodeBlockRenderer)

    override fun render(markdown: String, hooks: RenderHooks): String = goldmark.convert(markdown, hooks)
}

/** Hugo's default code block output: highlighted when a lexer for the language has been ported. */
private val HighlightingCodeBlockRenderer = CodeBlockRenderer { code, lang, attributes ->
    Highlighter.highlight(code, lang) ?: PlainCodeBlockRenderer.render(code, lang, attributes)
}
