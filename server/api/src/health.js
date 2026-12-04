// Saúde do serviço por parte (Brainstorm 26/11/2026, item 25). GET /v1/health é público; ?deep=1 só para quem se identifica
// (revisão de segurança 04/12/2026): o mapa de quais serviços estão sem chave ajuda quem quer atacar o ponto fraco.
//
// Por quê: clima, podcasts, transcrição, plugins e caixa postal moram no mesmo Worker; quando um deles para (chave
// vencida, binding apagado no painel da Cloudflare), a TV só via "não funcionou". Aqui cada serviço diz se tem o que
// precisa para responder (chave e binding presentes). Nunca devolve o valor de uma chave, só true/false. O /v1/health
// sem ?deep continua {ok:true}, para o monitor externo. Quem pede ?deep sem se identificar recebe esse mesmo {ok:true}
// (a TV antiga lê isso como "de pé"; ServicoSofaly.ler).

export function services(env) {
  const has = (v) => typeof v === 'string' ? v.length > 0 : v != null;
  return {
    podcasts: has(env.PODCASTINDEX_API_KEY) && has(env.PODCASTINDEX_API_SECRET),
    weather_open: has(env.OPEN_MODELS_KEY),
    weather_pro: has(env.WEATHERAPI_KEY),
    ai: has(env.AI),
    community: has(env.COMMUNITY) && has(env.COMMUNITY_SALT),
    mailbox: has(env.MAILBOX) && has(env.PAIRING),
    fleet: has(env.FLEET),
  };
}

export function healthBody(env, deep) {
  if (!deep) return { ok: true };
  const s = services(env);
  return { ok: Object.values(s).every(Boolean), services: s };
}

// Quem pode ver o ?deep=1: o monitor (secret HEALTH_TOKEN, header Authorization: Bearer) ou uma TV/celular com pedido
// assinado (mesma assinatura das outras rotas, sem corpo; não gasta cota nem entra na cache de repetição, é só leitura).
export async function deepAllowed(req, env, nowSec, verify) {
  const token = typeof env.HEALTH_TOKEN === 'string' ? env.HEALTH_TOKEN : '';
  const auth = req.headers.get('authorization') ?? '';
  if (token.length >= 16 && auth.startsWith('Bearer ') && sameText(auth.slice(7), token)) return true;
  if (!req.headers.get('x-sofaly-signature')) return false;
  const who = await verify({
    method: req.method, path: new URL(req.url).pathname, headers: req.headers, body: new Uint8Array(0), nowSec,
  });
  return !who.error;
}

// Comparação em tempo constante (o tamanho vaza, o conteúdo não).
function sameText(a, b) {
  const x = new TextEncoder().encode(a), y = new TextEncoder().encode(b);
  if (x.length !== y.length) return false;
  let d = 0;
  for (let i = 0; i < x.length; i++) d |= x[i] ^ y[i];
  return d === 0;
}
