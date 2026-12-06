package co.uzzu.kondor.markup.kondormark

/**
 * What Hugo hands a link or image render hook: [destination] and [title] as written in the source (with
 * backslash escapes and entities left in), [text] as rendered HTML, and [plainText] without markup.
 */
data class LinkContext(
    val destination: String,
    val title: String,
    val text: String,
    val plainText: String,
    val attributes: List<Attribute> = emptyList(),
)

/** Renders links and images in place of goldmark's renderer, as Hugo's render hooks do. Null leaves goldmark's. */
data class RenderHooks(
    val link: ((LinkContext) -> String)? = null,
    val image: ((LinkContext) -> String)? = null,
)
