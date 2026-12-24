// O contador de cota (regras em quota.js): um Durable Object por chave (aparelho ou rede), com SQLite.
import { DurableObject } from 'cloudflare:workers';

export class Quota extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.schema();
  }

  // Fora do construtor também: a faxina (alarm) apaga as tabelas e a Cloudflare ainda usa esta mesma instância por um
  // tempo. Sem recriar, o próximo pedido do aparelho dava "no such table".
  schema() {
    if (this.ready) return;
    this.sql.exec('CREATE TABLE IF NOT EXISTS used (bucket TEXT NOT NULL, day INTEGER NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (bucket, day))');
    this.sql.exec('CREATE TABLE IF NOT EXISTS sigs (h TEXT PRIMARY KEY, until INTEGER NOT NULL)');
    this.ready = true;
  }

  /**
   * Anti-repetição de pedido assinado (03/12/2026): true = primeira vez que esta assinatura aparece; false = já foi usada
   * dentro da janela. A assinatura de Ed25519 é determinística e cobre método, caminho, segundo e corpo, então um pedido
   * idêntico repetido é o MESMO texto. Não muda nada no TV: o formato assinado continua o de antes. [untilSec] = até
   * quando lembrar (a janela de relógio + folga); o resto some na próxima chamada. Um Durable Object só faz uma coisa por vez,
   * então o "já vi?" e o "anota" não correm em paralelo.
   */
  async once(hash, untilSec, nowSec) {
    this.schema();
    this.sql.exec('DELETE FROM sigs WHERE until < ?', nowSec);
    if (this.sql.exec('SELECT 1 AS x FROM sigs WHERE h = ?', hash).toArray().length) return false;
    this.sql.exec('INSERT INTO sigs (h, until) VALUES (?, ?)', hash, untilSec);
    await this.arm(untilSec * 1000 + 1000);
    return true;
  }

  /**
   * Faxina (04/12/2026): cada id novo (criar chave é de graça) abre um destes objetos para o anti-replay, e sem alarme eles
   * ficavam guardados para sempre. O alarme apaga as linhas vencidas e, quando não sobra nenhuma, o objeto inteiro.
   */
  async arm(whenMs) {
    const atual = await this.ctx.storage.getAlarm();
    if (atual == null || atual > whenMs) await this.ctx.storage.setAlarm(whenMs);
  }

  // O runtime chama alarm({retryCount, isRetry}); só um número (teste) vale como relógio. Antes o objeto virava NaN no SQL e o alarme falhava.
  async alarm(info) {
    this.schema();
    const agoraMs = typeof info === 'number' ? info : Date.now();
    this.sql.exec('DELETE FROM sigs WHERE until < ?', Math.floor(agoraMs / 1000));
    const dia = Math.floor(agoraMs / 86_400_000);
    this.sql.exec('DELETE FROM used WHERE day < ?', dia - 1);
    const sig = this.sql.exec('SELECT MIN(until) AS m FROM sigs').one().m;
    const uso = this.sql.exec('SELECT MIN(day) AS m FROM used').one().m;
    if (sig == null && uso == null) { this.ready = false; await this.ctx.storage.deleteAll(); return; }
    const proximos = [];
    if (sig != null) proximos.push(sig * 1000 + 1000);
    if (uso != null) proximos.push((uso + 2) * 86_400_000);
    await this.ctx.storage.setAlarm(Math.max(Math.min(...proximos), agoraMs + 1000));
  }

  /** Soma 1 se ainda cabe. */
  async take(bucket, limit, day) {
    this.schema();
    this.sql.exec('DELETE FROM used WHERE day < ?', day - 1);
    const row = this.sql.exec('SELECT n FROM used WHERE bucket = ? AND day = ?', bucket, day).toArray()[0];
    const n = row ? row.n : 0;
    if (n >= limit) return false;
    this.sql.exec('INSERT INTO used (bucket, day, n) VALUES (?, ?, 1) ON CONFLICT(bucket, day) DO UPDATE SET n = n + 1', bucket, day);
    await this.arm((day + 2) * 86_400_000);
    return true;
  }
  /** Reserva [amount] se ainda cabe no teto do dia (gasto de tamanho variável). Um pedido por vez: dois não cabem na mesma sobra. */
  async spend(bucket, amount, limit, day) {
    this.schema();
    this.sql.exec('DELETE FROM used WHERE day < ?', day - 1);
    const n = this.sql.exec('SELECT n FROM used WHERE bucket = ? AND day = ?', bucket, day).toArray()[0]?.n ?? 0;
    if (n + amount > limit) return false;
    await this.adjust(bucket, amount, day);
    return true;
  }

  /** Acerta a reserva pelo gasto de verdade (positivo ou negativo; nunca abaixo de zero). */
  async adjust(bucket, delta, day) {
    this.schema();
    this.sql.exec('INSERT INTO used (bucket, day, n) VALUES (?, ?, MAX(0, ?)) ON CONFLICT(bucket, day) DO UPDATE SET n = MAX(0, n + ?)',
      bucket, day, delta, delta);
    await this.arm((day + 2) * 86_400_000);
  }
}
