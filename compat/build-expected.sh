#!/usr/bin/env bash
# Builds each site listed in compat/sites.txt with the reference generator and writes
# the expected output to compat/work/<name>/expected.
# Usage: compat/build-expected.sh   (Linux / macOS; on Windows use Git Bash or WSL)
set -euo pipefail

HUGO_VERSION="${HUGO_VERSION:-0.139.3}"
here="$(cd "$(dirname "$0")" && pwd)"
work="$here/work"
sites="$here/sites.txt"
[[ -f "$sites" ]] || { echo "Create $sites first (see sites.example.txt)" >&2; exit 1; }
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

  rm -rf "$site/expected"
  HUGO_ENV=production "$hugo" build --quiet -s "$root" -d "$site/expected"
  echo "$name: $(find "$site/expected" -type f | wc -l | tr -d ' ') files -> $site/expected"
done
