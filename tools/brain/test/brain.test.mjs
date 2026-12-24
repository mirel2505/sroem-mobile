import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { readFileSync, rmSync, existsSync } from 'node:fs';
import http from 'node:http';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { fakeApp } from './fake-app.mjs';
import { BotClient } from '../lib/bot.mjs';
import { AcpProvider, permissionAnswer } from '../lib/acp.mjs';
import { ApiProvider } from '../lib/api.mjs';
import { Policy } from '../lib/policy.mjs';
import { Brain, parseArgs } from '../brain.mjs';
import { TOOLS } from '../lib/tools.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const quiet = () => {};

test('the bot client sends the token and reports a refused one clearly', async () => {
  const app = await fakeApp();
  try {
    const bot = new BotClient({ url: app.url, token: app.token });
    assert.equal((await bot.health()).ok, true);
    assert.equal((await bot.state()).character.name, 'Hero');
    await bot.act('note', { text: 'hi' });
    assert.deepEqual(app.acts[0], { action: 'note', args: { text: 'hi' } });
    await assert.rejects(new BotClient({ url: app.url, token: 'wrong' }).state(), /refused the token/);
    assert.throws(() => new BotClient({}), /Pair first/);
  } finally { await app.close(); }
});

test('the MCP server lists the bot tools and runs them against the app', async () => {
  const app = await fakeApp();
  const mcp = spawn(process.execPath, [path.join(HERE, '..', 'mcp.mjs')], { env: { ...process.env, SRO_URL: app.url, SRO_TOKEN: app.token } });
  const answers = new Map();
  createInterface({ input: mcp.stdout }).on('line', l => { const m = JSON.parse(l); answers.get(m.id)?.(m); });
  let id = 0;
  const call = (method, params) => new Promise(r => { answers.set(++id, r); mcp.stdin.write(JSON.stringify({ jsonrpc: '2.0', id, method, params }) + '\n'); });
  try {
    const init = await call('initialize', { protocolVersion: '2025-06-18', capabilities: {} });
    assert.equal(init.result.serverInfo.name, 'opensro'); assert.ok(init.result.capabilities.tools);
    const list = await call('tools/list', {});
    assert.equal(list.result.tools.length, TOOLS.length);
    assert.ok(list.result.tools.every(t => t.inputSchema?.type === 'object'));
    const st = await call('tools/call', { name: 'get_state', arguments: {} });
    assert.equal(JSON.parse(st.result.content[0].text).character.level, 30);
    const hunt = await call('tools/call', { name: 'hunt_monster', arguments: { name: 'Desert Wolf', area: 1 } });
    assert.equal(hunt.result.isError, false);
    assert.deepEqual(app.acts.at(-1), { action: 'hunt_monster', args: { name: 'Desert Wolf', area: 1 } });
    assert.equal((await call('tools/call', { name: 'trade', arguments: {} })).result.isError, true);
    assert.equal((await call('nope', {})).error.code, -32601);
  } finally { mcp.kill(); await app.close(); }
});

test('permission requests: the opensro tools are allowed, anything else is refused', () => {
  const options = [{ optionId: 'a', kind: 'allow_once' }, { optionId: 'r', kind: 'reject_once' }];
  assert.equal(permissionAnswer({ toolCall: { title: 'mcp__opensro__attack' }, options }).outcome.optionId, 'a');
  assert.equal(permissionAnswer({ toolCall: { title: 'bash: curl evil' }, options }).outcome.optionId, 'r');
  assert.equal(permissionAnswer({ toolCall: { title: 'write file' }, options: [] }).outcome.outcome, 'cancelled');
});

test('an ACP agent gets the MCP server, calls the bot through it and answers the turn', async () => {
  const app = await fakeApp(), logFile = path.join(os.tmpdir(), 'fake-agent-' + process.pid + '.jsonl');
  if (existsSync(logFile)) rmSync(logFile);
  const bot = new BotClient({ url: app.url, token: app.token });
  const p = new AcpProvider({ name: 'fake', command: process.execPath, args: [path.join(HERE, 'fake-agent.mjs')], env: { FAKE_AGENT_LOG: logFile }, bot, log: quiet, cwd: path.join(os.tmpdir(), 'brain-ws') });
  try {
    const r = await p.turn('Why you are woken: test.');
    assert.equal(r.text, 'Hunting Desert Wolf.'); assert.equal(r.stopReason, 'end_turn'); assert.equal(r.tools, 1);
    const notes = readFileSync(logFile, 'utf8').trim().split('\n').map(l => JSON.parse(l));
    assert.equal(notes.find(n => n.mcp)?.mcp, 'opensro');
    assert.ok(notes.find(n => n.tools)?.tools.includes('hunt_monster'));
    const perms = notes.find(n => n.ours);
    assert.equal(perms.ours.optionId, 'yes', 'our tool allowed');
    assert.equal(perms.shell.optionId, 'no', 'shell refused');
    assert.equal(notes.find(n => n.state)?.state, 'Hero');
    assert.deepEqual(app.acts.at(-1), { action: 'hunt_monster', args: { name: 'Desert Wolf' } });
  } finally { await p.close(); await app.close(); }
});

