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

internal object ParagraphParser : BlockParser {
    override val triggers: String? = null
    override val canInterruptParagraph = false
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        reader.peekLine()
        val segment = reader.pos.trimLeftSpace(reader.source)
        if (segment.isEmpty) {
            return null
        }
        val node = Paragraph()
        node.lines.append(segment)
        reader.advance(segment.len - 1)
        return Opened(node, StateNoChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine()
        if (isBlank(line.orEmpty())) {
            return StateClose
        }
        val segment = reader.pos
        node.lines.append(segment)
        reader.advance(segment.len - 1)
        return StateContinue or StateNoChildren
    }

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val lines = node.lines
        if (lines.len != 0) {
            for (i in 0 until lines.len) {
                lines.set(i, lines.at(i).trimLeftSpace(reader.source))
            }
            val length = lines.len
            lines.set(length - 1, lines.at(length - 1).trimRightSpace(reader.source))
        }
        if (lines.len == 0) {
            checkNotNull(node.parent).removeChild(node)
        }
    }
}

internal fun isThematicBreak(line: String, offset: Int, from: Int = 0): Boolean {
    val iw = indentWidth(line, offset, from)
    if (iw.width > 3) {
        return false
    }
    var mark = 0.toChar()
    var count = 0
    for (i in from + iw.pos until line.length) {
        val c = line[i]
        if (isSpace(c)) {
            continue
        }
        if (mark.code == 0) {
            mark = c
            count = 1
            if (mark == '*' || mark == '-' || mark == '_') {
                continue
            }
            return false
        }
        if (c != mark) {
            return false
        }
        count++
    }
    return count > 2
}

internal object ThematicBreakParser : BlockParser {
    override val triggers = "-*_"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        if (isThematicBreak(line, reader.lineOffset())) {
            reader.advance(reader.pos.len - 1)
            return Opened(ThematicBreak(), StateNoChildren)
        }
        return null
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int = StateClose
}

internal object BlockquoteParser : BlockParser {
    override val triggers = ">"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    private fun process(reader: Reader): Boolean {
        val line = reader.peekLine() ?: return false
        val iw = indentWidth(line, reader.lineOffset())
        var pos = iw.pos
        if (iw.width > 3 || pos >= line.length || line[pos] != '>') {
            return false
        }
        pos++
        if (pos >= line.length || line[pos] == '\n') {
            reader.advance(pos)
            return true
        }
        reader.advance(pos)
        if (line[pos] == ' ' || line[pos] == '\t') {
            var padding = 0
            if (line[pos] == '\t') {
                padding = tabWidth(reader.lineOffset()) - 1
            }
            reader.advanceAndSetPadding(1, padding)
        }
        return true
    }

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? =
        if (process(reader)) { Opened(Blockquote(), StateHasChildren) } else { null }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int =
        if (process(reader)) { StateContinue or StateHasChildren } else { StateClose }
}

private fun preserveLeadingTabInCodeBlock(segment: Segment, reader: Reader, indent: Int): Segment {
    val offsetWithPadding = reader.lineOffset() + indent
    val sl = reader.line
    val ss = reader.pos
    reader.setPosition(sl, Segment(ss.start - 1, ss.stop))
    var result = segment
    if (offsetWithPadding == reader.lineOffset()) {
        result = segment.copy(start = segment.start - 1, padding = 0)
    }
    reader.setPosition(sl, ss)
    return result
}

