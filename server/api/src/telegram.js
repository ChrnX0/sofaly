// Bot do grupo de testadores do teste fechado da Play (Paulo, 03/12/2026: "o mais autônomo e funcional possível").
// Por quê: a Play pede 12 testadores por 14 dias antes da produção, e o retorno deles se perdia no chat. Como: o Telegram
// manda cada mensagem do grupo para cá (webhook); a mensagem vira um relato "tester" na MESMA fila particular dos
// relatos da TV (src/reports.js: mesma limpeza de e-mail, telefone, IP etc. e cota do dia), e o testador vira um código
// curto (hash do id do Telegram com sal), nunca o nome ou o @usuário.
//
// Rotas:
//   POST /v1/telegram/webhook   só o Telegram: cabeçalho X-Telegram-Bot-Api-Secret-Token = TELEGRAM_WEBHOOK_SECRET
//   POST /v1/telegram/announce  Bearer TELEGRAM_ANNOUNCE_TOKEN: {version, items:[...], dry_run?} posta "o que mudou"
// E no cron de sexta (wrangler.toml), as 3 enquetes da semana (weeklyPolls), só com TESTER_POLLS = "1".
//
// Configuração (nada disso vai no git): secrets TELEGRAM_BOT_TOKEN, TELEGRAM_WEBHOOK_SECRET, TELEGRAM_ANNOUNCE_TOKEN;
// variável TELEGRAM_GROUP_ID (id do grupo, ex.: -1001234567890). Sem o id do grupo, o bot só responde no privado
// (/instalar, /status) e não grava nada. TESTER_JOIN_URL (opcional): link do Grupo do Google dos testadores da Play.
//
// Fatos da Bot API (lidos em core.telegram.org em 03/12/2026): o segredo do webhook vem no cabeçalho
// X-Telegram-Bot-Api-Secret-Token (1-256 caracteres A-Z a-z 0-9 _ -); a resposta do webhook pode ser um método
// ({"method": ...}) sem saber se deu certo; com o modo de privacidade ligado o bot só vê comandos e respostas a ele
// (desligar no BotFather com /setprivacy e adicionar o bot de novo ao grupo, ou fazê-lo administrador); no grupo, no
// máximo 20 mensagens por minuto do bot.

import { cleanReport, deviceTag, sameToken, scrub, store, TESTER_KINDS, TESTER_PREFIX, MAX_TEXT } from './reports.js';
import { readTextCapped } from './body.js';
import { healthBody } from './health.js';
import { quotaFor } from './quota.js';

export const MAX_BODY = 64 * 1024;
/** Mensagem mais curta que isso no grupo é conversa ("ok", "valeu"), não relato. */
export const MIN_TEXT = 12;
export const PACKAGE = 'tv.sofaly.launcher';
export const OPTIN_URL = `https://play.google.com/apps/testing/${PACKAGE}`;
export const STORE_URL = `https://play.google.com/store/apps/details?id=${PACKAGE}`;
const SECRET_RE = /^[A-Za-z0-9_-]{1,256}$/;

/** Português para quem usa o Telegram em português; inglês para o resto. */
export const lang = (user) => (/^pt\b/i.test(user?.language_code ?? '') ? 'pt' : 'en');

