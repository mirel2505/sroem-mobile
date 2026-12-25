# SroEM Mobile 1.3.0 — main

Published [v1.3.0](https://github.com/mirel2505/sroem-mobile/releases/tag/v1.3.0) at 52dc3f07c41f90dfb9a1e56b2b98e4415e57eb86 on 2026-12-25. [Build](https://github.com/mirel2505/sroem-mobile/actions/runs/51783784968) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8065944470) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Startup checks the installed version before composing GameDataGate. Only a confirmed current release unlocks the game. Unverified checks can be retried. Dismissing an upgrade does not start synchronization. System actions guard against overlapping transfers.

Passed app JVM tests including four new version and startup checks, release build and signing. com.sroem.mobile 1.3.0 (9), same signing certificate. HTTP 200 from both APK URLs, identical SHA-256 `ca485971c4709fe38596efaa34a520adbcf4cd043416f59ef441c000be4b2822`.

Pending on Xiaomi: test unavailable network, retry, postponed installation and a newer release with missing game data. backup/v1.0.0 untouched.

# SroEM Mobile 1.2.0 — main

Published [v1.2.0](https://github.com/mirel2505/sroem-mobile/releases/tag/v1.2.0) at f5aa29874b5ac6c65bd175748432e0cce964e707 on 2026-12-25. [Build](https://github.com/mirel2505/sroem-mobile/actions/runs/51764337791) · [Defect and test report](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8062568896) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Fixed duplicate Range positioning in local WebView responses. Added versioned terms, direct/download selection in onboarding and System, metered consent and early play after the first three tiers. Verified packs become visible during transfer.

Seven local JVM tests passed. Reproduced old bounds failure and verified corrected seeks against three actual textures. App tests, release assembly and signing passed. com.sroem.mobile 1.2.0 (8), same signing certificate. Both download URLs returned HTTP 200 and SHA-256 `b7a81a6af8e3acb6ac580679a01cb60c567ccdd99b4b015fb89da9299b6974d7`.

Next: test onboarding, network handover, background progress during gameplay, Hotan and European loading on Xiaomi. Device testing pending. backup/v1.0.0 untouched.

# SroEM Mobile 1.1.0 — main

Published [v1.1.0](https://github.com/mirel2505/sroem-mobile/releases/tag/v1.1.0) at 5c19512cb568d6c4dba7efba037870b76e040d9e on 2026-12-25. [Build](https://github.com/mirel2505/sroem-mobile/actions/runs/51757457110) · [Implementation and test report](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8061453223) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Added private compressed SROPACK2 storage, v3 manifest synchronization, decoded content checks, range resume and differential reuse, mobile consent, progress and WebView interception. Standard index only. HD endpoint returned 404. Unindexed requests use the network.

Passed 4 targeted JVM tests, full live index parsing, two real pack checks (36 entries), app JVM tests and release build. Package com.sroem.mobile 1.1.0 (7), same v2/v3 signing certificate. Both downloads returned HTTP 200 with identical SHA-256 `a80c986679a7dd8d3f1c731b92896c119c29a4048aa3c348137a56570038c2d1`.

Next: on Xiaomi verify initial full transfer, metered consent, restart and cellular handover, actual WebView traffic, login, gameplay and changed translations. Full device checks are pending. backup/v1.0.0 untouched.

# SroEM Mobile 1.0.0 — main

First official [release v1.0.0](https://github.com/mirel2505/sroem-mobile/releases/tag/v1.0.0) at 7a83eca959bae21bff682a73d9ce5f482ac3daca. [Build and tests](https://github.com/mirel2505/sroem-mobile/actions/runs/51674347531) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8047665355) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Default Custom Server is https://play.sroem.ro. A separate one-time preference migrates the former site root and three legacy DDNS addresses (including optional trailing slashes) even after v0.1.4 migration. Other addresses, subsequent edits and sroem://play are preserved.

Unit tests for defaults and migration, release assembly and package checks passed for com.sroem.mobile 1.0.0 (6). APK v2/v3 signatures verified with the same certificate as 0.1.4. Both download URLs returned HTTP 200 and identical bytes. SHA-256 `4671962e51cb9cc641b47d7a2d2bac9301cd68d433365ffa6d8b34cec6625ca5`.

Pending on Xiaomi: update from 0.1.4, verify server migration and gameplay, then confirm manual changes persist after restart.

# SroEM Mobile 0.1.4 — main

Published [v0.1.4](https://github.com/mirel2505/sroem-mobile/releases/tag/v0.1.4) at ff523f11b74602ca9d829e5acfcbabb8e95d8d1e on 2026-12-24. [Build and tests](https://github.com/mirel2505/sroem-mobile/actions/runs/51672359883) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8047312814) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Default Custom Server is https://sroem.ro. A separate one-time preference migrates the three legacy DDNS addresses (including optional trailing slashes) even after v0.1.3 migration. Other addresses, subsequent edits and sroem://play are preserved.

Unit tests for defaults and migration, release assembly and package checks passed for com.sroem.mobile 0.1.4 (5). APK v2/v3 signatures verified with the same certificate as 0.1.3. Both download URLs returned HTTP 200 and identical bytes. SHA-256 `e4a3c13cce9e19799ba88228a9c3397f153f66b1ae54e4a693a7af62c70ec63f`.

Pending on Xiaomi: update from 0.1.3, verify server migration and gameplay, then confirm manual changes persist after restart.

# SroEM Mobile 0.1.3 — main

Published [v0.1.3](https://github.com/mirel2505/sroem-mobile/releases/tag/v0.1.3) at db44330d34eb40630a0c17cb9d99ce58338deec5 on 2026-12-24. [Build and tests](https://github.com/mirel2505/sroem-mobile/actions/runs/51571847565) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8030880252) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Default Custom Server is https://sroem.ddns.net. A separate one-time preference migrates HTTP port 5180 and HTTPS /play (including optional trailing slashes) even after v0.1.2 migration. Other addresses and subsequent edits are preserved.

Unit tests for defaults and migration, release assembly and package checks passed for com.sroem.mobile 0.1.3 (4). APK v2/v3 signatures verified with the same certificate as 0.1.2. Both download URLs returned HTTP 200 and identical bytes. SHA-256 `895c6c3aeea119266fdb1b94a240889b57a650fd8a0b8bacb87fb8b9fddfb557`.

Pending on Xiaomi: update from 0.1.2, verify server migration and game asset loading, then confirm manual changes persist after restart.

# SroEM Mobile 0.1.2 — main

Published [v0.1.2](https://github.com/mirel2505/sroem-mobile/releases/tag/v0.1.2) at e7f34329293cd0e56da5ee443c5bfec1aebf136f on 2026-12-24. [Build and tests](https://github.com/mirel2505/sroem-mobile/actions/runs/51568671341) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8030336147) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

Default Custom Server is https://sroem.ddns.net/play. First load migrates only the two legacy roots (with optional trailing slash). The marker and URL change are saved together. Presets and subsequent edits are preserved.

Unit tests covering the default, migration and preservation of custom URLs, release assembly and package checks passed for com.sroem.mobile 0.1.2 (3). APK v2/v3 signatures verified with the same certificate as 0.1.1. Both download URLs returned HTTP 200 and identical bytes. SHA-256 `28a42fd7768be18309a8af83e156bb38b274cbc73d1a2c3b3ede3fa0a0581024`.

Pending on Xiaomi: update from 0.1.1, verify the saved server and game rendering, then confirm manual changes persist after restart.

# SroEM Mobile 0.1.1 — main

Published [v0.1.1](https://github.com/mirel2505/sroem-mobile/releases/tag/v0.1.1) at bcbcc6eb1e44ff9c470e17a75c0795ef69c4d512 on 2026-12-24. [Build and tests](https://github.com/mirel2505/sroem-mobile/actions/runs/51566669924) · [Issue #1](https://github.com/mirel2505/sroem-mobile/issues/1#issuecomment-8030015247) · [Permanent download](https://github.com/mirel2505/sroem-mobile/releases/latest/download/SroEM-Mobile.apk)

BootScreen title and credit updated. One automatic GitHub release check per activity session and manual checks in System. The updater checks package, version and signer before requesting system installation. No changes to the game, NIX, controls or server defaults.

Unit tests including numeric version comparison, release assembly and package checks passed for com.sroem.mobile 0.1.1 (2). APK v2/v3 signatures verified with the same certificate as 0.1.0. Both SroEM-Mobile-v0.1.1.apk and the permanent download returned HTTP 200 and identical bytes. SHA-256 `137f89166e3cc0f8ab6c644e2095cb40b505d52d3907db4aed0e3b8565973e14`.

Pending on Xiaomi 14T Pro: install over 0.1.0 manually, check retained settings, loading screen and silent startup. With a newer release, test the prompt, deferral, manual check and Android installation confirmation.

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
