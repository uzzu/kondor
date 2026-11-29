# kondor

A static site generator written in Kotlin/Native (work in progress). Inspired by [Hugo](https://gohugo.io/).

- Plan: [docs/plan.md](docs/plan.md)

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
