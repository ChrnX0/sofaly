package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.Http
import android.content.Context
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import java.io.File
import org.json.JSONObject

/**
 * A parte de rede e disco da legenda baixada (LegendaExterna, 11/11/2026). Tudo aqui bloqueia: chamar fora da thread da tela.
 *
 * 14/11/2026: a chave de API é a do APLICATIVO (BuildConfig.OPENSUBTITLES_CHAVE, secret do GitHub): o OpenSubtitles proíbe
 * app que pede a chave ao usuário. A conta (usuário e senha, opcional: sobe o limite diário) fica em [ServicosContas].
 * Quem já tinha cadastrado a chave própria (legendas_conta.json) continua usando-a enquanto o build não tiver a do app. A legenda baixada fica em files/player/legendas/, uma por vídeo: abrir de novo o
 * mesmo filme não gasta outro download do limite diário.
 */
object LegendaBaixar {
    /** Falha com frase para a tela (no idioma da TV, ou o motivo que o OpenSubtitles mandou). As outras (rede, etc.)
     *  viram a frase genérica legenda_erro: "Unable to resolve host…" não é para quem está no sofá. */
    class Falha(mensagem: String) : Exception(mensagem)

    private const val CONTA = "legendas_conta.json"
    private const val MAX_GUARDADAS = 60

    data class Conta(val chaveApi: String, val usuario: String = "", val senha: String = "")

    @Volatile private var token: String? = null

    // ---------------------------------------------------------------- conta do dono

    /** A conta em uso: chave do app + usuário/senha de ServicosContas; sem chave do app, a antiga cadastrada pelo dono. */
    fun contaEmUso(ctx: Context): Conta? {
        val chaveApp = ServicosContas.chavesApp().openSubtitles
        val antiga = conta(ctx)
        if (chaveApp.isBlank()) return antiga
        val c = ServicosContas.conta(ctx, ServicosFilmes.Servico.OPENSUBTITLES)
        return when {
            c != null && c.usuario.isNotBlank() -> Conta(chaveApp, c.usuario, c.senha)
            antiga != null -> Conta(chaveApp, antiga.usuario, antiga.senha)   // migração: a conta de antes continua valendo
            else -> Conta(chaveApp)
        }
    }

    fun esquecerToken() { token = null }

    /** A chave antiga, cadastrada pelo dono antes de 14/11/2026. */
    fun conta(ctx: Context): Conta? = runCatching {
        val o = JSONObject(File(PlayerArmazem.pasta(ctx), CONTA).readText())
        val claro = JSONObject(PlayerArmazem.decifrar(o.getString("dados"), o.getString("iv")))
        Conta(claro.getString("chave"), claro.optText("usuario"), claro.optText("senha"))
    }.getOrNull()?.takeIf { it.chaveApi.isNotBlank() }

    fun temConta(ctx: Context) = File(PlayerArmazem.pasta(ctx), CONTA).exists()

    /** Grava (chave vazia = apaga). A chave da API só tem letras e números; usuário e senha são opcionais. */
    fun definirConta(ctx: Context, c: Conta?): Result<Unit> = runCatching {
        token = null
        val arq = File(PlayerArmazem.pasta(ctx), CONTA)
        if (c == null || c.chaveApi.isBlank()) { arq.delete(); return@runCatching }
        require(c.chaveApi.trim().matches(Regex("[A-Za-z0-9]{16,64}"))) { "a chave da API tem só letras e números (16 a 64)" }
        val claro = JSONObject().put("chave", c.chaveApi.trim()).put("usuario", c.usuario.trim()).put("senha", c.senha).toString()
        val (dados, iv) = PlayerArmazem.cifrar(claro)
        val tmp = File(PlayerArmazem.pasta(ctx), "$CONTA.tmp")
        tmp.writeText(JSONObject().put("dados", dados).put("iv", iv).toString())
        check(tmp.renameTo(arq)) { "não consegui gravar" }
    }

    // ---------------------------------------------------------------- rede

    private class Resposta(val codigo: Int, val corpo: String)

