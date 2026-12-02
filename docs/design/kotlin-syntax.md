# Step 4: Kotlin-style syntax

Status: implemented · Last updated: 2026-11-29

> **Update 2026-12-02:** the compatibility syntax has been retired. Layouts, shortcode templates and content are written in the Kotlin-style syntax only; `syntax` may be left out or set to `kotlin`, and `syntax = "go"` is an error. What this document says about compatibility layouts and the `go` setting describes the state before then.

Step 4 adds a second way to write layouts and date formats. The compatibility mode from step 3 stays as it is: existing layouts keep building with the same output, and both kinds of layout can be used in the same site.

The work comes in three parts, in this order:

1. Date format patterns
2. A Kotlin-style template syntax
3. `kondor serve`, a development server with live reload

## 1. Date format patterns

Go's reference-time layouts (`2006-01-02`, `02 Jan 2006`) are replaced by pattern letters, as in Kotlin and Java (`yyyy-MM-dd`, `dd MMM yyyy`).

| Pattern | Meaning | Example |
| --- | --- | --- |
| `yyyy` / `yy` | Year | `2026` / `26` |
| `M` / `MM` / `MMM` / `MMMM` | Month | `1` / `01` / `Jan` / `January` |
| `d` / `dd` | Day of month | `5` / `05` |
| `D` | Day of year | `333` |
| `E` / `EEEE` | Day of week | `Sun` / `Sunday` |
| `H` / `HH`, `h` / `hh` | Hour (0-23, 1-12) | `9` / `09` |
| `m` / `mm`, `s` / `ss` | Minute, second | `07` |
| `S`…`SSSSSSSSS` | Fraction of a second | `123` |
| `a` | AM/PM | `AM` |
| `z` | Zone name | `JST` |
| `XXX` / `xx` / `Z` | Offset | `+09:00` / `+0900` / `+0900` |
| `'text'` | Literal text; `''` is a single quote | `'at'` |

Where it is used:

- In the new template syntax, `format` takes a pattern: `${page.date.format("yyyy-MM-dd")}`.
- In compatibility layouts, `.Format` and `dateFormat` keep Go layouts. A new `.FormatPattern` method and `formatPattern` function take patterns, so a theme can switch one call at a time.

Patterns are parsed once and cached. Unknown letters are an error instead of being copied through, so that a typo does not silently print the wrong text.

## 2. Kotlin-style template syntax

### Look

Everything that is not HTML is written inside `${ }`, as in Kotlin string templates: values, conditions, loops and layout structure alike.

```html
${ extends("baseof") }

${ block("main") {
<article>
  <h1>${page.title}</h1>
  <time datetime="${page.date.format("yyyy-MM-dd'T'HH:mm:ssXXX")}">${page.date.format("dd MMM yyyy")}</time>
  ${page.content}
</article>

${ page.summary?.let {
  <p class="lead">${it}</p>
} }

<ul>
${ for (post in site.regularPages.filter { !it.draft }.take(5)) {
  <li><a href="${post.relPermalink}">${post.title}</a></li>
} }
</ul>

${ if (page.isHome) {
  ${ partial("intro.html", page) }
} else if (page.params["toc"] == true) {
  ${page.tableOfContents}
} }
} }
```

Two rules:

1. The inside of `${ … }` is a Kotlin expression.
2. Inside that expression, the braces of `if`, `else`, `for`, `when` branches, `?.let`, `.let`, `.forEach` and `block` hold template text again, which can use `${ }` in turn.

Details:

