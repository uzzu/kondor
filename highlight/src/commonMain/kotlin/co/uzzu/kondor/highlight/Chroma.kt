// Ported from Chroma (https://github.com/alecthomas/chroma, MIT License, Copyright (C) 2017 Alec Thomas).
// See third_party/chroma/LICENSE.
// detekt's data class and nesting rules are relaxed so that the code can follow the original.
@file:Suppress(
    "UseDataClass",
    "NestedBlockDepth",
    "ComplexCondition",
)

package co.uzzu.kondor.highlight

/** A token: a piece of the source and what it is. */
internal data class Token(val type: TokenType, val value: String)

internal class LexerConfig(
    val name: String,
    val aliases: List<String>,
    val filenames: List<String>,
    val aliasFilenames: List<String>,
    val priority: Float,
    val ensureNl: Boolean,
)

internal class State(val name: String, val rules: List<Rule>)

/**
 * A rule of Chroma's regex lexer. [pattern] is already translated to Kotlin's regular expression syntax;
 * a rule without one always matches, as Chroma's `default` and `include` rules do.
 */
internal class Rule(val pattern: String?, val emitter: Emitter?, val mutator: Mutator?)

internal sealed interface Emitter

internal class TokenEmitter(val type: TokenType) : Emitter

internal class ByGroups(vararg val emitters: Emitter?) : Emitter

internal class UsingSelf(val state: String) : Emitter

internal class Using(val lexer: String) : Emitter

internal sealed interface Mutator

internal class Push(vararg val states: String) : Mutator

internal class Pop(val depth: Int) : Mutator

internal class Include(val state: String) : Mutator

internal class Mutators(vararg val mutators: Mutator) : Mutator

private class CompiledRule(val rule: Rule) {
    val regex: Regex = Regex(rule.pattern.orEmpty())
    var mutator: Mutator? = rule.mutator
}

/** Chroma's RegexLexer. */
internal class RegexLexer(val config: LexerConfig, val states: List<State>) {
    private val compiled: Map<String, List<CompiledRule>> by lazy { compile() }

    private fun compile(): Map<String, List<CompiledRule>> {
        val rules = LinkedHashMap<String, MutableList<CompiledRule>>()
        for (state in states) {
            rules[state.name] = state.rules.mapTo(mutableListOf()) { CompiledRule(it) }
        }
        // Chroma expands one include at a time and starts over, so that included states are expanded too.
        while (true) {
            var expanded = false
            for (list in rules.values) {
                val index = list.indexOfFirst { it.mutator is Include }
                if (index >= 0) {
                    val include = list[index].mutator as Include
                    val included = checkNotNull(rules[include.state]) { "invalid include state ${include.state}" }
                    val copy = included.toList()
                    list.removeAt(index)
                    list.addAll(index, copy)
                    expanded = true
                    break
                }
            }
            if (!expanded) {
                break
            }
        }
        return rules
    }

    /** Tokenises [text] from [state]; [nested] is set for a lexer used by another rule. */
    fun tokenise(text: String, state: String = "root", nested: Boolean = false, registry: Registry? = null): List<Token> {
        var source = if (nested) { text } else { ensureLf(text) }
        var newlineAdded = false
        if (!nested && config.ensureNl && !source.endsWith("\n")) {
            source += "\n"
            newlineAdded = true
        }
        return LexerRun(this, compiled, source, state, newlineAdded, registry).run()
    }

    private class LexerRun(
        val lexer: RegexLexer,
        val rules: Map<String, List<CompiledRule>>,
        val text: String,
        val initialState: String,
        val newlineAdded: Boolean,
        val registry: Registry?,
    ) {
        val stack = mutableListOf(initialState)
        val out = mutableListOf<Token>()
        var pos = 0

        fun run(): List<Token> {
            val end = if (newlineAdded) { text.length - 1 } else text.length
            while (pos < end && stack.isNotEmpty()) {
                step()
            }
            if (pos != text.length && stack.isEmpty()) {
                out.add(Token(TokenType.Error, text.substring(pos)))
            }
            return out
        }

        private fun step() {
            val state = stack.last()
            val selected = checkNotNull(rules[state]) { "unknown state $state" }
            var matched: CompiledRule? = null
            var groups: List<String>? = null
            for (rule in selected) {
                val m = rule.regex.matchAt(text, pos)
                if (m != null) {
                    matched = rule
                    groups = groupValues(m)
                    break
                }
            }
            if (matched == null || groups == null) {
                // From Pygments: an unmatched newline resets the state to the initial one.
                if (text[pos] == '\n' && state != initialState) {
                    stack.clear()
                    stack.add(initialState)
                    return
                }
                val size = if (text[pos].isHighSurrogate() && pos + 1 < text.length) { 2 } else { 1 }
                out.add(Token(TokenType.Error, text.substring(pos, pos + size)))
                pos += size
                return
            }
            pos += groups[0].length
            matched.mutator?.let { mutate(it, state) }
            matched.rule.emitter?.let { emit(it, groups) }
        }

        private fun mutate(m: Mutator, state: String) {
            when (m) {
                is Push -> {
                    if (m.states.isEmpty()) {
                        stack.add(state)
                    } else {
                        for (s in m.states) {
                            if (s == "#pop") {
                                stack.removeAt(stack.size - 1)
                            } else {
                                stack.add(s)
                            }
                        }
                    }
                }
                is Pop -> {
                    check(stack.isNotEmpty()) { "nothing to pop" }
                    repeat(m.depth) { stack.removeAt(stack.size - 1) }
                }
                is Mutators -> { m.mutators.forEach { mutate(it, state) } }
                is Include -> { error("should never reach here Include(${m.state})") }
            }
        }

        private fun emit(e: Emitter, groups: List<String>) {
            when (e) {
                is TokenEmitter -> { out.add(Token(e.type, groups[0])) }
                is ByGroups -> {
                    if (e.emitters.size != groups.size - 1) {
                        out.add(Token(TokenType.Error, groups[0]))
                    } else {
                        for (i in e.emitters.indices) {
                            e.emitters[i]?.let { emit(it, listOf(groups[i + 1])) }
                        }
                    }
                }
                is UsingSelf -> { out.addAll(lexer.tokenise(groups[0], e.state, nested = true, registry = registry)) }
                is Using -> {
                    val other = checkNotNull(registry?.get(e.lexer)) { "no such lexer ${e.lexer}" }
                    out.addAll(other.tokenise(groups[0], nested = true, registry = registry))
                }
            }
        }
    }
}

