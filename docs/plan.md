# kondor plan

Last updated: 2026-12-02 · uzzu

kondor is a static site generator written in Kotlin/Native, inspired by Hugo.

## Roadmap

Each step ends when its gate is passed.

```mermaid
flowchart LR
    S1["1. Foundation"]
    S2["2. Content pipeline"]
    S3["3. Template engine"]
    S4["4. Kotlin-style syntax"]
    S5["5. Kotlin-style content"]
    S6["6. Built-in templates"]
    S1 -- "CI passes on 3 OSes" --> S2
    S2 -- "Every page is written" --> S3
    S3 -- "Output matches the reference" --> S4
    S4 -- "Both syntaxes build the same HTML" --> S5
    S5 -- "Go syntax retired" --> S6
```

1. **Foundation**: Kotlin Multiplatform project, CI for macOS/Linux/Windows, output comparison tests.
2. **Content pipeline**: config, front matter, Markdown, permalinks, aliases, static files.
3. **Template engine**: template parser and executor, layout lookup, template functions, shortcodes.
4. **Kotlin-style syntax**: date formats, a new template syntax, a live-reload server. See [design/kotlin-syntax.md](design/kotlin-syntax.md).
5. **Kotlin-style content**: a `syntax` setting per site and theme in place of `.kt.html` names, and shortcode calls and templates in the new syntax, so that content needs no syntax specific to the reference. See [design/content-syntax.md](design/content-syntax.md).
6. **Built-in templates**: the built-in templates rewritten in the Kotlin-style syntax, with the syntax they need (`val`, `return`, `is`, `parseUrl`, `xmlEscape`), and the same output as the reference. See [design/builtin-templates.md](design/builtin-templates.md).

## Technology

| Item | Choice | Status |
| --- | --- | --- |
| Targets | `macosArm64` `linuxX64` `mingwX64`, plus `jvm` for development | In place |
| Build | Gradle 9.2.1 (wrapper), version catalog | In place |
| File system | Okio 3.18.2 | In place |
| CLI | Clikt 5.2.1 | In place |
| YAML front matter | kaml 0.104.0 | In place |
| TOML (config and front matter) | Small custom parser (`co.uzzu.kondor.config.Toml`) | In place |
| Templates | The Kotlin-style syntax (`co.uzzu.kondor.template.kotlin`), compiled to and run on a port of Go's `text/template` and `html/template` (`co.uzzu.kondor.template`), which is checked against Go's output | In place |
| Development server | Ktor 3.6.1 (CIO engine) | In place |
| Markdown | Port of goldmark 1.7.8 with Hugo's extensions and renderers (the `kondormark` module, package `co.uzzu.kondor.markup.kondormark`), checked against Hugo's output | In place |
| Syntax highlighting | Port of Chroma 2.14.0 (the `highlight` module, package `co.uzzu.kondor.highlight`): its regex lexer engine and HTML formatter, the monokai style, and the Kotlin, C#, Groovy, Bash and XML lexers generated from Chroma's definitions by `compat/chroma/gen.py` | In place |

Shared code lives in `commonMain`. Tests run on the JVM during development; native builds and tests run in CI.

**Testing**: `compat/build-expected.sh` exports the sites listed in `compat/sites.txt` (kept out of the repository) to the reference syntax with `kondor compat-export` and builds them with the reference to produce the expected output, and `compat/run.sh` compares kondor's output of the original sites with it file by file. The Markdown and syntax highlighting tests use cases generated from the reference by the other scripts under `compat/`.

## Progress

| Date | Done |
| --- | --- |
| 2026-12-02 | `compat-export` writes values that Go cannot compute in one expression, an `if` without `else`, `?.` on a page and `?:`, into a variable by statements before the action, and writes `val` and a `return` that ends a partial. An `if` with `else` is no longer `cond`, which computed both branches. It reports every construct it cannot write, not only the first. `compat/sites/expressions` covers these and is identical to the reference's output |
| 2026-12-02 | Step 6: the built-in templates (alias, opengraph, disqus, RSS, sitemap, `gist`, `_funcs/get-page-images`) are in the Kotlin-style syntax under `core/src/templates`, with `val`, `return`, `is`, `parseUrl` and `xmlEscape` added to the syntax. No template text in the Go syntax is left in kondor. The reference site and the test sites under `compat/sites/` are identical to the reference's output. Fixed on the way: term paths keep every white space as `-`, and `plainify` gives HTML |
| 2026-12-02 | Output comparison is back without the compatibility syntax: `kondor compat-export` writes a Kotlin-style site in the reference syntax, failing on anything without an exact equivalent. The reference site's 167 files are identical to the reference's output. It found that `site.Language.LanguageCode` must default to `en`, now fixed |
| 2026-12-02 | The compatibility syntax is retired. Layouts, shortcode templates and content are written in the Kotlin-style syntax only, `syntax = "go"` is an error, and `{{< >}}` in content is plain text with a warning. The built-in templates stay as they are. |
| 2026-11-30 | Syntax highlighting: Chroma's lexer engine and HTML formatter with Hugo's default settings. The reference site's output is now identical to the reference (0 differing files) |
| 2026-11-29 | Markdown: goldmark ported with the extensions and renderers Hugo sets up (tables, strikethrough, linkify, task lists, typographer, definition lists, footnotes, heading IDs, `unsafe`). It matches Hugo on 785 inputs, from the CommonMark spec, goldmark's tests and Hugo's renderers. On the reference site, the only files that still differ are the 11 with highlighted code |
| 2026-11-29 | Step 5: `syntax` setting in the site config and `theme.toml` in place of `.kt.html` names; shortcode calls `${ name(args) { body } }` in content, left alone inside code; shortcode templates with `args`, `inner`, `parent`, `ordinal`, `name`; `markdownify`; warnings for leftover `{{< >}}`. On the reference site, switching to `syntax = "kotlin"` and rewriting its 2 calls leaves the output unchanged |
| 2026-11-28 | Step 3: template parser, executor and contextual HTML escaping; layout lookup with base templates and blocks; page and site objects; template functions; partials; built-in templates; shortcodes; summaries; feeds with absolute links; sitemap. On the reference site, every file that does not contain Markdown output is identical; the rest differ only where the Markdown renderer does |
| 2026-11-28 | Step 2: config, front matter, content tree, taxonomies, permalinks, aliases, static files. Every expected file is written at the right path (0 missing, 0 extra); content still uses placeholder templates |
| 2026-11-28 | Step 1: project scaffold, comparison tests, CI passing on macOS, Linux and Windows |

## Open questions

- [x] Markdown: write a renderer that matches the reference HTML, or adapt an existing library's output
- [ ] Skip pages with a future `date` or a past `expiryDate`, as the reference does by default
- [x] Sitemap: match the reference's `lastmod` and ordering
- [x] Syntax highlighting of code blocks, which the reference does while rendering Markdown
- [ ] Highlighting: lexers for other languages (they are left unhighlighted), and code block options such as `linenos` and `hl_lines`
- [ ] Title collation is an approximation of the Unicode Collation Algorithm; check it against more scripts
- [ ] Template functions: only the ones the reference site uses are implemented so far
