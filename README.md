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
| `compat` | Scripts for output comparison tests |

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

```sh
cp compat/sites.example.txt compat/sites.txt   # then list your sites (not committed)
compat/build-expected.sh                       # build the expected output (under compat/work/)
compat/run.sh                                  # build with kondor and compare
```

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