const TEXT = {
  pt: {
    help: 'Oi! Sou o bot do teste do Sofaly.\n\n' +
      'Tudo o que você escreve no grupo chega ao time, sem o seu nome. Eu marco com 👀 o que guardei.\n\n' +
      '/instalar: como entrar no teste e instalar na TV\n/relato <texto>: mandar um relato e receber o número dele\n' +
      '/status: se o servidor do Sofaly está funcionando',
    install: (join) => 'Como entrar no teste do Sofaly:\n\n' +
      (join
        ? `1. Entre no grupo do Google dos testadores, com a conta Google que está na sua TV: ${join}\n`
        : '1. Mande em particular para o organizador do teste o e-mail da conta Google que está na sua TV (nunca aqui no grupo).\n') +
      `2. No celular ou no computador, com essa mesma conta, abra ${OPTIN_URL} e aceite participar do teste.\n` +
      `3. Abra ${STORE_URL}, toque em Instalar e escolha a sua TV. Também dá para procurar "Sofaly" na Play Store da TV ` +
      '(pode levar algumas horas depois do passo 2).\n' +
      '4. Use o Sofaly um pouco todo dia e conte aqui o que travou, o que ficou lento e o que você gostou.\n\n' +
      'Importante: fique no teste por pelo menos 14 dias seguidos, sem sair.',
    saved: (n) => `Recebido, nº ${n}. Obrigado!`,
    empty: 'Escreva o relato depois do comando, assim: /relato a TV travou ao abrir o YouTube',
    limit: 'Por hoje já recebi muitos relatos seus. Amanhã eu volto a guardar. Obrigado!',
    down: 'Não consegui guardar agora. Tente de novo daqui a pouco.',
    statusOk: 'Servidor do Sofaly: tudo funcionando ✅',
    statusBad: (list) => `Servidor do Sofaly: no ar, mas com partes paradas ⚠️\n${list}`,
    welcome: (name) => `Bem-vindo(a) ao teste do Sofaly${name ? `, ${name}` : ''}! Para instalar, mande /instalar.`,
    news: (v, items) => `Nova versão de teste do Sofaly${v ? ` (${v})` : ''}. O que mudou:\n\n` +
      items.map((i) => `• ${i}`).join('\n') +
      '\n\nA Play atualiza sozinha em algumas horas. Para adiantar: Play Store da TV > Gerenciar apps > Atualizar.',
    private: 'Os relatos são guardados só quando enviados no grupo do teste. Aqui eu respondo /instalar e /status.',
  },
  en: {
    help: "Hi! I'm the Sofaly test bot.\n\n" +
      'Everything you write in the group reaches the team, without your name. I mark what I saved with 👀.\n\n' +
      '/install: how to join the test and install it on the TV\n/report <text>: send a report and get its number\n' +
      '/status: whether the Sofaly server is working',
    install: (join) => 'How to join the Sofaly test:\n\n' +
      (join
        ? `1. Join the testers' Google Group with the Google account on your TV: ${join}\n`
        : "1. Send the test organizer, privately, the Google account email that's on your TV (never here in the group).\n") +
      `2. On your phone or computer, with that same account, open ${OPTIN_URL} and accept the test.\n` +
      `3. Open ${STORE_URL}, tap Install and pick your TV. You can also search "Sofaly" in the TV's Play Store ` +
      '(it can take a few hours after step 2).\n' +
      '4. Use Sofaly a little every day and tell us here what froze, what was slow and what you liked.\n\n' +
      'Important: stay in the test for at least 14 days in a row, without leaving.',
    saved: (n) => `Got it, #${n}. Thank you!`,
    empty: 'Write the report after the command, like this: /report the TV froze when opening YouTube',
    limit: "That's a lot of reports from you today. I'll save them again tomorrow. Thank you!",
    down: "I couldn't save it right now. Please try again in a bit.",
    statusOk: 'Sofaly server: everything working ✅',
    statusBad: (list) => `Sofaly server: up, but some parts are down ⚠️\n${list}`,
    welcome: (name) => `Welcome to the Sofaly test${name ? `, ${name}` : ''}! To install it, send /install.`,
    news: (v, items) => `New Sofaly test version${v ? ` (${v})` : ''}. What changed:\n\n` +
      items.map((i) => `• ${i}`).join('\n') +
      '\n\nPlay updates it on its own within a few hours. To hurry: TV Play Store > Manage apps > Update.',
    private: "Reports are saved only when sent in the test group. Here I answer /install and /status.",
  },
};

