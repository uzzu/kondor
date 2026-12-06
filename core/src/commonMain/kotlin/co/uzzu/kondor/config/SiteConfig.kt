package co.uzzu.kondor.config

/**
 * The `syntax` key of the site config and `theme.toml`. Layouts and content are written in the Kotlin-style
 * syntax; the key may be left out or set to `kotlin`.
 */
object Syntax {
    const val Key = "syntax"

    /** Checks the `syntax` value of a config file; [file] names it in the error. */
    fun check(value: Any?, file: String) {
        when (value?.toString()) {
            null, "kotlin" -> {
                // The only syntax.
            }
            "go" -> {
                throw IllegalArgumentException(
                    """$file: syntax = "go" is no longer supported; write the layouts and content in the Kotlin-style syntax""",
                )
            }
            else -> {
                throw IllegalArgumentException("""$file: syntax must be "kotlin", not "$value"""")
            }
        }
    }
}

/** Site configuration read from `config.toml` / `hugo.toml`. Unknown keys are kept in [raw]. */
data class SiteConfig(
    val baseUrl: String = "",
    val title: String = "",
    val languageCode: String = "",
    /** The site's locale, such as `en-US`. Takes precedence over [languageCode]. */
    val locale: String = "",
    val theme: String? = null,
    val uglyUrls: Boolean = false,
    /** section -> pattern, e.g. `post` -> `post/:slug`. */
    val permalinks: Map<String, String> = emptyMap(),
    /** singular -> plural, e.g. `tag` -> `tags`. */
    val taxonomies: Map<String, String> = DefaultTaxonomies,
    val params: Map<String, Any?> = emptyMap(),
    val buildDrafts: Boolean = false,
    val markdownUnsafe: Boolean = false,
    /** The render hooks (`link`, `image`) whose `markup.goldmark.renderHooks.<kind>.useEmbedded` is `never`. */
    val noEmbeddedRenderHooks: Set<String> = emptySet(),
    val raw: Map<String, Any?> = emptyMap(),
) {
    /** The locale that templates see: [locale], else [languageCode], else the language (`en`). */
    val effectiveLocale: String get() = locale.ifEmpty { languageCode }.ifEmpty { "en" }

    /** Whether the built-in render hook for [kind] is used when the site and its themes have none. */
    fun useEmbeddedRenderHook(kind: String): Boolean = kind !in noEmbeddedRenderHooks

    companion object {
        val DefaultTaxonomies = linkedMapOf("tag" to "tags", "category" to "categories")
        val FileNames = listOf("hugo.toml", "config.toml")

        fun fromToml(text: String, file: String = "config.toml"): SiteConfig = fromMap(Toml.parse(text), file)

        fun fromMap(map: Map<String, Any?>, file: String = "config.toml"): SiteConfig {
            // Hugo treats top-level keys case-insensitively.
            val m = map.mapKeys { it.key.lowercase() }
            fun string(key: String) = m[key.lowercase()]?.toString()
            fun bool(key: String) = m[key.lowercase()] as? Boolean ?: false

            @Suppress("UNCHECKED_CAST")
            fun table(key: String) = m[key.lowercase()] as? Map<String, Any?> ?: emptyMap()

            // Keys below the top level are read case-insensitively too.
            fun Any?.at(key: String): Any? =
                (this as? Map<*, *>)?.entries?.firstOrNull { it.key.toString().lowercase() == key.lowercase() }?.value

            val goldmark = table("markup").at("goldmark")
            val unsafe = goldmark.at("renderer").at("unsafe") as? Boolean ?: false
            val noEmbedded = listOf("link", "image").filter { kind ->
                goldmark.at("renderHooks").at(kind).at("useEmbedded") == "never"
            }.toSet()

            Syntax.check(m[Syntax.Key], file)
            return SiteConfig(
                baseUrl = string("baseUrl") ?: "",
                title = string("title") ?: "",
                languageCode = string("languageCode") ?: "",
                locale = string("locale").orEmpty(),
                theme = string("theme"),
                uglyUrls = bool("uglyUrls"),
                permalinks = table("permalinks").mapValues { it.value.toString() },
                taxonomies = if ("taxonomies" in m) {
                    table("taxonomies").mapValues { it.value.toString() }
                } else {
                    DefaultTaxonomies
                },
                params = table("params"),
                buildDrafts = bool("buildDrafts"),
                markdownUnsafe = unsafe,
                noEmbeddedRenderHooks = noEmbedded,
                raw = map,
            )
        }
    }
}
