@file:Suppress("StringShouldBeRawString", "MaxLineLength")

package co.uzzu.kondor.compat

import co.uzzu.kondor.template.TemplateException
import co.uzzu.kondor.testing.assertSoftly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GoContentTest {
    private fun write(text: String) = GoContent("content/a.md").write(text)

    @Test
    fun callsBecomeShortcodes() {
        assertSoftly {
            assertEquals("---\ntitle: A\n---\nA {{< tag \"x\" 1 true >}} b", write("---\ntitle: A\n---\nA \${ tag(\"x\", 1, true) } b"))
            assertEquals("{{< figure src=\"/a b.png\" alt=\"x\" >}}", write("\${ figure(src = \"/a b.png\", alt = \"x\") }"))
            assertEquals(
                "{{< note >}}Some {{< tag \"y\" >}}.{{< /note >}}",
                write("\${ note() {\nSome \${ tag(\"y\") }.\n} }"),
            )
        }
    }

    @Test
    fun codeAndLiteralsStayAsWritten() {
        assertSoftly {
            assertEquals("`\${x}` and \${5}", write("`\${x}` and \${\"\$\"}{5}"))
            assertEquals("```\nval s = \"\${z}\"\n```\n", write("```\nval s = \"\${z}\"\n```\n"))
        }
    }

    @Test
    fun textTheReferenceWouldReadAsACallIsEscaped() {
        assertSoftly {
            assertEquals("`{{</* gist a b */>}}` {{%/* x */%}}", write("`{{< gist a b >}}` {{% x %}}"))
            val unclosed = assertFailsWith<TemplateException> { write("{{< x") }.message!!
            assertTrue(unclosed.contains("would be read as a shortcode call"), unclosed)
        }
    }
}
