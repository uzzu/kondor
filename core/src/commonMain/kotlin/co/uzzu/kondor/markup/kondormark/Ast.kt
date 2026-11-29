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

/** An attribute such as `{#id .class}`. [value] is a String, Boolean, Double, null, or a List of values or Attributes. */
internal data class Attribute(val name: String, val value: Any?)

internal enum class WalkStatus { Stop, SkipChildren, Continue }

/** A node of the syntax tree: a doubly linked list of children, as in goldmark's ast.BaseNode. */
internal abstract class Node {
    var parent: Node? = null
    var previousSibling: Node? = null
    var nextSibling: Node? = null
    var firstChild: Node? = null
        private set
    var lastChild: Node? = null
        private set

    /** Kept the way goldmark counts, which counts some insertions twice. Only compared with 0 and 1. */
    var childCount: Int = 0
        private set
    var attributes: MutableList<Attribute>? = null
        private set

    open val isRaw: Boolean get() = false

    val hasChildren: Boolean get() = firstChild != null

    fun removeChild(v: Node) {
        if (v.parent !== this) {
            return
        }
        childCount--
        val prev = v.previousSibling
        val next = v.nextSibling
        if (prev != null) {
            prev.nextSibling = next
        } else {
            firstChild = next
        }
        if (next != null) {
            next.previousSibling = prev
        } else {
            lastChild = prev
        }
        v.parent = null
        v.previousSibling = null
        v.nextSibling = null
    }

    fun appendChild(v: Node) {
        v.parent?.removeChild(v)
        val last = lastChild
        if (last == null) {
            firstChild = v
            v.nextSibling = null
            v.previousSibling = null
        } else {
            last.nextSibling = v
            v.previousSibling = last
        }
        v.parent = this
        lastChild = v
        childCount++
    }

    fun replaceChild(v1: Node, insertee: Node) {
        insertBefore(v1, insertee)
        removeChild(v1)
    }

    fun insertAfter(v1: Node, insertee: Node) {
        insertBefore(v1.nextSibling, insertee)
    }

    fun insertBefore(v1: Node?, insertee: Node) {
        childCount++
        if (v1 == null) {
            appendChild(insertee)
            return
        }
        insertee.parent?.removeChild(insertee)
        if (v1.parent === this) {
            val prev = v1.previousSibling
            if (prev != null) {
                prev.nextSibling = insertee
                insertee.previousSibling = prev
            } else {
                firstChild = insertee
                insertee.previousSibling = null
            }
            insertee.nextSibling = v1
            v1.previousSibling = insertee
            insertee.parent = this
        }
    }

    /** Insertion sort, keeping goldmark's order for equal elements. */
    fun sortChildren(comparator: (Node, Node) -> Int) {
        var sorted: Node? = null
        var current = firstChild
        while (current != null) {
            val next = current.nextSibling
            val head = sorted
            if (head == null || comparator(head, current) >= 0) {
                current.nextSibling = head
                head?.previousSibling = current
                sorted = current
                current.previousSibling = null
            } else {
                var c: Node = head
                while (true) {
                    val n = c.nextSibling ?: break
                    if (comparator(n, current) >= 0) {
                        break
                    }
                    c = n
                }
                current.nextSibling = c.nextSibling
                current.previousSibling = c
                c.nextSibling?.previousSibling = current
                c.nextSibling = current
            }
            current = next
        }
        firstChild = sorted
        var c = firstChild
        while (c != null) {
            lastChild = c
            c = c.nextSibling
        }
    }

    fun setAttribute(name: String, value: Any?) {
        val list = attributes ?: mutableListOf<Attribute>().also { attributes = it }
        val i = list.indexOfFirst { it.name == name }
        if (i >= 0) {
            list[i] = Attribute(name, value)
        } else {
            list.add(Attribute(name, value))
        }
    }

    fun hasAttribute(name: String): Boolean = attributes?.any { it.name == name } == true

    fun attribute(name: String): Any? = attributes?.firstOrNull { it.name == name }?.value

    fun children(): Sequence<Node> = generateSequence(firstChild) { it.nextSibling }
}

internal fun walk(n: Node, walker: (Node, Boolean) -> WalkStatus): WalkStatus {
    val status = walker(n, true)
    if (status == WalkStatus.Stop) {
        return status
    }
    if (status != WalkStatus.SkipChildren) {
        var c = n.firstChild
        while (c != null) {
            if (walk(c, walker) == WalkStatus.Stop) {
                return WalkStatus.Stop
            }
            c = c.nextSibling
        }
    }
    if (walker(n, false) == WalkStatus.Stop) {
        return WalkStatus.Stop
    }
    return WalkStatus.Continue
}

internal abstract class BlockNode : Node() {
    var hasBlankPreviousLines: Boolean = false
    var lines: Segments = Segments()
}

