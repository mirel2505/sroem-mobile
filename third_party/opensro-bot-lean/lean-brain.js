// Mobile fork: the LLM commander's interface. An external "brain" (tools/brain: ACP agents or plain API endpoints) reads
// one compact state and sends named actions through the app's local control API, which calls SROLean.brain. Nothing here
// talks to a network. Every action is checked against the player's switches (Settings.profile.brain), logged to the feed,
// and limited to what the panel itself can do; trade, drop, alchemy, the Item Mall and the stall are never exposed.
// Commander actions use the bot's own automation (Monster hunt, town trips, settings). Hands actions (move, target,
// attack, skill, item, NPC talk, pick up) need the Hands switch; they pause automation for a while so the supervisor does
// not undo them, and every one goes through the bot's normal command checks. Chat needs its own switch.
// The player decides what the LLM controls: nothing is locked (owner's call, 2026-12-20). Every change is still logged
// to the feed. A path listed here would be read-only for the LLM.
const BRAIN_LOCKED = [];
const BRAIN_PATH = /^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+){0,7}$/;
const BRAIN_BAD_KEYS = new Set(['__proto__', 'prototype', 'constructor']);
const BRAIN_FEED = 40, BRAIN_HOLD_MS = 90000, BRAIN_RATE_MS = 250;
const Brain = {
  feed: [], seq: 0, holdUntil: 0, lastActAt: 0, acts: 0,
  cfg() {
    const p = Settings.profile;
    p.brain ||= {};
    const b = p.brain;
    b.enabled ??= false; b.hands ??= false; b.chat ??= false; b.goal ??= '';
    return b;
  },
  // The app panel's switches. Only booleans and the goal; returns the current values.
  configure(patch = {}) {
    const b = this.cfg();
    for (const key of ['enabled', 'hands', 'chat']) if (typeof patch?.[key] === 'boolean') b[key] = patch[key];
    if (typeof patch?.goal === 'string') b.goal = patch.goal.slice(0, 500);
    if (patch && Object.keys(patch).length) { Settings.saveProfile(); Log.info('LLM commander: ' + (b.enabled ? 'actions on' : 'actions off') + (b.hands ? ', hands on' : '') + (b.chat ? ', chat on' : '') + '.'); }
    return { enabled: b.enabled, hands: b.hands, chat: b.chat, goal: b.goal };
  },
  holding() { return now() < this.holdUntil; },
  hold(ms = BRAIN_HOLD_MS) {
    this.holdUntil = Math.max(this.holdUntil, now() + clamp(Number(ms) || BRAIN_HOLD_MS, 5000, 15 * 60000));
  },
  record(entry) {
    this.feed.push({ seq: ++this.seq, at: entry.at || Date.now(), level: entry.level || 'info', text: String(entry.text || '').slice(0, 240) });
    while (this.feed.length > BRAIN_FEED) this.feed.shift();
  },
  meters(a, b) { const d = dist2D(a, b); return Number.isFinite(d) ? Math.round(d / 10) : -1; },
  // ---- state: what a commander needs, small enough for every prompt
  state(sinceSeq = 0) {
    const inWorld = World.inWorld(), pose = inWorld ? World.pose() : null, me = inWorld ? World.me() : {}, gp = World.gp || {};
    const H = Hunt.cfg(), b = this.cfg(), status = GoldFarm.status();
    const items = inWorld ? World.items() : [];
    const count = test => items.filter(test).reduce((n, i) => n + (i.quantity ?? 1), 0);
    const nearby = [], players = [], npcs = [], loot = [];
    if (pose) {
      for (const e of World.ents.values()) {
        if (!e || e.gid === World.localGid()) continue;
        const distM = this.meters(pose, e);
        if (distM < 0 || distM > 80) continue;
        if (e.kind === 'monster' && World.isAlive(e)) nearby.push({ gid: e.gid, name: e.name || '?', level: e.level ?? 0, class: monsterClass(e), distM, hpPct: Math.round(World.hpPctOf(e) ?? 100), onMe: World.attackers.has(e.gid) });
        else if (e.kind === 'player') players.push({ name: e.name || '?', distM });
        else if (e.kind === 'npc' || e.kind === 'teleport') npcs.push({ gid: e.gid, name: e.name || '?', distM });
        else if (e.kind === 'ground-item') loot.push({ gid: e.gid, name: e.name || '?', distM });
      }
    }
    const byDist = (a, b) => a.distM - b.distM;
    const s = Stats.session, hours = s.ms / 3600000;
    const chat = (gp.chat?.lines || []).filter(l => !l.history).slice(-10).map(l => ({ channel: l.channel, whisper: l.channel === 2, from: l.outgoing ? '(me)' : l.name, text: String(l.text || '').slice(0, 160) }));
    const town = pose ? Town.detect(pose) : null;
    return {
      version: 1, at: Date.now(), inWorld,
      switches: { enabled: !!b.enabled, hands: !!b.hands, chat: !!b.chat }, goal: b.goal, holdingS: this.holding() ? Math.ceil((this.holdUntil - now()) / 1000) : 0,
      character: inWorld ? { name: World.charName, level: Number(gp.progression?.level) || 0, hpPct: Math.round(me.hpPct ?? 0), mpPct: Math.round(me.mpPct ?? 0),
        dead: World.isDead(), gold: String(gp.progression?.gold ?? ''), position: pose ? { regionId: pose.regionId, x: Math.round(pose.x), z: Math.round(pose.z), display: displayCoords(pose), town: town?.name || '' } : null } : null,
      bot: { running: botActive(), hunting: Hunt.running, state: status.stateText, townTrip: Town.trip?.phase || '', walking: !!(WalkBack.active || Travel.active),
        recovery: Retry.message || '', lastStop: Retry.reason || '', monster: Settings.profile.monsterHunt?.name || '', huntInclude: H.include || '',
        area: H.center ? { regionId: H.center.regionId, x: Math.round(H.center.x), z: Math.round(H.center.z), radius: H.radius, distM: pose ? this.meters(pose, H.center) : -1 } : null },
      stats: { minutes: Math.round(s.ms / 60000), kills: s.kills, deaths: s.deaths, xpPerHour: hours > 0.01 ? Number(s.xp * 3600000n / BigInt(Math.max(1, Math.floor(s.ms)))) : 0, goldPerHour: hours > 0.01 ? Math.round(Number(s.gold) / hours) : 0 },
      bag: inWorld ? { free: World.freeBagSlots(), hpPotions: Potion.count('hp'), mpPotions: Potion.count('mp'), returnScrolls: count(i => (i.typeFlags & 0xfffc) === 0x09ec), reverseScrolls: count(i => (i.typeFlags & 0xfffc) === 0x19ec) } : null,
      nearby: { monsters: nearby.sort(byDist).slice(0, 12), players: players.sort(byDist).slice(0, 6), npcs: npcs.sort(byDist).slice(0, 6), loot: loot.sort(byDist).slice(0, 8) },
      skills: inWorld ? (World.gp?.skills || []).slice(0, 60).map(id => ({ id, name: World.skillName(id), ready: World.cooldownLeft(id) <= 0 })) : [],
      chat,
      party: (gp.social?.members || []).filter(m => m?.name).map(m => {
        const at = Number.isInteger(m.region) && Number.isFinite(m.x) ? { regionId: m.region, x: m.x, y: m.y || 0, z: m.z } : null;
        const d = at && pose ? this.meters(pose, at) : -1;
        return { name: m.name, level: m.level ?? 0, leader: m.id === gp.social.leader, me: m.name === World.charName,
          position: at ? { regionId: at.regionId, x: Math.round(at.x), z: Math.round(at.z), dungeon: !!(at.regionId & DUNGEON) } : null,
          distM: d, near: at ? (Town.detect(at)?.name || GoldFarm.townOfPoint(at)?.name || '') : '' };
      }),
      settings: { rendering: !RenderControl.suspended, assist: H.assist || 'off', partyEngaged: PartyAssist.count(), pickup: !!H.pickup?.enabled, pickupKinds: Loot.categories.filter(k => H.pickup?.[k]), avoidKs: !!H.avoidKs, partyMonsters: !!H.classes?.party, exclude: H.exclude || '' },
      feed: this.feed.filter(f => f.seq > (Number(sinceSeq) || 0)).slice(-20),
      feedSeq: this.seq,
    };
  },
  // ---- actions
  ok(message, extra = {}) { return { ok: true, message, ...extra }; },
  no(message) { return { ok: false, message }; },
  act(name, args = {}) {
    const b = this.cfg();
    name = String(name || '');
    args = args && typeof args === 'object' ? args : {};
    if (!b.enabled) return this.no('The LLM commander is switched off in the panel (Bot → LLM commander).');
    if (now() - this.lastActAt < BRAIN_RATE_MS) return this.no('Too fast; one action at a time.');
    const def = BRAIN_ACTIONS[name];
    if (!def) return this.no('Unknown action ' + name + '. Known: ' + Object.keys(BRAIN_ACTIONS).join(', ') + '.');
    if (def.hands && !b.hands) return this.no('Hands actions are switched off in the panel; use commander actions.');
    if (def.chat && !b.chat) return this.no('Chat is switched off in the panel.');
    if (def.world !== false && !World.inWorld()) return this.no('The character is not in the game.');
    this.lastActAt = now(); this.acts++;
    let result;
    try { result = def.run.call(this, args) || this.no('No result.'); } catch (e) { result = this.no('Failed: ' + (e?.message || e)); }
    const note = 'LLM: ' + name + (def.quiet ? '' : ' → ' + result.message);
    if (name !== 'note') { Log.info(note); this.record({ text: note, level: result.ok ? 'info' : 'warn' }); }
    if (result.ok && def.hands) this.hold();
    return result;
  },
  entity(gid, kinds) {
    const e = World.ents.get(Number(gid));
    if (!e || kinds && !kinds.includes(e.kind)) return null;
    return e;
  },
  monsterId(args) {
    if (Number.isInteger(Number(args.id)) && MonsterHunt.row(args.id)) return Number(args.id);
    const q = String(args.name || '').trim().toLowerCase();
    if (!q || !MonsterHunt.ready()) return 0;
    const exact = MonsterHunt.rows.find(r => r.name.toLowerCase() === q);
    return exact?.id || MonsterHunt.monsters(q, 0, 1)[0]?.id || 0;
  },
};
const BRAIN_ACTIONS = {
  // Commander: the bot's own automation.
  start: { run() { if (botActive()) return this.no('Already running.'); Controller.resumeHunting('LLM'); RunIntent.set(true); return botActive() ? this.ok('Started.') : this.no('Could not start: ' + (Town.message || 'check the feed.')); } },
  stop: { run() { userStop(); return this.ok('Stopped everything.'); } },
  pause: { run(a) { stopAll(); this.hold((Number(a.seconds) || 90) * 1000); return this.ok('Automation paused for ' + Math.round((this.holdUntil - now()) / 1000) + ' s.'); } },
  resume: { run() { this.holdUntil = 0; if (!botActive()) Controller.resumeHunting('LLM'); return this.ok(botActive() ? 'Automation resumed.' : 'Hold released; nothing started.'); } },
  find_monsters: { quiet: true, run(a) {
    if (!MonsterHunt.ready()) { MonsterHunt.load(); return this.no(MonsterHunt.error || 'The monster list is still loading; try again shortly.'); }
    return this.ok('Monsters.', { monsters: MonsterHunt.monsters(a.query || '', Number(a.level) || 0, clamp(Number(a.limit) || 15, 1, 40)) });
  } },
  monster_areas: { quiet: true, run(a) { const id = this.monsterId(a); if (!id) return this.no('Unknown monster.'); return this.ok('Areas, best first.', { id, areas: MonsterHunt.areas(id, clamp(Number(a.limit) || 5, 1, 8)) }); } },
  hunt_monster: { run(a) { const id = this.monsterId(a); if (!id) return this.no('Unknown monster; use find_monsters.'); this.holdUntil = 0; return MonsterHunt.hunt(id, clamp(Number(a.area) || 0, 0, 7), { sellGear: a.sellGear !== false }); } },
  town_trip: { run() { this.holdUntil = 0; return GoldFarm.goToTown(); } },
  set_potions: { run(a) {
    const P = Settings.profile.potion, set = (k, v) => { if (v === undefined) return; const n = clamp(Math.round(Number(v)), 10, 95); if (Number.isFinite(n)) { P[k].on = true; P[k].pct = n; } };
    set('hp', a.hpPct); set('mp', a.mpPct); Settings.saveProfile();
    return this.ok('Potions at HP ' + P.hp.pct + '%, MP ' + P.mp.pct + '%.');
  } },
  set_hunt: { run(a) {
    const H = Hunt.cfg();
    if (a.radius !== undefined) H.radius = clamp(Math.round(Number(a.radius) * 10) || H.radius, 150, 1500);
    if (a.include !== undefined) H.include = String(a.include).slice(0, 200);
    if (a.exclude !== undefined) H.exclude = String(a.exclude).slice(0, 200);
    Settings.saveProfile();
    return this.ok('Hunt: radius ' + Math.round(H.radius / 10) + ' m, only "' + (H.include || 'any') + '", skip "' + (H.exclude || 'none') + '".');
  } },
  // Loot pickup: everything on/off, and/or per category (gold, potions, equipment, elixirs, powders, magicStones,
  // attrStones, alchemy, others). "valuable" is gold and real items, no trash (small potions, quest junk, misc).
  set_pickup: { run(a) {
    const P = Hunt.cfg().pickup, kinds = Loot.categories;
    if (typeof a.enabled !== 'boolean' && !a.kinds && !a.preset) return this.no('Give enabled, kinds {category: bool} or preset "valuable".');
    if (typeof a.enabled === 'boolean') P.enabled = a.enabled; // the pet collector obeys the same switch (Loot.tick)
    const set = a.preset === 'valuable' ? { gold: true, equipment: true, elixirs: true, powders: true, magicStones: true, attrStones: true, alchemy: true, potions: false, others: false } : a.kinds || {};
    for (const [k, v] of Object.entries(set)) if (kinds.includes(k) && typeof v === 'boolean') P[k] = v;
    if (a.preset === 'valuable') { P.enabled = true; P.soxOnly = false; }
    if (!P.enabled) Loot.suspend();
    Settings.saveProfile();
    const on = kinds.filter(k => P[k]);
    return this.ok(P.enabled ? 'Picking up: ' + (on.join(', ') || 'nothing') + '.' : 'Auto-collect off (character and pet).');
  } },
  // Hunting with a party: help with what members are fighting (no kill-steal avoidance against them), allow party
  // monsters, and hunt around where the character stands with the party.
  party_mode: { run(a) {
    const H = Hunt.cfg(), on = a.on !== false, pose = World.pose();
    const members = (World.gp?.social?.members || []).filter(m => m?.name && m.name !== World.charName).map(m => m.name);
    if (on && !members.length) return this.no('Not in a party with anyone.');
    H.avoidKs = !on;
    H.classes = { ...H.classes, party: on || !!H.classes?.party };
    if (on && pose && a.here !== false) { H.center = { regionId: pose.regionId, x: pose.x, y: pose.y, z: pose.z }; if (a.radius) H.radius = clamp(Math.round(Number(a.radius) * 10), 150, 1500); }
    Settings.saveProfile();
    return this.ok(on ? 'Party mode: helping ' + members.join(', ') + ', hunting here (' + Math.round(H.radius / 10) + ' m).' : 'Party mode off.');
  } },
  // Every bot setting at runtime: read by path ('' lists the groups), change one by path with the type it has.
  get_settings: { world: false, quiet: true, run(a) {
    const path = String(a.path || '').trim();
    if (path && (!BRAIN_PATH.test(path) || path.split('.').some(k => BRAIN_BAD_KEYS.has(k)))) return this.no('Bad path.');
    const value = path ? path.split('.').reduce((o, k) => (o && typeof o === 'object' ? o[k] : undefined), Settings.profile) : Settings.profile;
    if (value === undefined) return this.no('No setting ' + path + '.');
    if (!path) return this.ok('Setting groups (read one with path).', { groups: Object.fromEntries(Object.entries(Settings.profile).map(([k, v]) => [k, v && typeof v === 'object' && !Array.isArray(v) ? Object.keys(v) : v])), locked: BRAIN_LOCKED });
    let text = JSON.stringify(value);
    const truncated = text.length > 12000;
    if (truncated) text = text.slice(0, 12000);
    return this.ok(path + (truncated ? ' (truncated; read a deeper path)' : ''), { path, value: truncated ? text : value, locked: BRAIN_LOCKED.some(l => path === l || path.startsWith(l + '.')) });
  } },
  set_setting: { run(a) {
    const path = String(a.path || '').trim(), parts = path.split('.');
    if (!BRAIN_PATH.test(path) || parts.some(k => BRAIN_BAD_KEYS.has(k))) return this.no('Bad path.');
    if (BRAIN_LOCKED.some(l => path === l || path.startsWith(l + '.') || l.startsWith(path + '.'))) return this.no(path + ' is read-only for the LLM.');
    const at = (root, keys) => keys.reduce((o, k) => (o && typeof o === 'object' ? o[k] : undefined), root);
    const parent = at(Settings.profile, parts.slice(0, -1)), key = parts.at(-1);
    if (!parent || typeof parent !== 'object' || Array.isArray(parent)) return this.no('No setting group ' + parts.slice(0, -1).join('.') + '.');
    const current = parent[key], fallback = at(DEFAULT_PROFILE, parts), ref = current !== undefined && current !== null ? current : fallback;
    const defaultParent = at(DEFAULT_PROFILE, parts.slice(0, -1));
    const isMap = defaultParent && typeof defaultParent === 'object' && !Array.isArray(defaultParent) && !Object.keys(defaultParent).length;
    if (ref === undefined && current === undefined && !isMap) return this.no('Unknown setting ' + path + '; read get_settings first.');
    const v = a.value, kind = x => (x === null ? 'null' : Array.isArray(x) ? 'array' : typeof x);
    if (ref !== undefined && ref !== null && kind(v) !== kind(ref)) return this.no(path + ' takes ' + kind(ref) + ', not ' + kind(v) + '.');
    if (typeof v === 'number' && !Number.isFinite(v)) return this.no('Not a number.');
    if (v !== null && typeof v === 'object' && JSON.stringify(v).length > 20000) return this.no('Value too large.');
    const before = JSON.stringify(current);
    parent[key] = v !== null && typeof v === 'object' ? JSON.parse(JSON.stringify(v)) : v;
    Settings.saveProfile();
    try { UI.draw?.(); } catch {}
    return this.ok(path + ': ' + String(before).slice(0, 60) + ' → ' + JSON.stringify(v).slice(0, 60) + '.');
  } },
  // Stop / resume drawing the game (black screen; the world keeps running at the client's background cadence).
  set_render: { world: false, run(a) {
    if (typeof a.on !== 'boolean') return this.no('Give on: true (draw) or false (black screen, saves battery and heat).');
    const ok = RenderControl.set(a.on);
    return ok ? this.ok(a.on ? 'Drawing the game again.' : 'Game drawing paused (black screen); the bot keeps playing.') : this.no('The game refused to change drawing now.');
  } },
  set_goal: { world: false, run(a) { this.cfg().goal = String(a.goal || '').slice(0, 500); Settings.saveProfile(); return this.ok('Goal set.'); } },
  note: { world: false, run(a) { const text = String(a.text || '').trim().slice(0, 200); if (!text) return this.no('Empty note.'); Log.info('LLM: ' + text); this.record({ text: 'LLM: ' + text }); UI.toast('LLM: ' + text, 'info', 5000); return this.ok('Noted.'); } },
  // Read any part of the live game state (World.gp; "session." for World.session) by dotted path.
  get_game: { world: false, quiet: true, run(a) {
    const path = String(a.path || '').trim(), parts = path ? path.split('.') : [];
    if (path && (!BRAIN_PATH.test(path) || parts.some(k => BRAIN_BAD_KEYS.has(k)))) return this.no('Bad path.');
    const root = parts[0] === 'session' ? (parts.shift(), World.session) : World.gp;
    const value = parts.reduce((o, k) => (o && typeof o === 'object' ? o[k] : undefined), root);
    if (value === undefined) return this.no('Nothing at ' + (path || 'gp') + '.');
    if (!path) return this.ok('Game state keys (read one with path).', { keys: Object.keys(World.gp || {}) });
    let text;
    try { text = JSON.stringify(value, (k, v) => (typeof v === 'bigint' ? String(v) : v)); } catch { return this.no('Not readable.'); }
    return text.length > 12000 ? this.ok(path + ' (truncated; read a deeper path)', { value: text.slice(0, 12000) }) : this.ok(path, { value: JSON.parse(text) });
  } },
  // Walk (ferries and teleports included) to any point; optionally hunt there.
  travel_to: { run(a) {
    const pose = World.pose(), dest = { regionId: Number(a.regionId) || pose?.regionId, x: Number(a.x), y: pose?.y || 0, z: Number(a.z) };
    if (!pose || !Number.isFinite(dest.x) || !Number.isFinite(dest.z)) return this.no('Give regionId, x and z (region-local, as in get_state positions).');
    if (!Number.isFinite(dist2D(pose, dest))) return this.no('That point is in another world or dungeon.');
    stopAll(); this.holdUntil = 0;
    const hunt = a.hunt !== false;
    const started = WalkBack.startTo(dest, { label: 'the destination', stop: 60, onDone: () => {
      if (!hunt) return;
      const here = World.pose(); if (here) Hunt.cfg().center = { regionId: here.regionId, x: here.x, y: here.y, z: here.z };
      Settings.saveProfile(); Hunt.start();
    }, onFail: reason => Log.warn('LLM travel failed: ' + reason) });
    return started ? this.ok('Travelling ' + Math.round(dist2D(pose, dest) / 10) + ' m' + (hunt ? ', then hunting there.' : '.')) : this.no('The walk did not start.');
  } },
  // Go to a party member (the leader when no name) and keep hunting next to them (the trace module follows from there).
  follow_member: { run(a) {
    const social = World.gp?.social, pose = World.pose();
    const members = (social?.members || []).filter(m => m?.name && m.name !== World.charName);
    if (!members.length) return this.no('Not in a party.');
    const want = String(a.name || '').trim().toLowerCase();
    const m = want ? members.find(x => x.name.toLowerCase() === want) : members.find(x => x.id === social.leader) || members[0];
    if (!m) return this.no('No party member ' + a.name + '.');
    const T = Settings.profile.trace;
    T.enabled = true; T.name = m.name; T.fight = true; if (a.distanceM) T.distance = clamp(Math.round(Number(a.distanceM)), 3, 60); // trace.distance is metres (lean-trace.js)
    Settings.saveProfile();
    const at = Number.isInteger(m.region) && Number.isFinite(m.x) ? { regionId: m.region, x: m.x, y: m.y || 0, z: m.z } : null;
    if (!at || !pose) return this.ok('Following ' + m.name + ' when their position is known.');
    const d = dist2D(pose, at);
    if (!Number.isFinite(d)) return this.ok('Following ' + m.name + ', but they are in another world or dungeon; go there first.');
    stopAll(); this.holdUntil = 0;
    if (d <= TRACE_LIMIT.farUnits) { Controller.resumeHunting('Following ' + m.name); RunIntent.set(true); return this.ok('Following ' + m.name + ' (' + Math.round(d / 10) + ' m away).'); }
    const started = WalkBack.startTo(at, { label: m.name, stop: 150, onDone: () => { Hunt.cfg().center = { ...World.pose() }; Settings.saveProfile(); Hunt.start(); RunIntent.set(true); } });
    return started ? this.ok('Travelling ' + Math.round(d / 10) + ' m to ' + m.name + ', then following them.') : this.no('The walk to ' + m.name + ' did not start.');
  } },
  // Any game command (the client's gameplay command shapes), for what no tool covers.
  game_command: { hands: true, run(a) {
    const c = a.command;
    if (!c || typeof c !== 'object' || typeof c.kind !== 'string' || !/^[a-z-]{2,40}$/.test(c.kind)) return this.no('Give command: { kind: "...", ...fields } (the game client\'s gameplay command).');
    return Cmd.raw(JSON.parse(JSON.stringify(c)), 'LLM: ' + c.kind) ? this.ok('Sent ' + c.kind + '.') : this.no('The game refused to take the command now.');
  } },
  // Hands: single game commands, through the bot's own checks.
  move_to: { hands: true, run(a) {
    const pose = World.pose(); if (!pose) return this.no('No position yet.');
    let dest;
    if (a.dxM !== undefined || a.dzM !== undefined) dest = { regionId: pose.regionId, x: pose.x + (Number(a.dxM) || 0) * 10, y: pose.y, z: pose.z + (Number(a.dzM) || 0) * 10 };
    else dest = { regionId: Number(a.regionId) || pose.regionId, x: Number(a.x), y: pose.y, z: Number(a.z) };
    if (!Number.isFinite(dest.x) || !Number.isFinite(dest.z)) return this.no('Give x/z (region-local units) or dxM/dzM (metres).');
    const d = dist2D(pose, dest); if (!Number.isFinite(d) || d > 1000) return this.no('One move goes at most 100 m; use hunt_monster or several moves.');
    // Stopping the bot sends a halt move; this move replaces it, so the move spacing restarts here.
    if (botActive()) { stopAll(); delete Cmd.last.move; }
    return Cmd.move(dest) ? this.ok('Moving ' + Math.round(d / 10) + ' m.') : this.no('The move was refused (outside the region, or too soon).');
  } },
  target: { hands: true, run(a) { const e = this.entity(a.gid); if (!e) return this.no('Nothing with that gid nearby.'); stopAll(); return Cmd.select(e.gid) ? this.ok('Selected ' + (e.name || e.gid) + '.') : this.no('Could not select.'); } },
  attack: { hands: true, run(a) { const e = this.entity(a.gid, ['monster']); if (!e) return this.no('No monster with that gid nearby.'); stopAll(); return Cmd.attack(e.gid) ? this.ok('Attacking ' + (e.name || e.gid) + '.') : this.no('Could not attack (dead, too soon or out of reach).'); } },
  cast: { hands: true, run(a) {
    const id = Number(a.skillId); if (!World.learned(id)) return this.no('That skill is not learned.');
    stopAll();
    return Cmd.skill(id, a.gid ? Number(a.gid) : undefined) ? this.ok('Cast ' + World.skillName(id) + '.') : this.no('Could not cast (cooldown, target or MP).');
  } },
  use_item: { hands: true, run(a) {
    const item = World.items().find(i => i.slot === Number(a.slot)); if (!item) return this.no('No item in that slot.');
    const t = item.typeFlags & 0xfffc; if (t === 0x19ec || t === 0x09ec) return this.no('Use town_trip or hunt_monster for travel scrolls.');
    return Cmd.itemUse(item.slot) ? this.ok('Used ' + (item.name || item.refObjId) + '.') : this.no('Could not use that item now.');
  } },
  pick_up: { hands: true, run(a) { const e = this.entity(a.gid, ['ground-item']); if (!e) return this.no('No item on the ground with that gid.'); return Cmd.pickup(e.gid) ? this.ok('Picking up ' + (e.name || e.gid) + '.') : this.no('Could not pick it up.'); } },
  talk_npc: { hands: true, run(a) {
    const e = this.entity(a.gid, ['npc', 'teleport']); if (!e) return this.no('No NPC with that gid nearby.');
    if (this.meters(World.pose(), e) > 8) return this.no('Walk within 8 m of the NPC first.');
    stopAll();
    if (World.gp?.target !== e.gid) return Cmd.select(e.gid) ? this.ok('Selected ' + (e.name || 'NPC') + '; call talk_npc again to open the menu.') : this.no('Could not select the NPC.');
    return Cmd.raw({ kind: 'npc-talk' }, 'LLM: talk to ' + (e.name || 'NPC')) ? this.ok('Talking to ' + (e.name || 'NPC') + '.') : this.no('Could not talk now.');
  } },
  // Chat: off unless the player allows it.
  say: { chat: true, run(a) {
    const text = String(a.text || '').replace(/[\r\n]+/g, ' ').trim().slice(0, 100); if (!text) return this.no('Empty message.');
    const to = String(a.to || '').trim().slice(0, 32);
    const sent = Cmd.raw(to ? { kind: 'chat', channel: 2, target: to, text } : { kind: 'chat', channel: 1, text }, 'LLM: chat');
    return sent ? this.ok((to ? 'Whispered ' + to : 'Said') + ': ' + text) : this.no('Could not send.');
  } },
};
bus.on('log', entry => { if (entry && entry.level !== 'cmd' && !String(entry.text || '').startsWith('LLM: ')) Brain.record(entry); });
// While the brain holds the character, the supervisor and auto-start do not take it back.
{
  const tick = Supervisor.tick;
  Supervisor.tick = function () { if (Brain.holding() && !Retry.busy()) return; return tick.apply(this, arguments); };
}
