// Leitura do corpo com teto (caça 02/12/2026). Antes, req.arrayBuffer()/req.text() liam o corpo INTEIRO e só depois
// olhavam o tamanho; um POST "chunked" (sem Content-Length) passava pela checagem do cabeçalho como 0 e podia
// encher a memória do isolate (128 MB), derrubando os outros pedidos. Aqui a leitura para em limit + 1 byte.

/** O corpo em bytes, ou null quando passa de [limit] (declarado ou lido). Sem corpo = 0 bytes. */
export async function readCapped(req, limit) {
  const declared = req.headers.get('content-length');
  if (declared !== null && Number(declared) > limit) return null;
  if (!req.body) return new Uint8Array(0);
  const reader = req.body.getReader();
  const parts = [];
  let n = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    n += value.byteLength;
    if (n > limit) {
      try { await reader.cancel(); } catch { /* já fechado */ }
      return null;
    }
    parts.push(value);
  }
  const out = new Uint8Array(n);
  let at = 0;
  for (const p of parts) { out.set(p, at); at += p.byteLength; }
  return out;
}

/** O corpo como texto UTF-8, ou null quando passa de [limit] bytes. */
export async function readTextCapped(req, limit) {
  const b = await readCapped(req, limit);
  return b === null ? null : new TextDecoder().decode(b);
}
