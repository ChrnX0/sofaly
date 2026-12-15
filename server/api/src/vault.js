// Cofre de backup na nuvem (opt-in, desligado por padrão na TV). Porquê: a TV é a única cópia dos ajustes da casa; se ela
// quebra ou volta de fábrica, a pessoa perde tudo. Para quê: restaurar numa TV nova sem pendrive nem computador.
// Como: a TV cifra o backup (CofreBackup: PBKDF2 + AES-GCM) ANTES de mandar; aqui só chega um envelope opaco, que o
// servidor guarda sem poder abrir (a senha e a chave nunca saem da TV). Relaciona-se com BackupCompleto/CofreBackup (app),
// com a cota diária (quota.js) e com a política de privacidade (site/privacy.html).
// Rotas (assinadas pela TV, como /v1/report):
//   PUT    /v1/vault   corpo = o envelope JSON do CofreBackup (até MAX_BYTES); substitui o anterior
//   GET    /v1/vault   devolve o envelope guardado (404 se não há)   |  ?meta=1 devolve só {exists, bytes, at}
//   DELETE /v1/vault   apaga já
// Cada TV (id do relay) tem o seu próprio cofre; nada é compartilhado. Sem escrita por KEEP_DAYS dias, tudo é apagado.

/** Tipo que o CofreBackup do app grava no envelope (modules/system CofreBackup.TIPO). */
export const ENVELOPE_TYPE = 'tv-launcher-backup-cifrado';
/** Teto do envelope (texto). Um backup real tem dezenas de KB; o limite de linha do SQLite do Durable Object é ~2 MB. */
export const MAX_BYTES = 1024 * 1024;
/** Sem nova cópia por tanto tempo, o cofre se apaga sozinho (alarme do Durable Object). */
export const KEEP_DAYS = 90;
export const DAY_MS = 86_400_000;

const json = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});

/** O envelope conferido por cima (tipo e versão conhecidos, campos cifrados presentes). Nunca tenta abrir. Puro. */
export function checkEnvelope(bytes) {
  if (!bytes || bytes.byteLength === 0) return { error: 'empty' };
  if (bytes.byteLength > MAX_BYTES) return { error: 'too large' };
  let text; let o;
  try { text = new TextDecoder('utf-8', { fatal: true }).decode(bytes); o = JSON.parse(text); } catch { return { error: 'json' }; }
  if (!o || typeof o !== 'object' || o.tipo !== ENVELOPE_TYPE) return { error: 'type' };
  if (o.versao !== 1 && o.versao !== 2) return { error: 'version' };
  // v1: sal/iv/dados; v2: porSenha/recuperacao. Só olha se o miolo cifrado existe, sem interpretar.
  const ok = o.versao === 1 ? typeof o.dados === 'string' && o.dados.length > 0
    : o.porSenha && typeof o.porSenha === 'object' && o.recuperacao && typeof o.recuperacao === 'object';
  if (!ok) return { error: 'shape' };
  return { ok: true, text };
}


function boxFor(env, id) {
  return env.VAULT.get(env.VAULT.idFromName(id));
}

/** Kill-switch: VAULT_DISABLED=1 (variável do Worker) desliga o cofre sem publicar de novo. */
const off = (env) => !env.VAULT || env.VAULT_DISABLED === '1';

export async function handleVaultPut(body, env, id, take = async () => true) {
  if (off(env)) return json({ error: 'unavailable' }, 503);
  const c = checkEnvelope(body);
  if (c.error === 'too large') return json({ error: 'too large' }, 413);
  if (!c.ok) return json({ error: c.error }, 400);
  // A cota só conta envelope válido (mesmo critério do relato).
  if (!(await take('vault'))) return json({ error: 'rate limited' }, 429);
  const r = await boxFor(env, id).put(c.text, Date.now());
  return json({ ok: true, bytes: r.bytes, at: r.at }, 201);
}

export async function handleVaultGet(url, env, id, take = async () => true) {
  if (off(env)) return json({ error: 'unavailable' }, 503);
  if (!(await take('vault'))) return json({ error: 'rate limited' }, 429);
  const box = boxFor(env, id);
  if (url.searchParams.get('meta') === '1') return json(await box.meta());
  const got = await box.get();
  if (!got) return json({ error: 'not found' }, 404);
  return new Response(got.data, { status: 200, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' } });
}

export async function handleVaultDelete(env, id, take = async () => true) {
  // Apagar vale mesmo com o cofre desligado no servidor: quem quer sumir com os dados sempre consegue.
  if (!env.VAULT) return json({ error: 'unavailable' }, 503);
  if (!(await take('vault'))) return json({ error: 'rate limited' }, 429);
  await boxFor(env, id).wipe();
  return json({ ok: true });
}
