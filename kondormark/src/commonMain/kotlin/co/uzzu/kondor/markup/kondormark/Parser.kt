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

// Parser states, as in goldmark's parser.State.
internal const val StateNone = 1
internal const val StateContinue = 2
internal const val StateClose = 4
internal const val StateHasChildren = 8
internal const val StateNoChildren = 16
internal const val StateRequireParagraph = 32

internal data class Opened(val node: BlockNode, val state: Int)

internal interface BlockParser {
    /** Characters that may start this block, or `null` to try it on every line. */
    val triggers: String?
    val canInterruptParagraph: Boolean
    val canAcceptIndentedLine: Boolean

    fun open(parent: Node, reader: Reader, pc: Context): Opened?

    fun continueBlock(node: BlockNode, reader: Reader, pc: Context): Int

    fun close(node: BlockNode, reader: Reader, pc: Context) {}
}

internal interface InlineParser {
    val triggers: String

    fun parse(parent: Node, block: Reader, pc: Context): Node?
}

internal interface ParagraphTransformer {
    fun transform(node: Paragraph, reader: Reader, pc: Context)
}

internal interface AstTransformer {
    fun transform(node: Document, reader: Reader, pc: Context)
}

internal data class Reference(val label: String, val destination: String, val title: String?)

internal data class Block(val node: BlockNode, val parser: BlockParser)

/**
 * The opened blocks as a Go slice: views share one backing list, so a view taken before blocks were closed and
 * reopened sees the replacements, which goldmark's parser relies on.
 */
internal class BlockSlice(private val store: MutableList<Block>, val size: Int) {
    fun at(i: Int): Block {
        check(i < size) { "index out of range" }
        return store[i]
    }

    fun lastOrNull(): Block? = if (size == 0) { null } else { store[size - 1] }

    /** `s[0:to]` */
    fun slice(to: Int): BlockSlice = BlockSlice(store, to)

    /** `append(s, b)` */
    fun append(b: Block): BlockSlice {
        if (size < store.size) {
            store[size] = b
        } else {
            store.add(b)
        }
        return BlockSlice(store, size + 1)
    }

    /** `append(s[0:to], s[from:]...)` */
    fun remove(to: Int, from: Int): BlockSlice {
        val n = size - from
        for (k in 0 until n) {
            store[to + k] = store[from + k]
        }
        return BlockSlice(store, to + n)
    }
}

/** Generates heading ids. */
internal interface Ids {
    fun generate(value: String, isHeading: Boolean): String

    fun put(value: String)
}

/** The state of one parse, with the values goldmark keeps under context keys as fields. */
internal class Context(val ids: Ids) {
    val refs = mutableMapOf<String, Reference>()
    var blockOffset = -1
    var blockIndent = -1
    var firstDelimiter: Delimiter? = null
        private set
    var lastDelimiter: Delimiter? = null
        private set
    var openedBlocks = BlockSlice(mutableListOf(), 0)

    var fenceData: FenceData? = null
    var temporaryParagraph: Paragraph? = null
    var skipListParser = false
    var emptyListItemWithBlankLines = false
    var linkLabelState: LinkLabelState? = null
    val linkBottoms = mutableListOf<Delimiter?>()
    val escapedPipeCells = mutableListOf<EscapedPipeCell>()
    var unclosedSingle = 0
    var unclosedDouble = 0
    var footnoteList: FootnoteList? = null
    var footnoteLinks: MutableList<FootnoteLink>? = null

    val isInLinkLabel: Boolean get() = linkLabelState != null

    val lastOpenedBlock: Block? get() = openedBlocks.lastOrNull()

    fun addReference(ref: Reference) {
        refs.getOrPut(toLinkReference(ref.label)) { ref }
    }

    fun pushDelimiter(d: Delimiter) {
        val l = lastDelimiter
        if (firstDelimiter == null || l == null) {
            firstDelimiter = d
            lastDelimiter = d
        } else {
            lastDelimiter = d
            l.nextDelimiter = d
            d.previousDelimiter = l
        }
    }

