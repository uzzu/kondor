package co.uzzu.kondor.render

import co.uzzu.kondor.template.html.HtmlTemplateFunctions

/** Text helpers that match the reference implementation. */
object Text {
    private const val NewLinePlaceholder = "___kondornl_"

    private val SmallWords = setOf(
        "a", "an", "and", "as", "at", "but", "by", "for", "if", "in", "nor", "of", "on", "or", "so", "the", "to",
        "up", "yet", "vs", "via", "en", "per",
    )

    /** Strips HTML tags, turning paragraph ends and line breaks into newlines and collapsing white space. */
    fun stripHTML(input: String): String {
        if (input.none { it == '<' || it == '>' }) {
            return input
        }
        val pre = input.replace("\n", " ").replace("</p>", NewLinePlaceholder).replace("<br>", NewLinePlaceholder)
            .replace("<br />", NewLinePlaceholder)
        var s = HtmlTemplateFunctions.stripTags(pre)
        if (pre != input) {
            s = s.replace(NewLinePlaceholder, "\n")
        }
        val b = StringBuilder()
        var wasSpace = false
        for (c in s) {
            val isSpace = c.isWhitespace()
            if (!(isSpace && wasSpace)) {
                b.append(c)
            }
            wasSpace = isSpace
        }
        return if (b.isNotEmpty()) { b.toString() } else { s }
    }

    /** Title-cases [s] in AP style: small words stay lower case unless first or last. */
    fun title(s: String): String {
        val words = s.split(' ')
        return words.mapIndexed { i, w ->
            val lower = w.lowercase()
            val inner = i != 0 && i != words.lastIndex
            if (inner && lower in SmallWords) {
                lower
            } else {
                w.split('-').joinToString("-") { part -> part.replaceFirstChar { it.uppercase() } }
            }
        }.joinToString(" ")
    }

    /** English plural of a single word, enough for section names. */
    fun pluralize(word: String): String = when {
        word.isEmpty() || word.endsWith("s") -> {
            word
        }
        word.endsWith("y") && word.length > 1 && word[word.length - 2] !in "aeiou" -> {
            word.dropLast(1) + "ies"
        }
        word.endsWith("ch") || word.endsWith("sh") || word.endsWith("x") || word.endsWith("z") -> {
            word + "es"
        }
        else -> {
            word + "s"
        }
    }
}
