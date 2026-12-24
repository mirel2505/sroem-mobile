// ACP provider: runs any Agent Client Protocol agent (Claude Code, Codex, opencode, Gemini CLI, ...) as the commander.
// The agent gets the opensro MCP server (mcp.mjs) in session/new and works in a scratch folder. Permission requests are
// granted only for the opensro tools; anything else (shell, file edits, web) is refused, so an agent cannot wander off.
import { spawn } from 'node:child_process';
import { Readable, Writable } from 'node:stream';
import { mkdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import * as acp from '@agentclientprotocol/sdk';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const MCP = path.join(HERE, '..', 'mcp.mjs');

export function isOurTool(toolCall) {
  const text = JSON.stringify(toolCall || {}).toLowerCase();
  return text.includes('opensro');
}

// The option to answer a permission request with: allow for our tools, refuse otherwise.
export function permissionAnswer(params) {
  const options = params?.options || [];
  const want = isOurTool(params?.toolCall) ? ['allow_always', 'allow_once'] : ['reject_once', 'reject_always'];
  for (const kind of want) {
    const option = options.find(o => o.kind === kind);
    if (option) return { outcome: { outcome: 'selected', optionId: option.optionId } };
  }
  return { outcome: { outcome: 'cancelled' } };
}

export class AcpProvider {
  constructor({ name, command, args = [], env = {}, cwd, bot, log = () => {}, timeoutMs = 240000 }) {
    Object.assign(this, { name, command, args, env, bot, log, timeoutMs });
    this.cwd = cwd || path.join(HERE, '..', 'workspace');
    this.session = null; this.proc = null; this.closed = null;
  }

  async start() {
    mkdirSync(this.cwd, { recursive: true });
    this.proc = spawn(this.command, this.args, { cwd: this.cwd, env: { ...process.env, ...this.env }, stdio: ['pipe', 'pipe', 'pipe'] });
    this.proc.stderr.on('data', d => this.log('debug', `[${this.name}] ${String(d).trim().slice(0, 300)}`));
    const exited = new Promise((_, reject) => this.proc.once('exit', code => reject(new Error(`${this.name} exited (${code})`))));
    exited.catch(() => {});
    this.exited = exited;
    const stream = acp.ndJsonStream(Writable.toWeb(this.proc.stdin), Readable.toWeb(this.proc.stdout));
    const app = acp.client({ name: 'opensro-brain' })
      .onRequest('session/request_permission', ({ params }) => {
        const answer = permissionAnswer(params);
        this.log(answer.outcome.outcome === 'selected' && isOurTool(params?.toolCall) ? 'debug' : 'warn',
          `[${this.name}] permission ${isOurTool(params?.toolCall) ? 'granted' : 'refused'}: ${params?.toolCall?.title || params?.toolCall?.toolCallId}`);
        return answer;
      })
      .onRequest('fs/read_text_file', () => { throw new acp.RequestError(-32603, 'No file access in the OpenSRO brain.'); })
      .onRequest('fs/write_text_file', () => { throw new acp.RequestError(-32603, 'No file access in the OpenSRO brain.'); });
    let ready;
    const opened = new Promise((resolve, reject) => { ready = { resolve, reject }; });
    // connectWith keeps the connection for as long as the callback runs; the callback parks until close().
    this.closed = app.connectWith(stream, async ctx => {
      try {
        await ctx.request('initialize', { protocolVersion: acp.PROTOCOL_VERSION, clientCapabilities: { fs: { readTextFile: false, writeTextFile: false }, terminal: false } });
        const env = [{ name: 'SRO_URL', value: this.bot.url }, { name: 'SRO_TOKEN', value: this.bot.token }];
        this.session = await ctx.buildSession({ cwd: this.cwd, mcpServers: [{ name: 'opensro', command: process.execPath, args: [MCP], env }] }).start();
        ready.resolve();
      } catch (e) { ready.reject(e); return; }
      await new Promise(resolve => { this.stop = resolve; });
    }).catch(e => ready.reject(e));
    await Promise.race([opened, this.exited, timeout(60000, `${this.name} did not start within 60 s`)]);
    this.log('info', `[${this.name}] ACP session ready.`);
  }

  // One turn: the prompt goes in, the agent calls tools, the final text comes out.
  async turn(text) {
    if (!this.session) await this.start();
    const session = this.session;
    const run = (async () => {
      const done = session.prompt(text);
      let out = '', tools = 0, stopReason = '';
      for (;;) {
        const msg = await session.nextUpdate();
        if (msg.kind === 'stop') { stopReason = msg.stopReason; break; }
        const u = msg.update;
        if (u?.sessionUpdate === 'agent_message_chunk' && u.content?.type === 'text') out += u.content.text;
        else if (u?.sessionUpdate === 'tool_call') { tools++; this.log('debug', `[${this.name}] tool: ${u.title || u.toolCallId}`); }
      }
      await done;
      return { text: out.trim(), tools, stopReason };
    })();
    return Promise.race([run, this.exited, timeout(this.timeoutMs, `${this.name} turn timed out`)]);
  }

  async close() {
    try { this.session?.dispose(); } catch {}
    this.stop?.();
    try { this.proc?.kill(); } catch {}
    this.session = null;
  }
}

function timeout(ms, message) { return new Promise((_, reject) => { const t = setTimeout(() => reject(new Error(message)), ms); t.unref?.(); }); }
