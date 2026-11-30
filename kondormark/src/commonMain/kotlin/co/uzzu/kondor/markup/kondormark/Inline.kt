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

internal interface DelimiterProcessor {
    fun isDelimiter(c: Char): Boolean

    fun canOpenCloser(opener: Delimiter, closer: Delimiter): Boolean

    fun onMatch(consumes: Int): Node
}

/** A run of delimiter characters such as `**`, waiting to be matched. */
internal class Delimiter(
    val canOpen: Boolean,
    val canClose: Boolean,
    var length: Int,
    val char: Char,
    val processor: DelimiterProcessor,
) : InlineNode() {
    val originalLength = length
    var segment = Segment(0, 0)
    var previousDelimiter: Delimiter? = null
    var nextDelimiter: Delimiter? = null

    fun consumeCharacters(n: Int) {
        length -= n
        segment = segment.withStop(segment.start + length)
    }

    fun calcConsumption(closer: Delimiter): Int {
        if ((canClose || closer.canOpen) && (originalLength + closer.originalLength) % 3 == 0 &&
            closer.originalLength % 3 != 0
        ) {
            return 0
        }
        if (length >= 2 && closer.length >= 2) {
            return 2
        }
        return 1
    }
}

internal fun scanDelimiter(line: String, before: Int, min: Int, processor: DelimiterProcessor): Delimiter? {
    val c = line[0]
    if (!processor.isDelimiter(c)) {
        return null
    }
    var j = 0
    while (j < line.length && c == line[j]) {
        j++
    }
    if (j < min) {
        return null
    }
    val after = if (j != line.length) { toRune(line, j) } else { ' '.code }
    val beforeIsPunctuation = isPunctRune(before)
    val beforeIsWhitespace = isSpaceRune(before)
    val afterIsPunctuation = isPunctRune(after)
    val afterIsWhitespace = isSpaceRune(after)
    val isLeft = !afterIsWhitespace && (!afterIsPunctuation || beforeIsWhitespace || beforeIsPunctuation)
    val isRight = !beforeIsWhitespace && (!beforeIsPunctuation || afterIsWhitespace || afterIsPunctuation)
    val canOpen: Boolean
    val canClose: Boolean
    if (c == '_') {
        canOpen = isLeft && (!isRight || beforeIsPunctuation)
        canClose = isRight && (!isLeft || afterIsPunctuation)
    } else {
        canOpen = isLeft
        canClose = isRight
    }
    return Delimiter(canOpen, canClose, j, c, processor)
}

internal fun processDelimiters(bottom: Node?, pc: Context) {
    val lastDelimiter = pc.lastDelimiter ?: return
    var closer: Delimiter? = null
    if (bottom != null) {
        if (bottom !== lastDelimiter) {
            var c = lastDelimiter.previousSibling
            while (c != null && c !== bottom) {
                if (c is Delimiter) {
                    closer = c
                }
                c = c.previousSibling
            }
        }
    } else {
        closer = pc.firstDelimiter
    }
    if (closer == null) {
        pc.clearDelimiters(bottom)
        return
    }
    while (closer != null) {
        val cl: Delimiter = closer
        if (!cl.canClose) {
            closer = cl.nextDelimiter
            continue
        }
        var consume = 0
        var found = false
        var maybeOpener = false
        var opener = cl.previousDelimiter
        while (opener != null && opener !== bottom) {
            if (opener.canOpen && opener.processor.canOpenCloser(opener, cl)) {
                maybeOpener = true
                consume = opener.calcConsumption(cl)
                if (consume > 0) {
                    found = true
                    break
                }
            }
            opener = opener.previousDelimiter
        }
        if (!found || opener == null) {
            val next = cl.nextDelimiter
            if (!maybeOpener && !cl.canOpen) {
                pc.removeDelimiter(cl)
            }
            closer = next
            continue
        }
        opener.consumeCharacters(consume)
        cl.consumeCharacters(consume)
        val node = opener.processor.onMatch(consume)
        val parent = checkNotNull(opener.parent)
        var child = opener.nextSibling
        while (child != null && child !== cl) {
            val next = child.nextSibling
            node.appendChild(child)
            child = next
        }
        parent.insertAfter(opener, node)
        var c = opener.nextDelimiter
        while (c != null && c !== cl) {
            val next = c.nextDelimiter
            pc.removeDelimiter(c)
            c = next
        }
        if (opener.length == 0) {
            pc.removeDelimiter(opener)
        }
        if (cl.length == 0) {
            val next = cl.nextDelimiter
            pc.removeDelimiter(cl)
            closer = next
        }
    }
    pc.clearDelimiters(bottom)
}

