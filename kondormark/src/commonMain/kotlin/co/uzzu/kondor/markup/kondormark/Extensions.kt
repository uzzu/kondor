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

// The goldmark extensions Hugo enables by default: table, strikethrough, linkify, task list,
// typographer, definition list and footnote.

@Suppress("UseDataClass") // Identity matters: goldmark compares these by pointer.
internal class EscapedPipeCell(val cell: TableCell, val pos: MutableList<Int>) {
    var transformed = false
}

private val TableDelimLeft = Regex("^\\s*:-+\\s*$")
private val TableDelimRight = Regex("^\\s*-+:\\s*$")
private val TableDelimCenter = Regex("^\\s*:-+:\\s*$")
private val TableDelimNone = Regex("^\\s*-+\\s*$")

private fun isTableDelim(bs: String): Boolean {
    if (indentWidth(bs, 0).width > 3) {
        return false
    }
    return bs.all { isSpace(it) || it == '-' || it == '|' || it == ':' }
}

internal object TableParagraphTransformer : ParagraphTransformer {
    override fun transform(node: Paragraph, reader: Reader, pc: Context) {
        val lines = node.lines
        if (lines.len < 2) {
            return
        }
        var i = 1
        while (i < lines.len) {
            val alignments = parseDelimiter(lines.at(i), reader)
            if (alignments == null) {
                i++
                continue
            }
            val header = parseRow(lines.at(i - 1), alignments, true, reader, pc)
            if (header.childCount != alignments.size) {
                return
            }
            val table = Table()
            table.alignments = alignments
            val tableHeader = TableHeader()
            var c = header.firstChild
            while (c != null) {
                val next = c.nextSibling
                tableHeader.appendChild(c)
                c = next
            }
            table.appendChild(tableHeader)
            for (j in i + 1 until lines.len) {
                table.appendChild(parseRow(lines.at(j), alignments, false, reader, pc))
            }
            node.lines.setSliced(0, i - 1)
            val parent = checkNotNull(node.parent)
            parent.insertAfter(node, table)
            if (node.lines.len == 0) {
                parent.removeChild(node)
            } else {
                val last = node.lines.at(i - 2)
                node.lines.set(i - 2, last.copy(stop = last.stop - 1))
            }
            i++
        }
    }

    private fun parseRow(
        initial: Segment,
        alignments: List<Alignment>,
        isHeader: Boolean,
        reader: Reader,
        pc: Context,
    ): TableRow {
        val source = reader.source
        val segment = initial.trimLeftSpace(source).trimRightSpace(source)
        val line = segment.value(source)
        var pos = 0
        var limit = line.length
        val row = TableRow()
        if (line.isNotEmpty() && line[pos] == '|') {
            pos++
        }
        if (line.isNotEmpty() && line[limit - 1] == '|') {
            limit--
        }
        var i = 0
        while (pos < limit) {
            var alignment = Alignment.None
            if (i >= alignments.size) {
                if (!isHeader) {
                    return row
                }
            } else {
                alignment = alignments[i]
            }
            var escapedCell: EscapedPipeCell? = null
            val node = TableCell()
            node.alignment = alignment
            var hasBacktick = false
            var closure = pos
            while (closure < limit) {
                if (line[closure] == '`') {
                    hasBacktick = true
                }
                if (line[closure] == '|') {
                    if (closure == 0 || line[closure - 1] != '\\') {
                        break
                    } else if (hasBacktick) {
                        val cell = escapedCell ?: EscapedPipeCell(node, mutableListOf()).also {
                            escapedCell = it
                            pc.escapedPipeCells.add(it)
                        }
                        cell.pos.add(segment.start + closure - 1)
                    }
                }
                closure++
            }
            val seg = Segment(segment.start + pos, segment.start + closure).trimLeftSpace(source).trimRightSpace(source)
            node.lines.append(seg)
            row.appendChild(node)
            pos = closure + 1
            i++
        }
        while (i < alignments.size) {
            row.appendChild(TableCell())
            i++
        }
        return row
    }

