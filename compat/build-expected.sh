#!/usr/bin/env bash
# Builds the test sites under compat/sites/ and each site listed in compat/sites.txt with the
# reference generator, and writes the expected output to compat/work/<name>/expected.
# The sites are written in kondor's Kotlin-style syntax, so `kondor compat-export` first writes each one in the
# reference syntax (under compat/work/<name>/go); a construct it cannot write exactly stops the script.
# Usage: compat/build-expected.sh   (Linux / macOS; on Windows use Git Bash or WSL)
set -euo pipefail

HUGO_VERSION="${HUGO_VERSION:-0.139.3}"
here="$(cd "$(dirname "$0")" && pwd)"
work="$here/work"
kondor="${KONDOR:-$here/../cli/build/bin/linuxX64/releaseExecutable/kondor.kexe}"
sites="$here/sites.txt"
mkdir -p "$work/bin"

hugo="$work/bin/hugo-$HUGO_VERSION"
if [[ ! -x "$hugo" ]]; then
  case "$(uname -s)-$(uname -m)" in
    Linux-x86_64)  asset="hugo_${HUGO_VERSION}_linux-amd64.tar.gz" ;;
    Linux-aarch64) asset="hugo_${HUGO_VERSION}_linux-arm64.tar.gz" ;;
    Darwin-*)      asset="hugo_${HUGO_VERSION}_darwin-universal.tar.gz" ;;
    *) echo "Unsupported platform: $(uname -s)-$(uname -m)" >&2; exit 1 ;;
  esac
  tmp="$(mktemp -d)"
  curl -fsSL "https://github.com/gohugoio/hugo/releases/download/v${HUGO_VERSION}/${asset}" | tar -xz -C "$tmp" hugo
  mv "$tmp/hugo" "$hugo"
  rm -rf "$tmp"
fi

expected() {
  local name="$1" root="$2" site="$work/$1"
  rm -rf "$site/go" "$site/expected"
  mkdir -p "$site"
  "$kondor" compat-export -s "$root" -d "$site/go"
  HUGO_ENV=production "$hugo" build --quiet -s "$site/go" -d "$site/expected"
  echo "$name: $(find "$site/expected" -type f | wc -l | tr -d ' ') files -> $site/expected"
}

# Test sites kept in the repository, which exercise more of the built-in templates.
for dir in "$here"/sites/*/; do
  expected "$(basename "$dir")" "${dir%/}"
done

# Sites in other repositories (compat/sites.txt is not committed; see sites.example.txt).
[[ -f "$sites" ]] || exit 0
grep -vE '^\s*(#|$)' "$sites" | while read -r name repo commit; do
  site="$work/$name"
  if [[ ! -d "$site/src/.git" ]]; then
    rm -rf "$site/src"
    git clone -q "$repo" "$site/src"
  fi
  git -C "$site/src" fetch -q --depth 1 origin "$commit"
  git -C "$site/src" checkout -q "$commit"
  git -C "$site/src" submodule update -q --init --recursive

  # Some repositories keep the site in a src/ subdirectory
  root="$site/src"
  [[ -f "$root/src/config.toml" ]] && root="$root/src"
  expected "$name" "$root"
done
