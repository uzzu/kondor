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
 * being approximated: an approximation could make both outputs agree by accident. Every such construct in a layout
 * is reported, not only the first.
 *
 * A value that Go cannot compute in one expression, such as an `if` without `else`, `?.` on a page or `?:`, is
 * computed into a variable by statements written before the action that uses it.
 */
class GoTemplates(
    /** The names of the site's and themes' partials, such as `partials/header.html`. */
    private val partials: Set<String> = emptySet(),
) {
    /** Writes the layout [name], whose text is [source], as a Go template. */
    fun write(name: String, source: String): String {
        val nodes = KotlinTemplateParser(name, source).parse()
        return try {
            Writer(name, source).write(nodes)
        } catch (e: Failure) {
            throw TemplateException(e.message.orEmpty(), e)
        }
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

    /** A construct that cannot be written; it is reported with the others of its layout. */
    private class Failure(message: String) : Exception(message)

    private inner class Writer(private val name: String, private val source: String) {
        private var out = StringBuilder()
        private val isShortcode = name.startsWith("shortcodes/")
        private val errors = mutableListOf<String>()
        private var variables = 0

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
                nodes(nodes, emptyMap(), top = true)
            }
            if (errors.isNotEmpty()) {
                throw TemplateException(errors.joinToString("\n"))
            }
            return out.toString()
        }

        /**
         * Writes a body; a `val` in it adds its name to the scope of the nodes after it. A node that cannot be written
         * is reported, and the nodes after it are still written to find more.
         */
        private fun nodes(nodes: List<Node>, scope: Map<String, Kind>, top: Boolean = false) {
            var bodyScope = scope
            val last = nodes.indexOfLast { it !is Text || it.text.isNotBlank() }
            nodes.forEachIndexed { i, node ->
                try {
                    when (node) {
                        is ValNode -> {
                            val value = expr(node.value, bodyScope)
                            action("${variable(node.name)} := ${value.go}")
                            bodyScope = with(bodyScope, node.name, value.kind)
                        }
                        is ReturnNode -> {
                            // Hugo v0.139 takes only a `return` that ends the partial, and gives its value instead of the
                            // text, as kondor does.
                            val endsPartial = top && i == last
                            if (!endsPartial || !name.startsWith("partials/")) {
                                fail(node.value, "return has a Go form only as the last statement of a partial")
                            }
                            action("return ${expr(node.value, bodyScope).go}")
                        }
                        else -> {
                            node(node, bodyScope)
                        }
                    }
                } catch (e: Failure) {
                    errors += e.message.orEmpty()
                    if (node is ValNode && node.name !in bodyScope) {
                        // Declared all the same, so that its uses are not reported too.
                        bodyScope = with(bodyScope, node.name, Kind.Object)
                    }
                }
            }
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
                    branches(
                        node.branches.map { branch -> branch.condition to { nodes(branch.body, scope) } },
                        node.otherwise?.let { { nodes(it, scope) } },
                        scope,
                    )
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
                is ValNode, is ReturnNode -> {
                    // Written by nodes(), which knows the body they are in.
                    nodes(listOf(node), scope)
                }
            }
        }

        private fun output(e: Expr, scope: Map<String, Kind>) {
            when {
                e is IfExpr -> {
                    branches(
                        listOf(e.condition to { output(e.then, scope) }),
                        e.otherwise?.let { { output(it, scope) } },
                        scope,
                    )
                }
                e is WhenExpr -> {
                    val conditional = e.branches.takeWhile { it.first != null }
                    val otherwise = e.branches.getOrNull(conditional.size)?.second
                    branches(
                        conditional.map { (condition, value) -> condition!! to { output(value, scope) } },
                        otherwise?.let { { output(it, scope) } },
                        scope,
                    )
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

        /**
         * Writes `if … else if … else … end`. A condition that needs statements of its own is written in an `else`, as
         * `else <statements> if …`, since nothing can come between `else if` and the body before it.
         */
        private fun branches(conditional: List<Pair<Expr, () -> Unit>>, otherwise: (() -> Unit)?, scope: Map<String, Kind>) {
            var ends = 1
            conditional.forEachIndexed { i, (condition, body) ->
                if (i == 0) {
                    action("if ${expr(condition, scope).go}")
                } else {
                    val (statements, value) = capture { expr(condition, scope) }
                    if (statements.isEmpty()) {
                        action("else if ${value.go}")
                    } else {
                        action("else")
                        out.append(statements)
                        action("if ${value.go}")
                        ends++
                    }
                }
                body()
            }
            otherwise?.let {
                action("else")
                it()
            }
            repeat(ends) { action("end") }
        }

        /** Runs [block], and gives the statements it wrote instead of writing them. */
        private fun <T> capture(block: () -> T): Pair<String, T> {
            val written = out
            out = StringBuilder()
            try {
                val value = block()
                return out.toString() to value
            } finally {
                out = written
            }
        }

        /** A variable for a value computed by statements, with a name that the layout does not use. */
        private fun temporary(): String {
            while (true) {
                variables++
                val name = "_k$variables"
                if (!source.contains(name)) {
                    return variable(name)
                }
            }
        }

        /**
         * Computes a value into a new variable: it starts as nil, and [statements] writes what may set it, given the
         * variable and a function that writes an assignment to it. It gives the kind of the value, if it knows it.
         */
        private fun computed(kind: Kind, statements: (String, (Value) -> Unit) -> Kind?): Value {
            val v = temporary()
            action("$v := $Nil")
            val known = statements(v) { value -> action("$v = ${value.go}") }
            return Value(v, known ?: kind)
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
                // Not `cond`, which computes both values: one of them may fail on what the condition excludes.
                val condition = expr(e.condition, scope).go
                computed(Kind.Object) { _, assign ->
                    action("if $condition")
                    val then = expr(e.then, scope)
                    assign(then)
                    val otherwise = e.otherwise?.let {
                        action("else")
                        expr(it, scope).also(assign)
                    }
                    action("end")
                    then.kind.takeIf { otherwise == null || otherwise.kind == it }
                }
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
            if (e.safe && !isMapEntry(e, target)) {
                // Go has no `?.`: the member is read only when the target is not nil, as in kondor.
                val guarded = temporary()
                action("$guarded := ${target.go}")
                return computed(Kind.Object) { _, assign ->
                    action("if ne $guarded nil")
                    val value = memberOf(e, Value(guarded, target.kind), scope)
                    assign(value)
                    action("end")
                    value.kind
                }
            }
            return memberOf(e, target, scope)
        }

        /** Whether [e] reads an entry of a map, which Go reads as nil when the map is nil, as `?.` does. */
        private fun isMapEntry(e: Member, target: Value): Boolean =
            target.kind == Kind.Map && e.args == null && e.lambda == null && e.name !in SpecialMembers

        @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
        private fun memberOf(e: Member, target: Value, scope: Map<String, Kind>): Value {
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
                    val (statements, fallback) = capture { expr(lambda.body, scope) }
                    if (statements.isEmpty()) {
                        return Value("(default ${fallback.go} ${target.go})", Kind.Object)
                    }
                    // The lambda needs statements, which must run only when the value is empty.
                    return computed(Kind.Object) { v, assign ->
                        assign(target)
                        action("if eq (len $v) 0")
                        out.append(statements)
                        assign(fallback)
                        action("end")
                        null
                    }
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
            if (e.op == "?:") {
                // The right side is computed only when the left one is null.
                val left = expr(e.left, scope)
                return computed(Kind.Object) { v, assign ->
                    assign(left)
                    action("if eq $v nil")
                    val right = expr(e.right, scope)
                    assign(right)
                    action("end")
                    left.kind.takeIf { it == right.kind }
                }
            }
            val function = BinaryFunctions[e.op] ?: fail(e, "the operator ${e.op} has no Go equivalent here")
            val (a, b) = if (e.op == "in") { e.right to e.left } else { e.left to e.right }
            val first = expr(a, scope)
            val (statements, second) = capture { expr(b, scope) }
            if (statements.isEmpty() || e.op !in ShortCircuit) {
                out.append(statements)
                return Value("($function ${first.go} ${second.go})", Kind.Object)
            }
            // The right side needs statements, which must run only when Go's `and` or `or` would read it.
            return computed(Kind.Object) { v, assign ->
                assign(first)
                action(if (e.op == "&&") { "if $v" } else { "if not $v" })
                out.append(statements)
                assign(second)
                action("end")
                null
            }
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
            throw Failure("$name$at: $message")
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

        /** `and` and `or` read their second argument only when the first does not decide the result. */
        private val ShortCircuit = setOf("&&", "||")

        /** Members written in their own way, which are not entries even of a map. */
        private val SpecialMembers = setOf(
            "format", "isEmpty", "isNotEmpty", "size", "length", "reversed", "take", "drop", "filter", "ifEmpty",
        )

        /** nil, which Go templates cannot assign directly: a missing entry of an empty map. */
        private const val Nil = "index dict \"nil\""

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