    private fun parseDelimiter(segment: Segment, reader: Reader): List<Alignment>? {
        val line = segment.value(reader.source)
        if (!isTableDelim(line)) {
            return null
        }
        var cols = line.split('|')
        if (isBlank(cols[0])) {
            cols = cols.subList(1, cols.size)
        }
        if (cols.isNotEmpty() && isBlank(cols[cols.size - 1])) {
            cols = cols.subList(0, cols.size - 1)
        }
        return buildList {
            for (col in cols) {
                add(
                    when {
                        TableDelimLeft.containsMatchIn(col) -> { Alignment.Left }
                        TableDelimRight.containsMatchIn(col) -> { Alignment.Right }
                        TableDelimCenter.containsMatchIn(col) -> { Alignment.Center }
                        TableDelimNone.containsMatchIn(col) -> { Alignment.None }
                        else -> { return null }
                    },
                )
            }
        }
    }
}

/** Splits code spans in table cells at escaped pipes, as goldmark's table AST transformer does. */
internal object TableAstTransformer : AstTransformer {
    override fun transform(node: Document, reader: Reader, pc: Context) {
        if (pc.escapedPipeCells.isEmpty()) {
            return
        }
        val lst = pc.escapedPipeCells.toList()
        pc.escapedPipeCells.clear()
        for (v in lst) {
            if (v.transformed) {
                continue
            }
            walk(v.cell) { n, entering ->
                if (entering && n is CodeSpan) {
                    splitCodeSpan(n, lst)
                }
                WalkStatus.Continue
            }
        }
    }

    private fun splitCodeSpan(n: CodeSpan, lst: List<EscapedPipeCell>) {
        var c = n.firstChild
        while (c != null) {
            val next = c.nextSibling
            if (c !is TextNode) {
                c = next
                continue
            }
            val parent = checkNotNull(c.parent)
            val ts = c.segment
            var cur: TextNode = c
            for (v in lst) {
                for (pos in v.pos) {
                    if (ts.start <= pos && pos < ts.stop) {
                        val segment = cur.segment
                        val n1 = TextNode.raw(segment.withStop(pos))
                        val n2 = TextNode.raw(segment.withStart(pos + 1))
                        parent.insertAfter(cur, n1)
                        parent.insertAfter(n1, n2)
                        parent.removeChild(cur)
                        cur = n2
                        v.transformed = true
                    }
                }
            }
            c = next
        }
    }
}

private object StrikethroughDelimiterProcessor : DelimiterProcessor {
    override fun isDelimiter(c: Char): Boolean = c == '~'

    override fun canOpenCloser(opener: Delimiter, closer: Delimiter): Boolean = opener.char == closer.char

    override fun onMatch(consumes: Int): Node = Strikethrough()
}

internal object StrikethroughParser : InlineParser {
    override val triggers = "~"

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val before = block.precedingCharacter()
        val line = block.peekLine() ?: return null
        val segment = block.pos
        val node = scanDelimiter(line, before, 1, StrikethroughDelimiterProcessor) ?: return null
        if (node.originalLength > 2 || before == '~'.code) {
            return null
        }
        node.segment = segment.withStop(segment.start + node.originalLength)
        block.advance(node.originalLength)
        pc.pushDelimiter(node)
        return node
    }
}

private val TaskList = Regex("""^\[([\t\n\u000c\r xX])\]\s*""")

internal object TaskCheckBoxParser : InlineParser {
    override val triggers = "["

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val grand = parent.parent ?: return null
        if (grand.firstChild !== parent || parent.hasChildren || grand !is ListItem) {
            return null
        }
        val line = block.peekLine() ?: return null
        val m = TaskList.find(line) ?: return null
        val value = checkNotNull(m.groups[1]).value[0]
        block.advance(m.range.last + 1)
        return TaskCheckBox(value == 'x' || value == 'X')
    }
}

private const val UrlTail = """[-a-zA-Z0-9@:%_+.~#$!?&/=\(\);,'">\^{}\[\]`]*"""
private val WwwUrl = Regex(
    """^www\.[-a-zA-Z0-9@:%._\+~#=]{1,256}\.[a-z]+(?:[/#?][-a-zA-Z0-9@:%_\+.~#!?&/=\(\);,'">\^{}\[\]`]*)?""",
)
private val ProtocolUrl = Regex("""^(?:http|https|ftp)://[-a-zA-Z0-9@:%._\+~#=]{1,256}\.[a-z]+(?::\d+)?(?:[/#?]$UrlTail)?""")

