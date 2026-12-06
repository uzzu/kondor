#!/usr/bin/env bash
# Builds each site with kondor and compares it with the expected output.
# Run compat/build-expected.sh first.
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
work="$here/work"
kondor="${KONDOR:-$here/../cli/build/bin/linuxX64/releaseExecutable/kondor.kexe}"
status=0

compare() {
  local name="$1" root="$2" site="$work/$1"
  rm -rf "$site/actual"
  "$kondor" build -s "$root" -d "$site/actual" --generator "Hugo ${HUGO_VERSION:-0.171.1}" || echo "$name: kondor build failed"
  "$kondor" compat-diff "$site/expected" "$site/actual" > "$site/diff.txt" || status=1
  echo "$name: $(head -1 "$site/diff.txt")"
}

for dir in "$here"/sites/*/; do
  compare "$(basename "$dir")" "${dir%/}"
done

if [[ -f "$here/sites.txt" ]]; then
  while read -r name _ _; do
    root="$work/$name/src"
    [[ -f "$root/src/config.toml" ]] && root="$root/src"
    compare "$name" "$root"
  done < <(grep -vE '^\s*(#|$)' "$here/sites.txt")
fi
exit $status
