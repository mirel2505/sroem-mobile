// Kuter account manager: supervises the OpenSRO Mobile app + NIX bot over Wireless debugging (adb + DevTools).
// Runs in the dev sandbox, independent of any chat session. Every minute it checks the game, fixes what it safely
// can with NIX's own functions, records metrics, and reports fixes as a phone notification.
//
// Never overrides a Stop the player chose (NIX RunIntent). One corrective action per check at most.
//
// Usage: node tools/kuter-manager.mjs [--once]
// Files: .manager/{manager.log, metrics.jsonl, status.json, state.json}
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), '..');
const DIR = path.join(ROOT, '.manager');
const ADB = '/root/projects/.toolchain/bin/adb';
const PKG = 'com.opensro.mobile';
const ACTIVITY = `${PKG}/.RealGameActivity`;
const PORT = 9222;
const TICK_MS = 60_000;
const ONCE = process.argv.includes('--once');

fs.mkdirSync(DIR, { recursive: true });
const statePath = path.join(DIR, 'state.json');
const st = Object.assign({
  adbAddr: null, notRunningSince: 0, gearSince: 0, noPageSince: 0, loggedOutSince: 0, deadSince: 0,
  lastProgressAt: 0, lastProgressKey: '', stalls: [], deaths: [], lastDeaths: null, lastHourlyAt: 0,
  lastAlert: {}, lastRestartAppAt: 0,
}, readJson(statePath, {}));

function readJson(p, def) { try { return JSON.parse(fs.readFileSync(p, 'utf8')); } catch { return def; } }
function save() { fs.writeFileSync(statePath, JSON.stringify(st)); }
function ts() { return new Date().toISOString().replace('T', ' ').slice(0, 19); }
function log(msg) { const line = `${ts()} ${msg}`; console.log(line); fs.appendFileSync(path.join(DIR, 'manager.log'), line + '\n'); }

function adb(args, timeout = 20_000) {
  const full = st.adbAddr && !['devices', 'connect', 'disconnect'].includes(args[0]) ? ['-s', st.adbAddr, ...args] : args;
  return execFileSync(ADB, full, { encoding: 'utf8', timeout, stdio: ['ignore', 'pipe', 'pipe'] }).trim();
}

// Phone notification (shell channel). Throttled per key.
function notify(key, text, everyMs = 0) {
  const t = Date.now();
  if (everyMs && st.lastAlert[key] && t - st.lastAlert[key] < everyMs) return;
  st.lastAlert[key] = t;
  log('NOTIFY ' + text);
  const safe = text.replace(/[^\w .,:;%+\-/()|]/g, ' ').slice(0, 400);
  try { adb(['shell', `cmd notification post -S bigtext -t 'Kuter manager' kuter-${key} '${safe}'`]); } catch {}
}

function ensureAdb() {
  try {
    const dev = adb(['devices']).split('\n').slice(1).map(l => l.trim().split(/\s+/)).find(([, s]) => s === 'device');
    if (dev) { st.adbAddr = dev[0]; return true; }
    if (st.adbAddr) {
      const r = adb(['connect', st.adbAddr]);
      if (/connected to/.test(r)) { log('adb reconnected ' + st.adbAddr); return true; }
    }
  } catch {}
  log('adb offline: Wireless debugging needs re-pairing (or Wi-Fi changed).');
  return false;
}

async function cdp(expression) {
  const pages = (await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()).filter(p => p.type === 'page' && /opensro/.test(p.url));
  if (!pages.length) return { noPage: true };
  const ws = new WebSocket(pages[0].webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; setTimeout(() => rej(new Error('ws timeout')), 8000); });
  const result = await new Promise((res, rej) => {
    const timer = setTimeout(() => rej(new Error('eval timeout')), 15000);
    ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id === 1) { clearTimeout(timer); res(d.result); } };
    ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression, returnByValue: true, awaitPromise: true } }));
  });
  ws.close();
  if (result.exceptionDetails) throw new Error('page: ' + (result.exceptionDetails.exception?.description || result.exceptionDetails.text));
  return result.result.value;
}

