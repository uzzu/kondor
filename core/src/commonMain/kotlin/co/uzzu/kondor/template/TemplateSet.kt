package co.uzzu.kondor.template

import co.uzzu.kondor.template.parse.Parser
import co.uzzu.kondor.template.parse.Tree
import co.uzzu.kondor.template.parse.isEmptyTree

/**
 * A set of named templates that can call each other, like a Go `template.Template` with its associated templates.
 */
open class TemplateSet(functions: Map<String, TemplateFunction> = emptyMap()) : TemplateLookup {
    val functions: MutableMap<String, TemplateFunction> = LinkedHashMap(Builtins.functions).apply { putAll(functions) }
    val trees: MutableMap<String, Tree> = LinkedHashMap()

    /** Parses [text] as the template [name]; its `define` and `block` actions add more templates. */
    open fun parse(name: String, text: String, leftDelim: String = "{{", rightDelim: String = "}}"): TemplateSet {
        val parsed = Parser(name, text, { it in functions }, leftDelim, rightDelim).parse()
        for ((treeName, tree) in parsed) {
            // Like Go, an empty template never replaces an existing one; anything else redefines it.
            val existing = trees[treeName]
            if (existing == null || !isEmptyTree(tree.root)) {
                trees[treeName] = tree
            }
        }
        return this
    }

    override fun tree(name: String): Tree? = trees[name]

    override fun function(name: String): TemplateFunction? = functions[name]

    /** Executes the template [name] with [data] as dot. */
    open fun execute(name: String, data: Any?): String {
        val tree = trees[name] ?: throw TemplateException("template: no template \"$name\"")
        return Executor(this).execute(tree, data)
    }
}