internal object LinkifyParser : InlineParser {
    override val triggers = " *_~("

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        if (pc.isInLinkLabel) {
            return null
        }
        val full = block.peekLine() ?: return null
        val segment = block.pos
        var consumes = 0
        var start = segment.start
        var line = full
        val c = line[0]
        if (c == ' ' || c == '*' || c == '_' || c == '~' || c == '(') {
            consumes++
            start++
            line = line.substring(1)
        }
        var m: IntArray? = null
        var protocol: String? = null
        var typ = AutoLinkType.Url
        if (line.startsWith("http:") || line.startsWith("https:") || line.startsWith("ftp:")) {
            m = ProtocolUrl.find(line)?.let { intArrayOf(it.range.first, it.range.last + 1) }
        }
        if (m == null && line.startsWith("www.")) {
            m = WwwUrl.find(line)?.let { intArrayOf(it.range.first, it.range.last + 1) }
            protocol = "http"
        }
        if (m != null && m[0] != 0) {
            m = null
        }
        if (m == null) {
            if (line.isNotEmpty() && isPunct(line[0])) {
                return null
            }
            typ = AutoLinkType.Email
            val stop = findEmailIndex(line, 0)
            if (stop < 0) {
                return null
            }
            val at = line.indexOf('@')
            m = intArrayOf(0, stop, at, stop - 1)
            if (line.substring(m[2], m[3]).indexOf('.') < 0) {
                return null
            }
            if (line[m[1] - 1] == '.') {
                m[1]--
            }
            if (m[1] < line.length) {
                val nextChar = line[m[1]]
                if (nextChar == '-' || nextChar == '_') {
                    return null
                }
            }
        }
        if (consumes != 0) {
            mergeOrAppendTextSegment(parent, segment.withStop(segment.start + 1))
        }
        val i = trimLinkEnd(line, m[1])
        consumes += i
        block.advance(consumes)
        val link = AutoLink(typ, TextNode(Segment(start, start + i)))
        link.protocol = protocol
        return link
    }

    /** GFM's trailing punctuation rules: where the link that the match ends at [end] really ends. */
    private fun trimLinkEnd(line: String, end: Int): Int {
        val opening = line.substring(0, end).count { it == '(' }
        var closing = line.substring(0, end).count { it == ')' }
        var i = end
        while (i > 1) {
            when (line[i - 1]) {
                '?', '!', '.', ',', ':', '*', '_', '~' -> {
                    i--
                }
                ')' -> {
                    if (closing <= opening) {
                        return i
                    }
                    closing--
                    i--
                }
                ';' -> {
                    var j = i - 2
                    while (j > 0 && isAlphaNumeric(line[j])) {
                        j--
                    }
                    if (j == i - 2 || line[j] != '&') {
                        return i
                    }
                    i = j
                }
                else -> {
                    return i
                }
            }
        }
        return i
    }
}

/** Hugo's typographer settings, which are goldmark's defaults. */
private object Typography {
    const val LeftSingleQuote = "&lsquo;"
    const val RightSingleQuote = "&rsquo;"
    const val LeftDoubleQuote = "&ldquo;"
    const val RightDoubleQuote = "&rdquo;"
    const val EnDash = "&ndash;"
    const val EmDash = "&mdash;"
    const val Ellipsis = "&hellip;"
    const val LeftAngleQuote = "&laquo;"
    const val RightAngleQuote = "&raquo;"
    const val Apostrophe = "&rsquo;"
}

private object TypographerDelimiterProcessor : DelimiterProcessor {
    override fun isDelimiter(c: Char): Boolean = c == '\'' || c == '"'

    override fun canOpenCloser(opener: Delimiter, closer: Delimiter): Boolean = opener.char == closer.char

    override fun onMatch(consumes: Int): Node = error("typographer delimiters are never matched")
}

/**
 * goldmark's typographer. Its CloseBlock method does not match the parser interface, so goldmark never calls
 * it and the counts of unclosed quotes carry over from one block to the next; this port keeps that.
 */
