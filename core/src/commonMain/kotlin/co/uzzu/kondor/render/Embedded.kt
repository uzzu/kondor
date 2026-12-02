@file:Suppress("StringShouldBeRawString", "MaxLineLength", "UnnecessaryParentheses")

package co.uzzu.kondor.render

/**
 * Built-in templates still in the Go syntax, copied without changes from the embedded templates of Hugo v0.139.3
 * (https://github.com/gohugoio/hugo, Apache License 2.0) so that the output is identical.
 * The others are in the Kotlin-style syntax under core/src/templates ([BuiltinTemplates]).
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
    )
}
