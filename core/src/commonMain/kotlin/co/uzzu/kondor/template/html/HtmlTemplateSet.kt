package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.Executor
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateSet

/** A [TemplateSet] whose templates are escaped for HTML contexts before they run, like Go's html/template. */
class HtmlTemplateSet(functions: Map<String, TemplateFunction> = emptyMap()) : TemplateSet(functions) {
    private val escaper = Escaper(trees)

    init {
        this.functions.putAll(HtmlFuncs.functions)
    }

    /** Escapes the template [name] (and the templates it calls) without running it. */
    fun escape(name: String) {
        try {
            escaper.escapeTemplate(name)
        } catch (e: HtmlEscapeException) {
            throw TemplateException(e.message ?: "html/template: escape error", e)
        }
    }

    override fun execute(name: String, data: Any?): String {
        escape(name)
        val tree = trees[name] ?: throw TemplateException("html/template: no template \"$name\"")
        return Executor(this).execute(tree, data)
    }
}

/** Public access to helpers of the HTML escaper that other packages reuse. */
object HtmlTemplateFunctions {
    fun stripTags(html: String): String = HtmlFuncs.stripTags(html)
}