internal object CodeBlockParser : BlockParser {
    override val triggers: String? = null
    override val canInterruptParagraph = false
    override val canAcceptIndentedLine = true

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val ip = indentPosition(line, reader.lineOffset(), 4)
        if (ip.pos < 0 || isBlank(line)) {
            return null
        }
        val node = CodeBlock()
        appendLine(node, reader, ip)
        return Opened(node, StateNoChildren)
    }

    private fun appendLine(node: BlockNode, reader: Reader, ip: IndentPosition) {
        reader.advanceAndSetPadding(ip.pos, ip.padding)
        reader.peekLine()
        var segment = reader.pos
        if (segment.padding != 0) {
            segment = preserveLeadingTabInCodeBlock(segment, reader, 0)
        }
        segment = segment.copy(forceNewline = true)
        node.lines.append(segment)
        reader.advance(segment.len - 1)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine().orEmpty()
        if (isBlank(line)) {
            node.lines.append(reader.pos.trimLeftSpaceWidth(4, reader.source))
            return StateContinue or StateNoChildren
        }
        val ip = indentPosition(line, reader.lineOffset(), 4)
        if (ip.pos < 0) {
            return StateClose
        }
        appendLine(node, reader, ip)
        return StateContinue or StateNoChildren
    }

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val lines = node.lines
        var length = lines.len - 1
        while (length >= 0 && isBlank(lines.at(length).value(reader.source))) {
            length--
        }
        lines.setSliced(0, length + 1)
    }
}

internal data class FenceData(val char: Char, val indent: Int, val length: Int, val node: Node)

internal object FencedCodeBlockParser : BlockParser {
    override val triggers = "~`"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val segment = reader.pos
        val pos = pc.blockOffset
        if (pos < 0 || (line[pos] != '`' && line[pos] != '~')) {
            return null
        }
        val fenceChar = line[pos]
        var i = pos
        while (i < line.length && line[i] == fenceChar) {
            i++
        }
        val oFenceLength = i - pos
        if (oFenceLength < 3) {
            return null
        }
        var info: TextNode? = null
        if (i < line.length - 1) {
            val rest = line.substring(i)
            val left = trimLeftSpaceLength(rest)
            val right = trimRightSpaceLength(rest)
            if (left < rest.length - right) {
                val infoStart = segment.start - segment.padding + i + left
                val infoStop = segment.stop - right
                val value = rest.substring(left, rest.length - right)
                if (fenceChar == '`' && value.indexOf('`') > -1) {
                    return null
                } else if (infoStart != infoStop) {
                    info = TextNode(Segment(infoStart, infoStop))
                }
            }
        }
        val node = FencedCodeBlock(info)
        pc.fenceData = FenceData(fenceChar, pos, oFenceLength, node)
        return Opened(node, StateNoChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine().orEmpty()
        val segment = reader.pos
        val fdata = checkNotNull(pc.fenceData)
        val iw = indentWidth(line, reader.lineOffset())
        if (iw.width < 4) {
            var i = iw.pos
            while (i < line.length && line[i] == fdata.char) {
                i++
            }
            val length = i - iw.pos
            if (length >= fdata.length && isBlank(line.substring(i))) {
                val newline = if (line.isNotEmpty() && line[line.length - 1] == '\n') { 1 } else { 0 }
                reader.advance(segment.stop - segment.start - newline + segment.padding)
                return StateClose
            }
        }
        val ip = indentPositionPadding(line, reader.lineOffset(), segment.padding, fdata.indent)
        var pos = ip.pos
        var padding = ip.padding
        if (pos < 0) {
            pos = maxOf(firstNonSpacePosition(line), 0)
            padding = 0
        }
        var seg = Segment(segment.start + pos, segment.stop, padding)
        if (padding != 0) {
            seg = preserveLeadingTabInCodeBlock(seg, reader, fdata.indent)
        }
        seg = seg.copy(forceNewline = true)
        node.lines.append(seg)
        reader.advanceAndSetPadding(segment.stop - segment.start - pos - 1, padding)
        return StateContinue or StateNoChildren
    }

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        if (pc.fenceData?.node === node) {
            pc.fenceData = null
        }
    }
}