const PROBE = `(() => {
  const L = window.SROLean; if (!L) return { nix: false, path: location.pathname };
  const W = L.world, gp = W.gp || {}, pr = gp.progression || {}, s = L.goldFarm.status(), ss = (L.stats && L.stats.session) || {};
  let intent = null; try { const r = localStorage.getItem('sroBotLean:v1:run:' + (W.charName || '')); intent = r ? JSON.parse(r) : null; } catch (e) {}
  const me = W.inWorld && W.inWorld() && W.me ? W.me() : null;
  return { nix: true, path: location.pathname, inWorld: !!(W.inWorld && W.inWorld()), phase: W.phase, char: W.charName || '', level: pr.level || 0,
    gold: String(pr.gold ?? ''), running: !!L.mobile.running(), state: s.stateText, town: s.currentTown, spot: s.spotSummary,
    freeBag: s.freeBag, dead: !!(W.isDead && W.isDead()), hp: me ? me.hpPct : null,
    townTrip: !!(L.town && L.town.trip), walkBack: !!(L.walkBack && L.walkBack.active), travel: !!(L.travel && L.travel.active),
    reconnect: !!(L.reconnect && L.reconnect.active && L.reconnect.active()),
    gearReview: !!(L.mobile.gearReview && L.mobile.gearReview()), gearMsg: L.buffGear ? String(L.buffGear.message || '') : '',
    intentOn: intent ? intent.on : null,
    sess: { ms: Number(ss.ms || 0), gold: String(ss.gold || 0), xp: String(ss.xp || 0), kills: Number(ss.kills || 0), deaths: Number(ss.deaths || 0), items: Number(ss.items || 0) },
    hpPotPct: L.settings.profile.potion && L.settings.profile.potion.hp ? L.settings.profile.potion.hp.pct : null,
    warn: (L.log.lines || []).filter(l => l.level !== 'info' && Date.now() - l.at < 70000).map(l => l.text).slice(-5) };
})()`;

async function act(expression, what) {
  try { const r = await cdp(expression); log('ACTION ' + what + ' -> ' + JSON.stringify(r)); return r; }
  catch (e) { log('ACTION FAILED ' + what + ': ' + e.message); return null; }
}

