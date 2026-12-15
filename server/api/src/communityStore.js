// O Durable Object das fichas comunitárias (regras e rotas em community.js). Um só, com SQLite (plano grátis).
import { DurableObject } from 'cloudflare:workers';
import { DAY_MS, MAX_PUBLISHED, MAX_ROWS, MIN_HOMES, WINDOW_DAYS, parseKey, parseRuleKey } from './community.js';

export class Community extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS reports (lesson TEXT NOT NULL, home TEXT NOT NULL, day INTEGER NOT NULL, PRIMARY KEY (lesson, home))');
  }

  async report(home, lessons, now = Date.now()) {
    const day = Math.floor(now / DAY_MS);
    this.sql.exec('DELETE FROM reports WHERE day < ?', day - WINDOW_DAYS);
    // Teto de linhas (revisor, 25/11/2026): a janela de 14 dias sozinha não limita quem manda muito de muitos IPs.
    const n = this.sql.exec('SELECT COUNT(*) AS n FROM reports').one().n;
    if (n + lessons.length > MAX_ROWS) return { ok: false, error: 'full' };
    for (const l of lessons) {
      this.sql.exec('INSERT INTO reports (lesson, home, day) VALUES (?, ?, ?) ON CONFLICT(lesson, home) DO UPDATE SET day = excluded.day', l, home, day);
    }
    this.sql.exec('DELETE FROM reports WHERE day < ?', day - WINDOW_DAYS);
    // O texto de privacidade promete apagar depois de 14 dias; sem alarme isso só acontecia no próximo relato.
    if (!(await this.ctx.storage.getAlarm())) await this.ctx.storage.setAlarm(now + DAY_MS);
    return { ok: true };
  }

  // Todo dia: apaga o que passou da janela; reagenda só se ainda sobrou linha.
  // O runtime chama alarm({retryCount, isRetry}); só um número (teste) vale como relógio.
  async alarm(info) {
    const now = typeof info === 'number' ? info : Date.now();
    const day = Math.floor(now / DAY_MS);
    this.sql.exec('DELETE FROM reports WHERE day < ?', day - WINDOW_DAYS);
    if (this.sql.exec('SELECT COUNT(*) AS n FROM reports').one().n > 0) await this.ctx.storage.setAlarm(now + DAY_MS);
  }

  async list(now = Date.now()) {
    const day = Math.floor(now / DAY_MS);
    const rows = this.sql.exec('SELECT lesson, COUNT(*) AS homes FROM reports WHERE day >= ? GROUP BY lesson HAVING homes >= ? ORDER BY homes DESC LIMIT ?',
      day - WINDOW_DAYS, MIN_HOMES, MAX_PUBLISHED).toArray();
    return rows.map((r) => {
      const x = r.lesson.startsWith('rule|') ? parseRuleKey(r.lesson) : parseKey(r.lesson);
      return x ? { ...x, homes: r.homes } : null;
    }).filter(Boolean);
  }
}