internal fun matchesSetextHeadingBar(line: String, from: Int = 0): Char? {
    var start = from
    var end = line.length
    val space = trimLeftLength(line.substring(start), " ")
    if (space > 3) {
        return null
    }
    start += space
    val level1 = trimLeftLength(line.substring(start, end), "=")
    var c = '='
    var level2 = 0
    if (level1 == 0) {
        level2 = trimLeftLength(line.substring(start, end), "-")
        c = '-'
    }
    if (isSpace(line[end - 1])) {
        end -= trimRightSpaceLength(line, start, end)
    }
    if (!((level1 > 0 && start + level1 == end) || (level2 > 0 && start + level2 == end))) {
        return null
    }
    return c
}

/** Heading options: Hugo turns on both automatic ids and `{#id}` attributes. */
private fun closeHeading(heading: Heading, reader: Reader, pc: Context, setext: Boolean) {
    if (setext || !heading.hasAttribute("id")) {
        parseLastLineAttributes(heading, reader)
    }
    val id = heading.attribute("id")
    if (!heading.hasAttribute("id")) {
        generateAutoHeadingId(heading, reader, pc)
    } else {
        pc.ids.put(id as? String ?: "")
    }
}

private fun generateAutoHeadingId(node: Heading, reader: Reader, pc: Context) {
    val lastIndex = node.lines.len - 1
    val line = if (lastIndex > -1) { node.lines.at(lastIndex).value(reader.source) } else { "" }
    node.setAttribute("id", pc.ids.generate(line, true))
}

private fun parseLastLineAttributes(node: BlockNode, reader: Reader) {
    val lastIndex = node.lines.len - 1
    if (lastIndex < 0) {
        return
    }
    val lastLine = node.lines.at(lastIndex)
    val line = lastLine.value(reader.source)
    val lr = SourceReader(line)
    var attrs: List<Attribute>? = null
    var start = Segment(0, 0)
    var end = Segment(0, 0)
    while (true) {
        val c = lr.peek()
        if (c == Eof) {
            break
        }
        if (c == '\\') {
            lr.advance(1)
            if (lr.peek() == '{') {
                lr.advance(1)
            }
            continue
        }
        if (c == '{') {
            val sl = lr.line
            start = lr.pos
            attrs = parseAttributes(lr)
            end = lr.pos
            lr.setPosition(sl, start)
        }
        lr.advance(1)
    }
    if (attrs != null && isBlank(line.substring(minOf(end.start, line.length)))) {
        attrs.forEach { node.setAttribute(it.name, it.value) }
        node.lines.set(lastIndex, lastLine.copy(stop = lastLine.start + start.start))
    }
}

internal object SetextHeadingParser : BlockParser {
    override val triggers = "-="
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val last = pc.lastOpenedBlock?.node as? Paragraph ?: return null
        if (last.parent !== parent) {
            return null
        }
        val line = reader.peekLine() ?: return null
        val c = matchesSetextHeadingBar(line) ?: return null
        val node = Heading(if (c == '-') { 2 } else { 1 })
        node.lines.append(reader.pos)
        pc.temporaryParagraph = last
        return Opened(node, StateNoChildren or StateRequireParagraph)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int = StateClose

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val heading = node as Heading
        var segment = node.lines.at(0)
        heading.lines.clear()
        val tmp = checkNotNull(pc.temporaryParagraph)
        pc.temporaryParagraph = null
        val parent = checkNotNull(heading.parent)
        if (tmp.lines.len == 0) {
            val next = heading.nextSibling
            segment = segment.trimLeftSpace(reader.source)
            if (next == null || next !is Paragraph) {
                val para = Paragraph()
                para.lines.append(segment)
                parent.insertAfter(heading, para)
            } else {
                next.lines.unshift(segment)
            }
            parent.removeChild(heading)
        } else {
            heading.lines = tmp.lines
            heading.hasBlankPreviousLines = tmp.hasBlankPreviousLines
            tmp.parent?.removeChild(tmp)
        }
        closeHeading(heading, reader, pc, setext = true)
    }
}