private object EmphasisDelimiterProcessor : DelimiterProcessor {
    override fun isDelimiter(c: Char): Boolean = c == '*' || c == '_'

    override fun canOpenCloser(opener: Delimiter, closer: Delimiter): Boolean = opener.char == closer.char

    override fun onMatch(consumes: Int): Node = Emphasis(consumes)
}

internal object EmphasisParser : InlineParser {
    override val triggers = "*_"

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val before = block.precedingCharacter()
        val line = block.peekLine() ?: return null
        val segment = block.pos
        val node = scanDelimiter(line, before, 1, EmphasisDelimiterProcessor) ?: return null
        node.segment = segment.withStop(segment.start + node.originalLength)
        block.advance(node.originalLength)
        pc.pushDelimiter(node)
        return node
    }
}

internal object CodeSpanParser : InlineParser {
    override val triggers = "`"

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val first = block.peekLine() ?: return null
        val startSegment = block.pos
        var opener = 0
        while (opener < first.length && first[opener] == '`') {
            opener++
        }
        block.advance(opener)
        val l = block.line
        val pos = block.pos
        val node = CodeSpan()
        outer@ while (true) {
            val line = block.peekLine()
            if (line == null) {
                block.setPosition(l, pos)
                return TextNode(startSegment.withStop(startSegment.start + opener))
            }
            var segment = block.pos
            var i = 0
            while (i < line.length) {
                if (line[i] == '`') {
                    val oldi = i
                    while (i < line.length && line[i] == '`') {
                        i++
                    }
                    val closure = i - oldi
                    if (closure == opener && (i >= line.length || line[i] != '`')) {
                        segment = segment.withStop(segment.start + i - closure)
                        if (!segment.isEmpty) {
                            node.appendChild(TextNode.raw(segment))
                        }
                        block.advance(i)
                        break@outer
                    }
                    // goldmark's loop increments past the character after the backticks.
                }
                i++
            }
            node.appendChild(TextNode.raw(segment))
            block.advanceLine()
        }
        val source = block.source
        if (!node.isBlank(source)) {
            val firstText = node.firstChild as TextNode
            val lastText = node.lastChild as TextNode
            var shouldTrimmed = true
            val fs = firstText.segment
            if (!(!fs.isEmpty && isSpaceOrNewline(source[fs.start]))) {
                shouldTrimmed = false
            }
            val ls = lastText.segment
            if (!(!ls.isEmpty && isSpaceOrNewline(source[ls.stop - 1]))) {
                shouldTrimmed = false
            }
            if (shouldTrimmed) {
                firstText.segment = firstText.segment.withStart(firstText.segment.start + 1)
                lastText.segment = lastText.segment.withStop(lastText.segment.stop - 1)
            }
        }
        return node
    }

    private fun isSpaceOrNewline(c: Char) = c == ' ' || c == '\n'
}

internal object AutoLinkParser : InlineParser {
    override val triggers = "<"

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val line = block.peekLine() ?: return null
        val segment = block.pos
        var stop = findEmailIndex(line, 1)
        var typ = AutoLinkType.Email
        if (stop < 0) {
            stop = findUrlIndex(line, 1)
            typ = AutoLinkType.Url
        }
        if (stop < 0) {
            return null
        }
        stop++
        if (stop >= line.length || line[stop] != '>') {
            return null
        }
        val value = TextNode(Segment(segment.start + 1, segment.start + stop))
        block.advance(stop + 1)
        return AutoLink(typ, value)
    }
}

