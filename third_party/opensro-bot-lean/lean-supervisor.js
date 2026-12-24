// Mobile fork: the Auto hunt supervisor. Auto hunt has one goal: be hunting at the saved spot. Every module still stops
// itself when its own step fails; the supervisor owns what happens next. It replaces Retry's policy (a flat 2 minutes,
// given up on the same reason twice) while `hunt.supervise` is on, and leaves Retry unchanged otherwise:
// - recovery starts quickly and backs off (15 s up to 10 min); a streak of failures resets after 10 minutes of healthy work;
// - it re-plans from where the character is, and escalates: after a stuck, trapped or failed walk it recalls to town
//   (a recovery trip, which ends in town) and walks back from there, because a reverse would return to the bad spot;
// - "healthy" means hunting inside the area with confirmed kills, not merely busy; recovery town trips are limited to two
//   an hour and recoveries to twelve in two hours, so a cycle that keeps failing cannot spend gold and scrolls forever;
// - quest visits and leveling town moves are activities, not stops;
// - a watchdog turns 8 minutes without any progress (movement, phase, kills, XP, HP/MP) into a recoverable stop;
// - the player's Stop, the safety stops the player chose and missing resources stay final.
const SUPERVISE_DELAYS = [15000, 30000, 60000, 120000, 300000, 600000];
const SUPERVISE_MAX_STREAK = 8, SUPERVISE_HEALTHY_MS = 5 * 60000, SUPERVISE_HEALTHY_KILLS = 3, SUPERVISE_TOWN_PER_HOUR = 2, SUPERVISE_MAX_2H = 12, SUPERVISE_STALL_MS = 8 * 60000, SUPERVISE_PLAYER_MS = 30000;
const SUPERVISE_FINAL = /^(out of HP potions|character died)$|inventory full|Carry gold|Choose potions|Dismount|Final supply, repair or travel-scroll check failed|manual control|No saved hunting|save a hunting spot first|Save missing town services|Settings or character changed|Carry a return scroll|Return scroll missing|Travel scrolls unavailable|Not enough gold|bag space|free a character bag slot|Storage is full|Check gold and repair|hunt area is in another region|Town service is in another world/i;
const SUPERVISE_MOVE = /stuck|cannot move|trapped|walk back|walking|Travel stopped|path blocked|too far to walk|Blocked|no progress/i;
const SUPERVISE_HANDOFF = /Recovery town services completed/i;
const Supervisor = {
  streak: 0, lastPlan: '', busySince: 0, mark: null, progressAt: 0, healthy: null, history: [],
  on() { return Retry.on() && !!Settings.profile.hunt.supervise; },
  reset() { this.streak = 0; this.lastPlan = ''; this.busySince = 0; this.mark = null; this.progressAt = 0; this.healthy = null; this.history = []; },
  // Activities that stop hunting on purpose and bring it back themselves.
  busy() { return Retry.busy() || !!(Quest.trip || Leveling.move || SellStar.run || MonsterHunt.trip); },
  inArea() {
    const H = Hunt.cfg(), pose = World.pose();
    return !!(H.center && pose && dist2D(pose, H.center) <= Math.max(H.radius * 1.5, 600));
  },
  // The streak clears only after real hunting: in the area, with kills, for a while.
  checkHealthy() {
    if (!Hunt.running || Town.trip || WalkBack.active || Travel.active || !this.inArea()) { this.healthy = null; return; }
    this.healthy ??= { at: now(), kills: Stats.session.kills };
    if (this.streak && now() - this.healthy.at >= SUPERVISE_HEALTHY_MS && Stats.session.kills - this.healthy.kills >= SUPERVISE_HEALTHY_KILLS) {
      this.streak = 0; Retry.message = ''; Log.info('Auto hunt: running normally again.');
    }
  },
  recent(ms, plan) { return this.history.filter(h => now() - h.at < ms && (!plan || h.plan === plan)).length; },
  final(reason) { return SUPERVISE_FINAL.test(String(reason).replace(/^(Town cycle stopped|Hunting stopped): /i, '')); },
  delay() { return SUPERVISE_DELAYS[Math.min(this.streak, SUPERVISE_DELAYS.length - 1)]; },
  // Everything that changes while the bot is really doing something.
  snapshot() {
    const pose = World.pose(), me = World.me?.() || {};
    return { pose: pose ? { ...pose } : null, key: [Town.trip?.phase, Hunt.state, !!WalkBack.active, !!Travel.active, Stats.session.kills, String(Stats.session.xp),
      Math.round(me.hp || 0), Math.round(me.mp || 0)].join('|') };
  },
  watch() {
    // Hunting inside the area has its own guard (AntiStuck, no-XP rules); an empty spot is not a stall.
    if (Hunt.running && !Town.trip && !WalkBack.active && !Travel.active && this.inArea() || Quest.trip || Leveling.move || SellStar.run) { this.mark = null; return false; }
    const s = this.snapshot();
    const moved = s.pose && this.mark?.pose && Number.isFinite(dist2D(s.pose, this.mark.pose)) ? dist2D(s.pose, this.mark.pose) > 50 : s.pose?.regionId !== this.mark?.pose?.regionId;
    if (!this.mark || moved || s.key !== this.mark.key) { this.mark = s; this.progressAt = now(); return false; }
    if (now() - this.progressAt < SUPERVISE_STALL_MS || World.gp?.inventoryPending || Reconnect.active()) return false;
    const what = Town.trip ? 'town trip (' + Town.trip.phase + ')' : WalkBack.active ? 'walk back' : Travel.active ? 'travel' : 'hunting (' + Hunt.state + ')';
    Retry.note('no progress for ' + SUPERVISE_STALL_MS / 60000 + ' minutes: ' + what);
    Log.warn('Auto hunt: no progress for ' + SUPERVISE_STALL_MS / 60000 + ' minutes during ' + what + '; recovering.');
    stopAll();
    this.mark = null;
    return true;
  },
  // Where the character is decides the plan; the stop reason and the last plan decide the escalation.
  plan(reason) {
    if (World.isDead()) return 'revive';
    const H = Hunt.cfg(), pose = World.pose(), distance = H.center && pose ? dist2D(pose, H.center) : Infinity;
    const inTown = !!(pose && Town.detect(pose));
    // A walk from town that failed too goes back to the town cycle's reverse next time.
    if (SUPERVISE_HANDOFF.test(reason) || inTown && SUPERVISE_MOVE.test(reason) && this.lastPlan !== 'walk') return 'walk';
    // A trap has its own recall with a cooldown: the supervisor does not recall around it.
    const moveFailed = !/trapped/i.test(reason) && (SUPERVISE_MOVE.test(reason) || this.streak >= 2 && this.lastPlan === 'resume');
    if (moveFailed && !inTown && Town.cfg().enabled && Town.scroll(0x09ec) && !Town.validate() && this.recent(3600000, 'town') < SUPERVISE_TOWN_PER_HOUR) return 'town';
    if (this.inArea()) return 'hunt';
    return 'resume';
  },
  run(plan) {
    this.lastPlan = plan; this.history.push({ plan, at: now() }); this.history = this.history.filter(h => now() - h.at < 7200000);
    if (plan === 'revive' || plan === 'hunt') Hunt.start();
    else if (plan === 'walk') WalkBack.start(true);
    else if (plan === 'town') {
      Hunt.start();
      if (Hunt.running) Town.begin();
      if (Town.trip) { Town.trip.recovery = true; Log.info('Auto hunt: recalling to town, then walking back from there.'); }
      else { if (Hunt.running) Hunt.stop(); this.lastPlan = 'resume'; Controller.resumeHunting('Auto hunt recovery'); }
    } else {
      // Monster hunt: a reverse to the saved location (or a map point) in the area beats a long walk.
      const H = Hunt.cfg();
      if (Settings.profile.monsterHunt && H.center && !Town.detect(World.pose() || {}) && MonsterHunt.teleportFor({ ...H.center, radius: H.radius })) MonsterHunt.go();
      else Controller.resumeHunting('Auto hunt recovery');
    }
  },
  tick() {
    const R = Retry;
    if (this.busy()) {
      if (!R.active) { R.active = true; this.busySince = now(); this.mark = null; }
      R.stop = null;
      this.checkHealthy();
      if (!RunIntent.stopped()) this.watch();
      return;
    }
    if (R.active) {
      R.active = false;
      const noted = now() - R.reasonAt < 2000 ? R.reason : '';
      if (RunIntent.stopped()) return;
      if (/^visiting a quest NPC/i.test(noted)) return;
      if (noted && this.final(noted)) { R.message = 'Stopped: ' + noted + '. Not started again: that needs you.'; return; }
      if ((!noted || noted === 'world change') && now() - R.playerAt < SUPERVISE_PLAYER_MS) { R.message = 'Stopped right after your own action in the game; not started again.'; return; }
      const reason = noted || 'stopped without a reason';
      const handoff = SUPERVISE_HANDOFF.test(reason);
      if (!handoff && this.streak >= SUPERVISE_MAX_STREAK) {
        this.streak = 0;
        return R.give('Auto hunt could not recover after ' + SUPERVISE_MAX_STREAK + ' tries in a row' + R.why(reason) + '. Check the character.');
      }
      if (this.recent(7200000) >= SUPERVISE_MAX_2H) return R.give('Auto hunt needed ' + SUPERVISE_MAX_2H + ' recoveries in two hours' + R.why(reason) + '; stopping. Check the character.');
      R.stop = { reason, key: R.key(reason), at: now(), wait: handoff ? 3000 : this.delay() };
      if (!handoff) this.streak++;
      Log.info('Auto hunt stopped' + R.why(reason) + '; recovering in ' + Math.round(R.stop.wait / 1000) + ' s (try ' + Math.max(1, this.streak) + ' of ' + SUPERVISE_MAX_STREAK + ').');
    }
    const s = R.stop;
    if (!s) return;
    if (RunIntent.stopped()) { R.stop = null; R.message = ''; return; }
    if (!World.inWorld() || Reconnect.active() || AutoStart.pending() || Alchemy.active() || Stall.run || Trade.run || Restock.trip || Restock.recording || Resurrect.trip || BuffGear.run) return;
    const left = Math.max(s.at + s.wait, Manual.lastAt + SUPERVISE_PLAYER_MS, R.playerAt + SUPERVISE_PLAYER_MS) - now();
    if (left > 0 || !World.local() || World.gp?.inventoryPending) {
      R.message = 'Auto hunt stopped' + R.why(s.reason) + '; recovering in ' + Math.max(1, Math.ceil(left / 1000)) + ' s.';
      return;
    }
    R.stop = null;
    if (World.isDead() && !Town.autoRevive() && Hunt.cfg().onDeath === 'stop') { R.message = 'Not started again: the character is dead and On death is set to Stop.'; return; }
    const plan = this.plan(s.reason), townBefore = Town.message;
    this.run(plan);
    R.active = this.busy();
    // A town cycle that refused to start says why only in its message (Hunt was not running to record it).
    if (!R.active && Town.message !== townBefore && /^Town cycle stopped: /.test(Town.message) && this.final(Town.message)) {
      R.message = 'Stopped: ' + Town.message.replace(/^Town cycle stopped: /, '') + ' Not started again: that needs you.'; Log.info(R.message); return;
    }
    if (R.active) { this.busySince = now(); this.mark = null; }
    R.message = R.active ? 'Recovering' + R.why(s.reason) + ': ' + { revive: 'reviving', hunt: 'hunting again', walk: 'walking back', town: 'recalling to town', resume: 'returning to the hunting spot' }[plan] + '.'
      : 'Could not recover yet; trying again.';
    if (!R.active) {
      if (this.streak >= SUPERVISE_MAX_STREAK) { this.streak = 0; Log.info(R.message); return R.give('Auto hunt could not recover after ' + SUPERVISE_MAX_STREAK + ' tries in a row' + R.why(s.reason) + '. Check the character.'); }
      this.streak++; R.stop = { ...s, at: now(), wait: this.delay() };
    }
    Log.info(R.message);
  },
};
{
  const retryTick = Retry.tick, retryReset = Retry.reset;
  Retry.tick = function () { return Supervisor.on() ? Supervisor.tick() : retryTick.apply(this, arguments); };
  Retry.reset = function () { Supervisor.reset(); return retryReset.apply(this, arguments); };
}
