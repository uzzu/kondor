// Ported from goldmark; detekt's size and style rules are relaxed so that the code can follow the original line by line.
@file:Suppress(
    "ReturnCount",
    "CyclomaticComplexMethod",
    "NestedBlockDepth",
    "ComplexCondition",
    "MagicNumber",
    "UnnecessaryParentheses",
    "LoopWithTooManyJumpStatements",
    "UnconditionalJumpStatementInLoop",
)

package co.uzzu.kondor.markup.kondormark

private fun isAttributeNameStart(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c == ':'

private fun isAttributeNameChar(c: Char) =
    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == ':' || c == '.' || c == '-'

/** Parses `{#id .class key=value}` at the reader's position, as goldmark's parser.ParseAttributes does. */
internal fun parseAttributes(reader: Reader): List<Attribute>? {
    val savedLine = reader.line
    val savedPosition = reader.pos
    reader.skipSpaces()
    if (reader.peek() != '{') {
        reader.setPosition(savedLine, savedPosition)
        return null
    }
    reader.advance(1)
    val attrs = mutableListOf<Attribute>()
    while (true) {
        if (reader.peek() == '}') {
            reader.advance(1)
            return attrs
        }
        val attr = parseAttribute(reader)
        if (attr == null) {
            reader.setPosition(savedLine, savedPosition)
            return null
        }
        val classIndex = attrs.indexOfFirst { it.name == "class" }
        if (attr.name == "class" && classIndex >= 0) {
            attrs[classIndex] = Attribute("class", "${attrs[classIndex].value} ${attr.value}")
        } else {
            attrs.add(attr)
        }
        reader.skipSpaces()
        if (reader.peek() == ',') {
            reader.advance(1)
            reader.skipSpaces()
        }
    }
}

private fun parseAttribute(reader: Reader): Attribute? {
    reader.skipSpaces()
    val c = reader.peek()
    if (c == '#' || c == '.') {
        reader.advance(1)
        val line = reader.peekLine().orEmpty()
        var i = 0
        while (i < line.length && !isSpace(line[i]) &&
            (!isPunct(line[i]) || line[i] == '_' || line[i] == '-' || line[i] == ':' || line[i] == '.')
        ) {
            i++
        }
        reader.advance(i)
        return Attribute(if (c == '#') { "id" } else { "class" }, line.substring(0, i))
    }
    val line = reader.peekLine()
    if (line.isNullOrEmpty() || !isAttributeNameStart(line[0])) {
        return null
    }
    var i = 0
    while (i < line.length && isAttributeNameChar(line[i])) {
        i++
    }
    val name = line.substring(0, i)
    reader.advance(i)
    reader.skipSpaces()
    if (reader.peek() != '=') {
        return null
    }
    reader.advance(1)
    reader.skipSpaces()
    val value = parseAttributeValue(reader) ?: return null
    if (name == "class" && value.value !is String) {
        return null
    }
    return Attribute(name, value.value)
}

private data class Value(val value: Any?)

private fun parseAttributeValue(reader: Reader): Value? {
    reader.skipSpaces()
    return when (val c = reader.peek()) {
        Eof -> { null }
        '{' -> { parseAttributes(reader)?.let { Value(it) } }
        '[' -> { parseAttributeArray(reader)?.let { Value(it) } }
        '"' -> { parseAttributeString(reader)?.let { Value(it) } }
        else -> {
            if (c == '-' || c == '+' || isNumeric(c)) {
                parseAttributeNumber(reader)?.let { Value(it) }
            } else {
                parseAttributeOthers(reader)
            }
        }
    }
}

private fun parseAttributeArray(reader: Reader): List<Any?>? {
    reader.advance(1)
    val ret = mutableListOf<Any?>()
    var i = 0
    while (true) {
        val c = reader.peek()
        var comma = false
        if (i != 0 && c == ',') {
            reader.advance(1)
            comma = true
        }
        if (c == ']') {
            if (!comma) {
                reader.advance(1)
                return ret
            }
            return null
        }
        reader.skipSpaces()
        val value = parseAttributeValue(reader) ?: return null
        ret.add(value.value)
        reader.skipSpaces()
        i++
    }
}

private fun parseAttributeString(reader: Reader): String? {
    reader.advance(1)
    val line = reader.peekLine().orEmpty()
    val sb = StringBuilder()
    var i = 0
    while (i < line.length) {
        val c = line[i]
        if (c == '\\' && i != line.length - 1) {
            val n = line[i + 1]
            val escaped = when (n) {
                '"', '/', '\\' -> { n.toString() }
                'b' -> { "\b" }
                'f' -> { "\u000c" }
                'n' -> { "\n" }
                'r' -> { "\r" }
                't' -> { "\t" }
                else -> { null }
            }
            if (escaped != null) {
                sb.append(escaped)
                i += 2
            } else {
                sb.append('\\')
                i++
            }
            continue
        }
        if (c == '"') {
            reader.advance(i + 1)
            return sb.toString()
        }
        sb.append(c)
        i++
    }
    return null
}

private fun scanAttributeDecimal(reader: Reader, sb: StringBuilder) {
    while (true) {
        val c = reader.peek()
        if (!isNumeric(c)) {
            return
        }
        sb.append(c)
        reader.advance(1)
    }
}

private fun parseAttributeNumber(reader: Reader): Double? {
    var sign = 1
    var c = reader.peek()
    if (c == '-') {
        sign = -1
        reader.advance(1)
    } else if (c == '+') {
        reader.advance(1)
    }
    val sb = StringBuilder()
    if (!isNumeric(reader.peek())) {
        return null
    }
    scanAttributeDecimal(reader, sb)
    c = reader.peek()
    if (c == '.') {
        sb.append(c)
        reader.advance(1)
        scanAttributeDecimal(reader, sb)
    }
    c = reader.peek()
    if (c == 'e' || c == 'E') {
        sb.append(c)
        reader.advance(1)
        c = reader.peek()
        if (c == '-' || c == '+') {
            sb.append(c)
            reader.advance(1)
        }
        scanAttributeDecimal(reader, sb)
    }
    val f = sb.toString().toDoubleOrNull() ?: return null
    return sign * f
}

private fun parseAttributeOthers(reader: Reader): Value? {
    val line = reader.peekLine().orEmpty()
    if (line.isEmpty() || !isAttributeNameStart(line[0])) {
        return null
    }
    var i = 0
    while (i < line.length && isAttributeNameChar(line[i])) {
        i++
    }
    val value = line.substring(0, i)
    reader.advance(i)
    return when (value) {
        "true" -> { Value(true) }
        "false" -> { Value(false) }
        "null" -> { Value(null) }
        else -> { Value(value) }
    }
}
