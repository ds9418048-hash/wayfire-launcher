'use strict';
// Самопроверка сервера друзей: node server/test.js
const assert = require('assert');
const { createServer } = require('./signal');

async function client(base, nick, sid) {
  const ev = [];
  const ac = new AbortController();
  const r = await fetch(base + '/v1/stream?nick=' + nick + '&sid=' + sid, { signal: ac.signal });
  if (r.status !== 200) return { status: r.status, ev };
  const dec = new TextDecoder(); let buf = '', key = '';
  (async () => {
    for await (const chunk of r.body) {
      buf += dec.decode(chunk, { stream: true });
      let i; while ((i = buf.indexOf('\n\n')) >= 0) {
        const f = buf.slice(0, i); buf = buf.slice(i + 2);
        const m = /^event: (\w+)\ndata: (.*)$/s.exec(f);
        if (m) { const d = JSON.parse(m[2]); if (m[1] === 'hello') key = d.key; ev.push({ e: m[1], d }); }
      }
    }
  })().catch(() => {});
  while (!key) await new Promise(r => setTimeout(r, 10));
  const post = async (path, body) => { const x = await fetch(base + path, { method: 'POST', body: JSON.stringify({ from: nick, key, ...body }) }); return { status: x.status, json: await x.json() }; };
  return { status: 200, ev, key, post, abort: () => ac.abort() };
}
const wait = async (f, what) => { for (let i = 0; i < 100; i++) { if (f()) return; await new Promise(r => setTimeout(r, 20)); } throw new Error('не дождались: ' + what); };

(async () => {
  const srv = createServer(); await new Promise(r => srv.listen(0, r));
  const base = 'http://127.0.0.1:' + srv.address().port;

  const a = await client(base, 'Alice_1', 'sidA');
  // заявка тому, кто не в сети: ждёт в очереди
  assert.strictEqual((await a.post('/v1/send', { to: 'Bob_22', type: 'friend' })).json.queued, true);
  assert.strictEqual((await a.post('/v1/send', { to: 'Bob_22', type: 'chat', data: { t: 'привет' } })).status, 404); // чат офлайн не копим
  assert.strictEqual((await a.post('/v1/send', { to: 'Bad Nick', type: 'friend' })).status, 404);

  const b = await client(base, 'Bob_22', 'sidB');
  await wait(() => b.ev.some(x => x.e === 'msg' && x.d.type === 'friend' && x.d.from === 'Alice_1'), 'заявка дошла после входа');

  // статус «в сети» приходит тому, кто следит
  const w = await a.post('/v1/watch', { nicks: ['Bob_22', 'Carol_3'] });
  assert.deepStrictEqual(w.json.presence.map(p => p.online), [true, false]);
  const c = await client(base, 'Carol_3', 'sidC');
  await wait(() => a.ev.some(x => x.e === 'presence' && x.d.nick === 'Carol_3' && x.d.online), 'Carol в сети');
  await c.abort();
  await wait(() => a.ev.some(x => x.e === 'presence' && x.d.nick === 'Carol_3' && !x.d.online), 'Carol вышла');

  // принять, чат, приглашение
  await b.post('/v1/send', { to: 'Alice_1', type: 'friend-ok' });
  await wait(() => a.ev.some(x => x.d.type === 'friend-ok'), 'friend-ok');
  await b.post('/v1/send', { to: 'Alice_1', type: 'chat', data: { t: 'x'.repeat(500) } });
  await wait(() => a.ev.some(x => x.d.type === 'chat' && x.d.data.t.length === 300), 'чат обрезан до 300');
  assert.strictEqual((await b.post('/v1/send', { to: 'Alice_1', type: 'chat', data: { t: '  ' } })).status, 400);
  await a.post('/v1/host', { hosting: true, info: { build: 'Моя', version: '1.21' } });
  await wait(() => b.ev.length && (async () => (await b.post('/v1/watch', { nicks: ['Alice_1'] })).json.presence[0].hosting)(), 'host виден');
  await a.post('/v1/send', { to: 'Bob_22', type: 'invite', data: { build: 'Моя', version: '1.21', type: 'Ваниль', loader: '', evil: 'x' } });
  await wait(() => b.ev.some(x => x.d.type === 'invite' && x.d.data.build === 'Моя' && !('evil' in x.d.data)), 'приглашение');

  // защита: чужой ключ, занятый ник, перехват своим sid
  assert.strictEqual((await fetch(base + '/v1/send', { method: 'POST', body: JSON.stringify({ from: 'Alice_1', key: 'нет', to: 'Bob_22', type: 'chat', data: { t: 'a' } }) })).status, 403);
  assert.strictEqual((await client(base, 'alice_1', 'другой')).status, 409);
  const a2 = await client(base, 'Alice_1', 'sidA'); assert.strictEqual(a2.status, 200);
  assert.strictEqual((await a.post('/v1/send', { to: 'Bob_22', type: 'chat', data: { t: 'a' } })).status, 403); // старый ключ недействителен

  // ограничение частоты
  let last; for (let i = 0; i < 65; i++) last = await a2.post('/v1/send', { to: 'Bob_22', type: 'ice', data: null });
  assert.strictEqual(last.status, 429);
  console.log('server/test.js: всё проверено');
  process.exit(0);
})().catch(e => { console.error('ОШИБКА:', e.message); process.exit(1); });