private const val TagName = "([A-Za-z][A-Za-z0-9-]*)"
// goldmark repeats `(?:[ \t]|(?:\r\n|\n){0,1})`; a repeated group that can match nothing makes Kotlin/Native's
// regex engine recurse without end, so the same language is written with alternatives that cannot.
private const val SpacesOrNewlines = """(?:[ \t]|\r\n|\n)*"""
internal const val AttributePattern =
    """(?:[\r\n \t]+[a-zA-Z_:][a-zA-Z0-9:._-]*(?:[\r\n \t]*=[\r\n \t]*(?:[^"'=<>`\x00-\x20]+|'[^']*'|"[^"]*"))?)"""

internal object RawHtmlParser : InlineParser {
    override val triggers = "<"

    private val openTag = Regex("^<$TagName$AttributePattern*$SpacesOrNewlines/?>")
    private val closeTag = Regex("^</$TagName$SpacesOrNewlines>")

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val line = block.peekLine() ?: return null
        if (line.length > 1 && isAlphaNumeric(line[1])) {
            return parseMultiLineRegexp(openTag, block)
        }
        if (line.length > 2 && line[1] == '/' && isAlphaNumeric(line[2])) {
            return parseMultiLineRegexp(closeTag, block)
        }
        if (line.startsWith("<!--")) {
            return parseComment(block)
        }
        if (line.startsWith("<?")) {
            return parseUntil(block, "?>")
        }
        if (line.length > 2 && line[1] == '!' && line[2] in 'A'..'Z') {
            return parseUntil(block, ">")
        }
        if (line.startsWith("<![CDATA[")) {
            return parseUntil(block, "]]>")
        }
        return null
    }

    private fun parseComment(block: Reader): Node? {
        val savedLine = block.line
        val savedSegment = block.pos
        val node = RawHtml()
        var line = checkNotNull(block.peekLine())
        var segment = block.pos
        for (empty in listOf("<!-->", "<!--->")) {
            if (line.startsWith(empty)) {
                node.segments.append(segment.withStop(segment.start + empty.length))
                block.advance(empty.length)
                return node
            }
        }
        var offset = "<!--".length
        while (true) {
            val index = line.indexOf("-->", offset)
            if (index > -1) {
                node.segments.append(segment.withStop(segment.start + index + 3))
                block.advance(index + 3)
                return node
            }
            offset = 0
            node.segments.append(segment)
            block.advanceLine()
            line = block.peekLine() ?: break
            segment = block.pos
        }
        block.setPosition(savedLine, savedSegment)
        return null
    }

    private fun parseUntil(block: Reader, closer: String): Node? {
        val savedLine = block.line
        val savedSegment = block.pos
        val node = RawHtml()
        while (true) {
            val line = block.peekLine() ?: break
            val segment = block.pos
            val index = line.indexOf(closer)
            if (index > -1) {
                node.segments.append(segment.withStop(segment.start + index + closer.length))
                block.advance(index + closer.length)
                return node
            }
            node.segments.append(segment)
            block.advanceLine()
        }
        block.setPosition(savedLine, savedSegment)
        return null
    }

    private fun parseMultiLineRegexp(reg: Regex, block: Reader): Node? {
        val sline = block.line
        val ssegment = block.pos
        if (!block.match(reg)) {
            return null
        }
        val node = RawHtml()
        val eline = block.line
        val esegment = block.pos
        block.setPosition(sline, ssegment)
        while (true) {
            block.peekLine() ?: break
            val segment = block.pos
            val l = block.line
            val start = if (l == sline) { ssegment.start } else { segment.start }
            val end = if (l == eline) { esegment.start } else { segment.stop }
            node.segments.append(Segment(start, end))
            if (l == eline) {
                block.advance(end - start)
                break
            }
            block.advanceLine()
        }
        return node
    }
}

