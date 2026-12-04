// CI (r8-check): calls every native plugin the page uses, through the app's own web view, on the R8-shrunk build.
// R8 can rename or drop a plugin method that Capacitor finds by name; such a call then never answers (or answers
// "not implemented"), while a working one resolves or rejects with the plugin's own message. Usage:
//   node r8-probe.mjs <devtools port>   (the port is forwarded to the web view's devtools socket by r8-check.sh)
const port = process.argv[2] || '9222';

const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
const page = targets.find(t => t.type === 'page' && t.webSocketDebuggerUrl);
if (!page) { console.log('::error::no web view page to probe'); process.exit(1); }

const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((ok, bad) => { ws.onopen = ok; ws.onerror = bad; });
let seq = 0; const waiting = new Map();
ws.onmessage = e => { const m = JSON.parse(e.data); if (waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id); } };
const send = (method, params) => new Promise(ok => { const id = ++seq; waiting.set(id, ok); ws.send(JSON.stringify({ id, method, params })); });

// [plugin, method, options]: harmless calls that always answer on a working build
const calls = [
  ['Filesystem', 'mkdir', { path: 'r8probe', directory: 'DATA', recursive: true }],
  ['Filesystem', 'writeFile', { path: 'r8probe/a.txt', data: 'r8', directory: 'DATA', encoding: 'utf8' }],
  ['Filesystem', 'readFile', { path: 'r8probe/a.txt', directory: 'DATA', encoding: 'utf8' }],
  ['Filesystem', 'getUri', { path: 'r8probe/a.txt', directory: 'DATA' }],
  ['Filesystem', 'rmdir', { path: 'r8probe', directory: 'DATA', recursive: true }],
  ['FileTransfer', 'downloadFile', { url: 'http://127.0.0.1:9/none.mp3', path: '/data/local/tmp/none.mp3' }],
  ['LocalNotifications', 'checkPermissions', {}],
  ['LocalNotifications', 'createChannel', { id: 'r8probe', name: 'r8probe', importance: 2 }],
  ['LocalNotifications', 'getPending', {}],
  ['LocalNotifications', 'cancel', { notifications: [{ id: 987654 }] }],
  ['LocalNotifications', 'removeAllListeners', {}],
  ['Share', 'canShare', {}],
  ['Display', 'fast', { on: true }],
  ['Playback', 'insets', {}],
  ['Playback', 'volKeys', { on: false }],
  ['Playback', 'ack', { n: 0 }],
  ['Widget', 'take', {}],
  ['Speech', 'reset', {}],
  ['Speech', 'bias', { words: [] }],
  ['Audio', 'rate', { rate: 1 }],
  ['Audio', 'pause', {}],
  ['Audio', 'stop', {}],
];

const expr = `(async () => {
  const C = window.Capacitor, out = [];
  if (!C || !C.nativePromise) return [{ call: 'Capacitor', ok: false, why: 'no Capacitor bridge in the page' }];
  for (const [pl, m, o] of ${JSON.stringify(calls)}) {
    const t = new Promise(r => setTimeout(() => r({ timeout: true }), 8000));
    const r = await Promise.race([C.nativePromise(pl, m, o).then(v => ({ v }), e => ({ e: String(e && (e.message || e)) })), t]);
    const bad = r.timeout ? 'no answer in 8 s' : (r.e && /not implemented|unable to find|no method/i.test(r.e) ? r.e : '');
    out.push({ call: pl + '.' + m, ok: !bad, why: bad || r.e || 'resolved' });
  }
  return out;
})()`;

const res = await send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true, timeout: 300000 });
ws.close();
const rows = res.result && res.result.result && res.result.result.value;
if (!Array.isArray(rows)) { console.log('::error::the probe did not run:', JSON.stringify(res).slice(0, 500)); process.exit(1); }
let failed = 0;
for (const r of rows) { console.log(`${r.ok ? 'ok  ' : 'FAIL'} ${r.call}: ${r.why}`); if (!r.ok) failed++; }
if (failed) { console.log(`::error::${failed} native plugin call(s) did not work on the shrunk build`); process.exit(1); }
console.log(`all ${rows.length} native plugin calls answered`);
