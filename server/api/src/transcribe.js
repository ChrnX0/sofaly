// Texto da fala gerado na nuvem (proposta C do Ouvir, 21/11/2026). Rotas públicas:
//   POST /v1/transcribe?lang=pt     corpo = um pedaço de MP3 em Base64 (texto puro, até ~2,6 MB = ~2 min de áudio)
//                                    resposta: {"segments":[{"start":0.0,"end":3.2,"text":"…"}]} (tempos no pedaço)
//   POST /v1/summary?lang=pt        corpo = {"title":"…","text":"…"} (até 24 mil letras) → {"summary":"…","ads":[[ini,fim],…]}
// Por quê: só uma parte dos podcasts publica a transcrição (podcast:transcript); a TV pede a dos outros aqui.
// Grátis de verdade: o Workers AI dá 10.000 neurônios por dia. No Workers Paid (a conta de hoje) o que passa disso é
// cobrado, então quem para é o teto daqui (reserveAi em quota.js). O Whisper turbo gasta 46,63 neurônios por minuto de
// áudio, então ~3,5 h de áudio por dia para todas as TVs. A TV também tem um teto próprio por dia (TranscricaoNuvem.kt). Acabou a cota: 429, a TV diz "volte amanhã".
// Por que o Base64 já vem pronto da TV: codificar 2 MB aqui gasta CPU do Worker (cobrada) em todo pedido. Assim o corpo
// passa direto para o modelo.
// Privacidade: só áudio de podcast público e o texto dele; nada da casa. Workers AI não guarda o pedido (zero retention).

import { readTextCapped } from './body.js';
import { homeNet } from './community.js';
import { reserveAi } from './quota.js';

export const MAX_B64 = 2_800_000;   // ~2 MB de MP3
export const MAX_TEXT = 24_000;
const WHISPER = '@cf/openai/whisper-large-v3-turbo';
const LLM = '@cf/meta/llama-3.1-8b-instruct-fast';

const reply = (obj, status = 200) => new Response(JSON.stringify(obj), {
  status, headers: { 'content-type': 'application/json', 'cache-control': 'no-store' },
});

export function cleanLang(lang) {
  const l = String(lang ?? '').trim().toLowerCase().slice(0, 2);
  return /^[a-z]{2}$/.test(l) ? l : '';
}

/** Base64 válido (o que o modelo aceita): só o alfabeto e o "=" no fim. */
export function looksBase64(s) {
  return s.length > 0 && s.length % 4 === 0 && /^[A-Za-z0-9+/]+={0,2}$/.test(s.slice(0, 4096)) && /^[A-Za-z0-9+/]*={0,2}$/.test(s.slice(-4096));
}

/** Os trechos do Whisper, só o que a TV usa, com tempo em segundos e sem texto vazio. */
export function cleanSegments(res) {
  const segs = Array.isArray(res?.segments) ? res.segments : [];
  return segs.map((s) => ({ start: Number(s.start), end: Number(s.end), text: String(s.text ?? '').trim() }))
    .filter((s) => Number.isFinite(s.start) && Number.isFinite(s.end) && s.text).slice(0, 2000);
}

/** Lê a resposta do modelo de texto: {"summary": "...", "ads": [[ini, fim]]}; o que vier fora disso é descartado. */
export function parseSummary(raw) {
  // O Workers AI devolve `response` JÁ COMO OBJETO quando a saída do modelo é um JSON válido (doc "JSON Mode"); antes
  // String(objeto) virava "[object Object]" e o resumo saía sempre vazio.
  // Formato OpenAI (chat-completion): o texto está em choices[0].message.content; `response` é só um getter de
  // compatibilidade que pode sumir. Lemos o formato oficial primeiro e caímos em `response` (formato antigo).
  let r = raw;
  if (raw && typeof raw === 'object') {
    const c = raw.choices?.[0]?.message?.content;
    r = c !== undefined && c !== null && c !== '' ? c : raw.response;
  }
  let o = {};
  if (r && typeof r === 'object') o = r;
  else {
    const m = String(r ?? '').match(/\{[\s\S]*\}/);
    try { o = m ? JSON.parse(m[0]) : {}; } catch { o = {}; }
  }
  const summary = String(o.summary ?? '').replace(/\s+/g, ' ').trim().slice(0, 1200);
  const ads = (Array.isArray(o.ads) ? o.ads : [])
    .map((a) => (Array.isArray(a) ? [Number(a[0]), Number(a[1])] : null))
    .filter((a) => a && Number.isFinite(a[0]) && Number.isFinite(a[1]) && a[1] > a[0] && a[1] - a[0] <= 300)
    .slice(0, 20);
  return { summary, ads };
}

const NOMES = { pt: 'Portuguese', es: 'Spanish', fr: 'French', de: 'German', it: 'Italian', pl: 'Polish', ru: 'Russian',
  tr: 'Turkish', ar: 'Arabic', hi: 'Hindi', id: 'Indonesian', ja: 'Japanese', ko: 'Korean', zh: 'Chinese', en: 'English' };

export function summaryPrompt(title, text, lang) {
  const idioma = NOMES[lang] ?? 'English';
  return [
    { role: 'system', content: 'You summarize podcast episodes for a TV screen read by older people. Answer ONLY with JSON: ' +
      '{"summary": "<3 to 5 short sentences in ' + idioma + ', plain words, no lists>", "ads": [[startSeconds, endSeconds], ...]}. ' +
      '"ads" are paid sponsor reads or advertisements in the transcript (each line starts with its time in seconds); ' +
      'leave it empty when unsure. Never invent facts that are not in the transcript.' },
    { role: 'user', content: `Episode: ${title}\n\nTranscript:\n${text}` },
  ];
}

