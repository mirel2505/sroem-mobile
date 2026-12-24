// Mobile fork: walking in dungeons with the game's own collision.
// The flat grid and its clipper check (lean-navigation.js, lean-clip-route.js) are outdoor-only: inside a dungeon every
// walker went straight at its goal and the game stopped the character at the first wall or pillar (seen live in the
// Qin-Shi Tomb: chasing, following the party leader and looting all stuck). The game does send the dungeon's collision
// product (navigation bundle, one region); the clipper the bot carries (lean-clipper.js, the game's clipper.ts) accepts
// it. This module keeps a clipper for the current dungeon floor and plans in that floor's own coordinates:
// - Navigation.next (walk-back, travel, following a member): a clear straight line goes straight, else a clipped route;
// - Hunt.engage: a target behind a wall is walked around first, attacked once the line is clear, and skipped for a while
//   when no way reaches it. Outdoors nothing changes.
const DUN_CELL = 40, DUN_LEVEL = 12, DUN_REACHED = 2, DUN_MAX_NODES = 6000, DUN_SLICE_MS = 6, DUN_CPU_MS = 3000;
const DUN_FAILED_MS = 20000, DUN_GREED = 1.5, DUN_CHORD = 600, DUN_LINE_MS = 500, DUN_SKIP_MS = 30000;
const DUN_PENDING = Object.freeze({ pending: true });
const DungeonNav = {
  clipper: null, regionId: 0, ready: false, revision: 0, error: '', moves: new Map(), failed: new Map(), job: null, lines: new Map(),
  install(product) {
    this.ready = false; this.moves = new Map(); this.failed = new Map(); this.job = null; this.lines = new Map();
    if (typeof NativeClipper === 'undefined' || !product?.complete) return;
    try {
      const clipper = NativeClipper.createNavigation();
      clipper.install(product.regionId, product);
      this.clipper = clipper; this.regionId = product.regionId; this.ready = true; this.error = ''; this.revision++;
      Log.info('Dungeon navigation: collision loaded; walks go round walls and pillars.');
    } catch (e) { this.error = e.message; Log.warn('Dungeon navigation: ' + e.message); }
  },
  covers(p) { return this.ready && !!p && p.regionId === this.regionId && Number.isFinite(p.x) && Number.isFinite(p.z); },
  // One clipped move from a pose (with its height) to a point of this floor: the pose reached, or null.
  step(from, x, z) {
    const got = this.clipper.clip({ ...from, angle: 0 }, { regionId: this.regionId, x, y: from.y ?? 0, z, angle: 0 }, { slide: false });
    return got && got.regionId === this.regionId && Math.hypot(got.x - x, got.z - z) <= DUN_REACHED ? got : null;
  },
  chord(from, to) {
    const n = Math.max(1, Math.ceil(Math.hypot(to.x - from.x, to.z - from.z) / DUN_CELL));
    let at = from;
    for (let i = 1; i <= n && at; i++) at = this.step(at, from.x + (to.x - from.x) * i / n, from.z + (to.z - from.z) * i / n);
    return at;
  },
  // A clear straight line, cached briefly: pursuit asks every tick.
  clear(from, to) {
    const key = Math.round(from.x / 10) + ',' + Math.round(from.z / 10) + '>' + Math.round(to.x / 10) + ',' + Math.round(to.z / 10);
    const hit = this.lines.get(key);
    if (hit && now() - hit.at < DUN_LINE_MS) return hit.ok;
    const ok = !!this.chord(from, to);
    if (this.lines.size > 400) this.lines.clear();
    this.lines.set(key, { ok, at: now() });
    return ok;
  },
  // A route of poses; [] when none within the budget; DUN_PENDING while the search runs between frames.
  plan(from, to, arrivalRadius = 0) {
    const goal = Math.round(to.x / DUN_CELL) + ',' + Math.round(to.z / DUN_CELL) + ',' + arrivalRadius;
    const key = Math.round(from.x / DUN_CELL) + ',' + Math.round(from.z / DUN_CELL) + '>' + goal;
    if ((this.failed.get(goal) ?? 0) > now()) return [];
    let job = this.job;
    if (job?.key !== key) job = this.job = { key, goal, steps: this.search(from, to, arrivalRadius), cpu: 0, result: null, driven: false };
    if (!job.result) this.slice(job);
    if (job.result) { this.job = null; return job.result; }
    if (!job.driven) { job.driven = true; setTimeout(() => this.drive(job), 0); }
    return DUN_PENDING;
  },
  slice(job) {
    const started = performance.now();
    for (;;) {
      const s = job.steps.next();
      if (s.done) { job.result = s.value; break; }
      if (performance.now() - started >= DUN_SLICE_MS) break;
    }
    job.cpu += performance.now() - started;
    if (!job.result && job.cpu > DUN_CPU_MS) job.result = [];
    if (job.result && !job.result.length) this.failed.set(job.goal, now() + DUN_FAILED_MS);
  },
  drive(job) {
    if (this.job !== job || job.result) return;
    this.slice(job);
    if (!job.result) setTimeout(() => this.drive(job), 0);
  },
  *search(from, to, arrivalRadius) {
    const goalReach = Math.max(arrivalRadius, DUN_CELL * 1.5);
    const h = (i, j) => Math.hypot(i * DUN_CELL - to.x, j * DUN_CELL - to.z);
    const key = (i, j, y) => i + ',' + j + ',' + Math.round(y / DUN_LEVEL);
    const move = (n, a, b) => {
      const k = key(n.i, n.j, n.pose.y) + '>' + a + ',' + b;
      if (!this.moves.has(k)) this.moves.set(k, this.step(n.pose, a * DUN_CELL, b * DUN_CELL));
      return this.moves.get(k);
    };
    const heap = [];
    const push = n => { heap.push(n); for (let c = heap.length - 1; c;) { const p = (c - 1) >> 1; if (heap[p].f <= heap[c].f) break; [heap[p], heap[c]] = [heap[c], heap[p]]; c = p; } };
    const pop = () => {
      const top = heap[0], last = heap.pop();
      if (heap.length) {
        heap[0] = last;
        for (let c = 0; ;) {
          const a = 2 * c + 1, b = a + 1; let m = c;
          if (a < heap.length && heap[a].f < heap[m].f) m = a;
          if (b < heap.length && heap[b].f < heap[m].f) m = b;
          if (m === c) break;
          [heap[m], heap[c]] = [heap[c], heap[m]]; c = m;
        }
      }
      return top;
    };
    const scores = new Map(), closed = new Set();
    const i0 = Math.round(from.x / DUN_CELL), j0 = Math.round(from.z / DUN_CELL), first = this.step(from, i0 * DUN_CELL, j0 * DUN_CELL);
    if (!first) return [];
    push({ i: i0, j: j0, g: 0, f: DUN_GREED * h(i0, j0), pose: first, parent: null });
    let end = null, expanded = 0;
    while (heap.length && expanded < DUN_MAX_NODES) {
      yield;
      const n = pop(), k = key(n.i, n.j, n.pose.y);
      if (closed.has(k)) continue;
      closed.add(k); expanded++;
      const d = h(n.i, n.j);
      if (d <= goalReach) {
        const last = this.step(n.pose, to.x, to.z);
        if (last || d <= arrivalRadius) { end = { node: n, last }; break; }
      }
      for (const [di, dj] of [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [-1, 1], [1, -1], [-1, -1]]) {
        const a = n.i + di, b = n.j + dj;
        if (!this.moves.has(key(n.i, n.j, n.pose.y) + '>' + a + ',' + b)) yield;
        const cost = n.g + DUN_CELL * Math.hypot(di, dj), pose = move(n, a, b);
        if (!pose) continue;
        const kk = key(a, b, pose.y);
        if (closed.has(kk) || (scores.get(kk) ?? Infinity) <= cost) continue;
        scores.set(kk, cost);
        push({ i: a, j: b, g: cost, f: cost + DUN_GREED * h(a, b), pose, parent: n });
      }
    }
    if (!end) return [];
    const path = [];
    for (let n = end.node; n; n = n.parent) path.unshift(n.pose);
    if (end.last) path.push(end.last);
    const result = [];
    let anchor = from;
    for (let i = 0; i < path.length;) {
      let j = i;
      while (j + 1 < path.length) {
        yield;
        if (Math.hypot(path[j + 1].x - anchor.x, path[j + 1].z - anchor.z) >= DUN_CHORD || !this.chord(anchor, path[j + 1])) break;
        j++;
      }
      const p = path[j];
      result.push({ regionId: p.regionId, x: p.x, y: p.y, z: p.z });
      anchor = p; i = j + 1;
    }
    return result;
  },
};
// The dungeon product arrives as the same navigation command; the outdoor grid still refuses it, quietly now.
{
  const capture = Navigation.capture;
  Navigation.capture = function (command) {
    const c = command?.command || command;
    if (c?.kind === 'navigation' && c.bundle && (c.bundle.regionId & DUNGEON)) return DungeonNav.install(c.bundle);
    return capture.apply(this, arguments);
  };
  // Walkers (walk-back, travel, following a member) on a dungeon floor with its collision loaded.
  const next = Navigation.next;
  Navigation.next = function (owner, destination, recorded = false, arrivalRadius = 0) {
    const pose = World.pose();
    if (recorded || !DungeonNav.covers(pose) || !DungeonNav.covers(destination)) return next.apply(this, arguments);
    const prev = owner.travel, tolerance = owner.dungeonTolerance || 1;
    if (!prev || prev.dungeon !== DungeonNav.revision || dist2D(prev.destination, destination) > tolerance || prev.index >= prev.route.length) {
      if (DungeonNav.clear(pose, destination)) owner.travel = { dungeon: DungeonNav.revision, destination: { ...destination }, route: [{ ...destination }], index: 0 };
      else {
        const route = DungeonNav.plan(pose, destination, arrivalRadius);
        if (route === DUN_PENDING) return { waiting: true, planning: true, error: 'Finding a way through the dungeon.' };
        // No way within the budget: the old straight move, so a walker never freezes; its own stall guards take over.
        if (!route.length) { owner.travel = null; return { point: destination, direct: true, noRoute: true }; }
        owner.travel = { dungeon: DungeonNav.revision, destination: { ...destination }, route, index: 0 };
      }
    }
    const t = owner.travel;
    while (t.index < t.route.length && dist2D(pose, t.route[t.index]) <= 7) t.index++;
    return t.index < t.route.length ? { point: t.route[t.index] } : { waiting: true };
  };
}
// Combat approach on a dungeon floor: a clear line attacks as before; a blocked one walks round first; no way skips it.
const DungeonPursuit = { owner: { dungeonTolerance: 40 }, gid: 0, sentAt: -Infinity, message: '' };
{
  const engage = Hunt.engage;
  Hunt.engage = function (target) {
    const pose = World.pose(), p = DungeonPursuit;
    if (!target || !DungeonNav.covers(pose) || !DungeonNav.covers(target)) return engage.apply(this, arguments);
    if (p.gid !== target.gid) { p.gid = target.gid; p.owner.travel = null; }
    // Fighting back what already hits the player never waits for a route.
    const hitting = now() - (World.attackers.get(target.gid) ?? -Infinity) < 3000;
    if (hitting || DungeonNav.clear(pose, target)) { p.owner.travel = null; return engage.apply(this, arguments); }
    const move = Navigation.next(p.owner, target, false, 60);
    if (move.planning) { this.state = 'approach'; this.targetGid = target.gid; return; }
    if (move.point && !move.noRoute) {
      this.state = 'approach'; this.targetGid = target.gid;
      if (now() - p.sentAt >= 700 && Cmd.move(move.point)) p.sentAt = now();
      p.message = 'Walking round to ' + (target.name || target.gid) + '.';
      return;
    }
    this.ban.set(target.gid, now() + DUN_SKIP_MS);
    this.targetGid = 0; p.owner.travel = null;
    p.message = 'No way to ' + (target.name || target.gid) + ' in this dungeon; skipping it for 30 s.';
    Log.info(p.message);
  };
}
// A followed member keeps moving: re-plan only when they moved a few metres, not every tick.
Trace.dungeonTolerance = 40;
