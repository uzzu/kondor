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

/** Returned by [Reader.peek] past the end of the input. Like goldmark's 0xff byte, it never occurs in text. */
internal const val Eof: Char = '￿'

private const val InvalidValue = -1

/**
 * A range of the source. [padding] is a number of virtual spaces in front of it, left over from a tab
 * that was only partly consumed as indentation. Offsets are char indices, where goldmark uses byte indices.
 */
internal data class Segment(
    val start: Int,
    val stop: Int,
    val padding: Int = 0,
    val forceNewline: Boolean = false,
) {
    val len: Int get() = stop - start + padding

    val isEmpty: Boolean get() = start >= stop && padding == 0

    fun value(source: String): String {
        val text = source.substring(start, stop)
        if (padding == 0 && !forceNewline) {
            return text
        }
        val sb = StringBuilder(padding + text.length + 1)
        repeat(padding) { sb.append(' ') }
        sb.append(text)
        if (forceNewline && sb.isNotEmpty() && sb[sb.length - 1] != '\n') {
            sb.append('\n')
        }
        return sb.toString()
    }

    fun between(other: Segment): Segment {
        check(stop == other.stop) { "invalid state" }
        return Segment(start, other.start, padding - other.padding)
    }

    fun trimRightSpace(source: String): Segment {
        val l = trimRightSpaceLength(source, start, stop)
        if (l == stop - start) {
            return Segment(start, start)
        }
        return Segment(start, stop - l, padding)
    }

    fun trimLeftSpace(source: String): Segment = Segment(start + trimLeftSpaceLength(source, start, stop), stop)

    fun trimLeftSpaceWidth(width: Int, source: String): Segment {
        var w = width
        var p = padding
        while (w > 0 && p != 0) {
            p--
            w--
        }
        if (w == 0) {
            return Segment(start, stop, p)
        }
        var s = start
        for (i in start until stop) {
            val c = source[i]
            if (s >= stop - 1 || w <= 0) {
                break
            }
            if (c == ' ') {
                w--
            } else if (c == '\t') {
                w -= TabSize
            } else {
                break
            }
            s++
        }
        if (w < 0) {
            p = -w
        }
        return Segment(s, stop, p)
    }

    fun withStart(v: Int): Segment = Segment(v, stop, padding)

    fun withStop(v: Int): Segment = Segment(start, v, padding)

    fun concatPadding(sb: StringBuilder) {
        repeat(padding) { sb.append(' ') }
    }
}

/** A list of [Segment]s, usually the lines of a block. Shared by reference, as in goldmark. */
internal class Segments {
    private var values = mutableListOf<Segment>()

    val len: Int get() = values.size

    fun append(s: Segment) {
        values.add(s)
    }

    fun appendAll(s: List<Segment>) {
        values.addAll(s)
    }

    fun at(i: Int): Segment = values[i]

    fun set(i: Int, v: Segment) {
        values[i] = v
    }

    fun setSliced(lo: Int, hi: Int) {
        values = values.subList(lo, hi).toMutableList()
    }

    fun sliced(lo: Int, hi: Int): List<Segment> = values.subList(lo, hi).toList()

    fun clear() {
        values = mutableListOf()
    }

    fun unshift(v: Segment) {
        values.add(0, v)
    }

    fun value(source: String): String = buildString {
        values.forEach { append(it.value(source)) }
    }
}

internal data class FindClosureOptions(
    val codeSpan: Boolean = false,
    val nesting: Boolean = false,
    val newline: Boolean = false,
    val advance: Boolean = false,
)

internal data class BlankLines(val lines: Int, val ok: Boolean)

/** Reads a source line by line. Mirrors goldmark's text.Reader. */
internal interface Reader {
    val source: String

    /** Zero-based line number. */
    val line: Int

    /** The rest of the current line. */
    val pos: Segment

    fun resetPosition()

    fun peek(): Char

    /** The rest of the current line, or `null` at the end of the input. */
    fun peekLine(): String?

    /** The code point before the current position. */
    fun precedingCharacter(): Int

    fun value(seg: Segment): String

    fun lineOffset(): Int

    fun setPosition(line: Int, pos: Segment)

    fun setPadding(v: Int)

    fun advance(n: Int)

    fun advanceAndSetPadding(n: Int, padding: Int) {
        advance(n)
        if (padding > pos.padding) {
            setPadding(padding)
        }
    }

    fun advanceLine()

    /** Moves to the end of the line: onto its newline if it has one, else past its last character. */
    fun advanceToEol()

    /** Skips spaces, also over line ends, and returns how many were skipped. */
    fun skipSpaces(): Int {
        var chars = 0
        while (true) {
            val l = peekLine() ?: return chars
            for (c in l) {
                if (isSpace(c)) {
                    chars++
                    advance(1)
                    continue
                }
                return chars
            }
        }
    }

    fun skipBlankLines(): BlankLines {
        var lines = 0
        while (true) {
            val l = peekLine() ?: return BlankLines(lines, false)
            if (isBlank(l)) {
                lines++
                advanceLine()
            } else {
                return BlankLines(lines, true)
            }
        }
    }

