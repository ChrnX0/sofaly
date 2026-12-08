// Bot do grupo de testadores (src/telegram.js). Roda com: cd server/api && node --test
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseCommand, plan, lang, handleWebhook, handleAnnounce, newsText, weeklyPolls, statusText, WEEKLY, MIN_TEXT, WEEKLY_CRON } from '../src/telegram.js';
import { readFileSync } from 'node:fs';
import { handleReportPost } from '../src/reports.js';

const GROUP = '-1001234567890';
const SECRET = 'segredo_do_webhook-123';
const msg = (o = {}) => ({ message_id: 7, chat: { id: Number(GROUP), type: 'supergroup' },
  from: { id: 42, is_bot: false, first_name: 'Ana', language_code: 'pt-BR' }, text: 'A TV travou ao abrir o YouTube', ...o });

/** Fila de relatos falsa: guarda em memória, numera e conta as enquetes. */
function fakeEnv(extra = {}) {
  const rows = [];
  const polls = new Map();
  const stub = {
    add: async (device, data) => { rows.push({ device, ...data }); return { ok: true, n: rows.length }; },
    addPoll: async (id, at, question, options) => { polls.set(id, { question, options, counts: options.map(() => 0) }); return { ok: true }; },
    setPollCounts: async (id, counts) => { if (!polls.has(id)) return { ok: false }; polls.get(id).counts = counts; return { ok: true }; },
  };
  return { rows, polls, env: { REPORTS: { idFromName: () => 'x', get: () => stub }, TELEGRAM_WEBHOOK_SECRET: SECRET,
    TELEGRAM_GROUP_ID: GROUP, REPORTS_SALT: 'sal', ...extra } };
}
const hook = (body, secret = SECRET) => new Request('https://api.sofaly.tv/v1/telegram/webhook', {
  method: 'POST', headers: { 'content-type': 'application/json', ...(secret ? { 'x-telegram-bot-api-secret-token': secret } : {}) },
  body: JSON.stringify(body),
});

test('comandos: com e sem @ do bot; @ de outro bot não é conosco', () => {
  assert.deepEqual(parseCommand('/relato  travou tudo'), { cmd: 'relato', rest: 'travou tudo' });
  assert.deepEqual(parseCommand('/status@SofalyTesteBot', 'SofalyTesteBot'), { cmd: 'status', rest: '' });
  assert.equal(parseCommand('/start@OutroBot', 'SofalyTesteBot').other, true);
  assert.equal(parseCommand('travou /relato'), null);
  assert.equal(parseCommand(''), null);
});

test('idioma: português para pt*, inglês para o resto', () => {
  assert.equal(lang({ language_code: 'pt-BR' }), 'pt');
  assert.equal(lang({ language_code: 'en' }), 'en');
  assert.equal(lang({}), 'en');
});

test('mensagem comum do grupo: guarda e marca com 👀, sem responder no grupo', () => {
  const p = plan({ message: msg() }, { group: GROUP });
  assert.deepEqual(p.save, { author: 'user:42', text: 'A TV travou ao abrir o YouTube' });
  assert.deepEqual(p.reply({ ok: true, n: 3 }), { method: 'setMessageReaction', chat_id: Number(GROUP), message_id: 7, reaction: [{ type: 'emoji', emoji: '👀' }] });
  assert.equal(p.reply({ ok: false }), null);
});

test('conversa curta, bot, outro grupo e mensagem editada: nada', () => {
  assert.deepEqual(plan({ message: msg({ text: 'valeu!' }) }, { group: GROUP }), {});
  assert.ok('valeu!'.length < MIN_TEXT);
  assert.deepEqual(plan({ message: msg({ from: { id: 1, is_bot: true } }) }, { group: GROUP }), {});
  assert.deepEqual(plan({ message: msg({ chat: { id: -100999, type: 'supergroup' } }) }, { group: GROUP }), {});
  assert.deepEqual(plan({ edited_message: msg() }, { group: GROUP }), {});
  assert.deepEqual(plan({ message: msg() }, { group: '' }), {}, 'sem o id do grupo, nada é guardado');
});

