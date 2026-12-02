package co.uzzu.kondor.render

/**
 * Built-in templates that `partial` finds by their short name when the site and its themes have no partial
 * of that name, as in Hugo v0.146 and later: `partial("opengraph.html")` runs `_internal/opengraph.html`.
 * Kotlin-style layouts have no `template` call, so this is how they reach these templates.
 * The templates themselves are under core/src/templates ([BuiltinTemplates]).
 */
internal object BuiltinPartials {
    val names: Map<String, String> = mapOf(
        "opengraph.html" to "_internal/opengraph.html",
        "disqus.html" to "_internal/disqus.html",
    )
}