/** An opening `[` or `![` that may become a link. */
internal class LinkLabelState(val segment: Segment, val isImage: Boolean) : InlineNode() {
    var prev: LinkLabelState? = null
    var next: LinkLabelState? = null
    var first: LinkLabelState? = null
    var last: LinkLabelState? = null
}

private fun linkLabelStateLength(v: LinkLabelState?, source: String): Int {
    val last = v?.last ?: return 0
    val first = v.first ?: return 0
    return utf8Length(source.subSequence(first.segment.start, maxOf(first.segment.start, last.segment.stop)))
}

private fun pushLinkLabelState(pc: Context, v: LinkLabelState) {
    val list = pc.linkLabelState
    if (list == null) {
        v.first = v
        v.last = v
        pc.linkLabelState = v
    } else {
        val l = checkNotNull(list.last)
        list.last = v
        l.next = v
        v.prev = l
    }
}

private fun removeLinkLabelState(pc: Context, d: LinkLabelState) {
    val list = pc.linkLabelState ?: return
    if (d.prev == null) {
        val next = d.next
        if (next != null) {
            next.first = d
            next.last = d.last
            next.prev = null
            pc.linkLabelState = next
        } else {
            pc.linkLabelState = null
        }
    } else {
        checkNotNull(d.prev).next = d.next
        d.next?.prev = d.prev
        if (d.next == null) {
            list.last = d.prev
        }
    }
    d.next = null
    d.prev = null
    d.first = null
    d.last = null
}

internal val LinkFindClosureOptions = FindClosureOptions(nesting = false, newline = true, advance = true)

internal object LinkParser : InlineParser {
    override val triggers = "![]"

    override fun parse(parent: Node, block: Reader, pc: Context): Node? {
        val line = block.peekLine() ?: return null
        val segment = block.pos
        if (line[0] == '!') {
            if (line.length > 1 && line[1] == '[') {
                block.advance(1)
                pushLinkBottom(pc)
                return processLinkLabelOpen(block, segment.start + 1, true, pc)
            }
            return null
        }
        if (line[0] == '[') {
            pushLinkBottom(pc)
            return processLinkLabelOpen(block, segment.start, false, pc)
        }
        val tlist = pc.linkLabelState ?: return null
        val last = tlist.last
        if (last == null) {
            popLinkBottom(pc)
            return null
        }
        block.advance(1)
        removeLinkLabelState(pc, last)
        val lastParent = checkNotNull(last.parent)
        // goldmark measures the list it read before the removal, which may now start at another label.
        if (linkLabelStateLength(tlist, block.source) > 998) {
            mergeOrReplaceTextSegment(lastParent, last, last.segment)
            popLinkBottom(pc)
            return null
        }
        if (!last.isImage && containsLink(last)) {
            mergeOrReplaceTextSegment(lastParent, last, last.segment)
            popLinkBottom(pc)
            return null
        }
        val c = block.peek()
        val l = block.line
        val pos = block.pos
        var link: Link? = null
        var hasValue = false
        if (c == '(') {
            link = parseLink(parent, last, block, pc)
        } else if (c == '[') {
            val r = parseReferenceLink(parent, last, block, pc)
            link = r.first
            hasValue = r.second
            if (link == null && hasValue) {
                mergeOrReplaceTextSegment(lastParent, last, last.segment)
                popLinkBottom(pc)
                return null
            }
        }
        if (link == null) {
            block.setPosition(l, pos)
            val maybeReference = block.value(Segment(last.segment.stop, segment.start))
            if (utf8Length(maybeReference) > 999) {
                mergeOrReplaceTextSegment(lastParent, last, last.segment)
                popLinkBottom(pc)
                return null
            }
            val ref = pc.refs[toLinkReference(maybeReference)]
            if (ref == null) {
                mergeOrReplaceTextSegment(lastParent, last, last.segment)
                popLinkBottom(pc)
                return null
            }
            link = Link()
            processLinkLabel(parent, link, last, pc)
            link.title = ref.title
            link.destination = ref.destination
        }
        lastParent.removeChild(last)
        if (last.isImage) {
            return Image(link)
        }
        return link
    }

