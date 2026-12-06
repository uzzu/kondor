package co.uzzu.kondor.render

import co.uzzu.kondor.template.SafeHtml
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
 * Layouts that `extends` a base template are combined with the matching `baseof` template when looked up.
 *
 * Layouts are written in the Kotlin-style syntax and compiled to Go templates, which run on the Go template
 * engine. The built-in templates ([builtins]) are in the Kotlin-style syntax too.
 */
class TemplateStore(
    layouts: Map<String, String>,
    builtins: Map<String, String> = BuiltinTemplates.templates,
) {
    private data class Source(val text: String, val extendsBase: Boolean)

    private val kotlinTemplates = KotlinTemplates()

    private val siteNames: Set<String> = layouts.keys

    private val sources: Map<String, Source> = LinkedHashMap<String, Source>().apply {
        for ((name, text) in layouts) {
            val compiled = kotlinTemplates.compile(name, text)
            put(name, Source(compiled.text, compiled.extendsBase))
        }
        for ((name, text) in builtins) {
            if (name !in this) {
                val compiled = kotlinTemplates.compile(name, text)
                put(name, Source(compiled.text, compiled.extendsBase))
            }
        }
    }

    private val baseof = this.sources.filterKeys { isBaseTemplatePath(it) }
    private val needsBaseof = this.sources.filter { (name, source) ->
        name !in baseof && !noBaseNeeded(name) && source.extendsBase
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
        parse(name, source.text, KotlinTemplates.LeftDelim, KotlinTemplates.RightDelim)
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
            ?: BuiltinPartials.names[name]?.takeIf { it in plain }
            ?: throw TemplateException("partial \"$name\" not found")
        return try {
            SafeHtml(main.execute(found, context))
        } catch (r: ReturnSignal) {
            r.value
        }
    }

    /**
     * The render hook template for [kind] (`link`, `image`): the site's or a theme's, else the built-in one
     * unless [useEmbedded] is false. Null when there is none.
     */
    fun renderHook(kind: String, useEmbedded: Boolean): String? {
        val names = listOf("_markup/render-$kind.html", "_default/_markup/render-$kind.html")
        return names.firstOrNull { it in siteNames && it in plain }
            ?: names.firstOrNull { useEmbedded && it in plain }
    }

    /** Runs the template [name], which needs no base template, such as a render hook. */
    fun execute(name: String, context: Any?): String = main.execute(name, context)

    /** Runs a shortcode template. */
    fun shortcode(name: String, context: Any?): String {
        val found = listOf("shortcodes/$name.html", "_internal/shortcodes/$name.html").firstOrNull { it in plain }
            ?: throw TemplateException("template for shortcode \"$name\" not found")
        return main.execute(found, context)
    }

    private companion object {
        fun isBaseTemplatePath(name: String): Boolean = name.substringAfterLast('/').contains("baseof")

        fun noBaseNeeded(name: String): Boolean =
            name.startsWith("shortcodes/") || name.startsWith("partials/") || name.contains("_markup/") ||
                name.startsWith("_internal/")
    }
}
