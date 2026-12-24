// Live feed of the phone's NIX bot for hands-on management: emits important log lines as they happen and a compact
// status line every 2 minutes. Reconnects through app restarts (adb-forwarded DevTools, see tools/cdp-eval.mjs).
import { execFileSync } from 'node:child_process';

const ADB = '/root/projects/.toolchain/bin/adb';
const PORT = 9222;
const IMPORTANT = /WARN|ERROR|Hunting (started|stopped)|stopped by itself|Town trip started|Town arrival|Town service complete|Landed|died|Dead|revive|Combat gear restored|interrupted|timed out|unconfirmed|Travel|teleport|Back at the hunting spot|Walk-back ended|stuck|refused|Entering the game|Reconnect|Disconnected|Logged|bag is full|Inventory full|No reverse|Gold Farm|level up|Level up|SoX found|Cannot/i;
const NOISE = /Skill icon unavailable|potion consumptions observed|Searching for target|Selected target|Inventory gain observed|Town phase:|Town buy: inventory result|Route check|Route: loading|Casting buff|Equipping .* for buffs|Buff equipment cycle started|Restoring combat gear\.$|Game reported: attackLocked|Potion consumption was not confirmed|Couldn.t confirm potion use/;

let lastAt = 0, lastStatusAt = 0, base = null, pidSeen = '';
const out = s => process.stdout.write(s + '\n');

function forward() {
  try {
    const pid = execFileSync(ADB, ['shell', 'pidof', 'com.opensro.mobile'], { encoding: 'utf8', timeout: 10000 }).trim().split(/\s+/)[0];
    if (!pid) return false;
    if (pid !== pidSeen) { execFileSync(ADB, ['forward', `tcp:${PORT}`, `localabstract:webview_devtools_remote_${pid}`], { timeout: 10000 }); pidSeen = pid; }
    return true;
  } catch { return false; }
}

async function evalPage(expression) {
  const pages = (await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()).filter(p => p.type === 'page' && /opensro/.test(p.url));
  if (!pages.length) return null;
  const ws = new WebSocket(pages[0].webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; setTimeout(() => rej(new Error('timeout')), 6000); });
  const r = await new Promise((res, rej) => {
    const t = setTimeout(() => rej(new Error('timeout')), 10000);
    ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id === 1) { clearTimeout(t); res(d.result); } };
    ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression, returnByValue: true } }));
  });
  ws.close();
  return r?.result?.value ?? null;
}

const PROBE = since => `(() => { const L = window.SROLean; if (!L) return { nix: false, path: location.pathname };
  const W = L.world, s = L.goldFarm.status(), ss = L.stats.session || {}, gp = W.gp || {}, pr = gp.progression || {};
  return { nix: true, inWorld: !!(W.inWorld && W.inWorld()), running: !!L.mobile.running(), state: s.stateText, spot: s.spotSummary,
    town: s.currentTown, gold: String(pr.gold || ''), kills: Number(ss.kills || 0), sessGold: String(ss.gold || 0), bag: s.freeBag,
    hp: W.me && W.inWorld() ? W.me().hpPct : null,
    lines: L.log.lines.filter(l => l.at > ${since}).map(l => ({ at: l.at, level: l.level, text: l.text })) }; })()`;

const hhmm = ms => new Date(ms).toTimeString().slice(0, 8);
let quiet = 0;
for (;;) {
  try {
    if (!forward()) { if (quiet++ % 10 === 0) out('FEED: app not running / adb offline'); await new Promise(r => setTimeout(r, 5000)); continue; }
    const p = await evalPage(PROBE(lastAt));
    if (!p) { if (quiet++ % 10 === 0) out('FEED: no game page'); }
    else if (!p.nix) { if (quiet++ % 10 === 0) out('FEED: NIX not loaded, page ' + p.path); }
    else {
      quiet = 0;
      for (const l of p.lines) {
        lastAt = Math.max(lastAt, l.at);
        if (!base) continue; // first poll: only set the cursor
        if (NOISE.test(l.text)) continue;
        if (l.level !== 'info' || IMPORTANT.test(l.text)) out(`[${hhmm(l.at)}] ${l.level === 'info' ? '' : l.level.toUpperCase() + ' '}${l.text}`);
      }
      const now = Date.now();
      if (!base) { base = { kills: p.kills, gold: BigInt(p.gold || '0'), t: now }; out(`FEED START: ${p.state} | ${p.spot} | gold ${(Number(p.gold) / 1e6).toFixed(2)}M`); lastStatusAt = now; }
      else if (now - lastStatusAt >= 120000) {
        lastStatusAt = now;
        if (p.kills < base.kills) { base.kills = p.kills; } // session counters reset (app restart / new session)
        const dGold = BigInt(p.gold || '0') - base.gold, mins = (now - base.t) / 60000;
        out(`STATUS ${hhmm(now)} | ${p.running ? 'RUN' : 'IDLE'} | ${p.state} | ${p.spot} | HP ${p.hp ?? '-'}% | bag ${p.bag} free | kills +${p.kills - base.kills} | net gold ${dGold >= 0n ? '+' : ''}${(Number(dGold) / 1e6).toFixed(2)}M in ${mins.toFixed(0)} min`);
      }
    }
  } catch (e) { if (quiet++ % 10 === 0) out('FEED: ' + e.message); }
  await new Promise(r => setTimeout(r, 3000));
}
