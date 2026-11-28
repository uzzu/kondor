# Step 4: Kotlin-style syntax

Status: proposal · Last updated: 2026-11-29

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

```html
@extends("baseof")

@block("main") {
<article>
  <h1>${page.title}</h1>
  <time datetime="${page.date.format("yyyy-MM-dd'T'HH:mm:ssXXX")}">${page.date.format("dd MMM yyyy")}</time>
  ${page.content}
</article>

@for (post in site.regularPages.take(5)) {
  <a href="${post.relPermalink}">${post.title}</a>
} @empty {
  <p>No posts yet.</p>
}

@if (page.params["toc"] == true && page.tableOfContents.isNotEmpty()) {
  ${page.tableOfContents}
} else if (page.isHome) {
  @partial("intro.html", page)
}
}
```

- `$name` and `${expression}` print a value, as in Kotlin string templates. Output is HTML-escaped by context (text, attribute, URL, script, style), exactly as in compatibility layouts.
- Statements start with `@`: `@if` / `else if` / `else`, `@for (x in xs)` with an optional `@empty`, `@val name = expression`, `@block`, `@extends`, `@partial`, `@break`, `@continue`. Blocks use braces.
- Expressions follow Kotlin: `==`, `!=`, `<`, `&&`, `||`, `!`, `?:`, `?.`, `in`, string literals, numbers, `[index]`, calls with parentheses, and lambdas for collections (`posts.filter { it.draft == false }`).
- Names are camelCase: `page.title`, `site.regularPages`, `post.date.year`. They map to the same page and site objects as compatibility layouts, so everything available there is available here.
- Collections get Kotlin's names: `take`, `drop`, `first`, `last`, `filter`, `map`, `sortedBy`, `groupBy`, `size`, `isEmpty`, `joinToString`, `contains`. Strings get `uppercase`, `lowercase`, `trim`, `replace`, `startsWith`, `plainify`, `truncate`.
- `@` and `$` are escaped as `@@` and `$$`.

### Files

A layout uses the new syntax when its name has `.kt` before the extension: `layouts/_default/single.kt.html`, `layouts/partials/header.kt.html`. The layout lookup tries the `.kt.html` file first and then the plain one, so a site can override one theme layout at a time in either syntax. A new-syntax layout can call a compatibility partial and the other way round.

### How it is built

The new syntax gets its own lexer and parser, but they produce the same parse tree as Go templates. The executor, the contextual escaper, base templates, blocks, partials and every template function are then shared with the compatibility mode. Only the front end and a small name-mapping layer (camelCase names, Kotlin collection functions) are new. Error messages point at the line and column in the `.kt.html` file.

## 3. `kondor serve`

- `kondor serve` builds the site into memory, serves it on `http://localhost:1313`, and rebuilds when a file in `content/`, `layouts/`, `static/`, `themes/` or the config changes.
- Changes are found by polling file modification times twice a second, which works the same way on macOS, Linux and Windows without native file-watching APIs.
- After a rebuild, open pages reload through a small script injected into HTML responses that listens on a server-sent events endpoint. The script is only added while serving, never to `kondor build` output.
- The HTTP server needs a native-capable library; Ktor's CIO engine is the first candidate, to be checked on all three targets before it is adopted.

## Done when

- Compatibility output for the reference site is unchanged.
- A test theme written in both syntaxes builds the same HTML from each.
- `kondor serve` reloads a page after a content, layout and static file change on all three operating systems.
