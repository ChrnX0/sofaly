// Guarda do leitor de tela para páginas web (painel da TV e site sofaly.tv), a mesma da auditoria das telas da TV
// (AuditoriaTelasTest: SEM PAPEL, NOME SÓ SÍMBOLO, NOME REPETIDO). Sofy, 09/12/2026.
//   SEM PAPEL:      algo que se clica (onclick, cursor de mão, tabindex) mas não é botão, link, campo nem tem role:
//                   o leitor fala só o texto, sem dizer "botão", e o teclado nem chega nele.
//   NOME SÓ SÍMBOLO: o nome falado não tem uma letra nem um número ("✕", "›", "⋯"): o leitor não diz nada útil.
//   NOME REPETIDO:  dois ou mais controles visíveis com o mesmo nome falado e sem nada que os diferencie (aria-describedby,
//                   aria-labelledby, ou um título de grupo/linha diferente em volta): "Apagar, botão" cinco vezes.
// A função roda dentro da página (page.evaluate), por isso é autocontida. Devolve { semPapel, soSimbolo, repetido }.
export function auditarLeitor() {
  const INTERATIVOS = 'button, a[href], input:not([type=hidden]), select, textarea, summary, label, option, [role], [contenteditable=""], [contenteditable=true], audio[controls], video[controls]';
  const visivel = (el) => { const s = getComputedStyle(el); const b = el.getBoundingClientRect();
    return s.display !== 'none' && s.visibility !== 'hidden' && b.width > 0 && b.height > 0 && !el.closest('[hidden], [aria-hidden=true]'); };
  const nomeDe = (el) => {
    const por = el.getAttribute('aria-labelledby');
    if (por) { const t = por.split(/\s+/).map((i) => document.getElementById(i)?.textContent || '').join(' ').trim(); if (t) return t; }
    return (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent ||
      (el.id && document.querySelector(`label[for="${CSS.escape(el.id)}"]`)?.textContent) ||
      el.closest('label')?.textContent || el.getAttribute('placeholder') || el.value || '').replace(/\s+/g, ' ').trim();
  };
  const desc = (el) => el.tagName.toLowerCase() + (el.id ? '#' + el.id : '') + (typeof el.className === 'string' && el.className ? '.' + el.className.split(' ')[0] : '');
  const semPapel = [], soSimbolo = [], nomes = new Map();
  // 1) Clicável sem papel. Só o elemento mais de dentro que parece botão (o pai com cursor herdado não conta duas vezes).
  for (const el of document.querySelectorAll('body *')) {
    if (!visivel(el) || el.matches(INTERATIVOS) || el.closest('button, a[href], label, summary, select, [role=button], [role=link], [role=tab], [role=menuitem], [role=option], [role=switch], [role=checkbox], [role=radio]')) continue;
    const s = getComputedStyle(el);
    const parecePatinha = s.cursor === 'pointer' && getComputedStyle(el.parentElement).cursor !== 'pointer';
    if (el.hasAttribute('onclick') || parecePatinha || (el.hasAttribute('tabindex') && el.tabIndex >= 0 && !el.matches('body, main, [tabindex="-1"]')))
      semPapel.push(desc(el) + ' "' + (el.textContent || '').trim().slice(0, 24) + '"');
  }
  // 2) e 3) Nome só símbolo e nome repetido, entre os controles visíveis.
  for (const el of document.querySelectorAll('button, a[href], input:not([type=hidden]):not([type=checkbox]):not([type=radio]), select, textarea, [role=button], [role=link], [role=tab], [role=menuitem]')) {
    if (!visivel(el)) continue;
    const n = nomeDe(el);
    if (!n) continue;   // sem nome é outra regra (semNome)
    if (!/[\p{L}\p{N}]/u.test(n)) soSimbolo.push(desc(el) + ' "' + n.slice(0, 16) + '"');
    // O que diferencia dois controles de mesmo nome: descrição própria ou o texto da linha/cartão/grupo onde estão.
    if (el.hasAttribute('aria-describedby') || el.hasAttribute('aria-labelledby')) continue;
    const grupo = el.closest('li, tr, [role=group], [role=listitem], [role=row], fieldset, article, .cartao, .card, .linha, .row, section');
    const contexto = grupo && grupo !== document.body ? (grupo.textContent || '').replace(/\s+/g, ' ').trim() : '';
    // Região da página (cabeçalho, rodapé, menu lateral, conteúdo): o leitor anuncia a região, então ela também diferencia.
    const reg = el.closest('header, footer, nav, aside, main, [role=navigation], [role=banner], [role=contentinfo], [role=complementary], [role=main]');
    const regiao = reg ? reg.tagName.toLowerCase() + '|' + (reg.getAttribute('role') || '') + '|' + (reg.getAttribute('aria-label') || '') + '|' + (reg.id || reg.className || '') : '';
    const chave = n.toLowerCase();
    if (!nomes.has(chave)) nomes.set(chave, []);
    nomes.get(chave).push({ d: desc(el), contexto: (contexto === n ? '' : contexto.slice(0, 200)) + '§' + regiao, href: (el.href && el.tagName === 'A') ? el.href.replace(/#.*/, '') : '' });
  }
  const repetido = [];
  for (const [n, l] of nomes) {
    if (l.length < 2) continue;
    const dest = new Set(l.map((x) => x.href).filter(Boolean));
    if (dest.size === 1 && l.every((x) => x.href)) continue;   // o mesmo destino repetido (logo e menu): um só significado
    const contextos = new Set(l.map((x) => x.contexto));
    if (contextos.size === l.length) continue;   // cada um numa linha ou região diferente
    repetido.push('"' + n.slice(0, 28) + '" em ' + l.length + ' controles (' + l.slice(0, 2).map((x) => x.d).join(', ') + ')');
  }
  return { semPapel, soSimbolo, repetido };
}

// Controle negativo: o detector TEM de achar os três defeitos plantados e não pode reclamar do bom exemplo.
export async function controleNegativoLeitor(page) {
  await page.setContent(`<!doctype html><html lang="en"><body>
    <div id="ruim1" onclick="void 0" style="cursor:pointer">Abrir coisa</div>
    <button id="ruim2" aria-label="✕">✕</button>
    <button>Apagar</button><button>Apagar</button>
    <button id="bom1">Salvar</button>
    <ul><li>Maria <button>Remover</button></li><li>João <button>Remover</button></li></ul>
    <a href="/x">Início</a><a href="/x">Início</a></body></html>`);
  const r = await page.evaluate(auditarLeitor);
  const falta = [];
  if (!r.semPapel.some((x) => x.includes('#ruim1'))) falta.push('SEM PAPEL (div com onclick)');
  if (!r.soSimbolo.some((x) => x.includes('#ruim2'))) falta.push('NOME SÓ SÍMBOLO');
  if (!r.repetido.some((x) => x.includes('"apagar"'))) falta.push('NOME REPETIDO');
  const falso = [...r.semPapel.filter((x) => !x.includes('#ruim1')), ...r.repetido.filter((x) => !x.includes('"apagar"'))];
  return { falta, falso };
}
