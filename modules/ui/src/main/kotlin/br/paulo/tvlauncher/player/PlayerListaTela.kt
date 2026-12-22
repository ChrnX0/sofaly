package br.paulo.tvlauncher.player

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.Rtl
import br.paulo.tvlauncher.home.IconeMidia
import br.paulo.tvlauncher.settings.Fontes
import java.text.SimpleDateFormat
import java.util.Locale
import br.paulo.tvlauncher.image.BakedGradient

/**
 * Player universal, lista completa (06/11/2026): a tela de canais que abre com OK por cima do vídeo.
 *
 *   [ categorias ]  [ canais da categoria         ]  [ detalhe do canal em foco ]
 *     Todos 312       12  (logo) Canal  programa ▬     logo, programa de agora, horário,
 *     Favoritos 4     13  (logo) Canal  programa ▬     barra, descrição e o que vem depois
 *     Recentes 9      ...
 *     Esportes 42
 *
 * As duas listas são ListView (do próprio Android): só cria as linhas que cabem na tela, então 20 mil canais custam o
 * mesmo que 20. O ◀ ▶ entre as colunas é a navegação de foco padrão do Android (a Activity devolve false para essas teclas).
 *
 * Teclas: ▲▼ andam; ◀ ▶ trocam de coluna; OK num canal assiste; OK segurado 2 s (ou MENU) põe/tira dos favoritos;
 * OK segurado numa categoria esconde/mostra a categoria; VOLTAR fecha.
 * Coluna de categorias (18/11/2026): "TV" com Buscar e Filtro; Favoritos, Recentes e Gravações; "LISTAS" com Todos e
 * Guia ao lado; Esportes; as categorias. Rádio saiu daqui (mora em Ouvir).
 * Filmes e Séries não aparecem aqui: abrem pelos cards da HOME (06/11/2026, pedido do dono).
 */