const SERVICE_NAMES = {
  pt: { podcasts: 'podcasts', weather_open: 'clima (Básico)', weather_pro: 'clima (Pro)', ai: 'texto da fala e resumos',
    community: 'fichas da comunidade', mailbox: 'celular e TVs da família', fleet: 'ajuda entre casas' },
  en: { podcasts: 'podcasts', weather_open: 'weather (Basic)', weather_pro: 'weather (Pro)', ai: 'speech text and summaries',
    community: 'community cards', mailbox: 'phone and family TVs', fleet: 'help between homes' },
};

/** A resposta do /status, a partir do mesmo health profundo do monitor (src/health.js). */
export function statusText(env, l = 'pt') {
  const h = healthBody(env, true);
  if (h.ok) return TEXT[l].statusOk;
  const down = Object.entries(h.services).filter(([, v]) => !v).map(([k]) => `• ${SERVICE_NAMES[l][k] ?? k}`);
  return TEXT[l].statusBad(down.join('\n'));
}

/** "/relato@SofalyBot texto" -> {cmd: "relato", rest: "texto"}; não é comando -> null. Puro. */
export function parseCommand(text, botName = '') {
  const m = /^\/([A-Za-z_]{1,32})(?:@([A-Za-z0-9_]{3,64}))?(?:\s+([\s\S]*))?$/.exec(String(text ?? '').trim());
  if (!m) return null;
  // Comando para OUTRO bot do grupo ("/start@OutroBot"): não é conosco.
  if (m[2] && botName && m[2].toLowerCase() !== botName.toLowerCase()) return { cmd: '', rest: '', other: true };
  return { cmd: m[1].toLowerCase(), rest: (m[3] ?? '').trim() };
}

const COMMANDS = {
  start: 'help', ajuda: 'help', help: 'help',
  instalar: 'install', install: 'install',
  status: 'status',
  relato: 'report', report: 'report',
};

/** Os métodos que o webhook devolve ao Telegram (a resposta do HTTP executa o método). */
export const replyTo = (msg, text) => ({
  method: 'sendMessage', chat_id: msg.chat.id, text,
  reply_parameters: { message_id: msg.message_id, allow_sending_without_reply: true },
  link_preview_options: { is_disabled: true },
  // Só em tópico de fórum: numa resposta (reply) de supergrupo sem tópicos o message_thread_id também vem, e mandar
  // de volta dá "message thread not found" (some sem log, porque a resposta vai no corpo do webhook).
  ...(msg.is_topic_message && msg.message_thread_id ? { message_thread_id: msg.message_thread_id } : {}),
});
export const react = (msg, emoji) => ({
  method: 'setMessageReaction', chat_id: msg.chat.id, message_id: msg.message_id,
  reaction: [{ type: 'emoji', emoji }],
});

/** Quem escreveu: o testador (from.id) ou o próprio grupo, para admin anônimo (sender_chat). */
export const authorId = (msg) => (msg.sender_chat ? `chat:${msg.sender_chat.id}` : msg.from ? `user:${msg.from.id}` : '');

/**
 * Decide o que fazer com uma atualização do Telegram. Puro: devolve {save?: {author, text}, reply?: (n|null) => método,
 * poll?: {...}}. [group] = o id do grupo (texto); [botName] = @ do bot, sem @ (opcional).
 */
