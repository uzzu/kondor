# Step 6: Built-in templates in the Kotlin-style syntax

Status: done · Last updated: 2026-12-02

Layouts, shortcode templates and content are now written only in the Kotlin-style syntax. Before this step, the built-in templates were the reference generator's own Go templates, copied into `Embedded.kt`: alias, opengraph, disqus, RSS, sitemap, the `gist` shortcode and the `_funcs/get-page-images` partial they share. Step 6 rewrites them in the Kotlin-style syntax, so that kondor holds no template text in the Go syntax.

Their output must stay byte-identical to the reference's. `compat/build-expected.sh` checks this: the reference runs its own built-in templates, and kondor runs the rewritten ones.

## What each template needs

Each template was written out in the Kotlin-style syntax to find what is missing. The sitemap was also built: on the reference site its output is identical to the reference's.

| Template | Missing |
| --- | --- |
| `_internal/alias.html` | Nothing |
| `_internal/shortcodes/gist.html` | Nothing in the syntax. kondor must treat `_internal/shortcodes/` as shortcode templates, so that `args` is known there |
| `_internal/_default/sitemap.xml` | Nothing. Exact white space needs `${"\n"}` and `${"  "}` in places (section 5) |
| `_internal/disqus.html` | Nothing |
| `_internal/_default/rss.xml` | Local values (1), type checks (3), `xmlEscape` (4) |
| `partials/_funcs/get-page-images.html` | Local values (1), a returned value (2), `parseUrl` (4) |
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

## 4. Functions the reference keeps in a namespace

Some template functions are only reached through a namespace in the reference: `urls.Parse`, `transform.XMLEscape`. A layout can call every other function by name.

Decision: top-level functions, named in camelCase with acronyms written as words: `parseUrl(img).scheme`, `xmlEscape(post.summary)`. Others are added as top-level functions when a template needs them.

Considered: namespaces as names, such as `urls.parse(...)`. Rejected, to keep one flat set of function names.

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

Inside `<script>`, a printed string becomes a JavaScript string literal, so `${"    "}` prints `"    "`. There, a line is kept by ending it with a comment, which prints nothing but stops the statement before it from standing alone (as in disqus):

```html
    ${ page.params["disqus_title"]?.takeIf { it != "" }?.let {this.page.title = '${it}';} }${ /* keeps the line */ }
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
2. `val`, `is` and `xmlEscape`, then rss.
3. `return` and `parseUrl`, then get-page-images and opengraph.

Each step ends with the comparison on the reference site at 0 differing files. The reference site does not exercise every built-in template, so `compat/sites/builtins` is a test site kept in the repository, which both comparison scripts build. Step 1 adds aliases, gists with a file name, disqus with quoted parameters, and `lastmod`; later steps add page images, tags, series, audio, videos, `social` params and a non-default locale for opengraph, and an author map for RSS.

Step 2 is done: rss is in the Kotlin-style syntax. `compat/sites/builtins` gained an author map, a copyright, tags with `&` in them and an RSS item summary with markup; `compat/sites/author-name` has `author` as a plain name, an RSS limit and a non-default language code. Two kondor bugs turned up and are fixed: a term such as `fish & chips` is written to `tags/fish--chips/` as in the reference (`urlize` still gives `fish-chips`), and a collection member that returns null, such as `find`, no longer reads as an unknown member. A `baseUrl` with a path (`https://example.org/blog/`) gave page `relPermalink`s without that path; a later change fixed it, and `compat/sites/author-name` now uses such a `baseUrl`.

Where the reference calls `.OutputFormats.Get "RSS"`, the template writes `page.outputFormats.find { it.name == "rss" }`, since `get` on a list is Kotlin's index access.

Step 3 is done: get-page-images and opengraph are in the Kotlin-style syntax, `Embedded.kt` is gone, and `TemplateStore` no longer reads template text in the Go syntax. `compat/sites/builtins` gained a page with images (internal and external, more than 6), audio, videos, a locale, a description, 8 tags, a series, `social.facebook_app_id`, and pages with no date and with an empty title; `compat/sites/author-name` covers site `images` as the fallback, `params.title` and `social.facebook_admin`. They showed that `plainify` gives HTML in the reference (so `&` in an attribute stays `&`), now matched, and that a zero date counts as missing for `with`, which the template writes as `if (!date.isZero)`.

