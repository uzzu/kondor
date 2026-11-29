# Step 5: Kotlin-style syntax in content

Status: proposal · Last updated: 2026-11-29

Step 4 gave layouts a Kotlin-style syntax. Content files still need the reference generator's own syntax wherever they call a shortcode. Step 5 lets an article be written without it, so that a site can leave the compatibility syntax behind entirely.

The compatibility syntax keeps working unchanged. Both kinds of content file can be used in the same site.

## What is specific to the reference generator in content today

| Syntax | Example | Used on the reference site |
| --- | --- | --- |
| Shortcode call, output inserted as HTML | `{{< gist uzzu c9311e7b450ff539f501ed6af5fa3359 >}}` | 2 articles |
| Shortcode call, output rendered as Markdown | `{{% note %}}text{{% /note %}}` | none |
| Escaped shortcode call | `{{</* gist … */>}}` | none |
| Shortcode template | `layouts/shortcodes/gist.html`, written in Go template syntax | none (the built-in `gist` is used) |
| Summary divider | `<!--more-->` | 47 articles |

Front matter (YAML or TOML) and Markdown itself are not specific to the reference generator and stay as they are.

## 1. Files

A content file uses the new syntax when its name has `.kt` before the extension: `content/post/hot-coroutines.kt.md`. The `.kt` is dropped wherever the file name is used, so `hot-coroutines.kt.md` and `hot-coroutines.md` are the same page and get the same URL. Having both in one directory is an error.

In a `.kt.md` file, `{{< >}}` and `{{% %}}` are plain text. One file never mixes the two syntaxes.

Only files that call shortcodes need to be renamed. A `.md` file without shortcodes is the same in both syntaxes.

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
- `${ }` is not interpreted inside code spans, fenced code blocks or indented code blocks. Kotlin code such as `println("${x}")` in a code block stays as it is, without escaping. (The reference generator does process shortcodes inside code blocks, which is why it needs `{{</* */>}}`.)
- Outside code, a literal `${` is written as `${"$"}{`, as in layouts.
- An unknown shortcode or a bad argument is reported with the line and column in the `.kt.md` file.

Content can only call shortcodes. Other expressions, such as `${page.title}`, are not allowed in content: logic belongs in layouts and shortcodes, and content stays readable as plain Markdown.

## 3. Summary divider

`<!--more-->` stays as it is in both syntaxes. It is an HTML comment, so other Markdown tools already hide it, and changing it would touch most articles for no gain.

## 4. Shortcode templates in the new syntax

A shortcode can be written as `layouts/shortcodes/<name>.kt.html`. It wins over `<name>.html` in the same directory, as for layouts. Inside it:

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

Either kind of content file can call either kind of shortcode template. The built-in shortcodes stay available.

## 5. Moving an existing site

For a site like the reference site:

1. Rename each file that calls a shortcode from `.md` to `.kt.md` and rewrite its calls: `{{< gist uzzu c9311e… >}}` becomes `${ gist("uzzu", "c9311e…") }`.
2. Build and compare with the output from before the change. Nothing should differ.

On the reference site this is 2 files and 2 calls, so it is done by hand. A converter command can be added later if a larger site needs one.

## Done when

- A test site with the same articles written in both syntaxes builds the same HTML from each, including nested calls and bodies.
- On the reference site, converting the 2 articles leaves the output unchanged.
- `${` inside code spans and code blocks is left as written.
- A shortcode written as `.kt.html` and as `.html` produces the same output.

## Open questions

- [ ] File name (`.kt.md`) or a front matter key to choose the syntax. Proposed: the file name, as for layouts, so that editors and tools can tell the files apart.
- [ ] Whether content should allow expressions other than shortcode calls. Proposed: no.