test('/relato guarda e responde com o número; vazio pede o texto; cota cheia avisa', () => {
  const p = plan({ message: msg({ text: '/relato a tela ficou preta' }) }, { group: GROUP });
  assert.equal(p.save.text, 'a tela ficou preta');
  assert.match(p.reply({ ok: true, n: 12 }).text, /nº 12/);
  assert.match(p.reply({ ok: false, limited: true }).text, /Amanhã/);
  assert.match(plan({ message: msg({ text: '/relato' }) }, { group: GROUP }).reply().text, /Escreva o relato/);
  const en = plan({ message: msg({ text: '/report black screen', from: { id: 5, language_code: 'en' } }) }, { group: GROUP });
  assert.match(en.reply({ ok: true, n: 2 }).text, /#2/);
});

test('/instalar com e sem o link do Grupo do Google; no privado também responde', () => {
  const g = plan({ message: msg({ text: '/instalar' }) }, { group: GROUP, joinUrl: 'https://groups.google.com/g/x' }).reply();
  assert.match(g.text, /groups\.google\.com\/g\/x/);
  assert.match(g.text, /play\.google\.com\/apps\/testing\/tv\.sofaly\.launcher/);
  assert.match(g.text, /14 dias/);
  const priv = plan({ message: msg({ chat: { id: 42, type: 'private' }, text: '/instalar' }) }, { group: GROUP }).reply();
  assert.match(priv.text, /organizador/);
  const conversa = plan({ message: msg({ chat: { id: 42, type: 'private' }, text: 'oi, tudo bem com o app?' }) }, { group: GROUP });
  assert.equal(conversa.save, undefined, 'no privado nada vira relato');
  assert.match(conversa.reply().text, /grupo do teste/);
});

test('/status usa o mesmo health profundo do monitor e nunca mostra chave', () => {
  assert.match(statusText({ PODCASTINDEX_API_KEY: 'k', PODCASTINDEX_API_SECRET: 's' }, 'pt'), /partes paradas[\s\S]*clima/);
  const all = { PODCASTINDEX_API_KEY: 'k', PODCASTINDEX_API_SECRET: 's', OPEN_MODELS_KEY: 'o', WEATHERAPI_KEY: 'w', AI: {},
    COMMUNITY: {}, COMMUNITY_SALT: 'x', MAILBOX: {}, PAIRING: {}, FLEET: {} };
  assert.match(statusText(all, 'pt'), /tudo funcionando/);
  const p = plan({ message: msg({ text: '/status' }) }, { group: GROUP });
  assert.ok(!p.reply(null, { PODCASTINDEX_API_KEY: 'segredo' }).text.includes('segredo'));
});

test('novo membro ganha boas-vindas com o /instalar', () => {
  const p = plan({ message: msg({ text: undefined, new_chat_members: [{ id: 9, first_name: 'Bia', language_code: 'pt' }] }) }, { group: GROUP });
  assert.match(p.reply().text, /Bia.*\/instalar/);
  assert.deepEqual(plan({ message: msg({ text: undefined, new_chat_members: [{ id: 9, is_bot: true }] }) }, { group: GROUP }), {});
});

test('webhook: segredo errado é 401, sem segredo configurado é 503', async () => {
  const { env } = fakeEnv();
  assert.equal((await handleWebhook(hook({ message: msg() }, 'errado'), env)).status, 401);
  assert.equal((await handleWebhook(hook({ message: msg() }, null), env)).status, 401);
  assert.equal((await handleWebhook(hook({ message: msg() }), { ...env, TELEGRAM_WEBHOOK_SECRET: '' })).status, 503);
});

test('webhook: guarda limpo, sem nome nem @usuário, e devolve a reação', async () => {
  const { env, rows } = fakeEnv();
  const r = await handleWebhook(hook({ message: msg({ text: 'Travou de novo, falei com @fulano_tal, meu email ana@x.com' }) }), env);
  assert.equal(r.status, 200);
  assert.equal((await r.json()).method, 'setMessageReaction');
  assert.equal(rows.length, 1);
  assert.match(rows[0].device, /^tg-[0-9a-f]{12}$/);
  assert.equal(rows[0].kind, 'tester');
  assert.ok(!rows[0].text.includes('fulano') && !rows[0].text.includes('ana@'), rows[0].text);
  assert.deepEqual(Object.keys(rows[0]).sort(), ['device', 'kind', 'text']);
  assert.ok(!JSON.stringify(rows).includes('Ana') && !JSON.stringify(rows).includes('42'));
});

test('webhook: JSON quebrado ainda responde 200 (senão o Telegram repete para sempre)', async () => {
  const { env } = fakeEnv();
  const req = new Request('https://x/v1/telegram/webhook', { method: 'POST', headers: { 'x-telegram-bot-api-secret-token': SECRET }, body: '{' });
  assert.equal((await handleWebhook(req, env)).status, 200);
});

test('webhook: contagem só das enquetes que o bot mandou', async () => {
  const { env, polls } = fakeEnv();
  polls.set('p1', { counts: [0, 0] });
  await handleWebhook(hook({ poll: { id: 'p1', options: [{ text: 'a', voter_count: 2 }, { text: 'b', voter_count: 1 }], total_voter_count: 3, is_closed: false } }), env);
  assert.deepEqual(polls.get('p1').counts, [2, 1]);
  await handleWebhook(hook({ poll: { id: 'outra', options: [{ voter_count: 5 }] } }), env);
  assert.equal(polls.has('outra'), false);
});

test('a TV não consegue gravar relato "tester" pela rota dela', async () => {
  const r = await handleReportPost(new TextEncoder().encode('{"kind":"tester","text":"oi"}'), { REPORTS: {} }, 'id');
  assert.equal(r.status, 400);
});

test('o que mudou: itens limpos, no máximo 15, versão estranha some', () => {
  const t = newsText('475100', ['Novo   relógio\n na tela', '', 'x'.repeat(400)]);
  assert.match(t, /^Nova versão de teste do Sofaly \(475100\)/);
  assert.match(t, /• Novo relógio na tela/);
  assert.ok(!t.includes('x'.repeat(301)));
  assert.equal(newsText('1', []), null);
  assert.doesNotMatch(newsText('<b>', ['a']), /<b>/);
  assert.equal(newsText('1', Array.from({ length: 20 }, (_, i) => `item ${i}`)).split('• ').length - 1, 15);
});

test('announce: token, dry_run e chamada ao Telegram sem vazar o token', async () => {
  const env = { TELEGRAM_ANNOUNCE_TOKEN: 'tok', TELEGRAM_GROUP_ID: GROUP, TELEGRAM_BOT_TOKEN: '123:abc' };
  const post = (body, auth = 'Bearer tok') => new Request('https://x/v1/telegram/announce', { method: 'POST', headers: { authorization: auth }, body: JSON.stringify(body) });
  assert.equal((await handleAnnounce(post({ items: ['a'] }, 'Bearer outro'), env)).status, 401);
  const dry = await (await handleAnnounce(post({ version: '9', items: ['a'], dry_run: true }), env, () => { throw new Error('não devia chamar'); })).json();
  assert.equal(dry.dry_run, true);
  let chamado;
  const r = await handleAnnounce(post({ version: '9', items: ['a'] }), env, async (url, init) => {
    chamado = { url, body: JSON.parse(init.body) };
    return new Response(JSON.stringify({ ok: true, result: { message_id: 1 } }));
  });
  assert.equal(r.status, 200);
  assert.equal(chamado.url, 'https://api.telegram.org/bot123:abc/sendMessage');
  assert.equal(chamado.body.chat_id, GROUP);
  const falha = await handleAnnounce(post({ items: ['a'] }), env, async () => new Response(JSON.stringify({ ok: false, description: 'chat not found' })));
  assert.equal(falha.status, 502);
  assert.ok(!(await falha.text()).includes('123:abc'));
});

test('enquetes da semana: desligadas por padrão; ligadas, mandam 3 anônimas e guardam os ids', async () => {
  const { env, polls } = fakeEnv({ TELEGRAM_BOT_TOKEN: '1:a' });
  assert.equal((await weeklyPolls(env, 0, () => { throw new Error('não devia chamar'); })).skipped, true);
  let i = 0;
  const enviados = [];
  const r = await weeklyPolls({ ...env, TESTER_POLLS: '1' }, 0, async (url, init) => {
    enviados.push(JSON.parse(init.body));
    return new Response(JSON.stringify({ ok: true, result: { poll: { id: `p${++i}` } } }));
  });
  assert.deepEqual(r, { ok: true, sent: 3 });
  assert.equal(polls.size, 3);
  assert.ok(enviados.every((b) => b.is_anonymous === true && b.question.length <= 300 && b.options.length <= 12));
  assert.equal(WEEKLY.length, 3);
});

test('/id responde o id do grupo só enquanto TELEGRAM_GROUP_ID não existe', () => {
  assert.equal(plan({ message: msg({ text: '/id' }) }, { group: '' }).reply().text, `TELEGRAM_GROUP_ID = ${GROUP}`);
  assert.deepEqual(plan({ message: msg({ text: '/id' }) }, { group: GROUP }), {});
  assert.deepEqual(plan({ message: msg({ text: '/id', chat: { id: 42, type: 'private' } }) }, { group: '' }), {});
});

test('e-mail com domínio comprido não vira "maria.silva<user>.com" (scrub antes do @usuário)', async () => {
  const { env, rows } = fakeEnv();
  await handleWebhook(hook({ message: msg({ text: 'meu email é maria.silva@gmail.com e falei com @fulano_tal' }) }), env);
  assert.equal(rows.length, 1);
  assert.ok(!rows[0].text.includes('maria') && !rows[0].text.includes('fulano'), rows[0].text);
  assert.match(rows[0].text, /<email>/);
  assert.match(rows[0].text, /<user>/);
});

test('admin anônimo (GroupAnonymousBot + sender_chat) é ouvido; post automático do canal vinculado não', () => {
  const anon = { from: { id: 1087968824, is_bot: true, first_name: 'Group', username: 'GroupAnonymousBot' },
    sender_chat: { id: Number(GROUP), type: 'supergroup' } };
  const p = plan({ message: msg({ ...anon, text: '/relato a tela ficou preta' }) }, { group: GROUP });
  assert.deepEqual(p.save, { author: `chat:${GROUP}`, text: 'a tela ficou preta' });
  assert.match(plan({ message: msg({ ...anon, chat: { id: -4001, type: 'group' }, text: '/id' }) }, { group: '' }).reply().text, /-4001/);
  const canal = { from: { id: 777000, is_bot: false, first_name: 'Telegram' }, sender_chat: { id: -1009, type: 'channel' }, is_automatic_forward: true };
  assert.deepEqual(plan({ message: msg({ ...canal, text: 'Novidade do canal com texto comprido' }) }, { group: GROUP }), {});
});

test('grupo que virou supergrupo: o bot avisa o id novo no grupo novo e o webhook registra no log', async () => {
  const OLD = '-4001234';
  const NEW = -1009876543210;
  const velho = plan({ message: msg({ chat: { id: Number(OLD), type: 'group' }, text: undefined, migrate_to_chat_id: NEW }) }, { group: OLD });
  assert.deepEqual(velho.migrated, { from: OLD, to: String(NEW) });
  const novo = plan({ message: msg({ chat: { id: NEW, type: 'supergroup' }, text: undefined, migrate_from_chat_id: Number(OLD) }) }, { group: OLD });
  assert.deepEqual(novo.migrated, { from: OLD, to: String(NEW) });
  assert.equal(novo.reply().text, `TELEGRAM_GROUP_ID = ${NEW}`);
  assert.equal(novo.reply().chat_id, NEW);
  // de outro grupo qualquer: silêncio
  assert.deepEqual(plan({ message: msg({ chat: { id: NEW, type: 'supergroup' }, text: undefined, migrate_from_chat_id: -4999 }) }, { group: OLD }), {});
  const { env } = fakeEnv({ TELEGRAM_GROUP_ID: OLD });
  const logs = [];
  const orig = console.log;
  console.log = (...a) => logs.push(a.join(' '));
  try {
    const r = await handleWebhook(hook({ message: msg({ chat: { id: NEW, type: 'supergroup' }, text: undefined, migrate_from_chat_id: Number(OLD) }) }), env);
    assert.equal((await r.json()).text, `TELEGRAM_GROUP_ID = ${NEW}`);
  } finally { console.log = orig; }
  assert.ok(logs.some((l) => l.includes('TELEGRAM_GROUP_ID mudou') && l.includes(String(NEW))), logs.join('\n'));
});

test('resposta só leva message_thread_id em tópico de fórum (reply em supergrupo comum também traz o campo)', () => {
  const reply = plan({ message: msg({ text: '/relato a tela ficou preta', message_thread_id: 5, reply_to_message: { message_id: 5 } }) }, { group: GROUP });
  assert.equal('message_thread_id' in reply.reply({ ok: true, n: 1 }), false);
  const topico = plan({ message: msg({ text: '/relato a tela ficou preta', message_thread_id: 5, is_topic_message: true }) }, { group: GROUP });
  assert.equal(topico.reply({ ok: true, n: 1 }).message_thread_id, 5);
});

test('cron das enquetes: sexta por abreviação e igual nos dois wrangler.toml (na Cloudflare 5 = quinta)', () => {
  assert.equal(WEEKLY_CRON, '0 21 * * FRI');
  for (const f of ['../wrangler.toml', '../../../wrangler.toml']) {
    const crons = /^crons = \[(.*)\]$/m.exec(readFileSync(new URL(f, import.meta.url), 'utf8'))[1];
    assert.ok(crons.includes(`"${WEEKLY_CRON}"`), f);
  }
});
