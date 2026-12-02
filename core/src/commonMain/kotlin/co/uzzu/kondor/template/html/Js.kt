package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.SafeJs
import co.uzzu.kondor.template.SafeJsStr
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.template.Values

internal object Js {
    private const val JsWhitespace = "\u000c\n\r\t\u000b\u0020\u00a0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006" +
        "\u2007\u2008\u2009\u200a\u2028\u2029\u202f\u205f\u3000\ufeff"

    private val RegexpPrecederKeywords = setOf(
        "break", "case", "continue", "delete", "do", "else", "finally", "in", "instanceof", "return", "throw", "try",
        "typeof", "void",
    )

    private val JsTypes = setOf(
        "application/ecmascript", "application/javascript", "application/json", "application/ld+json",
        "application/x-ecmascript", "application/x-javascript", "module", "text/ecmascript", "text/javascript",
        "text/javascript1.0", "text/javascript1.1", "text/javascript1.2", "text/javascript1.3", "text/javascript1.4",
        "text/javascript1.5", "text/jscript", "text/livescript", "text/x-ecmascript", "text/x-javascript",
    )

    private val LowUnicode: Map<Char, String> = buildMap {
        for (i in 0 until LowUnicodeLimit) {
            put(i.toChar(), "\\u" + i.toString(HexRadix).padStart(4, '0'))
        }
        put('\t', "\\t")
        put('\n', "\\n")
        put('\u000c', "\\f")
        put('\r', "\\r")
    }

    private val JsStr = mapOf(
        '"' to "\\u0022",
        '`' to "\\u0060",
        '&' to "\\u0026",
        '\'' to "\\u0027",
        '+' to "\\u002b",
        '/' to "\\/",
        '<' to "\\u003c",
        '>' to "\\u003e",
        '\\' to "\\\\",
    )

    private val JsBqStr = JsStr + mapOf('$' to "\\u0024", '{' to "\\u007b", '}' to "\\u007d")

    private val JsStrNorm = JsStr - '\\'

    private val JsRegexp = mapOf(
        '"' to "\\u0022",
        '$' to "\\$",
        '&' to "\\u0026",
        '\'' to "\\u0027",
        '(' to "\\(",
        ')' to "\\)",
        '*' to "\\*",
        '+' to "\\u002b",
        '-' to "\\-",
        '.' to "\\.",
        '/' to "\\/",
        '<' to "\\u003c",
        '>' to "\\u003e",
        '?' to "\\?",
        '[' to "\\[",
        '\\' to "\\\\",
        ']' to "\\]",
        '^' to "\\^",
        '{' to "\\{",
        '|' to "\\|",
        '}' to "\\}",
    )

    private const val LowUnicodeLimit = 0x20
    private const val HexRadix = 16

    @Suppress("CyclomaticComplexMethod")
    fun nextJsCtx(input: String, preceding: JsCtx): JsCtx {
        val s = input.trimEnd { it in JsWhitespace }
        if (s.isEmpty()) {
            return preceding
        }
        val n = s.length
        return when (val c = s[n - 1]) {
            '+', '-' -> {
                var start = n - 1
                while (start > 0 && s[start - 1] == c) {
                    start--
                }
                if ((n - start) % 2 == 1) { JsCtx.Regexp } else JsCtx.DivOp
            }
            '.' -> {
                if (n != 1 && s[n - 2] in '0'..'9') { JsCtx.DivOp } else JsCtx.Regexp
            }
            ',', '<', '>', '=', '*', '%', '&', '|', '^', '?', '!', '~', '(', '[', ':', ';', '{', '}' -> {
                JsCtx.Regexp
            }
            else -> {
                var j = n
                while (j > 0 && isJsIdentPart(s[j - 1])) {
                    j--
                }
                if (s.substring(j) in RegexpPrecederKeywords) { JsCtx.Regexp } else JsCtx.DivOp
            }
        }
    }

    fun isJsIdentPart(r: Char): Boolean = r == '$' || r in '0'..'9' || r in 'A'..'Z' || r == '_' || r in 'a'..'z'

    fun isJsType(mimeType: String): Boolean = mimeType.substringBefore(';').lowercase().trim() in JsTypes

