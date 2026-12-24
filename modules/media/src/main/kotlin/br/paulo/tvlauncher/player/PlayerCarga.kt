package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.network.estadoInternet
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.JsonEmFluxo
import br.paulo.tvlauncher.TvDeVolta
import br.paulo.tvlauncher.games.MeuTimeAdiante
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Player universal, passo 2 (06/11/2026): baixa a lista de canais e o guia de cada conta, com cache em arquivo.
 *
 * Tudo aqui faz rede ou disco: chamar FORA da thread da tela. Regras:
 * - Lista: vale 12 h no cache. Sem rede, usa o cache velho (melhor um canal que talvez mudou do que tela vazia).
 * - Guia: vale 6 h, só os canais da lista e só de 1 h atrás até 32 h à frente, num banco SQLite consultado por canal
 *   (GuiaBanco; o arquivo inteiro não cabe na memória).
 * - Tetos de tamanho: 30 MB para a lista, 150 MB para o guia (lido em fluxo, nunca inteiro na memória).
 * - O endereço nunca vai para o log (no Xtream ele leva a senha): só o nome do servidor.
 */
object PlayerCarga {
    internal const val TAG = "TvLauncher.Player"
    internal const val VALIDADE_LISTA = 12 * 3_600_000L
    internal const val VALIDADE_GUIA = 6 * 3_600_000L
    internal const val MAX_LISTA = 30L * 1024 * 1024
    /**
     * Catálogos Xtream lidos em fluxo ([JsonEmFluxo]): só um item por vez na memória e a leitura para no máximo de
     * itens; o teto aqui só barra servidor que manda sem fim. (Antes: 30 MB inteiros na memória, 3 cópias, e lista
     * maior que isso dava erro em toda abertura.)
     */
    internal const val MAX_FLUXO = 400L * 1024 * 1024
    internal const val MAX_GUIA = 150L * 1024 * 1024
    private const val AGENTE = "TvLauncher-Player/1.0"

    internal fun arquivoCanais(ctx: Context, fonte: FonteTv) = PlayerArmazem.arquivoCanais(ctx, fonte)
    /** Desde 10/11/2026 o guia fica num banco SQLite (GuiaBanco). O guia.json antigo é só apagado (migração). */
    private fun arquivoGuia(ctx: Context) = File(PlayerArmazem.pasta(ctx), "guia.db")
    private fun guiaJsonAntigo(ctx: Context) = File(PlayerArmazem.pasta(ctx), "guia.json")
    /** "Meu time" com alcance de dias (ideia 16): as partidas achadas além da janela do guia, gravadas junto com ele. */
    internal fun arquivoAdiante(ctx: Context) = File(PlayerArmazem.pasta(ctx), "meutime.json")

    /** As partidas do "Meu time" guardadas no último download do guia (até 7 dias à frente). Pequena; nunca baixa. */
    fun partidasAdiante(ctx: Context): List<MeuTimeAdiante.Partida> =
        MeuTimeAdiante.deJson(runCatching { arquivoAdiante(ctx).readText() }.getOrNull())

    /**
     * A conta mudou de endereço (07/12/2026): a lista guardada continua valendo para mostrar (favoritos e "Continuar" são do
     * mesmo provedor), mas fica "velha" para a próxima abertura baixar do endereço novo.
     */
    fun envelhecerCache(ctx: Context, id: String) {
        listOf(File(PlayerArmazem.pastaCatalogo(ctx), "$id.canais.json"), File(PlayerArmazem.pasta(ctx), "$id.m3u-canais.json"),
            arquivoFilmes(ctx, id), arquivoSeries(ctx, id)).forEach { if (it.exists()) it.setLastModified(1L) }
    }

    fun apagarCache(ctx: Context, id: String) {
        // O histórico da conta vai para o livro estável ANTES de o catálogo dela sumir: é a última hora em que se sabe o
        // título de cada filme e série que ela viu (HistoricoEstavel; a conta nova do mesmo provedor o recebe).
        HistoricoEstavel.arquivar(ctx, lerGuardado(arquivoFilmes(ctx, id)) { Vod.filmesDeArquivo(it, id) }, lerGuardado(arquivoSeries(ctx, id)) { Series.seriesDeArquivo(it, id) })
        // Os dois lugares do cache de canais (conta Xtream no catálogo; lista M3U no interno: PlayerArmazem.arquivoCanais).
        listOf(File(PlayerArmazem.pastaCatalogo(ctx), "$id.canais.json"), File(PlayerArmazem.pasta(ctx), "$id.m3u-canais.json"))
            .forEach { it.delete(); CatalogBin.arquivo(it).delete() }
        // Com as cópias binárias (CatalogBin): sem o JSON elas já não valeriam, mas não ficam ocupando o disco.
        listOf(arquivoFilmes(ctx, id), arquivoSeries(ctx, id)).forEach { it.delete(); CatalogBin.arquivo(it).delete() }
        // Gravação interrompida deixa um temporário (.tmp-xxxx) com o mesmo conteúdo, e o da lista M3U pode ter a senha.
        listOf(PlayerArmazem.pasta(ctx), PlayerArmazem.pastaCatalogo(ctx)).forEach { pasta ->
            pasta.listFiles { f -> f.name.startsWith("$id.") && f.name.contains(".tmp-") }?.forEach { it.delete() }
        }
        // O guia é de todas as contas juntas: refaz na próxima abertura.
        synchronized(this) { ultimaTentativaGuia = 0L }
        marcaTentativa(ctx).delete()
        GuiaBanco.apagar(arquivoGuia(ctx)); guiaJsonAntigo(ctx).delete(); arquivoAdiante(ctx).delete()
    }

