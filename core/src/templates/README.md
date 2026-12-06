# Built-in templates

The built-in templates in the Kotlin-style syntax. The build compiles them into kondor as strings
(`co.uzzu.kondor.render.BuiltinTemplates`), under the names used here, such as `_internal/alias.html`, `_markup/render-link.html` and `partials/_funcs/get-page-images.html`.

They are rewritten from the embedded templates of Hugo v0.171.1 (https://github.com/gohugoio/hugo,
Apache License 2.0), and must print exactly what those print: `compat/build-expected.sh` builds the
reference with its own templates and compares. Where the white space rules of the syntax remove a
line break or indentation that the output needs, the template prints it with `${"\n"}` or `${"  "}`.
Inside `<script>`, a printed value is a JavaScript string, so a line is kept instead by ending it with
`${ /* keeps the line */ }`, which prints nothing but stops the statement before it from standing alone.
See docs/design/builtin-templates.md.
