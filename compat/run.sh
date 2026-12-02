#!/usr/bin/env bash
# Builds each site with kondor and compares it with the expected output.
# Run compat/build-expected.sh first.
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
work="$here/work"
kondor="${KONDOR:-$here/../cli/build/bin/linuxX64/releaseExecutable/kondor.kexe}"
status=0

while read -r name _ _; do
  site="$work/$name"
  root="$site/src"
  [[ -f "$root/src/config.toml" ]] && root="$root/src"
  rm -rf "$site/actual"
  "$kondor" build -s "$root" -d "$site/actual" --generator "Hugo ${HUGO_VERSION:-0.139.3}" || echo "$name: kondor build failed"
  "$kondor" compat-diff "$site/expected" "$site/actual" > "$site/diff.txt" || status=1
  echo "$name: $(head -1 "$site/diff.txt")"
done < <(grep -vE '^\s*(#|$)' "$here/sites.txt")
exit $status