async function tick() {
  const now = Date.now();
  if (!ensureAdb()) { notify('adb', 'Lost the debugging connection to the phone. Re-pair Wireless debugging so I can keep managing Kuter.', 30 * 60_000); return; }

  // App alive?
  let pid = '';
  try { pid = adb(['shell', 'pidof', PKG]); } catch {}
  if (!pid) {
    adb(['shell', 'am', 'start', '-n', ACTIVITY]);
    notify('app', 'OpenSRO was closed; I started it again. NIX resumes by itself (auto-start, auto-login).', 10 * 60_000);
    return;
  }
  try { adb(['forward', `tcp:${PORT}`, `localabstract:webview_devtools_remote_${pid.split(/\s+/)[0]}`]); } catch {}

  let p;
  try { p = await cdp(PROBE); } catch (e) { p = { error: e.message }; }
  if (!p.nix && p.path && !p.path.startsWith('/play')) {
    st.offPlaySince ||= now;
    if (now - st.offPlaySince > 90_000) {
      await act('(location.href = "https://opensro.online/play", "navigating")', 'return the page to /play');
      notify('play', 'The game page had left the game (' + p.path + '); I opened the game again.', 10 * 60_000);
      st.offPlaySince = 0;
    }
    return;
  }
  if (p.noPage || p.error || !p.nix) {
    st.noPageSince ||= now;
    const mins = (now - st.noPageSince) / 60_000;
    log(`no game page (${p.error || (p.noPage ? 'no page' : 'NIX not loaded')}) for ${mins.toFixed(1)} min`);
    if (mins > 10 && now - st.lastRestartAppAt > 30 * 60_000) {
      st.lastRestartAppAt = now;
      adb(['shell', 'am', 'force-stop', PKG]); adb(['shell', 'am', 'start', '-n', ACTIVITY]);
      notify('restart', 'The game page was unresponsive for 10 minutes; I restarted OpenSRO.');
    }
    return;
  }
  st.noPageSince = 0;

  fs.appendFileSync(path.join(DIR, 'metrics.jsonl'), JSON.stringify({ t: now, ...p, warn: undefined }) + '\n');
  fs.writeFileSync(path.join(DIR, 'status.json'), JSON.stringify({ at: ts(), ...p }, null, 1));

  if (p.inWorld && p.char) st.lastChar = p.char;
  // Page left the game (e.g. landed on /account after an app restart): NIX only runs on /play.
  if (p.path && !p.path.startsWith('/play')) {
    st.offPlaySince ||= now;
    if (now - st.offPlaySince > 90_000) {
      await act('(location.href = "https://opensro.online/play", "navigating")', 'return the page to /play');
      notify('play', 'The game page had left the game (' + p.path + '); I opened the game again.', 10 * 60_000);
      st.offPlaySince = 0;
    }
    return;
  }
  st.offPlaySince = 0;
  // At character select with a known character: enter it (NIX's own enter-world command).
  if (!p.inWorld && p.phase === 'character-select' && st.lastChar) {
    st.charSelectSince ||= now;
    if (now - st.charSelectSince > 60_000) {
      await act(`SROLean.mobile.enterWorld ? SROLean.mobile.enterWorld(${JSON.stringify(st.lastChar)}) : 'no enterWorld'`, 'enter ' + st.lastChar);
      notify('enter', 'Kuter was waiting at character select; I entered the game.', 10 * 60_000);
      st.charSelectSince = 0;
      return;
    }
  } else st.charSelectSince = 0;

  if (!p.inWorld) {
    st.loggedOutSince ||= now;
    if (now - st.loggedOutSince > 10 * 60_000) notify('logout', 'Kuter has been out of the game for 10+ minutes (login screen or loading). If auto-login has no saved login yet, log in once by hand.', 60 * 60_000);
    return;
  }
  st.loggedOutSince = 0;
  const busy = p.townTrip || p.walkBack || p.travel || p.reconnect;

  // Deaths: raise the HP potion threshold when dying repeatedly.
  if (st.lastDeaths !== null && p.sess.deaths > st.lastDeaths) for (let i = st.lastDeaths; i < p.sess.deaths; i++) st.deaths.push(now);
  st.lastDeaths = p.sess.deaths;
  st.deaths = st.deaths.filter(t => now - t < 30 * 60_000);
  if (st.deaths.length >= 3 && (p.hpPotPct ?? 100) < 85) {
    const next = Math.min(85, (p.hpPotPct || 70) + 5);
    await act(`(() => { const P = SROLean.settings.profile.potion; P.hp.pct = ${next}; SROLean.settings.saveProfile(); return P.hp.pct; })()`, 'raise HP potion threshold');
    notify('deaths', `Kuter died ${st.deaths.length} times in 30 min; I raised HP potion use to ${next}%.`);
    st.deaths = [];
    return;
  }

  if (p.dead) {
    st.deadSince ||= now;
    if (now - st.deadSince > 5 * 60_000) notify('dead', 'Kuter has been dead for 5+ minutes and NIX has not revived. Check resurrection scrolls / town revive.', 30 * 60_000);
    return;
  }
  st.deadSince = 0;

  // Buff-gear review left pending.
  if (p.gearReview) {
    st.gearSince ||= now;
    if (now - st.gearSince > 2 * 60_000) {
      await act('SROLean.mobile.restoreGear()', 'restore combat gear');
      notify('gear', 'A buff weapon swap was stuck in review; I restored the combat gear.', 10 * 60_000);
      st.gearSince = 0;
      return;
    }
  } else st.gearSince = 0;

  // Not running although the player's last choice was Start (NIX's own retry should handle it first).
  if (!p.running && !busy && p.intentOn !== false) {
    st.notRunningSince ||= now;
    if (now - st.notRunningSince > 5 * 60_000) {
      await act('SROLean.mobile.running() ? "already running" : SROLean.mobile.toggle()', 'start bot');
      notify('start', `The bot had been idle for 5+ minutes (${p.state}); I started it again.`, 15 * 60_000);
      st.notRunningSince = 0;
      return;
    }
  } else st.notRunningSince = 0;

  // Stuck travelling: walking/teleporting/town for 20+ minutes without any progress is a stall too
  // (seen live: a stale Travel kept NIX "walking to the teleporter" while standing at the spot).
  const key = [p.sess.kills, p.sess.xp, p.gold, p.sess.items].join('|');
  if (busy && key === st.busyKey) {
    st.busySince ||= now;
    if (now - st.busySince > 20 * 60_000) {
      st.busyStalls = (st.busyStalls || []).filter(t => now - t < 60 * 60_000); st.busyStalls.push(now);
      if (st.busyStalls.length >= 2) {
        await act('(() => { SROLean.travel.cancel(); SROLean.walkBack.cancel && SROLean.walkBack.cancel(); const T = SROLean.town; if (!T.trip) T.begin(); return T.trip ? T.trip.phase : T.message; })()', 'town trip after long stuck travel');
        notify('travel', `Kuter was stuck travelling for 20+ minutes again (${p.state}); I sent it to town to reset.`);
      } else {
        await act('(() => { SROLean.travel.cancel(); SROLean.walkBack.start(true); return SROLean.walkBack.active ? "walking" : "not walking"; })()', 'restart walk after long stuck travel');
        notify('travel', `Kuter was stuck travelling for 20+ minutes (${p.state}); I restarted the walk to the spot.`);
      }
      st.busySince = 0;
      return;
    }
  } else { st.busySince = busy ? now : 0; st.busyKey = key; }

  // Stalled: running but no progress (kills / XP / gold / items) for 12 minutes.
  if (key !== st.lastProgressKey || busy || !p.running) { st.lastProgressKey = key; st.lastProgressAt = now; }
  else if (now - st.lastProgressAt > 12 * 60_000) {
    st.stalls = st.stalls.filter(t => now - t < 60 * 60_000); st.stalls.push(now);
    if (st.stalls.length >= 3) {
      await act('(() => { const T = SROLean.town; if (!T.trip) T.begin(); return T.trip ? T.trip.phase : T.message; })()', 'town trip after repeated stalls');
      notify('stall', 'Kuter made no progress three times this hour; I sent it on a town trip to reset. I will review the spot.');
    } else {
      await act('(() => { SROLean.walkBack.start(true); return SROLean.walkBack.active; })()', 'return & hunt after stall');
      notify('stall', `No kills, XP or gold for 12 minutes (${p.state}); I sent Kuter back to the hunting spot.`, 15 * 60_000);
    }
    st.lastProgressAt = now;
    return;
  }

  // Hourly report from net gold (includes sales and purchases).
  if (now - st.lastHourlyAt > 60 * 60_000) {
    const rows = fs.readFileSync(path.join(DIR, 'metrics.jsonl'), 'utf8').trim().split('\n').map(l => { try { return JSON.parse(l); } catch { return null; } }).filter(Boolean);
    const hourAgo = rows.find(r => r.t >= now - 61 * 60_000 && r.inWorld);
    if (st.lastHourlyAt && hourAgo) {
      const dGold = BigInt(p.gold || '0') - BigInt(hourAgo.gold || '0');
      const dKills = p.sess.kills >= hourAgo.sess.kills ? p.sess.kills - hourAgo.sess.kills : p.sess.kills;
      notify('hourly', `Last hour: gold ${dGold >= 0n ? '+' : ''}${(Number(dGold) / 1e6).toFixed(2)}M (net), kills +${dKills}, level ${p.level}, deaths ${st.deaths.length}. Now: ${p.state}.`);
    }
    st.lastHourlyAt = now;
  }
}

async function main() {
  log('manager started' + (ONCE ? ' (once)' : ''));
  do {
    try { await tick(); } catch (e) { log('tick error: ' + e.message); }
    save();
    if (!ONCE) await new Promise(r => setTimeout(r, TICK_MS));
  } while (!ONCE);
}
main();
