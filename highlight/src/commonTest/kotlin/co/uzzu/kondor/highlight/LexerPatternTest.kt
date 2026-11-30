package co.uzzu.kondor.highlight

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Kotlin/Native's regex engine recurses without end on a repeated group whose body can match nothing, and the
 * process crashes. The JVM does not, so this test looks for such groups in the generated lexers' patterns.
 */
class LexerPatternTest {
    @Test
    fun noRepeatedGroupMatchesEmpty() {
        val found = mutableListOf<String>()
        val patterns = Lexers.flatMap { lexer ->
            lexer.states.flatMap { state -> state.rules.mapNotNull { rule -> rule.pattern } }
        }
        for (pattern in patterns) {
            for (body in repeatedGroups(pattern)) {
                if (Regex("(?:$body)").matches("")) {
                    found.add("($body) in $pattern")
                }
            }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun findsRepeatedGroups() {
        assertEquals(listOf("a|\\n?", "b"), repeatedGroups("""(?:a|\n?)*[(]x(c)(?<n>b){2,}"""))
    }

    /** The bodies of the groups in [pattern] that are followed by `*`, `+` or `{n,}`. */
    private fun repeatedGroups(pattern: String): List<String> {
        val bodies = mutableListOf<String>()
        val open = ArrayDeque<Int>()
        var inClass = false
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                c == '\\' -> {
                    i++
                }
                inClass -> {
                    if (c == ']') {
                        inClass = false
                    }
                }
                c == '[' -> {
                    inClass = true
                    if (pattern.getOrNull(i + 1) == '^') {
                        i++
                    }
                    if (pattern.getOrNull(i + 1) == ']') {
                        i++
                    }
                }
                c == '(' -> {
                    open.addLast(i)
                }
                c == ')' -> {
                    val start = open.removeLast()
                    if (isRepeat(pattern, i + 1)) {
                        bodies.add(groupBody(pattern.substring(start + 1, i)))
                    }
                }
            }
            i++
        }
        return bodies
    }

    private fun isRepeat(pattern: String, at: Int): Boolean {
        val c = pattern.getOrNull(at)
        return c == '*' || c == '+' || c == '{' && Regex("""\{\d+,\d*}""").matchesAt(pattern, at)
    }

    /** Strips `?:`, `?<name>` and the like from the start of a group. */
    private fun groupBody(inner: String): String {
        if (!inner.startsWith("?")) {
            return inner
        }
        val named = Regex("""^\?<[A-Za-z][A-Za-z0-9]*>""").find(inner)
        return when {
            named != null -> { inner.substring(named.value.length) }
            inner.startsWith("?:") || inner.startsWith("?>") -> { inner.substring(2) }
            else -> { "(?$inner)" }
        }
    }
}
