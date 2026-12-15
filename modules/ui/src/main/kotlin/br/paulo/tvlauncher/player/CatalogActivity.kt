package br.paulo.tvlauncher.player

import android.app.Activity
import android.widget.ListView
import android.widget.AdapterView
import android.widget.AbsListView
import android.view.KeyEvent
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.text.InputType
import android.text.TextUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.PosterName
import br.paulo.tvlauncher.home.CapaCartao
import br.paulo.tvlauncher.home.TituloCard
import br.paulo.tvlauncher.CalculoTela
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.ModoSimples
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.VigiaAtualizacao
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.input.SegurarOk
import br.paulo.tvlauncher.panel.PainelCatalogo
import br.paulo.tvlauncher.settings.Fontes

/**
 * O que Filmes e Séries têm de igual (refatoração de 21/11/2026): antes eram duas cópias de ~20 funções (busca, ordem,
 * categorias ocultas com PIN, pular para a letra, Trakt/Simkl, idades do TMDB, o aviso breve), que já tinham começado a
 * divergir. Aqui fica o estado comum e essas funções; cada tela continua com o que é dela (ficha, cartão, a conta da grade).
 *
 * [kind] ("filmes"/"series") monta as chaves já gravadas nas TVs ("ordem_filmes", "ultima_series_<perfil>"...): não mudar.
 */