- Output is HTML-escaped by context (text, attribute, URL, script, style), exactly as in compatibility layouts. `safeHtml(...)`, `page.content` and partials are not escaped again.
- Expressions follow Kotlin: `==`, `!=`, `<`, `<=`, `&&`, `||`, `!`, `?:`, `?.`, `in`, `+ - * / %`, `..` and `until`, `[index]`, string and number literals, calls with parentheses, and lambdas for collections (`posts.filter { it.draft == false }`, `posts.sortedBy { p -> p.title }`). `if`, `when` and `for` with expression branches work too: `${ if (page.draft) "draft" else "" }`.
- Names are camelCase and map to the same page and site objects as compatibility layouts: `page.title`, `site.regularPages`, `post.date.year`, `page.params["key"]`. Inside a layout, `page` is the page being rendered, `site` the site, and `context` the value passed to a partial or block.
- Collections get Kotlin's names: `size`, `isEmpty()`, `isNotEmpty()`, `take`, `drop`, `first()`, `last()`, `firstOrNull()`, `filter`, `map`, `sortedBy`, `sortedByDescending`, `reversed()`, `groupBy`, `distinct()`, `contains`, `joinToString`. Strings get `length`, `uppercase()`, `lowercase()`, `trim()`, `replace`, `startsWith`, `endsWith`, `contains`, `take`, `plainify()`.
- Every template function is available as a function call: `absUrl("x")`, `urlize(tag)`, `partial("footer.html", page)`, `safeHtml(s)`. It can also be called as a member, with the receiver as its last argument: `tag.urlize()`, `page.summary.plainify()`. `partial("footer.html")` without a context passes the layout's own `context`.
- Built-in templates are reached with `partial` by their short name, as in Hugo v0.146 and later: `partial("opengraph.html")` and `partial("disqus.html")` run `_internal/opengraph.html` and `_internal/disqus.html` unless the site or a theme has a partial of that name. There is no `template` call.
- `extends("baseof")` marks a layout that only fills the blocks of its base template, which is found the same way as for compatibility layouts.
- `${ val name = expr }` names a value for the rest of the body it is in, and prints nothing. There is no `var`; a value that depends on a condition is written as one `if` or `when` expression. A name can be declared once per body.
- `${ return value }` ends a partial with a value: `partial("name", page)` then gives that value instead of the partial's text, which is dropped. It is only allowed in partials.
- `value is Map` and `value !is Map` check what a value is: `Map`, `List`, `String`, `Number` or `Boolean`.
- Functions the reference only has in a namespace are top-level, in camelCase with acronyms written as words: `parseUrl(s).scheme`, `xmlEscape(s)`.
- Names with an acronym write it as a word: `safeHtml`, `absUrl`, `relUrl`, `safeJs`. The reference's names (`safeHTML`, ...) give an error that names the new one. kondor's own code follows the same rule, which detekt checks. Object members are reached the same way: `site.baseUrl` reads `BaseURL`, `site.config.services.rss.limit` reads `RSS`. The site configuration key is `baseUrl` too (keys are read case-insensitively, as in the reference).
- Comments are Kotlin comments inside `${ }`: `${ /* note */ }` prints nothing.
- A `${ … }` statement that stands alone on its lines leaves no blank line behind, and neither do the line breaks right after a body's `{` and before its `}`. A body on one line keeps its spaces: `${ if (x) { a } }` prints ` a `. Braces in template text inside a body must balance; a lone brace is written as `${"{"}`.
- Unknown names are reported when the layout is loaded; reading a member of `null` is an error unless `?.` is used.

### Files

> Superseded by [step 5](content-syntax.md#1-choosing-the-syntax): the syntax is chosen by a `syntax` setting in the site config and `theme.toml`, and `.kt.html` names are removed.

A layout uses the new syntax when its name has `.kt` before the extension: `layouts/_default/single.kt.html`, `layouts/partials/header.kt.html`. It takes the place of `single.html` in the layout lookup, and wins over a `single.html` in the same directory. A new-syntax layout can call a compatibility partial and the other way round.

### How it is built

A `.kt.html` file is compiled into an ordinary Go template: text stays text, control statements become `if`, `range` and `define`, and each Kotlin expression becomes a call to an internal function that evaluates it with the variables in scope. The executor, the contextual escaper, base templates, blocks, partials and every template function are therefore shared with the compatibility mode. Errors point at the line and column in the `.kt.html` file.

## 3. `kondor serve`

- `kondor serve` builds the site into a temporary directory, serves it on `http://127.0.0.1:1313` (`--port`, `--bind`), and rebuilds when a file in `content/`, `layouts/`, `static/`, `themes/`, `data/`, `i18n/`, `assets/` or the config changes. Each build goes to a new directory, so a page is never served half old and half new, and a failed build keeps the previous one online.
- While serving, `baseUrl` is replaced with the server's address, so that absolute links stay on the local site.
- Changes are found by polling file modification times twice a second, which works the same way on macOS, Linux and Windows without native file-watching APIs.
- After a rebuild, open pages reload through a small script injected into HTML responses that listens on a server-sent events endpoint. The script is only added while serving, never to `kondor build` output.
- The HTTP server is Ktor 3.6.1 with its CIO engine, which is published for all three native targets.

## Done when

- Compatibility output for the reference site is unchanged.
- A test theme written in both syntaxes builds the same HTML from each.
- `kondor serve` reloads a page after a content, layout and static file change on all three operating systems.
