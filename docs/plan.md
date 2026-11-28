# kondor plan

Last updated: 2026-11-28 · uzzu

kondor is a static site generator written in Kotlin/Native, inspired by Hugo.

## Roadmap

Each step ends when its gate is passed.

```mermaid
flowchart LR
    S1["1. Foundation"]
    S2["2. Content pipeline"]
    S3["3. Template engine"]
    S4["4. Kotlin-style syntax"]
    S1 -- "CI passes on 3 OSes" --> S2
    S2 -- "Every page is written" --> S3
    S3 -- "Output matches the reference" --> S4
```

1. **Foundation**: Kotlin Multiplatform project, CI for macOS/Linux/Windows, output comparison tests.
2. **Content pipeline**: config, front matter, Markdown, permalinks, aliases, static files.
3. **Template engine**: template parser and executor, layout lookup, template functions, shortcodes.
4. **Kotlin-style syntax**: date formats, a new template syntax, a live-reload server.

## Technology

| Item | Choice | Status |
| --- | --- | --- |
| Targets | `macosArm64` `linuxX64` `mingwX64`, plus `jvm` for development | In place |
| Build | Gradle 9.2.1 (wrapper), version catalog | In place |
| File system | Okio 3.18.2 | In place |
| CLI | Clikt 5.2.1 | In place |
| YAML | kaml | Step 2 |
| TOML | ktoml or a small custom parser | Step 2 |
| Markdown | To be decided | Step 2 |

Shared code lives in `commonMain`. Tests run on the JVM during development; native builds and tests run in CI.

**Testing**: `compat/build-expected.sh` builds the sites listed in `compat/sites.txt` (kept out of the repository) to produce the expected output, and `compat/run.sh` compares kondor's output with it file by file.

## Open questions

- [ ] Confirm native builds pass in CI on macOS, Linux and Windows
- [ ] Choose a Markdown implementation
