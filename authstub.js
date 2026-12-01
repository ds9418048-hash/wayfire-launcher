'use strict';
/**
 * Wayfire: локальная «заглушка» сервера входа для офлайн-аккаунтов.
 * Игра по сети из меню «Открыть для сети» проверяет входящих игроков через сервер Mojang, и игрок
 * без лицензии получает «Failed to verify username». Для офлайн-аккаунтов лаунчер направляет проверку сюда
 * (системные свойства authlib, Minecraft 1.16.4 и новее), и здесь любой ник считается проверенным.
 * Слушает только 127.0.0.1, то есть доступна лишь играм на этом же компьютере.
 */
const http = require('http');

function startAuthStub(uuidOf) {
  const server = http.createServer((req, res) => {
    const u = new URL(req.url, 'http://x');
    const done = (code, obj) => { res.writeHead(code, obj ? { 'Content-Type': 'application/json' } : {}); res.end(obj ? JSON.stringify(obj) : undefined); };
    if (req.method === 'POST' && u.pathname === '/session/minecraft/join') { req.resume(); return done(204); }
    if (u.pathname === '/session/minecraft/hasJoined') {
      const n = u.searchParams.get('username') || '';
      return /^[A-Za-z0-9_]{1,16}$/.test(n) ? done(200, { id: uuidOf(n), name: n, properties: [] }) : done(204);
    }
    done(404, { error: 'Not Found' });
  });
  return new Promise((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', () => resolve(server.address().port)); });
}

module.exports = { startAuthStub };
