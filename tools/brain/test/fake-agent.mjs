#!/usr/bin/env node
// A minimal ACP agent speaking raw newline-delimited JSON-RPC (no SDK), to check the brain's client end to end:
// it starts the MCP server it is given in session/new, calls tools through it, asks for permissions and answers.
import { createInterface } from 'node:readline';
import { spawn } from 'node:child_process';
import { appendFileSync } from 'node:fs';

const record = process.env.FAKE_AGENT_LOG;
const note = obj => record && appendFileSync(record, JSON.stringify(obj) + '\n');
let nextId = 1000, mcp = null, mcpId = 1;
const waiting = new Map(), mcpWaiting = new Map();
const send = m => process.stdout.write(JSON.stringify(m) + '\n');
const ask = (method, params) => new Promise(r => { const id = nextId++; waiting.set(id, r); send({ jsonrpc: '2.0', id, method, params }); });
const mcpCall = (method, params) => new Promise(r => { const id = mcpId++; mcpWaiting.set(id, r); mcp.stdin.write(JSON.stringify({ jsonrpc: '2.0', id, method, params }) + '\n'); });
const options = [{ optionId: 'yes', name: 'Allow', kind: 'allow_once' }, { optionId: 'no', name: 'Reject', kind: 'reject_once' }];

createInterface({ input: process.stdin }).on('line', async line => {
  const m = JSON.parse(line);
  if (m.id !== undefined && !m.method) { waiting.get(m.id)?.(m.result ?? m.error); waiting.delete(m.id); return; }
  if (m.method === 'initialize') return send({ jsonrpc: '2.0', id: m.id, result: { protocolVersion: m.params.protocolVersion, agentCapabilities: {}, authMethods: [] } });
  if (m.method === 'session/new') {
    const s = m.params.mcpServers[0];
    note({ mcp: s.name, cwd: m.params.cwd });
    mcp = spawn(s.command, s.args, { env: { ...process.env, ...Object.fromEntries(s.env.map(e => [e.name, e.value])) }, stdio: ['pipe', 'pipe', 'inherit'] });
    createInterface({ input: mcp.stdout }).on('line', l => { const r = JSON.parse(l); mcpWaiting.get(r.id)?.(r.result ?? r.error); mcpWaiting.delete(r.id); });
    await mcpCall('initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'fake', version: '1' } });
    return send({ jsonrpc: '2.0', id: m.id, result: { sessionId: 'S1' } });
  }
  if (m.method === 'session/prompt') {
    const sid = m.params.sessionId;
    note({ prompt: m.params.prompt.map(p => p.text).join('') });
    const tools = await mcpCall('tools/list', {});
    note({ tools: tools.tools.map(t => t.name) });
    const ours = await ask('session/request_permission', { sessionId: sid, toolCall: { toolCallId: 't1', title: 'mcp__opensro__hunt_monster' }, options });
    const shell = await ask('session/request_permission', { sessionId: sid, toolCall: { toolCallId: 't2', title: 'Run rm -rf /', kind: 'execute' }, options });
    note({ ours: ours.outcome, shell: shell.outcome });
    send({ jsonrpc: '2.0', method: 'session/update', params: { sessionId: sid, update: { sessionUpdate: 'tool_call', toolCallId: 't1', title: 'hunt_monster', status: 'pending' } } });
    const state = await mcpCall('tools/call', { name: 'get_state', arguments: {} });
    const hunt = await mcpCall('tools/call', { name: 'hunt_monster', arguments: { name: 'Desert Wolf' } });
    note({ state: JSON.parse(state.content[0].text).character?.name, hunt: hunt.content[0].text });
    send({ jsonrpc: '2.0', method: 'session/update', params: { sessionId: sid, update: { sessionUpdate: 'agent_message_chunk', content: { type: 'text', text: 'Hunting Desert Wolf.' } } } });
    return send({ jsonrpc: '2.0', id: m.id, result: { stopReason: 'end_turn' } });
  }
  if (m.id !== undefined) send({ jsonrpc: '2.0', id: m.id, error: { code: -32601, message: 'nope' } });
});