    private fun containsLink(n: Node?): Boolean {
        var c = n
        while (c != null) {
            if (c is Link) {
                return true
            }
            if (containsLink(c.firstChild)) {
                return true
            }
            c = c.nextSibling
        }
        return false
    }

    private fun processLinkLabelOpen(block: Reader, pos: Int, isImage: Boolean, pc: Context): LinkLabelState {
        val start = if (isImage) { pos - 1 } else { pos }
        val state = LinkLabelState(Segment(start, pos + 1), isImage)
        pushLinkLabelState(pc, state)
        block.advance(1)
        return state
    }

    private fun processLinkLabel(parent: Node, link: Link, last: LinkLabelState, pc: Context) {
        val bottom = popLinkBottom(pc)
        processDelimiters(bottom, pc)
        var c = last.nextSibling
        while (c != null) {
            val next = c.nextSibling
            parent.removeChild(c)
            link.appendChild(c)
            c = next
        }
    }

    private fun parseReferenceLink(parent: Node, last: LinkLabelState, block: Reader, pc: Context): Pair<Link?, Boolean> {
        val orgpos = block.pos
        block.advance(1)
        val segments = block.findClosure('[', ']', LinkFindClosureOptions) ?: return null to false
        var maybeReference = joinSegments(block, segments)
        if (isBlank(maybeReference)) {
            maybeReference = block.value(Segment(last.segment.stop, orgpos.start - 1))
        }
        if (utf8Length(maybeReference) > 999) {
            return null to true
        }
        val ref = pc.refs[toLinkReference(maybeReference)] ?: return null to true
        val link = Link()
        processLinkLabel(parent, link, last, pc)
        link.title = ref.title
        link.destination = ref.destination
        return link to true
    }

    private fun parseLink(parent: Node, last: LinkLabelState, block: Reader, pc: Context): Link? {
        block.advance(1)
        block.skipSpaces()
        var title: String? = null
        var destination: String? = null
        if (block.peek() == ')') {
            block.advance(1)
        } else {
            destination = parseLinkDestination(block) ?: return null
            block.skipSpaces()
            if (block.peek() == ')') {
                block.advance(1)
            } else {
                title = parseLinkTitle(block) ?: return null
                block.skipSpaces()
                if (block.peek() == ')') {
                    block.advance(1)
                } else {
                    return null
                }
            }
        }
        val link = Link()
        processLinkLabel(parent, link, last, pc)
        link.destination = destination
        link.title = title
        return link
    }

    private fun pushLinkBottom(pc: Context) {
        pc.linkBottoms.add(pc.lastDelimiter)
    }

    private fun popLinkBottom(pc: Context): Delimiter? =
        if (pc.linkBottoms.isEmpty()) { null } else { pc.linkBottoms.removeAt(pc.linkBottoms.size - 1) }

    fun closeBlock(pc: Context) {
        pc.linkBottoms.clear()
        var s = pc.linkLabelState
        while (s != null) {
            val next = s.next
            removeLinkLabelState(pc, s)
            checkNotNull(s.parent).replaceChild(s, TextNode(s.segment))
            s = next
        }
    }
}

internal fun joinSegments(block: Reader, segments: Segments): String {
    if (segments.len == 1) {
        return block.value(segments.at(0))
    }
    return buildString {
        for (i in 0 until segments.len) {
            append(block.value(segments.at(i)))
        }
    }
}

/** Returns `null` when there is no destination; an empty one is not a destination either, except in `<>`. */
internal fun parseLinkDestination(block: Reader): String? {
    block.skipSpaces()
    val line = block.peekLine() ?: return null
    if (block.peek() == '<') {
        var i = 1
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && i < line.length - 1 && isPunct(line[i + 1])) {
                i += 2
                continue
            } else if (c == '>') {
                block.advance(i + 1)
                return line.substring(1, i)
            }
            i++
        }
        return null
    }
    var opened = 0
    var i = 0
    while (i < line.length) {
        val c = line[i]
        if (c == '\\' && i < line.length - 1 && isPunct(line[i + 1])) {
            i += 2
            continue
        } else if (c == '(') {
            opened++
        } else if (c == ')') {
            opened--
            if (opened < 0) {
                break
            }
        } else if (isSpace(c)) {
            break
        }
        i++
    }
    block.advance(i)
    return if (i != 0) { line.substring(0, i) } else { null }
}

