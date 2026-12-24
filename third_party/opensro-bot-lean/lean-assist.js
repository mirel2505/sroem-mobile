// Mobile fork: party assist. In a party a fragile character is safest, and most useful, on monsters the party is
// already fighting: those are busy with someone else. Every cast is watched (bus 'cast'): a monster a party member
// hits, or that hits a party member, counts as engaged for a few seconds. hunt.assist chooses what targeting does:
//   'off'    as before;
//   'prefer' engaged monsters first (nearest), otherwise the usual choice;
//   'only'   only engaged monsters, and never starts a fight of its own (it still fights back what attacks it).
// Engaged monsters pass the name lists and the hunting area, not the class switches: the party already holds them.
const ASSIST_MS = 8000;
const PartyAssist = {
  engaged: new Map(), // monster gid -> last time a party member and it traded hits
  members() {
    const social = World.gp?.social, me = String(World.charName || '').toLowerCase();
    return new Set((social?.members || []).map(m => String(m?.name || '').toLowerCase()).filter(n => n && n !== me));
  },
  memberGid(gid, names) { const e = World.ents.get(gid); return !!e && e.kind === 'player' && names.has(String(e.name || '').toLowerCase()); },
  observe(cast) {
    if (!cast || !World.gp?.social?.members?.length) return;
    const names = this.members();
    if (!names.size) return;
    const targets = [cast.target, ...(cast.results || []).map(r => r?.target)].filter(Boolean), t = now();
    const caster = World.ents.get(cast.caster);
    if (this.memberGid(cast.caster, names)) {
      for (const g of targets) if (World.ents.get(g)?.kind === 'monster') this.engaged.set(g, t);
    } else if (caster?.kind === 'monster' && targets.some(g => this.memberGid(g, names))) this.engaged.set(caster.gid, t);
    if (this.engaged.size > 300) for (const [g, at] of this.engaged) if (t - at > ASSIST_MS) this.engaged.delete(g);
  },
  isEngaged(gid) { return now() - (this.engaged.get(gid) ?? -Infinity) < ASSIST_MS; },
  count() { let n = 0; for (const g of this.engaged.keys()) if (this.isEngaged(g) && World.isAlive(World.ents.get(g))) n++; return n; },
};
bus.on('cast', cast => PartyAssist.observe(cast));
bus.on('character', () => PartyAssist.engaged.clear());
{
  const choose = Hunt.chooseTarget;
  Hunt.chooseTarget = function (...args) {
    const H = this.cfg(), mode = H.assist || 'off', picked = choose.apply(this, args);
    if (mode === 'off' || !World.gp?.social?.members?.length) return picked;
    const sim = World.simNow() ?? 0;
    // Something hitting the player is always answered first.
    if (picked && sim - (World.attackers.get(picked.gid) ?? -Infinity) < 6000) return picked;
    const pose = World.pose();
    if (!pose) return picked;
    const inc = splitList(H.include), exc = splitList(H.exclude);
    let best = null, bestD = Infinity;
    for (const e of World.ents.values()) {
      if (!isAttackableMob(e) || !PartyAssist.isEngaged(e.gid) || this.banned(this.ban, e.gid)) continue;
      const d = dist2D(pose, e);
      if (!Number.isFinite(d) || d > H.chase || !this.inArea(e)) continue;
      const name = (e.name || '').toLowerCase();
      if (inc.length && !inc.some(s => name.includes(s)) || exc.some(s => name.includes(s))) continue;
      if (d < bestD) { best = e; bestD = d; }
    }
    if (best) return best;
    return mode === 'only' ? null : picked;
  };
}

// Mobile fork: right after entering the world (a teleport, a town trip, a reconnect) the client ignores selections while
// it loads; three unanswered selects banned monster after monster for 60 s and the character stood idle for a minute after
// every trip (seen live at the Wing Tribe spot). For a short settle window failed selects do not count against a monster.
const SELECT_SETTLE_MS = 10000;
const SelectSettle = { enteredAt: -Infinity };
bus.on('phase', phase => { if (phase === 'world') SelectSettle.enteredAt = now(); });
{
  const engage = Hunt.engage;
  Hunt.engage = function (target) {
    if (now() - SelectSettle.enteredAt < SELECT_SETTLE_MS && this.selTries >= 2) this.selTries = 0;
    return engage.apply(this, arguments);
  };
}

// Mobile fork: "Cast rejected: 16" is "Cannot attack due to an obstacle" (opensro petrecovery.go: category 4, code 16):
// the line from the character to the target is blocked, typically a monster just over a slope or a ledge. The skill
// back-off treated it as a bad skill and kept the target, so a champion that could hit her killed a character that could
// not hit back (seen live). Now an obstacle refusal makes her walk up to the target for a clear line before casting again;
// three refusals on the same target within 20 s drop it for 30 s.
const OBSTACLE_CODE = 16, OBSTACLE_WALK_MS = 4000, OBSTACLE_WINDOW_MS = 20000, OBSTACLE_DROP_MS = 30000;
const ObstacleCast = { owner: { dungeonTolerance: 40 }, walkUntil: 0, gid: 0, hits: [], sentAt: -Infinity };
bus.on('game-error', text => {
  const m = /^Cast rejected:\s*(\d+)\s*$/.exec(String(text || ''));
  if (!m || Number(m[1]) !== OBSTACLE_CODE || !Hunt.running) return;
  const gid = Hunt.targetGid || World.gp?.target;
  if (!gid) return;
  const t = now(), o = ObstacleCast;
  o.hits = o.hits.filter(h => h.gid === gid && t - h.at < OBSTACLE_WINDOW_MS);
  o.hits.push({ gid, at: t });
  if (o.hits.length >= 3) {
    Hunt.ban.set(gid, t + OBSTACLE_DROP_MS); Hunt.targetGid = 0; o.hits = []; o.walkUntil = 0;
    Log.info('Target behind an obstacle three times; dropping it for 30 s.');
    return;
  }
  o.gid = gid; o.walkUntil = t + OBSTACLE_WALK_MS; o.owner.travel = null;
  Log.info('Obstacle between us and the target; walking up for a clear line.');
});
{
  const engage = Hunt.engage;
  Hunt.engage = function (target) {
    const o = ObstacleCast;
    if (target && o.gid === target.gid && now() < o.walkUntil) {
      const pose = World.pose(), d = pose ? dist2D(pose, target) : Infinity;
      if (Number.isFinite(d) && d > 40 && !World.isCasting()) {
        const move = Navigation.next(o.owner, target, false, 30);
        const point = move.point || (move.waiting ? null : target);
        if (point && now() - o.sentAt >= 600 && Cmd.move(point)) o.sentAt = now();
        this.state = 'approach'; this.targetGid = target.gid;
        return;
      }
      o.walkUntil = 0;
    }
    return engage.apply(this, arguments);
  };
}
