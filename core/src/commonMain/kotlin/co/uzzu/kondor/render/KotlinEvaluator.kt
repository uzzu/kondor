package co.uzzu.kondor.render

import co.uzzu.kondor.template.SafeContent
import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.template.TemplateFunction
import co.uzzu.kondor.template.TemplateObject
import co.uzzu.kondor.template.TemplateSignal
import co.uzzu.kondor.template.Values
import co.uzzu.kondor.template.kotlin.Binary
import co.uzzu.kondor.template.kotlin.Call
import co.uzzu.kondor.template.kotlin.CompiledExpression
import co.uzzu.kondor.template.kotlin.Expr
import co.uzzu.kondor.template.kotlin.ExpressionMode
import co.uzzu.kondor.template.kotlin.IfExpr
import co.uzzu.kondor.template.kotlin.Index
import co.uzzu.kondor.template.kotlin.KotlinTemplates
import co.uzzu.kondor.template.kotlin.Lambda
import co.uzzu.kondor.template.kotlin.Literal
import co.uzzu.kondor.template.kotlin.Member
import co.uzzu.kondor.template.kotlin.Name
import co.uzzu.kondor.template.kotlin.StringTemplate
import co.uzzu.kondor.template.kotlin.TypeCheck
import co.uzzu.kondor.template.kotlin.Unary
import co.uzzu.kondor.template.kotlin.WhenExpr

/**
 * Evaluates the expressions of layouts written in the Kotlin-style syntax.
 * [function] is registered as the internal template function that compiled layouts call.
 */
