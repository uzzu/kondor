package co.uzzu.kondor.template.kotlin

import co.uzzu.kondor.template.TemplateException

/** How the value of a compiled expression is used. */
enum class ExpressionMode {
    /** Printed. */
    Value,

    /** The condition of an `if`. */
    Condition,

    /** The collection of a `for` or `forEach`. */
    Iterate,

    /** The value of a `.let`: a list of that one value. */
    Let,

    /** The value of a `?.let`: an empty list for null, else a list of that one value. */
    SafeLet,

    /** The value of a `val`: the value itself. */
    Assign,

    /** The value of a `return`: ends the partial with that value. */
    Return,
}

/** An expression of a compiled layout, evaluated by the internal template function [KotlinTemplates.FunctionName]. */
class CompiledExpression(
    val expr: Expr,
    val mode: ExpressionMode,
    /** The variables in scope, in the order their values are passed after the root value. */
    val variables: List<String>,
    val file: String,
    val source: String,
) {
    fun location(pos: Int): String = "$file:${Positions.location(source, pos)}"
}

/** A layout compiled to Go template text that uses [KotlinTemplates.LeftDelim] and [KotlinTemplates.RightDelim]. */
data class CompiledLayout(val text: String, val extendsBase: Boolean)

/** The expressions of all compiled layouts of a site, referred to by number from the compiled text. */
class KotlinTemplates {
    private val entries = mutableListOf<CompiledExpression>()

    operator fun get(id: Int): CompiledExpression = entries[id]

    /** Compiles the layout [name] written in the Kotlin-style syntax. */
    fun compile(name: String, source: String): CompiledLayout {
        val nodes = KotlinTemplateParser(name, source).parse()
        return Compiler(name, source).compile(nodes)
    }

