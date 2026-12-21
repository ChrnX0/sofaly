// Cabeçalhos de segurança de TODA resposta do api.sofaly.tv (04/12/2026, conferido por curl: só vinham content-type e
// cache-control). A API só fala JSON com apps (nenhum navegador consome), então a política é a mais fechada possível:
//  - nosniff: o navegador não "adivinha" outro tipo para o corpo.
//  - HSTS de 1 ano, sem includeSubDomains (mesma regra do site: os nomes <id>.lan.sofaly.tv das TVs não ficam presos).
//  - CSP default-src 'none' + frame-ancestors 'none' e X-Frame-Options DENY: nada daqui é página nem entra em moldura.
//  - Referrer-Policy no-referrer: o endereço nunca vai para outro site.
//  - CORS: DE PROPÓSITO não há Access-Control-Allow-Origin. Nenhuma página lê esta API (os apps não usam CORS), então
//    um navegador de terceiros não consegue ler as respostas; não abrir isto sem decidir quem pode ler.
export const SECURITY_HEADERS = {
  'x-content-type-options': 'nosniff',
  'strict-transport-security': 'max-age=31536000',
  'content-security-policy': "default-src 'none'; frame-ancestors 'none'",
  'x-frame-options': 'DENY',
  'referrer-policy': 'no-referrer',
  'cross-origin-resource-policy': 'same-site',
};

// Devolve a resposta com os cabeçalhos acima (sem sobrescrever um que a rota já tenha posto). A troca de protocolo do
// WebSocket (101) passa direto: ela não pode ser copiada para outra Response.
export function withSecurityHeaders(res) {
  if (res.status === 101 || res.webSocket) return res;
  const out = new Response(res.body, res);
  for (const [k, v] of Object.entries(SECURITY_HEADERS)) if (!out.headers.has(k)) out.headers.set(k, v);
  return out;
}
