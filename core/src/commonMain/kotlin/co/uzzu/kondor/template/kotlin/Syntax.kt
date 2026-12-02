package co.uzzu.kondor.template.kotlin

/** Expressions of the Kotlin-style template syntax. [pos] is the offset in the template source. */
sealed interface Expr {
    val pos: Int
}

data class Literal(override val pos: Int, val value: Any?) : Expr

data class Name(override val pos: Int, val name: String) : Expr

/** `target.name`, `target?.name`, with optional call arguments and a trailing lambda. */
data class Member(
    override val pos: Int,
    val target: Expr,
    val name: String,
    val safe: Boolean,
    val args: List<Expr>?,
    val lambda: Lambda?,
) : Expr

/** A call of a template function: `name(args) { lambda }`. */
data class Call(override val pos: Int, val name: String, val args: List<Expr>, val lambda: Lambda?) : Expr

data class Index(override val pos: Int, val target: Expr, val index: Expr) : Expr

data class Unary(override val pos: Int, val op: String, val operand: Expr) : Expr

data class Binary(override val pos: Int, val op: String, val left: Expr, val right: Expr) : Expr

/** `value is Type`, or `value !is Type` when [negated]; [type] is one of [TypeCheck.Types]. */
data class TypeCheck(override val pos: Int, val value: Expr, val type: String, val negated: Boolean) : Expr {
    companion object {
        /** The type names a template value can be checked against. */
        val Types = setOf("Map", "List", "String", "Number", "Boolean")
    }
}

data class IfExpr(override val pos: Int, val condition: Expr, val then: Expr, val otherwise: Expr?) : Expr

/** `when`, with any subject already folded into the conditions; a null condition is `else`. */
data class WhenExpr(override val pos: Int, val branches: List<Pair<Expr?, Expr>>) : Expr

/** A string literal with `$name` or `${expr}` parts. */
data class StringTemplate(override val pos: Int, val parts: List<Expr>) : Expr

data class Lambda(override val pos: Int, val params: List<String>, val body: Expr) : Expr

/** Parts of a template: text and the statements written inside `${ }`. */
sealed interface Node

data class Text(val text: String) : Node

data class Output(val expr: Expr) : Node

data class Branch(val condition: Expr, val body: List<Node>)

data class IfNode(val branches: List<Branch>, val otherwise: List<Node>?) : Node

/** `for (name in iterable) { body }` and `iterable.forEach { name -> body }`. */
data class ForNode(val name: String, val iterable: Expr, val body: List<Node>) : Node

/** `value.let { name -> body }`, or `value?.let` when [safe], which skips a null value. */
data class LetNode(val name: String, val value: Expr, val safe: Boolean, val body: List<Node>) : Node

/** `val name = value`: [name] is in scope for the rest of the body the statement is in. */
data class ValNode(val pos: Int, val name: String, val value: Expr) : Node

/** `return value` in a partial: the partial gives [value] to its caller instead of the text it printed. */
data class ReturnNode(val pos: Int, val value: Expr) : Node

data class BlockNode(val name: String, val body: List<Node>) : Node

data class ExtendsNode(val base: String) : Node
