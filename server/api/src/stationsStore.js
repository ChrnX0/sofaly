// A fila particular de emissoras (regras em stations.js): um Durable Object só, com SQLite.
import { DurableObject } from 'cloudflare:workers';
import { KEEP_DAYS, MAX_ROWS } from './stations.js';

export class Stations extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS stations (n INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, data TEXT NOT NULL)');
  }

  limpar(now) { this.sql.exec('DELETE FROM stations WHERE at < ?', now - KEEP_DAYS * 86_400_000); }

  async add(s, now) {
    this.limpar(now);
    if (this.sql.exec('SELECT COUNT(*) AS c FROM stations').one().c >= MAX_ROWS) return { ok: false, error: 'full' };
    this.sql.exec('INSERT INTO stations (at, data) VALUES (?, ?)', now, JSON.stringify(s));
    return { ok: true };
  }

  async list(after, now) {
    this.limpar(now);
    return this.sql.exec('SELECT n, at, data FROM stations WHERE n > ? ORDER BY n LIMIT 100', after).toArray()
      .map((r) => ({ n: r.n, at: r.at, ...JSON.parse(r.data) }));
  }
}
