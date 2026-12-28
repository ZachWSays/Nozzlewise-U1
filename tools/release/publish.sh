#!/bin/bash
# Run by GitHub (.github/workflows/release.yml) in a clone of the branch release-files/<tag>, which holds a release's finished files in parts.
# Checks them, publishes the release and removes the branch. It builds nothing and holds no signing keys.
set -euo pipefail
[ "$(git rev-parse HEAD)" = "$GITHUB_SHA" ] || { echo "The branch has moved on."; exit 1; }
tag=${GITHUB_REF_NAME#release-files/}
[[ $tag =~ ^(v|linux-)[0-9]+(\.[0-9]+)+$ ]] || { echo "Not a version: $tag"; exit 1; }
cd .release
mkdir ../out
for d in files/*/; do cat "$d"part-* > "../out/$(basename "$d")"; done
(cd ../out && sha256sum --strict -c ../.release/SHA256SUMS)
[ "$(ls ../out | wc -l)" = "$(wc -l < SHA256SUMS)" ] || { echo "A file has no checksum."; exit 1; }
latest=true; [[ $tag == linux-* ]] && latest=false
gh release create "$tag" ../out/* --target "$(git rev-parse HEAD^)" --title "$(cat title)" --notes-file notes.md --latest=$latest
git push -q origin --delete "$GITHUB_REF_NAME"
