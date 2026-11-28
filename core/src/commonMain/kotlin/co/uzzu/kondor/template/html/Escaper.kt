package co.uzzu.kondor.template.html

import co.uzzu.kondor.template.parse.ActionNode
import co.uzzu.kondor.template.parse.BranchKind
import co.uzzu.kondor.template.parse.BranchNode
import co.uzzu.kondor.template.parse.BreakNode
import co.uzzu.kondor.template.parse.CommandNode
import co.uzzu.kondor.template.parse.CommentNode
import co.uzzu.kondor.template.parse.ContinueNode
import co.uzzu.kondor.template.parse.IdentifierNode
import co.uzzu.kondor.template.parse.ListNode
import co.uzzu.kondor.template.parse.Node
import co.uzzu.kondor.template.parse.PipeNode
import co.uzzu.kondor.template.parse.TemplateNode
import co.uzzu.kondor.template.parse.TextNode
import co.uzzu.kondor.template.parse.Tree
import co.uzzu.kondor.template.parse.copyList
import co.uzzu.kondor.template.parse.source

class HtmlEscapeException(message: String) : RuntimeException(message)

/**
 * Rewrites templates so that every action is escaped for the HTML context it appears in.
 * A port of the escaper of Go's html/template, operating on [trees].
 */
@Suppress("TooManyFunctions")
internal class Escaper(private val trees: MutableMap<String, Tree>) {
    private var output = HashMap<String, Context>()
    private var derived = LinkedHashMap<String, Tree>()
    private var called = HashSet<String>()
    private var actionNodeEdits = LinkedHashMap<ActionNode, List<String>>()
    private var templateNodeEdits = LinkedHashMap<TemplateNode, String>()
    private var textNodeEdits = LinkedHashMap<TextNode, String>()
    private var rangeContext: RangeContext? = null
    private val escaped = HashSet<String>()

    @Suppress("UseDataClass") // Mutable state, compared by identity.
    private class RangeContext(val outer: RangeContext?) {
        val breaks = ArrayList<Context>()
        val continues = ArrayList<Context>()
    }

    /** Escapes the template [name] and those it calls, unless that was done already. */
    fun escapeTemplate(name: String) {
        if (name in escaped) {
            return
        }
        val tree = trees[name] ?: throw HtmlEscapeException("html/template: no such template \"$name\"")
        val (c, _) = escapeTree(Context(), tree.root, name, 0)
        val err = when {
            c.err != null -> {
                c.err.also { it.name = name }.toString()
            }
            c.state != EscState.Text -> {
                "html/template:$name: ends in a non-text context: $c"
            }
            else -> {
                null
            }
        }
        if (err != null) {
            reset()
            throw HtmlEscapeException(err)
        }
        commit()
        escaped += name
    }

    private fun reset() {
        output = HashMap()
        derived = LinkedHashMap()
        called = HashSet()
        actionNodeEdits = LinkedHashMap()
        templateNodeEdits = LinkedHashMap()
        textNodeEdits = LinkedHashMap()
    }

    private fun copyFrom(e: Escaper) {
        output.putAll(e.output)
        derived.putAll(e.derived)
        called.addAll(e.called)
        e.actionNodeEdits.forEach { (k, v) -> editActionNode(k, v) }
        e.templateNodeEdits.forEach { (k, v) -> editTemplateNode(k, v) }
        e.textNodeEdits.forEach { (k, v) -> editTextNode(k, v) }
    }