    private fun pedir(url: String, conta: Conta, corpo: String? = null, comToken: Boolean = false, saltos: Int = 1): Resposta {
        val cabecalhos = buildMap {
            put("Api-Key", conta.chaveApi)
            put("Accept", "application/json")
            if (comToken) token?.let { put("Authorization", "Bearer $it") }
        }
        var proximo: String? = null
        val resposta = Http.call(Http.Request(url, method = if (corpo != null) "POST" else "GET", body = corpo?.toByteArray(),
            contentType = if (corpo != null) "application/json" else null, headers = cabecalhos,
            connectMs = 10_000, readMs = 20_000, userAgent = LegendaExterna.AGENTE, redirects = Http.Redirects.None)) { r ->
            // A API redireciona (301) quando não gosta da ordem/forma dos parâmetros, e o login pode mandar para o
            // servidor VIP: seguimos UMA vez, só para o próprio OpenSubtitles em https (antes virava "erro" na tela).
            // O salto é aqui (não Redirects.Checked): o Location relativo vai sempre para api.opensubtitles.com, e o
            // recusado volta como resposta (com o código), não como exceção.
            if (r.code in 300..399 && saltos > 0) proximo = LegendaExterna.redirecionamentoSeguro(r.header("Location"))
            if (proximo != null) null else Resposta(r.code, r.text(1_000_000, cut = true).orEmpty())
        }
        proximo?.let { return pedir(it, conta, corpo, comToken, saltos - 1) }
        return resposta!!
    }

    /** Entra com a conta (se houver usuário): com conta o limite diário de downloads é maior. Falha aqui não impede baixar. */
    private fun entrar(conta: Conta) {
        if (token != null || conta.usuario.isBlank() || conta.senha.isEmpty()) return
        runCatching {
            val r = pedir("${LegendaExterna.BASE}/login", conta, LegendaExterna.corpoLogin(conta.usuario, conta.senha))
            if (r.codigo in 200..299) token = LegendaExterna.lerToken(r.corpo)
        }
    }

    /**
     * A frase para a pessoa, no idioma da TV (revisor 26/11: 429, 401 e 503 mostravam o texto cru do OpenSubtitles, em
     * inglês). O texto da API só vai para o log.
     */
    private fun mensagem(ctx: Context, codigo: Int, corpo: String?): String {
        LegendaExterna.lerErro(corpo)?.let { android.util.Log.i("TvLauncher.Legenda", "OpenSubtitles $codigo: ${it.take(200)}") }
        return ctx.getString(when (textoDoCodigo(codigo)) {
            1 -> R.string.legenda_muitas
            2 -> R.string.legenda_conta_recusada
            3 -> R.string.legenda_fora
            else -> R.string.legenda_erro
        })
    }

    /** Pura (LegendaBaixarTest): 1 = muitas buscas, 2 = conta recusada, 3 = serviço fora, 0 = outro erro. */
    fun textoDoCodigo(codigo: Int): Int = when (codigo) { 429 -> 1; 401, 403 -> 2; in 500..599 -> 3; else -> 0 }

    /** [idioma]: o da TV (ideia 25); a ideia 90 pede a inglesa para traduzir. */
    fun buscar(ctx: Context, b: LegendaExterna.Busca, idioma: String = Idioma.idiomaDaTv(java.util.Locale.getDefault().language)): Result<List<LegendaExterna.Candidata>> = runCatching {
        val conta = contaEmUso(ctx) ?: throw Falha(ctx.getString(R.string.legenda_sem_conta))
        // 18/11/2026: id TMDB primeiro, depois nome + ano, depois só o nome (LegendaExterna.buscas). Para na primeira
        // que acha; erro numa delas não esconde o resultado das outras, só aparece se nenhuma der certo.
        var erro: Falha? = null
        for (url in LegendaExterna.buscas(b, idioma)) {
            val r = runCatching { pedir(url, conta) }.getOrElse { erro = erro ?: Falha(ctx.getString(R.string.legenda_erro)); continue }
            if (r.codigo !in 200..299) { erro = erro ?: Falha(mensagem(ctx, r.codigo, r.corpo)); continue }
            val lista = LegendaExterna.lerBusca(r.corpo, idioma)
            if (lista.isNotEmpty()) return@runCatching lista
        }
        erro?.let { throw it }
        emptyList()
    }

