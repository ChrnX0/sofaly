package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.home.BibliotecaUnica
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.input.SegurarOk
import br.paulo.tvlauncher.player.AddonInstallDialog
import br.paulo.tvlauncher.player.AddonsProtocolo
import br.paulo.tvlauncher.player.AddonsTv
import br.paulo.tvlauncher.player.Conforto
import br.paulo.tvlauncher.player.ConfortoRegras
import br.paulo.tvlauncher.player.FimDoVideo
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerLogos
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.RecommendedAddons
import br.paulo.tvlauncher.search.BuscaOutrosApps
import java.util.concurrent.Executors

/**
 * Tela Addons (16/11/2026, estudo do Stremio, decisão do Paulo "Compatível com Stremio, só HTTP"). Mostra o que os addons
 * instalados oferecem e toca no nosso player. Regras em [AddonsProtocolo]; rede e lista em [AddonsTv].
 *
 *   Addons            Buscar · uma linha por catálogo de cada addon
 *   › catálogo        os títulos (OK abre), "Mais" no fim pede a página seguinte
 *   › série           os episódios por temporada (resumo escondido se "Esconder spoiler" estiver ligado)
 *   › fontes          as fontes HTTP que os addons deram (torrent nunca aparece: o protocolo já descarta)
 *
 * Mesmo desenho da tela "Na rede" ([MidiaRedeActivity]): lista à esquerda, pôster e sinopse à direita, VOLTAR sobe.
 * No fim de um episódio, o próximo começa com a contagem das Configurações ([Conforto.contagem]), na mesma fonte
 * ("bingeGroup") quando o addon diz qual é. Processo ":player".
 */
