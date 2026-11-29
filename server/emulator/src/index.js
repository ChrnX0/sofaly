// Noite do emulador (Paulo, 27/11/2026: "desce o pau"). Um Android TV 14 dentro de um container da Cloudflare instala
// o APK mais novo da Release, abre cada tela do launcher, tira foto e procura crash, sem usar a TV da Sala.
// Por quê: diligência total sem depender de ninguém em casa. Custo: ~US$0,40 por hora de container (standard-4); uma
// rodada leva ~15 min. O container morre sozinho em SLEEP_AFTER, mesmo se o script travar: o gasto tem teto.
//
// Rotas (todas com Authorization: Bearer <EMULATOR_TOKEN>, secret do Worker):
//   POST /v1/run                 começa uma rodada agora (devolve o id)
//   PUT  /v1/upload/<id>/<arq>   o container manda fotos, crashes e o relatório (guardado no Durable Object)
//   GET  /v1/runs                as rodadas guardadas;  GET /v1/runs/<id>/<arq>  um arquivo
// Cron: só roda sozinho com NIGHTLY = "1" (desligado até o Paulo ver o resultado e aprovar o gasto).
import { Container } from '@cloudflare/containers';
import { runId } from './runid.js';

const SLEEP_AFTER = '40m';
const NAME = /^[A-Za-z0-9._/-]{1,120}$/;
const MAX_FILE = 2_000_000;
const KEEP_RUNS = 7;

export class Emulator extends Container {
  sleepAfter = SLEEP_AFTER;
  enableInternet = true;

  /** Liga o container com as variáveis da rodada. Chamado por RPC do Worker. */
  async run(envVars) {
    if (this.ctx.container?.running) return 'already running';
    await this.start({ envVars });
    return 'started';
  }

  // Os arquivos das rodadas ficam no armazenamento deste Durable Object (SQLite), sem precisar do R2.
  // Cada valor até 2 MB (uma foto 1920x1080 tem ~0,5 MB); guardamos só as últimas KEEP_RUNS rodadas.
  async putFile(key, bytes, type) {
    if (bytes.byteLength > MAX_FILE) return false;
    await this.ctx.storage.put(`f:${key}`, { type, data: bytes, size: bytes.byteLength });
    const run = key.split('/')[0];
    const runs = (await this.ctx.storage.get('runs')) ?? [];
    if (!runs.includes(run)) {
      runs.push(run);
      runs.sort();
      while (runs.length > KEEP_RUNS) {
        const old = runs.shift();
        const files = await this.ctx.storage.list({ prefix: `f:${old}/` });
        const keys = [...files.keys()];
        for (let i = 0; i < keys.length; i += 128) await this.ctx.storage.delete(keys.slice(i, i + 128));   // limite por chamada
      }
      await this.ctx.storage.put('runs', runs);
    }
    return true;
  }

  async getFile(key) {
    return (await this.ctx.storage.get(`f:${key}`)) ?? null;
  }

  async listRuns() {
    return ((await this.ctx.storage.get('runs')) ?? []).slice().reverse();
  }

  async listFiles(run) {
    const files = await this.ctx.storage.list({ prefix: `f:${run}/` });
    return [...files.entries()].map(([k, v]) => ({ name: k.slice(`f:${run}/`.length), size: v.size }));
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


const stub = (env) => env.EMULATOR.getByName('nightly-2');

async function startRun(env, origin, now) {
  const id = runId(now);
  const state = await stub(env).run({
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
      const ok = await stub(env).putFile(key, await req.arrayBuffer(), req.headers.get('content-type') ?? 'application/octet-stream');
      return ok ? json({ ok: true }) : json({ error: 'too big' }, 413);
    }

    if (path === '/v1/runs' && req.method === 'GET') {
      return json({ runs: await stub(env).listRuns() });
    }

    if (path.startsWith('/v1/runs/') && req.method === 'GET') {
      const key = path.slice('/v1/runs/'.length);
      if (!NAME.test(key) || key.includes('..')) return json({ error: 'bad name' }, 400);
      if (!key.includes('/')) return json({ files: await stub(env).listFiles(key) });
      const f = await stub(env).getFile(key);
      if (!f) return json({ error: 'not found' }, 404);
      return new Response(f.data, { headers: { 'content-type': f.type } });
    }
    return json({ error: 'not found' }, 404);
  },
};
