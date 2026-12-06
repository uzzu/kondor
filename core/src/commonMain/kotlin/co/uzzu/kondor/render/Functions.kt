package co.uzzu.kondor.render

import co.uzzu.kondor.template.Builtins
import co.uzzu.kondor.template.Fmt
import co.uzzu.kondor.template.RangeSource
import co.uzzu.kondor.template.SafeCss
import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.SafeHtml
import co.uzzu.kondor.template.SafeHtmlAttr
import co.uzzu.kondor.template.SafeJs
import co.uzzu.kondor.template.SafeUrl
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.template.Values
import co.uzzu.kondor.template.html.HtmlEntities
import co.uzzu.kondor.time.DatePattern
import co.uzzu.kondor.time.GoTime
import co.uzzu.kondor.url.GoUrl
import co.uzzu.kondor.url.GoUrlException
import co.uzzu.kondor.url.Urls

/** The template functions available to layouts, following the reference implementation's behavior. */
@Suppress("TooManyFunctions")
class Functions(private val rs: RenderSite) {
    private val reflectNamespace = SimpleObject(
        "reflect.Namespace",
        mapOf(
            "IsMap" to fn { args -> args[0] is Map<*, *> },
            "IsSlice" to fn { args -> args[0] is List<*> },
        ),
    )

    private val urlsNamespace = SimpleObject(
        "urls.Namespace",
        mapOf(
            "Parse" to fn { args -> UrlObject.parse(str(args[0])) },
            "AbsURL" to fn { args -> absUrl(str(args[0])) },
            "RelURL" to fn { args -> relUrl(str(args[0])) },
        ),
    )

    private val transformNamespace = SimpleObject(
        "transform.Namespace",
        mapOf(
            "XMLEscape" to fn { args -> xmlEscape(str(args[0])) },
            "HTMLEscape" to fn { args -> htmlEscape(str(args[0])) },
            "HTMLUnescape" to fn { args -> HtmlEntities.unescape(str(args[0])) },
            "Plainify" to fn { args -> plainify(args[0]) },
        ),
    )

    private val stringsNamespace = SimpleObject(
        "strings.Namespace",
        mapOf(
            "TrimSpace" to fn { args -> str(args[0]).trim() },
            "Contains" to fn { args -> str(args[0]).contains(str(args[1])) },
            "HasPrefix" to fn { args -> str(args[0]).startsWith(str(args[1])) },
            "HasSuffix" to fn { args -> str(args[0]).endsWith(str(args[1])) },
            "ToLower" to fn { args -> str(args[0]).lowercase() },
            "ToUpper" to fn { args -> str(args[0]).uppercase() },
        ),
    )