class KotlinEvaluator(
    private val templates: KotlinTemplates,
    private val functions: () -> Map<String, TemplateFunction>,
    private val site: () -> Any?,
) {
    val function = TemplateFunction { args -> evaluate(args) }

    private fun evaluate(args: List<Any?>): Any? {
        val compiled = templates[(args[0] as Number).toInt()]
        val values = HashMap<String, Any?>()
        compiled.variables.forEachIndexed { i, variable -> values[variable] = args[i + 2] }
        val value = Frame(compiled, args[1]).eval(compiled.expr, Env(null, values))
        return when (compiled.mode) {
            ExpressionMode.Value -> {
                value ?: ""
            }
            ExpressionMode.Condition -> {
                truth(value)
            }
            ExpressionMode.Iterate -> {
                KotlinMembers.iterable(value) ?: throw TemplateException(
                    "${compiled.location(compiled.expr.pos)}: cannot iterate over ${typeName(value)}",
                )
            }
            ExpressionMode.Let -> {
                listOf(value)
            }
            ExpressionMode.SafeLet -> {
                listOfNotNull(value)
            }
            ExpressionMode.Assign -> {
                value
            }
            ExpressionMode.Return -> {
                throw ReturnSignal(value)
            }
        }
    }

    private class Env(val parent: Env?, val values: Map<String, Any?>) {
        fun lookup(name: String): Result<Any?>? =
            if (name in values) { Result.success(values[name]) } else { parent?.lookup(name) }
    }

    /** A lambda written in a layout, called by collection functions. */
    fun interface LambdaValue {
        fun call(args: List<Any?>): Any?
    }

    private inner class Frame(private val compiled: CompiledExpression, private val root: Any?) {
        @Suppress("CyclomaticComplexMethod")
        fun eval(e: Expr, env: Env): Any? = when (e) {
            is Literal -> {
                e.value
            }
            is Name -> {
                name(e, env)
            }
            is StringTemplate -> {
                e.parts.joinToString("") { Functions.str(eval(it, env)) }
            }
            is Member -> {
                member(e, env)
            }
            is Call -> {
                call(e, env)
            }
            is Index -> {
                index(e, eval(e.target, env), eval(e.index, env))
            }
            is Unary -> {
                unary(e, eval(e.operand, env))
            }
            is Binary -> {
                binary(e, env)
            }
            is IfExpr -> {
                if (truth(eval(e.condition, env))) { eval(e.then, env) } else { e.otherwise?.let { eval(it, env) } }
            }
            is WhenExpr -> {
                e.branches.firstOrNull { (c, _) -> c == null || truth(eval(c, env)) }?.let { eval(it.second, env) }
            }
            is Lambda -> {
                lambda(e, env)
            }
            is TypeCheck -> {
                isType(eval(e.value, env), e.type) != e.negated
            }
            else -> {
                fail(e, "unexpected expression")
            }
        }

        private fun name(e: Name, env: Env): Any? {
            env.lookup(e.name)?.let { return it.getOrNull() }
            return when (e.name) {
                "context" -> {
                    root
                }
                "site" -> {
                    site()
                }
                "page" -> {
                    page()
                }
                in KotlinTemplates.ShortcodeNames -> {
                    shortcodeValue(e)
                }
                else -> {
                    fail(e, "unknown name '${e.name}'")
                }
            }
        }

        private fun shortcodeValue(e: Name): Any? {
            val shortcode = root as? ShortcodeObject ?: fail(e, "'${e.name}' is only available in shortcode templates")
            return when (e.name) {
                "args" -> {
                    shortcode.args
                }
                "inner" -> {
                    shortcode.innerHtml
                }
                "parent" -> {
                    shortcode.parentShortcode
                }
                "ordinal" -> {
                    shortcode.ordinal.toLong()
                }
                else -> {
                    shortcode.name
                }
            }
        }

        private fun page(): Any? = when (root) {
            is PageObject -> {
                root
            }
            is TemplateObject -> {
                root.member("Page")?.call(emptyList())
            }
            is Map<*, *> -> {
                root["Page"] ?: root["page"]
            }
            else -> {
                null
            }
        }

        private fun lambda(e: Lambda, env: Env) = LambdaValue { args ->
            val values = HashMap<String, Any?>()
            val arg = args.singleOrNull()
            val spread = if (e.params.size == 2 && arg != null) { KotlinMembers.components(arg) } else { null }
            val actual = spread ?: args
            e.params.forEachIndexed { i, p -> values[p] = actual.getOrNull(i) }
            eval(e.body, Env(env, values))
        }

        private fun member(e: Member, env: Env): Any? {
            val target = eval(e.target, env)
            if (target == null && e.safe) {
                return null
            }
            val args = e.args?.map { eval(it, env) } ?: emptyList()
            val lambda = e.lambda?.let { lambda(it, env) }
            return guarded(e) {
                val result = KotlinMembers.call(target, e.name, args, lambda)
                when {
                    result !== KotlinMembers.Unknown -> {
                        result
                    }
                    target == null -> {
                        fail(e, "'${e.name}' is read from null; use ?.${e.name} when the value can be missing")
                    }
                    else -> {
                        objectMember(e, target, args)
                    }
                }
            }
        }

        private fun objectMember(e: Member, target: Any, args: List<Any?>): Any? {
            val member = (target as? TemplateObject)?.let {
                it.member(e.name.replaceFirstChar { c -> c.uppercaseChar() }) ?: it.member(e.name)
                    ?: it.member(objectName(e.name))
            }
            // Any other template function can be called as a member: `title.urlize()` is `urlize(title)`.
            val function = functions()[e.name]
            return when {
                member != null -> {
                    member.call(args)
                }
                target is Map<*, *> && e.args == null -> {
                    target[e.name]
                }
                function != null && e.args != null -> {
                    function.call(args + listOf(target))
                }
                e.name in RenamedFunctions -> {
                    fail(e, unknownFunction(e.name))
                }
                else -> {
                    fail(e, "${typeName(target)} has no member '${e.name}'")
                }
            }
        }

        private fun call(e: Call, env: Env): Any? {
            if (e.lambda != null) {
                fail(e, "${e.name} does not take a lambda")
            }
            val args = e.args.map { eval(it, env) }
            return guarded(e) {
                val global = KotlinMembers.global(e.name, args)
                if (global !== KotlinMembers.Unknown) {
                    return@guarded global
                }
                val function = functions()[e.name] ?: fail(e, unknownFunction(e.name))
                val withContext = if (e.name in ContextFunctions && args.size == 1) { args + listOf(root) } else { args }
                function.call(withContext)
            }
        }

        private fun index(e: Index, target: Any?, key: Any?): Any? = guarded(e) {
            when (target) {
                null -> {
                    fail(e, "cannot index null")
                }
                is List<*> -> {
                    target.getOrNull((key as Number).toInt()) ?: fail(e, "index $key is out of range")
                }
                is Map<*, *> -> {
                    target[key.toString()] ?: target[key]
                }
                is ShortcodeArgs -> {
                    target[key]
                }
                is String, is SafeContent -> {
                    Functions.str(target)[(key as Number).toInt()].toString()
                }
                else -> {
                    co.uzzu.kondor.template.Builtins.indexOne(target, key)
                }
            }
        }

        private fun unary(e: Unary, v: Any?): Any? = when {
            e.op == "!" -> {
                !truth(v)
            }
            v is Long || v is Int -> {
                -(v as Number).toLong()
            }
            v is Number -> {
                -v.toDouble()
            }
            else -> {
                fail(e, "cannot negate ${typeName(v)}")
            }
        }

        private fun binary(e: Binary, env: Env): Any? = when (e.op) {
            "&&" -> {
                truth(eval(e.left, env)) && truth(eval(e.right, env))
            }
            "||" -> {
                truth(eval(e.left, env)) || truth(eval(e.right, env))
            }
            "?:" -> {
                eval(e.left, env) ?: eval(e.right, env)
            }
            else -> {
                val a = eval(e.left, env)
                val b = eval(e.right, env)
                guarded(e) { strict(e, a, b) }
            }
        }

        private fun strict(e: Binary, a: Any?, b: Any?): Any? = when (e.op) {
            "==" -> {
                Comparison.eq(a, b)
            }
            "!=" -> {
                !Comparison.eq(a, b)
            }
            "<", "<=", ">", ">=" -> {
                compare(e.op, Comparison.compare(a, b))
            }
            "in" -> {
                KotlinMembers.contains(b, a)
            }
            "!in" -> {
                !KotlinMembers.contains(b, a)
            }
            else -> {
                KotlinMembers.operator(e.op, a, b) ?: fail(e, "cannot apply ${e.op} to ${typeName(a)}")
            }
        }

        private fun compare(op: String, c: Int): Boolean = when (op) {
            "<" -> {
                c < 0
            }
            "<=" -> {
                c <= 0
            }
            ">" -> {
                c > 0
            }
            else -> {
                c >= 0
            }
        }

        private fun <T> guarded(e: Expr, block: () -> T): T = try {
            block()
        } catch (x: TemplateException) {
            throw x
        } catch (x: TemplateSignal) {
            throw x
        } catch (x: RuntimeException) {
            fail(e, x.message ?: x::class.simpleName.orEmpty())
        }

        private fun fail(e: Expr, message: String): Nothing =
            throw TemplateException("${compiled.location(e.pos)}: $message")
    }

    companion object {
        /** Acronyms that the names of page and site objects write in capitals, and layouts write as words. */
        private val Acronym = Regex("(Url|Html|Rss|Json|Xml|Css|Js|Id)(?=[A-Z]|$)")

        /** Template functions whose names now write acronyms as words. */
        private val RenamedFunctions = mapOf(
            "safeHTML" to "safeHtml",
            "safeHTMLAttr" to "safeHtmlAttr",
            "safeURL" to "safeUrl",
            "safeJS" to "safeJs",
            "safeCSS" to "safeCss",
            "absURL" to "absUrl",
            "relURL" to "relUrl",
        )

        /** Functions whose context argument defaults to the value the layout runs with. */
        private val ContextFunctions = setOf("partial", "partialCached")

        /** Whether [v] is a value of [type], one of [TypeCheck.Types]. */
        fun isType(v: Any?, type: String): Boolean = when (type) {
            "Map" -> {
                v is Map<*, *>
            }
            "List" -> {
                v is List<*>
            }
            "String" -> {
                v is String || v is SafeContent
            }
            "Number" -> {
                v is Number
            }
            else -> {
                v is Boolean
            }
        }

        /** The object member name for a layout's camelCase name: `baseUrl` is `BaseURL`, `rss` is `RSS`. */
        fun objectName(name: String): String =
            Acronym.replace(name.replaceFirstChar { it.uppercaseChar() }) { it.value.uppercase() }

        private fun unknownFunction(name: String): String =
            RenamedFunctions[name]?.let { "$name is now called $it" } ?: "unknown function '$name'"

        fun truth(v: Any?): Boolean = if (v is Boolean) { v } else { Values.isTrue(v) }

        fun typeName(v: Any?): String = when (v) {
            null -> {
                "null"
            }
            is TemplateObject -> {
                v.typeName
            }
            else -> {
                v::class.simpleName ?: "value"
            }
        }
    }
}