    /** Baixa a escolhida e guarda como a legenda deste vídeo. Devolve o arquivo .srt. */
    /** [antesDeGravar] roda sob a [TRAVA], logo antes de gravar a legenda que chegou (o player para a tradução ali). */
    fun baixar(ctx: Context, chaveVideo: String, c: LegendaExterna.Candidata, antesDeGravar: () -> Unit = {}): Result<File> = runCatching {
        val conta = contaEmUso(ctx) ?: throw Falha(ctx.getString(R.string.legenda_sem_conta))
        val guardado = token != null
        entrar(conta)
        val pedido = "${LegendaExterna.BASE}/download"
        var r = pedir(pedido, conta, LegendaExterna.corpoDownload(c.arquivo), comToken = true)
        if (r.codigo == 401) {
            // O token vence e o processo do player pode viver mais que ele: com um de antes, o 401 é do token, não
            // da conta. Entra de novo e pede outra vez; antes dizia "conta recusada" (24/12/2026).
            token = null
            if (guardado) { entrar(conta); r = pedir(pedido, conta, LegendaExterna.corpoDownload(c.arquivo), comToken = true) }
            if (r.codigo == 401) token = null
        }
        // Limite do dia (406 na doc; a mensagem fala em "allowed ... subtitles"): frase clara no idioma da TV.
        if (LegendaExterna.acabouLimite(r.codigo, r.corpo)) throw Falha(ctx.getString(R.string.sv_limite_dia))
        if (r.codigo !in 200..299) throw Falha(mensagem(ctx, r.codigo, r.corpo))
        val link = LegendaExterna.lerDownload(r.corpo) ?: error("resposta sem link")
        val bytes = Http.call(Http.Request(link, connectMs = 10_000, readMs = 20_000, userAgent = LegendaExterna.AGENTE)) { r ->
            if (r.code !in 200..299) error("erro ${r.code}")
            r.bytes(LegendaExterna.MAX_SRT + 1, cut = true)!!
        }
        val texto = LegendaExterna.decodificar(bytes)
        if (!LegendaExterna.pareceSrt(texto)) throw Falha(ctx.getString(R.string.legenda_invalida))
        synchronized(TRAVA) { antesDeGravar(); gravar(ctx, chaveVideo, texto, original = true) }
    }

    // ---------------------------------------------------------------- disco

