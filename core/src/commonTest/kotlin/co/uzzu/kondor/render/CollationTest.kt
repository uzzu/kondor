package co.uzzu.kondor.render

import kotlin.test.Test
import kotlin.test.assertEquals

class CollationTest {
    /** Expected order produced by a reference UCA implementation with English tailoring. */
    private val expected = listOf(
        "(note)", "「quote」", "@user", "#tag", "~tilde", "\$cost", "10th", "1st", "2nd",
        "a", "A", "a b", "a_b", "a-b", "ab", "b", "B", "Echo", "eclair", "Éclair", "Gradle", "gradle!",
        "Kotlin", "kotlin 2", "Kotlin2", "omega", "under", "Ünder", "zebra", "Zebra", "Ω", "あいう", "アイウ", "漢字",
    )

    @Test
    fun sortsLikeTheReferenceCollator() {
        val shuffled = expected.reversed().sortedBy { it.length }
        assertEquals(expected, shuffled.sortedWith(Collation::compare))
    }
}