    /**
     * Canais de todas as contas, juntos e sem número repetido, e depois o catálogo oficial curado (TV ao vivo grátis,
     * [CanalOficiais]) sem repetir o que o usuário já tem. É o mesmo funil do player, do painel, da voz e do parental,
     * então o canal do catálogo já tem guia, favorito e bloqueio. A lista de fábrica começa vazia: nada muda até um
     * canal ter os termos conferidos.
     */
    fun canais(ctx: Context, forcar: Boolean = false, aceitarVencida: Boolean = false): List<Canal> {
        // Marcas finas de tempo (#1595, meta: TV ao vivo abrindo em menos de 1 s): onde vai cada fatia da abertura.
        val t0 = android.os.SystemClock.elapsedRealtime()
        val fontes = PlayerArmazem.fontes(ctx)
        val tFontes = android.os.SystemClock.elapsedRealtime() - t0
        // Abertura a frio (aceitarVencida): a conta SEM cache não segura a TV. Medido na Sala (09/12/2026, #1595): uma conta
        // sem lista guardada baixava na frente, 2,9 s, enquanto a outra já tinha 2779 canais lidos em 0,3 s. Se alguma
        // conta tem cache, abre só com elas; a de cache faltando entra pelo `listaVencida` (que vê "sem cache" como vencida)
        // na atualização em segundo plano logo depois. Sem cache em nenhuma, baixa como sempre (não há o que mostrar).
        fun comCache(f: FonteTv) = arquivoCanais(ctx, f).let { it.exists() && it.length() > 0 }
        val soComCache = PlayerDados.abreSoComCache(aceitarVencida, forcar, fontes.map { comCache(it) })
        val porFonte = fontes.map { f ->
            val t = android.os.SystemClock.elapsedRealtime()
            val lista = if (soComCache && !comCache(f)) emptyList() else canaisDaFonte(ctx, f, forcar, aceitarVencida)
            Log.i(TAG, "conta ${f.servidorVisivel}: ${lista.size} canais em ${android.os.SystemClock.elapsedRealtime() - t} ms")
            f to lista
        }
        val t1 = android.os.SystemClock.elapsedRealtime()
        val juntos = PlayerDados.juntar(porFonte)
        val t2 = android.os.SystemClock.elapsedRealtime()
        val tudo = comCatalogo(ctx, juntos)
        val t3 = android.os.SystemClock.elapsedRealtime()
        Log.i(TAG, "canais: listas ${t1 - t0} ms (contas $tFontes ms), juntar ${t2 - t1} ms, catálogo oficial ${t3 - t2} ms")
        return tudo
    }

    private fun comCatalogo(ctx: Context, doUsuario: List<Canal>): List<Canal> = CanalOficiais.juntar(doUsuario, CatalogoOficialConfig.lista(ctx))

    /**
     * Canais para a voz e o Claude ("coloca na Globo", CanalTv): só o cache, MESMO vencido. NUNCA baixa: baixar uma lista
     * de 30 MB no processo da HOME travaria a fila dos pedidos; conta sem cache fica de fora (o CanalBusca responde "abra
     * a TV ao vivo uma vez", e o player grava o cache quando abre). Ids e números iguais aos do player (mesmo juntar).
     */
    fun canaisDoCache(ctx: Context, fontes: List<FonteTv> = PlayerArmazem.fontes(ctx)): List<Canal> =
        comCatalogo(ctx, PlayerDados.juntar(fontes.map { f ->
            val cache = arquivoCanais(ctx, f)
            f to (if (cache.exists()) runCatching { CatalogBin.lerCanaisComGuia(cache)?.let { PlayerDados.canaisDeGuardados(it.guardados, f, guiaLimpo = it.guiaLimpo) } ?: PlayerDados.canaisDeJson(cache.readText(), f) }.getOrDefault(emptyList()) else emptyList())
        }))

    /** Os programas guardados de alguns canais, lidos em fluxo do cache do guia (nunca baixa). Sem cache: guia vazio. */
    fun guiaDoCache(ctx: Context, guiaIds: Set<String>): Guia {
        // O guia virou SQLite (guia.db): abre só para leitura, pega os canais pedidos e fecha na hora (não prende o banco
        // no processo da HOME). Antes lia o arquivo como texto JSON e o "o que passa" voltava sempre vazio.
        if (guiaIds.isEmpty() || !arquivoGuia(ctx).exists()) return Guia(emptyList())
        val banco = GuiaBanco.abrir(arquivoGuia(ctx)) ?: return Guia(emptyList())
        return try { Guia(banco.doCanais(guiaIds)?.values?.flatten().orEmpty()) } finally { banco.fechar() }
    }