export function plan(update, { group = '', botName = '', joinUrl = '' } = {}) {
  // Contagem das enquetes anônimas que o bot mandou (o Telegram manda "poll" a cada mudança).
  if (update?.poll?.id) {
    const p = update.poll;
    const counts = Array.isArray(p.options) ? p.options.map((o) => (Number.isSafeInteger(o?.voter_count) ? o.voter_count : 0)) : [];
    return { poll: { id: String(p.id), counts, voters: Number.isSafeInteger(p.total_voter_count) ? p.total_voter_count : 0, closed: !!p.is_closed } };
  }
  const msg = update?.message;   // edited_message e o resto: ignorados de propósito (o relato já foi guardado)
  if (!msg?.chat || !Number.isSafeInteger(msg.message_id)) return {};
  // Admin anônimo chega com from = GroupAnonymousBot (is_bot: true) e sender_chat = o grupo: é gente, não bot.
  // Post do canal vinculado repassado ao grupo (is_automatic_forward) não é relato de testador.
  if ((msg.from?.is_bot && !msg.sender_chat) || msg.is_automatic_forward) return {};
  const l = lang(msg.from);
  const inGroup = group !== '' && String(msg.chat.id) === String(group);
  const isPrivate = msg.chat.type === 'private';
  // Grupo básico que virou supergrupo (bot admin, histórico visível, tópicos...): o id muda para -100... e o bot
  // ficaria mudo sem aviso. O grupo antigo recebe migrate_to_chat_id (fica no log); o novo, migrate_from_chat_id, e o
  // bot responde lá o valor novo de TELEGRAM_GROUP_ID (mesmo formato do /id).
  if (group !== '' && msg.migrate_to_chat_id && inGroup) return { migrated: { from: String(group), to: String(msg.migrate_to_chat_id) } };
  if (group !== '' && msg.migrate_from_chat_id && String(msg.migrate_from_chat_id) === String(group)) {
    return { migrated: { from: String(group), to: String(msg.chat.id) }, reply: () => replyTo(msg, `TELEGRAM_GROUP_ID = ${msg.chat.id}`) };
  }
  // Configuração: antes de existir TELEGRAM_GROUP_ID, "/id" no grupo responde o id dele (é o valor da variável).
  if (!inGroup && !isPrivate && group === '' && /^\/id(@[A-Za-z0-9_]+)?$/.test(String(msg.text ?? '').trim())) {
    return { reply: () => replyTo(msg, `TELEGRAM_GROUP_ID = ${msg.chat.id}`) };
  }
  if (!inGroup && !isPrivate) return {};   // outro grupo onde alguém pôs o bot: silêncio

  if (inGroup && Array.isArray(msg.new_chat_members)) {
    const people = msg.new_chat_members.filter((u) => !u?.is_bot);
    if (!people.length) return {};
    const name = people.length === 1 ? String(people[0].first_name ?? '').slice(0, 40) : '';
    return { reply: () => replyTo(msg, TEXT[lang(people[0])].welcome(name)) };
  }

  const text = typeof msg.text === 'string' ? msg.text : typeof msg.caption === 'string' ? msg.caption : '';
  const c = parseCommand(text, botName);
  if (c?.other) return {};
  const action = c ? COMMANDS[c.cmd] : null;
  if (c && !action) return {};   // comando desconhecido: nada (pode ser de outro bot sem @)

  if (action === 'help') return { reply: () => replyTo(msg, TEXT[l].help) };
  if (action === 'install') return { reply: () => replyTo(msg, TEXT[l].install(joinUrl)) };
  if (action === 'status') return { reply: (_, env) => replyTo(msg, statusText(env, l)) };
  if (!inGroup) return isPrivate && text ? { reply: () => replyTo(msg, TEXT[l].private) } : {};

  const author = authorId(msg);
  if (!author) return {};
  if (action === 'report') {
    if (!c.rest) return { reply: () => replyTo(msg, TEXT[l].empty) };
    return { save: { author, text: c.rest }, reply: (r) => replyTo(msg, r.ok ? TEXT[l].saved(r.n) : r.limited ? TEXT[l].limit : TEXT[l].down) };
  }
  // Mensagem comum no grupo: guarda e marca com 👀 (sem responder, para o grupo não virar eco do bot).
  if (text.trim().length < MIN_TEXT) return {};
  return { save: { author, text }, reply: (r) => (r.ok ? react(msg, '👀') : null) };
}

const json = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});

