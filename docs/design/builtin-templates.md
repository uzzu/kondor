# Step 6: Built-in templates in the Kotlin-style syntax

Status: proposed · Last updated: 2026-12-02

Layouts, shortcode templates and content are now written only in the Kotlin-style syntax. The built-in templates are still the reference generator's own Go templates, copied into `Embedded.kt`: alias, opengraph, disqus, RSS, sitemap, the `gist` shortcode and the `_funcs/get-page-images` partial they share. Step 6 rewrites them in the Kotlin-style syntax, so that kondor holds no template text in the Go syntax.

Their output must stay byte-identical to the reference's. `compat/build-expected.sh` checks this: the reference runs its own built-in templates, and kondor runs the rewritten ones.

## What each template needs

Each template was written out in the Kotlin-style syntax to find what is missing. The sitemap was also built: on the reference site its output is identical to the reference's.

| Template | Missing |
| --- | --- |
| `_internal/alias.html` | Nothing |
| `_internal/shortcodes/gist.html` | Nothing in the syntax. kondor must treat `_internal/shortcodes/` as shortcode templates, so that `args` is known there |
| `_internal/_default/sitemap.xml` | Nothing. Exact white space needs `${"\n"}` and `${"  "}` in places (section 5) |
| `_internal/disqus.html` | Nothing |
| `_internal/_default/rss.xml` | Local values (1), type checks (3), `transform.xmlEscape` (4) |
| `partials/_funcs/get-page-images.html` | Local values (1), a returned value (2), `urls.parse` (4) |
| `_internal/opengraph.html` | A partial's returned value (2), type checks (3) |

## 1. Local values

The Go templates assign variables and reassign them: `$pages := slice`, then `$pages = $pctx.RegularPages`. The Kotlin-style syntax has no way to name a value except as a lambda parameter, which nests one level per value.

Proposal: a `val` statement, scoped to the rest of the body it is in.

```html
${ val pctx = if (page.isHome) site else page }
${ val pages = if (page.isHome || page.isSection) pctx.regularPages else pctx.pages }
${ val limit = site.config.services.rss.limit }
${ val items = if (limit >= 1) pages.take(limit) else pages }
```

`val` only, no `var`: every reassignment in the built-in templates can be written as one `if` or `when` expression, as above. A `val` statement prints nothing and leaves no blank line, like other statements on their own line.

## 2. A value returned by a partial

`_funcs/get-page-images` ends with `{{ return $imgs }}`, and opengraph uses the list it returns. kondor's `partial` already passes on such a value. The Kotlin-style syntax just has no way to write it.

Proposal: a `return` statement, allowed only in partials.

```html
${ return images }
```

`partial("_funcs/get-page-images", page)` then gives the list instead of HTML. Text that the partial printed before `return` is dropped, as in the reference.

## 3. Type checks

`reflect.IsMap` decides whether `site.params.author` is a map (`{ name, email }`) or a plain name.

Proposal: `is` and `!is` with the type names that template values have: `Map`, `List`, `String`, `Number`, `Boolean`.

```html
${ val author = site.params.author }
${ val authorEmail = if (author is Map) author["email"] ?: "" else "" }
```

## 4. Functions in a namespace

Some template functions are only reached through a namespace in the reference: `urls.Parse`, `transform.XMLEscape`. A layout can call every other function by name.

Proposal: `urls` and `transform` as names, with members in camelCase: `urls.parse(img).scheme`, `transform.xmlEscape(post.summary)`. Other namespaces are added when a template needs them.

Considered: top-level names such as `xmlEscape(...)`. Rejected, because a namespace keeps the reference's documentation usable and avoids clashes.

## 5. White space

The reference's built-in templates use `{{-` and `-}}` to control white space exactly. The Kotlin-style syntax has fixed rules instead:

- a statement alone on its lines leaves nothing behind;
- a line break right after a body's `{` and right before its `}` is dropped.

Where the output needs a line break or indentation that these rules remove, the template prints it: `${"\n"}`, `${"  "}`. The sitemap shows this works:

```html
${"  "}${ for (p in context.pages.filter { it.sitemap.disable != true }) {${ if (p.permalink.isNotEmpty()) {<url>
    <loc>${p.permalink}</loc>${ if (!p.lastmod.isZero) {${"\n"}    <lastmod>…</lastmod>} }…
  </url>} }} }
```

Proposal: no new syntax for this. Only the built-in templates need exact white space, they are written once, and the comparison catches any mistake.

Considered: a trim marker such as `${- … -}`. Rejected, because it is not Kotlin and would come back as a habit in themes.

## 6. Truthiness

`with` and `or` in the Go syntax treat `""`, `0`, `false`, empty lists and maps as missing. `?.let` and `?:` only treat `null` that way. The templates write the Go meaning out:

```html
${ (site.title.ifEmpty { site.params.title ?: "" }).plainify().takeIf { it.isNotEmpty() }?.let {
  <meta property="og:site_name" content="${it}">
} }
```

No new syntax. This is longer than the Go version, but each case is explicit.

## Order of work

1. alias, gist, sitemap and disqus, which need no new syntax, together with the `_internal/shortcodes/` fix.
2. `val`, `is` and the `urls` and `transform` namespaces, then rss.
3. `return`, then get-page-images and opengraph.

Each step ends with the comparison on the reference site at 0 differing files. Because the reference site exercises only part of opengraph, a small test site is added to `compat/` with page images, tags, series, audio, videos, `social` params and a non-default locale.

`compat-export` keeps failing on `val`, `return`, `is` and namespaces in a site's own layouts until a site needs them. The built-in templates are never exported, since the reference uses its own.

## What this does not do

Layouts in the Kotlin-style syntax are compiled to Go template text, which the Go template parser reads and the Go template executor runs. After step 6 no template is written in the Go syntax, but that parser and executor stay as kondor's internal engine. Replacing them would mean moving the contextual HTML escaper onto the Kotlin-style syntax tree, which is a separate step.

The sitemap's alternate-language links (`.IsTranslated`, `.Translations`) are not exercised by any test site, since kondor builds single-language sites only. They are still written, to keep the template whole.

## Open questions

- [ ] `return value` as a statement, or a partial whose whole text is one expression.
- [ ] Namespaces (`urls.parse`) or top-level names (`parseURL`).
- [ ] Whether `val` is also allowed in content. Proposed: no, as with other expressions.
