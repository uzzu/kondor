package co.uzzu.kondor.testing

import kotlin.test.Test
import kotlin.test.assertEquals as hardAssertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue as hardAssertTrue

class AssertSoftlyTest {
    @Test
    fun passesWhenEveryAssertionPasses() {
        assertSoftly {
            assertEquals(1, 1)
            assertTrue(true)
            assertNull(null)
        }
    }

    @Test
    fun throwsTheOnlyFailureAsIs() {
        val error = assertFailsWith<AssertionError> {
            assertSoftly {
                assertEquals(1, 1)
                assertEquals("a", "b", "letters")
            }
        }

        hardAssertTrue(error.message!!.startsWith("letters"))
    }

    @Test
    fun reportsEveryFailure() {
        var reachedEnd = false

        val error = assertFailsWith<AssertionError> {
            assertSoftly {
                assertEquals(1, 2, "first")
                assertTrue(false, "second")
                softly { throw AssertionError("third") }
                reachedEnd = true
            }
        }

        hardAssertTrue(reachedEnd)
        val message = error.message!!
        hardAssertTrue(message.startsWith("3 assertions failed:"), message)
        hardAssertTrue("1) first" in message, message)
        hardAssertTrue("2) second" in message, message)
        hardAssertTrue("3) third" in message, message)
        hardAssertEquals(3, error.suppressedExceptions.size)
    }

    @Test
    fun keepsAHardFailureAfterSoftOnes() {
        val error = assertFailsWith<AssertionError> {
            assertSoftly {
                assertEquals(1, 2, "soft")
                throw AssertionError("hard")
            }
        }

        hardAssertTrue("1) soft" in error.message!!)
        hardAssertTrue("2) hard" in error.message!!)
    }
}
