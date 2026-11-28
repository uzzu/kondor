package co.uzzu.kondor.template

import co.uzzu.kondor.content.FrontMatter

/** A template, its data as JSON, and the output (or error) that Go produces for it. */
internal data class GoldenCase(
    val name: String,
    val template: String,
    val data: String,
    val expected: String,
    val isError: Boolean,
) {
    /** The data, parsed from JSON (a subset of YAML) the same way front matter is. */
    fun dataValue(): Any? {
        if (data.isEmpty()) {
            return null
        }
        return FrontMatter.split(listOf("---", "v: $data", "---", "").joinToString("\n")).frontMatter["v"]
    }
}
