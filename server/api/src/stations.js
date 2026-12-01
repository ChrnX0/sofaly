// Envio de emissoras para o catálogo oficial da TV ao vivo (Paulo 01/12/2026: "mais seguro"). Porquê: o catálogo só
// leva canal cujo sinal OFICIAL a própria emissora (ou quem a representa) apontou, e cada envio guarda quem mandou e
// quando o Sofaly conferiu. Para quê: a lista curada cresce sem o Sofaly ir atrás de endereço que não é dele.
// Como: igual a reports.js. Rota pública (sem assinatura de TV), limpa e corta cada campo, cota por rede, fila particular.
// Rotas:
//   POST /v1/stations/submit  {name, country, site, stream, contact, represents, terms, note}
//   GET  /v1/stations/queue   Authorization: Bearer <REPORTS_TOKEN>; ?after=<n> devolve os seguintes (até 100)
// Privacidade: o e-mail de contato é guardado SÓ aqui, em fila particular, para o Sofaly responder; nunca vai ao app
// nem ao catálogo. O texto livre passa por scrub (reports.js). O IP não é guardado (só a cota, com hash).
// Nada sai publicado: o envio entra como "pending" e só vira canal depois de conferido por uma pessoa.
import { scrub, sameToken } from './reports.js';

export const MAX_BODY = 8 * 1024;
export const MAX_NOTE = 1000;
export const KEEP_DAYS = 365;     // o registro de quem enviou e de quando foi conferido precisa durar
export const MAX_ROWS = 2000;

const json = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});

/** Só https, com domínio, sem usuário/senha nem porta estranha. Devolve o endereço limpo ou null. */
export function cleanHttps(v) {
  try {
    const u = new URL(String(v ?? '').trim());
    if (u.protocol !== 'https:' || u.username || u.password || (u.port && u.port !== '443')) return null;
    if (!/^[a-z0-9-]+(\.[a-z0-9-]+)+$/i.test(u.hostname) || /^\d+(\.\d+){3}$/.test(u.hostname)) return null;
    return u.toString().length <= 500 ? u.toString() : null;
  } catch { return null; }
}

const EMAIL = /^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+$/;

/** O envio conferido e limpo, ou null (400). `terms` e `represents` precisam vir true: sem os dois, não entra. */
export function cleanSubmission(o) {
  if (!o || typeof o !== 'object') return null;
  const name = scrub(o.name).slice(0, 80);
  const country = String(o.country ?? '').toUpperCase();
  const site = cleanHttps(o.site);
  const stream = cleanHttps(o.stream);
  const contact = String(o.contact ?? '').trim().slice(0, 120);
  if (!name || !/^[A-Z]{2}$/.test(country) || !site || !stream || !EMAIL.test(contact)) return null;
  if (o.represents !== true || o.terms !== true) return null;
  return { name, country, site, stream, contact, note: scrub(o.note).slice(0, MAX_NOTE), state: 'pending' };
}

const store = (env) => env.STATIONS.get(env.STATIONS.idFromName('stations'));

/** POST /v1/stations/submit; `take` é a cota do dia por rede (bucket 'station'). */
export async function handleStationSubmit(req, env, take = async () => true) {
  if (!env.STATIONS) return json({ error: 'unavailable' }, 503);
  const n = Number(req.headers.get('content-length') ?? 0);
  if (!(n > 0) || n > MAX_BODY) return json({ error: 'too large' }, 413);
  const text = await req.text();
  if (text.length > MAX_BODY) return json({ error: 'too large' }, 413);
  let o; try { o = JSON.parse(text); } catch { return json({ error: 'json' }, 400); }
  const s = cleanSubmission(o);
  if (!s) return json({ error: 'submission' }, 400);
  if (!(await take('station'))) return json({ error: 'rate limited' }, 429);
  const saved = await store(env).add(s, Date.now());
  return saved.ok ? json({ ok: true }, 201) : json({ error: saved.error }, 503);
}

/** GET /v1/stations/queue (só a Sofy, com o mesmo token da fila de relatos). */
export async function handleStationQueue(req, url, env) {
  const token = env.REPORTS_TOKEN;
  if (!token || !env.STATIONS) return json({ error: 'unavailable' }, 503);
  const auth = req.headers.get('authorization') ?? '';
  if (!sameToken(auth.replace(/^Bearer\s+/i, ''), token)) return json({ error: 'unauthorized' }, 401);
  const after = Math.max(0, Number.parseInt(url.searchParams.get('after') ?? '0', 10) || 0);
  return json({ stations: await store(env).list(after, Date.now()) });
}
