package co.uzzu.kondor.template

import co.uzzu.kondor.template.parse.ActionNode
import co.uzzu.kondor.template.parse.BoolNode
import co.uzzu.kondor.template.parse.BranchKind
import co.uzzu.kondor.template.parse.BranchNode
import co.uzzu.kondor.template.parse.BreakNode
import co.uzzu.kondor.template.parse.ChainNode
import co.uzzu.kondor.template.parse.CommandNode
import co.uzzu.kondor.template.parse.CommentNode
import co.uzzu.kondor.template.parse.ContinueNode
import co.uzzu.kondor.template.parse.DotNode
import co.uzzu.kondor.template.parse.ElseNode
import co.uzzu.kondor.template.parse.EndNode
import co.uzzu.kondor.template.parse.FieldNode
import co.uzzu.kondor.template.parse.IdentifierNode
import co.uzzu.kondor.template.parse.ListNode
import co.uzzu.kondor.template.parse.NilNode
import co.uzzu.kondor.template.parse.Node
import co.uzzu.kondor.template.parse.NumberNode
import co.uzzu.kondor.template.parse.Numbers
import co.uzzu.kondor.template.parse.PipeNode
import co.uzzu.kondor.template.parse.StringNode
import co.uzzu.kondor.template.parse.TemplateNode
import co.uzzu.kondor.template.parse.TextNode
import co.uzzu.kondor.template.parse.Tree
import co.uzzu.kondor.template.parse.VariableNode
import co.uzzu.kondor.template.parse.source

/** Where templates and functions are looked up during execution. */
interface TemplateLookup {
    fun tree(name: String): Tree?

    fun function(name: String): TemplateFunction?
}

/** Executes parsed templates, following the semantics of Go's text/template. */
class Executor(private val lookup: TemplateLookup) {
    fun execute(tree: Tree, data: Any?): String {
        val out = StringBuilder()
        State(tree, out, data).walk(data, tree.root)
        return out.toString()
    }

    private object BreakSignal : RuntimeException("break")

    private object ContinueSignal : RuntimeException("continue")

    @Suppress("UseDataClass") // Mutable binding.
    private class Variable(val name: String, var value: Any?)

    /** Marks the absence of a value piped in from a previous command. */
    private object Missing

