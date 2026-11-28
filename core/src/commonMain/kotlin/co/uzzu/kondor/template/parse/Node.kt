// Nodes keep identity semantics: the escaper tracks them by reference.
@file:Suppress("UseDataClass")

package co.uzzu.kondor.template.parse

/** Nodes of a parsed template. Mirrors the node types of Go's text/template/parse. */
sealed interface Node {
    val pos: Int
}

class ListNode(override val pos: Int, val nodes: MutableList<Node> = ArrayList()) : Node

class TextNode(override val pos: Int, var text: String) : Node

class CommentNode(override val pos: Int, val text: String) : Node

class PipeNode(
    override val pos: Int,
    val line: Int,
    var isAssign: Boolean = false,
    val decl: MutableList<VariableNode> = ArrayList(),
    val cmds: MutableList<CommandNode> = ArrayList(),
) : Node

class ActionNode(override val pos: Int, val line: Int, val pipe: PipeNode) : Node

class CommandNode(override val pos: Int, val args: MutableList<Node> = ArrayList()) : Node

class IdentifierNode(override val pos: Int, val ident: String) : Node

/** A variable with an optional field chain: `$x.A.B` has ident `["$x", "A", "B"]`. */
class VariableNode(override val pos: Int, val ident: List<String>) : Node

class DotNode(override val pos: Int) : Node

class NilNode(override val pos: Int) : Node

/** A field chain on dot: `.A.B` has ident `["A", "B"]`. */
class FieldNode(override val pos: Int, val ident: List<String>) : Node

/** A field chain on an arbitrary term, e.g. `(pipeline).A.B`. */
class ChainNode(override val pos: Int, val node: Node, val field: MutableList<String> = ArrayList()) : Node

class BoolNode(override val pos: Int, val value: Boolean) : Node

class NumberNode(
    override val pos: Int,
    val text: String,
    val isInt: Boolean,
    val isFloat: Boolean,
    val intValue: Long,
    val floatValue: Double,
) : Node

class StringNode(override val pos: Int, val quoted: String, val text: String) : Node

class EndNode(override val pos: Int) : Node

class ElseNode(override val pos: Int, val line: Int) : Node

enum class BranchKind { If, Range, With }

class BranchNode(
    val kind: BranchKind,
    override val pos: Int,
    val line: Int,
    val pipe: PipeNode,
    val list: ListNode,
    val elseList: ListNode?,
) : Node

class BreakNode(override val pos: Int, val line: Int) : Node

class ContinueNode(override val pos: Int, val line: Int) : Node

class TemplateNode(override val pos: Int, val line: Int, var name: String, val pipe: PipeNode?) : Node

/** A parsed template body together with its name. */
class Tree(val name: String, val root: ListNode, val parseName: String = name)

/** Deep-copies a list node, like Go's `CopyList`. */
fun ListNode.copyList(): ListNode = deepCopy() as ListNode

@Suppress("CyclomaticComplexMethod")
fun Node.deepCopy(): Node = when (this) {
    is ListNode -> {
        ListNode(pos, nodes.mapTo(ArrayList()) { it.deepCopy() })
    }
    is TextNode -> {
        TextNode(pos, text)
    }
    is CommentNode -> {
        CommentNode(pos, text)
    }
    is PipeNode -> {
        PipeNode(
            pos,
            line,
            isAssign,
            decl.mapTo(ArrayList()) { it.deepCopy() as VariableNode },
            cmds.mapTo(ArrayList()) { it.deepCopy() as CommandNode },
        )
    }
    is ActionNode -> {
        ActionNode(pos, line, pipe.deepCopy() as PipeNode)
    }
    is CommandNode -> {
        CommandNode(pos, args.mapTo(ArrayList()) { it.deepCopy() })
    }
    is IdentifierNode -> {
        IdentifierNode(pos, ident)
    }
    is VariableNode -> {
        VariableNode(pos, ident)
    }
    is DotNode -> {
        DotNode(pos)
    }
    is NilNode -> {
        NilNode(pos)
    }
    is FieldNode -> {
        FieldNode(pos, ident)
    }
    is ChainNode -> {
        ChainNode(pos, node.deepCopy(), field.toMutableList())
    }
    is BoolNode -> {
        BoolNode(pos, value)
    }
    is NumberNode -> {
        NumberNode(pos, text, isInt, isFloat, intValue, floatValue)
    }
    is StringNode -> {
        StringNode(pos, quoted, text)
    }
    is EndNode -> {
        EndNode(pos)
    }
    is ElseNode -> {
        ElseNode(pos, line)
    }
    is BranchNode -> {
        BranchNode(kind, pos, line, pipe.deepCopy() as PipeNode, list.copyList(), elseList?.copyList())
    }
    is BreakNode -> {
        BreakNode(pos, line)
    }
    is ContinueNode -> {
        ContinueNode(pos, line)
    }
    is TemplateNode -> {
        TemplateNode(pos, line, name, pipe?.deepCopy() as? PipeNode)
    }
}

/** Returns true when the tree contains only white space and comments. */
fun isEmptyTree(node: Node?): Boolean = when (node) {
    null, is CommentNode -> {
        true
    }
    is ListNode -> {
        node.nodes.all { isEmptyTree(it) }
    }
    is TextNode -> {
        node.text.isBlank()
    }
    else -> {
        false
    }
}

/** Renders a node back to template source, as Go's `String()` methods do. */
@Suppress("CyclomaticComplexMethod")
fun Node.source(): String = when (this) {
    is ListNode -> {
        nodes.joinToString("") { it.source() }
    }
    is TextNode -> {
        text
    }
    is CommentNode -> {
        "{{$text}}"
    }
    is PipeNode -> {
        pipeSource()
    }
    is ActionNode -> {
        "{{${pipe.source()}}}"
    }
    is CommandNode -> {
        args.joinToString(" ") { if (it is PipeNode) { "(${it.source()})" } else it.source() }
    }
    is IdentifierNode -> {
        ident
    }
    is VariableNode -> {
        ident.joinToString(".")
    }
    is DotNode -> {
        "."
    }
    is NilNode -> {
        "nil"
    }
    is FieldNode -> {
        ident.joinToString("") { ".$it" }
    }
    is ChainNode -> {
        val head = if (node is PipeNode) { "(${node.source()})" } else node.source()
        head + field.joinToString("") { ".$it" }
    }
    is BoolNode -> {
        value.toString()
    }
    is NumberNode -> {
        text
    }
    is StringNode -> {
        quoted
    }
    is EndNode -> {
        "{{end}}"
    }
    is ElseNode -> {
        "{{else}}"
    }
    is BranchNode -> {
        branchSource()
    }
    is BreakNode -> {
        "{{break}}"
    }
    is ContinueNode -> {
        "{{continue}}"
    }
    is TemplateNode -> {
        if (pipe == null) { "{{template \"$name\"}}" } else { "{{template \"$name\" ${pipe.source()}}}" }
    }
}

private fun PipeNode.pipeSource(): String {
    val sb = StringBuilder()
    if (decl.isNotEmpty()) {
        sb.append(decl.joinToString(", ") { it.source() })
        sb.append(if (isAssign) { " = " } else { " := " })
    }
    sb.append(cmds.joinToString(" | ") { it.source() })
    return sb.toString()
}

private fun BranchNode.branchSource(): String {
    val keyword = kind.name.lowercase()
    val sb = StringBuilder("{{$keyword ${pipe.source()}}}${list.source()}")
    if (elseList != null) {
        sb.append("{{else}}").append(elseList.source())
    }
    return sb.append("{{end}}").toString()
}
