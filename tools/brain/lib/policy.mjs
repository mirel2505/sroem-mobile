// When to wake the commander. LLM turns cost time and quota, so the brain sleeps until something worth a decision
// happens; the bot does everything moment to moment.
export const DEFAULTS = { reviewMin: 15, cooldownS: 30, handsS: 6, poorXpMin: 20 };

export class Policy {
  constructor(opts = {}) {
    this.o = { ...DEFAULTS, ...opts };
    this.last = null; this.lastTurnAt = 0; this.handsUntil = 0; this.seenWhispers = new Set(); this.idleSince = 0;
  }

  // Reasons to run a turn now (empty: sleep). `now` in ms.
  reasons(state, now = Date.now()) {
    const out = [], prev = this.last, o = this.o;
    if (!state?.inWorld) { this.last = state; return out; }
    const c = state.character || {}, b = state.bot || {};
    const since = (now - this.lastTurnAt) / 1000;
    if (!prev?.inWorld) out.push('the character entered the game');
    if (prev && state.goal !== prev.goal) out.push('the player changed the goal');
    if (c.dead && !prev?.character?.dead) out.push('the character died');
    if (prev?.bot?.running && !b.running) out.push('the bot stopped' + (b.lastStop ? ': ' + b.lastStop : ''));
    if (b.recovery && b.recovery !== prev?.bot?.recovery && /needs you|could not recover|not starting it again|gave up|Check the character/i.test(b.recovery)) out.push('recovery gave up: ' + b.recovery);
    for (const line of state.chat || []) {
      if (!line.whisper || line.from === '(me)') continue;
      const key = line.from + '|' + line.text;
      if (!this.seenWhispers.has(key)) { this.seenWhispers.add(key); if (prev) out.push(`whisper from ${line.from}: "${line.text}"`); }
    }
    if (!b.running) { this.idleSince ||= now; } else this.idleSince = 0;
    if (this.idleSince && now - this.idleSince > 3 * 60000 && since > o.reviewMin * 60) out.push('the bot has been idle for a while');
    if (b.running && state.stats?.minutes >= o.poorXpMin && state.stats.xpPerHour === 0 && since > o.reviewMin * 30) out.push('no XP gained for a long time');
    if (since > o.reviewMin * 60 && b.running) out.push('routine review');
    // While the brain is driving with its hands, it keeps a short loop.
    const hands = now < this.handsUntil;
    if (hands && since >= o.handsS) out.push('continue the hands task');
    this.last = state;
    if (!out.length) return out;
    const urgent = out.some(r => /died|stopped|gave up|whisper|goal|entered/.test(r));
    if (!hands && !urgent && since < o.cooldownS) return [];
    if (!hands && since < 5) return [];
    return out;
  }

  turnDone(result, now = Date.now()) {
    this.lastTurnAt = now;
    const holding = /CONTINUE/i.test(result?.text || '');
    this.handsUntil = holding ? now + 5 * 60000 : 0;
  }
}