class AddonsActivity : Activity() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))
    internal class Secao(val nome: String)
    internal class Linha(val icone: IconeMidia.Tipo, val titulo: String, val sub: String?, val alvo: Any)

    internal object Buscar
    /** Linha "Adicionar add-on" (18/11/2026): QR para o painel ou digitar, em [AddonInstallDialog]. */
    internal object Adicionar
    /** "Onde assistir" (18/11/2026): catálogo sem fonte que toque aqui abre a busca do Google TV com o título. */
    internal class Onde(val p: BuscaOutrosApps.Pedido)
    internal class Mais(val linha: AddonsTv.Linha, val skip: Int, val busca: String?)
    internal class ItemDe(val item: AddonsProtocolo.Item, val origem: AddonsProtocolo.Instalado?)
    internal class EpisodioDe(val ficha: AddonsProtocolo.Ficha, val v: AddonsProtocolo.Video)
    internal class FonteDe(val addon: AddonsProtocolo.Instalado, val f: AddonsProtocolo.Fonte)

    /** Um nível da navegação. [ficha] é a série aberta (para achar o próximo episódio); [video] é o das fontes. */
    internal class Nivel(val titulo: String, val itens: MutableList<Any>, var foco: Int = -1,
                        val ficha: AddonsProtocolo.Ficha? = null, val video: AddonsProtocolo.Video? = null,
                        val item: AddonsProtocolo.Item? = null)

    internal val tela = Handler(Looper.getMainLooper())
    internal val rede = Executors.newSingleThreadExecutor()
    internal val pilha = ArrayList<Nivel>()
    internal var ocupado = false
    /** O número do último pedido à rede: a resposta de um que a pessoa largou (VOLTAR) não mexe mais na tela. */
    internal var pedido = 0
    /** Na frente? O próximo episódio só começa sozinho com a pessoa aqui (a busca das fontes leva segundos). */
    internal var visivel = false
    private var semSpoiler = false
    private var posicoes: Map<String, Posicao> = emptyMap()

    private lateinit var quadro: ListWithSheet   // lista + ficha + camada (ListWithSheet, igual em Mídia na rede)
    private val trilha get() = quadro.trilha
    private val titulo get() = quadro.titulo
    internal val aviso get() = quadro.aviso
    internal val lista get() = quadro.lista
    private val dicas get() = quadro.dicas
    private val camada get() = quadro.camada
    private val ficha get() = quadro.ficha
    private val fichaCapa get() = quadro.fichaCapa
    private val fichaTitulo get() = quadro.fichaTitulo
    private val fichaTexto get() = quadro.fichaTexto

    // O que está tocando: a série e o episódio (para emendar o próximo) e a fonte (para pedir a mesma "maratona").
    internal var tocandoFicha: AddonsProtocolo.Ficha? = null
    internal var tocandoVideo: AddonsProtocolo.Video? = null
    internal var tocandoGrupo = ""
    private var seguidos = 0
    internal var contando: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return
        quadro = ListWithSheet(this, getString(R.string.ad_titulo), adaptador, { abrir(it) }) { atualizarFicha() }
        quadro.montar()
        desenharRaiz()
        // Lista curada: no máximo 1 pergunta por dia ao servidor; se mudou e a tela ainda está na raiz, redesenha.
        // Thread à parte, não a fila `rede`: o servidor lento não atrasa o 1º catálogo.
        Fundo.rodar("addons-sugeridos") {
            val antes = AddonsTv.sugeridos(this)
            AddonsTv.atualizarSugeridos(this)
            if (AddonsTv.sugeridos(this) != antes) tela.post { if (!isDestroyed && pilha.size == 1) desenharRaiz() }
        }
        // Elevação 7.1: aberta pela busca única com um título que só um addon tem.
        intent.getStringExtra(BibliotecaUnica.EXTRA_BUSCA)?.trim()?.takeIf { it.length >= 2 }?.let { buscar(it) }
    }

    override fun onResume() {
        super.onResume()
        semSpoiler = Conforto.semSpoiler(this)
        recarregarPosicoes()
    }

    /** As posições (arquivo do perfil, cresce com o histórico) lidas fora da thread da tela (caça 03/12/2026). */
    private fun recarregarPosicoes() {
        val app = applicationContext
        Fundo.rodar("addons-posicoes") {
            val p = PlayerArmazem.posicoes(app)
            tela.post { if (!isDestroyed) { posicoes = p; adaptador.notifyDataSetChanged() } }
        }
    }

    override fun onStart() { super.onStart(); visivel = true }

    override fun onStop() { super.onStop(); visivel = false; pararContagem() }

    override fun onDestroy() { tela.removeCallbacksAndMessages(null); rede.shutdownNow(); super.onDestroy() }

    // ---------------------------------------------------------------- níveis

    private fun desenharRaiz() {
        val linhas = AddonsTv.linhas(this)
        val temBusca = AddonsTv.instalados(this).any { a -> a.m.catalogos.any { it.temBusca } }
        val itens = ArrayList<Any>()
        if (temBusca) itens += Linha(IconeMidia.Tipo.LUPA, getString(R.string.ad_buscar), null, Buscar)
        linhas.groupBy { it.addon.base }.values.forEach { grupo ->
            itens += Secao(grupo.first().addon.m.nome)
            grupo.forEach { l -> itens += Linha(IconeMidia.Tipo.PASTA, l.cat.nome.ifBlank { l.cat.id }, tipoLegivel(l.cat.tipo), l) }
        }
        // Lista curada (18/11/2026): o que ainda não está instalado; escolher pede PIN e instala sem digitar.
        val sugeridos = AddonsTv.sugeridos(this)
        // Uma seção por tipo (pedido do Paulo, 18/11: "separar por tipo, como o Stremio"): Filmes e séries, Anime, Legendas...
        RecommendedAddons.grouped(sugeridos.map { it.e }).forEach { (g, entradas) ->
            itens += Secao("${getString(R.string.ad_sug_secao)} · ${AddonsTv.nomeGrupo(this, g)}")
            entradas.forEach { e -> sugeridos.first { it.e == e }.let { s -> itens += Linha(IconeMidia.Tipo.MAIS, s.nome, s.texto.ifBlank { null }, s) } }
        }
        itens += Linha(IconeMidia.Tipo.MAIS, getString(R.string.ad_add_item), null, Adicionar)
        pilha.clear()
        pilha += Nivel(getString(R.string.ad_titulo), itens)
        desenhar(if (AddonsTv.instalados(this).isEmpty()) getString(R.string.ad_vazio) else getString(R.string.ad_resumo))
    }

    internal fun tipoLegivel(tipo: String): String = when (tipo) {
        "movie" -> getString(R.string.ad_tipo_filmes)
        "series" -> getString(R.string.ad_tipo_series)
        "tv", "channel" -> getString(R.string.ad_tipo_canais)
        else -> tipo
    }

    // Navegação (catálogo, título, fontes): AddonsBrowse.kt. Tocar e emendar o próximo episódio: AddonsNextEpisode.kt.

    internal fun chave(videoId: String) = "addon:$videoId"
    private fun comecado(videoId: String) = posicoes[chave(videoId)] != null
    internal fun visto(videoId: String): Boolean {
        val p = posicoes[chave(videoId)] ?: return false
        return p.duracao > 0 && p.ms >= p.duracao * 9 / 10
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != CODIGO_TOCAR) return
        recarregarPosicoes()
        val f = tocandoFicha; val v = tocandoVideo
        if (f == null || v == null) return
        val terminou = resultCode == RESULT_OK && data?.getBooleanExtra(VodActivity.RESULTADO_TERMINOU, false) == true
        val teclou = data?.getBooleanExtra(VodActivity.RESULTADO_TECLA, true) ?: true
        val desligou = data?.getBooleanExtra(VodActivity.RESULTADO_DESLIGOU, false) == true
        seguidos = FimDoVideo.seguidos(seguidos, teclou || !terminou)
        val prox = AddonsProtocolo.proximo(f.videos, v.id)
        when (FimDoVideo.depois(terminou, prox != null, desligou, seguidos, Conforto.contagem(this))) {
            FimDoVideo.Passo.PROXIMO_CONTANDO -> contar(f, prox!!, Conforto.contagem(this))
            FimDoVideo.Passo.PERGUNTAR -> { voltarParaSerie(f, prox!!); aviso.text = getString(R.string.rede_ainda_assistindo, prox.titulo.ifBlank { "" + prox.episodio }) }
            FimDoVideo.Passo.NADA, FimDoVideo.Passo.DESLIGAR -> {}
        }
    }

    internal fun contagem(n: Nivel): String = n.itens.count { it is Linha }.let { resources.getQuantityString(R.plurals.rede_itens, it, it) }

    internal fun entrarNivel(n: Nivel, texto: String?) {
        pilha.lastOrNull()?.foco = lista.selectedItemPosition
        pilha += n
        desenhar(texto ?: contagem(n))
    }

    private fun abrir(pos: Int) {
        val nivel = pilha.lastOrNull() ?: return
        val linha = nivel.itens.getOrNull(pos) as? Linha ?: return
        nivel.foco = pos
        // OK durante o "próximo em N s": começa já. A contagem para aqui; se seguisse, tocava por cima da lista de fontes.
        val contava = contando != null
        pararContagem()
        when (val a = linha.alvo) {
            Buscar -> pedirBusca()
            Adicionar -> AddonInstallDialog.mostrar(this) { desenharRaiz() }
            is Onde -> br.paulo.tvlauncher.search.OtherAppSearch.open(this, a.p)
            is AddonsTv.Sugerido -> AddonInstallDialog.instalarSugerido(this, a) { desenharRaiz() }
            is AddonsTv.Linha -> abrirCatalogo(a)
            is Mais -> abrirCatalogo(a.linha, a.skip, a.busca)
            is ItemDe -> abrirItem(a)
            is EpisodioDe -> if (contava) seguir(a.ficha, a.v) else abrirFontes(a.ficha.item.nome, a.ficha.item.tipo, a.v.id, a.ficha, a.v, a.ficha.item)
            is FonteDe -> { seguidos = 0; tocar(a, nivel.ficha, nivel.video, nivel.ficha?.item?.nome ?: nivel.titulo) }
        }
    }

    internal fun desenhar(texto: String) {
        val nivel = pilha.lastOrNull() ?: return
        quadro.cabecalho(nivel.titulo, pilha.dropLast(1).map { it.titulo }, texto)
        adaptador.notifyDataSetChanged()
        val alvo = nivel.foco.takeIf { it >= 0 && nivel.itens.getOrNull(it) is Linha } ?: nivel.itens.indexOfFirst { it is Linha }
        lista.setSelection(maxOf(0, alvo))
        quadro.terminar(Estilo.barraDicas(this, "OK" to getString(R.string.rede_dica_abrir),
            getString(R.string.rede_tecla_voltar) to getString(if (pilha.size > 1) R.string.ad_dica_voltar else R.string.rede_dica_sair)))
    }

    // ---------------------------------------------------------------- busca (painel com campo de texto)

    private fun pedirBusca() {
        camada.removeAllViews()
        val cartao = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundo(this@AddonsActivity, 0xF21E1E1E.toInt(), Estilo.RAIO, Estilo.VIDRO_BORDA)
            setPaddingRelative(dp(Estilo.E3 + 4), dp(Estilo.E3), dp(Estilo.E3 + 4), dp(Estilo.E3))
            clipChildren = false; clipToPadding = false
        }
        cartao.addView(Estilo.texto(this, Estilo.Papel.CORPO, getString(R.string.ad_buscar)))
        val campo = EditText(this).apply {
            hint = getString(R.string.ad_buscar_dica); isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(Estilo.TEXTO); setHintTextColor(Estilo.TEXTO_2); textSize = 20f
        }
        fun ir() {
            val t = campo.text.toString().trim()
            if (t.isEmpty()) return
            fecharPainel(); buscar(t)
        }
        campo.setOnEditorActionListener { _, acao, _ -> if (acao == EditorInfo.IME_ACTION_SEARCH || acao == EditorInfo.IME_ACTION_DONE) { ir(); true } else false }
        cartao.addView(campo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(Estilo.E2) })
        val botao = Estilo.botao(this, getString(R.string.ad_buscar)).apply { setOnClickListener { ir() } }
        cartao.addView(botao, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(Estilo.E2) })
        camada.addView(cartao, FrameLayout.LayoutParams(dp(560), -2, Gravity.CENTER))
        camada.visibility = View.VISIBLE
        campo.requestFocus()
    }

    private fun fecharPainel() = quadro.fecharPainel()

    // ---------------------------------------------------------------- teclas

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (contando != null && e.action == KeyEvent.ACTION_DOWN && !SegurarOk.ehOk(e.keyCode)) pararContagem()
        return super.dispatchKeyEvent(e)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (camada.visibility == View.VISIBLE) { fecharPainel(); return true }
            // Carregando: VOLTAR larga o pedido e fica onde estava (antes fechava a tela inteira).
            if (ocupado) { pedido++; ocupado = false; aviso.text = contagem(pilha.last()); return true }
            if (pilha.size > 1) {
                pilha.removeAt(pilha.lastIndex)
                desenhar(contagem(pilha.last()))
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------------------------------------------------------- ficha ao lado

    private fun atualizarFicha() {
        val nivel = pilha.lastOrNull()
        val alvo = (nivel?.itens?.getOrNull(lista.selectedItemPosition) as? Linha)?.alvo
        val (nome, texto, capa) = when (alvo) {
            is ItemDe -> Triple(alvo.item.nome, alvo.item.sinopse, alvo.item.poster)
            is EpisodioDe -> Triple(alvo.v.titulo.ifBlank { alvo.ficha.item.nome },
                if (ConfortoRegras.esconderResumo(semSpoiler, comecado(alvo.v.id))) getString(R.string.cf_resumo_escondido) else alvo.v.sinopse,
                alvo.ficha.item.poster)
            is FonteDe -> nivel.item?.let { Triple(it.nome, it.sinopse, it.poster) } ?: Triple("", "", "")
            else -> Triple("", "", "")
        }
        if (!lista.hasFocus() || (texto.isBlank() && capa.isBlank())) { ficha.visibility = View.GONE; return }
        ficha.visibility = View.VISIBLE
        fichaTitulo.text = nome
        fichaTexto.text = texto; fichaTexto.visibility = if (texto.isBlank()) View.GONE else View.VISIBLE
        fichaCapa.visibility = if (capa.isBlank()) View.GONE else View.VISIBLE
        if (capa.isNotBlank() && fichaCapa.tag != capa) PlayerLogos.carregar(this, capa, fichaCapa, dp(300))
    }

    // ---------------------------------------------------------------- lista

    private fun pintarFoco() = quadro.pintarFoco()

    private val adaptador = object : BaseAdapter() {
        override fun getCount() = pilha.lastOrNull()?.itens?.size ?: 0
        override fun getItem(p: Int) = pilha.last().itens[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (getItem(p) is Secao) 0 else 1
        override fun areAllItemsEnabled() = false
        override fun isEnabled(p: Int) = getItem(p) is Linha

        override fun getView(p: Int, velha: View?, pai: ViewGroup): View {
            val item = getItem(p)
            if (item is Secao) {
                val t = (velha as? TextView) ?: Estilo.secao(pai.context, "")
                t.text = item.nome
                return t
            }
            val l = item as Linha
            val linha = (velha as? LinearLayout) ?: quadro.novaLinha(pai.context)
            // Episódio visto ganha o ícone de "continuar" (sem texto novo para traduzir).
            val ep = l.alvo as? EpisodioDe
            val icone = IconeMidia(if (ep != null && visto(ep.v.id)) IconeMidia.Tipo.CONTINUAR else l.icone)
            quadro.preencher(linha, icone, l.titulo, l.sub, foco = lista.hasFocus() && p == lista.selectedItemPosition)
            return linha
        }
    }

    private fun dp(v: Int) = Estilo.dp(this, v)

    internal companion object {
        const val CODIGO_TOCAR = 31
        /** Página com menos títulos que isso é a última: não mostra "Mais" (addons costumam mandar 100 por página). */
        const val PAGINA_MINIMA = 20
    }
}
