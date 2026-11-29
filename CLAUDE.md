# kondor

## Kotlin style

- Do not define operator overloads (`operator fun`). If one seems worth it, propose it to the owner before writing it.
- Do not use `+` or `-` on collections or maps (`list + other`, `map + other`, `set - other`). Build a mutable collection and fill it with `add`, `addAll`, `put`, `putAll` or `putIfAbsent` instead, or use `buildList` / `buildMap`.
- File access uses kotlinx-io (`kotlinx.io.files`). Join paths with `Path(base, "child", ...)`. The helpers in `co.uzzu.kondor.io` cover what kotlinx-io lacks; do not add a kondor-specific file system type.