    fun removeDelimiter(d: Delimiter) {
        val prev = d.previousDelimiter
        if (prev == null) {
            firstDelimiter = d.nextDelimiter
        } else {
            prev.nextDelimiter = d.nextDelimiter
            d.nextDelimiter?.previousDelimiter = prev
        }
        if (d.nextDelimiter == null) {
            lastDelimiter = prev
        }
        firstDelimiter?.previousDelimiter = null
        lastDelimiter?.nextDelimiter = null
        d.nextDelimiter = null
        d.previousDelimiter = null
        val parent = checkNotNull(d.parent)
        if (d.length != 0) {
            mergeOrReplaceTextSegment(parent, d, d.segment)
        } else {
            parent.removeChild(d)
        }
    }

    fun clearDelimiters(bottom: Node?) {
        var c: Node? = lastDelimiter ?: return
        while (c != null && c !== bottom) {
            val prev = c.previousSibling
            if (c is Delimiter) {
                removeDelimiter(c)
            }
            c = prev
        }
    }
}

private const val LineBreakHard = 1
private const val LineBreakSoft = 2
private const val LineBreakVisible = 4

private data class LineStat(val lineNum: Int, val level: Int, val isBlank: Boolean)

private fun isBlankLine(lineNum: Int, level: Int, stats: List<LineStat>): Boolean {
    var ret = true
    var i = stats.size - 1 - level
    while (i >= 0) {
        ret = false
        val s = stats[i]
        if (s.lineNum == lineNum) {
            if (s.level < level && s.isBlank) {
                return true
            } else if (s.level == level) {
                return s.isBlank
            }
        }
        if (s.lineNum < lineNum) {
            return ret
        }
        i--
    }
    return ret
}

private enum class OpenResult { ParagraphContinuation, NewBlocksOpened, NoBlocksOpened }

