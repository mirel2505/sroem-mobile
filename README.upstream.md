# OpenSRO Mobile

An Android app around the official [OpenSRO](https://opensro.online) web client, with a mobile fork of the
[NIX bot](https://github.com/nixxane/opensro-bot-lean) built in and a native control panel. The game itself is the real
web client in a WebView; nothing is drawn over it.

## Features

- Native panel for the bot: start/stop, Auto hunt, farm spots, monster hunt, display and server settings.
- Monster hunt: pick any monster, see its best spawn areas (spawn count, crowding, danger, distance) and hunt it.
  Travels by reverse return scroll where possible and saves the spot for later returns.
- Self-recovery supervisor: restarts from where the character stands after a stop, escalates to a town recall and
  walk back, with limits so a failing loop cannot burn gold.
- Party play: follow a member, assist mode (attack only what the party fights), party resurrection, pickup control.
- Dungeon pathfinding and obstacle handling using the game's own movement clipper.
- Pause game drawing (black screen) to save heat and battery while the bot plays.
- Background play: foreground service, picture-in-picture, live notification, Quick Settings tile, gamepad support.
- Optional LLM commander: a local, token-protected control API (off by default) so an AI agent can read the game and
  give the bot orders. See [`tools/brain`](tools/brain/README.md).

## Layout

| Path | What it is |
|------|------------|
| `app/` | The Android app (Kotlin, Jetpack Compose, WebView). |
| `third_party/opensro-bot-lean/` | Mobile fork of the NIX bot. `MOBILE_FORK.md` lists every change against upstream. |
| `tools/brain/` | LLM commander: ACP agents (Claude Code, Codex, opencode, Gemini) or HTTP endpoints, plus an MCP server. |
| `core/` | Work in progress: a clientless protocol engine for a second character. Not wired into the app yet. |

## Build

Requires JDK 17 and the Android SDK.

```
cd third_party/opensro-bot-lean && python3 build-lean.py && node lean.test.cjs
cp bot.lean.user.js ../../app/src/main/assets/userscripts/nix.user.js
cd ../.. && ./gradlew assembleRelease
```

Release builds are signed with `keystore.properties` if present, otherwise with the debug key.

## Notes

Use of bots may be against a server's rules; check before you use it. This is an unofficial project, not affiliated
with OpenSRO.

## License

AGPL-3.0-or-later (see `LICENSE`). Bundled third-party code keeps its own license: the NIX bot is GPL-2.0-or-later and
the OpenSRO movement clipper is AGPL-3.0-or-later. See `THIRD_PARTY_NOTICES.md`.
