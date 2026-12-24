// Cota por aparelho e por casa (Brainstorm 26/11/2026, item 23).
// Por quê: as rotas abertas (clima, podcasts, fala/resumo, fichas) só tinham limite por minuto por IP e um teto global.
// Uma TV com defeito (ou um script) podia gastar sozinha o teto de TODAS as TVs: o teto global da WeatherAPI é 20/min e o
// limite por IP era 30/min. Agora há um contador por DIA:
//   - por aparelho (id do relay, quando o pedido vem assinado com X-Sofaly-*), para uma TV não gastar a cota das outras;
//   - por rede (IPv4 inteiro ou IPv6 /64), mais alto, porque criar um id novo é de graça e várias casas podem sair
//     pelo mesmo IP (CGNAT das operadoras). TV antiga, sem assinatura, conta só aqui, com o mesmo teto.
// Só gasta o que custa: no clima e nos podcasts, só o pedido que passou do cache e vai ao fornecedor.
// Contadores num Durable Object por chave (quotaStore.js, SQLite), um dia UTC por linha; somem depois de 2 dias.
import { verifySignature, LIMITS } from './rules.js';
import { homeNet } from './community.js';

// Teto por dia, por aparelho. A rede (IP) ganha [NET_FACTOR] vezes isso.
export const DAILY = {
  weather: 200,        // pedidos à WeatherAPI (fora do cache); uma TV pede ~1 a cada 30 min
  weather_open: 200,   // pedidos ao Open-Meteo (fora do cache)
  podcasts: 300,       // buscas ao Podcast Index (fora do cache)
  transcribe: 400,     // pedaços de ~30 s de fala (Workers AI)
  summary: 40,         // resumos de episódio (Workers AI)
  community: 4,        // fichas comunitárias (a TV manda 1x por dia)
  report: 5,           // relatos de problema (src/reports.js)
  fleet: 4,            // pacote do dia da rede de Sofys (src/fleet.js; a TV manda 1x por dia)
  pairing: 20,         // códigos de pareamento pedidos/tentados (revisão 04/12/2026: cada chute criava um Durable Object)
  vault: 12,           // cópias/leituras/apagamentos do cofre de backup na nuvem (src/vault.js; a TV manda ~1x por dia)
  reminders: 12,       // planos de lembretes enviados ao servidor (src/reminders.js; a TV manda ~1x por dia e quando muda um aviso)
  tester: 30,          // mensagens do grupo de testadores guardadas como relato, por testador (src/telegram.js)
};
export const NET_FACTOR = 10;
// Pedido assinado: a rede ganha bem mais (revisor 26/11: atrás de CGNAT, muitas casas dividem um IP; o id já limita
// cada TV, então a rede só segura quem fabrica ids).
export const SIGNED_NET_FACTOR = 50;
export const BUCKETS = new Set(Object.keys(DAILY));
// Contadores que protegem GASTO (Workers AI, pago por uso): se o contador cair, o pedido é recusado em vez de ficar sem
// teto. Os outros baldes protegem só o fornecedor gratuito e seguem abertos (o limite por minuto continua valendo).
export const FAIL_CLOSED = new Set(['transcribe', 'summary']);

/** As chaves que pagam este pedido: o aparelho (se assinou) e a rede. */
export function keysFor(id, ip) {
  const keys = [`net:${homeNet(ip)}`];
  if (id) keys.unshift(`id:${id}`);
  return keys;
}

export function limitFor(bucket, key, signed = false) {
  const base = DAILY[bucket] ?? 0;
  return key.startsWith('net:') ? base * (signed ? SIGNED_NET_FACTOR : NET_FACTOR) : base;
}