    private fun pasta(ctx: Context) = File(PlayerArmazem.pasta(ctx), "legendas").apply { mkdirs() }
    private fun nome(chaveVideo: String) = chaveVideo.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)

    /** A original (como veio) e a que toca (com o atraso aplicado). O atraso é sempre calculado a partir da original. */
    private fun arquivo(ctx: Context, chaveVideo: String, original: Boolean) =
        File(pasta(ctx), nome(chaveVideo) + if (original) ".orig.srt" else ".srt")

    fun guardada(ctx: Context, chaveVideo: String): File? = arquivo(ctx, chaveVideo, false).takeIf { it.exists() && it.length() > 0 }

    /**
     * Uma gravação de legenda por vez (29/11/2026). A tradução na TV e a legenda escolhida pela pessoa gravam no MESMO
     * arquivo; a tradução confere "parar" e grava dentro desta trava ([LegendaTraduzida.gravarSeSegue]), então nunca
     * passa por cima de uma legenda baixada depois que a pessoa escolheu.
     */
    val TRAVA = Any()

    private fun gravar(ctx: Context, chaveVideo: String, texto: String, original: Boolean): File = synchronized(TRAVA) {
        val destino = gravarPar(arquivo(ctx, chaveVideo, true), arquivo(ctx, chaveVideo, false), texto, original)
        limpar(ctx)
        destino
    }

    /**
     * Pura (LegendaGravarTest). Cada arquivo vai por [PlayerCarga.gravarAtomico] (tmp + fsync + rename): antes o `renameTo`
     * ignorado deixava a legenda ANTIGA no lugar e devolvia o arquivo como se fosse a nova, e a original era escrita no
     * lugar (disco cheio = original cortada, e o ajuste de atraso passava a sair dela). Falhou = lança, e quem chama
     * (todos dentro de runCatching) não mostra "legenda pronta" para uma que não foi gravada.
     */
    fun gravarPar(orig: File, destino: File, texto: String, original: Boolean): File {
        if (original) check(PlayerCarga.gravarAtomico(orig, texto)) { "não consegui gravar a legenda original" }
        check(PlayerCarga.gravarAtomico(destino, texto)) { "não consegui gravar a legenda" }
        return destino
    }

    /** Proposta 3: a legenda que veio de um add-on vira a deste vídeo (e a "original" do ajuste de atraso). */
    fun gravarDeAddon(ctx: Context, chaveVideo: String, texto: String): File = gravar(ctx, chaveVideo, texto, original = true)

    /** Ideia 90: a tradução feita na TV vira a legenda deste vídeo (e a "original" do ajuste de atraso). */
    fun gravarTraduzida(ctx: Context, chaveVideo: String, texto: String): File = gravar(ctx, chaveVideo, texto, original = true)

    /** Refaz a legenda que toca com [ms] de atraso (positivo = a fala aparece depois) em relação à original. */
    fun ajustar(ctx: Context, chaveVideo: String, ms: Long): File? = runCatching {
        val orig = arquivo(ctx, chaveVideo, true).takeIf { it.exists() } ?: return null
        gravar(ctx, chaveVideo, LegendaExterna.deslocar(orig.readText(), ms), original = false)
    }.getOrNull()

    fun apagar(ctx: Context, chaveVideo: String) {
        // Rastro (29/11/2026): quem apagou a legenda guardada (a Revisão viu ela sumir depois de mexer nas Configurações).
        if (arquivo(ctx, chaveVideo, false).exists()) android.util.Log.i("TvLauncher.Legenda", "apagou a legenda guardada; chamada por " +
            Throwable().stackTrace.drop(1).take(3).joinToString(" < ") { it.methodName })
        arquivo(ctx, chaveVideo, true).delete(); arquivo(ctx, chaveVideo, false).delete()
    }

    /** Guarda só as mais recentes (cada uma ~100 KB; duas cópias por vídeo). */
    private fun limpar(ctx: Context) {
        val todos = pasta(ctx).listFiles()?.filter { it.name.endsWith(".srt") }?.sortedByDescending { it.lastModified() } ?: return
        todos.drop(MAX_GUARDADAS * 2).forEach { it.delete() }
    }

    // ---------------------------------------------------------------- ideia 89: legenda automática

    /** Um pedaço do vídeo com Range: (bytes, tamanho total). Nulo se o servidor não aceita Range (respondeu 200 ou erro). */
    private fun pedaco(url: String, de: Long, ate: Long): Pair<ByteArray, Long?>? {
        return try {
            Http.call(Http.Request(url, headers = mapOf("Range" to "bytes=$de-$ate"), connectMs = 8_000, readMs = 12_000,
                userAgent = LegendaExterna.AGENTE)) { r ->
                if (r.code != 206) null
                else r.bytes(LegendaExterna.BLOCO_HASH, cut = true)!! to LegendaExterna.tamanhoDoRange(r.header("Content-Range"))
            }
        } catch (_: Exception) { null }
    }

    /**
     * O moviehash do vídeo, lendo só 64 KB do começo e 64 KB do fim (Range). Nulo se o servidor não aceita Range: aí a
     * busca vai só pelo nome. O endereço (que tem a conta do IPTV) nunca vai para o registro.
     */
    fun hashDoVideo(url: String): String? {
        if (!url.startsWith("http")) return null
        val (inicio, tamanho) = pedaco(url, 0, LegendaExterna.BLOCO_HASH - 1L) ?: return null
        val t = tamanho ?: return null
        if (t < LegendaExterna.BLOCO_HASH) return null
        val (fim, _) = pedaco(url, t - LegendaExterna.BLOCO_HASH, t - 1) ?: return null
        return LegendaExterna.hash(t, inicio, fim)
    }

    /**
     * Já tentou a automática para este vídeo nos últimos 7 dias? (Falhar de novo a cada abertura gastaria o limite.)
     * Chave "legauto2:" desde 18/11/2026: até ali TODA busca com nome de 2+ palavras falhava (o "%20"), e a marca antiga
     * travaria por 7 dias justamente os filmes que já tinham sido tentados.
     */
    fun tentouAuto(ctx: Context, chaveVideo: String): Boolean =
        ClockAge.of(ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).getLong("legauto2:$chaveVideo", 0)) < 7L * 24 * 3_600_000

    /**
     * Ideia 89: busca (pelo hash do arquivo, se der, e pelo nome) e baixa a melhor legenda no idioma da TV. Gasta um
     * download do limite diário. Bloqueia (rede).
     */
    fun automatica(ctx: Context, chaveVideo: String, url: String?, b: LegendaExterna.Busca): Result<Pair<File, Boolean>> = runCatching {
        val hash = url?.let { runCatching { hashDoVideo(it) }.getOrNull() }
        val lista = buscar(ctx, b.copy(hash = hash)).getOrThrow()
        // A marca dos 7 dias só quando a tentativa decidiu algo: nenhuma legenda boa, ou baixou. Sem internet, sem conta
        // ou com o limite do dia (renova em 24 h) não marca: antes o filme ficava uma semana sem legenda (revisor 26/11).
        fun marcar() = ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE).edit().putLong("legauto2:$chaveVideo", System.currentTimeMillis()).apply()
        val c = LegendaExterna.escolherAuto(lista) ?: run { marcar(); throw Falha(ctx.getString(R.string.legenda_nenhuma)) }
        val f = baixar(ctx, chaveVideo, c).getOrThrow()
        marcar()
        f to c.bateHash
    }
}
