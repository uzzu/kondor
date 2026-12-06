package co.uzzu.kondor.markup.kondormark

/**
 * A Kotlin port of goldmark (https://github.com/yuin/goldmark, MIT License, Copyright (c) 2019 Yusuke Inuzuka)
 * configured the way Hugo configures it: GFM tables, strikethrough, linkify and task lists, typographer,
 * definition lists, footnotes and GitHub-style heading IDs. The renderers Hugo replaces follow Hugo
 * (https://github.com/gohugoio/hugo, Apache License 2.0). See third_party/goldmark/LICENSE.
 */
class Goldmark(
    private val unsafe: Boolean,
    private val codeBlocks: CodeBlockRenderer = PlainCodeBlockRenderer,
) {
    private val parser = Parser(
        blockParsers = listOf(
            SetextHeadingParser,
            DefinitionListParser,
            DefinitionDescriptionParser,
            ThematicBreakParser,
            ListParser,
            ListItemParser,
            CodeBlockParser,
            AtxHeadingParser,
            FencedCodeBlockParser,
            BlockquoteParser,
            HtmlBlockParser,
            FootnoteBlockParser,
            ParagraphParser,
        ),
        inlineParsers = listOf(
            TaskCheckBoxParser,
            CodeSpanParser,
            FootnoteParser,
            LinkParser,
            AutoLinkParser,
            RawHtmlParser,
            EmphasisParser,
            StrikethroughParser,
            LinkifyParser,
            TypographerParser,
        ),
        paragraphTransformers = listOf(LinkReferenceParagraphTransformer, TableParagraphTransformer),
        astTransformers = listOf(TableAstTransformer, FootnoteAstTransformer, HugoAttributesTransformer),
        closeBlockers = listOf(LinkParser),
    )

    /** Converts [markdown] to HTML, rendering links and images with [hooks] where it has them. */
    fun convert(markdown: String, hooks: RenderHooks = RenderHooks()): String {
        val document = parser.parse(markdown, Context(HugoIds()))
        return HtmlRenderer(markdown, unsafe, codeBlocks, hooks = hooks).render(document)
    }
}
