# kondor

## Kotlin style

- Do not define operator overloads (`operator fun`). If one seems worth it, propose it to the owner before writing it.
- Do not use `+` or `-` on collections or maps (`list + other`, `map + other`, `set - other`). Build a mutable collection and fill it with `add`, `addAll`, `put`, `putAll` or `getOrPut` instead, or use `buildList` / `buildMap`.
- File access uses kotlinx-io (`kotlinx.io.files`). Join paths with `Path(base, "child", ...)`. The helpers in `co.uzzu.kondor.io` cover what kotlinx-io lacks; do not add a kondor-specific file system type.

## Commits

- The author of every commit is uzzu, with the name and email of uzzu's earlier commits (`git log -1 --author=uzzu --format='%an <%ae>'`). Do not commit as Claude.
- Credit Claude with a trailer at the end of the message: `Co-Authored-By: Claude <noreply@anthropic.com>`.