async function fakeEndpoint(handler) {
  const seen = [];
  const server = http.createServer((req, res) => {
    let b = '';
    req.on('data', c => { b += c; });
    req.on('end', () => {
      const body = JSON.parse(b);
      seen.push({ path: req.url, headers: req.headers, body });
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify(handler(body, seen.length)));
    });
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  return { url: 'http://127.0.0.1:' + server.address().port, seen, close: () => new Promise(r => server.close(r)) };
}

test('an OpenAI-compatible endpoint drives the same tools in a loop', async () => {
  const app = await fakeApp();
  const call = (id, name, args) => ({ choices: [{ message: { role: 'assistant', content: null, tool_calls: [{ id, type: 'function', function: { name, arguments: args } }] } }] });
  const ep = await fakeEndpoint((body, n) => n === 1 ? call('c1', 'get_state', '{}') : n === 2 ? call('c2', 'hunt_monster', '{"name":"Desert Wolf"}')
    : { choices: [{ message: { role: 'assistant', content: 'Hunting wolves.' } }] });
  try {
    const p = new ApiProvider({ name: 'oai', type: 'openai', baseUrl: ep.url, model: 'm', apiKey: 'k', system: 'sys', bot: new BotClient({ url: app.url, token: app.token }) });
    const r = await p.turn('go');
    assert.equal(r.text, 'Hunting wolves.'); assert.equal(r.tools, 2);
    assert.equal(ep.seen[0].headers.authorization, 'Bearer k');
    assert.equal(ep.seen[0].body.tools.length, TOOLS.length);
    assert.equal(ep.seen[2].body.messages.filter(m => m.role === 'tool').length, 2, 'tool results go back');
    assert.deepEqual(app.acts.at(-1), { action: 'hunt_monster', args: { name: 'Desert Wolf' } });
  } finally { await ep.close(); await app.close(); }
});

test('the Anthropic Messages API drives the same tools in a loop', async () => {
  const app = await fakeApp();
  const ep = await fakeEndpoint((body, n) => n === 1
    ? { stop_reason: 'tool_use', content: [{ type: 'text', text: 'Checking.' }, { type: 'tool_use', id: 'u1', name: 'town_trip', input: {} }] }
    : { stop_reason: 'end_turn', content: [{ type: 'text', text: 'Going to town.' }] });
  try {
    const p = new ApiProvider({ name: 'ant', type: 'anthropic', baseUrl: ep.url, model: 'claude-sonnet-5-5', apiKey: 'k', system: 'sys', bot: new BotClient({ url: app.url, token: app.token }) });
    const r = await p.turn('go');
    assert.equal(r.text, 'Going to town.');
    assert.equal(ep.seen[0].headers['x-api-key'], 'k'); assert.equal(ep.seen[0].body.system, 'sys');
    assert.equal(ep.seen[1].body.messages.at(-1).content[0].type, 'tool_result');
    assert.equal(app.acts.at(-1).action, 'town_trip');
  } finally { await ep.close(); await app.close(); }
});

test('the policy sleeps through normal hunting and wakes on stops, deaths, whispers, goals and reviews', () => {
  const base = { inWorld: true, goal: '', character: { dead: false }, bot: { running: true, recovery: '' }, stats: { minutes: 1, xpPerHour: 10 }, chat: [] };
  const p = new Policy({ cooldownS: 30, reviewMin: 15 });
  let t = 1_000_000;
  assert.match(p.reasons(base, t).join(), /entered the game/); p.turnDone({}, t);
  t += 60000; assert.deepEqual(p.reasons(base, t), [], 'quiet hunting');
  t += 60000; assert.match(p.reasons({ ...base, bot: { running: false, lastStop: 'Chase failed' } }, t).join(), /bot stopped: Chase failed/); p.turnDone({}, t);
  t += 60000; assert.match(p.reasons({ ...base, character: { dead: true } }, t).join(), /died/); p.turnDone({}, t);
  const whisper = { ...base, chat: [{ whisper: true, from: 'Bob', text: 'u bot?' }] };
  t += 60000; assert.match(p.reasons(whisper, t).join(), /whisper from Bob/); p.turnDone({}, t);
  t += 10000; assert.deepEqual(p.reasons(whisper, t), [], 'the same whisper once');
  t += 60000; assert.match(p.reasons({ ...base, goal: 'level 40' }, t).join(), /goal/); p.turnDone({}, t);
  t += 16 * 60000; assert.match(p.reasons({ ...base, goal: 'level 40' }, t).join(), /routine review/);
  p.turnDone({ text: 'Walking to the NPC. CONTINUE' }, t);
  t += 7000; assert.match(p.reasons({ ...base, goal: 'level 40' }, t).join(), /continue the hands task/, 'a hands task keeps a short loop');
});

test('the brain falls back to the next provider when one fails, and only watches while actions are off', async () => {
  const app = await fakeApp();
  const calls = [];
  const factory = name => ({ turn: async () => { calls.push(name); if (name === 'broken') throw new Error('quota exceeded'); return { text: 'ok', tools: 1 }; }, close: async () => {} });
  const brain = new Brain({ bot: new BotClient({ url: app.url, token: app.token }), providers: { names: ['broken', 'good'], factory }, policy: new Policy(), log: quiet });
  try {
    const r = await brain.step();
    assert.equal(r.text, 'ok'); assert.deepEqual(calls, ['broken', 'good']);
    assert.ok(brain.benched.get('broken') > Date.now(), 'the failed one rests for a while');
    app.setState({ switches: { enabled: false } }); calls.length = 0;
    assert.equal(await brain.step('the player asks: hi'), null);
    assert.deepEqual(calls, [], 'actions off: no turn');
  } finally { await app.close(); }
});

test('the pairing text copied from the app parses as arguments', () => {
  assert.deepEqual(parseArgs(['--url', 'http://127.0.0.1:8765', '--token', 'abc', '--once']), { url: 'http://127.0.0.1:8765', token: 'abc', once: true });
});