/** O nome do contador: a rede vira um hash com sal (o endereço não fica nem no nome do contador). */
export async function keyName(key, salt = 'sofaly-quota-v1') {
  if (!key.startsWith('net:')) return key;
  const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${salt}|${key}`));
  return 'net:' + [...new Uint8Array(d)].slice(0, 16).map((b) => b.toString(16).padStart(2, '0')).join('');
}

export const utcDayMs = (now) => Math.floor(now / 86_400_000);

/**
 * Quem pede, pela assinatura (opcional nas rotas abertas). Assinatura presente mas errada = trata como sem assinatura
 * (não recusa: a TV com relógio errado continua tendo clima), mas nunca ganha a cota de um id.
 */
export async function identify(req, body, nowSec = Math.floor(Date.now() / 1000)) {
  if (!req.headers.get('x-sofaly-signature')) return null;
  try {
    const path = new URL(req.url).pathname;
    const who = await verifySignature({ method: req.method, path, headers: req.headers, body: body ?? new Uint8Array(0), nowSec });
    return who.error ? null : who.id;
  } catch { return null; }
}

/**
 * Cria a função `take(bucket)` de um pedido: true = pode, false = passou do teto de hoje (a rota responde 429).
 * Sem o binding QUOTA (testes, preview), sempre pode.
 */
export function quotaFor(env, id, ip, now = () => Date.now()) {
  return async (bucket) => {
    if (!env.QUOTA || !BUCKETS.has(bucket)) return true;
    const day = utcDayMs(now());
    for (const key of keysFor(id, ip)) {
      try {
        const stub = env.QUOTA.get(env.QUOTA.idFromName(await keyName(key, env.QUOTA_SALT)));
        if (!(await stub.take(bucket, limitFor(bucket, key, !!id), day))) return false;
      } catch (e) {
        // Contador fora do ar: nunca em silêncio. Balde que protege gasto recusa; os demais seguem (limite por minuto vale).
        console.error(`quota: contador fora do ar (${bucket}):`, String(e?.message ?? e));
        if (FAIL_CLOSED.has(bucket)) return false;
      }
    }
    return true;
  };
}

// Teto do dia da IA para TODAS as TVs juntas, em neurônios (a unidade de cobrança do Workers AI). Por quê: a transcrição
// nasceu no plano Free, que PARA em 10.000 neurônios por dia. A conta passou para Workers Paid em 12/2026, e nele o que
// passa disso é cobrado (US$ 0,011 por 1.000) sem parar nunca; os tetos por aparelho e por rede não seguram muitos
// aparelhos ou redes juntos. 10.000 mantém o combinado (grátis, ~3,5 h de áudio por dia). Para aumentar sem publicar
// versão: variável AI_NEURONS_PER_DAY no painel da Cloudflare.
export const AI_NEURONS_PER_DAY = 10_000;

/**
 * Reserva [estimate] neurônios. null = acabou por hoje (a rota responde 429 e a TV diz para voltar amanhã). Senão devolve
 * settle(gasto): acerta a conta pelo gasto de verdade depois da resposta. Contador fora do ar recusa, como nos FAIL_CLOSED.
 */
export async function reserveAi(env, estimate, now = Date.now()) {
  if (!env.QUOTA) return async () => {};
  const set = Number(env.AI_NEURONS_PER_DAY);
  const limit = env.AI_NEURONS_PER_DAY != null && env.AI_NEURONS_PER_DAY !== '' && Number.isFinite(set) && set >= 0 ? set : AI_NEURONS_PER_DAY;
  const day = utcDayMs(now);
  const reserved = Math.ceil(estimate);
  try {
    const stub = env.QUOTA.get(env.QUOTA.idFromName('ai:all'));
    if (!(await stub.spend('neurons', reserved, limit, day))) { console.warn('quota: teto do dia da IA alcançado'); return null; }
    return async (actual) => {
      const delta = Math.ceil(actual) - reserved;
      if (!delta) return;
      try { await stub.adjust('neurons', delta, day); } catch (e) { console.error('quota: acerto da IA falhou:', String(e?.message ?? e)); }
    };
  } catch (e) {
    console.error('quota: contador da IA fora do ar, pedido recusado:', String(e?.message ?? e));
    return null;
  }
}

// Leituras que entregam dado do dono e por isso também valem uma vez só (revisão de segurança 04/12/2026: quem gravou um
// GET /v1/inbox/pending assinado lia a caixa de novo durante 5 min). Um segundo pedido no MESMO segundo (assinatura
// igual) volta 409; a TV e o celular tratam qualquer resposta que não seja 200 como "não falou com o servidor" e
// tentam de novo no próximo gatilho, e já ignoram envelope repetido (vistos), então o cliente antigo segue funcionando.
export const READS_ONCE = new Set(['/v1/inbox/pending']);

/**
 * Pedido assinado repetido (replay): true = é a primeira vez e pode seguir; false = a mesma assinatura já foi usada dentro da
 * janela de relógio. Sem o binding QUOTA (testes, preview) ou com o Durable Object fora do ar, deixa passar (e registra o erro no log): disponibilidade
 * antes de proteção extra (a janela e a assinatura continuam valendo). Vale para método que muda algo e, entre as leituras,
 * só para as de READS_ONCE; o resto de GET fica livre, e a TV reconecta o WebSocket no mesmo segundo.
 */
export async function firstUse(env, who, signature, method, nowSec, path = '') {
  if (!env.QUOTA || !signature || (method === 'GET' && !READS_ONCE.has(path))) return true;
  try {
    const stub = env.QUOTA.get(env.QUOTA.idFromName(`sig:${who}`));
    const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(signature));
    const h = [...new Uint8Array(d)].slice(0, 16).map((b) => b.toString(16).padStart(2, '0')).join('');
    return await stub.once(h, nowSec + 2 * LIMITS.clockSkewSec + 60, nowSec);
  } catch (e) {
    console.error('quota: anti-replay fora do ar, pedido segue:', String(e?.message ?? e));
    return true;
  }
}
