// O cofre de UMA TV (regras em vault.js): um Durable Object por id do relay, com SQLite. Guarda uma linha só: o envelope
// cifrado pela TV (o servidor não tem como abrir). Se ninguém escrever por KEEP_DAYS dias, o alarme apaga tudo.
import { DurableObject } from 'cloudflare:workers';
import { KEEP_DAYS, DAY_MS } from './vault.js';

export class Vault extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS vault (k INTEGER PRIMARY KEY CHECK (k = 1), at INTEGER NOT NULL, bytes INTEGER NOT NULL, data TEXT NOT NULL)');
  }

  async put(text, now = Date.now()) {
    const bytes = new TextEncoder().encode(text).byteLength;
    this.sql.exec('INSERT OR REPLACE INTO vault (k, at, bytes, data) VALUES (1, ?, ?, ?)', now, bytes, text);
    await this.ctx.storage.setAlarm(now + KEEP_DAYS * DAY_MS);
    return { bytes, at: now };
  }

  async get() {
    const row = this.sql.exec('SELECT data FROM vault WHERE k = 1').toArray()[0];
    return row ? { data: row.data } : null;
  }

  async meta() {
    const row = this.sql.exec('SELECT at, bytes FROM vault WHERE k = 1').toArray()[0];
    return row ? { exists: true, bytes: row.bytes, at: row.at } : { exists: false };
  }

  async wipe() {
    this.sql.exec('DELETE FROM vault');
    await this.ctx.storage.deleteAlarm();
    return { ok: true };
  }

  // O runtime chama alarm({retryCount, isRetry}); só um número (teste) vale como relógio.
  async alarm(info) {
    const now = typeof info === 'number' ? info : Date.now();
    this.sql.exec('DELETE FROM vault WHERE at < ?', now - KEEP_DAYS * DAY_MS);
    const left = this.sql.exec('SELECT at FROM vault WHERE k = 1').toArray()[0];
    if (left) await this.ctx.storage.setAlarm(left.at + KEEP_DAYS * DAY_MS);
  }
}