internal fun parseLinkTitle(block: Reader): String? {
    block.skipSpaces()
    val opener = block.peek()
    if (opener != '"' && opener != '\'' && opener != '(') {
        return null
    }
    val closer = if (opener == '(') { ')' } else { opener }
    block.advance(1)
    val segments = block.findClosure(opener, closer, LinkFindClosureOptions) ?: return null
    return joinSegments(block, segments)
}

/** Takes link reference definitions out of the start of a paragraph. */
internal object LinkReferenceParagraphTransformer : ParagraphTransformer {
    override fun transform(node: Paragraph, reader: Reader, pc: Context) {
        val lines = node.lines
        val block = BlockReader(reader.source, lines)
        val removes = mutableListOf<IntArray>()
        while (true) {
            val r = parseLinkReferenceDefinition(block, pc) ?: break
            removes.add(if (r[0] == r[1]) { intArrayOf(r[0], r[1] + 1) } else { r })
        }
        var offset = 0
        for (remove in removes) {
            if (lines.len == 0) {
                break
            }
            val s = lines.sliced(remove[1] - offset, lines.len)
            lines.setSliced(0, remove[0] - offset)
            lines.appendAll(s)
            offset = remove[1]
        }
        if (lines.len == 0) {
            val t = TextBlock()
            t.hasBlankPreviousLines = node.hasBlankPreviousLines
            checkNotNull(node.parent).replaceChild(node, t)
            return
        }
        node.lines = lines
    }

    private fun parseLinkReferenceDefinition(block: Reader, pc: Context): IntArray? {
        block.skipSpaces()
        var line = block.peekLine() ?: return null
        val startLine = block.line
        val iw = indentWidth(line, 0)
        if (iw.width > 3) {
            return null
        }
        var pos = iw.pos
        if (iw.width != 0) {
            pos++
        }
        if (line[pos] != '[') {
            return null
        }
        block.advance(pos + 1)
        val labelSegments = block.findClosure('[', ']', LinkFindClosureOptions) ?: return null
        val label = joinSegments(block, labelSegments)
        if (isBlank(label)) {
            return null
        }
        if (block.peek() != ':') {
            return null
        }
        block.advance(1)
        block.skipSpaces()
        val destination = parseLinkDestination(block) ?: return null
        val peeked = block.peekLine()
        val isNewLine = peeked == null || isBlank(peeked)
        var endLine = block.line
        val spaces = block.skipSpaces()
        val opener = block.peek()
        if (opener != '"' && opener != '\'' && opener != '(') {
            if (!isNewLine) {
                return null
            }
            pc.addReference(Reference(label, destination, null))
            return intArrayOf(startLine, endLine + 1)
        }
        if (spaces == 0) {
            return null
        }
        block.advance(1)
        val closer = if (opener == '(') { ')' } else { opener }
        val titleSegments = block.findClosure(opener, closer, LinkFindClosureOptions)
        if (titleSegments == null) {
            if (!isNewLine) {
                return null
            }
            pc.addReference(Reference(label, destination, null))
            block.advanceLine()
            return intArrayOf(startLine, endLine + 1)
        }
        val title = joinSegments(block, titleSegments)
        line = block.peekLine().orEmpty()
        if (block.peekLine() != null && !isBlank(line)) {
            if (!isNewLine) {
                return null
            }
            pc.addReference(Reference(label, destination, title))
            return intArrayOf(startLine, endLine)
        }
        endLine = block.line
        pc.addReference(Reference(label, destination, title))
        return intArrayOf(startLine, endLine + 1)
    }
}
