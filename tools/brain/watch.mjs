#!/usr/bin/env node
// Event watcher: polls the app and exits with one JSON line the moment something needs the commander.
// Meant for an agent session that is woken when a background command ends (this chat), or for scripts:
//   node watch.mjs --url http://127.0.0.1:8765 --token TOKEN [--interval 3] [--max 3600]
// Exit code 0 with {"event": ...}; 2 when --max seconds pass with nothing to report (just run it again).
import { BotClient } from './lib/bot.mjs';
import { parseArgs } from './brain.mjs';

const args = parseArgs(process.argv.slice(2));
const bot = new BotClient({ url: args.url || process.env.SRO_URL, token: args.token || process.env.SRO_TOKEN });
const every = Math.max(1, Number(args.interval) || 3) * 1000, maxMs = (Number(args.max) || 3600) * 1000, started = Date.now();
const lowHp = Number(args.lowHp) || 40;

const brief = s => ({
  state: s.bot?.state, hp: s.character?.hpPct, mp: s.character?.mpPct, dead: s.character?.dead, level: s.character?.level,
  kills: s.stats?.kills, xpPerHour: s.stats?.xpPerHour, bag: s.bag, recovery: s.bot?.recovery, lastStop: s.bot?.lastStop,
  onMe: (s.nearby?.monsters || []).filter(m => m.onMe).map(m => `${m.name} Lv${m.level} ${m.class} ${m.hpPct}%`),
  players: (s.nearby?.players || []).map(p => `${p.name} ${p.distM}m`), feed: (s.feed || []).slice(-6).map(f => f.text),
});
const out = (event, s, extra = {}) => { console.log(JSON.stringify({ event, ...extra, now: brief(s) })); process.exit(0); };

let prev = null, idleSince = 0, failures = 0, lowSince = 0, outSince = 0;
const seen = new Set();
for (;;) {
  let s;
  try { s = await bot.state(prev?.feedSeq || 0); failures = 0; } catch (e) {
    if (++failures >= 5) { console.log(JSON.stringify({ event: 'app unreachable', error: e.message })); process.exit(0); }
    await new Promise(r => setTimeout(r, every)); continue;
  }
  if (s.ok === false) { if (++failures >= 5) out('app error: ' + s.message, s); }
  else if (prev) {
    const c = s.character || {}, b = s.bot || {};
    for (const l of s.chat || []) {
      const key = l.from + '|' + l.text;
      if (l.whisper && l.from !== '(me)' && !seen.has(key)) { seen.add(key); out('whisper', s, { from: l.from, text: l.text }); }
    }
    // Teleports and town trips leave the world for a few seconds: only a real absence (over a minute) is news.
    if (!s.inWorld) outSince ||= Date.now();
    else { if (outSince && Date.now() - outSince > 60000) out('back in the game after ' + Math.round((Date.now() - outSince) / 1000) + ' s away', s); outSince = 0; }
    if (c.dead && !prev.character?.dead) out('died', s);
    // A stop the bot recovers from by itself (reconnect, world change, supervisor) is not news; 'idle' below catches a real one.
    if (b.recovery && b.recovery !== prev.bot?.recovery && /needs you|could not recover|gave up|Check the character/i.test(b.recovery)) out('recovery gave up', s);
    if (s.inWorld && b.hunting && c.hpPct > 0 && c.hpPct < lowHp) { lowSince ||= Date.now(); if (Date.now() - lowSince > 2500) out('HP low', s); } else lowSince = 0;
    if (!b.running) { idleSince ||= Date.now(); if (Date.now() - idleSince > 45000) out('idle', s); } else idleSince = 0;
    for (const f of s.feed || []) if (/died|Town cycle stopped|Walk back stopped|Disconnected|session ended/i.test(f.text) && !seen.has(f.seq)) { seen.add(f.seq); out('feed: ' + f.text, s); }
  }
  for (const l of s.chat || []) if (l.whisper) seen.add(l.from + '|' + l.text);
  prev = { ...s, feedSeq: s.feedSeq ?? prev?.feedSeq };
  if (Date.now() - started > maxMs) { console.log(JSON.stringify({ event: 'quiet', now: brief(s) })); process.exit(2); }
  await new Promise(r => setTimeout(r, every));
}