    private inner class Compiler(private val name: String, private val source: String) {
        private val out = StringBuilder()
        private val isShortcode = name.startsWith(ShortcodePrefix) || name.startsWith(BuiltinShortcodePrefix)

        private fun isGlobal(name: String): Boolean = name in GlobalNames || isShortcode && name in ShortcodeNames

        fun compile(nodes: List<Node>): CompiledLayout {
            val extends = nodes.firstOrNull { it !is Text || it.text.isNotBlank() } is ExtendsNode
            if (extends) {
                for (node in nodes.drop(nodes.indexOfFirst { it is ExtendsNode } + 1)) {
                    when {
                        node is BlockNode -> {
                            action("define ${quote(node.name)}")
                            emit(node.body, emptyList())
                            action("end")
                        }
                        node is Text && node.text.isBlank() -> {
                            // White space around the blocks is not output.
                        }
                        else -> {
                            fail("a layout that extends a base template can only contain blocks")
                        }
                    }
                }
            } else {
                emit(nodes, emptyList())
            }
            return CompiledLayout(out.toString(), extends)
        }

        /** Emits a body; a `val` in it adds its name to the scope of the nodes after it. */
        private fun emit(nodes: List<Node>, scope: List<String>) {
            val bodyScope = scope.toMutableList()
            val declared = mutableSetOf<String>()
            for (node in nodes) {
                if (node is ValNode) {
                    if (!declared.add(node.name) || isGlobal(node.name)) {
                        throw TemplateException(
                            "$name:${Positions.location(source, node.pos)}: '${node.name}' is already declared",
                        )
                    }
                    action("${variable(node.name)} := ${call(node.value, ExpressionMode.Assign, bodyScope)}")
                    bodyScope.add(node.name)
                } else {
                    emit(node, bodyScope)
                }
            }
        }

        @Suppress("CyclomaticComplexMethod")
        private fun emit(node: Node, scope: List<String>) {
            when (node) {
                is Text -> {
                    if (node.text.contains(LeftDelim) || node.text.contains(RightDelim)) {
                        fail("the template text contains a control character that is not allowed")
                    }
                    out.append(node.text)
                }
                is Output -> {
                    action(call(node.expr, ExpressionMode.Value, scope))
                }
                is IfNode -> {
                    node.branches.forEachIndexed { i, branch ->
                        val keyword = if (i == 0) { "if" } else { "else if" }
                        action("$keyword ${call(branch.condition, ExpressionMode.Condition, scope)}")
                        emit(branch.body, scope)
                    }
                    node.otherwise?.let {
                        action("else")
                        emit(it, scope)
                    }
                    action("end")
                }
                is ForNode -> {
                    action("range ${variable(node.name)} := ${call(node.iterable, ExpressionMode.Iterate, scope)}")
                    emit(node.body, withName(scope, node.name))
                    action("end")
                }
                is LetNode -> {
                    val mode = if (node.safe) { ExpressionMode.SafeLet } else { ExpressionMode.Let }
                    action("range ${variable(node.name)} := ${call(node.value, mode, scope)}")
                    emit(node.body, withName(scope, node.name))
                    action("end")
                }
                is BlockNode -> {
                    // Like a Go block, the body is a template of its own and sees only the value passed to it.
                    action("block ${quote(node.name)} \$")
                    emit(node.body, emptyList())
                    action("end")
                }
                is ExtendsNode -> {
                    fail("extends(...) must come first in a layout")
                }
                is ValNode -> {
                    // Emitted with the body it is in, which also widens the scope.
                    emit(listOf(node), scope)
                }
                is ReturnNode -> {
                    if (!name.startsWith(PartialPrefix)) {
                        throw TemplateException(
                            "$name:${Positions.location(source, node.pos)}: return is only allowed in partials",
                        )
                    }
                    action(call(node.value, ExpressionMode.Return, scope))
                }
            }
        }

        private fun call(expr: Expr, mode: ExpressionMode, scope: List<String>): String {
            val variables = scope.distinct()
            checkNames(expr, variables.toSet())
            val id = entries.size
            entries += CompiledExpression(expr, mode, variables, name, source)
            return "$FunctionName $id \$" + variables.joinToString("") { " " + variable(it) }
        }

        /** Reports names that are neither in scope nor one of the values every layout has. */
        @Suppress("CyclomaticComplexMethod")
        private fun checkNames(expr: Expr, scope: Set<String>) {
            when (expr) {
                is Name -> {
                    if (expr.name !in scope && !isGlobal(expr.name)) {
                        throw TemplateException("$name:${Positions.location(source, expr.pos)}: unknown name '${expr.name}'")
                    }
                }
                is Member -> {
                    checkNames(expr.target, scope)
                    expr.args?.forEach { checkNames(it, scope) }
                    expr.lambda?.let { checkNames(it, scope) }
                }
                is Call -> {
                    expr.args.forEach { checkNames(it, scope) }
                    expr.lambda?.let { checkNames(it, scope) }
                }
                is Index -> {
                    checkNames(expr.target, scope)
                    checkNames(expr.index, scope)
                }
                is Unary -> {
                    checkNames(expr.operand, scope)
                }
                is Binary -> {
                    checkNames(expr.left, scope)
                    checkNames(expr.right, scope)
                }
                is IfExpr -> {
                    listOfNotNull(expr.condition, expr.then, expr.otherwise).forEach { checkNames(it, scope) }
                }
                is WhenExpr -> {
                    expr.branches.forEach { (c, v) ->
                        c?.let { checkNames(it, scope) }
                        checkNames(v, scope)
                    }
                }
                is StringTemplate -> {
                    expr.parts.forEach { checkNames(it, scope) }
                }
                is Lambda -> {
                    val inner = scope.toMutableSet()
                    inner.addAll(expr.params)
                    checkNames(expr.body, inner)
                }
                is TypeCheck -> {
                    checkNames(expr.value, scope)
                }
                is Literal -> {
                    // Nothing to check.
                }
                else -> {
                    throw TemplateException("$name:${Positions.location(source, expr.pos)}: a body is not allowed here")
                }
            }
        }

        private fun withName(scope: List<String>, name: String): List<String> = buildList {
            addAll(scope)
            add(name)
        }

        private fun action(text: String) {
            out.append(LeftDelim).append(text).append(RightDelim)
        }

        private fun fail(message: String): Nothing = throw TemplateException("$name: $message")
    }

    companion object {
        /** The name of the internal template function that evaluates compiled expressions. */
        const val FunctionName = "_kt"

        /** Action delimiters of compiled layouts; control characters, so template text never contains them. */
        const val LeftDelim = "\u0001"
        const val RightDelim = "\u0002"

        /** The values every layout can use by name. */
        val GlobalNames = setOf("page", "site", "context")

        /** The values shortcode templates can also use by name. */
        val ShortcodeNames = setOf("args", "inner", "parent", "ordinal", "name")

        private const val ShortcodePrefix = "shortcodes/"
        private const val PartialPrefix = "partials/"
        private const val BuiltinShortcodePrefix = "_internal/shortcodes/"

        private fun variable(name: String) = "\$k_$name"

        private fun quote(s: String): String =
            "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
