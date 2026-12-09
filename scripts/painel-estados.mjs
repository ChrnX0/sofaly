// Telas do painel que só aparecem em certos momentos (Sofy, 09/12/2026), para as guardas do navegador (painel-navegador.mjs e
// painel-medidas.mjs): o PIN, a primeira configuração, o aviso de confirmar, as permissões, a busca, a prévia e o organizar.
// Antes só as abas eram varridas e o leitor de tela nunca era testado nessas telas. Cada valor é um script que roda na página.
export const ESTADOS = {
  'estado:entrar': `document.getElementById('telaPainel').hidden = true; const t = document.getElementById('telaEntrar'); t.hidden = false;
    const a = document.getElementById('avisoEntrar'); a.hidden = false; a.textContent = 'PIN trocado.';
    const e = document.getElementById('erroEntrar'); e.hidden = false; e.textContent = 'PIN errado.';
    document.getElementById('btnEntrarDigital').hidden = false;`,
  'estado:modal': `const m = document.getElementById('modal'); m.hidden = false; document.getElementById('tituloModal').textContent = 'Reiniciar a TV?';
    document.getElementById('textoModal').textContent = 'Digite o PIN para confirmar.'; document.getElementById('pinModal').hidden = false;
    document.getElementById('progressoModal').hidden = false; document.getElementById('progressoModal').textContent = 'Aguarde…';
    document.getElementById('erroModal').hidden = false; document.getElementById('erroModal').textContent = 'PIN errado.';`,
  'estado:permissoes': `const m = document.getElementById('modalPerm'); m.hidden = false; document.getElementById('tituloPerm').textContent = 'App 1';
    document.getElementById('avisoPerm').textContent = 'Permissões do app.'; document.getElementById('statusPerm').hidden = false;
    document.getElementById('listaPerm').innerHTML = '<label class="linha-perm"><input type="checkbox"> Câmera</label><label class="linha-perm"><input type="checkbox"> Microfone</label>';`,
  'estado:busca': `document.getElementById('caixaBusca').showModal();`,
  'estado:previa': `document.getElementById('tituloPrevia').textContent = 'foto.jpg'; document.getElementById('baixarPrevia').href = '/arquivos/foto.jpg'; document.getElementById('previa').showModal();`,
  'estado:organizar': `document.getElementById('tituloOrganizar').textContent = 'foto.jpg'; document.getElementById('organizar').showModal();`,
};
for (let i = 0; i < 6; i++) ESTADOS['estado:primeira' + (i + 1)] = `document.getElementById('telaPainel').hidden = true; document.getElementById('telaPrimeira').hidden = false;
  document.querySelectorAll('#formPrimeira [data-passo]').forEach((d, j) => { d.hidden = j !== ${i}; });
  document.getElementById('passoPrimeira').textContent = 'Passo ${i + 1} de 6'; document.getElementById('tituloPrimeira').textContent = 'Primeira configuração';`;

// Volta a página ao normal depois de um estado.
export const RESTAURAR_ESTADO = `for (const d of document.querySelectorAll('dialog[open]')) d.close();
  for (const id of ['modal', 'modalPerm', 'telaEntrar', 'telaPrimeira']) document.getElementById(id).hidden = true;
  document.getElementById('telaPainel').hidden = false;`;

// Segunda passada de cada aba (Sofy, 09/12/2026): mostra tudo o que a aba esconde até o dado chegar (avisos de status, fotos, cartões, a barra
// de seleção em lote, as faixas de aviso) para o leitor de tela conferir também o que só aparece depois de uma ação. Marca o que abriu
// em data-revelado para o RESTAURAR_REVELADO devolver ao normal. Só pt/computador: o texto desses itens vem do mesmo HTML nas 27 línguas.
export const REVELAR = `const aba = document.querySelector('.painel-aba:not([hidden])') || document.getElementById('telaPainel');
  const alvos = [...aba.querySelectorAll('[hidden]'), ...document.querySelectorAll('#faixaSofy, #faixaSemTv, #barraLote')];
  for (const el of alvos) {
    if (el.matches('input[type=file], dialog, .modal, [aria-hidden=true]') || el.closest('dialog, [aria-hidden=true]')) continue;
    el.hidden = false; el.dataset.revelado = '1';
    if (el.matches('.aviso, .aviso-curto, .erro, .aviso-ok') && !el.textContent.trim()) el.textContent = 'Feito.';
  }`;
export const RESTAURAR_REVELADO = `for (const el of document.querySelectorAll('[data-revelado]')) { el.hidden = true; delete el.dataset.revelado; }`;

// Lista de telas a varrer; completo = inclui a segunda passada das abas.
export function listaDeEstados(paginas, completo) {
  return [...paginas, ...Object.keys(ESTADOS), ...(completo ? paginas.map((p) => 'revelar:' + p) : [])];
}
// Leva a página até a tela p (aba, estado ou aba revelada).
export async function abrirTela(page, p) {
  if (ESTADOS[p]) await page.evaluate(ESTADOS[p]);
  else if (p.startsWith('revelar:')) { await page.evaluate((n) => mudarAba(n, false), p.slice(8)); await page.evaluate(REVELAR); }
  else await page.evaluate((n) => mudarAba(n, false), p);
}
export async function fecharTela(page, p) {
  if (ESTADOS[p]) await page.evaluate(RESTAURAR_ESTADO);
  if (p.startsWith('revelar:')) await page.evaluate(RESTAURAR_REVELADO);
}
