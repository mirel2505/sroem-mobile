#!/usr/bin/env node
// MCP server (stdio, newline-delimited JSON-RPC 2.0) giving an agent the OpenSRO bot tools.
// ACP agents start it from session/new; it can also be added to any MCP client by hand:
//   SRO_URL=http://127.0.0.1:8765 SRO_TOKEN=... node mcp.mjs
import { createInterface } from 'node:readline';
import { BotClient } from './lib/bot.mjs';
import { TOOLS, runTool } from './lib/tools.mjs';

const VERSION = '2025-06-18';
let bot;
try { bot = new BotClient({ url: process.env.SRO_URL, token: process.env.SRO_TOKEN }); } catch (e) { bot = null; process.stderr.write(String(e.message) + '\n'); }
const hidden = new Set(String(process.env.SRO_HIDE_TOOLS || '').split(',').map(s => s.trim()).filter(Boolean));

const send = msg => process.stdout.write(JSON.stringify(msg) + '\n');
const reply = (id, result) => send({ jsonrpc: '2.0', id, result });
const fail = (id, code, message) => send({ jsonrpc: '2.0', id, error: { code, message } });

async function handle(msg) {
  const { id, method, params } = msg;
  if (method === 'initialize') {
    return reply(id, { protocolVersion: params?.protocolVersion || VERSION, capabilities: { tools: {} },
      serverInfo: { name: 'opensro', version: '0.1.0' },
      instructions: 'Tools that read and drive a Silkroad (OpenSRO) character through its bot. Prefer commander tools; the bot handles combat.' });
  }
  if (method === 'ping') return reply(id, {});
  if (method === 'tools/list') return reply(id, { tools: TOOLS.filter(t => !hidden.has(t.name)).map(({ name, description, inputSchema }) => ({ name, description, inputSchema })) });
  if (method === 'tools/call') {
    const name = params?.name;
    if (!TOOLS.some(t => t.name === name) || hidden.has(name)) return reply(id, { content: [{ type: 'text', text: 'Unknown tool ' + name }], isError: true });
    if (!bot) return reply(id, { content: [{ type: 'text', text: 'Not paired with the app (SRO_URL / SRO_TOKEN).' }], isError: true });
    try {
      const result = await runTool(bot, name, params?.arguments || {});
      return reply(id, { content: [{ type: 'text', text: JSON.stringify(result) }], isError: result?.ok === false });
    } catch (e) {
      return reply(id, { content: [{ type: 'text', text: 'Error: ' + e.message }], isError: true });
    }
  }
  if (id !== undefined && id !== null) return fail(id, -32601, 'Method not found: ' + method);
}

const rl = createInterface({ input: process.stdin });
rl.on('line', line => {
  if (!line.trim()) return;
  let msg;
  try { msg = JSON.parse(line); } catch { return fail(null, -32700, 'Parse error'); }
  handle(msg).catch(e => msg?.id !== undefined && fail(msg.id, -32603, e.message));
});