/**
 * The text of each group of [m], with an empty string for a group that did not take part, as `groupValues` gives.
 * `groupValues` itself is not used: in Kotlin/Native release binaries (Kotlin 2.4.21) reading it fails with
 * "Unexpected receiver type: kotlin.collections.ArrayList".
 */
private fun groupValues(m: MatchResult): List<String> {
    val groups = m.groups
    val values = ArrayList<String>(groups.size)
    for (i in 0 until groups.size) {
        values.add(groups[i]?.value.orEmpty())
    }
    return values
}

/** Replaces `\r\n` and `\r` with `\n`. */
private fun ensureLf(text: String): String {
    if ('\r' !in text) {
        return text
    }
    val sb = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\r') {
            if (i < text.length - 1 && text[i + 1] == '\n') {
                i++
                continue
            }
            sb.append('\n')
        } else {
            sb.append(c)
        }
        i++
    }
    return sb.toString()
}

private const val CoalesceLimit = 8192

/** Chroma's Coalesce: merges adjacent tokens of the same type and drops empty ones. */
internal fun coalesce(tokens: List<Token>): List<Token> {
    val out = mutableListOf<Token>()
    var prev: Token? = null
    var prevBytes = 0
    for (token in tokens) {
        if (token.value.isEmpty()) {
            continue
        }
        val p = prev
        if (p == null) {
            prev = token
            prevBytes = utf8Length(token.value)
        } else if (p.type == token.type && prevBytes < CoalesceLimit) {
            prev = Token(p.type, p.value + token.value)
            prevBytes += utf8Length(token.value)
        } else {
            out.add(p)
            prev = token
            prevBytes = utf8Length(token.value)
        }
    }
    prev?.let { out.add(it) }
    return out
}

@Suppress("MagicNumber")
private fun utf8Length(s: String): Int {
    var n = 0
    var i = 0
    while (i < s.length) {
        val c = s[i]
        n += when {
            c.code < 0x80 -> { 1 }
            c.code < 0x800 -> { 2 }
            c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> {
                i++
                4
            }
            else -> { 3 }
        }
        i++
    }
    return n
}

/** Chroma's lexer registry, with the lexers ported so far. */
internal class Registry(private val lexers: List<RegexLexer>) {
    fun get(name: String): RegexLexer? {
        val lower = name.lowercase()
        return lexers.firstOrNull { it.config.name == name }
            ?: lexers.firstOrNull { name in it.config.aliases }
            ?: lexers.firstOrNull { it.config.name == lower }
            ?: lexers.firstOrNull { lower in it.config.aliases }
            ?: listOfNotNull(match("filename.$name"), match(name)).let { prioritised(it).firstOrNull() }
    }

    private fun match(filename: String): RegexLexer? {
        val base = filename.substringAfterLast('/')
        val primary = lexers.filter { l -> l.config.filenames.any { globMatches(it, base) } }
        if (primary.isNotEmpty()) {
            return prioritised(primary).first()
        }
        val aliases = lexers.filter { l -> l.config.aliasFilenames.any { globMatches(it, base) } }
        return prioritised(aliases).firstOrNull()
    }

    private fun prioritised(list: List<RegexLexer>): List<RegexLexer> =
        list.sortedByDescending { if (it.config.priority == 0f) { 1f } else it.config.priority }

    private fun globMatches(glob: String, name: String): Boolean =
        globRegex(glob).matches(name) || IgnoredSuffixes.any { globRegex(glob + it).matches(name) }
}

private val IgnoredSuffixes = listOf(
    "~", ".bak", ".old", ".orig", ".dpkg-dist", ".dpkg-old", ".ucf-dist", ".ucf-new", ".ucf-old",
    ".rpmnew", ".rpmorig", ".rpmsave", ".in",
)

/** Go's filepath.Match patterns: `*`, `?` and character classes. */
private fun globRegex(glob: String): Regex {
    val sb = StringBuilder()
    var i = 0
    while (i < glob.length) {
        when (val c = glob[i]) {
            '*' -> { sb.append("[^/]*") }
            '?' -> { sb.append("[^/]") }
            '[' -> {
                val end = glob.indexOf(']', i + 1)
                sb.append('[').append(glob.substring(i + 1, end)).append(']')
                i = end
            }
            '\\' -> {
                i++
                sb.append(Regex.escape(glob[i].toString()))
            }
            else -> { sb.append(Regex.escape(c.toString())) }
        }
        i++
    }
    return Regex(sb.toString())
}