internal object AtxHeadingParser : BlockParser {
    override val triggers = "#"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val segment = reader.pos
        val pos = pc.blockOffset
        if (pos < 0) {
            return null
        }
        var i = pos
        while (i < line.length && line[i] == '#') {
            i++
        }
        val level = i - pos
        if (i == pos || level > 6) {
            return null
        }
        if (i == line.length) {
            return Opened(Heading(level), StateNoChildren)
        }
        val l = trimLeftSpaceLength(line, i)
        if (l == 0) {
            return null
        }
        var start = minOf(i + l, line.length - 1)
        val origstart = start
        var stop = line.length - trimRightSpaceLength(line)
        val node = Heading(level)
        var parsed = false
        // Handles `### heading ### {#id}`.
        start--
        var closureClose = -1
        var closureOpen = -1
        var j = start
        while (j < stop) {
            val c = line[j]
            if (isEscapedPunctuation(line, j)) {
                j += 2
            } else if (isSpace(c) && j < stop - 1 && line[j + 1] == '#') {
                closureOpen = j + 1
                var k = j + 1
                while (k < stop && line[k] == '#') {
                    k++
                }
                closureClose = k
                break
            } else {
                j++
            }
        }
        if (closureClose > 0) {
            reader.advance(closureClose)
            val attrs = parseAttributes(reader)
            val rest = reader.peekLine()
            parsed = attrs != null && isBlank(rest.orEmpty())
            if (parsed) {
                checkNotNull(attrs).forEach { node.setAttribute(it.name, it.value) }
                node.lines.append(
                    Segment(segment.start + start + 1 - segment.padding, segment.start + closureOpen - segment.padding),
                )
            }
        }
        if (!parsed) {
            start = origstart
            stop = line.length - trimRightSpaceLength(line)
            if (stop <= start) {
                stop = start
            } else {
                i = stop - 1
                while (line[i] == '#' && i >= start) {
                    i--
                }
                if (i != stop - 1 && !isSpace(line[i])) {
                    i = stop - 1
                }
                i++
                stop = i
            }
            if (trimRightChars(line.substring(start, stop), "#").isNotEmpty()) {
                node.lines.append(Segment(segment.start + start - segment.padding, segment.start + stop - segment.padding))
            }
        }
        return Opened(node, StateNoChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int = StateClose

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        closeHeading(node as Heading, reader, pc, setext = false)
    }
}

@Suppress("UseDataClass") // An array field would make a data class compare by identity anyway.
private class ListMatch(val m: IntArray, val type: Int)

private const val NotList = 0
private const val BulletList = 1
private const val OrderedList = 2

private fun parseListItem(line: String, from: Int = 0): ListMatch {
    var i = from
    val l = line.length
    val ret = IntArray(6)
    while (i < l && line[i] == ' ') {
        i++
    }
    if (i - from > 3) {
        return ListMatch(ret, NotList)
    }
    ret[0] = 0
    ret[1] = i - from
    ret[2] = i - from
    val typ: Int
    if (i < l && (line[i] == '-' || line[i] == '*' || line[i] == '+')) {
        i++
        ret[3] = i - from
        typ = BulletList
    } else if (i < l) {
        while (i < l && isNumeric(line[i])) {
            i++
        }
        ret[3] = i - from
        if (ret[3] == ret[2] || ret[3] - ret[2] > 9) {
            return ListMatch(ret, NotList)
        }
        if (i < l && (line[i] == '.' || line[i] == ')')) {
            i++
            ret[3] = i - from
        } else {
            return ListMatch(ret, NotList)
        }
        typ = OrderedList
    } else {
        return ListMatch(ret, NotList)
    }
    if (i < l && line[i] != '\n') {
        if (indentWidth(line, 0, i).width == 0) {
            return ListMatch(ret, NotList)
        }
    }
    if (i >= l) {
        ret[4] = -1
        ret[5] = -1
        return ListMatch(ret, typ)
    }
    ret[4] = i - from
    ret[5] = l - from
    if (line[l - 1] == '\n' && line[i] != '\n') {
        ret[5]--
    }
    return ListMatch(ret, typ)
}

