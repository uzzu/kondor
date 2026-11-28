package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.Fmt
import co.uzzu.kondor.template.SafeCSS
import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.SafeHTML
import co.uzzu.kondor.template.SafeHTMLAttr
import co.uzzu.kondor.template.SafeJS
import co.uzzu.kondor.template.SafeJSStr
import co.uzzu.kondor.template.SafeSrcset
import co.uzzu.kondor.template.SafeURL

internal enum class ContentType { Plain, CSS, HTML, HTMLAttr, JS, JSStr, URL, Srcset, Unsafe }

internal object Content {
    /** Converts escaper arguments to a string and its content type, like Go's `stringify`. */
    @Suppress("ReturnCount")
    fun stringify(args: List<Any?>): Pair<String, ContentType> {
        if (args.size == 1) {
            when (val a = args[0]) {
                is String -> {
                    return a to ContentType.Plain
                }
                is SafeContent -> {
                    return a.value to typeOf(a)
                }
            }
        }
        return Fmt.sprint(args.filterNotNull()) to ContentType.Plain
    }

    private fun typeOf(a: SafeContent): ContentType = when (a) {
        is SafeCSS -> {
            ContentType.CSS
        }
        is SafeHTML -> {
            ContentType.HTML
        }
        is SafeHTMLAttr -> {
            ContentType.HTMLAttr
        }
        is SafeJS -> {
            ContentType.JS
        }
        is SafeJSStr -> {
            ContentType.JSStr
        }
        is SafeURL -> {
            ContentType.URL
        }
        is SafeSrcset -> {
            ContentType.Srcset
        }
    }
}

private val AttrTypes: Map<String, ContentType> = buildMap {
    val plain = "accept alt autocomplete autofocus autoplay border checked class cols colspan contenteditable " +
        "contextmenu controls coords datetime default dir dirname disabled draggable dropzone for formtarget headers " +
        "height hidden high hreflang id ismap kind label lang list loop low max maxlength media mediagroup min " +
        "multiple name open optimum placeholder preload pubdate radiogroup readonly required reversed rows rowspan " +
        "spellcheck scope scoped seamless selected shape size sizes span srclang start step tabindex target title " +
        "width wrap"
    val unsafe = "accept-charset async challenge charset content crossorigin defer enctype form formenctype formmethod " +
        "formnovalidate http-equiv keytype language method novalidate pattern rel sandbox type value"
    val url = "action archive background cite classid codebase data formaction href icon longdesc manifest poster " +
        "profile src usemap xmlns"
    plain.split(' ').forEach { put(it, ContentType.Plain) }
    unsafe.split(' ').forEach { put(it, ContentType.Unsafe) }
    url.split(' ').forEach { put(it, ContentType.URL) }
    put("srcdoc", ContentType.HTML)
    put("srcset", ContentType.Srcset)
    put("style", ContentType.CSS)
}

/** Returns the content type of an attribute value, like Go's `attrType`. */
@Suppress("ComplexCondition", "ReturnCount")
internal fun attrType(attrName: String): ContentType {
    var name = attrName
    if (name.startsWith("data-")) {
        name = name.substring("data-".length)
    } else if (name.contains(':')) {
        val prefix = name.substringBefore(':')
        if (prefix == "xmlns") {
            return ContentType.URL
        }
        name = name.substringAfter(':')
    }
    AttrTypes[name]?.let { return it }
    if (name.startsWith("on")) {
        return ContentType.JS
    }
    if (name.contains("src") || name.contains("uri") || name.contains("url")) {
        return ContentType.URL
    }
    return ContentType.Plain
}