internal abstract class InlineNode : Node()

internal class Document : BlockNode()

internal class TextBlock : BlockNode()

internal class Paragraph : BlockNode()

internal class Heading(val level: Int) : BlockNode()

internal class ThematicBreak : BlockNode()

internal class CodeBlock : BlockNode() {
    override val isRaw: Boolean get() = true
}

internal class FencedCodeBlock(val info: TextNode?) : BlockNode() {
    override val isRaw: Boolean get() = true

    /** The info string up to the first space. */
    fun language(source: String): String? {
        val v = info?.segment?.value(source) ?: return null
        val i = v.indexOf(' ')
        return if (i < 0) { v } else { v.substring(0, i) }
    }
}

internal class Blockquote : BlockNode()

internal class ListNode(val marker: Char) : BlockNode() {
    var isTight: Boolean = true
    var start: Int = 0

    val isOrdered: Boolean get() = marker == '.' || marker == ')'

    fun canContinue(marker: Char, isOrdered: Boolean): Boolean = marker == this.marker && isOrdered == this.isOrdered
}

internal class ListItem(val offset: Int) : BlockNode()

internal class HtmlBlock(val htmlBlockType: Int) : BlockNode() {
    var closureLine: Segment = Segment(-1, -1)

    override val isRaw: Boolean get() = true

    val hasClosure: Boolean get() = closureLine.start >= 0
}

internal enum class Alignment { Left, Right, Center, None }

internal class Table : BlockNode() {
    var alignments: List<Alignment> = emptyList()
}

internal class TableHeader : BlockNode()

internal class TableRow : BlockNode()

internal class TableCell : BlockNode() {
    var alignment: Alignment = Alignment.None
}

internal class DefinitionList(var offset: Int, var temporaryParagraph: Paragraph?) : BlockNode()

internal class DefinitionTerm : BlockNode()

internal class DefinitionDescription : BlockNode() {
    var isTight: Boolean = false
}

internal class Footnote(val ref: String) : BlockNode() {
    var index: Int = -1
}

internal class FootnoteList : BlockNode() {
    var count: Int = 0
}

internal class TextNode(var segment: Segment) : InlineNode() {
    var softLineBreak: Boolean = false
    var hardLineBreak: Boolean = false
    private var raw = false

    override val isRaw: Boolean get() = raw

    fun value(source: String): String = segment.value(source)

    companion object {
        fun raw(segment: Segment): TextNode = TextNode(segment).also { it.raw = true }
    }
}

/** A text that is not in the source, such as a typographic substitution. */
internal class StringNode(val value: String, val isCode: Boolean = false) : InlineNode()

internal class CodeSpan : InlineNode() {
    fun isBlank(source: String): Boolean = children().all { isBlankText((it as TextNode).value(source)) }
}

internal class Emphasis(val level: Int) : InlineNode()

internal open class Link : InlineNode() {
    var destination: String? = null
    var title: String? = null
}

internal class Image(link: Link) : InlineNode() {
    val destination: String? = link.destination
    val title: String? = link.title

    init {
        var n = link.firstChild
        while (n != null) {
            val next = n.nextSibling
            link.removeChild(n)
            appendChild(n)
            n = next
        }
    }
}

internal enum class AutoLinkType { Email, Url }

internal class AutoLink(val autoLinkType: AutoLinkType, private val value: TextNode) : InlineNode() {
    var protocol: String? = null

    fun url(source: String): String {
        val p = protocol ?: return value.value(source)
        return p + "://" + value.value(source)
    }

    fun label(source: String): String = value.value(source)
}

internal class RawHtml : InlineNode() {
    val segments: Segments = Segments()
}

internal class Strikethrough : InlineNode()

internal class TaskCheckBox(val isChecked: Boolean) : InlineNode()

internal class FootnoteLink(val index: Int) : InlineNode() {
    var refCount: Int = 0
    var refIndex: Int = 0
}

internal class FootnoteBacklink(val index: Int) : InlineNode() {
    var refCount: Int = 0
    var refIndex: Int = 0
}

internal fun mergeOrAppendTextSegment(parent: Node, s: Segment) {
    val t = parent.lastChild as? TextNode
    if (t != null && t.segment.stop == s.start && !t.softLineBreak) {
        t.segment = t.segment.withStop(s.stop)
    } else {
        parent.appendChild(TextNode(s))
    }
}

internal fun mergeOrReplaceTextSegment(parent: Node, n: Node, s: Segment) {
    val t = n.previousSibling as? TextNode
    if (t != null && t.segment.stop == s.start && !t.softLineBreak) {
        t.segment = t.segment.withStop(s.stop)
        parent.removeChild(n)
    } else {
        parent.replaceChild(n, TextNode(s))
    }
}

private fun isBlankText(s: String): Boolean = isBlank(s)