private fun matchesListItem(source: String, strict: Boolean): ListMatch {
    val r = parseListItem(source)
    if (r.type != NotList && (!strict || r.m[1] < 4)) {
        return r
    }
    return ListMatch(r.m, NotList)
}

private fun calcListOffset(source: String, match: IntArray): Int {
    if (match[4] < 0 || isBlank(source.substring(match[4]))) {
        return 1
    }
    val offset = indentWidth(source, match[4], match[4]).width
    return if (offset > 4) { 1 } else { offset }
}

private fun lastOffset(node: Node): Int = (node.lastChild as? ListItem)?.offset ?: 0

internal object ListParser : BlockParser {
    override val triggers = "-+*0123456789"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val last = pc.lastOpenedBlock?.node
        if (last is ListNode || pc.skipListParser) {
            pc.skipListParser = false
            return null
        }
        val line = reader.peekLine() ?: return null
        val r = matchesListItem(line, true)
        if (r.type == NotList) {
            return null
        }
        val match = r.m
        var start = -1
        if (r.type == OrderedList) {
            start = line.substring(match[2], match[3] - 1).toIntOrNull() ?: 0
        }
        if (last is Paragraph && last.parent === parent) {
            if (r.type == OrderedList && start != 1) {
                return null
            }
            if (match[4] < 0 || isBlank(line.substring(match[4], match[5]))) {
                return null
            }
        }
        val node = ListNode(line[match[3] - 1])
        if (start > -1) {
            node.start = start
        }
        pc.emptyListItemWithBlankLines = false
        return Opened(node, StateHasChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val list = node as ListNode
        val line = reader.peekLine().orEmpty()
        val lastChild = checkNotNull(node.lastChild)
        if (isBlank(line)) {
            if (lastChild.childCount == 0) {
                pc.emptyListItemWithBlankLines = true
            }
            return StateContinue or StateHasChildren
        }
        val offset = lastOffset(node)
        val lastIsEmpty = lastChild.childCount == 0
        val indent = indentWidth(line, reader.lineOffset()).width
        if (indent < offset || lastIsEmpty) {
            if (indent < 4) {
                val r = matchesListItem(line, false)
                val match = r.m
                if (r.type != NotList && match[1] - offset < 4) {
                    val marker = line[match[3] - 1]
                    if (!list.canContinue(marker, r.type == OrderedList)) {
                        return StateClose
                    }
                    if (isThematicBreak(line, 0, match[3] - 1)) {
                        var isHeading = false
                        val last = pc.lastOpenedBlock?.node
                        if (last is Paragraph) {
                            if (matchesSetextHeadingBar(line, match[3] - 1) == '-') {
                                isHeading = true
                            }
                        }
                        if (!isHeading) {
                            return StateClose
                        }
                    }
                    return StateContinue or StateHasChildren
                }
            }
            if (!lastIsEmpty) {
                return StateClose
            }
        }
        if (lastIsEmpty && indent < offset) {
            return StateClose
        }
        if (pc.emptyListItemWithBlankLines) {
            return StateClose
        }
        return StateContinue or StateHasChildren
    }

    override fun close(node: BlockNode, reader: Reader, pc: Context) {
        val list = node as ListNode
        var c = node.firstChild
        while (c != null && list.isTight) {
            val first = c.firstChild
            if (first != null && first !== c.lastChild) {
                var c1 = first.nextSibling
                while (c1 != null) {
                    if ((c1 as BlockNode).hasBlankPreviousLines) {
                        list.isTight = false
                        break
                    }
                    c1 = c1.nextSibling
                }
            }
            if (c !== node.firstChild && (c as BlockNode).hasBlankPreviousLines) {
                list.isTight = false
            }
            c = c.nextSibling
        }
        if (list.isTight) {
            var child = node.firstChild
            while (child != null) {
                var gc = child.firstChild
                while (gc != null) {
                    val paragraph = gc as? Paragraph
                    gc = gc.nextSibling
                    if (paragraph != null) {
                        val textBlock = TextBlock()
                        textBlock.lines = paragraph.lines
                        child.replaceChild(paragraph, textBlock)
                    }
                }
                child = child.nextSibling
            }
        }
    }
}

