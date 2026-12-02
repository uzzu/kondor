package co.uzzu.kondor.render

/** What a page needs from the layout lookup. */
data class LayoutDescriptor(
    val kind: String,
    val type: String,
    val section: String,
    val layout: String = "",
    val outputFormatName: String = "html",
    val suffix: String = "html",
    val baseof: Boolean = false,
) {
    val isList: Boolean get() = kind != "page" && kind != "404" && kind != "sitemap" && kind != "sitemapindex"
}

/** Computes the ordered candidate template names for a page, most specific first. */
object Layouts {
    private val ReservedSections = setOf("shortcodes", "partials")

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    fun resolve(d: LayoutDescriptor): List<String> {
        val b = Builder(d)
        if (d.layout.isNotEmpty()) {
            b.layouts(d.layout)
        }
        if (d.type.isNotEmpty()) {
            b.types(d.type)
        }
        when (d.kind) {
            "page" -> {
                b.layouts("single")
                b.sectionType()
            }
            "home" -> {
                b.layouts("index", "home")
                b.types("")
            }
            "section" -> {
                if (d.section.isNotEmpty()) {
                    b.layouts(d.section)
                }
                b.sectionType()
                b.kind()
            }
            "term" -> {
                b.kind()
                if (d.section.isNotEmpty()) {
                    b.layouts(d.section)
                }
                b.layouts("taxonomy")
                b.types("taxonomy")
                b.sectionType()
            }
            "taxonomy" -> {
                if (d.section.isNotEmpty()) {
                    b.layouts(d.section + ".terms")
                }
                b.sectionType()
                b.layouts("terms")
                b.kind()
            }
            "404" -> {
                b.layouts("404")
                b.types("")
            }
            "sitemap" -> {
                b.layouts("sitemap")
                b.types("")
            }
        }
        val isRss = d.outputFormatName == "rss"
        if (!d.baseof && isRss) {
            b.layouts("")
        }
        if (d.baseof || d.kind != "404") {
            b.types("_default")
        }
        if (d.isList) {
            b.layouts("list")
        }
        if (d.baseof) {
            b.layouts("baseof")
        }
        val result = b.variations().toMutableList()
        if (!d.baseof && isRss) {
            result += "_internal/_default/rss.xml"
        }
        if (d.kind == "sitemap") {
            result += "_internal/_default/sitemap.xml"
        }
        return result.distinct()
    }

    private class Builder(private val d: LayoutDescriptor) {
        private val layoutVariations = mutableListOf<String>()
        private val typeVariations = mutableListOf<String>()

        fun layouts(vararg vars: String) {
            for (v in vars) {
                layoutVariations += if (d.baseof && v != "baseof") { "$v-baseof" } else { v }
            }
        }

        fun types(vararg vars: String) {
            vars.filterTo(typeVariations) { it !in ReservedSections }
        }

        fun sectionType() {
            if (d.section.isNotEmpty()) {
                types(d.section)
            }
        }

        fun kind() {
            layouts(d.kind)
            types(d.kind)
        }

        fun variations(): List<String> {
            val variations = listOf(d.outputFormatName.lowercase(), "")
            return typeVariations.flatMap { type ->
                variations.flatMap { variation ->
                    layoutVariations.mapNotNull { layout -> path(type, layout, variation, d.suffix) }
                }
            }
        }

        private fun path(type: String, layout: String, variation: String, extension: String): String? {
            val both = layout.isEmpty() && variation.isEmpty()
            val either = layout.isEmpty() || variation.isEmpty()
            val incomplete = extension.isEmpty() && either
            if (both || incomplete) {
                return null
            }
            val parts = listOf(layout, variation, extension).filter { it.isNotEmpty() }.joinToString(".")
            return if (type.isNotEmpty()) { "$type/$parts" } else { parts }
        }
    }
}