internal object TypographerParser : InlineParser {
    override val triggers = "'\"-.,<>*["

    private fun code(block: Reader, value: String, advance: Int): Node {
        block.advance(advance)
        return StringNode(value, isCode = true)
    }

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val line = block.peekLine() ?: return null
        val c = line[0]
        if (line.length > 2) {
            if (c == '-') {
                if (line[1] == '-' && line[2] == '-') {
                    return code(block, Typography.EmDash, 3)
                }
            } else if (c == '.') {
                if (line[1] == '.' && line[2] == '.') {
                    return code(block, Typography.Ellipsis, 3)
                }
                return null
            }
        }
        if (line.length > 1) {
            if (c == '<') {
                return if (line[1] == '<') { code(block, Typography.LeftAngleQuote, 2) } else { null }
            } else if (c == '>') {
                return if (line[1] == '>') { code(block, Typography.RightAngleQuote, 2) } else { null }
            } else if (c == '-' && line[1] == '-') {
                return code(block, Typography.EnDash, 2)
            }
        }
        if (c == '\'' || c == '"') {
            val before = block.precedingCharacter()
            val d = scanDelimiter(line, before, 1, TypographerDelimiterProcessor) ?: return null
            if (c == '\'') {
                singleQuote(line, before, d, block, pc)?.let { return it }
            } else {
                doubleQuote(line, before, d, block, pc)?.let { return it }
            }
        }
        return null
    }

    private fun singleQuote(line: String, before: Int, d: Delimiter, block: Reader, pc: Context): Node? {
        if (d.canOpen && !d.canClose && line.length > 3 && isNumeric(line[1]) && isNumeric(line[2]) && line[3] == 's') {
            val after = if (line.length > 4) { toRune(line, 4) } else { ' '.code }
            if (line.length == 3 || isSpaceRune(after) || isPunctRune(after)) {
                return code(block, Typography.Apostrophe, 1)
            }
        }
        if (line.length > 1 && (isUnicodePunct(before) || isUnicodeSpace(before)) &&
            (line[1] == 't' || line[1] == 'e' || line[1] == 'n' || line[1] == 'l')
        ) {
            return code(block, Typography.Apostrophe, 1)
        }
        if (line.length > 1 && (isUnicodeDigit(before) || isUnicodeLetter(before)) && isUnicodeLetter(toRune(line, 1))) {
            return code(block, Typography.Apostrophe, 1)
        }
        if (d.canOpen && !d.canClose) {
            var right = false
            if (line.length > 1 && (line[1] == 's' || line[1] == 'm' || line[1] == 't' || line[1] == 'd') &&
                (line.length < 3 || isPunct(line[2]) || isSpace(line[2]))
            ) {
                right = true
            }
            if (line.length > 2 &&
                (
                    (line[1] == 'v' && line[2] == 'e') ||
                        (line[1] == 'l' && line[2] == 'l') ||
                        (line[1] == 'r' && line[2] == 'e')
                    ) &&
                (line.length < 4 || isPunct(line[3]) || isSpace(line[3]))
            ) {
                right = true
            }
            if (!right) {
                pc.unclosedSingle++
            }
            return code(block, if (right) { Typography.RightSingleQuote } else { Typography.LeftSingleQuote }, 1)
        }
        // Go's precedence: (len > 1 && IsSpace) || (IsPunct && (len > 2 && !IsDigit)).
        if ((line.length > 1 && isUnicodeSpace(toRune(line, 0))) ||
            (isUnicodePunct(toRune(line, 0)) && (line.length > 2 && !isUnicodeDigit(toRune(line, 1))))
        ) {
            return code(block, Typography.RightSingleQuote, 1)
        }
        if (pc.unclosedSingle > 0) {
            val isClose = d.canClose && !d.canOpen
            val maybeClose = d.canClose && d.canOpen && line.length > 1 && isUnicodePunct(toRune(line, 1)) &&
                (line.length == 2 || (line.length > 2 && isPunct(line[2])) || isSpace(line[2]))
            if (isClose || maybeClose) {
                pc.unclosedSingle--
                return code(block, Typography.RightSingleQuote, 1)
            }
        }
        return null
    }

    private fun doubleQuote(line: String, before: Int, d: Delimiter, block: Reader, pc: Context): Node? {
        if (d.canOpen && !d.canClose) {
            pc.unclosedDouble++
            return code(block, Typography.LeftDoubleQuote, 1)
        }
        if (pc.unclosedDouble > 0) {
            val isClose = d.canClose && !d.canOpen
            val maybeClose = d.canClose && d.canOpen && line.length > 1 && isUnicodePunct(toRune(line, 1)) &&
                (line.length == 2 || (line.length > 2 && isPunct(line[2])) || isSpace(line[2]))
            if (isClose || maybeClose) {
                if (line.length > 1 && line[1] == '"' && isUnicodeDigit(before)) {
                    return null
                }
                pc.unclosedDouble--
                return code(block, Typography.RightDoubleQuote, 1)
            }
        }
        return null
    }
}

