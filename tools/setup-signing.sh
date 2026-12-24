#!/usr/bin/env bash
# Run once on a trusted machine with an authenticated GitHub CLI and a JDK.
set -euo pipefail
umask 077
repo=mirel2505/sroem-mobile
names=$(gh secret list --repo "$repo" --limit 1000 --json name --jq '.[].name')
if grep -qx SROEM_SIGNING <<< "$names"; then
  echo 'SROEM_SIGNING already exists. Refusing key rotation.' >&2
  exit 1
fi
dir="$HOME/.sroem-signing"
if [[ ! -d "$dir" ]]; then
  mkdir -m 700 "$dir"
  openssl rand -hex 32 > "$dir/password"
  keytool -genkeypair -storetype PKCS12 -keystore "$dir/release.p12" \
    -alias sroem -keyalg RSA -keysize 3072 -validity 12000 \
    -storepass:file "$dir/password" -dname "CN=SroEM Mobile" -noprompt
fi
keytool -list -alias sroem -keystore "$dir/release.p12" -storepass:file "$dir/password"
python3 - "$dir" <<'PY' | gh secret set SROEM_SIGNING --repo "$repo"
import base64, json, pathlib, sys
d = pathlib.Path(sys.argv[1])
print(json.dumps(dict(keystore=base64.b64encode((d/'release.p12').read_bytes()).decode(),
                      password=(d/'password').read_text().strip())))
PY
echo "Keep a secure offline backup of $dir for future updates."
gh workflow run build-apk.yml --repo "$repo" --ref main