    private inner class State(
        private val tree: Tree,
        private val out: StringBuilder,
        root: Any?,
        private val depth: Int = 0,
    ) {
        private val vars = arrayListOf(Variable("$", root))
        private var node: Node? = null

        fun fail(message: String, cause: Throwable? = null): Nothing {
            val at = node?.let { " at <${shortSource(it)}>" }.orEmpty()
            throw TemplateException("template: ${tree.name}$at: $message", cause)
        }

        private fun shortSource(n: Node): String {
            val s = n.source()
            return if (s.length > MaxSourceInError) { s.take(MaxSourceInError) + "..." } else { s }
        }

        private fun mark() = vars.size

        private fun pop(mark: Int) {
            while (vars.size > mark) {
                vars.removeAt(vars.size - 1)
            }
        }

        private fun setVar(name: String, value: Any?) {
            for (i in vars.indices.reversed()) {
                if (vars[i].name == name) {
                    vars[i].value = value
                    return
                }
            }
            fail("undefined variable: $name")
        }

        private fun setTopVar(n: Int, value: Any?) {
            vars[vars.size - n].value = value
        }

        private fun varValue(name: String): Any? {
            for (i in vars.indices.reversed()) {
                if (vars[i].name == name) {
                    return vars[i].value
                }
            }
            fail("undefined variable: $name")
        }

        @Suppress("CyclomaticComplexMethod")
        fun walk(dot: Any?, n: Node) {
            node = n
            when (n) {
                is ActionNode -> {
                    val v = evalPipeline(dot, n.pipe)
                    if (n.pipe.decl.isEmpty()) {
                        out.append(printable(v))
                    }
                }
                is BreakNode -> {
                    throw BreakSignal
                }
                is ContinueNode -> {
                    throw ContinueSignal
                }
                is CommentNode -> {
                    // nothing to write
                }
                is BranchNode -> {
                    walkBranch(dot, n)
                }
                is ListNode -> {
                    n.nodes.forEach { walk(dot, it) }
                }
                is TemplateNode -> {
                    walkTemplate(dot, n)
                }
                is TextNode -> {
                    out.append(n.text)
                }
                else -> {
                    fail("unknown node: ${n.source()}")
                }
            }
        }

        private fun printable(v: Any?): String = if (v == null) { "<no value>" } else Values.print(v)

        private fun walkBranch(dot: Any?, n: BranchNode) {
            if (n.kind == BranchKind.Range) {
                walkRange(dot, n)
                return
            }
            val mark = mark()
            try {
                val v = evalPipeline(dot, n.pipe)
                if (Values.isTrue(v)) {
                    walk(if (n.kind == BranchKind.With) { v } else { dot }, n.list)
                } else if (n.elseList != null) {
                    walk(dot, n.elseList)
                }
            } finally {
                pop(mark)
            }
        }

        private fun walkRange(dot: Any?, n: BranchNode) {
            val outer = mark()
            try {
                val v = evalPipeline(dot, n.pipe)
                val entries = rangeEntries(v)
                if (entries.isEmpty()) {
                    n.elseList?.let { walk(dot, it) }
                    return
                }
                val mark = mark()
                try {
                    for ((index, elem) in entries) {
                        oneIteration(n, index, elem, mark)
                    }
                } catch (_: BreakSignal) {
                    // stop iterating
                }
            } finally {
                pop(outer)
            }
        }

        private fun oneIteration(n: BranchNode, index: Any?, elem: Any?, mark: Int) {
            val decl = n.pipe.decl
            if (decl.isNotEmpty()) {
                if (n.pipe.isAssign) {
                    setVar(decl[0].ident[0], if (decl.size > 1) { index } else { elem })
                } else {
                    setTopVar(1, elem)
                }
            }
            if (decl.size > 1) {
                if (n.pipe.isAssign) {
                    setVar(decl[1].ident[0], elem)
                } else {
                    setTopVar(2, index)
                }
            }
            try {
                walk(elem, n.list)
            } catch (_: ContinueSignal) {
                // next iteration
            } finally {
                pop(mark)
            }
        }

        private fun rangeEntries(v: Any?): List<Pair<Any?, Any?>> = when (v) {
            null -> {
                emptyList()
            }
            is List<*> -> {
                v.mapIndexed { i, e -> i.toLong() to e }
            }
            is Collection<*> -> {
                v.mapIndexed { i, e -> i.toLong() to e }
            }
            is Array<*> -> {
                v.mapIndexed { i, e -> i.toLong() to e }
            }
            is Map<*, *> -> {
                Values.sortKeys(v.keys.toList()).map { it to v[it] }
            }
            is Long, is Int -> {
                (0 until (v as Number).toLong()).map { it to it }
            }
            is RangeSource -> {
                rangeEntries(v.rangeItems())
            }
            else -> {
                fail("range can't iterate over ${Values.print(v)}")
            }
        }

        private fun walkTemplate(dot: Any?, n: TemplateNode) {
            val target = lookup.tree(n.name)
                ?: fail("""template: no template "${n.name}" associated with template "${tree.name}"""")
            if (depth >= MaxExecDepth) {
                fail("exceeded maximum template depth ($MaxExecDepth)")
            }
            val newDot = n.pipe?.let { evalPipeline(dot, it) }
            State(target, out, newDot, depth + 1).walk(newDot, target.root)
        }

        fun evalPipeline(dot: Any?, pipe: PipeNode): Any? {
            node = pipe
            var value: Any? = Missing
            for (cmd in pipe.cmds) {
                value = evalCommand(dot, cmd, value)
            }
            for (variable in pipe.decl) {
                if (pipe.isAssign) {
                    setVar(variable.ident[0], value)
                } else {
                    vars += Variable(variable.ident[0], value)
                }
            }
            return value
        }

        @Suppress("CyclomaticComplexMethod")
        private fun evalCommand(dot: Any?, cmd: CommandNode, final: Any?): Any? {
            val first = cmd.args[0]
            return when (first) {
                is FieldNode -> {
                    evalFieldChain(dot, dot, first, first.ident, cmd.args, final)
                }
                is ChainNode -> {
                    evalChainNode(dot, first, cmd.args, final)
                }
                is IdentifierNode -> {
                    evalFunction(dot, first, cmd.args, final)
                }
                is PipeNode -> {
                    notAFunction(cmd.args, final)
                    evalPipeline(dot, first)
                }
                is VariableNode -> {
                    evalVariableNode(dot, first, cmd.args, final)
                }
                else -> {
                    node = first
                    notAFunction(cmd.args, final)
                    when (first) {
                        is BoolNode -> {
                            first.value
                        }
                        is DotNode -> {
                            dot
                        }
                        is NilNode -> {
                            fail("nil is not a command")
                        }
                        is NumberNode -> {
                            numberValue(first)
                        }
                        is StringNode -> {
                            first.text
                        }
                        else -> {
                            fail("can't evaluate command ${first.source()}")
                        }
                    }
                }
            }
        }

        private fun notAFunction(args: List<Node>, final: Any?) {
            if (args.size > 1 || final !== Missing) {
                fail("can't give argument to non-function ${args[0].source()}")
            }
        }

        private fun numberValue(n: NumberNode): Any = when {
            Numbers.isFloatConstant(n) -> {
                n.floatValue
            }
            n.isInt -> {
                n.intValue
            }
            else -> {
                n.floatValue
            }
        }

        private fun evalChainNode(dot: Any?, chain: ChainNode, args: List<Node>, final: Any?): Any? {
            if (chain.field.isEmpty()) {
                fail("internal error: no fields in evalChainNode")
            }
            if (chain.node is NilNode) {
                fail("indirection through explicit nil in ${chain.source()}")
            }
            val pipe = evalArg(dot, chain.node)
            return evalFieldChain(dot, pipe, chain, chain.field, args, final)
        }

        private fun evalVariableNode(dot: Any?, v: VariableNode, args: List<Node>, final: Any?): Any? {
            node = v
            val value = varValue(v.ident[0])
            if (v.ident.size == 1) {
                notAFunction(args, final)
                return value
            }
            return evalFieldChain(dot, value, v, v.ident.drop(1), args, final)
        }

        private fun evalFieldChain(
            dot: Any?,
            receiver: Any?,
            n: Node,
            ident: List<String>,
            args: List<Node>,
            final: Any?,
        ): Any? {
            var r = receiver
            for (i in 0 until ident.size - 1) {
                r = evalField(dot, ident[i], n, emptyList(), Missing, r)
            }
            return evalField(dot, ident.last(), n, args, final, r)
        }

        @Suppress("ReturnCount")
        private fun evalField(dot: Any?, name: String, n: Node, args: List<Node>, final: Any?, receiver: Any?): Any? {
            node = n
            if (receiver == null) {
                return null
            }
            val hasArgs = args.size > 1 || final !== Missing
            if (receiver is TemplateObject) {
                val member = receiver.member(name)
                if (member != null) {
                    return callFunction(name, member, evalArgs(dot, args, final))
                }
            }
            if (receiver is Map<*, *>) {
                if (hasArgs) {
                    fail("$name is not a method but has arguments")
                }
                return receiver[name]
            }
            val typeName = (receiver as? TemplateObject)?.typeName ?: receiver::class.simpleName
            fail("can't evaluate field $name in type $typeName")
        }

        private fun evalArgs(dot: Any?, args: List<Node>, final: Any?): List<Any?> {
            val values = ArrayList<Any?>()
            for (i in 1 until args.size) {
                values += evalArg(dot, args[i])
            }
            if (final !== Missing) {
                values += final
            }
            return values
        }

        private fun callFunction(name: String, f: TemplateFunction, args: List<Any?>): Any? = try {
            f.call(args)
        } catch (e: TemplateException) {
            throw e
        } catch (e: TemplateSignal) {
            throw e
        } catch (e: BreakSignal) {
            throw e
        } catch (e: ContinueSignal) {
            throw e
        } catch (e: RuntimeException) {
            fail("error calling $name: ${e.message}", e)
        }

        private fun evalFunction(dot: Any?, id: IdentifierNode, args: List<Node>, final: Any?): Any? {
            node = id
            val name = id.ident
            val f = lookup.function(name) ?: fail("\"$name\" is not a defined function")
            if (name == "and" || name == "or") {
                return evalAndOr(dot, name, args, final)
            }
            return callFunction(name, f, evalArgs(dot, args, final))
        }

        private fun evalAndOr(dot: Any?, name: String, args: List<Node>, final: Any?): Any? {
            var v: Any? = null
            for (i in 1 until args.size) {
                v = evalArg(dot, args[i])
                if (Values.isTrue(v) == (name == "or")) {
                    return v
                }
            }
            if (final !== Missing) {
                v = final
            }
            return v
        }

        @Suppress("CyclomaticComplexMethod")
        fun evalArg(dot: Any?, n: Node): Any? {
            node = n
            return when (n) {
                is DotNode -> {
                    dot
                }
                is NilNode -> {
                    null
                }
                is FieldNode -> {
                    evalFieldChain(dot, dot, n, n.ident, listOf(n), Missing)
                }
                is VariableNode -> {
                    evalVariableNode(dot, n, emptyList(), Missing)
                }
                is PipeNode -> {
                    evalPipeline(dot, n)
                }
                is IdentifierNode -> {
                    evalFunction(dot, n, listOf(n), Missing)
                }
                is ChainNode -> {
                    evalChainNode(dot, n, emptyList(), Missing)
                }
                is BoolNode -> {
                    n.value
                }
                is NumberNode -> {
                    numberValue(n)
                }
                is StringNode -> {
                    n.text
                }
                is ElseNode, is EndNode -> {
                    fail("can't handle ${n.source()} for arg")
                }
                else -> {
                    fail("can't handle ${n.source()} for arg")
                }
            }
        }
    }

    private companion object {
        const val MaxExecDepth = 100_000
        const val MaxSourceInError = 40
    }
}

/** A value that templates can range over without being a list itself. */
interface RangeSource {
    fun rangeItems(): Any?
}
