package co.uzzu.kondor.compat

import co.uzzu.kondor.content.FrontMatter
import co.uzzu.kondor.render.KotlinContent
import co.uzzu.kondor.render.ShortcodeCall
import co.uzzu.kondor.template.TemplateException

/**
 * Writes content in the Kotlin-style syntax with the reference generator's shortcode calls:
 * `${ gist("a", "b") }` becomes `{{< gist "a" "b" >}}`, and a call with a body gets a closing tag.
 *
 * Text that the reference would read as a shortcode call, such as `{{< x >}}` in prose or code, is escaped as
 * `{{</* x */>}}`, which it prints as written, as kondor does.
 */
class GoContent(private val file: String) {
    /** Writes the content file whose text is [text]. */
    fun write(text: String): String {
        val normalized = text.removePrefix("﻿").replace("\r\n", "\n")
        val content = FrontMatter.split(normalized)
        val head = normalized.removeSuffix(content.body)
        val reader = KotlinContent(file, content.body, content.bodyLine) { }
        return head + body(reader, content.body, 0)
    }

    private fun body(reader: KotlinContent, text: String, offset: Int): String {
        val extracted = reader.extract(text, offset)
        var out = escape(extracted.text)
        for ((token, call) in extracted.calls) {
            out = out.replace(token, call(reader, call))
        }
        return out
    }

    private fun call(reader: KotlinContent, call: ShortcodeCall): String = buildString {
        append("{{< ").append(call.name)
        call.positional.forEach { append(' ').append(argument(it)) }
        call.named.forEach { (key, value) -> append(' ').append(key).append('=').append(argument(value)) }
        append(" >}}")
        call.inner?.let { inner ->
            append(body(reader, inner, call.innerOffset))
            append("{{< /").append(call.name).append(" >}}")
        }
    }

    private fun argument(value: Any?): String = when (value) {
        is String -> {
            "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
        is Boolean, is Long, is Int, is Double -> {
            value.toString()
        }
        else -> {
            throw TemplateException("$file: the argument $value has no Go equivalent")
        }
    }

    private fun escape(text: String): String {
        val escaped = Call.replace(text) { m ->
            val (open, inner, close) = m.destructured
            "{{$open/*$inner*/$close}}"
        }
        val left = Open.find(escaped.replace(Escaped, ""))
        if (left != null) {
            throw TemplateException("$file: '${left.value}' would be read as a shortcode call by the reference")
        }
        return escaped
    }

    private companion object {
        val Call = Regex("""\{\{([<%])(?!/\*)([\s\S]*?)([>%])}}""")
        val Escaped = Regex("""\{\{[<%]/\*[\s\S]*?\*/[>%]}}""")
        val Open = Regex("""\{\{[<%]""")
    }
}