internal object ListItemParser : BlockParser {
    override val triggers = "-+*0123456789"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val list = parent as? ListNode ?: return null
        val offset = lastOffset(list)
        val line = reader.peekLine() ?: return null
        val r = matchesListItem(line, false)
        if (r.type == NotList) {
            return null
        }
        val match = r.m
        if (match[1] - offset > 3) {
            return null
        }
        pc.emptyListItemWithBlankLines = false
        val itemOffset = calcListOffset(line, match)
        val node = ListItem(match[3] + itemOffset)
        if (match[4] < 0 || isBlank(line.substring(match[4], match[5]))) {
            return Opened(node, StateNoChildren)
        }
        val ip = indentPosition(line.substring(match[4]), match[4], itemOffset)
        reader.advanceAndSetPadding(match[3] + ip.pos, ip.padding)
        return Opened(node, StateHasChildren)
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val line = reader.peekLine().orEmpty()
        if (isBlank(line)) {
            reader.advance(line.length - 1)
            return StateContinue or StateHasChildren
        }
        val offset = lastOffset(checkNotNull(node.parent))
        val isEmpty = node.childCount == 0 && pc.emptyListItemWithBlankLines
        val indent = indentWidth(line, reader.lineOffset()).width
        if ((isEmpty || indent < offset) && indent < 4) {
            if (matchesListItem(line, true).type != NotList) {
                pc.skipListParser = true
                return StateClose
            }
            if (!isEmpty) {
                return StateClose
            }
        }
        val ip = indentPosition(line, reader.lineOffset(), offset)
        reader.advanceAndSetPadding(ip.pos, ip.padding)
        return StateContinue or StateHasChildren
    }
}

private val AllowedBlockTags = setOf(
    "address", "article", "aside", "base", "basefont", "blockquote", "body", "caption", "center", "col",
    "colgroup", "dd", "details", "dialog", "dir", "div", "dl", "dt", "fieldset", "figcaption", "figure",
    "footer", "form", "frame", "frameset", "h1", "h2", "h3", "h4", "h5", "h6", "head", "header", "hr",
    "html", "iframe", "legend", "li", "link", "main", "menu", "menuitem", "meta", "nav", "noframes", "ol",
    "optgroup", "option", "p", "param", "search", "section", "summary", "table", "tbody", "td", "tfoot",
    "th", "thead", "title", "tr", "track", "ul",
)

// Go's `.` matches any character but `\n`; `[^\n]` keeps that on every platform.
private val Type1Open = Regex("""^(?i)[ ]{0,3}<(script|pre|style|textarea)(?:\s[^\n]*|>[^\n]*|/>[^\n]*|)(?:\r\n|\n)?$""")
private val Type1Close = Regex("^(?i)[^\\n]*</(?:script|pre|style|textarea)>[^\\n]*")
private val Type2Open = Regex("^[ ]{0,3}<!--")
private val Type3Open = Regex("^[ ]{0,3}<\\?")
private val Type4Open = Regex("""^[ ]{0,3}<![A-Z]+[^\n]*(?:\r\n|\n)?$""")
private val Type5Open = Regex("^[ ]{0,3}<!\\[CDATA\\[")
private val Type6 = Regex("""^[ ]{0,3}<(?:/[ ]*)?([a-zA-Z]+[a-zA-Z0-9\-]*)(?:[ ][^\n]*|>[^\n]*|/>[^\n]*|)(?:\r\n|\n)?$""")
private val Type7 = Regex(
    """^[ ]{0,3}<(/[ ]*)?([a-zA-Z]+[a-zA-Z0-9\-]*)($AttributePattern*)[ ]*(?:>|/>)[ ]*(?:\r\n|\n)?$""",
)