    private fun escape(c: Context, n: Node): Context = when (n) {
        is ActionNode -> {
            escapeAction(c, n)
        }
        is BreakNode -> {
            rangeContext!!.breaks += c.copy(node = n)
            Context(state = EscState.Dead)
        }
        is ContinueNode -> {
            // Go appends to the breaks here (a quirk kept for identical results).
            val rc = rangeContext!!
            rc.continues.clear()
            rc.continues.addAll(rc.breaks)
            rc.continues += c.copy(node = n)
            Context(state = EscState.Dead)
        }
        is CommentNode -> {
            c
        }
        is BranchNode -> {
            escapeBranch(c, n, n.kind.name.lowercase())
        }
        is ListNode -> {
            escapeList(c, n)
        }
        is TemplateNode -> {
            escapeTemplateNode(c, n)
        }
        is TextNode -> {
            escapeText(c, n)
        }
        else -> {
            throw HtmlEscapeException("escaping ${n.source()} is unimplemented")
        }
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount", "MagicNumber")
    private fun escapeAction(context: Context, n: ActionNode): Context {
        if (n.pipe.decl.isNotEmpty()) {
            return context
        }
        var c = nudge(context)
        n.pipe.cmds.forEachIndexed { pos, cmd ->
            val ident = (cmd.args[0] as? IdentifierNode)?.ident ?: return@forEachIndexed
            if (ident in PredefinedEscapers) {
                val notLast = pos < n.pipe.cmds.size - 1
                val unquotedHtml = c.state == EscState.Attr && c.delim == Delim.SpaceOrTagEnd && ident == "html"
                if (notLast || unquotedHtml) {
                    return Context.error("predefined escaper \"$ident\" disallowed in template", n, n.line)
                }
            }
        }
        val s = ArrayList<String>(3)
        when (c.state) {
            EscState.Error -> {
                return c
            }
            EscState.URL, EscState.CSSDqStr, EscState.CSSSqStr, EscState.CSSDqURL, EscState.CSSSqURL, EscState.CSSURL -> {
                when (c.urlPart) {
                    UrlPart.None, UrlPart.PreQuery -> {
                        if (c.urlPart == UrlPart.None) {
                            s += "_html_template_urlfilter"
                        }
                        s += if (c.state == EscState.CSSDqStr || c.state == EscState.CSSSqStr) {
                            "_html_template_cssescaper"
                        } else {
                            "_html_template_urlnormalizer"
                        }
                    }
                    UrlPart.QueryOrFrag -> {
                        s += "_html_template_urlescaper"
                    }
                    UrlPart.Unknown -> {
                        return Context.error("${n.source()} appears in an ambiguous context within a URL", n, n.line)
                    }
                }
            }
            EscState.JS -> {
                s += "_html_template_jsvalescaper"
                c = c.copy(jsCtx = JsCtx.DivOp)
            }
            EscState.JSDqStr, EscState.JSSqStr -> {
                s += "_html_template_jsstrescaper"
            }
            EscState.JSTmplLit -> {
                s += "_html_template_jstmpllitescaper"
            }
            EscState.JSRegexp -> {
                s += "_html_template_jsregexpescaper"
            }
            EscState.CSS -> {
                s += "_html_template_cssvaluefilter"
            }
            EscState.Text -> {
                s += "_html_template_htmlescaper"
            }
            EscState.RCDATA -> {
                s += "_html_template_rcdataescaper"
            }
            EscState.Attr -> {
                // No escaping needed beyond the delimiter-based one below.
            }
            EscState.AttrName, EscState.Tag -> {
                c = c.copy(state = EscState.AttrName)
                s += "_html_template_htmlnamefilter"
            }
            EscState.Srcset -> {
                s += "_html_template_srcsetescaper"
            }
            else -> {
                if (c.state.isComment) {
                    s += "_html_template_commentescaper"
                } else {
                    throw HtmlEscapeException("unexpected state ${c.state.goName}")
                }
            }
        }
        when (c.delim) {
            Delim.None -> {}
            Delim.SpaceOrTagEnd -> {
                s += "_html_template_nospaceescaper"
            }
            else -> {
                s += "_html_template_attrescaper"
            }
        }
        editActionNode(n, s)
        return c
    }

    @Suppress("ReturnCount")
    private fun escapeBranch(c: Context, n: BranchNode, nodeName: String): Context {
        val isRange = n.kind == BranchKind.Range
        if (isRange) {
            rangeContext = RangeContext(rangeContext)
        }
        var c0 = escapeList(c, n.list)
        if (isRange) {
            if (c0.state != EscState.Error) {
                c0 = joinRange(c0, rangeContext!!)
            }
            rangeContext = rangeContext!!.outer
            if (c0.state == EscState.Error) {
                return c0
            }
            rangeContext = RangeContext(rangeContext)
            val (c1, _) = escapeListConditionally(c0, n.list, null)
            c0 = join(c0, c1, n, nodeName)
            if (c0.state == EscState.Error) {
                rangeContext = rangeContext!!.outer
                return c0.copy(err = EscapeError("on range loop re-entry: " + c0.err!!.description, line = n.line))
            }
            c0 = joinRange(c0, rangeContext!!)
            rangeContext = rangeContext!!.outer
            if (c0.state == EscState.Error) {
                return c0
            }
        }
        val c1 = escapeList(c, n.elseList)
        return join(c0, c1, n, nodeName)
    }

    @Suppress("ReturnCount")
    private fun joinRange(start: Context, rc: RangeContext): Context {
        var c0 = start
        for (c in rc.breaks) {
            c0 = join(c0, c, c.node, "range")
            if (c0.state == EscState.Error) {
                return c0.copy(err = EscapeError("at range loop break: " + c0.err!!.description))
            }
        }
        for (c in rc.continues) {
            c0 = join(c0, c, c.node, "range")
            if (c0.state == EscState.Error) {
                return c0.copy(err = EscapeError("at range loop continue: " + c0.err!!.description))
            }
        }
        return c0
    }

    private fun escapeList(start: Context, n: ListNode?): Context {
        if (n == null) {
            return start
        }
        var c = start
        for (m in n.nodes) {
            c = escape(c, m)
            if (c.state == EscState.Dead) {
                break
            }
        }
        return c
    }

    private fun escapeListConditionally(
        c: Context,
        n: ListNode,
        filter: ((Escaper, Context) -> Boolean)?,
    ): Pair<Context, Boolean> {
        val e1 = Escaper(trees)
        e1.rangeContext = rangeContext
        e1.output.putAll(output)
        val c1 = e1.escapeList(c, n)
        val ok = filter != null && filter(e1, c1)
        if (ok) {
            copyFrom(e1)
        }
        return c1 to ok
    }

    private fun escapeTemplateNode(c: Context, n: TemplateNode): Context {
        val (c1, name) = escapeTree(c, n, n.name, n.line)
        if (name != n.name) {
            editTemplateNode(n, name)
        }
        return c1
    }

    @Suppress("ReturnCount")
    private fun escapeTree(c: Context, node: Node, name: String, line: Int): Pair<Context, String> {
        val dname = c.mangle(name)
        called += dname
        output[dname]?.let { return it to dname }
        var t = template(name) ?: return Context.error("no such template \"$name\"", node, line) to dname
        if (dname != name) {
            t = template(dname) ?: Tree(dname, t.root.copyList()).also { derived[dname] = it }
        }
        return computeOutCtx(c, t) to dname
    }

    private fun computeOutCtx(c: Context, t: Tree): Context {
        var (c1, ok) = escapeTemplateBody(c, t)
        if (!ok) {
            val (c2, ok2) = escapeTemplateBody(c1, t)
            if (ok2) {
                c1 = c2
                ok = true
            }
        }
        if (!ok && c1.state != EscState.Error) {
            return Context.error("cannot compute output context for template ${t.name}")
        }
        return c1
    }

    private fun escapeTemplateBody(c: Context, t: Tree): Pair<Context, Boolean> {
        val filter = { e1: Escaper, c1: Context ->
            when {
                c1.state == EscState.Error -> {
                    false
                }
                t.name !in e1.called -> {
                    true
                }
                else -> {
                    c.eq(c1)
                }
            }
        }
        output[t.name] = c
        return escapeListConditionally(c, t.root, filter)
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ComplexCondition")
    private fun escapeText(start: Context, n: TextNode): Context {
        var c = start
        val s = n.text
        var written = 0
        var i = 0
        val b = StringBuilder()
        while (i != s.length) {
            val (c1, nread) = contextAfterText(c, s.substring(i))
            val i1 = i + nread
            if (c.state == EscState.Text || c.state == EscState.RCDATA) {
                var end = i1
                if (c1.state != c.state) {
                    for (j in end - 1 downTo i) {
                        if (s[j] == '<') {
                            end = j
                            break
                        }
                    }
                }
                for (j in i until end) {
                    if (s[j] == '<' && !s.regionMatches(j, "<!DOCTYPE", 0, DoctypeLength, ignoreCase = true)) {
                        b.append(s, written, j).append("&lt;")
                        written = j + 1
                    }
                }
            } else if (c.state.isComment && c.delim == Delim.None) {
                when (c.state) {
                    EscState.JSBlockCmt -> {
                        val chunk = s.substring(written, i1)
                        b.append(if (chunk.any { it in "\n\r  " }) { '\n' } else { ' ' })
                    }
                    EscState.CSSBlockCmt -> {
                        b.append(' ')
                    }
                    else -> {}
                }
                written = i1
            }
            if (c.state != c1.state && c1.state.isComment && c1.delim == Delim.None) {
                var cs = i1 - 2
                if (c1.state == EscState.HTMLCmt || c1.state == EscState.JSHTMLOpenCmt) {
                    cs -= 2
                } else if (c1.state == EscState.JSHTMLCloseCmt) {
                    cs -= 1
                }
                b.append(s, written, cs)
                written = i1
            }
            if (c.state.isInScriptLiteral && SpecialScriptTag.containsMatchIn(s.substring(i, i1))) {
                b.append(s, written, i)
                b.append(SpecialScriptTag.replace(s.substring(i, i1)) { "\\x3C" + it.groupValues[1] })
                written = i1
            }
            if (i == i1 && c.state == c1.state) {
                throw HtmlEscapeException("infinite loop from $c to $c1")
            }
            c = c1
            i = i1
        }
        if (written != 0 && c.state != EscState.Error) {
            if (!c.state.isComment || c.delim != Delim.None) {
                b.append(s, written, s.length)
            }
            editTextNode(n, b.toString())
        }
        return c
    }

    @Suppress("ReturnCount")
    private fun contextAfterText(c: Context, s: String): Pair<Context, Int> {
        if (c.delim == Delim.None) {
            val (c1, i) = Transition.tSpecialTagEnd(c, s)
            if (i == 0) {
                return c1 to 0
            }
            return Transition.transition(c, s.substring(0, i))
        }
        var i = s.indexOfAny(HtmlFuncs.delimEnds(c.delim).toCharArray())
        if (i == -1) {
            i = s.length
        }
        if (c.delim == Delim.SpaceOrTagEnd) {
            val j = s.substring(0, i).indexOfAny("\"'<=`".toCharArray())
            if (j >= 0) {
                val bad = Transition.goQuote(s.substring(j, j + 1))
                return Context.error("$bad in unquoted attr: ${Transition.goQuote(s.substring(0, i))}") to s.length
            }
        }
        if (i == s.length) {
            var u = HtmlEntities.unescape(s)
            var cur = c
            while (u.isNotEmpty()) {
                val (c1, i1) = Transition.transition(cur, u)
                cur = c1
                u = u.substring(i1)
            }
            return cur to s.length
        }
        var element = c.element
        val isNonJsScriptType = c.state == EscState.Attr && c.element == Element.Script && c.attr == Attr.ScriptType &&
            !Js.isJSType(s.substring(0, i))
        if (isNonJsScriptType) {
            element = Element.None
        }
        if (c.delim != Delim.SpaceOrTagEnd) {
            i++
        }
        return Context(state = EscState.Tag, element = element) to i
    }

    private fun editActionNode(n: ActionNode, cmds: List<String>) {
        check(n !in actionNodeEdits) { "node ${n.source()} shared between templates" }
        actionNodeEdits[n] = cmds
    }

    private fun editTemplateNode(n: TemplateNode, callee: String) {
        check(n !in templateNodeEdits) { "node ${n.source()} shared between templates" }
        templateNodeEdits[n] = callee
    }

    private fun editTextNode(n: TextNode, text: String) {
        check(n !in textNodeEdits) { "node ${n.source()} shared between templates" }
        textNodeEdits[n] = text
    }

    private fun commit() {
        derived.forEach { (name, tree) -> trees[name] = tree }
        actionNodeEdits.forEach { (n, s) -> ensurePipelineContains(n.pipe, s) }
        templateNodeEdits.forEach { (n, name) -> n.name = name }
        textNodeEdits.forEach { (n, s) -> n.text = s }
        called = HashSet()
        actionNodeEdits = LinkedHashMap()
        templateNodeEdits = LinkedHashMap()
        textNodeEdits = LinkedHashMap()
    }

    private fun template(name: String): Tree? = trees[name] ?: derived[name]

    companion object {
        private const val DoctypeLength = 9
        private val SpecialScriptTag = Regex("(?i)<(script|/script|!--)")
        private val PredefinedEscapers = setOf("html", "urlquery")

        private val EquivEscapers = mapOf(
            "_html_template_attrescaper" to "html",
            "_html_template_htmlescaper" to "html",
            "_html_template_rcdataescaper" to "html",
            "_html_template_urlescaper" to "urlquery",
            "_html_template_urlnormalizer" to "urlquery",
        )

        private val RedundantFuncs = mapOf(
            "_html_template_commentescaper" to setOf("_html_template_attrescaper", "_html_template_htmlescaper"),
            "_html_template_cssescaper" to setOf("_html_template_attrescaper"),
            "_html_template_jsregexpescaper" to setOf("_html_template_attrescaper"),
            "_html_template_jsstrescaper" to setOf("_html_template_attrescaper"),
            "_html_template_jstmpllitescaper" to setOf("_html_template_attrescaper"),
            "_html_template_urlescaper" to setOf("_html_template_urlnormalizer"),
        )

        private fun normalizeEscFn(e: String): String = EquivEscapers[e] ?: e

        fun nudge(c: Context): Context = when (c.state) {
            EscState.Tag -> {
                c.copy(state = EscState.AttrName)
            }
            EscState.BeforeValue -> {
                c.copy(state = Transition.attrStartState(c.attr), delim = Delim.SpaceOrTagEnd, attr = Attr.None)
            }
            EscState.AfterName -> {
                c.copy(state = EscState.AttrName, attr = Attr.None)
            }
            else -> {
                c
            }
        }

        @Suppress("ReturnCount")
        fun join(a: Context, b: Context, node: Node?, nodeName: String): Context {
            if (a.state == EscState.Error) {
                return a
            }
            if (b.state == EscState.Error) {
                return b
            }
            if (a.state == EscState.Dead) {
                return b
            }
            if (b.state == EscState.Dead) {
                return a
            }
            if (a.eq(b)) {
                return a
            }
            var c = a.copy(urlPart = b.urlPart)
            if (c.eq(b)) {
                return c.copy(urlPart = UrlPart.Unknown)
            }
            c = a.copy(jsCtx = b.jsCtx)
            if (c.eq(b)) {
                return c.copy(jsCtx = JsCtx.Unknown)
            }
            val na = nudge(a)
            val nb = nudge(b)
            if (!(na.eq(a) && nb.eq(b))) {
                val e = join(na, nb, node, nodeName)
                if (e.state != EscState.Error) {
                    return e
                }
            }
            return Context.error("{{$nodeName}} branches end in different contexts: $a, $b", node)
        }

        @Suppress("NestedBlockDepth")
        fun ensurePipelineContains(p: PipeNode, escapers: List<String>) {
            if (escapers.isEmpty()) {
                return
            }
            val s = escapers.toMutableList()
            var pipelineLen = p.cmds.size
            if (pipelineLen > 0) {
                val lastCmd = p.cmds[pipelineLen - 1]
                val idNode = lastCmd.args[0] as? IdentifierNode
                val esc = idNode?.ident
                if (esc != null && esc in PredefinedEscapers) {
                    if (p.cmds.size == 1 && lastCmd.args.size > 1) {
                        lastCmd.args[0] = IdentifierNode(idNode.pos, "_eval_args_")
                        appendCmd(p.cmds, newIdentCmd(esc, p.pos))
                        pipelineLen++
                    }
                    var dup = false
                    for (i in s.indices) {
                        if (normalizeEscFn(esc) == normalizeEscFn(s[i])) {
                            s[i] = esc
                            dup = true
                        }
                    }
                    if (dup) {
                        pipelineLen--
                    }
                }
            }
            val newCmds = ArrayList<CommandNode>(p.cmds.subList(0, pipelineLen))
            val inserted = newCmds.mapNotNull { (it.args[0] as? IdentifierNode)?.ident?.let(::normalizeEscFn) }.toSet()
            for (name in s) {
                if (normalizeEscFn(name) !in inserted) {
                    appendCmd(newCmds, newIdentCmd(name, p.pos))
                }
            }
            p.cmds.clear()
            p.cmds.addAll(newCmds)
        }

        @Suppress("ComplexCondition")
        private fun appendCmd(cmds: MutableList<CommandNode>, cmd: CommandNode) {
            if (cmds.isNotEmpty()) {
                val last = (cmds.last().args[0] as? IdentifierNode)?.ident
                val next = (cmd.args[0] as? IdentifierNode)?.ident
                if (last != null && next != null && RedundantFuncs[last]?.contains(next) == true) {
                    return
                }
            }
            cmds += cmd
        }

        private fun newIdentCmd(identifier: String, pos: Int): CommandNode =
            CommandNode(pos, arrayListOf(IdentifierNode(pos, identifier)))
    }
}
