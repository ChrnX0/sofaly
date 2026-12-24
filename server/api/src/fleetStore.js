// O banco da rede de Sofys (regras em fleet.js): um Durable Object só, com SQLite.
// Uma linha por caso; o mesmo código no mesmo dia substitui o pacote anterior (a TV pode mandar de novo sem duplicar).
import { DurableObject } from 'cloudflare:workers';
import { DAY_MS, KEEP_DAYS, MAX_CODES_PER_NET, MAX_ROWS, minHomes, summarize } from './fleet.js';
import { deriveRecipes } from './recipes.js';

export class Fleet extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.maxRows = MAX_ROWS;   // os testes baixam o teto
    this.sql.exec('CREATE TABLE IF NOT EXISTS cases (day INTEGER NOT NULL, code TEXT NOT NULL, app INTEGER NOT NULL, device TEXT NOT NULL, data TEXT NOT NULL)');
    this.sql.exec('CREATE INDEX IF NOT EXISTS cases_day ON cases (day, code)');
    // Quem mandou o pacote do dia, mesmo sem caso: é o tamanho da frota que decide o limiar de casas.
    this.sql.exec('CREATE TABLE IF NOT EXISTS homes (day INTEGER NOT NULL, code TEXT NOT NULL, PRIMARY KEY (day, code))');
    // As receitas da última noite (recipes.js): uma linha só, trocada a cada noite.
    this.sql.exec('CREATE TABLE IF NOT EXISTS recipes (id INTEGER PRIMARY KEY CHECK (id = 1), day INTEGER NOT NULL, data TEXT NOT NULL)');
    // 2A: a rede (hash do dia) em cada linha. Bancos de antes ganham a coluna vazia (as linhas velhas contam pelo código).
    for (const t of ['cases', 'homes']) {
      const cols = this.sql.exec(`PRAGMA table_info(${t})`).toArray().map((c) => c.name);
      if (!cols.includes('net')) this.sql.exec(`ALTER TABLE ${t} ADD COLUMN net TEXT NOT NULL DEFAULT ''`);
    }
    // O sal do dia: sorteado no primeiro pacote do dia e apagado no dia seguinte. Sem ele, o hash não volta à rede.
    this.sql.exec('CREATE TABLE IF NOT EXISTS salts (day INTEGER PRIMARY KEY, salt TEXT NOT NULL)');
  }

  /** Hash da rede [prefix] no dia [day] (16 hex). Só o sal de hoje fica guardado. */
  async netKey(prefix, day) {
    let salt = this.sql.exec('SELECT salt FROM salts WHERE day = ?', day).toArray()[0]?.salt;
    if (!salt) {
      salt = [...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, '0')).join('');
      this.sql.exec('INSERT OR IGNORE INTO salts (day, salt) VALUES (?, ?)', day, salt);
      salt = this.sql.exec('SELECT salt FROM salts WHERE day = ?', day).one().salt;
    }
    const h = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${salt}|${prefix}`)));
    return [...h.slice(0, 8)].map((b) => b.toString(16).padStart(2, '0')).join('');
  }

  clean(day) {
    this.sql.exec('DELETE FROM cases WHERE day < ?', day - KEEP_DAYS);
    this.sql.exec('DELETE FROM homes WHERE day < ?', day - KEEP_DAYS);
    // Aqui, e não só no próximo pacote: a noite (nightly) passa mesmo num dia em que nenhuma casa manda nada.
    this.sql.exec('DELETE FROM salts WHERE day < ?', day);
  }

  async add(p, now, prefix = 'none') {
    const day = Math.floor(now / DAY_MS);
    this.clean(day);
    const net = await this.netKey(prefix, day);
    // Código novo de hoje numa rede que já mandou [MAX_CODES_PER_NET]: recusado (200 com ok false: a TV não insiste).
    const known = this.sql.exec('SELECT COUNT(*) AS n FROM homes WHERE day = ? AND code = ?', day, p.code).one().n > 0;
    if (!known && this.sql.exec('SELECT COUNT(*) AS n FROM homes WHERE day = ? AND net = ?', day, net).one().n >= MAX_CODES_PER_NET) {
      return { ok: false, error: 'network limit' };
    }
    this.sql.exec('DELETE FROM cases WHERE day = ? AND code = ?', day, p.code);
    this.sql.exec('INSERT OR IGNORE INTO homes (day, code, net) VALUES (?, ?, ?)', day, p.code, net);
    // Banco cheio: apaga o dia mais antigo (antes recusava tudo por até 30 dias e as TVs de verdade ficavam de fora).
    // Só recusa se o que sobra for de hoje.
    for (;;) {
      const n = this.sql.exec('SELECT COUNT(*) AS n FROM cases').one().n;
      if (n + p.cases.length <= this.maxRows) break;
      const oldest = this.sql.exec('SELECT MIN(day) AS d FROM cases').one().d;
      if (oldest == null || oldest >= day) return { ok: false, error: 'full' };
      this.sql.exec('DELETE FROM cases WHERE day = ?', oldest);
    }
    const device = JSON.stringify(p.device);
    for (const c of p.cases) {
      this.sql.exec('INSERT INTO cases (day, code, app, device, data, net) VALUES (?, ?, ?, ?, ?, ?)', day, p.code, p.app, device, JSON.stringify(c), net);
    }
    return { ok: true, cases: p.cases.length };
  }

  async summary(now, forced) {
    const day = Math.floor(now / DAY_MS);
    this.clean(day);
    // Casas ativas = o maior número de redes num dia, nos últimos 7 dias (também conta quem mandou 0 casos).
    const active = this.sql.exec(`SELECT MAX(n) AS n FROM (SELECT COUNT(DISTINCT CASE WHEN net = '' THEN code ELSE net END) AS n
      FROM homes WHERE day >= ? GROUP BY day)`, day - 7).one().n ?? 0;
    const k = minHomes(active, forced);
    const rows = this.sql.exec('SELECT day, code, net, app, device, data FROM cases WHERE day >= ?', day - KEEP_DAYS).toArray()
      .map((r) => ({ day: r.day, code: r.code, net: r.net, app: r.app, device: JSON.parse(r.device), c: JSON.parse(r.data) }));
    // Casas por dia (03/12/2026, para o resumo diário do teste fechado): redes diferentes que mandaram o pacote do dia.
    // Só conta quem ligou "Ajudar outras casas"; não é o total de TVs com o app.
    const daily = this.sql.exec(`SELECT day, COUNT(DISTINCT CASE WHEN net = '' THEN code ELSE net END) AS n
      FROM homes WHERE day >= ? GROUP BY day ORDER BY day`, day - KEEP_DAYS).toArray().map((r) => ({ day: r.day, homes: r.n }));
    return { min_homes: k, active_homes: active, keep_days: KEEP_DAYS, daily_homes: daily, groups: summarize(rows, k) };
  }

  /** A noite: refaz o resumo (com o limiar de casas de agora) e troca as receitas. */
  async nightly(now, forced) {
    const s = await this.summary(now, forced);
    const list = deriveRecipes(s.groups, now);
    const day = Math.floor(now / DAY_MS);
    this.sql.exec('INSERT OR REPLACE INTO recipes (id, day, data) VALUES (1, ?, ?)', day, JSON.stringify(list));
    return { ok: true, day, min_homes: s.min_homes, active_homes: s.active_homes, groups: s.groups.length, recipes: list.length };
  }

  async recipes() {
    const r = this.sql.exec('SELECT day, data FROM recipes WHERE id = 1').toArray()[0];
    return r ? { day: r.day, recipes: JSON.parse(r.data) } : { day: null, recipes: [] };
  }
}
