// Evaluate a JS expression in the app's game WebView via the DevTools protocol (adb-forwarded to :9222).
// Usage: node tools/cdp-eval.mjs '<expression>' [pageIndex|all]
const [expr, which = 'all'] = process.argv.slice(2);
const pages = (await (await fetch('http://127.0.0.1:9222/json')).json()).filter(p => p.type === 'page');
const targets = which === 'all' ? pages : [pages[Number(which)]];
for (const [i, p] of targets.entries()) {
  const ws = new WebSocket(p.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  const result = await new Promise(res => {
    ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id === 1) res(d.result); };
    ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: expr, returnByValue: true, awaitPromise: true } }));
  });
  console.log(`[page ${which === 'all' ? i : which}] ${p.id.slice(0, 8)}:`, JSON.stringify(result.result?.value ?? result.exceptionDetails?.text ?? result));
  ws.close();
}
