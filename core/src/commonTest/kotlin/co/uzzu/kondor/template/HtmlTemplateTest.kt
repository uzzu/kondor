package co.uzzu.kondor.template

import co.uzzu.kondor.template.html.HtmlTemplateSet
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test

class HtmlTemplateTest {
    @Test
    fun matchesGoHtmlTemplate() {
        assertSoftly {
            for (case in HtmlGolden.cases) {
                val result = runCatching {
                    HtmlTemplateSet().parse(case.name, case.template).execute(case.name, case.dataValue())
                }
                if (case.isError) {
                    assertTrue(result.isFailure, "${case.name}: expected an error but got ${result.getOrNull()}")
                } else {
                    assertEquals(case.expected, result.getOrElse { "ERROR: ${it.message}" }, case.name)
                }
            }
        }
    }
}
