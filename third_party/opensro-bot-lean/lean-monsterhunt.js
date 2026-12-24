// Mobile fork: hunt one chosen monster in its best spawn areas, reached by the reverse return scroll when possible.
// Every shard publishes a static spawn atlas with the world session (opensro enterworld/hunting_guide.go): per species
// its refObjId, name, level and spawn anchors, region-local. The game's own M window lists monsters from it; nothing
// here reads live creatures from it. Areas are clusters of the species' outdoor anchors, scored by how many anchors
// they hold, how few other species share them, how few much stronger monsters spawn there, and the distance.
// Travel: a reverse return scroll goes to the player's saved location (choice 5) when that lies in the chosen area,
// or to the published map point closest to it (choice 7, only on shards that publish map points); otherwise the walk
// back (navdata, ferries) takes the character there. On arrival the location is saved (choice 6, spends nothing), so
// every later return (town trips, deaths, restarts) reverses straight into the area.
const MH_CLUSTER = 700, MH_MIN_RADIUS = 300, MH_MAX_RADIUS = 900, MH_DANGER_LEVELS = 6;
const MH_TRAVEL_TIMEOUT_MS = 90000, MH_ACCEPT_MS = 12000, MH_TELEPORT_GAIN = 2000;
const REVERSE_USER = 5, REVERSE_ENROLL = 6, REVERSE_MAP = 7;
const MonsterHunt = {
  rows: null, loading: null, error: '', loadedFrom: '', trip: null, message: '', enrollAt: 0, enrollTries: 0,
  // ---- the atlas
  source() { const s = World.session?.huntingGuide; return s && typeof s.url === 'string' ? s.url : ''; },
  ready() { return !!this.rows && this.loadedFrom === this.source(); },
  load() {
    const url = this.source();
    if (!url) { this.error = 'This server does not publish monster spawns yet. Enter the game first.'; return Promise.resolve(false); }
    if (this.ready()) return Promise.resolve(true);
    if (this.loading?.url === url) return this.loading.promise;
    const promise = W.fetch(url, { credentials: 'omit', cache: 'force-cache', redirect: 'error' })
      .then(r => { if (!r.ok) throw Error('HTTP ' + r.status); return r.json(); })
      .then(data => { this.install(data, url); return true; })
      .catch(e => { this.error = 'Monster spawns could not load: ' + (e?.message || e); return false; })
      .finally(() => { if (this.loading?.url === url) this.loading = null; });
    this.loading = { url, promise };
    return promise;
  },
  install(data, url) {
    if (!data || data.format !== 'sro-hunting-guide' || !Array.isArray(data.rows)) throw Error('unknown atlas format');
    const rows = [];
    for (const r of data.rows) {
      const id = Number(r?.refObjId), level = Number(r?.level) || 0;
      if (!Number.isInteger(id) || id <= 0 || !Array.isArray(r.points)) continue;
      const points = r.points.filter(p => Number.isInteger(p?.regionId) && !(p.regionId & 0x8000) && Number.isFinite(p.x) && Number.isFinite(p.z))
        .map(p => ({ regionId: p.regionId, x: p.x, y: 0, z: p.z }));
      if (!points.length) continue;
      rows.push({ id, level, name: String(r.name || r.nameKey || 'Monster #' + id), points });
    }
    this.rows = rows; this.loadedFrom = url; this.error = '';
    Log.info('Monster hunt: spawn atlas loaded (' + rows.length + ' monsters).');
  },
  row(id) { return this.rows?.find(r => r.id === Number(id)) || null; },
  level() { return Number(World.gp?.progression?.level) || 0; },
  // Monsters by name, closest to the level asked (the character's by default).
  monsters(query = '', level = 0, limit = 60) {
    if (!this.ready()) { this.load(); return []; }
    const q = String(query || '').trim().toLowerCase(), lv = Number(level) || this.level();
    return this.rows.filter(r => !q || r.name.toLowerCase().includes(q))
      .sort((a, b) => (lv ? Math.abs(a.level - lv) - Math.abs(b.level - lv) : 0) || a.level - b.level || a.name.localeCompare(b.name))
      .slice(0, Math.max(1, Math.min(200, Number(limit) || 60)))
      .map(r => ({ id: r.id, name: r.name, level: r.level, spawns: r.points.length }));
  },
  // ---- areas
  areas(id, limit = 5) {
    const row = this.ready() && this.row(id);
    if (!row) return [];
    const left = row.points.slice(), clusters = [];
    while (left.length && clusters.length < 40) {
      let best = null, bestN = -1;
      for (const p of left) {
        const n = left.reduce((k, q) => k + (dist2D(p, q) <= MH_CLUSTER ? 1 : 0), 0);
        if (n > bestN) { best = p; bestN = n; }
      }
      const members = left.filter(q => dist2D(best, q) <= MH_CLUSTER);
      for (const m of members) left.splice(left.indexOf(m), 1);
      clusters.push({ center: best, members });
    }
    const pose = World.pose(), lv = this.level();
    const scored = clusters.map(c => {
      const radius = Math.round(clamp(Math.max(...c.members.map(m => dist2D(c.center, m))) + 150, MH_MIN_RADIUS, MH_MAX_RADIUS));
      let others = 0, danger = 0;
      for (const r of this.rows) {
        if (r.id === row.id) continue;
        for (const p of r.points) {
          if (dist2D(c.center, p) > radius) continue;
          others++;
          if (lv && r.level >= Math.max(lv, row.level) + MH_DANGER_LEVELS) danger++;
        }
      }
      const spawns = c.members.length, purity = spawns / (spawns + others);
      const distance = pose ? dist2D(pose, c.center) : Infinity;
      const km = Number.isFinite(distance) ? distance / 10000 : 3;
      const score = spawns * (0.5 + 0.5 * purity) - danger * 2 - km * 0.5;
      return { center: { ...c.center }, radius, spawns, others, danger, purity, distance, score };
    }).sort((a, b) => b.score - a.score);
    return scored.slice(0, Math.max(1, Number(limit) || 5)).map((a, index) => ({
      index, regionId: a.center.regionId, x: Math.round(a.center.x), y: 0, z: Math.round(a.center.z), radius: a.radius,
      spawns: a.spawns, otherSpawns: a.others, danger: a.danger, purityPct: Math.round(a.purity * 100),
      distM: Number.isFinite(a.distance) ? Math.round(a.distance / 10) : -1,
      town: GoldFarm.townOfPoint(a.center)?.name || '',
      teleport: this.teleportFor({ ...a.center, radius: a.radius })?.label || '',
    }));
  },
  // ---- travel
  reverseScroll() { return World.items().find(i => (i.typeFlags & 0xfffc) === 0x19ec && (i.quantity ?? 1) > 0) || null; },
  savedPoint() { const p = World.gp?.reverseUserPoint; return p && Number.isInteger(p.regionId) && Number.isFinite(p.x) ? p : null; },
  // How a reverse scroll reaches the area, or null when walking is as good.
  teleportFor(area) {
    if (!this.reverseScroll()) return null;
    const saved = this.savedPoint();
    if (saved && dist2D(saved, area) <= area.radius) return { choice: REVERSE_USER, dest: { ...saved }, label: 'Reverse to saved location' };
    const pose = World.pose(), here = pose ? dist2D(pose, area) : Infinity;
    let best = null, bestD = Infinity;
    for (const p of World.gp?.reverseMapPoints || []) {
      if (!Number.isInteger(p?.id) || p.group !== undefined && !p.floor || (p.regionId & 0x8000)) continue;
      const d = dist2D(p, area);
      if (d < bestD) { best = p; bestD = d; }
    }
    if (best && (!Number.isFinite(here) || here - bestD >= MH_TELEPORT_GAIN)) {
      return { choice: REVERSE_MAP, point: best.id, dest: { regionId: best.regionId, x: best.x, y: best.y || 0, z: best.z }, label: 'Reverse to ' + (best.name || 'map point') };
    }
    return null;
  },
  // Hunt only this monster in this area. The character is taken there, then hunts with the usual services on.
  hunt(id, index = 0, opts = {}) {
    if (!World.inWorld()) return { ok: false, message: 'Enter the game world first.' };
    if (World.isDead()) return { ok: false, message: 'Revive first.' };
    if (!World.pose()) return { ok: false, message: 'Character position not ready yet.' };
    if (!this.ready()) { this.load(); return { ok: false, message: this.error || 'Loading monster spawns; try again in a moment.' }; }
    const row = this.row(id);
    if (!row) return { ok: false, message: 'Unknown monster.' };
    // Town trips (switched on below) need a return scroll; say so now instead of starting and stopping.
    if (!Town.detect(World.pose()) && !Town.scroll(0x09ec)) return { ok: false, message: 'Carry a return scroll first: town trips need one.' };
    const area = this.areas(id, Math.max(1, Number(index) + 1))[Number(index) || 0];
    if (!area) return { ok: false, message: 'No spawn area found for ' + row.name + '.' };
    stopAll();
    const result = GoldFarm.startGoldFarm({ regionId: area.regionId, x: area.x, y: 0, z: area.z, targetLevel: 0, mobName: '', sellGear: opts.sellGear !== false, limitLevelBand: false, noTravel: true });
    if (!result.ok) return result;
    const H = Hunt.cfg();
    H.include = row.name; H.exclude = ''; H.radius = area.radius; H.chase = Math.max(H.chase || 0, area.radius + 300);
    H.classes = { ...H.classes, normal: true, champion: true, giant: true };
    // Like Auto hunt: a reconnect or a fresh login picks the hunt up again (seen live: idle after a reconnect).
    H.supervise = H.retry = H.autoStart = true;
    Settings.profile.monsterHunt = { id: row.id, name: row.name, area: { regionId: area.regionId, x: area.x, z: area.z, radius: area.radius }, enroll: opts.enroll !== false };
    Settings.saveProfile();
    RunIntent.set(true);
    return this.go();
  },
  // Take the character to the hunting area: hunt on the spot, reverse when it saves the walk, else walk.
  go() {
    const H = Hunt.cfg(), pose = World.pose();
    if (!H.center || !pose) return { ok: false, message: 'No hunting area saved.' };
    const name = Settings.profile.monsterHunt?.name || 'monsters';
    if (dist2D(pose, H.center) <= H.radius) { Hunt.start(); this.message = 'Hunting ' + name + ' here.'; return { ok: Hunt.running, message: this.message }; }
    const plan = this.teleportFor({ ...H.center, radius: H.radius });
    if (plan) {
      if (World.local()?.mountedOn) return this.walk(name, 'Dismount to use the reverse scroll; walking instead.');
      const scroll = this.reverseScroll(), tail = { kind: 'item-use', slot: scroll.slot, reverseChoice: plan.choice };
      if (plan.choice === REVERSE_MAP) tail.reverseMapPoint = plan.point;
      if (World.gp?.inventoryPending || World.isCasting() || !Cmd.raw(tail, 'Monster hunt: ' + plan.label.toLowerCase())) return this.walk(name, 'The reverse scroll could not be used now; walking instead.');
      this.trip = { phase: 'cast', at: now(), plan, transition: false, name };
      this.message = plan.label + ' for ' + name + '.';
      Log.info('Monster hunt: ' + this.message); UI.toast(this.message);
      return { ok: true, message: this.message };
    }
    return this.walk(name);
  },
  walk(name, why = '') {
    this.trip = null;
    WalkBack.start(true);
    const going = !!(WalkBack.active || Travel.active);
    this.message = (why ? why + ' ' : '') + (going ? 'Walking to the ' + name + ' area.' : 'The walk to the hunting area did not start.');
    if (going) Log.info('Monster hunt: ' + this.message);
    return { ok: going, message: this.message };
  },
  cancel() { this.trip = null; },
  tick() {
    const t = this.trip, gp = World.gp;
    if (t) {
      if (!World.inWorld() || !World.local()) return;
      if (World.isDead()) { this.trip = null; return; }
      const settled = t.transition && !gp?.inventoryPending && !gp?.returnScroll;
      if (settled) {
        this.trip = null;
        const H = Hunt.cfg(), pose = World.pose();
        if (H.center && pose && dist2D(pose, H.center) <= H.radius) { Hunt.start(); this.message = 'Arrived; hunting ' + t.name + '.'; UI.toast(this.message); }
        else this.walk(t.name, 'Reverse landed ' + (pose && H.center ? Math.round(dist2D(pose, H.center) / 10) + ' m' : '') + ' from the area.');
        return;
      }
      if (!t.transition && !gp?.returnScroll && now() - t.at > MH_ACCEPT_MS) { this.walk(t.name, 'The game did not accept the reverse scroll.'); return; }
      if (now() - t.at > MH_TRAVEL_TIMEOUT_MS) { this.walk(t.name, 'Reverse travel timed out.'); return; }
      return;
    }
    this.enrollTick();
  },
  // Once hunting inside the chosen area, save the location there (free), so later reverses come straight back.
  enrollTick() {
    const m = Settings.profile.monsterHunt, H = Hunt.cfg(), pose = World.pose(), gp = World.gp;
    if (!m?.enroll || !Hunt.running || Town.trip || !H.center || !pose || now() < this.enrollAt) return;
    if (dist2D(H.center, m.area) > 50 || dist2D(pose, H.center) > Math.min(H.radius, 400)) return;
    const saved = this.savedPoint();
    if (saved && dist2D(saved, H.center) <= H.radius) { this.enrollTries = 0; return; }
    // A game that never reports the saved location: give up for this session after three tries.
    if (this.enrollTries >= 3) return;
    const scroll = this.reverseScroll();
    if (!scroll || gp?.inventoryPending || World.isCasting() || World.local()?.mountedOn) return;
    this.enrollAt = now() + 60000; this.enrollTries++;
    if (Cmd.raw({ kind: 'item-use', slot: scroll.slot, reverseChoice: REVERSE_ENROLL }, 'Monster hunt: save this location for the reverse scroll')) Log.info('Monster hunt: saved this spot as the reverse scroll location.');
  },
};
bus.on('phase', phase => { if (MonsterHunt.trip && phase === 'entering-world') MonsterHunt.trip.transition = true; });
bus.on('character', () => { MonsterHunt.trip = null; MonsterHunt.enrollAt = 0; MonsterHunt.enrollTries = 0; });
{
  const tick = Controller.tick;
  Controller.tick = function () { const r = tick.apply(this, arguments); Controller.guard('Monster hunt', () => MonsterHunt.tick()); return r; };
}
// The app's native Monster tab calls these through SROLean.goldFarm.
GoldFarm.monsters = (query, level, limit) => MonsterHunt.monsters(query, level, limit);
GoldFarm.monsterAreas = (id, limit) => MonsterHunt.areas(id, limit);
GoldFarm.huntMonster = (id, index, opts) => MonsterHunt.hunt(id, index, opts || {});
GoldFarm.monsterAtlas = () => { if (!MonsterHunt.ready()) MonsterHunt.load(); return { ready: MonsterHunt.ready(), loading: !!MonsterHunt.loading, error: MonsterHunt.error, count: MonsterHunt.rows?.length || 0, hunting: Settings.profile.monsterHunt?.name || '', message: MonsterHunt.message }; };
