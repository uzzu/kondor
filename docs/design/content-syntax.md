# Step 5: Kotlin-style syntax in content

Status: implemented · Last updated: 2026-11-29

> **Update 2026-12-02:** the compatibility syntax has been retired. Layouts, shortcode templates and content are written in the Kotlin-style syntax only; `syntax` may be left out or set to `kotlin`, and `syntax = "go"` is an error. What this document says about compatibility layouts and the `go` setting describes the state before then.

Step 4 gave layouts a Kotlin-style syntax. Content files still need the reference generator's own syntax wherever they call a shortcode. Step 5 lets an article be written without it, so that a site can leave the compatibility syntax behind entirely.

The goal is for the Kotlin-style syntax to replace the compatibility syntax, not to sit beside it. So the syntax is chosen by a setting, not by the file name: files keep their usual names (`.md`, `.html`), and step 4's `.kt.html` names go away.

## What is specific to the reference generator in content today

| Syntax | Example | Used on the reference site |
| --- | --- | --- |
| Shortcode call, output inserted as HTML | `{{< gist uzzu c9311e7b450ff539f501ed6af5fa3359 >}}` | 2 articles |
| Shortcode call, output rendered as Markdown | `{{% note %}}text{{% /note %}}` | none |
| Escaped shortcode call | `{{</* gist … */>}}` | none |
| Shortcode template | `layouts/shortcodes/gist.html`, written in Go template syntax | none (the built-in `gist` is used) |
| Summary divider | `<!--more-->` | 47 articles |

Front matter (YAML or TOML) and Markdown itself are not specific to the reference generator and stay as they are.

## 1. Choosing the syntax

The site's config and each theme's `theme.toml` say which syntax their files use:

```toml
syntax = "kotlin"   # or "go", the compatibility syntax
```

| Setting in | Applies to |
| --- | --- |
| Site config (`config.toml`, `hugo.toml`, …) | The site's `content/` and `layouts/` |
| A theme's `theme.toml` | That theme's `layouts/` |

- Without the key, the syntax is `go`, so existing sites and themes build as before. Once the compatibility syntax is retired, the default becomes `kotlin`.
- Files keep their usual names: `content/post/hot-coroutines.md`, `layouts/_default/single.html`, `layouts/shortcodes/gist.html`.
- A site and its theme can use different syntaxes, so a site can switch before its theme does, or the other way round. A site layout that overrides a theme layout is read in the site's syntax. Calls between them work in both directions: a Kotlin-style layout can call a compatibility partial, and content in either syntax can call a shortcode written in either syntax.
- Within one site or one theme there is one syntax. Switching a theme means converting all its layouts at once (basics has 15).
- In `kotlin` content, `{{< >}}` and `{{% %}}` are plain text. Because a forgotten call would otherwise be printed silently, kondor warns about each one it finds outside code, with its line and column.

### What changes from step 4

Step 4 chose the syntax by the file name: `single.kt.html` was Kotlin-style and won over `single.html`. That rule is removed, and `.kt.html` files are no longer recognised. Nothing outside kondor's own tests uses them yet, since no release has been published. The step 4 test theme moves to `syntax = "kotlin"` with plain `.html` names.

## 2. Shortcode calls

```markdown
${ gist("uzzu", "c9311e7b450ff539f501ed6af5fa3359") }

${ gist("uzzu", "2efae3f1b52c4395062c7f348527d985", "00_hot_suspend_function.kt") }

${ figure(src = "/images/df_screenshot.png", alt = "Screenshot") }

${ note {
Text with **Markdown**, and ${ gist("uzzu", "83bf7a2278316ab8461b1883b36c5478") } nested.
} }
```

Rules:

- `${ name(arguments) }` calls the shortcode `name`. Arguments are string, number or boolean literals, all positional or all named, as with the compatibility syntax.
- A body in braces after the call is the shortcode's inner text. It is passed to the shortcode as written. The shortcode renders it with `inner.markdownify()` when it should be Markdown. This one form replaces both `{{< >}}` and `{{% %}}`.
- The shortcode's output is inserted as HTML and is not processed as Markdown again.
- Calls can be nested inside a body.
- `${ }` is not interpreted inside code spans, fenced code blocks or indented code blocks. Kotlin code such as `println("${x}")` in a code block stays as it is, without escaping. (The reference generator does process shortcodes inside code blocks, which is why it needs `{{</* */>}}`.) A line indented by four spaces or a tab after a blank line counts as an indented code block, also inside a list item, so a call in a list item is indented by fewer than four spaces.
- Outside code, a literal `${` is written as `${"$"}{`, as in layouts.
- An unknown shortcode or a bad argument is reported with the line and column in the content file.

Content can only call shortcodes. Other expressions, such as `${page.title}`, are not allowed in content: logic belongs in layouts and shortcodes, and content stays readable as plain Markdown.

## 3. Summary divider

`<!--more-->` stays as it is in both syntaxes. It is an HTML comment, so other Markdown tools already hide it, and changing it would touch most articles for no gain.

## 4. Shortcode templates in the new syntax

In a site or theme with `syntax = "kotlin"`, `layouts/shortcodes/<name>.html` is written in the Kotlin-style syntax. Inside it:

| Name | Value |
| --- | --- |
| `args[0]`, `args["file"]` | A positional or named argument |
| `args.size`, `args.isNamed` | Number of arguments; whether they are named |
| `inner` | The body, or `null` without one |
| `page`, `site` | The page being rendered and the site |
| `parent` | The enclosing shortcode, or `null` |
| `ordinal`, `name` | Position among the page's calls; the shortcode's name |

```html
<script src="https://gist.github.com/${args[0]}/${args[1]}.js${ if (args.size == 3) "?file=" + args[2] else "" }"></script>
```

The built-in shortcodes stay available to both syntaxes.

## 5. Moving an existing site

For a site like the reference site:

1. Add `syntax = "kotlin"` to the site config. The theme keeps its own setting.
2. Rewrite each shortcode call: `{{< gist uzzu c9311e… >}}` becomes `${ gist("uzzu", "c9311e…") }`. The warning from section 1 lists any that are left.
3. Check that no `${` outside code was meant as text. On the reference site there is none: its only `${` is inside a code block.
4. Build and compare with the output from before the change. Nothing should differ.

On the reference site this is 2 files and 2 calls, so it is done by hand. A converter command can be added later if a larger site needs one.

## Done when

- A test site written in both syntaxes, content and layouts, builds the same HTML from each, including nested calls and bodies.
- A site and a theme with different `syntax` settings build together.
- On the reference site, setting `syntax = "kotlin"` and converting the 2 articles leaves the output unchanged.
- `${` inside code spans and code blocks is left as written.
- `.kt.html` handling is removed and the step 4 tests pass with the setting instead.

## Open questions

- [x] File name or setting to choose the syntax: a setting in the site config and `theme.toml`; files keep `.md` and `.html` (decided 2026-11-29).
- [x] Whether a page's front matter may override the site's syntax during a move: no, one syntax per site (2026-11-29).
- [x] Whether content should allow expressions other than shortcode calls: no (2026-11-29).
