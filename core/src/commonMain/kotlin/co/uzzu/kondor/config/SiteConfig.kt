package co.uzzu.kondor.config

/** The template syntax of a site's or theme's files. */
enum class Syntax {
    /** The compatibility syntax: Go templates in layouts and `{{< >}}` shortcodes in content. */
    Go,

    /** The Kotlin-style syntax: `${ }` in layouts and content. */
    Kotlin,
    ;

    companion object {
        const val Key = "syntax"

        /** Reads the `syntax` value of a config file; [file] names it in the error. */
        fun of(value: Any?, file: String): Syntax = when (value?.toString()) {
            null, "go" -> {
                Go
            }
            "kotlin" -> {
                Kotlin
            }
            else -> {
                throw IllegalArgumentException("""$file: syntax must be "go" or "kotlin", not "$value"""")
            }
        }
    }
}

/** Site configuration read from `config.toml` / `hugo.toml`. Unknown keys are kept in [raw]. */
data class SiteConfig(
    val baseURL: String = "",
    val title: String = "",
    val languageCode: String = "",
    val theme: String? = null,
    val uglyURLs: Boolean = false,
    /** section -> pattern, e.g. `post` -> `post/:slug`. */
    val permalinks: Map<String, String> = emptyMap(),
    /** singular -> plural, e.g. `tag` -> `tags`. */
    val taxonomies: Map<String, String> = DefaultTaxonomies,
    val params: Map<String, Any?> = emptyMap(),
    val buildDrafts: Boolean = false,
    val markdownUnsafe: Boolean = false,
    /** The syntax of the site's content and layouts. */
    val syntax: Syntax = Syntax.Go,
    val raw: Map<String, Any?> = emptyMap(),
) {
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

            val unsafe = table("markup")["goldmark"]
                .let { it as? Map<*, *> }?.get("renderer")
                .let { it as? Map<*, *> }?.get("unsafe") as? Boolean ?: false

            return SiteConfig(
                baseURL = string("baseURL") ?: "",
                title = string("title") ?: "",
                languageCode = string("languageCode") ?: "",
                theme = string("theme"),
                uglyURLs = bool("uglyURLs"),
                permalinks = table("permalinks").mapValues { it.value.toString() },
                taxonomies = if ("taxonomies" in m) {
                    table("taxonomies").mapValues { it.value.toString() }
                } else {
                    DefaultTaxonomies
                },
                params = table("params"),
                buildDrafts = bool("buildDrafts"),
                markdownUnsafe = unsafe,
                syntax = Syntax.of(m[Syntax.Key], file),
                raw = map,
            )
        }
    }
}
