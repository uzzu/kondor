package co.uzzu.kondor.compat

import co.uzzu.kondor.render.KotlinEvaluator
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.kotlin.Binary
import co.uzzu.kondor.template.kotlin.BlockNode
import co.uzzu.kondor.template.kotlin.Call
import co.uzzu.kondor.template.kotlin.Expr
import co.uzzu.kondor.template.kotlin.ExtendsNode
import co.uzzu.kondor.template.kotlin.ForNode
import co.uzzu.kondor.template.kotlin.IfExpr
import co.uzzu.kondor.template.kotlin.IfNode
import co.uzzu.kondor.template.kotlin.Index
import co.uzzu.kondor.template.kotlin.KotlinTemplateParser
import co.uzzu.kondor.template.kotlin.LetNode
import co.uzzu.kondor.template.kotlin.Literal
import co.uzzu.kondor.template.kotlin.Member
import co.uzzu.kondor.template.kotlin.Name
import co.uzzu.kondor.template.kotlin.Node
import co.uzzu.kondor.template.kotlin.Output
import co.uzzu.kondor.template.kotlin.Positions
import co.uzzu.kondor.template.kotlin.StringTemplate
import co.uzzu.kondor.template.kotlin.Text
import co.uzzu.kondor.template.kotlin.ReturnNode
import co.uzzu.kondor.template.kotlin.Unary
import co.uzzu.kondor.template.kotlin.ValNode
import co.uzzu.kondor.template.kotlin.WhenExpr

/**
 * Writes layouts of the Kotlin-style syntax as Go templates for the reference generator, so that a site can be
 * built by both and the outputs compared.
 *
 * Only constructs with an exact Go equivalent are written. Anything else fails with its position, instead of
 * being approximated: an approximation could make both outputs agree by accident.
 */
