// Wayfire: сервер друзей на Cloudflare Workers. Вся логика в server/hub.js, здесь только приём запросов.
// Один Durable Object держит всех игроков в памяти (так они видят друг друга).
import hubModule from '../server/hub.js';
const { createHub } = hubModule;

const CORS = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': 'Content-Type', 'Access-Control-Allow-Methods': 'GET,POST,OPTIONS' };
const json = (code, obj) => new Response(JSON.stringify(obj), { status: code, headers: { ...CORS, 'Content-Type': 'application/json; charset=utf-8' } });

export class Signal {
  constructor() { this.hub = createHub(); }

  async fetch(req) {
    const url = new URL(req.url);
    if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers: CORS });

    if (url.pathname === '/v1/stream' && req.method === 'GET') {
      const { readable, writable } = new TransformStream();
      const w = writable.getWriter(), enc = new TextEncoder();
      let r, ka;
      const stop = () => { clearInterval(ka); if (r && r.close) r.close(); };
      const write = s => { w.write(enc.encode(s)).catch(stop); };
      r = this.hub.open(url.searchParams.get('nick') || '', url.searchParams.get('sid') || '', write, () => { w.close().catch(() => {}); });
      if (r.error) return json(r.code, { error: r.error });
      ka = setInterval(() => write(': keepalive\n\n'), 20000);
      req.signal.addEventListener('abort', stop);
      r.start();
      return new Response(readable, { headers: { ...CORS, 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' } });
    }

    let body = null;
    if (req.method === 'POST') { try { body = JSON.parse((await req.text()).slice(0, 16 * 1024) || '{}'); } catch (e) { return json(400, { error: 'bad json' }); } }
    const out = this.hub.route(req.method, url.pathname, url.searchParams, body);
    return json(out.code, out.json);
  }
}

export default {
  fetch(req, env) { return env.SIGNAL.get(env.SIGNAL.idFromName('main')).fetch(req); }
};
