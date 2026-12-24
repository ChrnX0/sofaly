// A fila particular de relatos (regras em reports.js): um Durable Object só, com SQLite.
import { DurableObject } from 'cloudflare:workers';
import { KEEP_DAYS, MAX_ROWS, MAX_TESTER_ROWS, TESTER_PREFIX } from './reports.js';

export const POLL_KEEP_DAYS = 90;

export class Reports extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS reports (n INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, device TEXT NOT NULL, data TEXT NOT NULL)');
    // Enquetes semanais do grupo de testadores (src/telegram.js): só a pergunta, as opções e a contagem (anônima).
    // Tabela nova no mesmo Durable Object: não precisa de migração no wrangler.toml.
    this.sql.exec('CREATE TABLE IF NOT EXISTS polls (id TEXT PRIMARY KEY, at INTEGER NOT NULL, question TEXT NOT NULL, options TEXT NOT NULL, counts TEXT NOT NULL, voters INTEGER NOT NULL DEFAULT 0, closed INTEGER NOT NULL DEFAULT 0)');
  }

  limpar(now) {
    this.sql.exec('DELETE FROM reports WHERE at < ?', now - KEEP_DAYS * 86_400_000);
    this.sql.exec('DELETE FROM polls WHERE at < ?', now - POLL_KEEP_DAYS * 86_400_000);
  }

  /** A noite (cron): os prazos valem mesmo sem ninguém mandar nem ler relato. */
  async nightly(now) { this.limpar(now); return { ok: true }; }

  async add(device, report, now) {
    this.limpar(now);
    // Tetos separados: relatos do grupo de testadores (tg-...) contam só contra MAX_TESTER_ROWS e os da TV só contra
    // MAX_ROWS. Antes os dois somavam no mesmo teto, e a conversa do grupo podia encher a fila e dar 503 às TVs.
    const tester = String(device).startsWith(TESTER_PREFIX);
    const count = this.sql.exec(`SELECT COUNT(*) AS c FROM reports WHERE substr(device, 1, ?) ${tester ? '=' : '<>'} ?`,
      TESTER_PREFIX.length, TESTER_PREFIX).one().c;
    if (count >= (tester ? MAX_TESTER_ROWS : MAX_ROWS)) return { ok: false, error: 'full' };
    this.sql.exec('INSERT INTO reports (at, device, data) VALUES (?, ?, ?)', now, device, JSON.stringify(report));
    return { ok: true, n: this.sql.exec('SELECT last_insert_rowid() AS n').one().n };
  }

  async list(after, now) {
    this.limpar(now);
    return this.sql.exec('SELECT n, at, device, data FROM reports WHERE n > ? ORDER BY n LIMIT 100', after).toArray()
      .map((r) => ({ n: r.n, at: r.at, device: r.device, ...JSON.parse(r.data) }));
  }

  /** Uma enquete que o bot acabou de mandar ao grupo. */
  async addPoll(id, now, question, options) {
    this.limpar(now);
    this.sql.exec('INSERT OR IGNORE INTO polls (id, at, question, options, counts) VALUES (?, ?, ?, ?, ?)',
      String(id), now, question, JSON.stringify(options), JSON.stringify(options.map(() => 0)));
    return { ok: true };
  }

  /** A contagem nova de uma enquete NOSSA (id desconhecido = ignora: ninguém cria enquete aqui pelo webhook). */
  async setPollCounts(id, counts, voters, closed) {
    if (!this.sql.exec('SELECT id FROM polls WHERE id = ?', String(id)).toArray().length) return { ok: false };
    this.sql.exec('UPDATE polls SET counts = ?, voters = ?, closed = ? WHERE id = ?',
      JSON.stringify(counts), voters, closed ? 1 : 0, String(id));
    return { ok: true };
  }

  async polls(now) {
    this.limpar(now);
    return this.sql.exec('SELECT id, at, question, options, counts, voters, closed FROM polls ORDER BY at').toArray()
      .map((r) => ({ id: r.id, at: r.at, question: r.question, options: JSON.parse(r.options), counts: JSON.parse(r.counts),
        voters: r.voters, closed: !!r.closed }));
  }
}
