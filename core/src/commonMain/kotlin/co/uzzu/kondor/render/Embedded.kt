@file:Suppress("StringShouldBeRawString", "MaxLineLength", "UnnecessaryParentheses")

package co.uzzu.kondor.render

/**
 * Built-in templates, copied without changes from the embedded templates of Hugo v0.139.3
 * (https://github.com/gohugoio/hugo, Apache License 2.0) so that the output is identical.
 */
internal object Embedded {
    /**
     * Built-in templates that `partial` finds by their short name when the site and its themes have no partial
     * of that name, as in Hugo v0.146 and later: `partial("opengraph.html")` runs `_internal/opengraph.html`.
     * Kotlin-style layouts have no `template` call, so this is how they reach these templates.
     */
    val partials: Map<String, String> = mapOf(
        "opengraph.html" to "_internal/opengraph.html",
        "disqus.html" to "_internal/disqus.html",
    )

    val templates: Map<String, String> = mapOf(
        "_internal/alias.html" to (
            "<!DOCTYPE html>\n" +
            "<html lang=\"{{ site.Language.LanguageCode }}\">\n" +
            "  <head>\n" +
            "    <title>{{ .Permalink }}</title>\n" +
            "    <link rel=\"canonical\" href=\"{{ .Permalink }}\">\n" +
            "    <meta name=\"robots\" content=\"noindex\">\n" +
            "    <meta charset=\"utf-8\">\n" +
            "    <meta http-equiv=\"refresh\" content=\"0; url={{ .Permalink }}\">\n" +
            "  </head>\n" +
            "</html>\n"
        ),
        "_internal/opengraph.html" to (
            "<meta property=\"og:url\" content=\"{{ .Permalink }}\">\n" +
            "\n" +
            "{{- with or site.Title site.Params.title | plainify }}\n" +
            "  <meta property=\"og:site_name\" content=\"{{ . }}\">\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with or .Title site.Title site.Params.title | plainify }}\n" +
            "  <meta property=\"og:title\" content=\"{{ . }}\">\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with or .Description .Summary site.Params.description | plainify | htmlUnescape }}\n" +
            "  <meta property=\"og:description\" content=\"{{ trim . \"\\n\\r\\t \" }}\">\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with or .Params.locale site.Language.LanguageCode }}\n" +
            "  <meta property=\"og:locale\" content=\"{{ replace . `-` `_` }}\">\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- if .IsPage }}\n" +
            "  <meta property=\"og:type\" content=\"article\">\n" +
            "  {{- with .Section }}\n" +
            "    <meta property=\"article:section\" content=\"{{ . }}\">\n" +
            "  {{- end }}\n" +
            "  {{- \$ISO8601 := \"2006-01-02T15:04:05-07:00\" }}\n" +
            "  {{- with .PublishDate }}\n" +
            "    <meta property=\"article:published_time\" {{ .Format \$ISO8601 | printf \"content=%q\" | safeHTMLAttr }}>\n" +
            "  {{- end }}\n" +
            "  {{- with .Lastmod }}\n" +
            "    <meta property=\"article:modified_time\" {{ .Format \$ISO8601 | printf \"content=%q\" | safeHTMLAttr }}>\n" +
            "  {{- end }}\n" +
            "  {{- range .GetTerms \"tags\" | first 6 }}\n" +
            "    <meta property=\"article:tag\" content=\"{{ .Page.Title | plainify }}\">\n" +
            "  {{- end }}\n" +
            "{{- else }}\n" +
            "  <meta property=\"og:type\" content=\"website\">\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with partial \"_funcs/get-page-images\" . }}\n" +
            "  {{- range . | first 6 }}\n" +
            "    <meta property=\"og:image\" content=\"{{ .Permalink }}\">\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with .Params.audio }}\n" +
            "  {{- range . | first 6  }}\n" +
            "    <meta property=\"og:audio\" content=\"{{ . | absURL }}\">\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with .Params.videos }}\n" +
            "  {{- range . | first 6 }}\n" +
            "    <meta property=\"og:video\" content=\"{{ . | absURL }}\">\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- range .GetTerms \"series\" }}\n" +
            "  {{- range .Pages | first 7 }}\n" +
            "    {{- if ne \$ . }}\n" +
            "      <meta property=\"og:see_also\" content=\"{{ .Permalink }}\">\n" +
            "    {{- end }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- with site.Params.social }}\n" +
            "  {{- if reflect.IsMap . }}\n" +
            "    {{- with .facebook_app_id }}\n" +
            "      <meta property=\"fb:app_id\" content=\"{{ . }}\">\n" +
            "    {{- else }}\n" +
            "      {{- with .facebook_admin }}\n" +
            "        <meta property=\"fb:admins\" content=\"{{ . }}\">\n" +
            "      {{- end }}\n" +
            "    {{- end }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n"
        ),
        "_internal/disqus.html" to (
            "{{- \$pc := .Site.Config.Privacy.Disqus -}}\n" +
            "{{- if not \$pc.Disable -}}\n" +
            "{{ if .Site.Config.Services.Disqus.Shortname }}<div id=\"disqus_thread\"></div>\n" +
            "<script>\n" +
            "    window.disqus_config = function () {\n" +
            "    {{with .Params.disqus_identifier }}this.page.identifier = '{{ . }}';{{end}}\n" +
            "    {{with .Params.disqus_title }}this.page.title = '{{ . }}';{{end}}\n" +
            "    {{with .Params.disqus_url }}this.page.url = '{{ . | html  }}';{{end}}\n" +
            "    };\n" +
            "    (function() {\n" +
            "        if ([\"localhost\", \"127.0.0.1\"].indexOf(window.location.hostname) != -1) {\n" +
            "            document.getElementById('disqus_thread').innerHTML = 'Disqus comments not available by default when the website is previewed locally.';\n" +
            "            return;\n" +
            "        }\n" +
            "        var d = document, s = d.createElement('script'); s.async = true;\n" +
            "        s.src = '//' + {{ .Site.Config.Services.Disqus.Shortname }} + '.disqus.com/embed.js';\n" +
            "        s.setAttribute('data-timestamp', +new Date());\n" +
            "        (d.head || d.body).appendChild(s);\n" +
            "    })();\n" +
            "</script>\n" +
            "<noscript>Please enable JavaScript to view the <a href=\"https://disqus.com/?ref_noscript\">comments powered by Disqus.</a></noscript>\n" +
            "<a href=\"https://disqus.com\" class=\"dsq-brlink\">comments powered by <span class=\"logo-disqus\">Disqus</span></a>{{end}}\n" +
            "{{- end -}}\n"
        ),
        "_internal/_default/rss.xml" to (
            "{{- \$authorEmail := \"\" }}\n" +
            "{{- with site.Params.author }}\n" +
            "  {{- if reflect.IsMap . }}\n" +
            "    {{- with .email }}\n" +
            "      {{- \$authorEmail = . }}\n" +
            "    {{- end }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- \$authorName := \"\" }}\n" +
            "{{- with site.Params.author }}\n" +
            "  {{- if reflect.IsMap . }}\n" +
            "    {{- with .name }}\n" +
            "      {{- \$authorName = . }}\n" +
            "    {{- end }}\n" +
            "  {{- else }}\n" +
            "    {{- \$authorName  = . }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "\n" +
            "{{- \$pctx := . }}\n" +
            "{{- if .IsHome }}{{ \$pctx = .Site }}{{ end }}\n" +
            "{{- \$pages := slice }}\n" +
            "{{- if or \$.IsHome \$.IsSection }}\n" +
            "{{- \$pages = \$pctx.RegularPages }}\n" +
            "{{- else }}\n" +
            "{{- \$pages = \$pctx.Pages }}\n" +
            "{{- end }}\n" +
            "{{- \$limit := .Site.Config.Services.RSS.Limit }}\n" +
            "{{- if ge \$limit 1 }}\n" +
            "{{- \$pages = \$pages | first \$limit }}\n" +
            "{{- end }}\n" +
            "{{- printf \"<?xml version=\\\"1.0\\\" encoding=\\\"utf-8\\\" standalone=\\\"yes\\\"?>\" | safeHTML }}\n" +
            "<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\">\n" +
            "  <channel>\n" +
            "    <title>{{ if eq .Title .Site.Title }}{{ .Site.Title }}{{ else }}{{ with .Title }}{{ . }} on {{ end }}{{ .Site.Title }}{{ end }}</title>\n" +
            "    <link>{{ .Permalink }}</link>\n" +
            "    <description>Recent content {{ if ne .Title .Site.Title }}{{ with .Title }}in {{ . }} {{ end }}{{ end }}on {{ .Site.Title }}</description>\n" +
            "    <generator>Hugo</generator>\n" +
            "    <language>{{ site.Language.LanguageCode }}</language>{{ with \$authorEmail }}\n" +
            "    <managingEditor>{{.}}{{ with \$authorName }} ({{ . }}){{ end }}</managingEditor>{{ end }}{{ with \$authorEmail }}\n" +
            "    <webMaster>{{ . }}{{ with \$authorName }} ({{ . }}){{ end }}</webMaster>{{ end }}{{ with .Site.Copyright }}\n" +
            "    <copyright>{{ . }}</copyright>{{ end }}{{ if not .Date.IsZero }}\n" +
            "    <lastBuildDate>{{ (index \$pages.ByLastmod.Reverse 0).Lastmod.Format \"Mon, 02 Jan 2006 15:04:05 -0700\" | safeHTML }}</lastBuildDate>{{ end }}\n" +
            "    {{- with .OutputFormats.Get \"RSS\" }}\n" +
            "    {{ printf \"<atom:link href=%q rel=\\\"self\\\" type=%q />\" .Permalink .MediaType | safeHTML }}\n" +
            "    {{- end }}\n" +
            "    {{- range \$pages }}\n" +
            "    <item>\n" +
            "      <title>{{ .Title }}</title>\n" +
            "      <link>{{ .Permalink }}</link>\n" +
            "      <pubDate>{{ .PublishDate.Format \"Mon, 02 Jan 2006 15:04:05 -0700\" | safeHTML }}</pubDate>\n" +
            "      {{- with \$authorEmail }}<author>{{ . }}{{ with \$authorName }} ({{ . }}){{ end }}</author>{{ end }}\n" +
            "      <guid>{{ .Permalink }}</guid>\n" +
            "      <description>{{ .Summary | transform.XMLEscape | safeHTML }}</description>\n" +
            "    </item>\n" +
            "    {{- end }}\n" +
            "  </channel>\n" +
            "</rss>\n"
        ),
        "_internal/_default/sitemap.xml" to (
            "{{ printf \"<?xml version=\\\"1.0\\\" encoding=\\\"utf-8\\\" standalone=\\\"yes\\\"?>\" | safeHTML }}\n" +
            "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\"\n" +
            "  xmlns:xhtml=\"http://www.w3.org/1999/xhtml\">\n" +
            "  {{ range where .Pages \"Sitemap.Disable\" \"ne\" true }}\n" +
            "    {{- if .Permalink -}}\n" +
            "  <url>\n" +
            "    <loc>{{ .Permalink }}</loc>{{ if not .Lastmod.IsZero }}\n" +
            "    <lastmod>{{ safeHTML ( .Lastmod.Format \"2006-01-02T15:04:05-07:00\" ) }}</lastmod>{{ end }}{{ with .Sitemap.ChangeFreq }}\n" +
            "    <changefreq>{{ . }}</changefreq>{{ end }}{{ if ge .Sitemap.Priority 0.0 }}\n" +
            "    <priority>{{ .Sitemap.Priority }}</priority>{{ end }}{{ if .IsTranslated }}{{ range .Translations }}\n" +
            "    <xhtml:link\n" +
            "                rel=\"alternate\"\n" +
            "                hreflang=\"{{ .Language.LanguageCode }}\"\n" +
            "                href=\"{{ .Permalink }}\"\n" +
            "                />{{ end }}\n" +
            "    <xhtml:link\n" +
            "                rel=\"alternate\"\n" +
            "                hreflang=\"{{ .Language.LanguageCode }}\"\n" +
            "                href=\"{{ .Permalink }}\"\n" +
            "                />{{ end }}\n" +
            "  </url>\n" +
            "    {{- end -}}\n" +
            "  {{ end }}\n" +
            "</urlset>\n"
        ),
        "partials/_funcs/get-page-images.html" to (
            "{{- \$imgs := slice }}\n" +
            "{{- \$imgParams := .Params.images }}\n" +
            "{{- \$resources := .Resources.ByType \"image\" -}}\n" +
            "{{/* Find featured image resources if the images parameter is empty. */}}\n" +
            "{{- if not \$imgParams }}\n" +
            "  {{- \$featured := \$resources.GetMatch \"*feature*\" -}}\n" +
            "  {{- if not \$featured }}{{ \$featured = \$resources.GetMatch \"{*cover*,*thumbnail*}\" }}{{ end -}}\n" +
            "  {{- with \$featured }}\n" +
            "    {{- \$imgs = \$imgs | append (dict\n" +
            "      \"Image\" .\n" +
            "      \"RelPermalink\" .RelPermalink\n" +
            "      \"Permalink\" .Permalink) }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "{{/* Use the first one of site images as the fallback. */}}\n" +
            "{{- if and (not \$imgParams) (not \$imgs) }}\n" +
            "  {{- with site.Params.images }}\n" +
            "    {{- \$imgParams = first 1 . }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "{{/* Parse page's images parameter. */}}\n" +
            "{{- range \$imgParams }}\n" +
            "  {{- \$img := . }}\n" +
            "  {{- \$url := urls.Parse \$img }}\n" +
            "  {{- if eq \$url.Scheme \"\" }}\n" +
            "    {{/* Internal image. */}}\n" +
            "    {{- with \$resources.GetMatch \$img -}}\n" +
            "      {{/* Image resource. */}}\n" +
            "      {{- \$imgs = \$imgs | append (dict\n" +
            "        \"Image\" .\n" +
            "        \"RelPermalink\" .RelPermalink\n" +
            "        \"Permalink\" .Permalink) }}\n" +
            "    {{- else }}\n" +
            "      {{- \$imgs = \$imgs | append (dict\n" +
            "        \"RelPermalink\" (relURL \$img)\n" +
            "        \"Permalink\" (absURL \$img)\n" +
            "      ) }}\n" +
            "    {{- end }}\n" +
            "  {{- else }}\n" +
            "    {{/* External image */}}\n" +
            "    {{- \$imgs = \$imgs | append (dict\n" +
            "      \"RelPermalink\" \$img\n" +
            "      \"Permalink\" \$img\n" +
            "    ) }}\n" +
            "  {{- end }}\n" +
            "{{- end }}\n" +
            "{{- return \$imgs }}\n"
        ),
        "_internal/shortcodes/gist.html" to (
            "<script src=\"https://gist.github.com/{{ index .Params 0 }}/{{ index .Params 1 }}.js{{if len .Params | eq 3 }}?file={{ index .Params 2 }}{{end}}\"></script>\n"
        ),
    )
}
