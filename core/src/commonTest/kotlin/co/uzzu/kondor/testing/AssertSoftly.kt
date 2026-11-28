package co.uzzu.kondor.testing

import kotlin.test.assertContains as hardAssertContains
import kotlin.test.assertEquals as hardAssertEquals
import kotlin.test.assertFalse as hardAssertFalse
import kotlin.test.assertNotNull as hardAssertNotNull
import kotlin.test.assertNull as hardAssertNull
import kotlin.test.assertTrue as hardAssertTrue

/**
 * Runs [block] and reports every failed assertion inside it at once, instead of stopping at the first.
 *
 * Inside the block, `assertEquals`, `assertTrue` and friends resolve to the soft versions on
 * [SoftAssertions], so ordinary kotlin.test code can be wrapped as-is. Other assertions can be
 * made soft with [SoftAssertions.softly].
 */
fun assertSoftly(block: SoftAssertions.() -> Unit) {
    val scope = SoftAssertions()
    try {
        scope.block()
    } catch (e: AssertionError) {
        // A hard assertion inside the block still counts, after the soft failures before it.
        scope.failures += e
    }
    scope.throwIfFailed()
}

class SoftAssertions internal constructor() {
    internal val failures = mutableListOf<AssertionError>()

    /** Runs [assertion] and records its failure instead of throwing. */
    fun softly(assertion: () -> Unit) {
        try {
            assertion()
        } catch (e: AssertionError) {
            failures += e
        }
    }

    fun <T> assertEquals(expected: T, actual: T, message: String? = null) =
        softly { hardAssertEquals(expected, actual, message) }

    fun assertTrue(actual: Boolean, message: String? = null) = softly { hardAssertTrue(actual, message) }

    fun assertFalse(actual: Boolean, message: String? = null) = softly { hardAssertFalse(actual, message) }

    fun assertNull(actual: Any?, message: String? = null) = softly { hardAssertNull(actual, message) }

    fun assertNotNull(actual: Any?, message: String? = null) = softly { hardAssertNotNull(actual, message) }

    fun <T> assertContains(iterable: Iterable<T>, element: T, message: String? = null) =
        softly { hardAssertContains(iterable, element, message) }

    fun assertContains(charSequence: CharSequence, other: CharSequence, message: String? = null) =
        softly { hardAssertContains(charSequence, other, message = message) }

    internal fun throwIfFailed() {
        when (failures.size) {
            0 -> {
                return
            }
            1 -> {
                throw failures.single()
            }
            else -> {
                val message = buildString {
                    append("${failures.size} assertions failed:")
                    failures.forEachIndexed { i, e -> append("\n${i + 1}) ${e.message}") }
                }
                throw AssertionError(message).also { error -> failures.forEach { error.addSuppressed(it) } }
            }
        }
    }
}
