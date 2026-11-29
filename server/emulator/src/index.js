// Noite do emulador (Paulo, 27/11/2026: "desce o pau"). Um Android TV 14 dentro de um container da Cloudflare instala
// o APK mais novo da Release, abre cada tela do launcher, tira foto e procura crash, sem usar a TV da Sala.
// Por quê: diligência total sem depender de ninguém em casa. Custo: ~US$0,40 por hora de container (standard-4); uma
// rodada leva ~15 min. O container morre sozinho em SLEEP_AFTER, mesmo se o script travar: o gasto tem teto.
//
// Rotas (todas com Authorization: Bearer <EMULATOR_TOKEN>, secret do Worker):
//   POST /v1/run                 começa uma rodada agora (devolve o id)
//   PUT  /v1/upload/<id>/<arq>   o container manda fotos, crashes e o relatório (vai para o R2)
//   GET  /v1/runs                as rodadas guardadas;  GET /v1/runs/<id>/<arq>  um arquivo
// Cron: só roda sozinho com NIGHTLY = "1" (desligado até o Paulo ver o resultado e aprovar o gasto).
import { Container } from '@cloudflare/containers';
import { runId } from './runid.js';

const SLEEP_AFTER = '40m';
const NAME = /^[A-Za-z0-9._/-]{1,120}$/;

export class Emulator extends Container {
  sleepAfter = SLEEP_AFTER;
  enableInternet = true;

  /** Liga o container com as variáveis da rodada. Chamado por RPC do Worker. */
  async run(envVars) {
    if (this.ctx.container?.running) return 'already running';
    await this.start({ envVars });
    return 'started';
  }
}

const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { 'content-type': 'application/json' } });

/** Comparação em tempo constante do token. */
function authorized(req, env) {
  const token = env.EMULATOR_TOKEN ?? '';
  const got = (req.headers.get('authorization') ?? '').replace(/^Bearer\s+/i, '');
  if (!token || got.length !== token.length) return false;
  let d = 0;
  for (let i = 0; i < token.length; i++) d |= token.charCodeAt(i) ^ got.charCodeAt(i);
  return d === 0;
}


async function startRun(env, origin, now) {
  const id = runId(now);
  const stub = env.EMULATOR.getByName('nightly');
  const state = await stub.run({
    RUN_ID: id,
    UPLOAD_URL: `${origin}/v1/upload`,
    UPLOAD_TOKEN: env.EMULATOR_TOKEN,
    APK_REPO: env.APK_REPO,
  });
  return { id, state };
}

export default {
  async scheduled(event, env, ctx) {
    if (env.NIGHTLY !== '1' || !env.SELF_URL) return;
    ctx.waitUntil(startRun(env, env.SELF_URL, event.scheduledTime ?? Date.now()));
  },

  async fetch(req, env) {
    const url = new URL(req.url);
    const path = url.pathname;
    if (!authorized(req, env)) return json({ error: 'unauthorized' }, 401);

    if (path === '/v1/run' && req.method === 'POST') return json(await startRun(env, url.origin, Date.now()));

    if (path.startsWith('/v1/upload/') && req.method === 'PUT') {
      const key = path.slice('/v1/upload/'.length);
      if (!NAME.test(key) || key.includes('..')) return json({ error: 'bad name' }, 400);
      await env.RUNS.put(key, req.body, { httpMetadata: { contentType: req.headers.get('content-type') ?? 'application/octet-stream' } });
      return json({ ok: true });
    }

    if (path === '/v1/runs' && req.method === 'GET') {
      const list = await env.RUNS.list({ delimiter: '/' });
      return json({ runs: (list.delimitedPrefixes ?? []).map((p) => p.replace(/\/$/, '')).sort().reverse() });
    }

    if (path.startsWith('/v1/runs/') && req.method === 'GET') {
      const key = path.slice('/v1/runs/'.length);
      if (!NAME.test(key) || key.includes('..')) return json({ error: 'bad name' }, 400);
      if (!key.includes('/')) {
        const list = await env.RUNS.list({ prefix: `${key}/` });
        return json({ files: list.objects.map((o) => ({ name: o.key.slice(key.length + 1), size: o.size })) });
      }
      const obj = await env.RUNS.get(key);
      if (!obj) return json({ error: 'not found' }, 404);
      return new Response(obj.body, { headers: { 'content-type': obj.httpMetadata?.contentType ?? 'application/octet-stream' } });
    }
    return json({ error: 'not found' }, 404);
  },
};