// Limite por minuto por IP da IA paga. Sem binding (teste, dev) deixa passar; se o limitador falhar, RECUSA (mesma regra do
// limitador da WeatherAPI): deixar passar sem teto era gasto aberto no Workers AI. Registra o erro.
async function allowed(limiter, key) {
  if (!limiter) return true;
  try { return (await limiter.limit({ key })).success === true; } catch (e) {
    console.error('transcribe: limitador por IP fora do ar, pedido recusado:', String(e?.message ?? e));
    return false;
  }
}

// Neurônios (li em developers.cloudflare.com/workers-ai/platform/pricing, 24/12/2026).
const WHISPER_PER_MIN = 46.63;
/** Antes da resposta só se sabe o tamanho: conta como MP3 a 64 kbps (a 128 kbps sobra, e o acerto devolve). */
export const audioNeurons = (b64Length) => (b64Length * 0.75 * 8 / 64_000 / 60) * WHISPER_PER_MIN;
/** Resumo: entrada a ~3 letras por token (4.119 por milhão) e os 500 tokens de saída do teto (34.868 por milhão). */
export const summaryNeurons = (chars) => ((chars + 1_200) / 3 * 4_119 + 500 * 34_868) / 1e6;

const quotaError = (e) => /quota|limit|neuron|429|capacity/i.test(String(e?.message ?? e));

// AI Gateway da Cloudflare (opcional). Porquê: o Workers AI direto não mostra quantos pedidos, quanto custo nem quanto
// cache. Para quê: o gateway dá painel de uso, limite e cache sem mudar o resultado. Como: o Paulo cria o gateway no painel
// e coloca o id em AI_GATEWAY_ID (fora de [vars], como DISABLED). Ausente = chamada direta, igual a antes.
// ATENÇÃO: o gateway guarda prompt e resposta (aqui: áudio e texto de podcast) enquanto "Logging" estiver ligado nele;
// desligar o log de conteúdo no painel do gateway antes de pôr o id.
export function gatewayOptions(env) {
  const id = String(env?.AI_GATEWAY_ID ?? '').trim();
  return id ? { gateway: { id } } : undefined;
}

export async function handleTranscribe(kind, req, url, env, { ip, take = async () => true }) {
  if (!env.AI) return reply({ error: 'unavailable' }, 503);
  if (!(await allowed(env.TRANSCRIBE_IP_LIMITER, `ip:${homeNet(ip)}`))) return reply({ error: 'rate limited' }, 429);
  const lang = cleanLang(url.searchParams.get('lang'));
  // A cota do dia (por aparelho e por rede, src/quota.js) só conta pedido válido, logo antes da IA: antes, resumo curto
  // demais, Base64 ruim ou corpo grande gastava 1 dos 40 resumos do dia e ainda voltava 400/413 (caça 02/12/2026).
  if (kind === 'transcribe') {
    const raw = await readTextCapped(req, MAX_B64 + 1024);   // folga para espaços e quebras que o trim tira
    if (raw === null) return reply({ error: 'too large' }, 413);
    const audio = raw.trim();
    if (audio.length > MAX_B64) return reply({ error: 'too large' }, 413);
    if (!looksBase64(audio)) return reply({ error: 'bad audio' }, 400);
    if (!(await take(kind))) return reply({ error: 'quota' }, 429);
    const settle = await reserveAi(env, audioNeurons(audio.length));
    if (!settle) return reply({ error: 'quota' }, 429);
    try {
      const res = await env.AI.run(WHISPER, { audio, task: 'transcribe', vad_filter: true, ...(lang ? { language: lang } : {}) }, gatewayOptions(env));
      // A duração de verdade vem na resposta; sem ela, fica a estimativa.
      const sec = Number(res?.transcription_info?.duration);
      if (Number.isFinite(sec) && sec > 0) await settle(sec / 60 * WHISPER_PER_MIN);
      return reply({ segments: cleanSegments(res) });
    } catch (e) {
      await settle(0);   // o modelo não respondeu: devolve a reserva
      return quotaError(e) ? reply({ error: 'quota' }, 429) : reply({ error: 'failed' }, 502);
    }
  }
  // summary
  const raw = await readTextCapped(req, MAX_TEXT * 4 + 2048);
  if (raw === null) return reply({ error: 'too large' }, 413);
  let body = {};
  try { body = JSON.parse(raw); } catch { return reply({ error: 'bad json' }, 400); }
  // JSON válido que não é objeto ("null", "3", "[]"): body.text quebrava com 500 (caça de defeitos 02/12/2026).
  if (!body || typeof body !== 'object' || Array.isArray(body)) return reply({ error: 'bad json' }, 400);
  const text = String(body.text ?? '').slice(0, MAX_TEXT);
  if (text.length < 200) return reply({ error: 'too short' }, 400);
  if (!(await take(kind))) return reply({ error: 'quota' }, 429);
  const settle = await reserveAi(env, summaryNeurons(text.length));
  if (!settle) return reply({ error: 'quota' }, 429);
  try {
    const res = await env.AI.run(LLM, { messages: summaryPrompt(String(body.title ?? '').slice(0, 200), text, lang || 'en'), max_tokens: 500 }, gatewayOptions(env));
    const out = parseSummary(res);
    // Diagnóstico (Observability): forma real da resposta da IA; sem texto de podcast nem do resumo, só tipos e tamanhos.
    console.log(JSON.stringify({ ev: 'summary_ai', rawType: typeof res, responseType: res?.response === null ? 'null' : typeof res?.response, keys: res && typeof res === 'object' ? Object.keys(res).slice(0, 8) : [], emptySummary: !out.summary }));
    return reply(out);
  } catch (e) {
    await settle(0);
    return quotaError(e) ? reply({ error: 'quota' }, 429) : reply({ error: 'failed' }, 502);
  }
}
