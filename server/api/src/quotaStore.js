// O contador de cota (regras em quota.js): um Durable Object por chave (aparelho ou rede), com SQLite.
import { DurableObject } from 'cloudflare:workers';

export class Quota extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec('CREATE TABLE IF NOT EXISTS used (bucket TEXT NOT NULL, day INTEGER NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (bucket, day))');
    this.sql.exec('CREATE TABLE IF NOT EXISTS sigs (h TEXT PRIMARY KEY, until INTEGER NOT NULL)');
  }

  /**
   * Anti-repetição de pedido assinado (03/12/2026): true = primeira vez que esta assinatura aparece; false = já foi usada
   * dentro da janela. A assinatura de Ed25519 é determinística e cobre método, caminho, segundo e corpo, então um pedido
   * idêntico repetido é o MESMO texto. Não muda nada no TV: o formato assinado continua o de antes. [untilSec] = até
   * quando lembrar (a janela de relógio + folga); o resto some na próxima chamada. Um Durable Object só faz uma coisa por vez,
   * então o "já vi?" e o "anota" não correm em paralelo.
   */
  async once(hash, untilSec, nowSec) {
    this.sql.exec('DELETE FROM sigs WHERE until < ?', nowSec);
    if (this.sql.exec('SELECT 1 AS x FROM sigs WHERE h = ?', hash).toArray().length) return false;
    this.sql.exec('INSERT INTO sigs (h, until) VALUES (?, ?)', hash, untilSec);
    return true;
  }

  /** Soma 1 se ainda cabe. */
  async take(bucket, limit, day) {
    this.sql.exec('DELETE FROM used WHERE day < ?', day - 1);
    const row = this.sql.exec('SELECT n FROM used WHERE bucket = ? AND day = ?', bucket, day).toArray()[0];
    const n = row ? row.n : 0;
    if (n >= limit) return false;
    this.sql.exec('INSERT INTO used (bucket, day, n) VALUES (?, ?, 1) ON CONFLICT(bucket, day) DO UPDATE SET n = n + 1', bucket, day);
    return true;
  }
}