The maps that `_funcs/get-page-images` returns have camelCase keys (`permalink`, `relPermalink`, `image`), so a Kotlin-style layout reads them as `img.permalink`.

`compat-export` writes `val`, and `return` as the last statement of a partial (the only `return` Hugo v0.139 takes). It keeps failing on `is`, `parseUrl` and `xmlEscape` in a site's own layouts until a site needs them. The built-in templates are never exported, since the reference uses its own.

## Following Hugo v0.171.1

The templates follow the reference's v0.171.1 embedded templates (2026-12-06). What changed in the output:

- The templates were reformatted: tabs instead of spaces, and the RSS feed keeps the blank lines its `with` blocks leave.
- `alias.html` takes its `<link>` from `.OutputFormats.Canonical` and no longer has `<meta name="robots" content="noindex">`.
- Languages have a `locale` (`site.language.locale`), which the templates use instead of `languageCode`. The `locale` config key sets it, falling back to `languageCode`, then the language.
- The sitemap lists a translated page's links with `allTranslations`.
- `plainify` gives HTML only for HTML input, so `&` in a page title is `&amp;` in `og:title`.
- The generator meta tag goes before `</head>` instead of after `<head>`.
- Pages that tie on weight, date and link title are ordered by their normalized path.
- The built-in `gist` shortcode is removed: calling it stops the build with the reference's message. A site that wants it keeps it as its own shortcode.

`_funcs/get-page-images` now also looks for an image among the global resources (`assets/`). kondor has no global resources, so that part is left out.

### Link and image render hooks

In v0.171.1 the reference renders Markdown links and images with its embedded render hooks `_markup/render-link.html` and `_markup/render-image.html` whenever the site and its themes have none (`markup.goldmark.renderHooks.link.useEmbedded = "fallback"`). They are built-in templates here too:

- kondormark calls a hook for each link, autolink and image with the destination and title as written in the source, the rendered text and the plain text (`RenderHooks`), and leaves goldmark's renderer for the rest.
- The templates parse the destination with a port of Go's `net/url` (`parseUrl`, which now fails on what Go rejects, as `urls.Parse` does), turn `#fragment` into the page's own URL, and look the path up with `GetPage` and the page resources. The contextual escaper then writes `href` and `src` as the reference does: lowercase `%5c`, `#ZgotmplZ` for schemes other than `http`, `https` and `mailto`.
- A site's or theme's `_markup/render-link.html` (or `_default/_markup/…`) replaces the built-in one; `useEmbedded = "never"` turns the built-in one off.
- The global resources (`resources.Get`, `assets/`) are left out, as above.
- `compat/markdown/gen-cases.py` writes the kondormark cases without the hooks, and the cases that the hooks change to core's `HugoHookCases`.

### Other changes found on the reference site

- `.OutputFormats.Get` and `.Canonical` give an empty output format instead of nil when there is none, so `?.let` on them always runs.
- With `uglyUrls`, the home page, sections and taxonomies are `index.html` in their directory (`/post/index.html`), since v0.148.
- `_default/` is read as the top level of `layouts/`, so `_default/rss.xml` wins over a `rss.xml` next to it.

## What this does not do

Layouts in the Kotlin-style syntax are compiled to Go template text, which the Go template parser reads and the Go template executor runs. After step 6 no template is written in the Go syntax, but that parser and executor stay as kondor's internal engine. Replacing them would mean moving the contextual HTML escaper onto the Kotlin-style syntax tree, which is a separate step.

The sitemap's alternate-language links (`.IsTranslated`, `.Translations`) are not exercised by any test site, since kondor builds single-language sites only. They are still written, to keep the template whole.

## Decisions

- [x] Local values, `return`, `is`, and printing exact white space instead of a trim marker: accepted as proposed (2026-12-02).
- [x] `return value` as a statement in partials (2026-12-02).
- [x] Top-level functions in camelCase (`parseUrl`, `xmlEscape`) rather than namespaces (2026-12-02).

## Open questions

- [ ] Whether `val` is also allowed in content. Proposed: no, as with other expressions.