    @Suppress("LongMethod")
    fun all(): Map<String, TemplateFunction> = mapOf(
        "partial" to fn { args -> rs.templates.partial(args[0].toString(), args.getOrNull(1)) },
        "partialCached" to fn { args -> rs.templates.partial(args[0].toString(), args.getOrNull(1)) },
        "return" to fn { args -> throw ReturnSignal(args.firstOrNull()) },
        "site" to fn { rs.siteObject },
        "now" to fn { rs.now },
        "where" to fn { args -> where(args) },
        "first" to fn { args -> first(args[0], args[1]) },
        "last" to fn { args -> last(args[0], args[1]) },
        "after" to fn { args -> after(args[0], args[1]) },
        "index" to fn { args -> index(args) },
        "slice" to fn { args -> args.toList() },
        "append" to fn { args -> append(args) },
        "dict" to fn { args -> dict(args) },
        "default" to fn { args -> if (isSet(args.getOrNull(1))) { args[1] } else { args[0] } },
        "isset" to fn { args -> isSetKey(args[0], args[1]) },
        "in" to fn { args -> contains(args[0], args[1]) },
        "delimit" to fn { args -> delimit(args) },
        "len" to fn { args -> Builtins.length(args[0]) },
        "eq" to fn { args -> args.drop(1).any { Comparison.eq(args[0], it) } },
        "ne" to fn { args -> !Comparison.eq(args[0], args[1]) },
        "lt" to fn { args -> Comparison.compare(args[0], args[1]) < 0 },
        "le" to fn { args -> Comparison.compare(args[0], args[1]) <= 0 },
        "gt" to fn { args -> Comparison.compare(args[0], args[1]) > 0 },
        "ge" to fn { args -> Comparison.compare(args[0], args[1]) >= 0 },
        "cond" to fn { args -> if (Values.isTrue(args[0])) { args[1] } else { args[2] } },
        "printf" to fn { args -> Fmt.sprintf(str(args[0]), args.drop(1)) },
        "print" to fn { args -> Fmt.sprint(args) },
        "println" to fn { args -> Fmt.sprintln(args) },
        "errorf" to fn { args -> throw TemplateException(Fmt.sprintf(str(args[0]), args.drop(1))) },
        "warnf" to fn { "" },
        "safeHtml" to fn { args -> SafeHtml(str(args[0])) },
        "safeHtmlAttr" to fn { args -> SafeHtmlAttr(str(args[0])) },
        "safeUrl" to fn { args -> SafeUrl(str(args[0])) },
        "safeJs" to fn { args -> SafeJs(str(args[0])) },
        "safeCss" to fn { args -> SafeCss(str(args[0])) },
        "absUrl" to fn { args -> absUrl(str(args[0])) },
        "relUrl" to fn { args -> relUrl(str(args[0])) },
        "urlize" to fn { args -> Urls.urlize(str(args[0])) },
        "plainify" to fn { args -> plainify(args[0]) },
        "markdownify" to fn { args -> SafeHtml(rs.markdownify(str(args[0]))) },
        "htmlUnescape" to fn { args -> HtmlEntities.unescape(str(args[0])) },
        "htmlEscape" to fn { args -> htmlEscape(str(args[0])) },
        "xmlEscape" to fn { args -> xmlEscape(str(args[0])) },
        "parseUrl" to fn { args -> UrlObject.parse(str(args[0])) },
        "trim" to fn { args -> str(args[0]).trim { it in str(args[1]) } },
        "replace" to fn { args -> replace(args) },
        "lower" to fn { args -> str(args[0]).lowercase() },
        "upper" to fn { args -> str(args[0]).uppercase() },
        "title" to fn { args -> Text.title(str(args[0])) },
        "humanize" to fn { args -> str(args[0]).replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() } },
        "jsonify" to fn { args -> SafeHtml(co.uzzu.kondor.template.html.Json.marshal(args.last())) },
        "add" to fn { args -> Arith.apply('+', args[0], args[1]) },
        "sub" to fn { args -> Arith.apply('-', args[0], args[1]) },
        "mul" to fn { args -> Arith.apply('*', args[0], args[1]) },
        "div" to fn { args -> Arith.apply('/', args[0], args[1]) },
        "reflect" to fn { reflectNamespace },
        "urls" to fn { urlsNamespace },
        "transform" to fn { transformNamespace },
        "strings" to fn { stringsNamespace },
        "formatPattern" to fn { args -> DatePattern.format(args[1] as GoTime, str(args[0])) },
        "dateFormat" to fn { args -> (args[1] as GoTime).format(str(args[0])) },
    )

    private fun fn(f: (List<Any?>) -> Any?) = TemplateFunction { f(it) }

    /** Strips HTML tags. The result is HTML only when the input is. */
    private fun plainify(value: Any?): Any {
        val text = Text.stripHtml(str(value))
        return if (value is SafeHtml) { SafeHtml(text) } else { text }
    }

    private fun absUrl(s: String): String {
        if (hasScheme(s)) {
            return s
        }
        val base = rs.config.baseUrl
        if (s.startsWith("/")) {
            val origin = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/]*").find(base)?.value.orEmpty()
            return origin + s
        }
        return base.trimEnd('/') + "/" + s
    }

    private fun relUrl(s: String): String {
        if (hasScheme(s)) {
            return s
        }
        return if (s.startsWith("/")) { s } else { "${rs.paths.basePath}/$s" }
    }

    private fun hasScheme(s: String) = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(s)

    companion object {
        private const val WhereArgsWithoutOperator = 3
        private const val ReplaceLimitArg = 3

        fun str(v: Any?): String = when (v) {
            null -> {
                ""
            }
            is String -> {
                v
            }
            is SafeContent -> {
                v.value
            }
            else -> {
                Values.print(v)
            }
        }

        private fun items(v: Any?): List<Any?> = when (v) {
            null -> {
                emptyList()
            }
            is List<*> -> {
                v
            }
            is Collection<*> -> {
                v.toList()
            }
            is Map<*, *> -> {
                Values.sortKeys(v.keys.toList()).map { v[it] }
            }
            is RangeSource -> {
                items(v.rangeItems())
            }
            else -> {
                throw TemplateException("can't iterate over ${Fmt.goTypeName(v)}")
            }
        }

        private fun count(n: Any?): Int = when (n) {
            is Number -> {
                n.toInt()
            }
            is String -> {
                n.toInt()
            }
            else -> {
                throw TemplateException("can't convert ${Fmt.goTypeName(n)} to int")
            }
        }

        private fun first(n: Any?, seq: Any?): Any? {
            val list = items(seq)
            val k = count(n).coerceAtMost(list.size)
            return sameKind(seq, list.subList(0, k))
        }

        private fun last(n: Any?, seq: Any?): Any? {
            val list = items(seq)
            val k = count(n).coerceAtMost(list.size)
            return sameKind(seq, list.subList(list.size - k, list.size))
        }

        private fun after(n: Any?, seq: Any?): Any? {
            val list = items(seq)
            val k = count(n).coerceAtMost(list.size)
            return sameKind(seq, list.subList(k, list.size))
        }

        @Suppress("UNCHECKED_CAST")
        private fun sameKind(original: Any?, list: List<Any?>): Any? =
            if (original is PageList) { PageList(list as List<PageObject>) } else { list }

        private fun index(args: List<Any?>): Any? {
            var item = args.firstOrNull()
            for (key in args.drop(1)) {
                item = when {
                    item == null -> {
                        return null
                    }
                    key is List<*> -> {
                        key.fold<Any?, Any?>(item) { acc, k -> Builtins.indexOne(acc, k) }
                    }
                    item is Map<*, *> -> {
                        item[key]
                    }
                    else -> {
                        Builtins.indexOne(item, key)
                    }
                }
            }
            return item
        }

        private fun append(args: List<Any?>): Any? {
            val to = args.last()
            val elems = args.dropLast(1)
            return items(to) + elems
        }

        private fun dict(args: List<Any?>): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            for (i in args.indices step 2) {
                m[str(args[i])] = args.getOrNull(i + 1)
            }
            return m
        }

        /** Like the reference `default`: false counts as set, empty strings, lists, maps and zeros do not. */
        fun isSet(v: Any?): Boolean = when (v) {
            null -> {
                false
            }
            is Boolean -> {
                true
            }
            is String -> {
                v.isNotEmpty()
            }
            is SafeContent -> {
                v.value.isNotEmpty()
            }
            is Collection<*> -> {
                v.isNotEmpty()
            }
            is Map<*, *> -> {
                v.isNotEmpty()
            }
            is Number -> {
                v.toDouble() != 0.0
            }
            is GoTime -> {
                !v.isZero
            }
            else -> {
                true
            }
        }

        private fun isSetKey(c: Any?, key: Any?): Boolean = when (c) {
            is Map<*, *> -> {
                c.containsKey(str(key)) || c.containsKey(key)
            }
            is List<*> -> {
                key is Number && key.toInt() in c.indices
            }
            else -> {
                false
            }
        }

        private fun contains(c: Any?, v: Any?): Boolean = when (c) {
            is String -> {
                c.contains(str(v))
            }
            is SafeContent -> {
                c.value.contains(str(v))
            }
            null -> {
                false
            }
            else -> {
                items(c).any { Comparison.eq(it, v) }
            }
        }

        private fun delimit(args: List<Any?>): SafeHtml {
            val list = items(args[0]).map { str(it) }
            val sep = str(args[1])
            if (args.size > 2 && list.size >= 2) {
                return SafeHtml(list.dropLast(1).joinToString(sep) + str(args[2]) + list.last())
            }
            return SafeHtml(list.joinToString(sep))
        }

        private fun replace(args: List<Any?>): String {
            val s = str(args[0])
            val old = str(args[1])
            val new = str(args[2])
            val limit = args.getOrNull(ReplaceLimitArg)?.let { count(it) } ?: -1
            if (limit < 0) {
                return s.replace(old, new)
            }
            var result = s
            var from = 0
            repeat(limit) {
                val i = result.indexOf(old, from)
                if (i < 0) {
                    return@repeat
                }
                result = result.substring(0, i) + new + result.substring(i + old.length)
                from = i + new.length
            }
            return result
        }

        fun htmlEscape(s: String): String =
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;").replace("\"", "&#34;")

        fun xmlEscape(s: String): String {
            val sb = StringBuilder()
            for (c in s) {
                when (c) {
                    '"' -> {
                        sb.append("&#34;")
                    }
                    '\'' -> {
                        sb.append("&#39;")
                    }
                    '&' -> {
                        sb.append("&amp;")
                    }
                    '<' -> {
                        sb.append("&lt;")
                    }
                    '>' -> {
                        sb.append("&gt;")
                    }
                    '\t' -> {
                        sb.append("&#x9;")
                    }
                    '\n' -> {
                        sb.append("&#xA;")
                    }
                    '\r' -> {
                        sb.append("&#xD;")
                    }
                    else -> {
                        sb.append(c)
                    }
                }
            }
            return sb.toString()
        }

        /** `where`: filters a collection by a key path, an optional operator and a value. */
        private fun where(args: List<Any?>): Any? {
            val seq = args[0]
            val path = str(args[1]).removePrefix(".").split('.')
            // where COLLECTION KEY [OPERATOR] MATCH
            val withOperator = args.size > WhereArgsWithoutOperator
            val op = if (withOperator) { str(args[2]) } else { "" }
            val match = args.last()
            val kept = items(seq).filter { elem -> Comparison.matches(resolve(elem, path), op, match) }
            return sameKind(seq, kept)
        }

        private fun resolve(elem: Any?, path: List<String>): Any? {
            var v = elem
            for (key in path) {
                v = when (v) {
                    null -> {
                        return null
                    }
                    is TemplateObject -> {
                        v.member(key)?.call(emptyList())
                    }
                    is Map<*, *> -> {
                        v[key] ?: (v as? co.uzzu.kondor.template.Params)?.get(key)
                    }
                    else -> {
                        null
                    }
                }
            }
            return v
        }

    }
}

