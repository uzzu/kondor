package co.uzzu.kondor.template.parse

class ParseException(message: String) : RuntimeException(message)

/**
 * Parses template source into trees, the way Go's text/template/parse does.
 *
 * Every `define` and `block` creates another tree, so [parse] returns all trees by name.
 * [hasFunction] decides which identifiers are known functions.
 */
class Parser(
    private val name: String,
    private val text: String,
    private val hasFunction: (String) -> Boolean,
    private val leftDelim: String = "{{",
    private val rightDelim: String = "}}",
) {
    private lateinit var items: List<Item>
    private var index = 0
    private var vars = mutableListOf("$")
    private var rangeDepth = 0
    private var currentName = name

    private var treeSet: MutableMap<String, Tree> = LinkedHashMap()

    fun parse(into: MutableMap<String, Tree> = LinkedHashMap()): MutableMap<String, Tree> {
        treeSet = into
        items = Lexer(name, text, leftDelim, rightDelim).items()
        val root = ListNode(peek().pos)
        while (peek().type != ItemType.Eof) {
            if (peek().type == ItemType.LeftDelim) {
                val delim = next()
                if (nextNonSpace().type == ItemType.Define) {
                    parseDefinition()
                    continue
                }
                backupTo(delim)
            }
            when (val n = textOrAction()) {
                is EndNode, is ElseNode -> {
                    fail("unexpected ${n.source()}")
                }
                else -> {
                    root.nodes += n
                }
            }
        }
        add(Tree(name, root))
        return treeSet
    }

    private fun add(tree: Tree) {
        val existing = treeSet[tree.name]
        if (existing == null || isEmptyTree(existing.root)) {
            treeSet[tree.name] = tree
            return
        }
        if (!isEmptyTree(tree.root)) {
            fail("template: multiple definition of template \"${tree.name}\"")
        }
    }

    private fun fail(message: String): Nothing {
        val line = items.getOrNull(maxOf(0, index - 1))?.line ?: 0
        throw ParseException("template: $currentName:$line: $message")
    }

    private fun next(): Item = items[index++]

    private fun peek(): Item = items[index]

    private fun backup() {
        index--
    }

    private fun backupTo(item: Item) {
        index = items.lastIndexOf(item)
    }

    private fun nextNonSpace(): Item {
        var token = next()
        while (token.type == ItemType.Space) {
            token = next()
        }
        if (token.type == ItemType.Error) {
            fail(token.value)
        }
        return token
    }

    private fun peekNonSpace(): Item {
        val token = nextNonSpace()
        backup()
        return token
    }

    private fun expect(type: ItemType, context: String): Item {
        val token = nextNonSpace()
        if (token.type != type) {
            unexpected(token, context)
        }
        return token
    }

    private fun unexpected(token: Item, context: String): Nothing {
        if (token.type == ItemType.Error) {
            fail(token.value)
        }
        fail("unexpected ${describe(token)} in $context")
    }

    private fun describe(token: Item): String = when (token.type) {
        ItemType.Eof -> {
            "EOF"
        }
        ItemType.Text -> {
            "\"${token.value}\""
        }
        ItemType.RightDelim, ItemType.LeftDelim -> {
            "\"${token.value}\""
        }
        else -> {
            "<${token.value}>"
        }
    }

    private fun parseDefinition() {
        val context = "define clause"
        val token = nextNonSpace()
        if (token.type != ItemType.String && token.type != ItemType.RawString) {
            unexpected(token, context)
        }
        val defName = Strings.unquote(token.value) ?: fail("invalid syntax")
        expect(ItemType.RightDelim, context)
        val saved = Triple(vars, rangeDepth, currentName)
        vars = mutableListOf("$")
        rangeDepth = 0
        currentName = defName
        val (list, end) = itemList()
        if (end !is EndNode) {
            fail("unexpected ${end.source()} in $context")
        }
        add(Tree(defName, list, name))
        vars = saved.first
        rangeDepth = saved.second
        currentName = saved.third
    }

    private fun itemList(): Pair<ListNode, Node> {
        val list = ListNode(peekNonSpace().pos)
        while (peekNonSpace().type != ItemType.Eof) {
            val n = textOrAction()
            if (n is EndNode || n is ElseNode) {
                return list to n
            }
            list.nodes += n
        }
        fail("unexpected EOF")
    }

    private fun textOrAction(): Node {
        val token = nextNonSpace()
        return when (token.type) {
            ItemType.Text -> {
                TextNode(token.pos, token.value)
            }
            ItemType.LeftDelim -> {
                action()
            }
            ItemType.Comment -> {
                CommentNode(token.pos, token.value)
            }
            else -> {
                unexpected(token, "input")
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun action(): Node {
        val token = nextNonSpace()
        return when (token.type) {
            ItemType.Block -> {
                blockControl()
            }
            ItemType.Break -> {
                loopControl("break") { BreakNode(token.pos, token.line) }
            }
            ItemType.Continue -> {
                loopControl("continue") { ContinueNode(token.pos, token.line) }
            }
            ItemType.Else -> {
                elseControl()
            }
            ItemType.End -> {
                EndNode(expect(ItemType.RightDelim, "end").pos)
            }
            ItemType.If -> {
                control(BranchKind.If)
            }
            ItemType.Range -> {
                control(BranchKind.Range)
            }
            ItemType.Template -> {
                templateControl()
            }
            ItemType.With -> {
                control(BranchKind.With)
            }
            else -> {
                backup()
                val start = peek()
                ActionNode(start.pos, start.line, pipeline("command", ItemType.RightDelim))
            }
        }
    }

    private fun loopControl(keyword: String, node: () -> Node): Node {
        val next = nextNonSpace()
        if (next.type != ItemType.RightDelim) {
            unexpected(next, "{{$keyword}}")
        }
        if (rangeDepth == 0) {
            fail("{{$keyword}} outside {{range}}")
        }
        return node()
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth", "LoopWithTooManyJumpStatements")
    private fun pipeline(context: String, end: ItemType): PipeNode {
        val first = peekNonSpace()
        val pipe = PipeNode(first.pos, first.line)
        decls@ while (true) {
            val v = peekNonSpace()
            if (v.type != ItemType.Variable) {
                break
            }
            next()
            val tokenAfterVariable = peek()
            val nextToken = peekNonSpace()
            when {
                nextToken.type == ItemType.Assign || nextToken.type == ItemType.Declare -> {
                    pipe.isAssign = nextToken.type == ItemType.Assign
                    nextNonSpace()
                    pipe.decl += VariableNode(v.pos, listOf(v.value))
                    vars += v.value
                }
                nextToken.type == ItemType.Char && nextToken.value == "," -> {
                    nextNonSpace()
                    pipe.decl += VariableNode(v.pos, listOf(v.value))
                    vars += v.value
                    if (context == "range" && pipe.decl.size < 2) {
                        when (peekNonSpace().type) {
                            ItemType.Variable, ItemType.RightDelim, ItemType.RightParen -> {
                                continue@decls
                            }
                            else -> {
                                fail("range can only initialize variables")
                            }
                        }
                    }
                    fail("too many declarations in $context")
                }
                tokenAfterVariable.type == ItemType.Space -> {
                    backupTo(v)
                }
                else -> {
                    backupTo(v)
                }
            }
            break
        }
        while (true) {
            val token = nextNonSpace()
            when (token.type) {
                end -> {
                    checkPipeline(pipe, context)
                    return pipe
                }
                in OperandStarts -> {
                    backup()
                    pipe.cmds += command()
                }
                else -> {
                    unexpected(token, context)
                }
            }
        }
    }

    @Suppress("ComplexCondition")
    private fun checkPipeline(pipe: PipeNode, context: String) {
        if (pipe.cmds.isEmpty()) {
            fail("missing value for $context")
        }
        pipe.cmds.drop(1).forEachIndexed { i, c ->
            val head = c.args[0]
            if (head is BoolNode || head is DotNode || head is NilNode || head is NumberNode || head is StringNode) {
                fail("non executable command in pipeline stage ${i + 2}")
            }
        }
    }

    private fun control(kind: BranchKind): BranchNode {
        val context = kind.name.lowercase()
        val varCount = vars.size
        val pipe = pipeline(context, ItemType.RightDelim)
        if (kind == BranchKind.Range) {
            rangeDepth++
        }
        var (list, next) = itemList()
        if (kind == BranchKind.Range) {
            rangeDepth--
        }
        var elseList: ListNode? = null
        if (next is ElseNode) {
            val chained = when {
                kind == BranchKind.If && peek().type == ItemType.If -> {
                    BranchKind.If
                }
                kind == BranchKind.With && peek().type == ItemType.With -> {
                    BranchKind.With
                }
                else -> {
                    null
                }
            }
            if (chained != null) {
                next()
                elseList = ListNode(next.pos)
                elseList.nodes += control(chained)
            } else {
                val pair = itemList()
                elseList = pair.first
                next = pair.second
                if (next !is EndNode) {
                    fail("expected end; found ${next.source()}")
                }
            }
        }
        vars = vars.subList(0, varCount).toMutableList()
        return BranchNode(kind, pipe.pos, pipe.line, pipe, list, elseList)
    }

    private fun elseControl(): Node {
        val peek = peekNonSpace()
        if (peek.type == ItemType.If || peek.type == ItemType.With) {
            return ElseNode(peek.pos, peek.line)
        }
        val token = expect(ItemType.RightDelim, "else")
        return ElseNode(token.pos, token.line)
    }

    private fun blockControl(): Node {
        val context = "block clause"
        val token = nextNonSpace()
        val blockName = templateName(token, context)
        val pipe = pipeline(context, ItemType.RightDelim)
        val saved = Triple(vars, rangeDepth, currentName)
        vars = mutableListOf("$")
        rangeDepth = 0
        currentName = blockName
        val (list, end) = itemList()
        if (end !is EndNode) {
            fail("unexpected ${end.source()} in $context")
        }
        vars = saved.first
        rangeDepth = saved.second
        currentName = saved.third
        add(Tree(blockName, list, name))
        return TemplateNode(token.pos, token.line, blockName, pipe)
    }

    private fun templateControl(): Node {
        val context = "template clause"
        val token = nextNonSpace()
        val templateName = templateName(token, context)
        var pipe: PipeNode? = null
        if (nextNonSpace().type != ItemType.RightDelim) {
            backup()
            pipe = pipeline(context, ItemType.RightDelim)
        }
        return TemplateNode(token.pos, token.line, templateName, pipe)
    }

    private fun templateName(token: Item, context: String): String {
        if (token.type != ItemType.String && token.type != ItemType.RawString) {
            unexpected(token, context)
        }
        return Strings.unquote(token.value) ?: fail("invalid syntax")
    }

    @Suppress("UnconditionalJumpStatementInLoop")
    private fun command(): CommandNode {
        val cmd = CommandNode(peekNonSpace().pos)
        while (true) {
            peekNonSpace()
            operand()?.let { cmd.args += it }
            val token = next()
            when (token.type) {
                ItemType.Space -> {
                    continue
                }
                ItemType.RightDelim, ItemType.RightParen -> {
                    backup()
                }
                ItemType.Pipe -> {
                    // end of this command
                }
                else -> {
                    unexpected(token, "operand")
                }
            }
            break
        }
        if (cmd.args.isEmpty()) {
            fail("empty command")
        }
        return cmd
    }

    private fun operand(): Node? {
        val node = term() ?: return null
        if (peek().type != ItemType.Field) {
            return node
        }
        val fields = ArrayList<String>()
        val pos = peek().pos
        while (peek().type == ItemType.Field) {
            fields += next().value.substring(1)
        }
        return when (node) {
            is FieldNode -> {
                FieldNode(pos, node.ident + fields)
            }
            is VariableNode -> {
                VariableNode(pos, node.ident + fields)
            }
            is BoolNode, is StringNode, is NumberNode, is NilNode, is DotNode -> {
                fail("unexpected . after term \"${node.source()}\"")
            }
            else -> {
                ChainNode(pos, node, fields)
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun term(): Node? {
        val token = nextNonSpace()
        return when (token.type) {
            ItemType.Identifier -> {
                if (!hasFunction(token.value)) {
                    fail("function \"${token.value}\" not defined")
                }
                IdentifierNode(token.pos, token.value)
            }
            ItemType.Dot -> {
                DotNode(token.pos)
            }
            ItemType.Nil -> {
                NilNode(token.pos)
            }
            ItemType.Variable -> {
                useVar(token)
            }
            ItemType.Field -> {
                FieldNode(token.pos, token.value.substring(1).split('.'))
            }
            ItemType.Bool -> {
                BoolNode(token.pos, token.value == "true")
            }
            ItemType.CharConstant, ItemType.Complex, ItemType.Number -> {
                Numbers.parse(token) ?: fail("illegal number syntax: \"${token.value}\"")
            }
            ItemType.LeftParen -> {
                pipeline("parenthesized pipeline", ItemType.RightParen)
            }
            ItemType.String, ItemType.RawString -> {
                StringNode(token.pos, token.value, Strings.unquote(token.value) ?: fail("invalid syntax"))
            }
            else -> {
                backup()
                null
            }
        }
    }

    private fun useVar(token: Item): Node {
        val parts = token.value.split('.')
        if (parts[0] !in vars) {
            fail("undefined variable \"${parts[0]}\"")
        }
        return VariableNode(token.pos, parts)
    }

    companion object {
        private val OperandStarts = setOf(
            ItemType.Bool,
            ItemType.CharConstant,
            ItemType.Complex,
            ItemType.Dot,
            ItemType.Field,
            ItemType.Identifier,
            ItemType.Number,
            ItemType.Nil,
            ItemType.RawString,
            ItemType.String,
            ItemType.Variable,
            ItemType.LeftParen,
        )
    }
}