    @Suppress("ReturnCount")
    fun jsValEscaper(args: List<Any?>): String {
        val a: Any? = if (args.size == 1) {
            when (val x = args[0]) {
                is SafeJs -> {
                    return x.value
                }
                is SafeJsStr -> {
                    return "\"" + x.value + "\""
                }
                else -> {
                    x
                }
            }
        } else {
            co.uzzu.kondor.template.Fmt.sprint(args)
        }
        val b = Json.marshal(a)
        if (b.isEmpty()) {
            return " null "
        }
        val pad = isJsIdentPart(b.first()) || isJsIdentPart(b.last())
        val replaced = b.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return if (pad) { " $replaced " } else { replaced }
    }

    private fun replace(s: String, table: Map<Char, String>): String {
        val b = StringBuilder()
        var written = 0
        for (i in s.indices) {
            val r = s[i]
            val repl = when {
                r.code < LowUnicodeLimit -> {
                    LowUnicode[r]
                }
                table[r] != null -> {
                    table[r]
                }
                r == '\u2028' -> {
                    "\\u2028"
                }
                r == '\u2029' -> {
                    "\\u2029"
                }
                else -> {
                    null
                }
            } ?: continue
            b.append(s, written, i).append(repl)
            written = i + 1
        }
        if (written == 0) {
            return s
        }
        return b.append(s, written, s.length).toString()
    }

    fun jsStrEscaper(args: List<Any?>): String {
        val (s, t) = Content.stringify(args)
        return replace(s, if (t == ContentType.JsStr) { JsStrNorm } else { JsStr })
    }

    fun jsTmplLitEscaper(args: List<Any?>): String = replace(Content.stringify(args).first, JsBqStr)

    fun jsRegexpEscaper(args: List<Any?>): String {
        val s = replace(Content.stringify(args).first, JsRegexp)
        return s.ifEmpty { "(?:)" }
    }
}

/** JSON encoding compatible with Go's `encoding/json` for template values. */
object Json {
    private const val ControlLimit = 0x20
    private const val HexRadix = 16
    private const val MaxExactInteger = 1e21

    fun marshal(v: Any?): String = StringBuilder().also { write(it, v) }.toString()

    @Suppress("CyclomaticComplexMethod")
    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> {
                sb.append("null")
            }
            is String -> {
                string(sb, v)
            }
            is SafeContent -> {
                string(sb, v.value)
            }
            is Boolean -> {
                sb.append(v)
            }
            is Double -> {
                sb.append(number(v))
            }
            is Float -> {
                sb.append(number(v.toDouble()))
            }
            is Number -> {
                sb.append(v.toLong())
            }
            is Map<*, *> -> {
                sb.append('{')
                Values.sortKeys(v.keys.toList()).forEachIndexed { i, k ->
                    if (i > 0) {
                        sb.append(',')
                    }
                    string(sb, Values.print(k))
                    sb.append(':')
                    write(sb, v[k])
                }
                sb.append('}')
            }
            is Collection<*> -> {
                sb.append('[')
                v.forEachIndexed { i, e ->
                    if (i > 0) {
                        sb.append(',')
                    }
                    write(sb, e)
                }
                sb.append(']')
            }
            is TemplateObject -> {
                string(sb, v.toString())
            }
            else -> {
                string(sb, v.toString())
            }
        }
    }

    private fun number(d: Double): String {
        if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < MaxExactInteger) {
            return d.toLong().toString()
        }
        return Values.formatFloat(d)
    }

    @Suppress("CyclomaticComplexMethod", "MagicNumber")
    fun string(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> {
                    sb.append("\\\"")
                }
                c == '\\' -> {
                    sb.append("\\\\")
                }
                c == '\n' -> {
                    sb.append("\\n")
                }
                c == '\r' -> {
                    sb.append("\\r")
                }
                c == '\t' -> {
                    sb.append("\\t")
                }
                c == '<' || c == '>' || c == '&' || c.code < ControlLimit || c == '\u2028' || c == '\u2029' ->{
                    sb.append("\\u").append(c.code.toString(HexRadix).padStart(4, '0'))
                }
                else -> {
                    sb.append(c)
                }
            }
        }
        sb.append('"')
    }
}
