# SroEM Mobile 0.1.0 — main

Import e8d3256d5b1eca69e297cd324755862dcaf3418f preserves both histories, including upstream v2.10.7 (217a2c55ab30b401aee12bce1e54f421b28fa61f). Original README in README.upstream.md. LICENSE, THIRD_PARTY_NOTICES.md, NIX, game, panel and touch controls unchanged.

[Code 16accf7](https://github.com/mirel2505/sroem-mobile/commit/16accf7365f58631db83e0517585c7724bb09b44) · [Build APK](https://github.com/mirel2505/sroem-mobile/actions/runs/51555196422)

Passed :app:testDebugUnitTest, :app:assembleRelease and aapt checks for com.sroem.mobile, SroEM Mobile, 0.1.0 (1). Signing stopped because SROEM_SIGNING was absent. No release produced in that run.

## One-time setup

From the checkout on a trusted machine with an authenticated GitHub CLI (repository Secrets write and Actions dispatch), Bash, JDK 17, OpenSSL and Python 3, run `bash tools/setup-signing.sh`. This creates or reuses the project key in ~/.sroem-signing, sets SROEM_SIGNING, and dispatches Build APK. Keep a protected offline backup of that directory. Never commit or share its contents. The setup script was tested with a disposable key and mocked GitHub calls. If the secret exists, use Build APK → Run workflow on main. Never replace the key for an update.

After signing, the workflow verifies the APK, uploads SroEM-Mobile-v0.1.0.apk, publishes the release and posts the links in #1. Confirm those steps in Actions.

## Device checks pending

On Xiaomi 14T Pro install alongside OpenSRO, verify the adaptive icon, first launch at http://sroem.ddns.net:5180, login and playable rendering, editable persistent Custom Server and browser launch via sroem://play. Check whether HTTP redirects to a secure context if WebGPU is unavailable. Test an update signed with the same key.
