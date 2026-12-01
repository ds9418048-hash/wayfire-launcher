'use strict';
/**
 * Wayfire: логика сервера друзей. От хостинга не зависит: её используют и Node-сервер (signal.js),
 * и Cloudflare Worker (signal-worker/). Сервер ничего не хранит на диске: кто в сети, заявки в друзья
 * для тех, кто сейчас не в сети (до 7 дней, пока сервер не перезапущен), и пересылка сообщений.
 * Игра по нему не идёт, только «знакомство» игроков, чат и приглашения.
 */
const NICK = /^[A-Za-z0-9_]{3,16}$/;
const TYPES = new Set(['request', 'accept', 'deny', 'offer', 'answer', 'ice',
  'friend', 'friend-ok', 'friend-no', 'unfriend', 'chat', 'invite', 'invite-ok', 'invite-no']);
const QUEUED = new Set(['friend', 'friend-ok', 'unfriend']); // доставляются, когда адресат зайдёт
const MAX_PEERS = 2000, MAX_QUEUE = 30, MAX_QUEUE_NICKS = 5000, MAX_WATCH = 200, TTL = 7 * 24 * 3600 * 1000;

const low = n => String(n).toLowerCase();
const str = (v, n) => String(v === undefined || v === null ? '' : v).slice(0, n);
const frame = (event, obj) => 'event: ' + event + '\ndata: ' + JSON.stringify(obj) + '\n\n';
const rnd = () => Array.from(globalThis.crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');

function createHub(now = Date.now) {
  const peers = new Map(); // ник в нижнем регистре -> игрок
  const queue = new Map(); // ник в нижнем регистре -> [{from,type,data,at}]
  let swept = 0;

  const status = nick => {
    const p = peers.get(low(nick));
    return p ? { nick: p.nick, online: true, hosting: p.hosting, info: p.hosting ? p.info : null }
             : { nick, online: false, hosting: false, info: null };
  };
  const announce = nick => { // сообщаем тем, кто следит за ником
    const f = frame('presence', status(nick)), k = low(nick);
    for (const q of peers.values()) if (q.watch.has(k)) q.write(f);
  };
  const limited = p => { // не больше 60 сообщений за 10 секунд от одного игрока
    const t = now();
    p.hits = p.hits.filter(x => t - x < 10000);
    if (p.hits.length >= 60) return true;
    p.hits.push(t);
    return false;
  };
  const sweep = () => {
    const t = now();
    if (t - swept < 60000) return;
    swept = t;
    for (const [k, l] of queue) { const keep = l.filter(m => t - m.at < TTL); if (keep.length) queue.set(k, keep); else queue.delete(k); }
  };
  const enqueue = (to, m) => {
    sweep();
    const k = low(to), l = queue.get(k) || [];
    if (!queue.has(k) && queue.size >= MAX_QUEUE_NICKS) return false;
    const rest = l.filter(x => !(x.from === m.from && x.type === m.type)); // повтор заменяет прежний
    rest.push({ ...m, at: now() });
    queue.set(k, rest.slice(-MAX_QUEUE));
    return true;
  };

  /** Игрок входит в сеть, пока открыт поток. Возвращает { error, code } или { key, start(), close() }. */
  function open(nick, sid, write, end) {
    if (!NICK.test(nick || '')) return { error: 'bad nick', code: 400 };
    const old = peers.get(low(nick));
    // тот же лаунчер (одинаковый sid) может перехватить свой ник, если старое соединение оборвалось
    if (old && !(sid && old.sid === sid)) return { error: 'nick busy', code: 409 };
    if (!old && peers.size >= MAX_PEERS) return { error: 'full', code: 503 };
    if (old) { peers.delete(low(nick)); try { old.end(); } catch (e) { /* уже закрыт */ } }
    const p = { nick, sid: str(sid, 40), write, end: end || (() => {}), key: rnd(), hosting: false, info: null, hits: [], watch: new Set() };
    peers.set(low(nick), p);
    return {
      key: p.key,
      start() {
        write(frame('hello', { key: p.key }));
        const waiting = (queue.get(low(nick)) || []).filter(m => now() - m.at < TTL);
        queue.delete(low(nick));
        for (const m of waiting) write(frame('msg', { from: m.from, type: m.type, data: m.data }));
        announce(nick);
      },
      close() { if (peers.get(low(nick)) === p) { peers.delete(low(nick)); announce(nick); } }
    };
  }

  /** Обычные запросы. Возвращает { code, json }. Поток /v1/stream адаптер обслуживает сам через open(). */
  function route(method, pathname, query, body) {
    const reply = (code, json) => ({ code, json });
    if (pathname === '/health') return reply(200, { ok: true, online: peers.size });
    if (pathname === '/v1/lookup' && method === 'GET') {
      const s = status(query.get('nick') || '');
      return reply(200, { online: s.online, hosting: s.hosting, info: s.info });
    }
    if (method !== 'POST' || !['/v1/host', '/v1/send', '/v1/watch'].includes(pathname)) return reply(404, { error: 'not found' });
    body = body || {};
    const me = peers.get(low(body.from || ''));
    if (!me || !body.key || me.key !== body.key) return reply(403, { error: 'bad key' });
    if (limited(me)) return reply(429, { error: 'slow down' });

    if (pathname === '/v1/host') {
      me.hosting = !!body.hosting;
      const i = body.info || {};
      me.info = me.hosting ? { build: str(i.build, 40), version: str(i.version, 20), type: str(i.type, 20), loader: str(i.loader, 30) } : null;
      announce(me.nick);
      return reply(200, { ok: true });
    }
    if (pathname === '/v1/watch') {
      const nicks = (Array.isArray(body.nicks) ? body.nicks : []).filter(n => NICK.test(n)).slice(0, MAX_WATCH);
      me.watch = new Set(nicks.map(low));
      return reply(200, { presence: nicks.map(status) });
    }

    const type = body.type, to = str(body.to, 16);
    if (!TYPES.has(type)) return reply(400, { error: 'bad type' });
    if (low(to) === low(me.nick)) return reply(404, { error: 'offline' });
    let data = body.data === undefined ? null : body.data;
    if (type === 'chat') {
      data = { t: str(data && data.t, 300) };
      if (!data.t.trim()) return reply(400, { error: 'empty' });
    } else if (type === 'invite') {
      const d = data || {};
      data = { build: str(d.build, 40), version: str(d.version, 20), type: str(d.type, 20), loader: str(d.loader, 30) };
    } else if (type === 'deny') {
      data = data && data.why ? { why: str(data.why, 20) } : null;
    }
    const target = peers.get(low(to));
    if (!target) {
      if (QUEUED.has(type) && NICK.test(to) && enqueue(to, { from: me.nick, type, data })) return reply(200, { ok: true, queued: true });
      return reply(404, { error: 'offline' });
    }
    target.write(frame('msg', { from: me.nick, type, data }));
    return reply(200, { ok: true });
  }

  return { open, route, peers };
}

module.exports = { createHub, NICK };