abstract class CatalogActivity<T>(protected val kind: String, protected val isSeries: Boolean) : Activity() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(br.paulo.tvlauncher.CrossProcessPrefs.wrap(base))
    internal companion object {
        const val MIN_PULAR = 30   // grade menor que isso se anda no controle mesmo
        const val ESPERA_EXTERNO_MS = 400L   // quanto a ficha do servidor espera pela de fora (com MDBList/Simkl ligados ela vem 150-400 ms depois, medido 16/11)
        const val BUSCAR = "*buscar"
        const val FILTRO = "*filtro"
        const val CONTINUAR = "*continuar"
        const val INTERESSES = "*interesses"
        const val ASSISTIDOS = "*assistidos"
        const val TODOS = "*todos"
        const val BUSCA = "*busca"
        /** Cor do vidro dos selos (preto a 85%). */
        const val VIDRO = 0xD9121212.toInt()
    }

    /** O que fazer com a grade quando a conta chegar. A ordem importa: do mais forte ao mais fraco. */
    internal enum class ModoGrade { NOVA, MANTER_LUGAR, IGUAL }

    internal val tela = android.os.Handler(android.os.Looper.getMainLooper())

    /** Faixa "o servidor da sua lista não responde" (07/12/2026), na coluna da direita, acima da grade. */
    private var faixaServidor: LinearLayout? = null

    /** Cria a faixa (escondida) e a põe em [coluna] na posição [indice]. */
    protected fun montarFaixaServidor(coluna: LinearLayout, indice: Int) {
        val f = FaixaServidorFora.nova(this)
        faixaServidor = f
        coluna.addView(f, indice, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Estilo.dp(this@CatalogActivity, 10) })
    }

    /** Lê o estado guardado (fora da thread da tela) e mostra ou esconde a faixa. Seguro de chamar de qualquer thread. */
    internal fun conferirServidor() {
        if (faixaServidor == null) return
        Fundo.rodar {
            val avisos = runCatching { ServidorSaude.avisos(this) }.getOrDefault(emptyList())
            tela.post { if (!isDestroyed) faixaServidor?.let { FaixaServidorFora.mostrar(it, avisos) } }
        }
    }
    internal val papel = Estilo.TEXTO       // cores do sistema de design (Estilo)
    internal val suave = Estilo.TEXTO_2
    internal val apagado = Estilo.TEXTO_3
    internal val ambar = Estilo.ATENCAO
    /** Selo de "visto"/"concluída": laranja escurecido (era verde; 27/11/2026 só a paleta), o creme lê bem por cima. */
    protected val corConcluida = (br.paulo.tvlauncher.settings.BackgroundStyle.escurecer(Estilo.ACENTO, 0.7f) and 0x00FFFFFF) or (0xE6 shl 24)
    internal val fonteMedia = Fontes.nunito(500)

    internal var catalogo: List<T> = emptyList()      // o catálogo inteiro, como veio do servidor
    /** Listas de fora escolhidas (Trakt, MDBList) com os itens: viram categorias em LISTAS (fatia 3). */
    @Volatile protected var listasFora: List<Pair<SincronizarFilmes.ListaFora, List<SincronizarFilmes.Item>>> = emptyList()
    internal var ocultas: Set<String> = emptySet()      // categorias escondidas (adultas, escondidas, controle parental)
    @Volatile internal var porIdade: IdadesTmdb.Filtro? = null   // ideia 91: modo infantil com idade máxima
    protected var mostrarOcultas = false                 // true só depois do PIN, como no player da TV ao vivo
    internal var indoAoVideo = false                    // saiu para a VodActivity: o PIN continua valendo na volta
    protected val janelas by lazy { PlayerJanelas(this) }
    internal var posicoes: Map<String, Posicao> = emptyMap()
    internal var interesses: Set<String> = emptySet()
    /** De que perfil são os interesses e posições na memória (ideia 11): trocou de perfil, a tela se refaz ao voltar. */
    protected var perfilCarregado = ""
    protected val segurar = SegurarOk()
    protected var ordem = Vod.Ordem.RECENTES
    internal var itens: List<ColunaCategorias.Linha> = emptyList()   // as três partes da coluna, juntas (para achar o nome)
    /** "N novos" por categoria (14/11/2026): o item mais novo que a pessoa já tinha visto no catálogo, da visita anterior. */
    internal var marcoNovos = 0L
    /** A última categoria aberta (por perfil), lida no carregar: a tela volta nela (acréscimo aprovado, 14/11/2026). */
    internal var ultimaSalva: String? = null
    internal var chave = TODOS
    internal var termo = ""
    protected var resultados: List<T> = emptyList()
    internal var naGrade: List<T> = emptyList()
    // Dublado x legendado (Idioma, 11/11/2026): o mesmo título nas duas versões do catálogo, e o que a pessoa prefere.
    internal var indiceVersoes: Map<String, List<T>> = emptyMap()
    internal var prefsIdioma = Idioma.Prefs()

    internal lateinit var coluna: ColunaCategorias
    /** Modo simples da HOME (ModoSimples): o player segue, com menos linhas, letra maior e entrada no Continuar. */
    protected val simples by lazy { ModoSimples.ligado(this) }
    internal lateinit var grade: GridView
    internal lateinit var aviso: TextView
    /** A grade e a coluna, atrás da ficha. Escondidas enquanto a ficha está aberta: a ficha cobre a tela toda e,
     *  visíveis, eram desenhadas de novo a cada quadro (fundo, 10 pôsteres, a coluna), o que pesava ao abrir (15/11/2026). */
    internal lateinit var telaDeTras: View
    protected val calculo = CalculoTela(tela, "$kind-conta")

    // ---------------------------------------------------------------- o que cada tela diz de si

    internal abstract val adaptadorGrade: BaseAdapter
    protected abstract val buscaDica: Int
    protected abstract val ordemRecentes: Int
    protected abstract fun groupOf(t: T): String
    protected abstract fun nameOf(t: T): String
    /** A chave guardada (Interesses, posições). */
    protected abstract fun keyOf(t: T): String
    /** Redesenha a ficha aberta (o [pedirDesenho] chegou); sem ficha aberta, nada. */
    protected abstract fun redesenharFicha()
    protected abstract fun tmdbOf(t: T): Int?
    /** A data que conta para os "novos" (filme adicionado, série atualizada). */
    protected abstract fun addedOf(t: T): Long
    internal abstract fun outraVersao(t: T): T?
    protected abstract fun titulosDoCatalogo(vis: List<T>): List<SincronizarFilmes.Titulo>
    internal abstract fun recalcular(modoPedido: ModoGrade, inicialPedido: Boolean = false, depoisPedido: (() -> Unit)? = null)
    protected abstract fun menuFiltroUnico()
    protected abstract fun mostrarFocado(t: T?)
    /** A categoria [k] vira a "última aberta"? (busca e coleção são de passagem). */
    protected open fun lembrarCategoria(k: String) = k != BUSCA

    /** As partes da coluna que Filmes e Séries montam igual ([montarColuna]); as linhas fixas ficam com cada tela. */
    protected class PartesColuna(
        val botoes: List<ColunaCategorias.Linha>, val acoes: List<ColunaCategorias.Linha>,
        val botoesListas: List<ColunaCategorias.Linha>, val rola: List<ColunaCategorias.Linha>,
        /** Lista de fora ("x:<chave>") -> as chaves do catálogo que casaram e quantos itens do tipo a lista tem. */
        val fora: Map<String, Pair<List<String>, Int>>,
    )

    /**
     * false = os números das categorias ainda não são os finais e ficam escondidos (#1598: em Filmes a grade abre com o
     * catálogo cru e o índice das versões, que junta dublado e legendado, chega segundos depois; o número mudava sozinho).
     */
    @Volatile protected open var contagemConfiavel: Boolean = true

    protected fun linha(c: String, n: String, q: Int, i: Any?, nv: Int, d: Boolean, det: String, et: String = "") =
        ColunaCategorias.Linha(c, n, if (contagemConfiavel) q else -1, i, nv, d, det, et)

    /**
     * A coluna comum de Filmes e Séries (refatoração G, 02/12/2026; antes cada tela tinha a sua cópia): Buscar e Filtro
     * como botões, o bloco fixo Interesses/Continuar/Assistidos, Todos ao lado de "LISTAS" e a parte que rola (listas de
     * fora + categorias de A a Z). Roda fora da thread da tela, dentro do recalcular.
     */
    protected fun montarColuna(vis: List<T>, interesses: Int, continuar: Int, assistidos: Int, filtroAtivo: Boolean, mostrar: Boolean,
                               listas: List<Pair<SincronizarFilmes.ListaFora, List<SincronizarFilmes.Item>>>, tipo: SincronizarFilmes.Tipo,
                               grupos: List<Pair<String, Int>>, novos: Map<String, Int>, comCadeado: Set<String>): PartesColuna {
        // Buscar e Filtro viram botões redondos ao lado do título (pedido do Paulo: mais espaço na lista).
        // No modo simples fica só Buscar.
        val botoes = listOfNotNull(
            linha(BUSCAR, getString(R.string.player_acao_buscar), -1, br.paulo.tvlauncher.home.IconeMidia.Tipo.LUPA, 0, false, ""),
            if (simples) null else linha(FILTRO, getString(R.string.coluna_filtro), -1, IconePlayer.Tipo.FILTROS, 0, filtroAtivo, ""),
        )
        // Bloco fixo (esboço aprovado): sempre as mesmas três linhas, para a mão decorar onde fica cada uma.
        val acoes = listOf(
            linha(INTERESSES, getString(R.string.filmes_interesses), interesses, IconePlayer.Tipo.ESTRELA, 0, false, ""),
            linha(CONTINUAR, getString(R.string.filmes_continuar), continuar, IconePlayer.Tipo.PLAY, 0, false, ""),
            linha(ASSISTIDOS, getString(R.string.filmes_assistidos), assistidos, IconePlayer.Tipo.VISTO, 0, false, ""),
        )
            // Modo simples (HOME no modo simples): só Interesses e Continuar no bloco fixo.
            .let { a -> if (simples) PlayerAcessivel.blocoSimples(a, { it.chave }, setOf(INTERESSES, CONTINUAR)) else a }
        // Todos é botão ao lado de "LISTAS", como na TV (pedido do Paulo, 21/11/2026), não mais uma linha fixa.
        val botoesListas = listOf(linha(TODOS, getString(R.string.player_cat_todos), vis.size, IconePlayer.Tipo.TODOS, 0, false, ""))
        // Listas de fora, na parte que rola, em ordem alfabética com as categorias: só os títulos que a lista de IPTV tem, na ordem da lista.
        // 19/11/2026 (Paulo: "o MDBList não roda com a lista"): as listas de fora iam nas FIXAS e, com várias,
        // ocupavam a coluna e espremiam as categorias. Agora abrem a parte que ROLA, antes das categorias de A a Z.
        val fora = HashMap<String, Pair<List<String>, Int>>()
        val linhasFora = ArrayList<ColunaCategorias.Linha>()
        if (listas.isNotEmpty()) {
            val cat = titulosDoCatalogo(vis)
            for ((l, itensL) in listas) {
                val (chs, casaram) = SincronizarFilmes.cruzar(itensL, cat, tipo)
                if (chs.isEmpty()) continue
                fora["x:${l.chave}"] = chs to itensL.count { it.tipo == tipo }
                linhasFora += linha("x:${l.chave}", l.nome, casaram, null, 0, false, "", if (l.servico == "trakt") "Trakt" else "MDBList")
            }
        }
        // Categoria vazia não aparece (acréscimo aprovado): os grupos já vêm só dos títulos visíveis.
        val rola = ColunaRegras.intercalarAZ(grupos.filter { it.second > 0 }.map { (g, n) ->
            linha("g:$g", PlayerLista.nomeExibido(g).ifEmpty { getString(R.string.player_cat_outros) }, n,
                if (mostrar && g in comCadeado) IconePlayer.Tipo.CADEADO else null, novos[g] ?: 0, false, "")
        }, linhasFora) { if (it.chave.startsWith("g:")) it.chave.removePrefix("g:") else it.nome }   // categoria: o grupo cru (como ordenarAZ)
        return PartesColuna(botoes, acoes, botoesListas, rola, fora)
    }

    // Desenho da ficha juntado: vários dados chegando em sequência (servidor, fora, coleção) viram um desenho só.
    internal var desenhoMarcado = false
    private val desenhoPendente = Runnable { desenhoMarcado = false; if (!isDestroyed) redesenharFicha() }
    internal fun pedirDesenho(espera: Long = 0) { desenhoMarcado = true; tela.removeCallbacks(desenhoPendente); tela.postDelayed(desenhoPendente, espera) }
    internal fun cancelarDesenho() { tela.removeCallbacks(desenhoPendente); desenhoMarcado = false }

    /** Põe ou tira dos Interesses (OK segurado no pôster); o disco fica fora da thread da tela. */
    internal fun alternarInteresse(t: T) {
        val antes = interesses
        interesses = Vod.alternarInteresse(interesses, keyOf(t))
        if (interesses === antes) { avisoBreve(getString(R.string.filmes_interesses_cheio)); return }
        val chaveT = keyOf(t)
        val virou = chaveT in interesses
        // No disco, a mesma troca sobre a lista de AGORA (a sincronia pode ter mudado o arquivo desde que a tela leu).
        Fundo.rodar {
            val r = PlayerArmazem.mudarInteresses(this, series = isSeries) { atuais ->
                when {
                    !virou -> atuais - chaveT
                    chaveT in atuais || atuais.size >= Vod.MAX_INTERESSES -> atuais
                    else -> LinkedHashSet(atuais).apply { add(chaveT) }
                }
            }
            tela.post { if (!isDestroyed && r != interesses) { interesses = r; adaptadorGrade.notifyDataSetChanged() } }
        }
        adaptadorGrade.notifyDataSetChanged()
        recalcular(if (chave == INTERESSES) ModoGrade.MANTER_LUGAR else ModoGrade.IGUAL)
        avisoBreve(getString(if (virou) R.string.filmes_interesse_pos else R.string.filmes_interesse_tirou, Vod.nomeLimpo(nameOf(t))))
    }

    override fun onDestroy() {
        calculo.fechar()
        if (!VigiaAtualizacao.fechada(this)) coluna.parar()   // modo seguro: o onCreate parou antes de criar a coluna
        tela.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // Preferências por perfil (ideia 11): a última categoria e o marco dos "novos" são de cada pessoa.
    internal fun prefsPlayer() = getSharedPreferences(Prefs.PLAYER, MODE_PRIVATE)
    internal fun chavePref(nome: String) = "${nome}_${kind}_" + Perfil.chaveDados(this)
    private fun guardarOrdem() = prefsPlayer().edit().putString("ordem_$kind", ordem.name).apply()

    /** Guarda o marco dos "novos": na próxima visita, conta o que entrou depois de agora. */
    protected fun guardarMarco() {
        val lista = catalogo; val antes = marcoNovos
        if (lista.isEmpty()) return
        Fundo.rodar {
            val m = ColunaRegras.novoMarco(lista, antes) { addedOf(it) }
            if (m != antes) prefsPlayer().edit().putLong(chavePref("marco"), m).apply()
        }
    }

    /** OK numa linha da coluna: as ações abrem a janela delas; categoria abre e leva o foco para a grade. */
    protected fun okNaColuna(k: String) {
        when (k) {
            BUSCAR -> buscar()
            FILTRO -> menuFiltroUnico()
            else -> escolherCat(k, focarGrade = true)
        }
    }

    protected fun refiltrarOcultas() = recalcular(ModoGrade.NOVA)

    /** "Mostrar categorias ocultas" pede o PIN do painel (o mesmo do player); "Esconder de novo" não pede nada. */
    protected fun alternarOcultas() {
        if (mostrarOcultas) { mostrarOcultas = false; refiltrarOcultas() }
        else janelas.pedirPin(aoLiberar = { mostrarOcultas = true; refiltrarOcultas() }, aviso = { avisoBreve(it) })
    }

    /**
     * Ao abrir: as listas escolhidas (do disco já; da rede se venceram) e a sincronização com Trakt/Simkl (no máximo a
     * cada 20 min). Mudou algo aqui: relê Interesses e posições e refaz a coluna sem perder o lugar.
     */
    internal fun sincronizarFora(lista: List<T>, forcar: Boolean) {
        Fundo.rodar("$kind-fora") {
            // As listas escolhidas e as contas (cifradas) são lidas aqui, não na thread da tela (caça 03/12/2026).
            val escolhidas = ServicosSync.catalogLists(this)
            val algumaConta = ServicosSync.ativo(this, ServicosFilmes.Servico.TRAKT) || ServicosSync.ativo(this, ServicosFilmes.Servico.SIMKL)
            if (escolhidas.isEmpty() && !algumaConta) { listasFora = emptyList(); return@rodar }
            if (escolhidas.isNotEmpty()) {
                listasFora = escolhidas.map { it to ServicosSync.itensGuardados(this, it) }
                tela.post { if (!isDestroyed) recalcular(ModoGrade.IGUAL) }
                listasFora = escolhidas.map { it to ServicosSync.itens(this, it, forcar) }
                tela.post { if (!isDestroyed) recalcular(ModoGrade.IGUAL) }
            }
            if (!algumaConta) return@rodar
            val tipo = if (isSeries) SincronizarFilmes.Tipo.SERIE else SincronizarFilmes.Tipo.FILME
            val m = ServicosSync.sincronizar(this, tipo, titulosDoCatalogo(lista), forcar)
            if (!m.interesses && !m.posicoes) return@rodar
            val i = PlayerArmazem.interesses(this, series = isSeries); val p = PlayerArmazem.posicoes(this)
            tela.post {
                if (isDestroyed) return@post
                interesses = i; posicoes = p
                adaptadorGrade.notifyDataSetChanged()
                recalcular(ModoGrade.MANTER_LUGAR)
            }
        }
    }

    /** Ideia 91: com idade máxima, pergunta ao TMDB a classificação dos que faltam (infantis primeiro) e refaz a grade. */
    internal fun classificarIdades(lista: List<T>) {
        val fi = porIdade ?: return
        Fundo.rodar("$kind-idades") {
            val ids = lista.filter { groupOf(it).trim() !in fi.duras }.sortedBy { if (groupOf(it).trim() in fi.infantis) 0 else 1 }.mapNotNull { tmdbOf(it) }
            if (IdadesTmdb.classificar(this, serie = isSeries, ids) > 0) {
                val novo = IdadesTmdb.filtro(this, lista.map { groupOf(it) }, serie = isSeries)
                tela.post { if (!isDestroyed && catalogo === lista) { porIdade = novo; recalcular(ModoGrade.MANTER_LUGAR) } }
            }
        }
    }

    protected fun escolherCat(k: String, focarGrade: Boolean = false) {
        if (k == BUSCAR || k == FILTRO || itens.none { it.chave == k }) return
        if (k == chave) { if (focarGrade && naGrade.isNotEmpty() && !calculo.calculando) grade.requestFocus(); return }
        chave = k
        coluna.escolher(k)   // mesma lista: só troca a cor da escolhida
        if (lembrarCategoria(k)) { ultimaSalva = k; prefsPlayer().edit().putString(chavePref("ultima"), k).apply() }
        recalcular(ModoGrade.NOVA) { if (focarGrade && naGrade.isNotEmpty()) grade.requestFocus() }
    }

    private val esconderAviso = Runnable { aviso.visibility = View.GONE }

    /** O mesmo balão do "Carregando", por 2,5 s. */
    internal fun avisoBreve(t: String) {
        aviso.text = t; aviso.visibility = View.VISIBLE
        tela.removeCallbacks(esconderAviso); tela.postDelayed(esconderAviso, 2_500)
    }

    protected fun nomeOrdem(o: Vod.Ordem) = getString(when (o) {
        Vod.Ordem.RECENTES -> ordemRecentes
        Vod.Ordem.NOME -> R.string.filmes_ordem_nome
        Vod.Ordem.NOTA -> R.string.filmes_ordem_nota
        Vod.Ordem.ANO -> R.string.filmes_ordem_ano
    })

    protected fun escolherOrdem() {
        val todas = Vod.Ordem.values()
        Estilo.lista(this, getString(R.string.filmes_ordem_titulo), todas.map { nomeOrdem(it) }, listOf(todas.indexOf(ordem))) { i ->
            ordem = todas[i]
            guardarOrdem()
            recalcular(ModoGrade.NOVA)
        }
    }

    protected fun buscar() {
        val campo = EditText(this).apply {
            setText(termo); setSelection(termo.length); hint = getString(buscaDica)
            inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH; isSingleLine = true
        }
        val aplicar = { t: String ->
            if (t.isNotEmpty()) {
                termo = t; chave = BUSCA
                recalcular(ModoGrade.NOVA) { if (resultados.isNotEmpty()) grade.requestFocus() }
            }
        }
        val d = CaixaTv(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.player_acao_buscar)
            .setView(FrameLayout(this).apply { setPaddingRelative(dp(20), dp(10), dp(20), 0); addView(campo) })
            .setPositiveButton(R.string.player_acao_buscar) { _, _ -> aplicar(campo.text.toString().trim()) }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        campo.setOnEditorActionListener { _, acao, _ ->
            if (acao == EditorInfo.IME_ACTION_SEARCH) { d.dismiss(); aplicar(campo.text.toString().trim()); true } else false
        }
        d.show()
    }

    // ---------------------------------------------------------------- pular para uma letra (acréscimo 3)

    /** Só em Todos ou numa categoria (as listas que seguem a ordem do catálogo), e com bastante item. */
    protected fun podePularLetra() = naGrade.size >= MIN_PULAR && (chave == TODOS || chave.startsWith("g:"))

    /** As letras grandes por cima; escolhida a letra, põe em ordem de nome (se não estiver) e pula para ela. */
    protected fun pularParaLetra() {
        if (!podePularLetra()) return
        PainelCatalogo.escolherLetra(this) { letra ->
            val pular = {
                val atual = naGrade
                // Busca binária: a grade em ordem de nome está ordenada pela mesma chave.
                val i = ColunaRegras.indiceDaLetra(atual.size, { Vod.chaveNome(nameOf(atual[it])) }, letra)
                if (i >= 0) { grade.requestFocus(); grade.setSelection(i); mostrarFocado(atual[i]) }
            }
            if (ordem == Vod.Ordem.NOME) pular() else {
                ordem = Vod.Ordem.NOME
                guardarOrdem()
                recalcular(ModoGrade.NOVA) { pular() }
            }
        }
    }

    /**
     * Legendado sem a versão dublada junto (selo LEG no pôster). Espera o índice de versões: nos primeiros segundos
     * (índice ainda vazio) todo legendado parecia sem par e ganhava o selo (visto na Sala, 19/11/2026). Índice vazio de
     * verdade = nenhum nome com marca, então nenhum LEG para mostrar.
     */
    protected fun soLegendado(t: T): Boolean =
        indiceVersoes.isNotEmpty() && Idioma.versao(nameOf(t), groupOf(t)) == Idioma.Versao.LEGENDADA && outraVersao(t) == null

    // ---------------------------------------------------------------- peças de tela

    protected fun coluna(titulo: TextView, lista: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; addView(titulo); addView(lista, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    protected fun rotulo(t: String) = TextView(this).apply {
        text = t; textSize = Estilo.Leitura.ROTULO; typeface = Fontes.nunito(600); setTextColor(Estilo.TEXTO_3)
        setPaddingRelative(dp(10), dp(4), dp(10), dp(8)); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    // ---------------------------------------------------------------- a grade de pôsteres (igual em Filmes e Séries)
    // Enxugamento da G (01/12/2026): grade, teclas, medida, moldura de foco e vidro dos selos eram cópias nas duas telas.

    /** Medida atual da grade (PosterGridSize); até a grade ter tamanho, a de antes (5 colunas, pôster de 180). */
    protected var medidaGrade = PosterGridSize.Medida(Estilo.Leitura.GRADE_COLUNAS, Estilo.Leitura.POSTER_ALTURA, Estilo.Leitura.POSTER_ALTURA + PosterGridSize.EXTRA_CARD)

    /**
     * A grade de pôsteres. Colunas e altura do pôster pelo espaço real (PosterGridSize, 19/11/2026): 2 fileiras inteiras,
     * sem fileira cortada.
     */
    protected fun novaGrade(): GridView = GridView(this).apply {
        numColumns = Estilo.Leitura.GRADE_COLUNAS
        horizontalSpacing = dp(PosterGridSize.VAO_COLUNAS); verticalSpacing = dp(PosterGridSize.VAO_FILEIRAS)
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        estiloLista(this)
        setPaddingRelative(dp(4), dp(4), dp(4), dp(4)); clipToPadding = false
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val d = resources.displayMetrics.density
            val m = PosterGridSize.calcular(((r - l - v.paddingLeft - v.paddingRight) / d).toInt(), ((b - t - v.paddingTop - v.paddingBottom) / d).toInt())
            if (m == medidaGrade) return@addOnLayoutChangeListener
            medidaGrade = m
            // Depois deste layout (mudar a grade dentro dele seria ignorado): as colunas novas e os cards na altura nova.
            v.post { if (!isDestroyed) { numColumns = m.colunas; adaptadorGrade.notifyDataSetChanged() } }
        }
    }

    /** Teclas, foco e OK da grade. ◀ na 1ª coluna volta para a categoria escolhida; ▶ na última pula para as letras. */
    protected fun ligarGrade(abrir: (T) -> Unit) {
        grade.setOnKeyListener { v, tecla, e ->
            val codigo = br.paulo.tvlauncher.Rtl.tecla(tecla, v)   // 16.8: no árabe a coluna de categorias fica à direita
            if (e.action != KeyEvent.ACTION_DOWN) false
            else if (codigo == KeyEvent.KEYCODE_DPAD_LEFT && grade.selectedItemPosition % grade.numColumns == 0) { coluna.focar(); true }
            // ▶ na última coluna de uma grade grande: as letras, para pular (acréscimo 3).
            else if (codigo == KeyEvent.KEYCODE_DPAD_RIGHT && e.repeatCount == 0 && podePularLetra() &&
                (grade.selectedItemPosition % grade.numColumns == grade.numColumns - 1 || grade.selectedItemPosition == naGrade.size - 1)) { pularParaLetra(); true }
            else false
        }
        grade.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { mostrarFocado(naGrade.getOrNull(pos)) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        grade.setOnItemClickListener { _, _, pos, _ -> naGrade.getOrNull(pos)?.let(abrir) }
    }

    internal fun estiloLista(l: AbsListView) {
        l.isVerticalScrollBarEnabled = false
        PlayerFoco.molduraSoComFoco(l, GradientDrawable().apply { cornerRadius = dp(Estilo.RAIO_PEQUENO).toFloat(); setColor(Estilo.SUPERFICIE_ALTA); setStroke(dp(2), papel) })
        l.setDrawSelectorOnTop(l is GridView)   // no pôster a moldura vai por cima (a capa cobre o fundo)
        l.cacheColorHint = Color.TRANSPARENT
        if (l is ListView) l.divider = null
    }

    // ---------------------------------------------------------------- card do pôster (Filmes e Séries)

    /** Peças de um card da grade de pôsteres; o mesmo em Filmes e Séries (04/12/2026, antes copiado nas duas). */
    protected class PosterCard(val capa: android.widget.ImageView, val nome: TextView, val barra: BarraTempo.Barra,
                               val etiqueta: TextView, val estrela: TextView, val moldura: View, val selo: TextView)

    /**
     * Card novo da grade: capa 2:3 com a etiqueta (embaixo, à esquerda), a estrela dos interesses (em cima, à direita), o
     * selo LEG (em cima, à esquerda) e o nome por cima do cinza de espera; a barra de progresso fica embaixo do pôster.
     */
    protected fun novoPosterCard(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(4), dp(4), dp(4), dp(6)) }
        val capa = CapaCartao(this, dp(8).toFloat())   // cinza só enquanto o pôster não chega (CapaCartao.kt)
        // Largura da coluna / altura 2:3 (pôster de cinema). A largura real vem do GridView; aqui uma altura fixa basta.
        val moldura = FrameLayout(this)
        moldura.addView(capa, FrameLayout.LayoutParams(-1, -1))
        val etiqueta = TextView(this).apply {
            textSize = Estilo.Leitura.DICA; typeface = fonteMedia; setTextColor(papel); setPaddingRelative(dp(7), dp(2), dp(7), dp(2))
            background = vidro(Estilo.RAIO_PEQUENO)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END   // selo de uma linha: nunca cobre metade do pôster
        }
        moldura.addView(etiqueta, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.START).apply { setMargins(dp(5), 0, 0, dp(5)) })
        val estrela = TextView(this).apply {
            text = "★"; textSize = 18f; setTextColor(ambar); setPaddingRelative(dp(6), dp(1), dp(6), dp(2))
            background = vidro(Estilo.RAIO_PEQUENO)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO   // a ★ é lida no nome do pôster (PosterName)
        }
        moldura.addView(estrela, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END).apply { setMargins(0, dp(5), dp(5), 0) })
        // 19/11/2026: o nome saiu de cima do pôster (repetia o título da arte e gastava 48 dp por fileira). Fica POR CIMA
        // do cinza de espera, centrado, e some quando o pôster chega; o título em foco aparece grande no topo.
        val nome = TituloCard(this, Estilo.Leitura.CARD).apply {
            setTextColor(papel); maxLines = 4; ellipsize = TextUtils.TruncateAt.END; gravity = android.view.Gravity.CENTER
            setPaddingRelative(dp(6), dp(6), dp(6), dp(6))
        }
        moldura.addView(nome, 1, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER))
        capa.aoTrocar = { tem -> nome.visibility = if (tem) View.INVISIBLE else View.VISIBLE }
        // Selo LEG (em cima, à esquerda; a estrela fica à direita): no lugar do "Leg" que vinha colado no nome.
        val selo = TextView(this).apply {
            text = getString(R.string.filmes_selo_leg); textSize = Estilo.Leitura.DICA; typeface = fonteMedia; setTextColor(papel)
            setPaddingRelative(dp(6), dp(1), dp(6), dp(2)); visibility = View.GONE
            background = vidro(Estilo.RAIO_PEQUENO)
        }
        moldura.addView(selo, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START).apply { setMargins(dp(5), dp(5), 0, 0) })
        col.addView(moldura, LinearLayout.LayoutParams(-1, dp(medidaGrade.alturaPoster)))
        val barra = BarraTempo.Barra(this)
        col.addView(barra, LinearLayout.LayoutParams(-1, dp(BarraTempo.ESPESSURA_DP)).apply { topMargin = dp(5) })
        // 4 + pôster + barra (5 + 5) + 6 = PosterGridSize.EXTRA_CARD
        col.layoutParams = AbsListView.LayoutParams(-1, dp(medidaGrade.alturaCard))
        col.tag = PosterCard(capa, nome, barra, etiqueta, estrela, moldura, selo)
        return col
    }

    /** O card de [reuso] (ou um novo), com a altura acertada se a grade mudou de tamanho depois que ele foi feito. */
    protected fun posterCard(reuso: View?): Pair<View, PosterCard> {
        val v = reuso ?: novoPosterCard()
        val c = v.tag as PosterCard
        val alturaCard = dp(medidaGrade.alturaCard)
        if (v.layoutParams.height != alturaCard) {
            v.layoutParams.height = alturaCard
            c.moldura.layoutParams.height = dp(medidaGrade.alturaPoster)
        }
        return v to c
    }

    /**
     * O que é igual nos dois catálogos: nome (só aparece enquanto o pôster não chega, CapaCartao.aoTrocar), selo LEG,
     * estrela dos interesses e o pôster. A etiqueta e a barra a tela acerta antes, cada uma com a sua regra.
     */
    protected fun preencherPosterCard(v: View, c: PosterCard, nome: String, ano: Int?, soLegendado: Boolean, interesse: Boolean, capa: String) {
        c.nome.text = Vod.nomeTela(Idioma.semMarca(nome), ano)
        c.selo.visibility = if (soLegendado) View.VISIBLE else View.GONE
        c.estrela.visibility = if (interesse) View.VISIBLE else View.GONE
        (c.capa as? CapaCartao)?.semente = Idioma.semMarca(nome)   // capa gerada quando não há pôster (ideia 8)
        PlayerLogos.carregar(this, capa, c.capa, lado = 360)
        // Nome do pôster para o leitor de tela: título, legendado e etiqueta. O nome escrito some quando o pôster
        // chega, e o item da grade ficava sem nome no nó (árvore de acessibilidade da Sala, 03/12/2026).
        v.contentDescription = PosterName.of(c.nome, c.selo, c.etiqueta, naLista = interesse)
    }

    /** Vidro escuro dos selos do pôster e do aviso de carregando. */
    protected fun vidro(raio: Int) = GradientDrawable().apply { cornerRadius = dp(raio).toFloat(); setColor(VIDRO) }

    internal fun dp(v: Int) = Estilo.dp(this, v)
}