    /** Advances over a match of [regex] (which must start with `^`) at the current position. */
    fun match(regex: Regex): Boolean {
        val oldLine = line
        val oldPos = pos
        val rest = StringBuilder()
        while (true) {
            rest.append(peekLine() ?: break)
            advanceLine()
        }
        setPosition(oldLine, oldPos)
        val m = regex.find(rest) ?: return false
        advance(m.range.last + 1 - m.range.first)
        return true
    }

    fun findClosure(opener: Char, closer: Char, options: FindClosureOptions): Segments? {
        var opened = 1
        var codeSpanOpener = 0
        var closed = false
        val orgLine = line
        val orgPos = pos
        var ret: Segments? = null
        outer@ while (true) {
            val bs = peekLine() ?: break
            val seg = pos
            var i = 0
            while (i < bs.length) {
                val c = bs[i]
                if (options.codeSpan && codeSpanOpener != 0 && c == '`') {
                    var codeSpanCloser = 0
                    while (i < bs.length) {
                        if (bs[i] == '`') {
                            codeSpanCloser++
                        } else {
                            i--
                            break
                        }
                        i++
                    }
                    if (codeSpanCloser == codeSpanOpener) {
                        codeSpanOpener = 0
                    }
                } else if (codeSpanOpener == 0 && c == '\\' && i < bs.length - 1 && isPunct(bs[i + 1])) {
                    i += 2
                    continue
                } else if (options.codeSpan && codeSpanOpener == 0 && c == '`') {
                    while (i < bs.length) {
                        if (bs[i] == '`') {
                            codeSpanOpener++
                        } else {
                            i--
                            break
                        }
                        i++
                    }
                } else if ((options.codeSpan && codeSpanOpener == 0) || !options.codeSpan) {
                    if (c == closer) {
                        opened--
                        if (opened == 0) {
                            val r = ret ?: Segments().also { ret = it }
                            r.append(seg.withStop(seg.start + i))
                            advance(i + 1)
                            closed = true
                            break@outer
                        }
                    } else if (c == opener) {
                        if (!options.nesting) {
                            break@outer
                        }
                        opened++
                    }
                }
                i++
            }
            if (!options.newline) {
                break
            }
            advanceLine()
            val r = ret ?: Segments().also { ret = it }
            r.append(seg)
        }
        if (!options.advance) {
            setPosition(orgLine, orgPos)
        }
        return if (closed) { ret } else { null }
    }
}

private fun lineOffsetOf(source: String, head: Int, pos: Segment): Int {
    var v = 0
    for (i in head until pos.start) {
        if (source[i] == '\t') {
            v += tabWidth(v)
        } else {
            v++
        }
    }
    return v - pos.padding
}

private fun codePointBefore(source: String, index: Int): Int {
    val c = source[index]
    if (c.isLowSurrogate() && index > 0 && source[index - 1].isHighSurrogate()) {
        return toCodePoint(source[index - 1], c)
    }
    return c.code
}

/** Reads the whole source. */
internal class SourceReader(override val source: String) : Reader {
    private val sourceLength = source.length
    override var line: Int = -1
        private set
    override var pos: Segment = Segment(0, 0)
        private set
    private var peekedLine: String? = null
    private var head = 0
    private var lineOffset = -1

    init {
        resetPosition()
    }

    override fun resetPosition() {
        line = -1
        head = 0
        lineOffset = -1
        pos = Segment(0, 0)
        advanceLine()
    }

    override fun value(seg: Segment): String = seg.value(source)

    override fun peek(): Char {
        if (pos.start in 0 until sourceLength) {
            if (pos.padding != 0) {
                return ' '
            }
            return source[pos.start]
        }
        return Eof
    }

    override fun peekLine(): String? {
        if (pos.start in 0 until sourceLength) {
            return peekedLine ?: pos.value(source).also { peekedLine = it }
        }
        return null
    }

    override fun lineOffset(): Int {
        if (lineOffset < 0) {
            lineOffset = lineOffsetOf(source, head, pos)
        }
        return lineOffset
    }

    override fun precedingCharacter(): Int {
        if (pos.start <= 0) {
            return if (pos.padding != 0) { ' '.code } else { '\n'.code }
        }
        return codePointBefore(source, pos.start - 1)
    }

    override fun advance(n: Int) {
        lineOffset = -1
        val peeked = peekedLine
        if (peeked != null && n < peeked.length && pos.padding == 0) {
            pos = pos.copy(start = pos.start + n)
            peekedLine = null
            return
        }
        peekedLine = null
        var k = n
        while (k > 0 && pos.start < sourceLength) {
            if (pos.padding != 0) {
                pos = pos.copy(padding = pos.padding - 1)
            } else if (source[pos.start] == '\n') {
                advanceLine()
            } else {
                pos = pos.copy(start = pos.start + 1)
            }
            k--
        }
    }

