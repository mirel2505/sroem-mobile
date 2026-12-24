# SroEM Mobile 0.1.0 — main

Import e8d3256d5b1eca69e297cd324755862dcaf3418f preserves both histories, including upstream v2.10.7 (217a2c55ab30b401aee12bce1e54f421b28fa61f). Original README in README.upstream.md. LICENSE, THIRD_PARTY_NOTICES.md, NIX, game, panel and touch controls unchanged.

## Published 2026-12-24

[Release v0.1.0](https://github.com/mirel2505/sroem-mobile/releases/tag/v0.1.0) · [SroEM-Mobile-v0.1.0.apk](https://github.com/mirel2505/sroem-mobile/releases/download/v0.1.0/SroEM-Mobile-v0.1.0.apk) · [Delivery in issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8028541110)

[Build APK 51557386031](https://github.com/mirel2505/sroem-mobile/actions/runs/51557386031/job/159343867471) succeeded on main at e1411dbd7db811ba5d3ce3720ea5962274363f15 (manual dispatch, attempt 1). Unit tests, release assembly, package checks, signing, artifact upload and publication passed. SroEM Mobile, com.sroem.mobile, versionName 0.1.0, versionCode 1.

- apksigner verified v2 and v3 with one signer, CN=SroEM Mobile. Both signing blocks in the downloaded APK contain the expected certificate.
- Certificate SHA-256 `4D:B5:51:EE:99:A1:5B:95:E3:E4:B7:35:34:99:50:1D:C4:BA:17:37:BC:13:F9:F1:79:76:0D:CA:3F:1A:19:C9`
- Direct download returned HTTP 200, 5394754 bytes. ZIP integrity passed and SHA-256 matched the GitHub release asset.
- APK SHA-256 `0675f621be7ed73f1be7bf7f90ebdd02e2930d99d3e68bd53b031a88eff2e740`

Keep the existing SROEM_SIGNING secret and signing key for updates. No key change or rerun was needed.

## Device checks pending

On Xiaomi 14T Pro install alongside OpenSRO, verify the adaptive icon, first launch at http://sroem.ddns.net:5180, login and playable rendering, editable persistent Custom Server and browser launch via sroem://play. Check whether HTTP redirects to a secure context if WebGPU is unavailable. Test an update signed with the same key.
