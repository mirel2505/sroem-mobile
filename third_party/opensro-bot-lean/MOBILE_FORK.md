# Mobile fork of opensro-bot-lean (NIX bot)

Upstream: https://github.com/nixxane/opensro-bot-lean (GPL-2.0-or-later, see LICENSE).
Upstream base commit: see `UPSTREAM_REV` (currently 1f5cfea, version 1.2.308).
The app ships the built bundle as `app/src/main/assets/userscripts/nix.user.js`.

## Mobile 2.6.0

Bot → Auto hunt opens the Auto tab. Auto hunt is supervised: after any recoverable stop it starts again from where the character is (15 s, backing off to 10 min), recalls to town and walks back when walking fails, and restarts anything that makes no progress for 8 minutes. The first field start saves the current spot. Later starts use the saved spot. Stop all cancels scheduled starts. Recovery settings are per character. The feed is independent of the panel. Tap its header to fold it and drag it to move it.

Setup → Zero-setup leveling controls build selection, automatic mastery, equipment purchases and the gold reserve. Those options stay separate from Auto hunt. Review stat allocation and selling before enabling leveling. Item mall purchases use separate switches and a silk budget.

## Mobile 2.8.0

Farm → Monster: search any monster from the server's spawn atlas (the data behind the game's M window), see its best spawn areas (spawn count, share of that monster, much stronger spawns nearby, distance) and press Hunt. The bot hunts only that monster there. It reverses to the saved location when that lies in the area, or to the nearest published map point on shards that publish them, and otherwise walks. Hunting in the area saves the location to the reverse scroll (free), so town trips, deaths and recoveries reverse straight back.

## Customized vs upstream

