package co.uzzu.kondor.template.kotlin

import co.uzzu.kondor.template.TemplateException

/**
 * Parses a layout written in the Kotlin-style syntax: template text with statements and values inside `${ }`.
 *
 * The braces of `if`, `else`, `for`, `when` branches, `.let`, `?.let`, `.forEach` and `block` hold template text;
 * everything else inside `${ }` is a Kotlin expression.
 */
@Suppress("TooManyFunctions")
class KotlinTemplateParser(private val name: String, private val src: String) {
    private var pos = 0

    /** True while only white space has been read since the last line break of the template text. */
    private var lineClean = true

    /** How deep the parser is inside parentheses, arguments and lambdas of an expression. */
    private var nesting = 0

    /** A `.let` or `.forEach` whose braces open template text; only valid as a whole statement. */
    private data class PendingBody(override val pos: Int, val target: Expr, val member: String, val safe: Boolean) : Expr

    fun parse(): List<Node> = body(top = true)

    // Template text

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun body(top: Boolean): List<Node> {
        val nodes = mutableListOf<Node>()
        val text = StringBuilder()
        var depth = 0
        val start = pos
        while (pos < src.length) {
            val c = src[pos]
            when {
                src.startsWith("\${", pos) -> {
                    val standaloneStart = lineClean
                    pos += 2
                    val node = statement()
                    if (standaloneStart && standaloneEnd(node)) {
                        trimIndent(text)
                        skipLine()
                        lineClean = true
                    } else {
                        lineClean = false
                    }
                    flush(text, nodes)
                    node?.let { nodes += it }
                }
                c == '}' && !top && depth == 0 -> {
                    if (lineClean) {
                        trimIndent(text)
                    }
                    pos++
                    flush(text, nodes)
                    return nodes
                }
                else -> {
                    if (!top && c == '{') {
                        depth++
                    }
                    if (!top && c == '}') {
                        depth--
                    }
                    text.append(c)
                    pos++
                    if (c == '\n') {
                        lineClean = true
                    } else if (!c.isWhitespace()) {
                        lineClean = false
                    }
                }
            }
        }
        if (!top) {
            fail(start, "the template text that starts here is never closed with '}'")
        }
        flush(text, nodes)
        return nodes
    }

    private fun flush(text: StringBuilder, nodes: MutableList<Node>) {
        if (text.isNotEmpty()) {
            nodes += Text(text.toString())
            text.clear()
        }
    }

    private fun trimIndent(text: StringBuilder) {
        while (text.isNotEmpty() && text.last() in SpaceOrTab) {
            text.setLength(text.length - 1)
        }
    }

    /** True when [node] is a statement, not a value, and nothing but white space follows it on its line. */
    private fun standaloneEnd(node: Node?): Boolean = node !is Output && restOfLineBlank()

    private fun restOfLineBlank(): Boolean {
        var i = pos
        while (i < src.length && src[i] in LineSpace) {
            i++
        }
        return i == src.length || src[i] == '\n'
    }

    private fun skipLine() {
        while (pos < src.length && src[pos] != '\n') {
            pos++
        }
        if (pos < src.length) {
            pos++
        }
    }

    /** Called after the `{` of a body: a line break right after it is not part of the text. */
    private fun openBody() {
        if (restOfLineBlank()) {
            skipLine()
            lineClean = true
        } else {
            lineClean = false
        }
    }

    // Statements

    private fun statement(): Node? {
        skipSpace()
        if (peek('}')) {
            pos++
            return null
        }
        val start = pos
        val node = when (identifierAhead()) {
            "if" -> {
                ifStatement()
            }
            "for" -> {
                forStatement()
            }
            "when" -> {
                whenStatement()
            }
            "block" -> {
                blockStatement()
            }
            "extends" -> {
                extendsStatement()
            }
            "val" -> {
                valStatement()
            }
            "return" -> {
                keyword("return")
                ReturnNode(start, nested { expression() })
            }
            else -> {
                expressionStatement()
            }
        }
        skipSpace()
        if (!peek('}')) {
            fail(pos, "expected '}' to close the \${ that starts at ${location(start - 2)}")
        }
        pos++
        return node
    }

