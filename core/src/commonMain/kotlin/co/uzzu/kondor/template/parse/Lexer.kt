package co.uzzu.kondor.template.parse

/** Kinds of lexical items in a template. Mirrors the item types of Go's text/template. */
enum class ItemType {
    Error,
    Bool,
    Char,
    CharConstant,
    Comment,
    Complex,
    Assign,
    Declare,
    Eof,
    Field,
    Identifier,
    LeftDelim,
    LeftParen,
    Number,
    Pipe,
    RawString,
    RightDelim,
    RightParen,
    Space,
    String,
    Text,
    Variable,

    // Keywords.
    Block,
    Break,
    Continue,
    Dot,
    Define,
    Else,
    End,
    If,
    Nil,
    Range,
    Template,
    With,
}

data class Item(val type: ItemType, val pos: Int, val value: String, val line: Int)

/** Splits template source into items. */
class Lexer(
    private val name: String,
    private val input: String,
    private val leftDelim: String = "{{",
    private val rightDelim: String = "}}",
) {
    private var pos = 0
    private var start = 0
    private var line = 1
    private var startLine = 1
    private var insideAction = false
    private var parenDepth = 0
    private val items = ArrayList<Item>()

    fun items(): List<Item> {
        var state: State? = State.Text
        while (state != null) {
            state = step(state)
        }
        return items
    }

    private enum class State {
        Text,
        LeftDelim,
        Comment,
        RightDelim,
        InsideAction,
        Space,
        Identifier,
        Field,
        Variable,
        Char,
        Number,
        Quote,
        RawQuote,
    }

    @Suppress("CyclomaticComplexMethod")
    private fun step(state: State): State? = when (state) {
        State.Text -> {
            lexText()
        }
        State.LeftDelim -> {
            lexLeftDelim()
        }
        State.Comment -> {
            lexComment()
        }
        State.RightDelim -> {
            lexRightDelim()
        }
        State.InsideAction -> {
            lexInsideAction()
        }
        State.Space -> {
            lexSpace()
        }
        State.Identifier -> {
            lexIdentifier()
        }
        State.Field -> {
            lexFieldOrVariable(ItemType.Field)
        }
        State.Variable -> {
            if (atTerminator()) { emit(ItemType.Variable) } else { lexFieldOrVariable(ItemType.Variable) }
        }
        State.Char -> {
            lexQuoted('\'', ItemType.CharConstant, "unterminated character constant")
        }
        State.Number -> {
            lexNumber()
        }
        State.Quote -> {
            lexQuoted('"', ItemType.String, "unterminated quoted string")
        }
        State.RawQuote -> {
            lexRawQuote()
        }
    }

    private fun next(): Int {
        if (pos >= input.length) {
            pos++
            return Eof
        }
        val c = input[pos++].code
        if (c == '\n'.code) {
            line++
        }
        return c
    }

    private fun peek(): Int = if (pos < input.length) { input[pos].code } else { Eof }

    private fun backup() {
        pos--
        if (pos < input.length && input[pos] == '\n') {
            line--
        }
    }

    private fun thisItem(type: ItemType): Item {
        val item = Item(type, start, input.substring(start, pos), startLine)
        start = pos
        startLine = line
        return item
    }

    private fun emit(type: ItemType): State? = emitItem(thisItem(type))

    private fun emitItem(item: Item): State? {
        items += item
        return when (item.type) {
            ItemType.Eof, ItemType.Error -> {
                null
            }
            else -> {
                if (insideAction) { State.InsideAction } else State.Text
            }
        }
    }

    private fun ignore() {
        line += countNewlines(start, pos)
        start = pos
        startLine = line
    }

    private fun countNewlines(from: Int, to: Int): Int {
        var n = 0
        for (i in from until minOf(to, input.length)) {
            if (input[i] == '\n') {
                n++
            }
        }
        return n
    }

    private fun accept(valid: String): Boolean {
        if (valid.indexOf(peekChar()) >= 0 && peek() != Eof) {
            next()
            return true
        }
        return false
    }

    private fun peekChar(): Char = if (pos < input.length) { input[pos] } else { '\u0000' }

    private fun acceptRun(valid: String) {
        while (peek() != Eof && valid.indexOf(peekChar()) >= 0) {
            next()
        }
    }

    private fun errorf(message: String): State? {
        items += Item(ItemType.Error, start, message, startLine)
        start = 0
        pos = 0
        return null
    }

    private fun lexText(): State? {
        val x = input.indexOf(leftDelim, pos)
        if (x >= 0) {
            if (x > pos) {
                pos = x
                var trimLength = 0
                val delimEnd = pos + leftDelim.length
                if (hasLeftTrimMarker(input, delimEnd)) {
                    trimLength = rightTrimLength(input.substring(start, pos))
                }
                pos -= trimLength
                line += countNewlines(start, pos)
                val item = Item(ItemType.Text, start, input.substring(start, pos), startLine)
                start = pos
                startLine = line
                pos += trimLength
                ignore()
                if (item.value.isNotEmpty()) {
                    items += item
                }
            }
            return State.LeftDelim
        }
        pos = input.length
        if (pos > start) {
            line += countNewlines(start, pos)
            items += Item(ItemType.Text, start, input.substring(start, pos), startLine)
            start = pos
            startLine = line
        }
        items += Item(ItemType.Eof, pos, "", startLine)
        return null
    }

    private fun atRightDelim(): Pair<Boolean, Boolean> {
        if (hasRightTrimMarker(input, pos) && input.startsWith(rightDelim, pos + TrimMarkerLength)) {
            return true to true
        }
        if (input.startsWith(rightDelim, pos)) {
            return true to false
        }
        return false to false
    }

    private fun lexLeftDelim(): State? {
        pos += leftDelim.length
        val trimSpace = hasLeftTrimMarker(input, pos)
        val afterMarker = if (trimSpace) { TrimMarkerLength } else { 0 }
        if (input.startsWith(LeftComment, pos + afterMarker)) {
            pos += afterMarker
            ignore()
            return State.Comment
        }
        val item = thisItem(ItemType.LeftDelim)
        insideAction = true
        pos += afterMarker
        ignore()
        parenDepth = 0
        return emitItem(item)
    }

    @Suppress("ReturnCount")
    private fun lexComment(): State? {
        pos += LeftComment.length
        val x = input.indexOf(RightComment, pos)
        if (x < 0) {
            return errorf("unclosed comment")
        }
        pos = x + RightComment.length
        val (delim, trimSpace) = atRightDelim()
        if (!delim) {
            return errorf("comment ends before closing delimiter")
        }
        if (trimSpace) {
            pos += TrimMarkerLength
        }
        pos += rightDelim.length
        if (trimSpace) {
            pos += leftTrimLength(input, pos)
        }
        ignore()
        return State.Text
    }

    private fun lexRightDelim(): State? {
        val (_, trimSpace) = atRightDelim()
        if (trimSpace) {
            pos += TrimMarkerLength
            ignore()
        }
        pos += rightDelim.length
        val item = thisItem(ItemType.RightDelim)
        if (trimSpace) {
            pos += leftTrimLength(input, pos)
            ignore()
        }
        insideAction = false
        return emitItem(item)
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount")
    private fun lexInsideAction(): State? {
        val (delim, _) = atRightDelim()
        if (delim) {
            if (parenDepth == 0) {
                return State.RightDelim
            }
            return errorf("unclosed left paren")
        }
        val r = next()
        return when {
            r == Eof -> {
                errorf("unclosed action")
            }
            isSpace(r) -> {
                backup()
                State.Space
            }
            r == '='.code -> {
                emit(ItemType.Assign)
            }
            r == ':'.code -> {
                if (next() != '='.code) { errorf("expected :=") } else { emit(ItemType.Declare) }
            }
            r == '|'.code -> {
                emit(ItemType.Pipe)
            }
            r == '"'.code -> {
                State.Quote
            }
            r == '`'.code -> {
                State.RawQuote
            }
            r == '$'.code -> {
                State.Variable
            }
            r == '\''.code -> {
                State.Char
            }
            r == '.'.code && pos < input.length && input[pos] !in '0'..'9' -> {
                State.Field
            }
            r == '.'.code || r == '+'.code || r == '-'.code || r in '0'.code..'9'.code -> {
                backup()
                State.Number
            }
            isAlphaNumeric(r) -> {
                backup()
                State.Identifier
            }
            else -> {
                lexPunctuation(r)
            }
        }
    }

    @Suppress("MagicNumber")
    private fun lexPunctuation(r: Int): State? = when {
        r == '('.code -> {
            parenDepth++
            emit(ItemType.LeftParen)
        }
        r == ')'.code -> {
            parenDepth--
            if (parenDepth < 0) { errorf("unexpected right paren") } else { emit(ItemType.RightParen) }
        }
        r in PrintableAscii -> {
            emit(ItemType.Char)
        }
        else -> {
            errorf("unrecognized character in action: U+${r.toString(HexRadix).uppercase().padStart(4, '0')}")
        }
    }

    private fun lexSpace(): State? {
        var numSpaces = 0
        while (isSpace(peek())) {
            next()
            numSpaces++
        }
        if (hasRightTrimMarker(input, pos - 1) && input.startsWith(rightDelim, pos - 1 + TrimMarkerLength)) {
            backup()
            if (numSpaces == 1) {
                return State.RightDelim
            }
        }
        return emit(ItemType.Space)
    }

    private fun lexIdentifier(): State? {
        while (isAlphaNumeric(next())) {
            // absorb
        }
        backup()
        val word = input.substring(start, pos)
        if (!atTerminator()) {
            return errorf("bad character ${describe(peek())}")
        }
        val keyword = Keywords[word]
        return when {
            keyword != null -> {
                emit(keyword)
            }
            word[0] == '.' -> {
                emit(ItemType.Field)
            }
            word == "true" || word == "false" -> {
                emit(ItemType.Bool)
            }
            else -> {
                emit(ItemType.Identifier)
            }
        }
    }

    private fun lexFieldOrVariable(type: ItemType): State? {
        if (atTerminator()) {
            return emit(if (type == ItemType.Variable) { ItemType.Variable } else ItemType.Dot)
        }
        while (isAlphaNumeric(next())) {
            // absorb
        }
        backup()
        if (!atTerminator()) {
            return errorf("bad character ${describe(peek())}")
        }
        return emit(type)
    }

    @Suppress("ReturnCount")
    private fun atTerminator(): Boolean {
        val r = peek()
        if (isSpace(r) || r == Eof) {
            return true
        }
        if (r.toChar() in ".,|:()") {
            return true
        }
        return input.startsWith(rightDelim, pos)
    }

    @Suppress("ReturnCount")
    private fun lexQuoted(quote: Char, type: ItemType, error: String): State? {
        while (true) {
            when (next()) {
                '\\'.code -> {
                    val r = next()
                    if (r == Eof || r == '\n'.code) {
                        return errorf(error)
                    }
                }
                Eof, '\n'.code -> {
                    return errorf(error)
                }
                quote.code -> {
                    return emit(type)
                }
            }
        }
    }

    private fun lexRawQuote(): State? {
        while (true) {
            when (next()) {
                Eof -> {
                    return errorf("unterminated raw quoted string")
                }
                '`'.code -> {
                    return emit(ItemType.RawString)
                }
            }
        }
    }

    @Suppress("ReturnCount")
    private fun lexNumber(): State? {
        if (!scanNumber()) {
            return errorf("bad number syntax: \"${input.substring(start, minOf(pos, input.length))}\"")
        }
        val sign = peek()
        if (sign == '+'.code || sign == '-'.code) {
            if (!scanNumber() || input[pos - 1] != 'i') {
                return errorf("bad number syntax: \"${input.substring(start, minOf(pos, input.length))}\"")
            }
            return emit(ItemType.Complex)
        }
        return emit(ItemType.Number)
    }

    private fun scanNumber(): Boolean {
        accept("+-")
        var digits = DecimalDigits
        if (accept("0")) {
            digits = when {
                accept("xX") -> {
                    HexDigits
                }
                accept("oO") -> {
                    "01234567_"
                }
                accept("bB") -> {
                    "01_"
                }
                else -> {
                    digits
                }
            }
        }
        acceptRun(digits)
        if (accept(".")) {
            acceptRun(digits)
        }
        if (digits == DecimalDigits && accept("eE")) {
            accept("+-")
            acceptRun(DecimalDigits)
        }
        if (digits == HexDigits && accept("pP")) {
            accept("+-")
            acceptRun(DecimalDigits)
        }
        accept("i")
        if (isAlphaNumeric(peek())) {
            next()
            return false
        }
        return true
    }

    override fun toString(): String = "Lexer($name)"

    companion object {
        const val Eof = -1
        private const val TrimMarkerLength = 2
        private const val LeftComment = "/*"
        private const val RightComment = "*/"
        private const val DecimalDigits = "0123456789_"
        private const val HexDigits = "0123456789abcdefABCDEF_"
        private const val HexRadix = 16
        private val PrintableAscii = 0x20..0x7e

        private val Keywords = mapOf(
            "." to ItemType.Dot,
            "block" to ItemType.Block,
            "break" to ItemType.Break,
            "continue" to ItemType.Continue,
            "define" to ItemType.Define,
            "else" to ItemType.Else,
            "end" to ItemType.End,
            "if" to ItemType.If,
            "range" to ItemType.Range,
            "nil" to ItemType.Nil,
            "template" to ItemType.Template,
            "with" to ItemType.With,
        )

        fun isSpace(r: Int): Boolean = r == ' '.code || r == '\t'.code || r == '\r'.code || r == '\n'.code

        fun isAlphaNumeric(r: Int): Boolean = r != Eof && (r == '_'.code || r.toChar().isLetterOrDigit())

        private fun describe(r: Int): String = if (r == Eof) { "EOF" } else { "'${r.toChar()}'" }

        private fun hasLeftTrimMarker(s: String, at: Int): Boolean =
            s.length >= at + 2 && s[at] == '-' && isSpace(s[at + 1].code)

        private fun hasRightTrimMarker(s: String, at: Int): Boolean =
            at >= 0 && s.length >= at + 2 && isSpace(s[at].code) && s[at + 1] == '-'

        private fun rightTrimLength(s: String): Int = s.length - s.trimEnd { isSpace(it.code) }.length

        private fun leftTrimLength(s: String, from: Int): Int {
            var i = from
            while (i < s.length && isSpace(s[i].code)) {
                i++
            }
            return i - from
        }
    }
}
