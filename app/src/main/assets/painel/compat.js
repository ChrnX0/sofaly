/* Navegador velho (23/12/2026): o app do celular instala a partir do Android 10, cujo WebView de fábrica é o Chrome 74.
   Este é o mínimo do painel (Chrome/WebView 74, Safari 15.4). Aqui se completa o que falta nele; carrega antes de todos.
   A CI (scripts/panel-old-browsers.mjs) recusa sintaxe e API mais novas do que isso. */

// replaceChildren (Chrome 86): sem ele as listas não eram desenhadas e aparecia a faixa "A TV respondeu de um jeito...".
[window.Element, window.Document, window.DocumentFragment].forEach(function (tipo) {
  if (tipo && !tipo.prototype.replaceChildren) {
    tipo.prototype.replaceChildren = function () {
      while (this.firstChild) this.removeChild(this.firstChild);
      this.append.apply(this, arguments);
    };
  }
});

// Blob.text() e Blob.arrayBuffer() (Chrome 76): importar um arquivo e mandar a voz ao vivo para a TV.
if (window.Blob && !Blob.prototype.text) Blob.prototype.text = function () { return new Response(this).text(); };
if (window.Blob && !Blob.prototype.arrayBuffer) Blob.prototype.arrayBuffer = function () { return new Response(this).arrayBuffer(); };
