package co.uzzu.kondor.content

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlList
import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlNode
import com.charleskorn.kaml.YamlNull
import com.charleskorn.kaml.YamlScalar
import com.charleskorn.kaml.YamlTaggedNode
import co.uzzu.kondor.config.Toml

/** A content file split into its front matter and body. */
data class ContentFile(
    val frontMatter: Map<String, Any?>,
    val body: String,
    /** Line of the file where [body] starts, counted from 1. */
    val bodyLine: Int = 1,
)

object FrontMatter {
    private val IntPattern = Regex("[-+]?[0-9]+")
    private val FloatPattern = Regex("""[-+]?(\.[0-9]+|[0-9]+(\.[0-9]*)?)([eE][-+]?[0-9]+)?""")

    fun split(text: String): ContentFile {
        // Like Hugo, whitespace before the opening delimiter is ignored.
        val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n")
        val src = normalized.trimStart()
        val leadingLines = normalized.substring(0, normalized.length - src.length).count { it == '\n' }
        val delimiter = when {
            src.startsWith("---\n") -> {
                "---"
            }
            src.startsWith("+++\n") -> {
                "+++"
            }
            else -> {
                return ContentFile(emptyMap(), src, leadingLines + 1)
            }
        }
        val start = delimiter.length + 1
        val close = Regex("^" + Regex.escape(delimiter) + "[ \\t]*$", RegexOption.MULTILINE)
            .find(src, start - 1)?.takeIf { it.range.first >= start - 1 }
            ?: throw IllegalArgumentException("front matter is not closed with '$delimiter'")
        val header = if (close.range.first > start) {
            src.substring(start, close.range.first)
        } else {
            ""
        }
        val afterClose = close.range.last + 1
        val bodyStart = if (src.startsWith("\n", afterClose)) {
            afterClose + 1
        } else {
            afterClose
        }
        val frontMatter = when (delimiter) {
            "---" -> {
                parseYaml(header)
            }
            else -> {
                Toml.parse(header)
            }
        }
        val bodyLine = leadingLines + src.substring(0, bodyStart).count { it == '\n' } + 1
        return ContentFile(frontMatter, src.substring(bodyStart), bodyLine)
    }

    private fun parseYaml(text: String): Map<String, Any?> {
        if (text.isBlank()) {
            return emptyMap()
        }
        @Suppress("UNCHECKED_CAST")
        return toValue(Yaml.default.parseToYamlNode(text)) as? Map<String, Any?> ?: emptyMap()
    }

    private fun toValue(node: YamlNode): Any? = when (node) {
        is YamlNull -> {
            null
        }
        is YamlScalar -> {
            scalar(node.content)
        }
        is YamlList -> {
            node.items.map(::toValue)
        }
        is YamlMap -> {
            node.entries.entries.associateTo(LinkedHashMap()) { (k, v) -> k.content to toValue(v) }
        }
        is YamlTaggedNode -> {
            toValue(node.innerNode)
        }
        else -> {
            node.toString()
        }
    }

    /** Plain YAML scalars become booleans or numbers when they look like one, as in YAML 1.2's core schema. */
    private fun scalar(content: String): Any? = when {
        content == "true" || content == "True" || content == "TRUE" -> {
            true
        }
        content == "false" || content == "False" || content == "FALSE" -> {
            false
        }
        content == "~" || content == "null" -> {
            null
        }
        IntPattern.matches(content) -> {
            content.toLongOrNull() ?: content
        }
        FloatPattern.matches(content) -> {
            content.toDouble()
        }
        else -> {
            content
        }
    }

}
