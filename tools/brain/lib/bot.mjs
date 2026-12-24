// The app's local control API (app/.../session/BrainServer.kt): one compact state, named actions.
export class BotClient {
  constructor({ url, token, timeoutMs = 10000 } = {}) {
    if (!url || !token) throw new Error('Pair first: --url and --token (Bot -> LLM commander -> Copy pairing in the app).');
    this.url = String(url).replace(/\/+$/, '');
    this.token = String(token);
    this.timeoutMs = timeoutMs;
  }

  async request(path, body) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), this.timeoutMs);
    try {
      const res = await fetch(this.url + path, {
        method: body === undefined ? 'GET' : 'POST',
        headers: { authorization: 'Bearer ' + this.token, ...(body === undefined ? {} : { 'content-type': 'application/json' }) },
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: ctrl.signal,
      });
      const text = await res.text();
      let data;
      try { data = JSON.parse(text); } catch { data = { ok: false, message: text.slice(0, 200) }; }
      if (res.status === 401) throw new Error('The app refused the token; copy the pairing again.');
      if (!res.ok && data?.ok !== false) data = { ok: false, message: 'HTTP ' + res.status };
      return data;
    } catch (e) {
      if (e.name === 'AbortError') throw new Error('The app did not answer within ' + this.timeoutMs / 1000 + ' s.');
      throw e;
    } finally {
      clearTimeout(timer);
    }
  }

  health() { return this.request('/v1/health'); }
  state(since = 0) { return this.request('/v1/state?since=' + (Number(since) || 0)); }
  act(action, args = {}) { return this.request('/v1/act', { action, args }); }
}