/** Guarda um relato de testador na fila particular. {ok, n} | {ok:false, limited} | {ok:false}. */
export async function saveTester(env, author, text, now = Date.now()) {
  // @usuário citado na mensagem também é nome de gente: vira marcador. O scrub vem ANTES: senão "maria.silva@gmail.com"
  // virava "maria.silva<user>.com" e o e-mail (sem @) escapava da limpeza. O cleanReport limpa de novo (idempotente).
  const clean = cleanReport({ kind: 'tester', text: scrub(String(text).slice(0, MAX_TEXT * 2)).replace(/@[A-Za-z0-9_]{4,32}\b/g, '<user>') }, TESTER_KINDS);
  if (!clean || !clean.text) return { ok: false };
  const r = { kind: clean.kind, text: clean.text };   // o resto dos campos é da TV (versão, modelo...): vazio aqui
  const tag = TESTER_PREFIX + await deviceTag(author, env.REPORTS_SALT || 'sofaly-reports-v1');
  // Cota do dia por testador (DAILY.tester em quota.js); a "rede" é o Telegram inteiro, com teto 50x maior.
  if (!(await quotaFor(env, tag, 'telegram')('tester'))) return { ok: false, limited: true };
  try {
    const saved = await store(env).add(tag, r, now);
    return saved.ok ? { ok: true, n: saved.n } : { ok: false };
  } catch (e) { console.error('telegram: relato não gravado', e?.name); return { ok: false }; }
}

/** POST /v1/telegram/webhook. Sempre 200 para o Telegram (senão ele reenvia), menos segredo errado/ausente. */
export async function handleWebhook(req, env) {
  const secret = env.TELEGRAM_WEBHOOK_SECRET;
  if (!secret || !SECRET_RE.test(secret) || !env.REPORTS) return json({ error: 'unavailable' }, 503);
  if (!sameToken(req.headers.get('x-telegram-bot-api-secret-token') ?? '', secret)) return json({ error: 'unauthorized' }, 401);
  const text = await readTextCapped(req, MAX_BODY);
  if (text === null) return json({ ok: true });
  let update; try { update = JSON.parse(text); } catch { return json({ ok: true }); }
  const p = plan(update, { group: env.TELEGRAM_GROUP_ID ?? '', botName: env.TELEGRAM_BOT_NAME ?? '', joinUrl: env.TESTER_JOIN_URL ?? '' });
  if (p.migrated) console.log(`telegram: o grupo virou supergrupo; TELEGRAM_GROUP_ID mudou de ${p.migrated.from} para ${p.migrated.to}`);
  if (p.poll) {
    try { await store(env).setPollCounts(p.poll.id, p.poll.counts, p.poll.voters, p.poll.closed); } catch (e) { console.error('telegram: contagem não gravada', e?.name); /* fica a antiga */ }
    return json({ ok: true });
  }
  const result = p.save ? await saveTester(env, p.save.author, p.save.text) : null;
  const method = p.reply ? p.reply(result, env) : null;
  return method ? json(method) : json({ ok: true });
}

/** Chamada à Bot API (só para o que não cabe na resposta do webhook: aviso de versão e enquetes). */
export async function telegramCall(env, method, payload, fetcher = fetch) {
  if (!env.TELEGRAM_BOT_TOKEN) return { ok: false, description: 'no token' };
  try {
    const r = await fetcher(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(payload),
    });
    const body = await r.json().catch(() => ({}));
    // Nunca devolve o token: só ok, código e descrição do Telegram.
    return { ok: !!body.ok, result: body.result, error_code: body.error_code, description: body.description };
  } catch { return { ok: false, description: 'network' }; }
}

/** O texto de "o que mudou" (puro): limpa, corta e limita os itens. */
export function newsText(version, items, l = 'pt') {
  const v = /^[\w.+ ()-]{1,40}$/.test(String(version ?? '')) ? String(version) : '';
  const list = (Array.isArray(items) ? items : []).map((i) => String(i ?? '').replace(/\s+/g, ' ').trim().slice(0, 300))
    .filter(Boolean).slice(0, 15);
  if (!list.length) return null;
  return TEXT[l].news(v, list).slice(0, 4000);
}