| File | Change |
|------|--------|
| `core-combat.js` | First casts skip the retry delay. A character switch clears cast and refusal history. |
| `lean-leveling.js` | Imbues stay out of automatic buff selection. Tier upgrades preserve buff choices and replace only entries tagged by leveling. Merchant gear purchases require a price and single item. |
| `lean-mall.js` | Close completed refill goals and respect reduced targets. |
| `lean-town.js` | Keep the validated gold scroll listing and skip unaffordable top-ups. Reverses to the saved location (choice 5) when it lies in the hunting area. A reverse that lands in the field away from the expected point (the game's own last return-scroll point) is adopted after 3 s and walk-back takes over, instead of timing out. |
| `lean-setup.js` | The mobile Auto tab checks character, inventory, activity, attack and town readiness. Auto hunt saves a first field spot or returns to a saved one and enables entry resume, bounded retries and stuck recovery after a successful start. |
| `lean-supervisor.js` | Ours only: the Auto hunt supervisor. With `hunt.supervise` (set by Auto hunt) it replaces Retry's policy: recovery after 15 s backing off to 10 min, given up after 8 failed recoveries in a row (reset only by 5 min of hunting in the area with kills) or 12 in two hours; quest visits and leveling moves are not stops; re-plans from the character's position and escalates a stuck or failed walk to a recovery town trip (at most two an hour, never around a trap), then a walk back from town; an 8-minute no-progress watchdog outside the hunting area. The player's Stop, chosen safety stops and missing resources stay final. |
| `lean-monsterhunt.js` | Ours only: `MonsterHunt`. Loads `World.session.huntingGuide.url` (the shard's spawn atlas), clusters a species' outdoor anchors into scored areas, and travels by reverse scroll: choice 5 (saved location) or 7 (published map point), else WalkBack; saves the location in the area with choice 6. Exposed to the app as `goldFarm.monsters/monsterAreas/huntMonster/monsterAtlas`. |
| `lean-brain.js` | Ours only: `Brain`, the LLM commander's interface (`SROLean.brain.state/act/config`), called by the app's local control API for `tools/brain`. Per-character switches (actions, hands, chat, goal), all off by default; hands actions pause automation and hold the supervisor; no trade, drop, alchemy, mall or stall. |
| `lean-walkback.js` | A walk back to the hunting spot arrives within a quarter of the hunt radius (6-15 m), and a walk that stalls inside the hunting area hunts from there. |
| `lean-pursuit-navigation.js` | `Navigation.setClipQuery` is installed: pursuit lines are clipped by the game's movement clipper too, so a monster behind a slope or cliff is not a direct line. |
| `lean-dungeon-nav.js` | Ours only: `DungeonNav`. Installs the dungeon collision product (the outdoor grid refuses it) into its own copy of the game clipper and plans clipped routes in the floor's coordinates; `Navigation.next` (walk-back, travel, follow) and `Hunt.engage` (walk round to a blocked target, skip one no way reaches) use it on a dungeon floor. |
| `lean-assist.js` | Ours only: `PartyAssist`. Watches casts for monsters a party member hits or that hit a party member (engaged for 8 s); `hunt.assist` 'prefer' targets those first, 'only' attacks nothing else (still fights back). |
| `lean-goldfarm.js` | Ours only: the `GoldFarm` module. |
| `build-lean.py` | Adds `lean-supervisor.js`, `lean-goldfarm.js`, `lean-monsterhunt.js`, `lean-brain.js`, `lean-dungeon-nav.js` and `lean-assist.js` to the bundle (before `lean-boot.js`). |
| `lean-mobile.css` | Ours only: touch-sized sheet styles (docked right, finger-sized controls, swipeable tabs pinned while the sheet scrolls, full-screen dialogs). Inlined by `build-lean.py` as `MOBILE_CSS`. |
| `lean-ui.js` | Mobile mode when `W.__OPENSRO_MOBILE_BOT_LOADED__` (set by the app): host class `mobile` + `MOBILE_CSS`, no header dragging, compact layout forced, −/+ steppers on number fields, selected tab kept in view, new pages open at their top. Desktop rendering is unchanged (verified pixel-identical). `UI.toast` records `UI.lastToast` (`{seq, message, level}`) so the app can surface NIX messages natively while the NIX window is hidden. |
| `lean-controller.js` | Start during a buff-gear review restores the combat gear and starts hunting once it is back on (`BuffGear.startAfterRestore`), instead of refusing. |
| `lean-boot.js` | Skips `Updates.start()` when `W.__OPENSRO_MOBILE_BOT_LOADED__` is set (the app handles updates); exposes `SROLean.goldFarm` and `SROLean.mobile` (`toggle()`, `stop()`, `running()`, `lastToast()`, `gearReview()`, `gearMessage()`, `restoreGear()`, `acceptGear()`, `enterWorld(name)` (the same session command NIX's reconnect sends), `moveItem(source, destination)` (one inventory/equipment move, refused while one is pending, a buff swap or alchemy runs), `windowVisible()`, `setWindow(on)`), used by the app's native panel, notification and Quick Settings tile. |
| `lean-navdata-index.js` | `NAVDATA_BASE = '/__opensro_mobile__/navdata-lean/'`. The app serves `nav*.bin` from its assets at this path. |
| `core-hunt.js` | Refuses to start hunting in town when no hunting spot is set. |
| `lean-buff-gear.js` (buff weapons) | Required items that are only weapons (`reqi` pairs `[6, kind]`) count as the weapon a skill needs, so cleric Body/Soul Deity are cast with the cleric staff instead of being refused with the combat weapon (0x300D). No swaps for 10 s after entering the world, and an automatically chosen weapon the game refused is tried again after 2 minutes instead of never (a swap right after a reconnect banned the only staff). No swaps in the first 30 s of hunting after a world load. Secondary-weapon buffs go first: while a weapon change for a due buff is about to start, combat-weapon buffs wait for it (at most 8 s). |
| `lean-navigation.js`, `lean-pursuit-navigation.js` | A character pressed against a tree or rock corner (open terrain, outside every outline, only inside the 2-unit wall margin) is not trapped: a move leaving that spot may touch the wall at its start, but must not cross it, pass near it again or lead into the outline (`Navigation.inside`). Walk-back planning, pursuit queries (`Navigation.touching`) and trap escapes use this. Before, NIX stopped hunting with "no legal escape endpoint is reachable". |

Everything else matches upstream at `UPSTREAM_REV`. `bot.lean.user.js` and `bot.lean.meta.js` are build outputs.
`.github/` (upstream CI) is not included here.

## Rebuild

    tools/build-nix.sh

This runs `build-lean.py`, copies `bot.lean.user.js` to the app asset, and prints the `@version` and md5.
The build is byte-reproducible: at 1.2.304 the md5 is 3f8ec4234ecc8ab1c3f93beaf441d890.

## Update from upstream

    tools/update-nix-upstream.sh

This shallow-clones upstream `main` into a new `/tmp` directory and runs nothing from the clone. It
copies changed non-customized files over ours. It lists the customized files that differ from upstream
(they always differ) and files that exist only in our fork. It does not build or touch the asset.
Then:

1. Port upstream changes into the customized files by hand (`diff -u` ours against the clone). In
   `build-lean.py`, take upstream's new modules and `@version`/`VERSION` bump, and keep the
   `lean-goldfarm.js` line. A version bump needs `notes/<version>.md`, which comes from upstream.
2. Write the new upstream commit to `UPSTREAM_REV`.
3. Run `tools/build-nix.sh`, review `git diff`, and test in the app.