internal object DefinitionListParser : BlockParser {
    override val triggers = ":"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        if (parent is DefinitionList) {
            return null
        }
        val line = reader.peekLine() ?: return null
        val pos = pc.blockOffset
        if (pos < 0 || line[pos] != ':' || pc.blockIndent != 0) {
            return null
        }
        val last = parent.lastChild
        var w = indentWidth(line, pos + 1, pos + 1).width
        if (w < 1) {
            return null
        }
        if (w >= 8) {
            w = 5
        }
        w += pos + 1
        var status = StateHasChildren
        val list: DefinitionList
        if (last is Paragraph) {
            val prev = last.previousSibling
            if (prev is DefinitionList) {
                list = prev
                list.offset = w
                list.temporaryParagraph = last
            } else {
                list = DefinitionList(w, last)
                status = status or StateRequireParagraph
            }
        } else if (last is DefinitionList) {
            list = last
            list.offset = w
            list.temporaryParagraph = null
        } else {
            return null
        }
        return Opened(list, status)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine().orEmpty()
        if (isBlank(line)) {
            return StateContinue or StateHasChildren
        }
        val list = node as DefinitionList
        val w = indentWidth(line, reader.lineOffset()).width
        if (w < list.offset) {
            return StateClose
        }
        val ip = indentPosition(line, reader.lineOffset(), list.offset)
        reader.advanceAndSetPadding(ip.pos, ip.padding)
        return StateContinue or StateHasChildren
    }
}

internal object DefinitionDescriptionParser : BlockParser {
    override val triggers = ":"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val pos = pc.blockOffset
        if (pos < 0 || line[pos] != ':' || pc.blockIndent != 0) {
            return null
        }
        val list = parent as? DefinitionList ?: return null
        val para = list.temporaryParagraph
        list.temporaryParagraph = null
        if (para != null) {
            val lines = para.lines
            for (i in 0 until lines.len) {
                val term = DefinitionTerm()
                term.lines.append(lines.at(i).trimRightSpace(reader.source))
                list.appendChild(term)
            }
            para.parent?.removeChild(para)
        }
        val ip = indentPosition(line.substring(pos + 1), pos + 1, list.offset - pos - 1)
        reader.advanceAndSetPadding(ip.pos + 1, ip.padding)
        return Opened(DefinitionDescription(), StateHasChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int = StateContinue or StateHasChildren

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val desc = node as DefinitionDescription
        desc.isTight = !desc.hasBlankPreviousLines
        if (desc.isTight) {
            var gc = desc.firstChild
            while (gc != null) {
                if (gc is Paragraph) {
                    val textBlock = TextBlock()
                    textBlock.lines = gc.lines
                    desc.replaceChild(gc, textBlock)
                }
                gc = gc.nextSibling
            }
        }
    }
}