    private fun ifStatement(): Node {
        val start = pos
        keyword("if")
        val condition = parenthesized()
        skipSpace()
        if (!peek('{')) {
            return Output(ifRest(start, condition))
        }
        val branches = mutableListOf(Branch(condition, bodyAfterBrace()))
        var otherwise: List<Node>? = null
        while (otherwise == null && elseAhead()) {
            keyword("else")
            skipSpace()
            if (identifierAhead() == "if") {
                keyword("if")
                val c = parenthesized()
                skipSpace()
                branches += Branch(c, bodyAfterBrace())
            } else {
                otherwise = bodyAfterBrace()
            }
        }
        return IfNode(branches, otherwise)
    }

    /** Moves to an `else` after white space and returns true, or stays and returns false. */
    private fun elseAhead(): Boolean {
        val save = pos
        skipSpace()
        if (identifierAhead() == "else") {
            return true
        }
        pos = save
        return false
    }

    private fun forStatement(): Node {
        keyword("for")
        skipSpace()
        expect('(')
        skipSpace()
        val variable = identifier()
        skipSpace()
        keyword("in")
        val iterable = nested { expression() }
        skipSpace()
        expect(')')
        skipSpace()
        return ForNode(variable, iterable, bodyAfterBrace())
    }

    private fun whenStatement(): Node {
        val start = pos
        keyword("when")
        skipSpace()
        val subject = if (peek('(')) { parenthesized() } else { null }
        skipSpace()
        expect('{')
        val branches = mutableListOf<Branch>()
        var otherwise: List<Node>? = null
        while (true) {
            skipSpace()
            if (peek('}')) {
                pos++
                break
            }
            val condition = whenCondition(subject)
            skipSpace()
            expectText("->")
            skipSpace()
            val value = if (peek('{')) { bodyAfterBrace() } else { listOf(Output(nested { expression() })) }
            if (condition == null) {
                otherwise = value
            } else {
                branches += Branch(condition, value)
            }
        }
        if (branches.isEmpty()) {
            fail(start, "when needs at least one branch with a condition")
        }
        return IfNode(branches, otherwise)
    }

    private fun blockStatement(): Node {
        keyword("block")
        val blockName = stringArgument("block")
        skipSpace()
        val nodes = if (peek('{')) { bodyAfterBrace() } else { emptyList() }
        return BlockNode(blockName, nodes)
    }

    private fun extendsStatement(): Node {
        keyword("extends")
        return ExtendsNode(stringArgument("extends"))
    }

    private fun valStatement(): Node {
        val start = pos
        keyword("val")
        skipSpace()
        val variable = identifier()
        skipSpace()
        if (!peek('=') || src.startsWith("==", pos)) {
            fail(pos, "expected '=' after val $variable")
        }
        pos++
        return ValNode(start, variable, nested { expression() })
    }

    private fun stringArgument(function: String): String {
        val start = pos
        val arg = parenthesized()
        return (arg as? Literal)?.value as? String ?: fail(start, "$function takes a plain string, like $function(\"main\")")
    }

    private fun expressionStatement(): Node {
        val expr = expression()
        if (expr !is PendingBody) {
            return Output(expr)
        }
        skipSpace()
        expect('{')
        val param = bodyParameter() ?: "it"
        openBody()
        val nodes = body(top = false)
        return if (expr.member == "forEach") {
            ForNode(param, expr.target, nodes)
        } else {
            LetNode(param, expr.target, expr.safe, nodes)
        }
    }

    /** Reads `{` and the template text up to the matching `}`. */
    private fun bodyAfterBrace(): List<Node> {
        expect('{')
        openBody()
        return body(top = false)
    }

