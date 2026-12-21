// Lembretes com a TV desligada (opt-in, desligado por padrão na TV). Porquê: a TV já avisa por Web Push (WebPush.kt), mas só
// enquanto está ligada; um lembrete de remédio às 8h não pode depender de a TV estar acordada. Para quê: o aviso chega no
// celular na hora certa mesmo com a TV desligada. Como: a TV cifra (RFC 8291) e assina (VAPID, RFC 8292) cada aviso das
// próximas 24 h ANTES de mandar; aqui só chegam blobs opacos + o endereço do serviço de push. Um Durable Object por casa
// espera a hora (alarme) e repassa o blob ao serviço de push. O servidor nunca vê o texto nem a chave. Relaciona-se com
// WebPush.kt/Avisos.kt (app), a ilha útil (#1267), o painel, a cota diária (quota.js) e a política de privacidade.
// Rotas (assinadas pela TV, como /v1/vault):
//   PUT    /v1/reminders          corpo = {v:1, endpoint, items:[{id, at, auth, body}]}; SUBSTITUI o plano anterior da casa
//   GET    /v1/reminders?meta=1   {count, next} (sem conteúdo)
//   DELETE /v1/reminders          apaga já
// Tetos por casa (cada um recusa ou corta; nenhum custa dinheiro a mais): MAX_ITEMS pendentes, MAX_SENDS_PER_DAY envios,
// cada blob ≤ MAX_BLOB (limite do Web Push é 4096 bytes cifrados), horizonte ≤ HORIZON_MS, só hosts de push conhecidos.

export const MAX_BODY = 64 * 1024;
export const MAX_ITEMS = 20;
export const MAX_SENDS_PER_DAY = 30;
/** Web Push aceita até 4096 bytes de corpo cifrado; em base64 isso é ~5462 caracteres. */
export const MAX_BLOB_B64 = 5600;
export const MAX_AUTH = 1024;
export const HORIZON_MS = 24 * 3_600_000 + 5 * 60_000;
/** Um aviso que já passou deste atraso não vale mais: não manda lembrete velho. */
export const STALE_MS = 10 * 60_000;
export const DAY_MS = 86_400_000;

// Mesmos serviços que a TV aceita em WebPush.hostAceito (FCM/Chrome, Mozilla, Apple, Windows). Nunca outro host (SSRF).
const HOSTS = [/^fcm\.googleapis\.com$/, /^updates\.push\.services\.mozilla\.com$/, /^web\.push\.apple\.com$/,
  /\.push\.apple\.com$/, /\.notify\.windows\.com$/];

const json = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});

export function endpointOk(raw) {
  let u;
  try { u = new URL(raw); } catch { return false; }
  return u.protocol === 'https:' && !u.port && !u.username && !u.password && raw.length <= 1024
    && HOSTS.some((r) => r.test(u.hostname));
}

const B64 = /^[A-Za-z0-9+/_-]+={0,2}$/;
// Cabeçalho Authorization do VAPID: só ASCII visível (nada de quebra de linha), começa com "vapid ".
const AUTH = /^vapid [\x21-\x7e ]+$/i;

/** O plano conferido por cima. Nunca abre o blob. Puro. */
export function checkPlan(bytes, now = Date.now()) {
  if (!bytes || bytes.byteLength === 0) return { error: 'empty' };
  if (bytes.byteLength > MAX_BODY) return { error: 'too large' };
  let o;
  try { o = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes)); } catch { return { error: 'json' }; }
  if (!o || typeof o !== 'object' || o.v !== 1 || typeof o.endpoint !== 'string' || !Array.isArray(o.items)) return { error: 'shape' };
  if (!endpointOk(o.endpoint)) return { error: 'endpoint' };
  if (o.items.length > MAX_ITEMS) return { error: 'too many' };
  const seen = new Set();
  const items = [];
  for (const it of o.items) {
    if (!it || typeof it !== 'object') return { error: 'item' };
    const { id, at, auth, body } = it;
    if (typeof id !== 'string' || !/^[A-Za-z0-9_-]{1,40}$/.test(id) || seen.has(id)) return { error: 'item id' };
    seen.add(id);
    if (!Number.isSafeInteger(at) || at < now - STALE_MS || at > now + HORIZON_MS) return { error: 'item time' };
    if (typeof auth !== 'string' || auth.length > MAX_AUTH || !AUTH.test(auth)) return { error: 'item auth' };
    if (typeof body !== 'string' || body.length === 0 || body.length > MAX_BLOB_B64 || !B64.test(body)) return { error: 'item body' };
    items.push({ id, at, auth, body });
  }
  return { ok: true, endpoint: o.endpoint, items };
}

const boxFor = (env, id) => env.REMINDERS.get(env.REMINDERS.idFromName(id));

/** Kill-switch: REMINDERS_DISABLED=1 (variável do Worker) desliga sem publicar de novo. */
const off = (env) => !env.REMINDERS || env.REMINDERS_DISABLED === '1';

export async function handleRemindersPut(body, env, id, take = async () => true) {
  if (off(env)) return json({ error: 'unavailable' }, 503);
  const c = checkPlan(body);
  if (c.error === 'too large') return json({ error: 'too large' }, 413);
  if (!c.ok) return json({ error: c.error }, 400);
  if (!(await take('reminders'))) return json({ error: 'rate limited' }, 429);
  const r = await boxFor(env, id).plan(c.endpoint, c.items, Date.now());
  return json({ ok: true, count: r.count, next: r.next }, 201);
}

export async function handleRemindersGet(env, id, take = async () => true) {
  if (off(env)) return json({ error: 'unavailable' }, 503);
  if (!(await take('reminders'))) return json({ error: 'rate limited' }, 429);
  return json(await boxFor(env, id).meta());
}

export async function handleRemindersDelete(env, id, take = async () => true) {
  // Apagar vale mesmo com o serviço desligado: quem quer sumir com os dados sempre consegue.
  if (!env.REMINDERS) return json({ error: 'unavailable' }, 503);
  if (!(await take('reminders'))) return json({ error: 'rate limited' }, 429);
  await boxFor(env, id).wipe();
  return json({ ok: true });
}