/** A parsed URL, as returned by `urls.Parse`: Go's url.URL. */
class UrlObject(val url: GoUrl) : TemplateObject {
    override val typeName: String get() = "*url.URL"

    @Suppress("CyclomaticComplexMethod")
    override fun member(name: String): TemplateFunction? {
        val value: () -> Any? = when (name) {
            "Scheme" -> { { url.scheme } }
            "Opaque" -> { { url.opaque } }
            "Host" -> { { url.host } }
            "Path" -> { { url.path } }
            "RawPath" -> { { url.rawPath } }
            "RawQuery" -> { { url.rawQuery } }
            "ForceQuery" -> { { url.forceQuery } }
            "Fragment" -> { { url.fragment } }
            "RawFragment" -> { { url.rawFragment } }
            "String" -> { { url.toString() } }
            "EscapedPath" -> { { url.escapedPath() } }
            "EscapedFragment" -> { { url.escapedFragment() } }
            "IsAbs" -> { { url.isAbs } }
            "Hostname" -> { { url.hostname } }
            "Port" -> { { url.port } }
            else -> { return null }
        }
        return TemplateFunction { value() }
    }

    override fun toString(): String = url.toString()

    companion object {
        /** Go's url.Parse; a URL it rejects stops the template, as in the reference. */
        fun parse(s: String): UrlObject = try {
            UrlObject(GoUrl.parse(s))
        } catch (e: GoUrlException) {
            throw TemplateException(e.message.orEmpty(), e)
        }
    }
}
