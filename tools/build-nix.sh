#!/usr/bin/env bash
# Rebuild the NIX bot userscript from the fork source and install it as the app asset.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FORK="$ROOT/third_party/opensro-bot-lean"
ASSET="$ROOT/app/src/main/assets/userscripts/nix.user.js"

python3 -B "$FORK/build-lean.py"
cp "$FORK/bot.lean.user.js" "$ASSET"
# The app serves nav graphs from its own assets; keep them in sync with the fork.
mkdir -p "$ROOT/app/src/main/assets/worlddata/nav"
cp "$FORK"/navdata-lean/*.bin "$ROOT/app/src/main/assets/worlddata/nav/"

version="$(sed -n 's#^// @version[[:space:]]*##p' "$ASSET" | head -n1)"
echo "Installed: $ASSET"
echo "@version:  $version"
echo "md5:       $(md5sum "$ASSET" | cut -d' ' -f1)"
