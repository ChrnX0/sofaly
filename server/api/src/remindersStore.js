// Os lembretes de UMA casa (regras em reminders.js): um Durable Object por id do relay, com SQLite. Guarda só o endereço
// do serviço de push e os blobs já cifrados/assinados pela TV. Cada item vira um alarme; na hora, repassa ao serviço de push.
import { DurableObject } from 'cloudflare:workers';
import { MAX_SENDS_PER_DAY, STALE_MS, DAY_MS } from './reminders.js';

const RETRY_MS = 60_000;
const MAX_TRIES = 3;

function fromB64(s) {
  const bin = atob(s.replace(/-/g, '+').replace(/_/g, '/'));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export class Reminders extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS home (k INTEGER PRIMARY KEY CHECK (k = 1), endpoint TEXT NOT NULL, day INTEGER NOT NULL, sent INTEGER NOT NULL)');
    this.sql.exec('CREATE TABLE IF NOT EXISTS items (id TEXT PRIMARY KEY, at INTEGER NOT NULL, auth TEXT NOT NULL, body TEXT NOT NULL, tries INTEGER NOT NULL DEFAULT 0)');
    // Troca em teste; em produção é o fetch do runtime. Sem redirecionamento: o host já foi conferido.
    this.send = (url, init) => fetch(url, { ...init, redirect: 'manual' });
    // Muda a cada plano novo ou apagado: o alarme percebe que o plano trocou enquanto esperava o serviço de push.
    this.version = 0;
  }

  /** Substitui o plano inteiro da casa. O contador de envios do dia sobrevive (o teto não zera por reenviar o plano). */
  async plan(endpoint, items, now = Date.now()) {
    this.version += 1;
    const day = Math.floor(now / DAY_MS);
    const old = this.sql.exec('SELECT day, sent FROM home WHERE k = 1').toArray()[0];
    const sent = old && old.day === day ? old.sent : 0;
    this.sql.exec('DELETE FROM items');
    this.sql.exec('INSERT OR REPLACE INTO home (k, endpoint, day, sent) VALUES (1, ?, ?, ?)', endpoint, day, sent);
    for (const it of items) this.sql.exec('INSERT INTO items (id, at, auth, body) VALUES (?, ?, ?, ?)', it.id, it.at, it.auth, it.body);
    const next = await this.rearm(now);
    return { count: items.length, next };
  }

  async meta() {
    const n = this.sql.exec('SELECT COUNT(*) AS n, MIN(at) AS next FROM items').toArray()[0];
    return { count: n.n, next: n.next ?? null };
  }

  async wipe() {
    this.version += 1;
    this.sql.exec('DELETE FROM items');
    // Apaga o endereço do push, mas o contador do dia fica: apagar e reenviar o plano não zera o teto de envios.
    this.sql.exec("UPDATE home SET endpoint = ''");
    await this.ctx.storage.deleteAlarm();
    return { ok: true };
  }

  /** Aponta o alarme para o próximo item; sem item, esquece o endereço do push (só o contador do dia fica). */
  async rearm(now) {
    const n = this.sql.exec('SELECT MIN(at) AS next FROM items').toArray()[0];
    if (n.next === null || n.next === undefined) {
      // Sem item não sobra endereço, mas o contador do dia fica: reenviar o plano não zera o teto.
      this.sql.exec("UPDATE home SET endpoint = ''");
      await this.ctx.storage.deleteAlarm();
      return null;
    }
    await this.ctx.storage.setAlarm(Math.max(n.next, now));
    return n.next;
  }

  // O runtime chama alarm({retryCount, isRetry}); só um número (teste) vale como relógio.
  async alarm(info) {
    const now = typeof info === 'number' ? info : Date.now();
    const home = this.sql.exec('SELECT endpoint, day, sent FROM home WHERE k = 1').toArray()[0];
    if (!home) { this.sql.exec('DELETE FROM items'); return; }
    const day = Math.floor(now / DAY_MS);
    let sent = home.day === day ? home.sent : 0;
    const version = this.version;
    // O que já venceu faz tempo não vale mais: some sem mandar.
    this.sql.exec('DELETE FROM items WHERE at < ?', now - STALE_MS);
    const due = this.sql.exec('SELECT id, at, auth, body, tries FROM items WHERE at <= ? ORDER BY at', now).toArray();
    for (const it of due) {
      if (sent >= MAX_SENDS_PER_DAY) { this.sql.exec('DELETE FROM items WHERE id = ?', it.id); continue; }
      let status = 0;
      try {
        const r = await this.send(home.endpoint, {
          method: 'POST',
          headers: { authorization: it.auth, 'content-encoding': 'aes128gcm', 'content-type': 'application/octet-stream', ttl: '600', urgency: 'high' },
          body: fromB64(it.body),
        });
        status = r.status;
      } catch (e) { status = 0; console.warn('reminders: envio falhou', e?.name); }
      // Só conta no teto do dia o que o serviço de push aceitou (2xx): falha de rede e 3xx não gastam a cota (MAX_TRIES já limita as repetições).
      // Gravado na hora: um plano novo que chegue daqui em diante já parte da conta certa.
      const ok = status >= 200 && status < 300;
      if (ok) { sent += 1; this.countSent(day); }
      if (this.version !== version) {
        // O plano trocou durante o envio (send espera a rede, e outro pedido entra). O resto da lista e a resposta do
        // endereço velho não valem para o plano novo, que já armou o próprio alarme. Só tira dele o que acabou de sair.
        if (ok) { this.sql.exec('DELETE FROM items WHERE id = ? AND at = ?', it.id, it.at); await this.rearm(now); }
        return;
      }
      if (status >= 300 && status < 400) { // redirecionamento não é seguido: o endereço não vale, nada mais a fazer por esta casa
        this.sql.exec('DELETE FROM items');
        break;
      }
      if (status === 404 || status === 410) { // inscrição morreu: nada mais a fazer por esta casa
        this.sql.exec('DELETE FROM items');
        break;
      }
      const retry = status === 0 || status === 429 || status >= 500;
      if (retry && it.tries + 1 < MAX_TRIES) {
        this.sql.exec('UPDATE items SET tries = tries + 1, at = ? WHERE id = ?', now + RETRY_MS, it.id);
      } else {
        this.sql.exec('DELETE FROM items WHERE id = ?', it.id);
      }
    }
    await this.rearm(now);
  }

  /** Soma um envio aceito no contador do dia (o dia novo começa do zero). */
  countSent(day) {
    this.sql.exec('UPDATE home SET sent = CASE WHEN day = ? THEN sent + 1 ELSE 1 END, day = ? WHERE k = 1', day, day);
  }
}
