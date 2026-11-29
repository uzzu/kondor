package co.uzzu.kondor.render

import co.uzzu.kondor.template.SafeHTML
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateSignal
import co.uzzu.kondor.template.html.HtmlTemplateSet
import co.uzzu.kondor.template.kotlin.KotlinTemplates

/** Raised by the `return` function of a partial to hand back its value. */
class ReturnSignal(val value: Any?) : TemplateSignal("return")

/** A template ready to run: the set it lives in and its name there. */
class Executable(private val set: HtmlTemplateSet, val name: String) {
    fun execute(data: Any?): String = set.execute(name, data)
}

/**
 * All layout templates of a site: the theme's, the site's (which win on conflict) and the built-in ones.
 * Templates that only `define` blocks are combined with the matching `baseof` template when looked up.
 * Layouts named `*.kt.html` use the Kotlin-style syntax; they are compiled and stored under the name without `.kt`.
 */
class TemplateStore(sources: Map<String, String>, embedded: Boolean = true) {
    private data class Source(val text: String, val kotlin: Boolean, val extendsBase: Boolean)

    private val kotlinTemplates = KotlinTemplates()

    private val sources: Map<String, Source> = LinkedHashMap<String, Source>().apply {
        for ((name, text) in sources) {
            if (isKotlinLayout(name)) {
                val compiled = kotlinTemplates.compile(name, text)
                put(canonicalName(name), Source(compiled.text, kotlin = true, extendsBase = compiled.extendsBase))
            } else {
                getOrPut(name) { Source(text, kotlin = false, extendsBase = false) }
            }
        }
        if (embedded) {
            Embedded.templates.forEach { (name, text) -> getOrPut(name) { Source(text, kotlin = false, extendsBase = false) } }
        }
    }

    private val baseof = this.sources.filterKeys { isBaseTemplatePath(it) }
    private val needsBaseof = this.sources.filter { (name, source) ->
        name !in baseof && !noBaseNeeded(name) && (source.extendsBase || !source.kotlin && needsBaseTemplate(source.text))
    }
    private val plain = this.sources.filterKeys { it !in baseof && it !in needsBaseof }

    private lateinit var functions: Map<String, TemplateFunction>
    private lateinit var main: HtmlTemplateSet
    private val combined = HashMap<Pair<String, String?>, Executable>()

    /** Prepares the templates; [site] gives the value of `site` in Kotlin-style layouts. */
    fun initialize(functions: Map<String, TemplateFunction>, site: () -> Any? = { null }) {
        val evaluator = KotlinEvaluator(kotlinTemplates, { main.functions }, site)
        this.functions = functions + (KotlinTemplates.FunctionName to evaluator.function)
        main = newSet()
    }

    private fun newSet(): HtmlTemplateSet = HtmlTemplateSet(functions).also { set ->
        plain.forEach { (name, source) -> set.parse(name, source) }
    }

    private fun HtmlTemplateSet.parse(name: String, source: Source) {
        if (source.kotlin) {
            parse(name, source.text, KotlinTemplates.LeftDelim, KotlinTemplates.RightDelim)
        } else {
            parse(name, source.text)
        }
    }

    fun has(name: String): Boolean = name in plain || name in needsBaseof

    /** Finds the first of [layouts] that exists; [baseLayouts] lists the base templates to combine it with. */
    fun lookup(layouts: List<String>, baseLayouts: List<String>): Executable? {
        val name = layouts.firstOrNull { it in plain || it in needsBaseof } ?: return null
        val overlay = needsBaseof[name] ?: return Executable(main, name)
        val base = baseLayouts.firstOrNull { it in baseof }
        return combined.getOrPut(name to base) {
            val set = newSet()
            base?.let { set.parse(name, baseof.getValue(it)) }
            set.parse(name, overlay)
            Executable(set, name)
        }
    }

    /** Runs a partial and returns its output as HTML, or the value of its `return`. */
    fun partial(name: String, context: Any?): Any? {
        val full = if (name.startsWith("partials/")) { name } else { "partials/$name" }
        val found = listOf(full, "$full.html").firstOrNull { it in plain }
            ?: throw TemplateException("partial \"$name\" not found")
        return try {
            SafeHTML(main.execute(found, context))
        } catch (r: ReturnSignal) {
            r.value
        }
    }

    /** Runs a shortcode template. */
    fun shortcode(name: String, context: Any?): String {
        val found = listOf("shortcodes/$name.html", "_internal/shortcodes/$name.html").firstOrNull { it in plain }
            ?: throw TemplateException("template for shortcode \"$name\" not found")
        return main.execute(found, context)
    }

    companion object {
        private const val CommentOpen = "{{/*"
        private const val TrimCommentOpen = "{{- /*"
        private const val CommentClose = "*/}}"
        private const val TrimCommentClose = "*/ -}}"
        private val DefineAtStart = Regex("""^\{\{-?\s*define""")

        /** True for layouts in the Kotlin-style syntax, whose file names have `.kt` before the extension. */
        fun isKotlinLayout(name: String): Boolean = name.substringAfterLast('/').contains(".kt.")

        /** The name a layout is looked up by: `_default/single.kt.html` is `_default/single.html`. */
        fun canonicalName(name: String): String {
            if (!isKotlinLayout(name)) {
                return name
            }
            val i = name.lastIndexOf(".kt.")
            return name.substring(0, i) + name.substring(i + ".kt".length)
        }

        fun isBaseTemplatePath(name: String): Boolean = name.substringAfterLast('/').contains("baseof")

        private fun noBaseNeeded(name: String): Boolean =
            name.startsWith("shortcodes/") || name.startsWith("partials/") || name.contains("_markup/") ||
                name.startsWith("_internal/")

        /** True when the first action of the template, after white space and comments, is a `define`. */
        @Suppress("CyclomaticComplexMethod")
        fun needsBaseTemplate(text: String): Boolean {
            var i = 0
            var inComment = false
            var idx = -1
            while (i < text.length) {
                when {
                    !inComment && text.startsWith(CommentOpen, i) -> {
                        inComment = true
                        i += CommentOpen.length
                    }
                    !inComment && text.startsWith(TrimCommentOpen, i) -> {
                        inComment = true
                        i += TrimCommentOpen.length
                    }
                    inComment && text.startsWith(CommentClose, i) -> {
                        inComment = false
                        i += CommentClose.length
                    }
                    inComment && text.startsWith(TrimCommentClose, i) -> {
                        inComment = false
                        i += TrimCommentClose.length
                    }
                    inComment -> {
                        i++
                    }
                    text.startsWith("{{", i) -> {
                        idx = i
                        break
                    }
                    !text[i].isWhitespace() -> {
                        break
                    }
                    else -> {
                        i++
                    }
                }
            }
            return idx != -1 && DefineAtStart.containsMatchIn(text.substring(idx))
        }
    }
}
