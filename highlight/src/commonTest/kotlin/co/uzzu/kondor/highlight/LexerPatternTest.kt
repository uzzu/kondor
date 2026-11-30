package co.uzzu.kondor.highlight

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Checks the generated lexers' patterns for what Kotlin/Native's regex engine handles differently from the JVM's,
 * which the tests on the JVM would not catch.
 */
class LexerPatternTest {
    private val patterns = Lexers.flatMap { lexer ->
        lexer.states.flatMap { state -> state.rules.mapNotNull { rule -> rule.pattern } }
    }

    /** A repeated group whose body can match nothing makes the engine recurse without end, and the process crashes. */
    @Test
    fun noRepeatedGroupMatchesEmpty() {
        val found = mutableListOf<String>()
        for (pattern in patterns) {
            for (body in repeatedGroups(pattern)) {
                if (Regex("(?:$body)").matches("")) {
                    found.add("($body) in $pattern")
                }
            }
        }
        assertEquals(emptyList(), found)
    }

    /**
     * A negated class that mixes characters with a `\p{...}` property, or holds a nested class, matches the wrong
     * characters: `[^a\p{Z}]` matches `a` and spaces. gen.py writes those with a lookahead instead.
     */
    @Test
    fun noNegatedClassWithPropertyOrNestedClass() {
        val found = patterns.filter { pattern -> negatedClasses(pattern).any { "\\p" in it || "[" in it } }
        assertEquals(emptyList(), found)
    }

    @Test
    fun findsNegatedClasses() {
        assertEquals(listOf("""a\p{Z}""", "b[^c"), negatedClasses("""[^a\p{Z}][x][\[^z][^b[^c]]"""))
    }

    /** The contents of the negated classes in [pattern], up to the first unescaped `]` after their start. */
    private fun negatedClasses(pattern: String): List<String> {
        val classes = mutableListOf<String>()
        var i = 0
        while (i < pattern.length) {
            when {
                pattern[i] == '\\' -> {
                    i++
                }
                pattern.startsWith("[^", i) -> {
                    val end = classEnd(pattern, i + 2)
                    classes.add(pattern.substring(i + 2, end))
                    i = end
                }
            }
            i++
        }
        return classes
    }

    private fun classEnd(pattern: String, from: Int): Int {
        var j = from
        while (j < pattern.length && pattern[j] != ']') {
            j += if (pattern[j] == '\\') { 2 } else { 1 }
        }
        return j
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