    /** Reads `name ->` at the start of a `.let` or `.forEach` body, if present. */
    private fun bodyParameter(): String? {
        val save = pos
        while (peek(' ') || peek('\t')) {
            pos++
        }
        if (pos < src.length && isIdentifierStart(src[pos])) {
            val param = identifier()
            while (peek(' ') || peek('\t')) {
                pos++
            }
            if (src.startsWith("->", pos)) {
                pos += 2
                return param
            }
        }
        pos = save
        return null
    }

    // Expressions

    private fun expression(): Expr = disjunction()

    private fun disjunction(): Expr = binaryLevel(listOf("||"), ::conjunction)

    private fun conjunction(): Expr = binaryLevel(listOf("&&"), ::equality)

    private fun equality(): Expr = binaryLevel(listOf("==", "!="), ::comparison)

    private fun comparison(): Expr = binaryLevel(listOf("<=", ">=", "<", ">"), ::namedCheck)

    private fun namedCheck(): Expr {
        var left = elvis()
        while (true) {
            skipSpace()
            val p = pos
            val op = when {
                identifierAhead() == "in" -> {
                    "in"
                }
                notWordAhead("in") -> {
                    "!in"
                }
                identifierAhead() == "is" -> {
                    "is"
                }
                notWordAhead("is") -> {
                    "!is"
                }
                else -> {
                    return left
                }
            }
            pos += op.length
            left = if (op.endsWith("is")) {
                skipSpace()
                val typeStart = pos
                val type = identifier()
                if (type !in TypeCheck.Types) {
                    fail(typeStart, "'is' checks one of ${TypeCheck.Types.joinToString()}, not '$type'")
                }
                TypeCheck(p, left, type, op == "!is")
            } else {
                Binary(p, op, left, elvis())
            }
        }
    }

    private fun elvis(): Expr = binaryLevel(listOf("?:"), ::infixCall)

    private fun infixCall(): Expr {
        var left = range()
        while (true) {
            skipSpace()
            val p = pos
            val word = identifierAhead()
            if (word !in InfixFunctions) {
                return left
            }
            keyword(word!!)
            left = Binary(p, word, left, range())
        }
    }

    private fun range(): Expr {
        var left = additive()
        while (true) {
            skipSpace()
            val p = pos
            val op = when {
                src.startsWith("..<", pos) -> {
                    "until"
                }
                src.startsWith("..", pos) -> {
                    ".."
                }
                else -> {
                    return left
                }
            }
            pos += if (op == "..") { "..".length } else { "..<".length }
            left = Binary(p, op, left, additive())
        }
    }

    private fun additive(): Expr {
        var left = multiplicative()
        while (true) {
            skipSpace()
            val p = pos
            val c = src.getOrNull(pos) ?: return left
            val next = src.getOrElse(pos + 1) { ' ' }
            if (c !in "+-" || next in ">=") {
                return left
            }
            pos++
            left = Binary(p, c.toString(), left, multiplicative())
        }
    }

    private fun multiplicative(): Expr {
        var left = prefix()
        while (true) {
            skipSpace()
            val p = pos
            val c = src.getOrNull(pos) ?: return left
            if (c !in "*/%" || src.getOrNull(pos + 1) == '=') {
                return left
            }
            pos++
            left = Binary(p, c.toString(), left, prefix())
        }
    }

