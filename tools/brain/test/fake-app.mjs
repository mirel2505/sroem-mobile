// A stand-in for the app's control API (BrainServer.kt) with a scripted bot state.
import http from 'node:http';

export async function fakeApp({ token = 'secret-token', state = {} } = {}) {
  const acts = [];
  let current = {
    ok: true, version: 1, inWorld: true, switches: { enabled: true, hands: false, chat: false }, goal: '',
    character: { name: 'Hero', level: 30, hpPct: 100, mpPct: 100, dead: false },
    bot: { running: true, state: 'Hunting', recovery: '', lastStop: '' },
    stats: { minutes: 5, kills: 3, xpPerHour: 1000 }, chat: [], feed: [], feedSeq: 0, ...state,
  };
  const server = http.createServer((req, res) => {
    const send = (code, body) => { res.writeHead(code, { 'content-type': 'application/json' }); res.end(JSON.stringify(body)); };
    if (req.headers.authorization !== 'Bearer ' + token) return send(401, { ok: false, message: 'Missing or wrong token' });
    let body = '';
    req.on('data', c => { body += c; });
    req.on('end', () => {
      const url = new URL(req.url, 'http://x');
      if (url.pathname === '/v1/health') return send(200, { ok: true, app: 'opensro-mobile', bot: true });
      if (url.pathname === '/v1/state') return send(200, current);
      if (url.pathname === '/v1/act' && req.method === 'POST') {
        const { action, args } = JSON.parse(body || '{}');
        acts.push({ action, args });
        return send(200, { ok: true, message: 'done: ' + action });
      }
      send(404, { ok: false, message: 'Unknown endpoint' });
    });
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  return {
    url: 'http://127.0.0.1:' + server.address().port, token, acts,
    setState: s => { current = { ...current, ...s }; },
    close: () => new Promise(r => server.close(r)),
  };
}