    override fun advanceToEol() {
        if (pos.start >= sourceLength) {
            return
        }
        lineOffset = -1
        var i = -1
        val peeked = peekedLine
        if (peeked != null) {
            pos = pos.copy(start = pos.start + peeked.length - pos.padding - 1)
            if (source[pos.start] == '\n') {
                i = 0
            }
        }
        if (i == -1) {
            i = source.indexOf('\n', pos.start).let { if (it < 0) { -1 } else { it - pos.start } }
        }
        peekedLine = null
        pos = if (i != -1) { pos.copy(start = pos.start + i) } else { pos.copy(start = sourceLength) }
        pos = pos.copy(padding = 0)
    }

    override fun advanceLine() {
        lineOffset = -1
        peekedLine = null
        val start = pos.stop
        head = start
        if (start < 0) {
            pos = pos.copy(start = start)
            return
        }
        var stop = sourceLength
        var i = start
        while (i < sourceLength) {
            if (source[i] == '\n') {
                stop = i + 1
                break
            }
            i++
        }
        line++
        pos = Segment(start, stop, 0, pos.forceNewline)
    }

    // Like goldmark, these keep the cached line; callers peek again only after advancing.
    override fun setPosition(line: Int, pos: Segment) {
        lineOffset = -1
        this.line = line
        this.pos = pos
    }

    override fun setPadding(v: Int) {
        pos = pos.copy(padding = v)
    }
}

/** Reads the lines of a block, given as segments of the source. */
internal class BlockReader(override val source: String, segments: Segments?) : Reader {
    private var segments = Segments()
    private var segmentsLength = 0
    override var line: Int = -1
        private set
    override var pos: Segment = Segment(InvalidValue, InvalidValue)
        private set
    private var head = 0
    private var last = 0
    private var lineOffset = -1

    init {
        if (segments != null) {
            reset(segments)
        }
    }

    fun reset(segments: Segments) {
        this.segments = segments
        segmentsLength = segments.len
        resetPosition()
    }

    override fun resetPosition() {
        line = -1
        head = 0
        last = 0
        lineOffset = -1
        pos = Segment(InvalidValue, InvalidValue)
        if (segmentsLength > 0) {
            last = segments.at(segmentsLength - 1).stop
        }
        advanceLine()
    }

    override fun value(seg: Segment): String {
        var l = segmentsLength - 1
        val sb = StringBuilder(maxOf(0, seg.stop - seg.start + 1))
        while (l >= 0) {
            if (seg.start >= segments.at(l).start) {
                break
            }
            l--
        }
        var i = seg.start
        while (l < segmentsLength) {
            val s = segments.at(l)
            if (i < 0) {
                i = s.start
            }
            s.concatPadding(sb)
            while (i < seg.stop && i < s.stop) {
                sb.append(source[i])
                i++
            }
            i = -1
            if (s.stop > seg.stop) {
                break
            }
            l++
        }
        return sb.toString()
    }

    override fun precedingCharacter(): Int {
        if (pos.padding != 0) {
            return ' '.code
        }
        if (segments.len < 1) {
            return '\n'.code
        }
        val first = segments.at(0)
        if (line == 0 && pos.start <= first.start) {
            return '\n'.code
        }
        val i = pos.start - 1
        if (i < 0 || i >= source.length) {
            return '\n'.code
        }
        return codePointBefore(source, i)
    }

    override fun lineOffset(): Int {
        if (lineOffset < 0) {
            lineOffset = lineOffsetOf(source, head, pos)
        }
        return lineOffset
    }

    override fun peek(): Char {
        if (line < segmentsLength && pos.start >= 0 && pos.start < last) {
            if (pos.padding != 0) {
                return ' '
            }
            return source[pos.start]
        }
        return Eof
    }

    override fun peekLine(): String? {
        if (line < segmentsLength && pos.start >= 0 && pos.start < last) {
            return pos.value(source)
        }
        return null
    }

    override fun advance(n: Int) {
        lineOffset = -1
        if (n < pos.stop - pos.start && pos.padding == 0) {
            pos = pos.copy(start = pos.start + n)
            return
        }
        var k = n
        while (k > 0) {
            if (pos.padding != 0) {
                pos = pos.copy(padding = pos.padding - 1)
            } else if (pos.start >= pos.stop - 1 && pos.stop < last) {
                advanceLine()
            } else {
                pos = pos.copy(start = pos.start + 1)
            }
            k--
        }
    }

    override fun advanceToEol() {
        lineOffset = -1
        val c = source[pos.stop - 1]
        pos = if (c == '\n') { pos.copy(start = pos.stop - 1, padding = 0) } else { pos.copy(start = pos.stop, padding = 0) }
    }

    override fun advanceLine() {
        setPosition(line + 1, Segment(InvalidValue, InvalidValue))
        head = pos.start
    }

    override fun setPosition(line: Int, pos: Segment) {
        lineOffset = -1
        this.line = line
        if (pos.start == InvalidValue) {
            if (line < segmentsLength) {
                val s = segments.at(line)
                head = s.start
                this.pos = s
            }
        } else {
            this.pos = pos
            if (line < segmentsLength) {
                head = segments.at(line).start
            }
        }
    }

    override fun setPadding(v: Int) {
        lineOffset = -1
        pos = pos.copy(padding = v)
    }
}