class PlayerListaTela(
    internal val act: Activity,
    private val aoAssistir: (Canal, String) -> Unit,      // canal escolhido + categoria em que estava
    private val aoFavoritar: (Canal) -> Unit,
    private val aoBuscar: () -> Unit,
    private val aoFiltros: () -> Unit,
    private val aoOcultarGrupo: (String) -> Unit,   // nome do grupo (vazio = "Outros")
    private val aoGuia: (List<Canal>, String) -> Unit,   // guia em grade dos canais da categoria + nome dela
    /** A linha "Gravações" (a tela é feita em outra frente; até lá, a PlayerActivity mostra um aviso). */
    private val aoGravacoes: () -> Unit = {},
    /** "TV ao vivo oficial" (14/12/2026): null = a linha não aparece (Play, modo infantil). Junta as duas TVs num card só na HOME. */
    private val aoVivoOficial: (() -> Unit)? = null,
    /** Lido a cada abertura da lista: o controle parental pode mudar nas Configurações enquanto o player está parado. */
    private val infantil: () -> Boolean = { false },
    /** Modo simples da HOME (ModoSimples): bloco fixo só com Buscar, Favoritos e Recentes, letra maior. */
    private val simples: Boolean = false,
) {
    internal val escala = PlayerAcessivel.escala(simples)
    private val tela = Handler(Looper.getMainLooper())
    internal val papel = Estilo.TEXTO       // cores do sistema de design (Estilo), como em Filmes e no player (ideia 17)
    internal val suave = Estilo.TEXTO_2
    internal val ambar = Estilo.ATENCAO
    internal val fonteMedia = Fontes.nunito(500)
    internal val hora = SimpleDateFormat(br.paulo.tvlauncher.TimeText.pattern(), Locale.getDefault())

    private var canais: List<Canal> = emptyList()
    internal var guia = Guia(emptyList())
    internal var estadoGuia = EstadoGuia.PRONTO   // baixando ou falhou: "sem guia" ainda não é certo
    private var favoritos: Set<String> = emptySet()
    private var recentes: List<String> = emptyList()
    private var grupos: List<GrupoCanais> = emptyList()   // todas as linhas da coluna (ações, fixas e categorias), para achar o nome
    private var esportes: Pair<List<Canal>, Int>? = null    // quantos canais de esporte esta lista tem (conta uma vez por lista)
    private var novos: Pair<List<Canal>, List<Canal>>? = null  // os canais novos desta lista (conta uma vez por lista)
    internal var chave = PlayerLista.TODOS              // categoria cujos canais estão na coluna do meio
    private var doMeio: List<Canal> = emptyList()
    private var atualId: String? = null
    private var busca: Pair<String, List<Canal>>? = null   // termo + resultados (a categoria "Busca")
    private var resumoFiltro = ""                           // "4K · BR" na linha de Filtros
    private var ocultas: Set<String> = emptySet()           // grupos ocultos que estão aparecendo (PIN): ganham o cadeado

    val raiz: FrameLayout = FrameLayout(act).apply {
        visibility = View.GONE
        // Escuro à esquerda, mais claro à direita: o vídeo continua aparecendo atrás do detalhe.
        // Fita pronta esticada (BakedGradient): degradê de tela cheia por cima do vídeo pesava na placa de vídeo da TV.
        background = BakedGradient.of("player/PlayerListaTela", act.resources, GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Estilo.alfa(Estilo.FUNDO, 0xF5), Estilo.alfa(Estilo.FUNDO, 0xE6), Estilo.alfa(Estilo.FUNDO, 0xB3)))
    }
    // Coluna esquerda nova (14/11/2026, esboço tv.png aprovado): ações fixas, LISTAS, Todos e Esportes fixos, A a Z rolando.
    // 14/11/2026 (Paulo): título só "TV", com Buscar e Filtro em botões ao lado, para caber Gravações no bloco.
    private val coluna = ColunaCategorias(act, act.getString(R.string.coluna_tv_titulo),
        aoParar = { escolherGrupo(it) }, aoOk = { okNaColuna(it) },
        aoSegurar = { k -> if (k.startsWith("g:")) aoOcultarGrupo(k.removePrefix("g:")) }, escala = escala, compacta = true)
    private val listaCanais = lista()
    /** "O servidor da sua lista não responde" (07/12/2026): fica acima dos canais, escondida até haver aviso. */
    private val faixaServidor = FaixaServidorFora.nova(act)
    private val tituloMeio = rotulo()
    internal lateinit var detLogo: ImageView
    internal lateinit var detCanal: TextView
    internal lateinit var detTitulo: TextView
    internal lateinit var detHorario: TextView
    internal lateinit var detBarra: BarraTempo.Barra
    internal lateinit var detDescricao: TextView
    internal lateinit var detSeguir: RodapeFicha

    val aberta: Boolean get() = raiz.visibility == View.VISIBLE

    init {
        val colunas = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPaddingRelative(dp(32), dp(26), dp(32), dp(22)) }
        colunas.addView(coluna.raiz, LinearLayout.LayoutParams(dp((Estilo.Leitura.COLUNA_CATEGORIAS * escala).toInt()), -1))
        val meio = coluna(tituloMeio, listaCanais)
        meio.addView(faixaServidor, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        colunas.addView(meio, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(14); marginEnd = dp(18) })
        colunas.addView(montarDetalhe(), LinearLayout.LayoutParams(dp(290), -1))
        raiz.addView(colunas, FrameLayout.LayoutParams(-1, -1))

    }

    /** OK numa linha da coluna: as ações abrem a janela delas (da PlayerActivity); categoria abre e foca os canais. */
    private fun okNaColuna(k: String) {
        when (k) {
            PlayerLista.ACAO_BUSCAR -> aoBuscar()
            PlayerLista.ACAO_FILTROS -> aoFiltros()
            PlayerLista.ACAO_GUIA -> grupos.firstOrNull { it.chave == chave }?.let { aoGuia(doMeio, nomeDoGrupo(it)) }
            PlayerLista.ACAO_GRAVACOES -> aoGravacoes()
            PlayerLista.ACAO_AO_VIVO_OFICIAL -> aoVivoOficial?.invoke()
            else -> { escolherGrupo(k); if (doMeio.isNotEmpty()) listaCanais.requestFocus() }
        }
    }

    // ---------------------------------------------------------------- uso pela PlayerActivity

    /**
     * @param canais já filtrados (PlayerFiltro.aplicar): o que não passa no filtro nem aparece
     * @param ocultas grupos ocultos que estão visíveis agora (depois do PIN), para marcar com o cadeado
     */
    fun abrir(canais: List<Canal>, guia: Guia, favoritos: Set<String>, recentes: List<String>, chave: String, atual: Canal?,
              resumoFiltro: String = "", ocultas: Set<String> = emptySet(), focarCategorias: Boolean = false) {
        this.canais = canais; this.guia = guia; this.favoritos = favoritos; this.recentes = recentes
        this.resumoFiltro = resumoFiltro; this.ocultas = ocultas
        atualId = atual?.id
        busca = busca?.let { (t, r) -> val ids = canais.mapTo(HashSet()) { it.id }; t to r.filter { it.id in ids } }
        montarGrupos()
        this.chave = PlayerLista.chaveValida(grupos, chave)
        mostrarColuna()
        preencherMeio(manterNoAtual = true)
        raiz.visibility = View.VISIBLE
        if (focarCategorias || doMeio.isEmpty()) focarGrupoAtual() else listaCanais.requestFocus()
        conferirServidor()
    }

    /** Lê o estado guardado fora da thread da tela e mostra ou esconde a faixa do servidor. */
    private fun conferirServidor() {
        br.paulo.tvlauncher.Fundo.rodar {
            val avisos = runCatching { ServidorSaude.avisos(act) }.getOrDefault(emptyList())
            tela.post { FaixaServidorFora.mostrar(faixaServidor, avisos) }
        }
    }

    /** Resultado de uma busca: vira a categoria "Busca", já escolhida, com o foco nos canais achados. */
    fun mostrarBusca(termo: String, resultados: List<Canal>) {
        busca = termo to resultados
        montarGrupos()
        chave = PlayerLista.BUSCA
        mostrarColuna()
        preencherMeio(manterNoAtual = false)
        if (doMeio.isEmpty()) focarGrupoAtual() else listaCanais.requestFocus()
    }

    /** O foco está num canal (coluna do meio)? Aí o OK é da PlayerActivity: curto assiste, segurado 2 s favorita. */
    fun canaisComFoco(): Boolean = aberta && listaCanais.hasFocus()
    fun canalEmFoco(): Canal? = doMeio.getOrNull(listaCanais.selectedItemPosition)
    fun assistirEmFoco() { canalEmFoco()?.let { aoAssistir(it, chave) } }

    /** O guia em grade fechou e a lista ficou por baixo: o foco volta para ela. */
    fun voltarFoco() { coluna.focar() }

    private fun focarGrupoAtual() = coluna.focar()

    /**
     * As linhas da coluna. Botões do título: Buscar e Filtro. Ações: Favoritos, Recentes, Guia, Gravações. Fixas: Busca (se houver), Todos, Esportes
     * (se a lista tiver canal de esporte). Rolando: as categorias da lista em ordem alfabética.
     */
    private fun montarGrupos() {
        val base = PlayerLista.grupos(canais, favoritos, recentes, busca?.let { it.first to it.second.size })
        val nEsportes = esportes?.takeIf { it.first === canais }?.second
            ?: canais.count { ColunaRegras.ehEsporte(it.grupo, it.nome) }.also { esportes = canais to it }
        val porChave = base.associateBy { it.chave }
        // Todos virou botão ao lado de "LISTAS" (18/11/2026): as linhas fixas ficam só com Busca e Esportes.
        val nNovos = novos?.takeIf { it.first === canais }?.second?.size
            ?: PlayerLista.novos(canais, System.currentTimeMillis() / 1000).also { novos = canais to it }.size
        val fixas = listOfNotNull(porChave[PlayerLista.BUSCA],
            GrupoCanais(PlayerLista.NOVOS, "", nNovos).takeIf { nNovos > 0 },
            GrupoCanais(PlayerLista.ESPORTES, "", nEsportes).takeIf { nEsportes > 0 })
        val cats = base.filter { it.chave.startsWith("g:") && it.quantos > 0 }
        val (semNome, comNome) = cats.partition { it.nome.isBlank() }
        val rola = comNome.sortedBy { ColunaRegras.chaveAZ(it.nome) } + semNome
        botoes = listOf(GrupoCanais(PlayerLista.ACAO_BUSCAR, "", -1), GrupoCanais(PlayerLista.ACAO_FILTROS, resumoFiltro, -1))
            .let { b -> if (simples) b.filter { it.chave == PlayerLista.ACAO_BUSCAR } else b }   // modo simples: sem Filtro, como antes
        // Pedido do Paulo (18/11/2026): Guia sai das linhas (vai para o lado de "LISTAS") e Rádio sai da TV (está em Ouvir).
        val acoes = listOfNotNull(porChave.getValue(PlayerLista.FAVORITOS), porChave.getValue(PlayerLista.RECENTES),
            GrupoCanais(PlayerLista.ACAO_GRAVACOES, "", -1),
            GrupoCanais(PlayerLista.ACAO_AO_VIVO_OFICIAL, "", -1).takeIf { PlayerLista.mostraAoVivoOficial(aoVivoOficial != null, simples, infantil()) })
            .let { a -> if (simples) PlayerAcessivel.blocoSimples(a, { it.chave }, setOf(PlayerLista.FAVORITOS, PlayerLista.RECENTES)) else a }
        botoesListas = listOf(porChave.getValue(PlayerLista.TODOS), GrupoCanais(PlayerLista.ACAO_GUIA, "", -1))
            .let { b -> if (simples) b.filter { it.chave == PlayerLista.TODOS } else b }   // modo simples: sem a grade do guia, como antes
        // botoesListas vão no fim: as linhas são lidas por posição (ações, fixas, rolando) em mostrarColuna.
        grupos = acoes + fixas + rola + botoesListas
        nAcoes = acoes.size; nFixas = fixas.size
    }
    private var botoes: List<GrupoCanais> = emptyList()
    private var botoesListas: List<GrupoCanais> = emptyList()
    private var nAcoes = 0
    private var nFixas = 0

    private fun linha(g: GrupoCanais) = ColunaCategorias.Linha(
        g.chave, nomeDoGrupo(g), if (g.chave == PlayerLista.ACAO_FILTROS) -1 else g.quantos, iconeDoGrupo(g),
        destaque = g.chave == PlayerLista.ACAO_FILTROS && g.nome.isNotEmpty(),
        detalhe = if (g.chave == PlayerLista.ACAO_FILTROS) g.nome else "")

    private fun mostrarColuna() {
        val l = grupos.map { linha(it) }
        coluna.mostrarBotoes(botoes.map { linha(it) })
        coluna.mostrarBotoesListas(botoesListas.map { linha(it) })
        coluna.mostrar(l.take(nAcoes), l.drop(nAcoes).take(nFixas), l.drop(nAcoes + nFixas).dropLast(botoesListas.size), chave)
    }

    fun fechar() {
        tela.removeCallbacksAndMessages(null); coluna.parar()
        raiz.visibility = View.GONE
    }

    /** O guia terminou de carregar com a lista aberta. */
    fun atualizarGuia(g: Guia) {
        guia = g
        if (!aberta) return
        adaptadorCanais.notifyDataSetChanged()
        mostrarDetalhe(doMeio.getOrNull(listaCanais.selectedItemPosition))
    }

    /** Favorito mudou (OK segurado): redesenha a estrela e a contagem sem tirar o foco do lugar. */
    fun atualizarFavoritos(f: Set<String>) {
        favoritos = f
        montarGrupos()
        mostrarColuna()
        if (chave == PlayerLista.FAVORITOS) {
            val pos = listaCanais.selectedItemPosition
            doMeio = PlayerLista.filtrar(canais, chave, favoritos, recentes)
            adaptadorCanais.notifyDataSetChanged()
            atualizarTituloMeio()
            if (doMeio.isEmpty()) { coluna.focar(); mostrarDetalhe(null) }
            else listaCanais.setSelection(pos.coerceAtMost(doMeio.size - 1))
        } else adaptadorCanais.notifyDataSetChanged()
    }

    /**
     * Teclas que chegam à Activity com a lista aberta (as ▲▼ e OK simples a ListView já tratou). Tudo é tratado aqui,
     * inclusive ◀ ▶, para o foco nunca escapar para fora da lista. Devolve false para o que não é da lista
     * (volume segue para o Android; números, a Activity fecha a lista e digita o canal).
     */
    fun tecla(keyCode: Int, repeticao: Int = 0): Boolean = when (Rtl.tecla(keyCode, listaCanais)) {   // 16.8: colunas espelhadas no árabe
        KeyEvent.KEYCODE_BACK -> {
            if (coluna.temFoco() && doMeio.isNotEmpty()) listaCanais.requestFocus() else fechar()
            true
        }
        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BOOKMARK, KeyEvent.KEYCODE_PROG_YELLOW -> {
            // Segurado: só a 1ª conta (a repetição ligava e desligava o favorito sem parar; caça 02/12/2026).
            if (repeticao == 0 && listaCanais.hasFocus()) doMeio.getOrNull(listaCanais.selectedItemPosition)?.let { aoFavoritar(it) }
            true
        }
        KeyEvent.KEYCODE_DPAD_RIGHT -> {
            if (coluna.temFoco()) {
                // Desceu rápido nas categorias e já apertou ▶: aplica agora a categoria em que parou.
                coluna.chaveEmFoco()?.let { escolherGrupo(it) }
                if (doMeio.isNotEmpty()) listaCanais.requestFocus()
            }
            true
        }
        KeyEvent.KEYCODE_DPAD_LEFT -> { if (!coluna.temFoco()) coluna.focar(); true }
        // ▲▼ e OK repetidos (tecla segurada), CH+ CH- e INFO não podem trocar de canal por baixo da lista.
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
        KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.KEYCODE_INFO -> true
        else -> false   // volume, mídia, números: seguem para a Activity / o Android
    }

    // ---------------------------------------------------------------- colunas

    private fun escolherGrupo(k: String) {
        if (k == chave || k.startsWith("*acao:") || grupos.none { it.chave == k }) return   // passar pelas ações não troca o meio
        chave = k
        coluna.escolher(k)
        preencherMeio(manterNoAtual = true)
    }

    private fun preencherMeio(manterNoAtual: Boolean) {
        doMeio = when (chave) {
            PlayerLista.BUSCA -> busca?.second.orEmpty()
            // Esportes: quem está ao vivo agora (pelo guia) primeiro (acréscimo aprovado em 14/11/2026).
            PlayerLista.ESPORTES -> {
                val agora = System.currentTimeMillis()
                val lista = PlayerLista.filtrar(canais, chave, favoritos, recentes)
                aoVivo = lista.filterTo(HashSet()) { c ->
                    c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.agora(it, agora) }?.let { ColunaRegras.pareceAoVivo(it.titulo, it.categoria) } == true
                }.mapTo(HashSet()) { it.id }
                ColunaRegras.aoVivoPrimeiro(lista) { it.id in aoVivo }
            }
            PlayerLista.NOVOS -> novos?.takeIf { it.first === canais }?.second ?: PlayerLista.novos(canais, System.currentTimeMillis() / 1000)
            else -> PlayerLista.filtrar(canais, chave, favoritos, recentes)
        }
        if (chave != PlayerLista.ESPORTES) aoVivo = emptySet()
        adaptadorCanais.notifyDataSetChanged()
        atualizarTituloMeio()
        val pos = if (manterNoAtual) PlayerLista.posicao(doMeio, atualId) else 0
        // Abre com o canal no meio da coluna, não colado no topo (dá para ver os vizinhos).
        listaCanais.setSelectionFromTop(pos, dp(150))
        mostrarDetalhe(doMeio.getOrNull(pos))
    }

    /** Canais de Esportes com evento ao vivo agora (pelo título no guia): vêm primeiro e levam a etiqueta AO VIVO. */
    private var aoVivo: Set<String> = emptySet()

    private fun atualizarTituloMeio() {
        val nome = grupos.firstOrNull { it.chave == chave }?.let { nomeDoGrupo(it) } ?: ""
        val filtro = listOfNotNull(resumoFiltro.ifEmpty { null }, if (aoVivo.isNotEmpty()) act.getString(R.string.coluna_ao_vivo_primeiro) else null)
            .joinToString("  ·  ").let { if (it.isEmpty()) "" else "  ·  $it" }
        tituloMeio.text = act.getString(R.string.player_canais_de, nome.uppercase(Locale.getDefault()), doMeio.size) + filtro
    }

    private fun nomeDoGrupo(g: GrupoCanais): String = when (g.chave) {
        PlayerLista.TODOS -> act.getString(R.string.player_cat_todos)
        PlayerLista.FAVORITOS -> act.getString(R.string.player_cat_favoritos)
        PlayerLista.RECENTES -> act.getString(R.string.player_cat_recentes)
        PlayerLista.ESPORTES -> act.getString(R.string.coluna_esportes)
        PlayerLista.NOVOS -> act.getString(R.string.coluna_novos_canais)
        PlayerLista.BUSCA -> act.getString(R.string.player_cat_busca, g.nome)
        PlayerLista.ACAO_BUSCAR -> act.getString(R.string.player_acao_buscar)
        PlayerLista.ACAO_FILTROS -> act.getString(R.string.coluna_filtro)
        PlayerLista.ACAO_GUIA -> act.getString(R.string.coluna_guia)
        PlayerLista.ACAO_GRAVACOES -> act.getString(R.string.coluna_gravacoes)
        PlayerLista.ACAO_AO_VIVO_OFICIAL -> act.getString(R.string.live_tv_title)
        else -> PlayerLista.nomeExibido(g.nome).ifEmpty { act.getString(R.string.player_cat_outros) }
    }

    /** Qual ícone a linha da categoria leva (null = nenhum): ações, Favoritos, Recentes, Busca e as ocultas abertas pelo PIN. */
    private fun iconeDoGrupo(g: GrupoCanais): Any? = when (g.chave) {
        PlayerLista.FAVORITOS -> IconePlayer.Tipo.ESTRELA
        PlayerLista.RECENTES -> IconePlayer.Tipo.RECENTES
        PlayerLista.BUSCA, PlayerLista.ACAO_BUSCAR -> IconeMidia.Tipo.LUPA
        PlayerLista.ACAO_FILTROS -> IconePlayer.Tipo.FILTROS
        PlayerLista.ACAO_GUIA -> IconePlayer.Tipo.GRADE
        PlayerLista.ACAO_GRAVACOES -> IconePlayer.Tipo.GRAVACOES
        PlayerLista.ACAO_AO_VIVO_OFICIAL -> IconePlayer.Tipo.PLAY
        PlayerLista.TODOS -> IconePlayer.Tipo.TODOS
        PlayerLista.ESPORTES -> IconePlayer.Tipo.ESPORTE
        PlayerLista.NOVOS -> IconePlayer.Tipo.NOVO
        else -> if (g.nome in ocultas) IconePlayer.Tipo.CADEADO else null
    }

    // Um Drawable por ícone e cor (as linhas são recicladas; criar um a cada desenho seria lixo à toa na TV de 2 GB).

    private val adaptadorCanais = object : BaseAdapter() {
        override fun getCount() = doMeio.size
        override fun getItem(p: Int) = doMeio[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, reuso: View?, pai: ViewGroup?): View {
            val v = reuso ?: novaLinhaCanal()
            val l = v.tag as LinhaCanal
            val c = doMeio[p]
            val agora = System.currentTimeMillis()
            val prog = c.guiaId.takeIf { it.isNotEmpty() }?.let { guia.agora(it, agora) }
            l.numero.text = c.numero.toString()
            // O canal no ar: o acento da marca. Letra de 18 sp sobre a linha grafite pede 4,5:1 e o laranja #FF6A2B dava 3,9:1
            // (auditoria com dados, 02/12/2026): o número usa o laranja claro do alto contraste (ORANGE_HIGH, ≥ 5:1).
            l.numero.setTextColor(if (c.id == atualId) Estilo.acentoAlto else papel)
            l.nome.text = c.nome
            l.sub.text = when {
                // O número em âmbar já marca o canal atual; "assistindo · " cortava o nome do programa (Sala, 17/11/2026).
                prog != null -> prog.titulo
                c.id == atualId -> act.getString(R.string.player_assistindo)
                else -> PlayerLista.nomeExibido(c.grupo)
            }
            // Barra do programa + "faltam 22 min" à direita do nome dele (13/11/2026).
            l.barra.visibility = if (prog != null) View.VISIBLE else View.INVISIBLE
            prog?.let { l.barra.fracao = guia.progresso(it, agora) }
            l.tempo.text = prog?.let { BarraTempo.textoFaltam(act, it.fim - agora) } ?: ""
            l.tempo.visibility = if (prog != null) View.VISIBLE else View.GONE
            l.estrela.visibility = if (c.id in favoritos) View.VISIBLE else View.GONE
            l.vivo.visibility = if (c.id in aoVivo) View.VISIBLE else View.GONE
            PlayerLogos.carregar(act, c.logo, l.logo)
            // Nome para o leitor de tela e a automação, escrito aqui e não por delegate: a ListView troca o delegate das
            // linhas pelo dela (Revisão na Sala, v484635: com o delegate do #1156 a linha seguia sem texto).
            v.contentDescription = listOfNotNull(Estilo.textosAVista(v), if (c.id in favoritos) act.getString(R.string.player_canal_favorito) else null).joinToString(", ")
            return v
        }
    }

    // novaLinhaCanal() e as peças da linha (LinhaCanal): PlayerListRow.kt (Refatoração G, fase 5).

    // ---------------------------------------------------------------- detalhe (direita)

    // montarDetalhe() e mostrarDetalhe(): PlayerListDetail.kt (Refatoração G, fase 5).

    // ---------------------------------------------------------------- peças

    private fun lista() = FocusSelectionListView(act).apply {
        divider = null
        isVerticalScrollBarEnabled = false
        itemsCanFocus = false
        isFocusable = true
        choiceMode = AbsListView.CHOICE_MODE_NONE
        // A moldura branca do foco (só aparece na lista que tem o foco: é o que diz ao usuário em que coluna está).
        PlayerFoco.molduraSoComFoco(this, Estilo.fundo(act, Estilo.FOCO_CARTAO, Estilo.RAIO_PEQUENO, Estilo.TEXTO, Estilo.ANEL_DP))
        setDrawSelectorOnTop(false)
        cacheColorHint = 0
    }

    private fun coluna(titulo: TextView, lista: ListView) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(titulo)
        addView(lista, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    internal fun rotulo() = TextView(act).apply {
        textSize = Estilo.Leitura.ROTULO; typeface = Fontes.nunito(600); setTextColor(Estilo.TEXTO_3)
        setPaddingRelative(dp(10), dp(4), dp(10), dp(8)); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    internal fun dp(v: Int) = Estilo.dp(act, v)

    // Segundo init, no FIM da classe de propósito: o Kotlin inicia as propriedades na ordem em que aparecem, e os
    // adaptadores acima só existem a partir daqui (no 1º init seriam null).
    init {
        listaCanais.adapter = adaptadorCanais
        listaCanais.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { mostrarDetalhe(doMeio.getOrNull(pos)) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        // OK pelo controle não chega aqui (PlayerActivity.dispatchKeyEvent trata curto e segurado 2 s); fica o clique
        // para quem usa outro meio (mouse, toque).
        listaCanais.setOnItemClickListener { _, _, pos, _ -> doMeio.getOrNull(pos)?.let { aoAssistir(it, chave) } }
    }
}