internal object FootnoteBlockParser : BlockParser {
    override val triggers = "["
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val segment = reader.pos
        var pos = pc.blockOffset
        if (pos < 0 || line[pos] != '[') {
            return null
        }
        pos++
        if (pos > line.length - 1 || line[pos] != '^') {
            return null
        }
        val open = pos + 1
        val closure = findClosure(line, pos + 1, '[', ']')
        val closes = pos + 1 + closure
        val next = closes + 1
        if (closure < 0 || next >= line.length || line[next] != ':') {
            return null
        }
        val padding = segment.padding
        val label = reader.value(Segment(segment.start + open - padding, segment.start + closes - padding))
        if (isBlank(label)) {
            return null
        }
        val item = Footnote(label)
        pos = next + 1 - padding
        if (pos >= line.length) {
            reader.advance(pos)
            return Opened(item, StateNoChildren)
        }
        reader.advanceAndSetPadding(pos, padding)
        return Opened(item, StateHasChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine().orEmpty()
        if (isBlank(line)) {
            return StateContinue or StateHasChildren
        }
        val ip = indentPosition(line, reader.lineOffset(), 4)
        if (ip.pos < 0) {
            return StateClose
        }
        reader.advanceAndSetPadding(ip.pos, ip.padding)
        return StateContinue or StateHasChildren
    }

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val parent = checkNotNull(node.parent)
        val list = pc.footnoteList ?: FootnoteList().also {
            pc.footnoteList = it
            parent.insertBefore(node, it)
        }
        parent.removeChild(node)
        list.appendChild(node)
    }
}

internal object FootnoteParser : InlineParser {
    override val triggers = "!["

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val line = block.peekLine() ?: return null
        val segment = block.pos
        var pos = 1
        if (line.isNotEmpty() && line[0] == '!') {
            pos++
        }
        if (pos >= line.length || line[pos] != '^') {
            return null
        }
        pos++
        if (pos >= line.length) {
            return null
        }
        val open = pos
        val closure = findClosure(line, pos, '[', ']')
        if (closure < 0) {
            return null
        }
        val closes = pos + closure
        val value = block.value(Segment(segment.start + open, segment.start + closes))
        block.advance(closes + 1)
        val list = pc.footnoteList ?: return null
        var index = 0
        var def = list.firstChild
        while (def != null) {
            val d = def as Footnote
            if (d.ref == value) {
                if (d.index < 0) {
                    list.count++
                    d.index = list.count
                }
                index = d.index
                break
            }
            def = def.nextSibling
        }
        if (index == 0) {
            return null
        }
        val fnlink = FootnoteLink(index)
        val links = pc.footnoteLinks ?: mutableListOf<FootnoteLink>().also { pc.footnoteLinks = it }
        links.add(fnlink)
        if (line[0] == '!') {
            parent.appendChild(TextNode(Segment(segment.start, segment.start + 1)))
        }
        return fnlink
    }
}

internal object FootnoteAstTransformer : AstTransformer {
    override fun transform(node: Document, reader: Reader, pc: Context) {
        val list = pc.footnoteList
        val fnlist = pc.footnoteLinks
        pc.footnoteList = null
        pc.footnoteLinks = null
        if (list == null) {
            return
        }
        val counter = mutableMapOf<Int, Int>()
        if (fnlist != null) {
            for (fnlink in fnlist) {
                if (fnlink.index >= 0) {
                    counter[fnlink.index] = (counter[fnlink.index] ?: 0) + 1
                }
            }
            val refCounter = mutableMapOf<Int, Int>()
            for (fnlink in fnlist) {
                fnlink.refCount = counter[fnlink.index] ?: 0
                val r = refCounter.getOrPut(fnlink.index) { 0 }
                fnlink.refIndex = r
                refCounter[fnlink.index] = r + 1
            }
        }
        var footnote = list.firstChild
        while (footnote != null) {
            var container: Node = footnote
            val next = footnote.nextSibling
            val fc = container.lastChild
            if (fc is Paragraph) {
                container = fc
            }
            val index = (footnote as Footnote).index
            if (index < 0) {
                list.removeChild(footnote)
            } else {
                val refCount = counter[index] ?: 0
                for (i in 0 until maxOf(refCount, 1)) {
                    val backLink = FootnoteBacklink(index)
                    backLink.refCount = refCount
                    backLink.refIndex = i
                    container.appendChild(backLink)
                }
            }
            footnote = next
        }
        list.sortChildren { n1, n2 -> if ((n1 as Footnote).index < (n2 as Footnote).index) { -1 } else { 1 } }
        if (list.count <= 0) {
            list.parent?.removeChild(list)
            return
        }
        node.appendChild(list)
    }
}
