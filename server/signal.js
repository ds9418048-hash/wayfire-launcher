'use strict';
/**
 * Wayfire: сервер друзей для обычного хостинга (Node.js 20+, без внешних пакетов).
 * Логика лежит в hub.js. Запуск: node server/signal.js   (порт: переменная PORT, по умолчанию 8787)
 * Для Cloudflare есть готовый вариант: папка signal-worker.
 */
const http = require('http');
const { createHub } = require('./hub');

const PORT = process.env.PORT || 8787;
const MAX_BODY = 16 * 1024;

function createServer(hub = createHub()) {
  const cors = res => {
    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,OPTIONS');
  };
  const reply = (res, code, obj) => { cors(res); res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8' }); res.end(JSON.stringify(obj)); };
  const readJson = req => new Promise((resolve, reject) => {
    let size = 0; const parts = [];
    req.on('data', c => { size += c.length; if (size > MAX_BODY) { reject(new Error('too large')); req.destroy(); return; } parts.push(c); });
    req.on('end', () => { try { resolve(JSON.parse(Buffer.concat(parts).toString() || '{}')); } catch (e) { reject(e); } });
    req.on('error', reject);
  });

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://x');
    if (req.method === 'OPTIONS') { cors(res); res.writeHead(204); return res.end(); }

    if (url.pathname === '/v1/stream' && req.method === 'GET') {
      const r = hub.open(url.searchParams.get('nick') || '', url.searchParams.get('sid') || '', s => res.write(s), () => res.end());
      if (r.error) return reply(res, r.code, { error: r.error });
      cors(res);
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', Connection: 'keep-alive' });
      const ka = setInterval(() => res.write(': keepalive\n\n'), 20000);
      req.on('close', () => { clearInterval(ka); r.close(); });
      return r.start();
    }

    let body = null;
    if (req.method === 'POST') { try { body = await readJson(req); } catch (e) { return reply(res, 400, { error: 'bad json' }); } }
    const out = hub.route(req.method, url.pathname, url.searchParams, body);
    reply(res, out.code, out.json);
  });
  return server;
}

if (require.main === module) {
  createServer().listen(PORT, () => console.log('Wayfire: сервер друзей запущен на порту ' + PORT));
}
module.exports = { createServer };