/** goldmark's parser, configured with the block and inline parsers listed by the caller in priority order. */
internal class Parser(
    blockParsers: List<BlockParser>,
    inlineParsers: List<InlineParser>,
    private val paragraphTransformers: List<ParagraphTransformer>,
    private val astTransformers: List<AstTransformer>,
    private val closeBlockers: List<LinkParser>,
) {
    private val freeBlockParsers = blockParsers.filter { it.triggers == null }
    private val blockParsersByChar: Map<Char, List<BlockParser>> = buildMap {
        for (bp in blockParsers) {
            bp.triggers?.forEach { c -> put(c, (get(c) ?: emptyList()).toMutableList().apply { add(bp) }) }
        }
        for (key in keys.toList()) {
            put(key, getValue(key).toMutableList().apply { addAll(freeBlockParsers) })
        }
    }
    private val inlineParsersByChar: Map<Char, List<InlineParser>> = buildMap {
        for (ip in inlineParsers) {
            ip.triggers.forEach { c -> put(c, (get(c) ?: emptyList()).toMutableList().apply { add(ip) }) }
        }
    }

    fun parse(source: String, pc: Context): Document {
        val reader = SourceReader(source)
        val root = Document()
        parseBlocks(root, reader, pc)
        val blockReader = BlockReader(source, null)
        walkBlock(root) { parseBlock(blockReader, it, pc) }
        for (at in astTransformers) {
            at.transform(root, reader, pc)
        }
        return root
    }

    private fun walkBlock(block: Node, cb: (Node) -> Unit) {
        var c = block.firstChild
        while (c != null) {
            walkBlock(c, cb)
            c = c.nextSibling
        }
        cb(block)
    }

    private fun transformParagraph(node: Paragraph, reader: Reader, pc: Context): Boolean {
        for (pt in paragraphTransformers) {
            pt.transform(node, reader, pc)
            if (node.parent == null) {
                return true
            }
        }
        return false
    }

    private fun closeBlocks(from: Int, to: Int, reader: Reader, pc: Context) {
        val blocks = pc.openedBlocks
        for (i in from downTo to) {
            val node = blocks.at(i).node
            if (node is Paragraph && node.parent != null) {
                transformParagraph(node, reader, pc)
            }
            if (node.parent != null) {
                blocks.at(i).parser.close(node, reader, pc)
            }
        }
        pc.openedBlocks = if (from == blocks.size - 1) { blocks.slice(to) } else { blocks.remove(to, from + 1) }
    }

    private fun openBlocks(initialParent: Node, blankLine: Boolean, reader: Reader, pc: Context): OpenResult {
        var parent = initialParent
        var result = OpenResult.NoBlocksOpened
        var continuable = false
        var lastBlock = pc.lastOpenedBlock
        if (lastBlock != null) {
            continuable = lastBlock.node is Paragraph
        }
        retry@ while (true) {
            val line = reader.peekLine()
            val iw = indentWidth(line.orEmpty(), reader.lineOffset())
            val w = iw.width
            val pos = iw.pos
            if (w >= (line?.length ?: 0)) {
                pc.blockOffset = -1
                pc.blockIndent = -1
            } else {
                pc.blockOffset = pos
                pc.blockIndent = w
            }
            if (line == null || line[0] == '\n') {
                break
            }
            var bps = freeBlockParsers
            if (pos < line.length) {
                bps = blockParsersByChar[line[pos]] ?: freeBlockParsers
            }
            for (bp in bps) {
                if (continuable && result == OpenResult.NoBlocksOpened && !bp.canInterruptParagraph) {
                    continue
                }
                if (w > 3 && !bp.canAcceptIndentedLine) {
                    continue
                }
                lastBlock = pc.lastOpenedBlock
                val last = lastBlock?.node
                val opened = bp.open(parent, reader, pc) ?: continue
                val node = opened.node
                if (opened.state and StateRequireParagraph != 0) {
                    if (last != null && last === parent.lastChild) {
                        checkNotNull(lastBlock).parser.close(last, reader, pc)
                        pc.openedBlocks = pc.openedBlocks.slice(pc.openedBlocks.size - 1)
                        if (transformParagraph(last as Paragraph, reader, pc)) {
                            continuable = false
                            continue@retry
                        }
                    }
                }
                node.hasBlankPreviousLines = blankLine
                if (last != null && last.parent == null) {
                    val lastPos = pc.openedBlocks.size - 1
                    closeBlocks(lastPos, lastPos, reader, pc)
                }
                parent.appendChild(node)
                result = OpenResult.NewBlocksOpened
                pc.openedBlocks = pc.openedBlocks.append(Block(node, bp))
                if (opened.state and StateHasChildren != 0) {
                    parent = node
                    continue@retry
                }
                break
            }
            break
        }
        if (result == OpenResult.NoBlocksOpened && continuable) {
            val lb = checkNotNull(lastBlock)
            val state = lb.parser.continueBlock(lb.node, reader, pc)
            if (state and StateContinue != 0) {
                result = OpenResult.ParagraphContinuation
            }
        }
        return result
    }

    private fun parseBlocks(parent: Node, reader: Reader, pc: Context) {
        pc.openedBlocks = BlockSlice(mutableListOf(), 0)
        val blankLines = mutableListOf<LineStat>()
        while (true) {
            val skipped = reader.skipBlankLines()
            if (!skipped.ok) {
                return
            }
            val lineNum = reader.line
            if (skipped.lines != 0) {
                blankLines.clear()
                for (i in 0 until pc.openedBlocks.size) {
                    blankLines.add(LineStat(lineNum - 1, i, true))
                }
            }
            var blank = isBlankLine(lineNum - 1, 0, blankLines)
            if (openBlocks(parent, blank, reader, pc) != OpenResult.NewBlocksOpened) {
                return
            }
            reader.advanceLine()
            while (true) {
                val openedBlocks = pc.openedBlocks
                val l = openedBlocks.size
                if (l == 0) {
                    break
                }
                var lastIndex = l - 1
                for (i in 0 until l) {
                    val be = openedBlocks.at(i)
                    val line = reader.peekLine()
                    if (line == null) {
                        closeBlocks(lastIndex, 0, reader, pc)
                        reader.advanceLine()
                        return
                    }
                    val ln = reader.line
                    blankLines.add(LineStat(ln, i, isBlank(line)))
                    if (be.node !is Paragraph) {
                        val state = be.parser.continueBlock(be.node, reader, pc)
                        if (state and StateContinue != 0) {
                            if (state and StateHasChildren != 0 && i == lastIndex) {
                                blank = isBlankLine(ln - 1, i, blankLines)
                                openBlocks(be.node, blank, reader, pc)
                                break
                            }
                            continue
                        }
                    }
                    blank = isBlankLine(ln - 1, i, blankLines)
                    val thisParent = if (i != 0) { openedBlocks.at(i - 1).node } else { parent }
                    val lastNode = openedBlocks.at(lastIndex).node
                    val result = openBlocks(thisParent, blank, reader, pc)
                    if (result != OpenResult.ParagraphContinuation) {
                        if (openedBlocks.at(lastIndex).node !== lastNode) {
                            lastIndex--
                        }
                        closeBlocks(lastIndex, i, reader, pc)
                    }
                    break
                }
                reader.advanceLine()
            }
        }
    }

    private fun parseBlock(block: BlockReader, parent: Node, pc: Context) {
        if (parent.isRaw) {
            return
        }
        val source = block.source
        block.reset((parent as BlockNode).lines)
        var escaped = false
        lines@ while (true) {
            val line = block.peekLine() ?: break
            var lineLength = line.length
            var flags = 0
            val hasNewLine = line[lineLength - 1] == '\n'
            if (((lineLength >= 3 && line[lineLength - 2] == '\\' && line[lineLength - 3] != '\\') ||
                    (lineLength == 2 && line[lineLength - 2] == '\\')) && hasNewLine
            ) {
                lineLength -= 2
                flags = flags or LineBreakHard or LineBreakVisible
            } else if (((lineLength >= 4 && line[lineLength - 3] == '\\' && line[lineLength - 2] == '\r' &&
                        line[lineLength - 4] != '\\') ||
                    (lineLength == 3 && line[lineLength - 3] == '\\' && line[lineLength - 2] == '\r')) && hasNewLine
            ) {
                lineLength -= 3
                flags = flags or LineBreakHard or LineBreakVisible
            } else if (lineLength >= 3 && line[lineLength - 3] == ' ' && line[lineLength - 2] == ' ' && hasNewLine) {
                lineLength -= 3
                flags = flags or LineBreakHard
            } else if (lineLength >= 4 && line[lineLength - 4] == ' ' && line[lineLength - 3] == ' ' &&
                line[lineLength - 2] == '\r' && hasNewLine
            ) {
                lineLength -= 4
                flags = flags or LineBreakHard
            } else if (hasNewLine) {
                flags = flags or LineBreakSoft
            }
            val l = block.line
            var startPosition = block.pos
            var n = 0
            var i = 0
            while (i < lineLength) {
                val c = line[i]
                if (c == '\n') {
                    break
                }
                val isSpace = isSpace(c) && c != '\r' && c != '\n'
                val isPunct = isPunct(c)
                if ((isPunct && !escaped) || isSpace || i == 0) {
                    val parserChar = if (isSpace || (i == 0 && !isPunct)) { ' ' } else { c }
                    val ips = inlineParsersByChar[parserChar]
                    if (ips != null) {
                        block.advance(n)
                        n = 0
                        val savedLine = block.line
                        val savedPosition = block.pos
                        if (i != 0) {
                            mergeOrAppendTextSegment(parent, startPosition.between(block.pos))
                            startPosition = block.pos
                        }
                        var inlineNode: Node? = null
                        for (ip in ips) {
                            inlineNode = ip.parse(parent, block, pc)
                            if (inlineNode != null) {
                                break
                            }
                            block.setPosition(savedLine, savedPosition)
                        }
                        if (inlineNode != null) {
                            parent.appendChild(inlineNode)
                            continue@lines
                        }
                    }
                }
                if (escaped) {
                    escaped = false
                    n++
                    i++
                    continue
                }
                if (c == '\\') {
                    escaped = true
                    n++
                    i++
                    continue
                }
                escaped = false
                n++
                i++
            }
            if (n != 0) {
                block.advance(n)
            }
            if (l != block.line) {
                continue
            }
            val diff = startPosition.between(block.pos)
            val text = if (flags and (LineBreakHard or LineBreakVisible) == LineBreakHard or LineBreakVisible) {
                TextNode(diff)
            } else {
                TextNode(diff.trimRightSpace(source))
            }
            text.softLineBreak = flags and LineBreakSoft != 0
            text.hardLineBreak = flags and LineBreakHard != 0
            parent.appendChild(text)
            block.advanceLine()
        }
        processDelimiters(null, pc)
        for (ip in closeBlockers) {
            ip.closeBlock(pc)
        }
    }
}
