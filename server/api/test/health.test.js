// Roda com: cd server/api && node --test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { healthBody, deepAllowed } from '../src/health.js';

test('health simples continua igual (monitor externo)', () => {
  assert.deepEqual(healthBody({}, false), { ok: true });
});

test('health profundo diz qual serviço falta, sem mostrar chave', () => {
  const env = { PODCASTINDEX_API_KEY: 'k', PODCASTINDEX_API_SECRET: 's', OPEN_MODELS_KEY: '', WEATHERAPI_KEY: 'w',
    AI: {}, COMMUNITY: {}, COMMUNITY_SALT: 'x', MAILBOX: {}, PAIRING: {}, FLEET: {} };
  const b = healthBody(env, true);
  assert.equal(b.ok, false);
  assert.equal(b.services.weather_open, false);
  assert.equal(b.services.podcasts, true);
  assert.ok(!JSON.stringify(b).includes('"k"'));
  assert.equal(healthBody({ ...env, OPEN_MODELS_KEY: 'o' }, true).ok, true);
});

const req = (headers = {}) => new Request('https://api.sofaly.tv/v1/health?deep=1', { headers });
const noVerify = async () => ({ error: 'missing signature' });
const okVerify = async () => ({ id: 'x' });

test('deep sem identificação é recusado', async () => {
  assert.equal(await deepAllowed(req(), { HEALTH_TOKEN: 'a'.repeat(32) }, 1, noVerify), false);
});

test('deep com o token do monitor passa; token errado, curto ou ausente do ambiente não', async () => {
  const env = { HEALTH_TOKEN: 'segredo-do-monitor-1234' };
  assert.equal(await deepAllowed(req({ authorization: 'Bearer segredo-do-monitor-1234' }), env, 1, noVerify), true);
  assert.equal(await deepAllowed(req({ authorization: 'Bearer segredo-do-monitor-9999' }), env, 1, noVerify), false);
  assert.equal(await deepAllowed(req({ authorization: 'Bearer abc' }), { HEALTH_TOKEN: 'abc' }, 1, noVerify), false);
  assert.equal(await deepAllowed(req({ authorization: 'Bearer ' }), {}, 1, noVerify), false);
});

test('deep com pedido assinado válido passa; assinatura ruim não', async () => {
  const h = { 'x-sofaly-signature': 'xx' };
  assert.equal(await deepAllowed(req(h), {}, 1, okVerify), true);
  assert.equal(await deepAllowed(req(h), {}, 1, noVerify), false);
});