    private fun prefix(): Expr {
        skipSpace()
        val p = pos
        val c = src.getOrNull(pos)
        if (c == '!' || c == '-') {
            pos++
            return Unary(p, c.toString(), prefix())
        }
        return postfix(primary())
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount", "NestedBlockDepth")
    private fun postfix(start: Expr): Expr {
        var e = start
        while (true) {
            val save = pos
            skipSpace()
            val p = pos
            when {
                src.startsWith("..", pos) -> {
                    pos = save
                    return e
                }
                src.startsWith("?.", pos) || peek('.') -> {
                    val safe = peek('?')
                    pos += if (safe) { 2 } else { 1 }
                    skipSpace()
                    val member = identifier()
                    if (opensBody(member)) {
                        return PendingBody(p, e, member, safe)
                    }
                    e = Member(p, e, member, safe, null, null)
                }
                peek('(') && pos == save -> {
                    val args = arguments()
                    e = when (e) {
                        is Name -> {
                            Call(e.pos, e.name, args, null)
                        }
                        is Member -> {
                            if (e.args != null) {
                                fail(p, "unexpected '('")
                            }
                            e.copy(args = args)
                        }
                        else -> {
                            fail(p, "only functions and members can be called")
                        }
                    }
                }
                peek('[') && pos == save -> {
                    pos++
                    val index = nested { expression() }
                    skipSpace()
                    expect(']')
                    e = Index(p, e, index)
                }
                peek('{') && e is Member && e.lambda == null -> {
                    e = e.copy(lambda = lambda())
                }
                peek('{') && e is Call && e.lambda == null -> {
                    e = e.copy(lambda = lambda())
                }
                else -> {
                    pos = save
                    return e
                }
            }
        }
    }

    /** True when `!word` is ahead, as in `!in` and `!is`. */
    private fun notWordAhead(word: String): Boolean =
        src.startsWith("!$word", pos) && !isIdentifierPart(src.getOrElse(pos + word.length + 1) { ' ' })

    private fun opensBody(member: String): Boolean = nesting == 0 && member in BodyMembers && braceAhead()

    private fun braceAhead(): Boolean {
        val save = pos
        skipSpace()
        val result = peek('{')
        pos = save
        return result
    }

    private fun arguments(): List<Expr> {
        expect('(')
        val args = mutableListOf<Expr>()
        skipSpace()
        while (!peek(')')) {
            args += nested { expression() }
            skipSpace()
            if (!peek(',')) {
                break
            }
            pos++
            skipSpace()
        }
        expect(')')
        return args
    }

    private fun lambda(): Lambda {
        val start = pos
        expect('{')
        return nested {
            skipSpace()
            val params = lambdaParameters()
            val bodyExpr = expression()
            skipSpace()
            expect('}')
            Lambda(start, params, bodyExpr)
        }
    }

    private fun lambdaParameters(): List<String> {
        val save = pos
        val params = mutableListOf<String>()
        while (pos < src.length && isIdentifierStart(src[pos])) {
            params += identifier()
            skipSpace()
            if (src.startsWith("->", pos)) {
                pos += 2
                return params
            }
            if (!peek(',')) {
                break
            }
            pos++
            skipSpace()
        }
        pos = save
        return listOf("it")
    }

    @Suppress("CyclomaticComplexMethod")
    private fun primary(): Expr {
        skipSpace()
        val p = pos
        val c = src.getOrNull(pos) ?: fail(p, "expected an expression but the template ended")
        return when {
            c == '(' -> {
                parenthesized()
            }
            c == '"' -> {
                string()
            }
            c.isDigit() -> {
                number()
            }
            isIdentifierStart(c) -> {
                when (val word = identifier()) {
                    "true" -> {
                        Literal(p, true)
                    }
                    "false" -> {
                        Literal(p, false)
                    }
                    "null" -> {
                        Literal(p, null)
                    }
                    "if" -> {
                        ifRest(p, parenthesized())
                    }
                    "when" -> {
                        whenExpression(p)
                    }
                    else -> {
                        Name(p, word)
                    }
                }
            }
            else -> {
                fail(p, "unexpected '$c'")
            }
        }
    }

    /** The branches of an `if` expression after its condition. */
    private fun ifRest(start: Int, condition: Expr): Expr {
        val then = nested { expression() }
        val save = pos
        skipSpace()
        if (identifierAhead() != "else") {
            pos = save
            return IfExpr(start, condition, then, null)
        }
        keyword("else")
        return IfExpr(start, condition, then, nested { expression() })
    }

    private fun whenExpression(start: Int): Expr {
        skipSpace()
        val subject = if (peek('(')) { parenthesized() } else { null }
        skipSpace()
        expect('{')
        val branches = mutableListOf<Pair<Expr?, Expr>>()
        nested {
            while (true) {
                skipSpace()
                if (peek('}')) {
                    pos++
                    break
                }
                val condition = whenCondition(subject)
                skipSpace()
                expectText("->")
                skipSpace()
                val value = if (peek('{')) {
                    pos++
                    expression().also {
                        skipSpace()
                        expect('}')
                    }
                } else {
                    expression()
                }
                branches += condition to value
            }
        }
        return WhenExpr(start, branches)
    }

    /** One or more comma-separated conditions of a `when` branch, folded with its subject; null for `else`. */
    private fun whenCondition(subject: Expr?): Expr? {
        if (identifierAhead() == "else") {
            keyword("else")
            return null
        }
        var result: Expr? = null
        while (true) {
            skipSpace()
            val p = pos
            val condition = nested {
                when {
                    subject != null && identifierAhead() == "in" -> {
                        keyword("in")
                        Binary(p, "in", subject, expression())
                    }
                    subject != null && src.startsWith("!in", pos) -> {
                        pos += "!in".length
                        Binary(p, "!in", subject, expression())
                    }
                    subject != null -> {
                        Binary(p, "==", subject, expression())
                    }
                    else -> {
                        expression()
                    }
                }
            }
            result = result?.let { Binary(p, "||", it, condition) } ?: condition
            skipSpace()
            if (!peek(',')) {
                return result
            }
            pos++
        }
    }

    private fun parenthesized(): Expr {
        skipSpace()
        expect('(')
        val e = nested { expression() }
        skipSpace()
        expect(')')
        return e
    }

    private fun number(): Expr {
        val start = pos
        while (isNumberPart(src.getOrNull(pos))) {
            pos++
        }
        val fraction = peek('.') && src.getOrNull(pos + 1)?.isDigit() == true
        if (fraction) {
            pos++
            while (pos < src.length && src[pos].isDigit()) {
                pos++
            }
        }
        val digits = src.substring(start, pos).replace("_", "")
        if (peek('L')) {
            pos++
        }
        return Literal(start, if (fraction) { digits.toDouble() } else { digits.toLong() })
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun string(): Expr {
        val start = pos
        expect('"')
        val parts = mutableListOf<Expr>()
        val sb = StringBuilder()
        fun flushText() {
            if (sb.isNotEmpty()) {
                parts += Literal(pos, sb.toString())
                sb.clear()
            }
        }
        while (true) {
            val c = src.getOrNull(pos) ?: fail(start, "unterminated string")
            when {
                c == '"' -> {
                    pos++
                    break
                }
                c == '\n' -> {
                    fail(start, "unterminated string")
                }
                c == '\\' -> {
                    sb.append(escape())
                }
                src.startsWith("\${", pos) -> {
                    flushText()
                    pos += 2
                    parts += nested { expression() }
                    skipSpace()
                    expect('}')
                }
                c == '$' && isIdentifierStart(src.getOrElse(pos + 1) { ' ' }) -> {
                    flushText()
                    pos++
                    val p = pos
                    parts += Name(p, identifier())
                }
                else -> {
                    sb.append(c)
                    pos++
                }
            }
        }
        flushText()
        return when {
            parts.isEmpty() -> {
                Literal(start, "")
            }
            parts.size == 1 && parts[0] is Literal -> {
                Literal(start, (parts[0] as Literal).value)
            }
            else -> {
                StringTemplate(start, parts)
            }
        }
    }

    private fun escape(): String {
        val start = pos
        pos++
        val c = src.getOrNull(pos) ?: fail(start, "unterminated string")
        pos++
        return when (c) {
            'n' -> {
                "\n"
            }
            't' -> {
                "\t"
            }
            'r' -> {
                "\r"
            }
            'b' -> {
                "\b"
            }
            '"', '\\', '$', '\'' -> {
                c.toString()
            }
            'u' -> {
                val hex = src.substring(pos, minOf(pos + UnicodeDigits, src.length))
                val code = hex.takeIf { it.length == UnicodeDigits }?.toIntOrNull(HexRadix)
                    ?: fail(start, "invalid unicode escape")
                pos += UnicodeDigits
                code.toChar().toString()
            }
            else -> {
                fail(start, "unknown escape '\\$c'")
            }
        }
    }

    // Characters

    private fun <T> nested(block: () -> T): T {
        nesting++
        try {
            return block()
        } finally {
            nesting--
        }
    }

    /** Skips white space and comments. */
    private fun skipSpace() {
        while (pos < src.length) {
            when {
                src[pos].isWhitespace() -> {
                    pos++
                }
                src.startsWith("//", pos) -> {
                    while (pos < src.length && src[pos] != '\n') {
                        pos++
                    }
                }
                src.startsWith("/*", pos) -> {
                    val end = src.indexOf("*/", pos + 2)
                    if (end < 0) {
                        fail(pos, "unterminated comment")
                    }
                    pos = end + 2
                }
                else -> {
                    return
                }
            }
        }
    }

    private fun binaryLevel(ops: List<String>, operand: () -> Expr): Expr {
        var left = operand()
        while (true) {
            skipSpace()
            val p = pos
            val op = ops.firstOrNull { src.startsWith(it, pos) && !src.startsWith("$it=", pos) } ?: return left
            pos += op.length
            left = Binary(p, op, left, operand())
        }
    }

    private fun peek(c: Char): Boolean = pos < src.length && src[pos] == c

    private fun expect(c: Char) {
        if (!peek(c)) {
            val found = src.getOrNull(pos)?.let { "'$it'" } ?: "the end of the template"
            fail(pos, "expected '$c' but found $found")
        }
        pos++
    }

    private fun expectText(text: String) {
        if (!src.startsWith(text, pos)) {
            fail(pos, "expected '$text'")
        }
        pos += text.length
    }

    private fun identifierAhead(): String? {
        if (pos >= src.length || !isIdentifierStart(src[pos])) {
            return null
        }
        var end = pos
        while (end < src.length && isIdentifierPart(src[end])) {
            end++
        }
        return src.substring(pos, end)
    }

    private fun keyword(word: String) {
        if (identifierAhead() != word) {
            fail(pos, "expected '$word'")
        }
        pos += word.length
    }

    private fun identifier(): String {
        val word = identifierAhead() ?: fail(pos, "expected a name")
        pos += word.length
        return word
    }

    private fun isNumberPart(c: Char?) = c != null && (c.isDigit() || c == '_')

    private fun isIdentifierStart(c: Char) = c.isLetter() || c == '_'

    private fun isIdentifierPart(c: Char) = c.isLetterOrDigit() || c == '_'

    private fun location(at: Int): String = Positions.location(src, at)

    private fun fail(at: Int, message: String): Nothing =
        throw TemplateException("$name:${location(at)}: $message")

    companion object {
        private val BodyMembers = setOf("let", "forEach")
        private val InfixFunctions = setOf("until", "downTo", "step", "to")
        private const val UnicodeDigits = 4
        private const val HexRadix = 16
        private const val SpaceOrTab = " \t"
        private const val LineSpace = " \t\r"
    }
}

/** Line and column numbers of offsets in template source. */
object Positions {
    fun location(src: String, at: Int): String {
        var line = 1
        var column = 1
        for (i in 0 until minOf(at, src.length)) {
            if (src[i] == '\n') {
                line++
                column = 1
            } else {
                column++
            }
        }
        return "$line:$column"
    }
}
