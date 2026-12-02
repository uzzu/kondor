# kondor

A static site generator written in Kotlin/Native (work in progress). Inspired by [Hugo](https://gohugo.io/).

- Plan: [docs/plan.md](docs/plan.md)

## Install

Prebuilt binaries for macOS (Apple Silicon), Linux (x64) and Windows (x64) are on [GitHub Releases](https://github.com/uzzu/kondor/releases). With [mise](https://mise.jdx.dev/):

```sh
mise use github:uzzu/kondor@0.1.0     # or @latest
```

or in `mise.toml`:

```toml
[tools]
"github:uzzu/kondor" = "0.1.0"
```

mise picks the archive for your OS and CPU, checks it against the release checksum, and verifies the GitHub artifact attestation.

## Layout

| Module | Role |
| --- | --- |
| `core` | Reading and writing sites |
| `cli` | The `kondor` command |
| `compat` | Output comparison with the reference (`compat-export` and `compat-diff`), and scripts that generate test cases from it (Markdown, syntax highlighting) |
| `testing` | Helpers for the tests of the other modules |

## Development

```sh
./gradlew jvmTest                                  # run the shared tests quickly on the JVM
./gradlew :cli:linkReleaseExecutableMacosArm64     # macOS binary
./gradlew :cli:linkReleaseExecutableLinuxX64       # Linux binary
./gradlew :cli:linkReleaseExecutableMingwX64       # Windows binary (on Windows)
./gradlew :cli:runJvm --args="--help"              # run the CLI on the JVM
./gradlew :cli:runJvm --args="serve -s mysite"     # serve a site with live reload on http://127.0.0.1:1313
```

## Output comparison tests

Sites are written in the Kotlin-style syntax, which the reference cannot read. `kondor compat-export` writes a copy of a site with its layouts and shortcode calls in the reference's syntax; the reference builds that copy, and kondor builds the original. Only constructs with an exact equivalent are written, and anything else stops the export with its position, so that an approximation cannot make the two outputs agree by accident.

```sh
cp compat/sites.example.txt compat/sites.txt   # then list your sites (not committed)
compat/build-expected.sh                       # export each site and build it with the reference (under compat/work/)
compat/run.sh                                  # build with kondor and compare
```

Besides the sites in `compat/sites.txt`, both scripts build the test sites under `compat/sites/`, which exercise the built-in templates. Both use the Linux release binary; set `KONDOR` to use another one.

## Releasing

Releases are built by [`.github/workflows/release.yml`](.github/workflows/release.yml) on GitHub-hosted runners (ubuntu, macos and windows `-latest`). The version comes from the tag, so `kondor --version` matches it without a commit to bump it. Either way works:

- **From GitHub (recommended):** Actions → Release → Run workflow on `main`, and enter the version without the `v` (e.g. `0.1.0`). The workflow builds, then creates the tag `v0.1.0` on that commit together with the release.
- **From the command line:**

  ```sh
  git switch main && git pull
  git tag v0.1.0
  git push origin v0.1.0
  ```

A version with a suffix such as `0.2.0-rc.1` is published as a pre-release. If a build fails, nothing is published. When run from GitHub no tag is created either, so fix it and run again; a tag you pushed yourself stays, so delete it first (`git push --delete origin v0.1.0`).

Each release has these assets:

| Asset | Contents |
| --- | --- |
| `kondor-<version>-linux-x64.tar.gz` | `kondor` |
| `kondor-<version>-macos-arm64.tar.gz` | `kondor` |
| `kondor-<version>-windows-x64.zip` | `kondor.exe` |
| `checksums.txt` | SHA-256 of the archives |
