// Raw endpoint providers: an OpenAI-compatible /chat/completions endpoint (OpenAI, OpenRouter, DeepSeek, Groq, Ollama,
// LM Studio, ...) or the Anthropic Messages API. Same tools as the MCP server, run directly against the bot.
// Memory: the last few turns are kept; older ones are dropped.
import { TOOLS, runTool } from './tools.mjs';

const MAX_STEPS = 12, KEEP_TURNS = 6;
const clip = (s, n = 6000) => (s.length > n ? s.slice(0, n) + '…' : s);

export class ApiProvider {
  constructor({ name, type, baseUrl, model, apiKey, apiKeyEnv, system, bot, log = () => {}, maxTokens = 1500, timeoutMs = 120000, extraHeaders = {} }) {
    Object.assign(this, { name, type, model, system, bot, log, maxTokens, timeoutMs, extraHeaders });
    this.baseUrl = String(baseUrl || (type === 'anthropic' ? 'https://api.anthropic.com/v1' : 'https://api.openai.com/v1')).replace(/\/+$/, '');
    this.apiKey = apiKey || (apiKeyEnv ? process.env[apiKeyEnv] : '') || '';
    if (!this.model) throw new Error(`${name}: set "model" in the config.`);
    if (!this.apiKey && !/localhost|127\.0\.0\.1/.test(this.baseUrl)) throw new Error(`${name}: no API key (set ${apiKeyEnv || 'apiKey'}).`);
    this.turns = [];
  }

  async start() {}
  async close() {}

  async post(path, body, headers) {
    const ctrl = new AbortController(), t = setTimeout(() => ctrl.abort(), this.timeoutMs);
    try {
      const res = await fetch(this.baseUrl + path, { method: 'POST', headers: { 'content-type': 'application/json', ...headers, ...this.extraHeaders }, body: JSON.stringify(body), signal: ctrl.signal });
      const text = await res.text();
      if (!res.ok) { const e = new Error(`${this.name}: HTTP ${res.status} ${clip(text, 300)}`); e.status = res.status; throw e; }
      return JSON.parse(text);
    } finally { clearTimeout(t); }
  }

  async turn(text) {
    return this.type === 'anthropic' ? this.anthropicTurn(text) : this.openaiTurn(text);
  }

  remember(messages) { this.turns.push(messages); while (this.turns.length > KEEP_TURNS) this.turns.shift(); }

  async openaiTurn(text) {
    const tools = TOOLS.map(t => ({ type: 'function', function: { name: t.name, description: t.description, parameters: t.inputSchema } }));
    const fresh = [{ role: 'user', content: text }];
    let calls = 0;
    for (let step = 0; step < MAX_STEPS; step++) {
      const messages = [{ role: 'system', content: this.system }, ...this.turns.flat(), ...fresh];
      const data = await this.post('/chat/completions', { model: this.model, messages, tools, tool_choice: 'auto', max_tokens: this.maxTokens },
        this.apiKey ? { authorization: 'Bearer ' + this.apiKey } : {});
      const msg = data.choices?.[0]?.message;
      if (!msg) throw new Error(`${this.name}: empty answer`);
      fresh.push({ role: 'assistant', content: msg.content ?? '', ...(msg.tool_calls?.length ? { tool_calls: msg.tool_calls } : {}) });
      if (!msg.tool_calls?.length) { this.remember(fresh); return { text: String(msg.content || '').trim(), tools: calls, stopReason: 'end_turn' }; }
      for (const call of msg.tool_calls) {
        calls++;
        let args = {};
        try { args = JSON.parse(call.function?.arguments || '{}'); } catch {}
        const result = await runTool(this.bot, call.function?.name, args).catch(e => ({ ok: false, message: e.message }));
        this.log('debug', `[${this.name}] tool ${call.function?.name} -> ${result?.message || 'state'}`);
        fresh.push({ role: 'tool', tool_call_id: call.id, content: clip(JSON.stringify(result)) });
      }
    }
    this.remember(fresh);
    return { text: '(stopped after ' + MAX_STEPS + ' steps)', tools: calls, stopReason: 'max_turn_requests' };
  }

  async anthropicTurn(text) {
    const tools = TOOLS.map(t => ({ name: t.name, description: t.description, input_schema: t.inputSchema }));
    const fresh = [{ role: 'user', content: text }];
    let calls = 0;
    for (let step = 0; step < MAX_STEPS; step++) {
      const data = await this.post('/messages', { model: this.model, system: this.system, max_tokens: this.maxTokens, tools, messages: [...this.turns.flat(), ...fresh] },
        { 'x-api-key': this.apiKey, 'anthropic-version': '2023-06-01' });
      const content = data.content || [];
      fresh.push({ role: 'assistant', content });
      const uses = content.filter(c => c.type === 'tool_use');
      if (!uses.length || data.stop_reason !== 'tool_use') {
        this.remember(fresh);
        return { text: content.filter(c => c.type === 'text').map(c => c.text).join('').trim(), tools: calls, stopReason: data.stop_reason || 'end_turn' };
      }
      const results = [];
      for (const use of uses) {
        calls++;
        const result = await runTool(this.bot, use.name, use.input || {}).catch(e => ({ ok: false, message: e.message }));
        this.log('debug', `[${this.name}] tool ${use.name} -> ${result?.message || 'state'}`);
        results.push({ type: 'tool_result', tool_use_id: use.id, content: clip(JSON.stringify(result)), is_error: result?.ok === false });
      }
      fresh.push({ role: 'user', content: results });
    }
    this.remember(fresh);
    return { text: '(stopped after ' + MAX_STEPS + ' steps)', tools: calls, stopReason: 'max_turn_requests' };
  }
}