    /**
     * A lista já lida de cada conta, em memória (#1595: reler e converter o JSON inteiro a cada abertura da TV custava 2,6 a
     * 4,8 s na Sala 32 bits). A chave é a conta + o arquivo (caminho, data e tamanho): baixar de novo ou invalidar o cache
     * troca a data e a lista é lida outra vez. SoftReference: se faltar memória no processo da HOME, o sistema solta.
     */
    private class ListaLida(val fonte: FonteTv, val caminho: String, val data: Long, val tamanho: Long, val canais: java.lang.ref.SoftReference<List<Canal>>)
    private val listasLidas = HashMap<String, ListaLida>()

    private fun lerDoCache(cache: File, fonte: FonteTv): List<Canal> {
        val data = cache.lastModified(); val tamanho = cache.length()
        synchronized(listasLidas) {
            listasLidas[fonte.id]?.takeIf { it.fonte == fonte && it.caminho == cache.path && it.data == data && it.tamanho == tamanho }
                ?.canais?.get()?.let { return it }
        }
        val t0 = android.os.SystemClock.elapsedRealtime()
        val lidos = canaisDoArquivo(cache, fonte)
        Log.i(TAG, "lista lida do arquivo: ${lidos.size} canais em ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        if (lidos.isNotEmpty()) synchronized(listasLidas) { listasLidas[fonte.id] = ListaLida(fonte, cache.path, data, tamanho, java.lang.ref.SoftReference(lidos)) }
        return lidos
    }

    /** Alguma conta com a lista vencida (ou sem cache): quem abriu com [canais] `aceitarVencida` deve atualizar depois. */
    fun listaVencida(ctx: Context): Boolean = PlayerArmazem.fontes(ctx).any {
        val c = arquivoCanais(ctx, it)
        !c.exists() || ClockAge.of(c.lastModified()) >= VALIDADE_LISTA
    }

    /**
     * De quando é a lista guardada de cada conta. O player fica vivo por dias (singleTask) com a lista na memória: se
     * isto mudou, outra tela ou processo baixou a lista de novo, ou uma conta entrou, saiu ou trocou de endereço.
     */
    fun marcaDaLista(ctx: Context): Map<FonteTv, Long> = PlayerArmazem.fontes(ctx).associateWith { arquivoCanais(ctx, it).lastModified() }

    /**
     * [aceitarVencida]: usa o cache mesmo passado das 12 h, sem baixar (a TV ao vivo abre na hora com a lista de ontem e
     * atualiza em segundo plano, #1595: o download parava a abertura por 4,6 s). Sem cache, baixa como sempre.
     */
    fun canaisDaFonte(ctx: Context, fonte: FonteTv, forcar: Boolean = false, aceitarVencida: Boolean = false): List<Canal> {
        val tA = android.os.SystemClock.elapsedRealtime()
        val cache = arquivoCanais(ctx, fonte)
        val fresco = cache.exists() && (aceitarVencida || ClockAge.of(cache.lastModified()) < VALIDADE_LISTA)
        Log.i(TAG, "pasta e idade da lista: ${android.os.SystemClock.elapsedRealtime() - tA} ms")   // #1595
        if (fresco && !forcar) lerDoCache(cache, fonte).takeIf { it.isNotEmpty() }?.let { return it }
        val baixados = runCatching { baixarCanais(ctx, fonte) }
            // Só o tipo: a mensagem do okhttp ("Invalid URL: ... for <url>") traz o endereço com usuário e senha.
            .onFailure { Log.w(TAG, "lista de ${fonte.servidorVisivel}: ${it.javaClass.simpleName}"); ServidorSaude.falhou(ctx, fonte.id, it) }
            .getOrNull()
        if (!baixados.isNullOrEmpty()) {
            ServidorSaude.deuCerto(ctx, fonte.id)
            if (gravarAtomico(cache, PlayerDados.canaisParaJson(baixados, fonte))) copiaCanaisAposBaixar(cache)
            return baixados
        }
        return if (cache.exists()) canaisDoArquivo(cache, fonte) else emptyList()
    }

    /**
     * Lê a lista guardada. Arquivo ausente, pasta no lugar ou disco com erro vale como lista vazia (antes o `readText`
     * jogava IOException e derrubava a abertura da TV ao vivo). JSON que não converte é arquivo ESTRAGADO: apaga, para o
     * próximo [canaisDaFonte] baixar de novo (antes ficava no disco e era relido, vazio, a cada abertura, em silêncio).
     * Só o tipo do erro vai ao log: a mensagem do parser pode trazer pedaço da lista (endereços com usuário e senha).
     */
    fun canaisDoArquivo(cache: File, fonte: FonteTv): List<Canal> {
        if (!cache.isFile) return emptyList()
        // Cópia binária (CatalogBin, 15/12/2026): mesma lista, sem converter o JSON caractere a caractere.
        val t0 = android.os.SystemClock.elapsedRealtime()
        CatalogBin.lerCanaisComGuia(cache)?.let {
            val lido = android.os.SystemClock.elapsedRealtime() - t0
            val tempos = LongArray(2)
            val canais = PlayerDados.canaisDeGuardados(it.guardados, fonte, tempos, it.guiaLimpo)
            Log.i(TAG, "lista ${cache.name}: cópia binária (ler $lido ms, canais ${tempos[0]} ms, guia ${tempos[1]} ms${if (it.guiaLimpo) ", já limpo" else ""})")
            return canais
        }
        val marca = CatalogBin.marca(cache)
        val texto = try { cache.readText() } catch (e: java.io.IOException) {
            Log.w(TAG, "lista guardada não abre: ${e.javaClass.simpleName}"); return emptyList()
        }
        val guardados = try { PlayerDados.guardadosDeArray(org.json.JSONArray(texto)) } catch (e: Exception) {
            Log.w(TAG, "lista guardada estragada (${e.javaClass.simpleName}): apagada para baixar de novo")
            cache.delete(); return emptyList()
        }
        if (guardados.isNotEmpty()) br.paulo.tvlauncher.Fundo.rodar("catalogo-bin") { CatalogBin.gravarCanais(cache, marca, guardados) }
        return PlayerDados.canaisDeGuardados(guardados, fonte)
    }

    /**
     * Cópia binária da lista logo depois de baixar (15/12/2026), como no catálogo de filmes: relê o JSON recém-gravado
     * em segundo plano, para a cópia ser exatamente o que a leitura do JSON daria. Sem isso, a 1ª abertura fria depois de
     * cada download (a cada 12 h) ainda pagava a conversão do JSON.
     */
    private fun copiaCanaisAposBaixar(cache: File) {
        br.paulo.tvlauncher.Fundo.rodar("catalogo-bin") {
            val marca = CatalogBin.marca(cache)
            val t0 = android.os.SystemClock.elapsedRealtime()
            val ok = runCatching { CatalogBin.gravarCanais(cache, marca, PlayerDados.guardadosDeArray(org.json.JSONArray(cache.readText()))) }.getOrDefault(false)
            Log.i(TAG, "lista ${cache.name}: cópia binária após baixar ${if (ok) "pronta" else "não gravada"} em ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }
    }

    /** As categorias do Xtream; resposta que não é uma lista JSON (página de erro com 200) também conta como falha. */
    internal fun categoriasOuFalha(url: String): List<Xtream.Categoria> {
        val texto = baixarTexto(url, 5L * 1024 * 1024)
        org.json.JSONArray(texto)   // joga JSONException se não for uma lista
        return Xtream.lerCategorias(texto)
    }

    private fun baixarCanais(ctx: Context, fonte: FonteTv): List<Canal> {
        // Lista M3U lida linha a linha direto da rede: o texto inteiro (até 30 MB, o dobro na memória) nunca é montado.
        val principal: Xtream.Conta = fonte.xtream
            ?: return abrir(fonte.endereco, MAX_LISTA).bufferedReader(Charsets.UTF_8).use { M3u.ler(M3u.linhas(it)) }
        // Servidor reserva (11/11/2026): o principal primeiro; se ele não responder como Xtream, os reservas, em ordem.
        // O 1º que responde vira o principal (PlayerArmazem.promoverServidor). Conta recusada NÃO troca de servidor:
        // é a mesma conta em todos, e a recusa é dela.
        var conta: Xtream.Conta = principal
        var situacao: Xtream.Situacao? = null
        var falha: Throwable? = null
        for (servidor in listOf(fonte.endereco) + fonte.reservas) {
            val tentativa = principal.copy(servidor = servidor)
            val s = runCatching { Xtream.lerSituacao(baixarTexto(Xtream.urlApi(tentativa), 1024 * 1024)) }
                .onFailure { falha = it }.getOrNull() ?: continue
            conta = tentativa; situacao = s
            if (servidor != fonte.endereco && PlayerArmazem.promoverServidor(ctx, fonte.id, servidor))
                Log.i(TAG, "servidor reserva em uso: ${servidor.substringAfter("://").substringBefore('/')}")
            break
        }
        if (situacao == null) throw (falha as? IOException ?: IOException("o servidor não respondeu como Xtream"))
        PlayerArmazem.definirVencimento(ctx, fonte.id, fonte.nome, situacao.expiraEm)   // pílula "vence em N dias" da HOME
        if (!situacao.ativa) throw IOException("conta ${situacao.status.ifEmpty { "recusada" }}")
        // Sem as categorias nada aqui é escondido (adulto, grupos ocultos, controle parental só olham o nome do grupo)
        // e a lista sem grupos ficaria 12 h como "fresca". Falhou: a carga inteira falha e fica a lista guardada.
        val categorias = categoriasOuFalha(Xtream.urlCategoriasAoVivo(conta))
        return abrir(Xtream.urlCanaisAoVivo(conta), MAX_FLUXO).use { Xtream.lerCanais(JsonEmFluxo.objetos(it.reader()), conta, categorias) }
    }

    /**
     * Situação da conta (área "Conta" das Configurações): o login Xtream de novo, que devolve user_info. Lista M3U
     * comum = null sem rede nenhuma. Chamar fora da thread da tela. O endereço leva a senha: nunca vai para o log.
     */
    fun situacao(fonte: FonteTv): Xtream.Situacao? {
        val conta = ContaIptv.contaConsultavel(fonte) ?: return null
        return runCatching { Xtream.lerSituacao(baixarTexto(Xtream.urlApi(conta), 1024 * 1024)) }
            .onFailure { Log.w(TAG, "conta de ${fonte.servidorVisivel}: ${it.javaClass.simpleName}") }.getOrNull()
    }

    /** Situação da conta dona de um canal (pelo endereço do vídeo). Fora da thread da tela; null = sem resposta. */
    fun situacaoDaConta(conta: Xtream.Conta): Xtream.Situacao? =
        runCatching { Xtream.lerSituacao(baixarTexto(Xtream.urlApi(conta), 1024 * 1024)) }.getOrNull()
            ?.also { if (Xtream.soHls(it.formatos)) runCatching { FormatoAoVivo.lembrarHls(AppContext.app, conta.servidor + "/") } }

    /**
     * Guia curto do próprio servidor (get_short_epg), reserva para canal que o XMLTV não cobre (18/11/2026). Fora da
     * thread da tela; null = sem resposta. O endereço leva a senha: nunca vai para o log.
     */
    fun guiaCurto(o: TvDeVolta.Origem): List<TvDeVolta.Programa>? =
        runCatching { TvDeVolta.lerTabela(baixarTexto(Xtream.urlGuiaCurto(o.conta, o.streamId, 4), 512 * 1024)) }.getOrNull()

    /**
     * TV de volta: os programas do canal que o servidor guardou e o fuso dele (o endereço do arquivo vai no horário do
     * servidor). Chamar fora da thread da tela. null = sem resposta (rede, servidor fora). Os endereços levam a senha:
     * nunca vão para o log.
     */
    fun tvDeVolta(o: TvDeVolta.Origem): Pair<List<TvDeVolta.Programa>, java.util.TimeZone>? = runCatching {
        val fuso = TvDeVolta.fuso(runCatching { baixarTexto(Xtream.urlApi(o.conta), 1024 * 1024) }.getOrNull())
        TvDeVolta.lerTabela(baixarTexto(TvDeVolta.urlTabela(o), 8L * 1024 * 1024)) to fuso
    }.onFailure { Log.w(TAG, "TV de volta: ${it.javaClass.simpleName}") }.getOrNull()

    // O guia aberto neste processo (o player roda no processo ":player", a HOME no principal: cada um tem o seu).
    // Reaproveitado enquanto o arquivo não mudar, para não abrir o banco de novo a cada chamada.
    private var guiaAberto: Guia? = null
    private var chaveAberto = ""
    // Última vez que este processo tentou baixar o guia. Sem guia nenhum (conta sem EPG), evita baixar a cada volta ao player.
    @Volatile private var ultimaTentativaGuia = 0L

    /**
     * A última tentativa de QUALQUER processo (o :player e a HOME baixam o guia cada um): a data de um arquivo vazio
     * na pasta do player. Antes era só a variável do processo, e cada processo novo baixava o guia inteiro de novo
     * (até 150 MB) quando o fornecedor atrasa o XMLTV. O conteúdo diz por que ela falhou ([FalhaGuia]); vazio = não falhou.
     */
    private fun marcaTentativa(ctx: Context) = File(PlayerArmazem.pasta(ctx), "guia.tentativa")
    private fun ultimaTentativa(ctx: Context) = maxOf(ultimaTentativaGuia, marcaTentativa(ctx).lastModified())
    internal fun anotarTentativa(ctx: Context, agora: Long, falha: FalhaGuia? = null) {
        ultimaTentativaGuia = agora
        runCatching { marcaTentativa(ctx).let { it.writeText(falha?.name.orEmpty()); it.setLastModified(agora) } }
            .onFailure { Log.w(TAG, "guia: não anotei a tentativa (${it.javaClass.simpleName})") }
    }

    /** Por que o último download do guia (de qualquer processo) não trouxe nada; null = não falhou. Disco: fora da tela. */
    fun falhaDoGuia(ctx: Context): FalhaGuia? = FalhaGuia.ler(runCatching { marcaTentativa(ctx).takeIf { it.exists() }?.readText() }.getOrNull())

    private fun podeTentarGuia(ctx: Context, agora: Long) =
        FalhaGuia.podeTentar(falhaDoGuia(ctx), ultimaTentativa(ctx), agora) { estadoInternet(ctx).first }

    /** O último download falhou e [g] não tem nada passando agora: a tela diz que não carregou, e não "sem guia". Disco. */
    fun guiaNaoCarregou(ctx: Context, g: Guia): Boolean = falhaDoGuia(ctx) != null && g.comProgramaAgora(System.currentTimeMillis()).isEmpty()

    /** A internet voltou (HistoricoRede): baixa o guia se a última tentativa falhou por falta dela. Fora da thread da tela. */
    fun guiaQuandoAInternetVolta(ctx: Context): Boolean = falhaDoGuia(ctx) == FalhaGuia.SEM_INTERNET && guiaEmSegundoPlano(ctx)

    /**
     * Percorre o guia guardado (nunca baixa): cada programa que começa entre [desde] e [ate]. Abre só para leitura e
     * fecha no fim. false = sem guia. Para os lembretes do "Meu time" (LembretesTv). Disco: FORA da thread da tela.
     */
    /** Os títulos diferentes do guia guardado entre [desde] e [ate] que ainda não acabaram em [agora]. null = sem guia. */
    fun titulosDoGuia(ctx: Context, desde: Long, ate: Long, agora: Long): Set<String>? {
        val banco = GuiaBanco.abrir(arquivoGuia(ctx)) ?: return null
        return try { banco.titulosEntre(desde, ate, agora) } finally { banco.fechar() }
    }

    /** Os programas do guia guardado com um destes títulos, entre [desde] e [ate]. */
    fun programasDoGuia(ctx: Context, titulos: Collection<String>, desde: Long, ate: Long, aoLer: (Programa) -> Unit): Boolean {
        if (titulos.isEmpty()) return true
        val banco = GuiaBanco.abrir(arquivoGuia(ctx)) ?: return false
        return try { banco.programasComTitulos(titulos, desde, ate, aoLer) } finally { banco.fechar() }
    }

    fun varrerGuia(ctx: Context, desde: Long, ate: Long, aoLer: (Programa) -> Unit): Boolean {
        val banco = GuiaBanco.abrir(arquivoGuia(ctx)) ?: return false
        return try { banco.programasEntre(desde, ate, aoLer) } finally { banco.fechar() }
    }

    /**
     * Atualiza o guia sem ninguém abrir a TV ao vivo (Sala, v490854, 07/12/2026: conta nova com 2.414 canais e "0 títulos
     * do guia"; "Hoje na TV", "Meu time" e "Próximo jogo" ficam vazios porque só o player baixava o guia). Chamada pela
     * manutenção da madrugada e pela HOME. Só baixa se o guia está velho ou ausente; [guia] já limita (janela de até 33 h,
     * só os canais da lista, 150 MB de XML lidos em fluxo, 150 mil programas, 1 tentativa por hora). Rede e disco: FORA
     * da thread da tela. true = tentou baixar.
     */
    fun guiaEmSegundoPlano(ctx: Context): Boolean {
        if (!PlayerArmazem.temContas(ctx) || !guiaVelho(ctx)) return false
        val canais = canaisDoCache(ctx)
        if (canais.isEmpty()) return false
        guia(ctx, canais)
        return true
    }

    /**
     * O guia está velho (passou da validade ou nem existe) e já dá para tentar de novo? Também vale o guia novo pela data que
     * não tem nada no ar e cuja troca falhou. Download em andamento = true: quem chama entra na fila de [guia] e recebe o guia
     * novo; sem isso, com a internet de volta e a HOME na frente, a TV ao vivo aberta ficava com o antigo (Codex, #2341).
     * Barato (só a data do arquivo, fora de falha): a PlayerActivity chama ao voltar para a frente e, se for o caso, recarrega o guia fora da thread da tela.
     */
    fun guiaVelho(ctx: Context): Boolean {
        val agora = System.currentTimeMillis()
        val arquivo = arquivoGuia(ctx)
        val velho = !arquivo.exists() || ClockAge.of(arquivo.lastModified(), agora) >= VALIDADE_GUIA
            || (falhaDoGuia(ctx) != null && guiaGuardado(ctx)?.let { guiaNaoCarregou(ctx, it) } == true)
        return baixandoGuia(ctx) || (velho && podeTentarGuia(ctx, agora))
    }

    /**
     * Abre (ou reaproveita) o guia do arquivo. null = arquivo ausente ou que não presta.
     * `guardar = false` (chamadas com forcar, que vêm da HOME: Configurações > Testar, Painel, diagnóstico): abre um Guia
     * avulso que NÃO fica preso no processo; quem chama usa e solta (ou o coletor de lixo solta). Antes ficava aberto na
     * HOME para sempre, com o cache do SQLite e até 300 canais na memória.
     */
    internal fun abrirGuia(arquivo: File, guardar: Boolean = true): Guia? = synchronized(this) {
        if (!guardar) return GuiaBanco.abrir(arquivo)?.let { Guia(it) }
        val chave = "${arquivo.lastModified()}:${arquivo.length()}"
        guiaAberto?.let { if (chave == chaveAberto && arquivo.exists()) return it }
        val fonte = GuiaBanco.abrir(arquivo) ?: return null
        val novo = Guia(fonte)
        val velho = guiaAberto
        guiaAberto = novo; chaveAberto = chave
        // O guia antigo ainda pode estar na tela por um instante (a troca chega pela thread da tela): fecha só daqui a
        // 1 min. Mesmo fechado antes da hora, a consulta não quebra: devolve vazio (FonteSqlite usa runCatching).
        velho?.let { v -> Handler(Looper.getMainLooper()).postDelayed({ v.fechar() }, 60_000L) }
        novo
    }

    /**
     * O guia dos canais da lista. Sem guia nenhum: Guia vazio (o player mostra só o nome do canal).
     *
     * Desde 10/11/2026: o XMLTV vai direto para um banco SQLite em fluxo (Xmltv.lerEmFluxo + GuiaBanco), sem montar a
     * lista de programas na memória; as telas consultam o banco canal por canal. Rede e disco: chamar FORA da thread da tela.
     */
    fun guia(ctx: Context, canais: List<Canal>, forcar: Boolean = false): Guia {
        val pasta = PlayerArmazem.pasta(ctx)
        val arquivo = arquivoGuia(ctx)
        val agora = System.currentTimeMillis()
        guiaJsonAntigo(ctx).delete()   // migração: o cache antigo (JSON) é só descartado; o guia é baixado de novo
        // Restos de uma gravação que não terminou (TV desligada no meio): apaga os de mais de 1 h.
        pasta.listFiles { f -> f.name.startsWith("guia.db.") && f.name.contains(".tmp") }?.forEach { f ->
            if (ClockAge.of(f.lastModified(), agora) > 3_600_000L) f.delete()
        }
        if (!forcar && arquivo.exists() && ClockAge.of(arquivo.lastModified(), agora) < VALIDADE_GUIA) {
            // Banco vazio, cortado ou de outra versão (abrirGuia = null) não vale como "fresco": cai para baixar de novo.
            // Fresco pela data mas sem NENHUM programa passando agora (visto na Sala 16/11/2026: todo canal "Sem guia de
            // programação" até forçar o download, que trouxe 1232 canais com programa): baixa de novo, no máximo 1 vez por hora.
            abrirGuia(arquivo)?.let { g ->
                if (g.comProgramaAgora(agora).isNotEmpty() || !(baixandoGuia(ctx) || podeTentarGuia(ctx, agora))) return g
                Log.i(TAG, "guia sem nada passando agora: baixando de novo")
            }
        }
        // Um download por vez entre os processos (a HOME e o :player). Antes quem chegava no meio via a tentativa do outro
        // anotada, voltava na hora com o guia vazio e ficava com ele: a TV ao vivo aberta enquanto a HOME baixava seguia sem
        // guia. Agora espera o outro terminar e abre o que ele gravou.
        return comTravaDoGuia(ctx) {
            // Sem guia usável (a lista não casa nenhum tvg-id, o xmltv deu erro, banco ilegível), cada abertura do player
            // baixava de novo (até 150 MB, 3 tentativas). Também aqui: no máximo 1 vez por hora, ou quando a internet volta.
            val ja = System.currentTimeMillis()   // a espera pela trava pode ter sido de minutos
            if (!forcar && !podeTentarGuia(ctx, ja)) return@comTravaDoGuia abrirGuia(arquivo) ?: Guia(emptyList())
            anotarTentativa(ctx, ja)   // antes do "sem tvg-id" abaixo: senão cada zapping abria uma thread à toa
            val ids = canais.mapNotNull { it.guiaId.ifEmpty { null } }.toSet()
            if (ids.isEmpty()) Guia(emptyList()) else baixarGuia(ctx, canais, ids, pasta, arquivo, ja, guardar = !forcar)
        }
    }

    /**
     * O guia que está no disco agora, do jeito que está (nunca baixa nem espera): a TV ao vivo mostra ele enquanto o novo
     * não chega, e troca por ele quando outro processo baixou. Sem mudança no arquivo devolve o MESMO objeto. null = não há.
     */
    fun guiaGuardado(ctx: Context): Guia? = abrirGuia(arquivoGuia(ctx))

    private val travaGuia = Any()
    @Volatile private var travaMinha = false   // uma thread deste processo está dentro da trava

    /** Algum processo está baixando o guia agora? Pergunta à própria trava: se o outro morrer no meio, ela já está solta. */
    private fun baixandoGuia(ctx: Context): Boolean = travaMinha || synchronized(travaGuia) {
        val trava = File(PlayerArmazem.pasta(ctx), "guia.lock")
        if (!trava.exists()) return false
        // null = outro processo segura. Sem conseguir perguntar (disco), segue como se ninguém baixasse.
        runCatching { java.io.RandomAccessFile(trava, "rw").use { a -> a.channel.tryLock()?.release() == null } }
            .getOrElse { it is java.nio.channels.OverlappingFileLockException }
    }

    /**
     * O synchronized vale entre as threads do processo; o FileLock (guia.lock), entre a HOME e o :player (igual ao
     * podcasts.lock). O sistema solta o FileLock se o processo morrer no meio do download.
     */
    private fun <T> comTravaDoGuia(ctx: Context, bloco: () -> T): T = synchronized(travaGuia) {
        val arq = runCatching { java.io.RandomAccessFile(File(PlayerArmazem.pasta(ctx), "guia.lock"), "rw") }.getOrNull()
        try {
            val lock = runCatching { arq?.channel?.lock() }.getOrNull()
            travaMinha = true
            try { bloco() } finally { travaMinha = false; runCatching { lock?.release() } }
        } finally { runCatching { arq?.close() } }
    }

    /**
     * Escrita atômica do cache: grava num arquivo ao lado e troca o nome. Antes gravava direto por cima; se a TV
     * desligasse no meio, ficava um arquivo cortado com data de agora (e o guia cortado valia como "fresco" por 6 h).
     * Trocar o nome é tudo ou nada: ou fica o arquivo antigo inteiro, ou o novo inteiro.
     */
    /** Devolve se gravou (18/11/2026: antes engolia a falha, e quem chamava dizia "salvo" com o disco cheio). */
    fun gravarAtomico(arquivo: File, texto: String): Boolean {
        // Nome temporário único (dois processos gravando o mesmo arquivo não disputam o mesmo .tmp) e fsync antes de
        // trocar (queda de energia logo depois não deixa o arquivo vazio).
        val tmp = File(arquivo.path + ".tmp-" + java.util.UUID.randomUUID().toString().take(8))
        return runCatching {
            java.io.FileOutputStream(tmp).use { o -> o.write(texto.toByteArray(Charsets.UTF_8)); o.fd.sync() }
            trocar(tmp, arquivo)
        }.onFailure { tmp.delete() }.getOrDefault(false)
    }

    /**
     * Põe o temporário no lugar do arquivo e carimba a data de agora. No pen drive (FAT pelo FUSE do Android), trocar por
     * cima de um arquivo que já existe troca o conteúdo mas, segundos depois, a data volta a ser a do arquivo VELHO
     * (medido na Sala, 15/12/2026: a lista de canais seguia com a data de 07/12 depois de cada download). Efeitos: a
     * lista parecia sempre vencida e era baixada de novo a cada abertura da TV ao vivo, e a cópia binária (CatalogBin,
     * selada pela data) nunca valia. A data vai em segundos pares, a resolução do FAT, para não mudar depois de lida.
     */
    private fun trocar(tmp: File, arquivo: File): Boolean {
        if (!tmp.renameTo(arquivo)) { tmp.delete(); return false }
        arquivo.setLastModified(System.currentTimeMillis() / 2000 * 2000)
        return true
    }

    /** Como [gravarAtomico], mas o texto é escrito aos poucos (catálogo grande: sem montar um texto de vários MB na memória). */
    fun gravarAtomicoEscrevendo(arquivo: File, escrever: (java.io.Writer) -> Unit): Boolean {
        val tmp = File(arquivo.path + ".tmp-" + java.util.UUID.randomUUID().toString().take(8))
        return runCatching {
            java.io.FileOutputStream(tmp).use { o ->
                java.io.BufferedWriter(java.io.OutputStreamWriter(o, Charsets.UTF_8), 64 * 1024).also { w -> escrever(w); w.flush() }
                o.fd.sync()
            }
            trocar(tmp, arquivo)
        }.onFailure { tmp.delete() }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- rede

    internal fun baixarTexto(url: String, max: Long): String = abrir(url, max).use { it.readBytes().toString(Charsets.UTF_8) }

    /**
     * Abre o endereço seguindo até 4 redirecionamentos (o HttpURLConnection não segue de http para https sozinho).
     * A verificação de TLS é a padrão do Android: nunca desligada.
     */
    internal fun abrir(endereco: String, max: Long, leitura: Int = 30_000): InputStream {
        var url = endereco
        repeat(5) {
            if (!M3u.urlAceita(url)) throw IOException("endereço recusado")
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = leitura
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", AGENTE)
            c.setRequestProperty("Accept-Encoding", "gzip")
            val codigo = c.responseCode
            if (codigo in 300..399) {
                val destino = c.getHeaderField("Location")
                c.disconnect()
                url = URL(URL(url), destino ?: throw IOException("redirecionamento sem destino")).toString()
                return@repeat
            }
            if (codigo != 200) { c.disconnect(); throw IOException("HTTP $codigo") }
            if (c.contentLengthLong > max) { c.disconnect(); throw IOException(Xmltv.TETO) }
            val bruto = c.inputStream
            val corpo = if (c.contentEncoding.equals("gzip", ignoreCase = true)) java.util.zip.GZIPInputStream(bruto) else bruto
            return Teto(corpo, max)
        }
        throw IOException("redirecionamentos demais")
    }

    /** Fluxo que dá erro se passar de `max` bytes: servidor que manda sem fim não enche a memória nem o disco. */
    private class Teto(entrada: InputStream, private val max: Long) : FilterInputStream(entrada) {
        private var lidos = 0L
        override fun read(): Int = super.read().also { if (it >= 0) somar(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) somar(it.toLong()) }
        private fun somar(n: Long) { lidos += n; if (lidos > max) throw IOException(Xmltv.TETO) }
    }
}
