#!/usr/bin/env node
// opensro-brain: an LLM commander for the OpenSRO mobile bot.
//
//   node brain.mjs --url http://127.0.0.1:8765 --token TOKEN --provider claude,codex,opencode
//   node brain.mjs ... --once                      one turn now, then exit
//   node brain.mjs ... --ask "farm wolves near Hotan"   one instruction, then keep commanding
//   node brain.mjs ... --check                     test the pairing and print the state
//
// Providers are tried in order; one that fails (quota, crash, timeout) is skipped for 10 minutes and the next is used.
import { readFileSync, existsSync, mkdirSync, appendFileSync } from 'node:fs';
import { homedir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { BotClient } from './lib/bot.mjs';
import { Policy } from './lib/policy.mjs';
import { SYSTEM, turnPrompt } from './lib/prompt.mjs';
import { makeProvider } from './lib/providers.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));

export function parseArgs(argv) {
  const out = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (!a.startsWith('--')) continue;
    const key = a.slice(2), next = argv[i + 1];
    if (next === undefined || next.startsWith('--')) out[key] = true; else { out[key] = next; i++; }
  }
  return out;
}

function loadConfig(file) {
  const candidates = [file, path.join(process.cwd(), 'brain.config.json'), path.join(homedir(), '.config', 'opensro-brain', 'config.json')].filter(Boolean);
  for (const f of candidates) if (existsSync(f)) return { ...JSON.parse(readFileSync(f, 'utf8')), _file: f };
  return {};
}

export function makeLogger(level = 'info', file) {
  const rank = { debug: 0, info: 1, warn: 2, error: 3 };
  if (file) mkdirSync(path.dirname(file), { recursive: true });
  return (lvl, msg, extra) => {
    const line = `${new Date().toISOString().slice(11, 19)} ${lvl.toUpperCase().padEnd(5)} ${msg}`;
    if (rank[lvl] >= rank[level]) console.log(line);
    if (file) appendFileSync(file, JSON.stringify({ at: Date.now(), level: lvl, msg, ...(extra || {}) }) + '\n');
  };
}

export class Brain {
  constructor({ bot, providers, policy, log, goal, sleep = ms => new Promise(r => setTimeout(r, ms)) }) {
    Object.assign(this, { bot, names: providers.names, factory: providers.factory, policy, log, goal, sleep });
    this.active = new Map(); this.benched = new Map(); this.feedSeq = 0; this.stopped = false;
  }

  provider() {
    for (const name of this.names) {
      if ((this.benched.get(name) || 0) > Date.now()) continue;
      if (!this.active.has(name)) {
        try { this.active.set(name, this.factory(name)); } catch (e) { this.bench(name, e); continue; }
      }
      return [name, this.active.get(name)];
    }
    return [null, null];
  }

  bench(name, error) {
    this.log('warn', `provider ${name} failed: ${error.message}; trying the next one for 10 minutes`);
    this.benched.set(name, Date.now() + 10 * 60000);
    const p = this.active.get(name); this.active.delete(name); p?.close?.().catch?.(() => {});
  }

  async turn(reasons, state) {
    for (let tries = 0; tries < this.names.length; tries++) {
      const [name, p] = this.provider();
      if (!p) { this.log('error', 'no provider available; waiting'); return null; }
      const started = Date.now();
      try {
        this.log('info', `[${name}] woken: ${reasons.join('; ')}`);
        const result = await p.turn(turnPrompt(state, reasons, this.goal));
        this.log('info', `[${name}] ${result.text || '(no answer)'} — ${result.tools} tool calls, ${Math.round((Date.now() - started) / 1000)} s`, { provider: name, reasons, result });
        return result;
      } catch (e) { this.bench(name, e); }
    }
    return null;
  }

  async step(extraReason) {
    const state = await this.bot.state(this.feedSeq);
    if (state?.ok === false) { this.log('warn', 'app: ' + state.message); return null; }
    this.feedSeq = state.feedSeq ?? this.feedSeq;
    const reasons = this.policy.reasons(state);
    if (extraReason) reasons.unshift(extraReason);
    if (!reasons.length) return null;
    if (!state.switches?.enabled) { this.log('info', 'woken (' + reasons.join('; ') + ') but Allow actions is off in the app; watching only'); this.policy.turnDone({}); return null; }
    const result = await this.turn(reasons, state);
    this.policy.turnDone(result || {});
    return result;
  }

  async run({ intervalMs = 4000, ask } = {}) {
    let extra = ask ? 'the player asks: ' + ask : null;
    while (!this.stopped) {
      try { await this.step(extra); extra = null; } catch (e) { this.log('warn', e.message); }
      await this.sleep(intervalMs);
    }
  }

  async close() { this.stopped = true; for (const p of this.active.values()) await p.close?.().catch?.(() => {}); }
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help || args.h) { console.log(readFileSync(path.join(HERE, 'README.md'), 'utf8')); return; }
  const config = loadConfig(args.config);
  const log = makeLogger(args.verbose ? 'debug' : config.logLevel || 'info', args.log === false ? null : args.log || config.logFile || path.join(HERE, 'logs', 'brain.jsonl'));
  const bot = new BotClient({ url: args.url || config.url || process.env.SRO_URL, token: args.token || config.token || process.env.SRO_TOKEN });
  const health = await bot.health().catch(e => ({ ok: false, message: e.message }));
  if (!health.ok) throw new Error('Cannot reach the app: ' + (health.message || 'no answer') + '. Turn on Bot -> LLM commander -> Control API.');
  if (!health.bot) log('warn', 'The app answers, but the game page has no NIX bot yet (still loading?).');
  if (args.check) { console.log(JSON.stringify(await bot.state(), null, 2)); return; }
  const names = String(args.provider || config.provider || 'claude,codex,opencode').split(',').map(s => s.trim()).filter(Boolean);
  const system = config.system || SYSTEM;
  const brain = new Brain({ bot, log, goal: args.goal || config.goal, policy: new Policy(config.policy),
    providers: { names, factory: name => makeProvider(name, config, { bot, log, system }) } });
  const shutdown = async () => { log('info', 'shutting down'); await brain.close(); process.exit(0); };
  process.on('SIGINT', shutdown); process.on('SIGTERM', shutdown);
  log('info', `paired with ${bot.url}; providers: ${names.join(' > ')}`);
  if (args.once) { await brain.step(args.ask ? 'the player asks: ' + args.ask : 'manual check'); await brain.close(); return; }
  await brain.run({ intervalMs: Number(config.pollMs) || 4000, ask: typeof args.ask === 'string' ? args.ask : null });
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch(e => { console.error('opensro-brain: ' + e.message); process.exit(1); });
}