/** POST /v1/telegram/announce (o workflow do GitHub, com o TELEGRAM_ANNOUNCE_TOKEN). */
export async function handleAnnounce(req, env, fetcher = fetch) {
  const token = env.TELEGRAM_ANNOUNCE_TOKEN;
  if (!token || !env.TELEGRAM_GROUP_ID) return json({ error: 'unavailable' }, 503);
  if (!sameToken((req.headers.get('authorization') ?? '').replace(/^Bearer\s+/i, ''), token)) return json({ error: 'unauthorized' }, 401);
  const text = await readTextCapped(req, 32 * 1024);
  if (text === null) return json({ error: 'too large' }, 413);
  let o; try { o = JSON.parse(text); } catch { return json({ error: 'json' }, 400); }
  const message = newsText(o?.version, o?.items, o?.lang === 'en' ? 'en' : 'pt');
  if (!message) return json({ error: 'items' }, 400);
  if (o.dry_run === true) return json({ ok: true, dry_run: true, text: message });
  const r = await telegramCall(env, 'sendMessage', { chat_id: env.TELEGRAM_GROUP_ID, text: message, link_preview_options: { is_disabled: true } }, fetcher);
  return json({ ok: r.ok, error: r.ok ? undefined : r.description }, r.ok ? 200 : 502);
}

/** As 3 perguntas da enquete semanal (anônimas: o bot recebe só a contagem). Até 300 caracteres a pergunta. */
export const WEEKLY = [
  { question: 'Em quantos dias desta semana você usou o Sofaly?', options: ['Nenhum', '1 ou 2', '3 a 5', '6 ou 7'] },
  { question: 'Como foi o Sofaly na sua TV nesta semana?', options: ['Sem problemas', 'Travou ou fechou 1 ou 2 vezes', 'Travou ou fechou várias vezes', 'Não consegui usar'] },
  { question: 'Você recomendaria o Sofaly a um amigo?', options: ['Sim', 'Talvez', 'Ainda não'] },
];

/** Cron de sexta: manda as 3 enquetes ao grupo e guarda os ids (só com TESTER_POLLS = "1"). */
export async function weeklyPolls(env, now = Date.now(), fetcher = fetch) {
  if (env.TESTER_POLLS !== '1' || !env.TELEGRAM_GROUP_ID || !env.TELEGRAM_BOT_TOKEN || !env.REPORTS) return { ok: false, skipped: true };
  const sent = [];
  let why = '';
  for (const q of WEEKLY) {
    const r = await telegramCall(env, 'sendPoll', {
      chat_id: env.TELEGRAM_GROUP_ID, question: q.question, options: q.options.map((text) => ({ text })), is_anonymous: true,
    }, fetcher);
    const id = r.ok ? r.result?.poll?.id : null;
    if (id) { await store(env).addPoll(id, now, q.question, q.options); sent.push(String(id)); } else why = r.description ?? 'no poll id';
  }
  // O retorno do cron não aparece em lugar nenhum: sem isto, uma sexta sem enquete passava calada.
  if (sent.length < WEEKLY.length) console.error(`telegram: ${sent.length} de ${WEEKLY.length} enquetes enviadas`, why);
  return { ok: sent.length === WEEKLY.length, sent: sent.length };
}

/**
 * O cron da semana (wrangler.toml): sexta 21:00 UTC = 18:00 em Brasília. Dia pela abreviação, não por número: na
 * Cloudflare 1 = domingo (não 0), e o "5" de antes disparou na quinta 03/12/2026. Tem que ser igual, letra por letra, ao
 * de wrangler.toml (event.cron chega com o texto exato).
 */
export const WEEKLY_CRON = '0 21 * * FRI';