internal object HtmlBlockParser : BlockParser {
    override val triggers = "<"
    override val canInterruptParagraph = true
    override val canAcceptIndentedLine = false

    override fun open(parent: Node, reader: Reader, pc: Context): Opened? {
        val line = reader.peekLine() ?: return null
        val segment = reader.pos
        val last = pc.lastOpenedBlock?.node
        val pos = pc.blockOffset
        if (pos < 0 || line[pos] != '<') {
            return null
        }
        var node: HtmlBlock? = null
        if (fullMatch(Type1Open, line) != null) {
            node = HtmlBlock(1)
        } else if (Type2Open.containsMatchIn(line)) {
            node = HtmlBlock(2)
        } else if (Type3Open.containsMatchIn(line)) {
            node = HtmlBlock(3)
        } else if (fullMatch(Type4Open, line) != null) {
            node = HtmlBlock(4)
        } else if (Type5Open.containsMatchIn(line)) {
            node = HtmlBlock(5)
        } else {
            val match = fullMatch(Type7, line)
            if (match != null) {
                val closeGroup = match.groups[1]
                val isCloseTag = closeGroup != null && closeGroup.value == "/"
                val hasAttr = match.groups[3]?.value.orEmpty().isNotEmpty()
                val tagName = checkNotNull(match.groups[2]).value.lowercase()
                if (tagName in AllowedBlockTags) {
                    node = HtmlBlock(6)
                } else if (tagName != "script" && tagName != "style" && tagName != "pre" && last !is Paragraph &&
                    !(isCloseTag && hasAttr)
                ) {
                    node = HtmlBlock(7)
                }
            }
        }
        if (node == null) {
            val match = fullMatch(Type6, line)
            if (match != null && checkNotNull(match.groups[1]).value.lowercase() in AllowedBlockTags) {
                node = HtmlBlock(6)
            }
        }
        if (node != null) {
            reader.advance(segment.len - trimRightSpaceLength(line))
            node.lines.append(segment)
            return Opened(node, StateNoChildren)
        }
        return null
    }

    override fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int {
        val htmlBlock = node as HtmlBlock
        val lines = htmlBlock.lines
        val line = reader.peekLine().orEmpty()
        val segment = reader.pos
        val closurePattern = when (htmlBlock.htmlBlockType) {
            2 -> { "-->" }
            3 -> { "?>" }
            4 -> { ">" }
            5 -> { "]]>" }
            else -> { null }
        }
        if (htmlBlock.htmlBlockType == 1) {
            if (lines.len == 1 && Type1Close.containsMatchIn(lines.at(0).value(reader.source))) {
                return StateClose
            }
            if (Type1Close.containsMatchIn(line)) {
                htmlBlock.closureLine = segment
                reader.advance(segment.len - trimRightSpaceLength(line))
                return StateClose
            }
        } else if (closurePattern != null) {
            if (lines.len == 1 && lines.at(0).value(reader.source).contains(closurePattern)) {
                return StateClose
            }
            if (line.contains(closurePattern)) {
                htmlBlock.closureLine = segment
                reader.advance(segment.len)
                return StateClose
            }
        } else if (isBlank(line)) {
            return StateClose
        }
        node.lines.append(segment)
        reader.advance(segment.len - trimRightSpaceLength(line))
        return StateContinue or StateNoChildren
    }
}

/**
 * Matches a pattern ending in `(?:\r\n|\n)?$` the way Go does: there `$` is only the end of the text,
 * while Java's `$` also matches before a final line terminator, which can include `\r`.
 */
private fun fullMatch(regex: Regex, line: String): MatchResult? {
    val m = regex.find(line) ?: return null
    return if (m.range.last == line.length - 1 || m.range.isEmpty() && line.isEmpty()) { m } else { null }
}