class GoTemplates(
    /** The names of the site's and themes' partials, such as `partials/header.html`. */
    private val partials: Set<String> = emptySet(),
) {
    /** Writes the layout [name], whose text is [source], as a Go template. */
    fun write(name: String, source: String): String {
        val nodes = KotlinTemplateParser(name, source).parse()
        return Writer(name, source).write(nodes)
    }

    /** What is known about a value, which decides how its members are written. */
    private enum class Kind {
        /** A page, site or other object: members are methods, written with an upper-case first letter. */
        Object,

        /** A list of pages: also has `reversed()`, written as `.Reverse`. */
        Pages,

        /** A map such as `params`: members are keys, written as they are. */
        Map,
    }

    private data class Value(val go: String, val kind: Kind)

    private inner class Writer(private val name: String, private val source: String) {
        private val out = StringBuilder()
        private val isShortcode = name.startsWith("shortcodes/")

        fun write(nodes: List<Node>): String {
            val extends = nodes.firstOrNull { it !is Text || it.text.isNotBlank() } is ExtendsNode
            if (extends) {
                for (node in nodes.drop(nodes.indexOfFirst { it is ExtendsNode } + 1)) {
                    when {
                        node is BlockNode -> {
                            action("define ${quote(node.name)}")
                            nodes(node.body, emptyMap())
                            action("end")
                        }
                        node is Text && node.text.isBlank() -> {
                            // Not output, as in kondor.
                        }
                        else -> {
                            fail(null, "a layout that extends a base template can only contain blocks")
                        }
                    }
                }
            } else {
                nodes(nodes, emptyMap())
            }
            return out.toString()
        }

        private fun nodes(nodes: List<Node>, scope: Map<String, Kind>) {
            nodes.forEach { node(it, scope) }
        }

        @Suppress("CyclomaticComplexMethod")
        private fun node(node: Node, scope: Map<String, Kind>) {
            when (node) {
                is Text -> {
                    out.append(node.text.replace("{{", "{{ \"{{\" }}"))
                }
                is Output -> {
                    output(node.expr, scope)
                }
                is IfNode -> {
                    node.branches.forEachIndexed { i, branch ->
                        val keyword = if (i == 0) { "if" } else { "else if" }
                        action("$keyword ${expr(branch.condition, scope).go}")
                        nodes(branch.body, scope)
                    }
                    node.otherwise?.let {
                        action("else")
                        nodes(it, scope)
                    }
                    action("end")
                }
                is ForNode -> {
                    val iterable = expr(node.iterable, scope)
                    val element = if (iterable.kind == Kind.Pages) { Kind.Object } else { Kind.Map }
                    action("range ${variable(node.name)} := ${iterable.go}")
                    nodes(node.body, with(scope, node.name, element))
                    action("end")
                }
                is LetNode -> {
                    val value = expr(node.value, scope)
                    // `?.let` skips only null; Go's `with` would also skip empty values, so `ne … nil` is used.
                    action(if (node.safe) { "if ne ${value.go} nil" } else { "if true" })
                    action("${variable(node.name)} := ${value.go}")
                    nodes(node.body, with(scope, node.name, value.kind))
                    action("end")
                }
                is BlockNode -> {
                    action("block ${quote(node.name)} \$")
                    nodes(node.body, emptyMap())
                    action("end")
                }
                is ExtendsNode -> {
                    fail(null, "extends(...) must come first in a layout")
                }
                is ValNode -> {
                    fail(node.value, "val has no Go form in compat-export yet")
                }
                is ReturnNode -> {
                    fail(node.value, "return has no Go form in compat-export yet")
                }
            }
        }

        private fun output(e: Expr, scope: Map<String, Kind>) {
            when {
                e is IfExpr -> {
                    action("if ${expr(e.condition, scope).go}")
                    output(e.then, scope)
                    e.otherwise?.let {
                        action("else")
                        output(it, scope)
                    }
                    action("end")
                }
                e is WhenExpr -> {
                    e.branches.forEachIndexed { i, (condition, value) ->
                        when {
                            condition == null -> {
                                action("else")
                            }
                            i == 0 -> {
                                action("if ${expr(condition, scope).go}")
                            }
                            else -> {
                                action("else if ${expr(condition, scope).go}")
                            }
                        }
                        output(value, scope)
                    }
                    action("end")
                }
                e is Call && e.name in PartialFunctions && builtIn(e) != null -> {
                    // Hugo before v0.146 reaches built-in templates with `template`, not `partial`.
                    val context = e.args.getOrNull(1)?.let { expr(it, scope).go } ?: "\$"
                    action("template ${quote(builtIn(e)!!)} $context")
                }
                else -> {
                    action(expr(e, scope).go)
                }
            }
        }

        private fun builtIn(e: Call): String? {
            val partial = (e.args.firstOrNull() as? Literal)?.value as? String ?: return null
            val own = "partials/" + partial.removePrefix("partials/")
            if (own in partials || "$own.html" in partials) {
                return null
            }
            return BuiltInPartials[partial]
        }

        @Suppress("CyclomaticComplexMethod")
        private fun expr(e: Expr, scope: Map<String, Kind>): Value = when (e) {
            is Literal -> {
                Value(literal(e), Kind.Object)
            }
            is Name -> {
                name(e, scope)
            }
            is StringTemplate -> {
                val format = StringBuilder()
                val args = mutableListOf<String>()
                for (part in e.parts) {
                    val text = (part as? Literal)?.value as? String
                    if (text != null) {
                        format.append(text.replace("%", "%%"))
                    } else {
                        format.append("%v")
                        args += expr(part, scope).go
                    }
                }
                Value("(printf ${quote(format.toString())}${args.joinToString("") { " $it" }})", Kind.Object)
            }
            is Member -> {
                member(e, scope)
            }
            is Call -> {
                call(e, scope)
            }
            is Index -> {
                index(e, scope)
            }
            is Unary -> {
                if (e.op != "!") {
                    fail(e, "unary ${e.op} has no Go equivalent here")
                }
                Value("(not ${expr(e.operand, scope).go})", Kind.Object)
            }
            is Binary -> {
                binary(e, scope)
            }
            is IfExpr -> {
                val otherwise = e.otherwise ?: fail(e, "an if without else has no Go equivalent as a value")
                Value(
                    "(cond ${expr(e.condition, scope).go} ${expr(e.then, scope).go} ${expr(otherwise, scope).go})",
                    Kind.Object,
                )
            }
            else -> {
                fail(e, "this expression has no Go equivalent")
            }
        }

        private fun name(e: Name, scope: Map<String, Kind>): Value {
            scope[e.name]?.let { return Value(variable(e.name), it) }
            return when (e.name) {
                "page" -> {
                    Value("\$.Page", Kind.Object)
                }
                "site" -> {
                    Value("site", Kind.Object)
                }
                "context" -> {
                    Value("\$", Kind.Object)
                }
                "inner" -> {
                    shortcodeOnly(e)
                    Value("\$.Inner", Kind.Object)
                }
                "ordinal" -> {
                    shortcodeOnly(e)
                    Value("\$.Ordinal", Kind.Object)
                }
                "name" -> {
                    shortcodeOnly(e)
                    Value("\$.Name", Kind.Object)
                }
                "parent" -> {
                    shortcodeOnly(e)
                    Value("\$.Parent", Kind.Object)
                }
                else -> {
                    fail(e, "unknown name '${e.name}'")
                }
            }
        }

        /** The `args` of a shortcode template, unless a variable of that name hides it. */
        private fun isArgs(e: Expr, scope: Map<String, Kind>): Boolean = (e as? Name)?.name == "args" && "args" !in scope

        private fun shortcodeOnly(e: Name) {
            if (!isShortcode) {
                fail(e, "'${e.name}' is only available in shortcode templates")
            }
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
        private fun member(e: Member, scope: Map<String, Kind>): Value {
            // `args` of shortcode templates.
            if (isArgs(e.target, scope)) {
                shortcodeOnly(e.target as Name)
                return when (e.name) {
                    "size" -> {
                        Value("(len \$.Params)", Kind.Object)
                    }
                    "isNamed" -> {
                        Value("\$.IsNamedParams", Kind.Object)
                    }
                    else -> {
                        fail(e, "args.${e.name} has no Go equivalent")
                    }
                }
            }
            val target = expr(e.target, scope)
            val args = e.args
            when (e.name) {
                "format" -> {
                    val pattern = (args?.singleOrNull() as? Literal)?.value as? String
                        ?: fail(e, "format takes one string literal")
                    val layout = try {
                        GoDateLayout.of(pattern)
                    } catch (x: IllegalArgumentException) {
                        fail(e, x.message.orEmpty())
                    }
                    return Value("(${target.go}.Format ${quote(layout)})", Kind.Object)
                }
                "isEmpty" -> {
                    noArgs(e)
                    return Value("(eq (len ${target.go}) 0)", Kind.Object)
                }
                "isNotEmpty" -> {
                    noArgs(e)
                    return Value("(gt (len ${target.go}) 0)", Kind.Object)
                }
                "size", "length" -> {
                    if (args != null) {
                        fail(e, "${e.name} is a property")
                    }
                    return Value("(len ${target.go})", Kind.Object)
                }
                "reversed" -> {
                    noArgs(e)
                    if (target.kind != Kind.Pages) {
                        fail(e, "reversed() is only written for lists of pages")
                    }
                    return Value("${target.go}.Reverse", Kind.Pages)
                }
                "take" -> {
                    return Value("(first ${oneArg(e, scope)} ${target.go})", target.kind)
                }
                "drop" -> {
                    return Value("(after ${oneArg(e, scope)} ${target.go})", target.kind)
                }
                "filter" -> {
                    return Value(filter(e, target), target.kind)
                }
                "ifEmpty" -> {
                    val lambda = e.lambda ?: fail(e, "ifEmpty takes a lambda")
                    if (args?.isNotEmpty() == true || lambda.params.size > 1) {
                        fail(e, "ifEmpty takes only a lambda")
                    }
                    // For strings and lists, Hugo's default replaces exactly the empty values.
                    return Value("(default ${expr(lambda.body, scope).go} ${target.go})", Kind.Object)
                }
            }
            if (e.lambda != null) {
                fail(e, "${e.name} { … } has no Go equivalent")
            }
            val memberFunction = MemberFunctions[e.name]
            if (memberFunction != null && args != null) {
                val all = buildList {
                    args.forEach { add(expr(it, scope).go) }
                    add(target.go)
                }
                return Value("($memberFunction ${all.joinToString(" ")})", Kind.Object)
            }
            if (target.kind == Kind.Map) {
                if (args != null) {
                    fail(e, "map entries cannot be called")
                }
                // Hugo reads a missing key, even of a missing map, as nil, as `?.` does.
                return Value("${target.go}.${e.name}", Kind.Map)
            }
            if (e.safe) {
                fail(e, "?. on a page or site member has no Go equivalent")
            }
            val method = KotlinEvaluator.objectName(e.name)
            val kind = when {
                e.name == "params" -> {
                    Kind.Map
                }
                e.name in PageLists -> {
                    Kind.Pages
                }
                else -> {
                    Kind.Object
                }
            }
            val go = if (args.isNullOrEmpty()) {
                "${target.go}.$method"
            } else {
                "(${target.go}.$method ${args.joinToString(" ") { expr(it, scope).go }})"
            }
            return Value(go, kind)
        }

        /** `filter { it.a == x && it.b != y }`, written as nested `where`. */
        private fun filter(e: Member, target: Value): String {
            val lambda = e.lambda ?: fail(e, "filter takes a lambda")
            if (e.args?.isNotEmpty() == true || lambda.params.size > 1) {
                fail(e, "filter takes a lambda with one parameter")
            }
            val param = lambda.params.singleOrNull() ?: "it"
            var go = target.go
            for (condition in conjunction(lambda.body)) {
                go = where(go, condition, param)
            }
            return go
        }

        private fun where(go: String, condition: Expr, param: String): String {
            val c = condition as? Binary ?: fail(condition, "filter conditions must be comparisons")
            val operator = when (c.op) {
                "==" -> {
                    ""
                }
                "!=" -> {
                    " \"ne\""
                }
                else -> {
                    fail(c, "filter conditions must use == or !=")
                }
            }
            val field = (c.left as? Member)?.takeIf { isPlainMemberOf(it, param) }
            val value = c.right as? Literal
            if (field == null || value == null) {
                fail(c, "filter conditions must compare a member of '$param' with a literal")
            }
            return "(where $go ${quote(field.name.replaceFirstChar { it.uppercaseChar() })}$operator ${literal(value)})"
        }

        private fun isPlainMemberOf(m: Member, param: String): Boolean {
            val target = m.target as? Name ?: return false
            val plain = m.args == null && !m.safe
            return target.name == param && plain
        }

        private fun conjunction(e: Expr): List<Expr> = buildList {
            val and = (e as? Binary)?.takeIf { it.op == "&&" }
            if (and != null) {
                addAll(conjunction(and.left))
                addAll(conjunction(and.right))
            } else {
                add(e)
            }
        }

        private fun call(e: Call, scope: Map<String, Kind>): Value {
            if (e.lambda != null) {
                fail(e, "${e.name} does not take a lambda")
            }
            val args = e.args.map { expr(it, scope).go }
            return when {
                e.name in PartialFunctions -> {
                    val context = args.getOrNull(1) ?: "\$"
                    Value("(${e.name} ${args.firstOrNull() ?: fail(e, "${e.name} needs a name")} $context)", Kind.Object)
                }
                e.name == "now" && args.isEmpty() -> {
                    Value("now", Kind.Object)
                }
                e.name == "listOf" -> {
                    Value("(slice${args.joinToString("") { " $it" }})", Kind.Object)
                }
                e.name in MemberFunctions || e.name in OtherFunctions -> {
                    Value("(${MemberFunctions[e.name] ?: e.name}${args.joinToString("") { " $it" }})", Kind.Object)
                }
                else -> {
                    fail(e, "the function ${e.name} has no Go equivalent here")
                }
            }
        }

        private fun index(e: Index, scope: Map<String, Kind>): Value {
            val target = e.target
            if (isArgs(target, scope)) {
                shortcodeOnly(target as Name)
                return Value("(\$.Get ${expr(e.index, scope).go})", Kind.Object)
            }
            val t = expr(target, scope)
            val kind = if (t.kind == Kind.Pages) { Kind.Object } else { Kind.Map }
            return Value("(index ${t.go} ${expr(e.index, scope).go})", kind)
        }

        private fun binary(e: Binary, scope: Map<String, Kind>): Value {
            val function = BinaryFunctions[e.op] ?: fail(e, "the operator ${e.op} has no Go equivalent here")
            val (a, b) = if (e.op == "in") { e.right to e.left } else { e.left to e.right }
            return Value("($function ${expr(a, scope).go} ${expr(b, scope).go})", Kind.Object)
        }

        private fun oneArg(e: Member, scope: Map<String, Kind>): String {
            val arg = e.args?.singleOrNull() ?: fail(e, "${e.name} takes one argument")
            return expr(arg, scope).go
        }

        private fun noArgs(e: Member) {
            if (e.args?.isEmpty() != true || e.lambda != null) {
                fail(e, "${e.name}() takes no arguments")
            }
        }

        private fun literal(e: Literal): String = when (val v = e.value) {
            null -> {
                "nil"
            }
            is String -> {
                quote(v)
            }
            is Boolean, is Long, is Int -> {
                v.toString()
            }
            else -> {
                fail(e, "the literal $v has no Go equivalent here")
            }
        }

        private fun with(scope: Map<String, Kind>, name: String, kind: Kind): Map<String, Kind> =
            LinkedHashMap(scope).apply { put(name, kind) }

        private fun action(text: String) {
            out.append("{{ ").append(text).append(" }}")
        }

        private fun fail(e: Expr?, message: String): Nothing {
            val at = e?.let { ":" + Positions.location(source, it.pos) }.orEmpty()
            throw TemplateException("$name$at: $message")
        }
    }

    companion object {
        /** Built-in templates that kondor's `partial` finds by short name; Hugo v0.139 reaches them with `template`. */
        val BuiltInPartials = mapOf(
            "opengraph.html" to "_internal/opengraph.html",
            "disqus.html" to "_internal/disqus.html",
        )

        private val PartialFunctions = setOf("partial", "partialCached")

        private val BinaryFunctions = mapOf(
            "==" to "eq",
            "!=" to "ne",
            "<" to "lt",
            "<=" to "le",
            ">" to "gt",
            ">=" to "ge",
            "&&" to "and",
            "||" to "or",
            "in" to "in",
        )

        private val Escapes = mapOf('\\' to "\\\\", '"' to "\\\"", '\n' to "\\n", '\t' to "\\t", '\r' to "\\r")

        /** Functions that kondor and Hugo share, which can also be called as members: `tag.urlize()`. */
        private val MemberFunctions = mapOf(
            "absUrl" to "absURL", "relUrl" to "relURL", "urlize" to "urlize", "plainify" to "plainify",
            "markdownify" to "markdownify", "htmlEscape" to "htmlEscape", "htmlUnescape" to "htmlUnescape",
            "safeHtml" to "safeHTML", "safeHtmlAttr" to "safeHTMLAttr", "safeUrl" to "safeURL", "safeJs" to "safeJS",
            "safeCss" to "safeCSS", "lower" to "lower", "upper" to "upper", "title" to "title",
            "humanize" to "humanize", "jsonify" to "jsonify", "trim" to "trim",
        )

        private val OtherFunctions = setOf("replace", "printf", "print", "delimit", "dict", "slice", "add", "sub", "mul", "div")

        /** Members that are lists of pages. */
        private val PageLists = setOf(
            "pages", "regularPages", "regularPagesRecursive", "allPages", "byDate", "byTitle", "byWeight",
            "byLastmod", "byPublishDate", "byLinkTitle",
        )

        private fun variable(name: String) = "\$$name"

        private fun quote(s: String): String = buildString {
            append('"')
            s.forEach { c -> append(Escapes[c] ?: c.toString()) }
            append('"')
        }
    }
}
