package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import br.paulo.tvlauncher.parts.Parts
import br.paulo.tvlauncher.parts.PartsInstall
import br.paulo.tvlauncher.parts.PartsPlan
import br.paulo.tvlauncher.player.CanalAtualizacao
import br.paulo.tvlauncher.privilege.Confirmacoes
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Atualização automática pelo GitHub Releases (05/11/2026).
 *
 * O GitHub publica um Release quando o dono manda publicar (workflow_dispatch na main, .github/workflows/release.yml), com o APK e o SHA-256 dele.
 * O launcher, a cada [INTERVALO_MS], pergunta qual é o último Release e, se o versionCode for maior que o instalado:
 *  1. baixa o APK e o .sha256 e confere um contra o outro (download corrompido = não instala);
 *  2. confere que o APK é do MESMO pacote e assinado com a MESMA chave do launcher instalado. Isso é o que protege a
 *     TV: o Android já recusaria chave diferente, mas assim nem tentamos. (Desde o reset de 10/11/2026 a Sala também
 *     usa a chave pública e se atualiza por aqui, como as outras TVs.)
 *  3. instala sozinho pelo PackageInstaller. Como o launcher é Device Owner, o Android instala sem perguntar.
 *     Só instala com a tela APAGADA, para não reiniciar o launcher na frente de quem está usando a TV.
 *
 * Atualização vigiada (10/11/2026, VigiaRegras.kt/VigiaAtualizacao.kt): se a versão nova cai 2 vezes em 10 min, ela é
 * marcada ruim, a automática pausa (até sair um Release maior) e a TV avisa. Voltar à versão anterior não dá: o
 * Android não deixa app comum (nem Device Owner) instalar versão menor por cima (ver VigiaRegras).
 *
 * Não usa token nem servidor próprio: só a API pública do GitHub (60 pedidos/hora por IP; usamos 1 a cada 6 h).
 * Quem fizer um fork troca [Config.ATUALIZACAO_REPO].
 */
@android.annotation.TargetApi(28)   // longVersionCode e signingInfo são do Android 9; as entradas conferem o SDK_INT
object Atualizador {
    private const val TAG = "TvLauncher.Atualiza"
    private const val PREFS = "atualizador"
    private const val ULTIMA = "ultima_verificacao"
    private const val ESTADO = "estado"
    private const val ESTADO_VERSAO = "estado_versao"   // versão instalada quando o ESTADO foi escrito
    private const val PENDENTE = "pendente"             // Release conferido (sha, pacote, chave) e ainda não instalado
    private const val RECUSADA = "recusada"             // Release recusado (chave, pacote, versão, ilegível): não baixa de novo
    private const val RECUSADA_TEXTO = "recusada_texto" // o motivo, para mostrar sem baixar de novo
    private const val INSTALANDO = "instalando"         // código entregue ao PackageInstaller (o Resultado não sabe qual é)
    private const val POR_PARTES = "por_partes"         // o INSTALANDO foi por partes (base + partes), não o APK cheio
    private const val PARTES_FALHOU = "partes_falhou"   // código cuja instalação por partes falhou: este vai pelo APK cheio
    private const val FALHOU_CODIGO = "falhou_codigo"   // instalação que falhou: qual código e quantas vezes
    private const val FALHOU_N = "falhou_n"
    // Falta de espaço NÃO conta em FALHOU_N (Revisão na Sala, 02/12/2026: três falhas de disco travaram a v483630 para
    // sempre, mesmo depois de liberar 285 MB). Guarda o código e o espaço alocável na hora: a versão só tenta de novo
    // quando o espaço cresceu pelo menos um APK desde então (sem laço de download com o disco igual).
    private const val SEM_ESPACO_CODIGO = "sem_espaco_codigo"
    private const val SEM_ESPACO_LIVRE = "sem_espaco_livre"
    private const val MAX_FALHAS = 3
    private const val NOVA_TENTATIVA_MS = 30 * 60_000L  // erro de rede: tenta de novo em 30 min, não em 6 h
    private const val INTERVALO_MS = 6 * 60 * 60_000L
    // Um APK por arquitetura (12/11/2026, ver splits em app/build.gradle.kts). Nome novo (13/11/2026, pedido do dono):
    // one-tv-launcher*.apk. Os nomes antigos (tv-launcher*.apk) ficam aceitos: o Release de transição sai com eles para a
    // Sala se atualizar sozinha, e esta versão já procura o nome novo primeiro.
    private const val NOME_APK_32 = "one-tv-launcher.apk"
    private const val NOME_APK_64 = "one-tv-launcher-arm64.apk"
    private const val NOME_ANTIGO_32 = "tv-launcher.apk"
    private const val NOME_ANTIGO_64 = "tv-launcher-arm64.apk"
    private const val ACAO_RESULTADO = "br.paulo.tvlauncher.ATUALIZACAO_RESULTADO"

    /** Uma verificação por vez. AtomicBoolean: o botão das Configurações e o relógio de 10 min podiam passar juntos
     *  pelo antigo `if (ocupado)` + `ocupado = true` e baixar o mesmo APK no mesmo arquivo ao mesmo tempo. */
    private val ocupado = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * A troca de pacote (PackageMigration, no :app: o app antigo passa os dados e o Device Owner para tv.sofaly.launcher),
     * ligada pelo CoreHooks. Sem ligar não há troca: o Atualizador segue como no app novo.
     */
    interface Migration {
        fun allowed(ctx: Context, alone: Boolean): Boolean
        fun start(ctx: Context): String
        fun installNewApk(ctx: Context, apk: File, sender: IntentSender)
    }
    @Volatile var migration: Migration? = null
    private const val SEM_MIGRACAO = "package migration not available"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Texto curto para a tela de Configurações: o que aconteceu na última verificação. */
    fun estado(ctx: Context): String {
        val p = prefs(ctx)
        val t = p.getString(ESTADO, null) ?: return txt(R.string.atu_nunca)
        // 06/11/2026: o texto velho ("Release X assinado com outra chave") ficava na tela depois de o PC instalar uma
        // versão mais nova, e parecia que havia atualização. Se a versão instalada mudou, o texto não vale mais.
        val v = versaoAtual(ctx)
        // Pausa é o que mais importa mostrar. Só com a pausa valendo: depois que um Release maior a tirou, o modo seguro
        // continua até instalar, mas aí o que vale mostrar é "Release X disponível".
        if (VigiaAtualizacao.ler(ctx).pausada) VigiaAtualizacao.textoPausa(ctx)?.let { return it }
        return if (v != 0L && p.getLong(ESTADO_VERSAO, v) != v) txt(R.string.atu_trocou) else t
    }

    /** versionCode do Release já conferido e pronto para instalar, ou null. Só vale se for maior que o instalado. */
    fun pendente(ctx: Context): Long? {
        val c = prefs(ctx).getLong(PENDENTE, 0L)
        return if (c > versaoAtual(ctx) && VigiaAtualizacao.podeInstalar(ctx, c)) c else null
    }

    private const val CANAL_TESTE = "canal_teste"

    /** Canal de teste (62c): esta TV instala também os pré-lançamentos. Só pelo adb (EXTRAS "canal"). */
    fun canalTeste(ctx: Context): Boolean = prefs(ctx).getBoolean(CANAL_TESTE, false)

    fun definirCanalTeste(ctx: Context, ligado: Boolean) {
        // Troca de canal muda o que "o último Release" quer dizer: a próxima volta confere de novo, sem esperar 6 h.
        prefs(ctx).edit().putBoolean(CANAL_TESTE, ligado).remove(ULTIMA).remove(PENDENTE).apply()
    }

    private fun versaoAtual(ctx: Context): Long = try {
        if (android.os.Build.VERSION.SDK_INT >= 28) instalado(ctx.applicationContext).longVersionCode else 0L
    } catch (e: Exception) { 0L }

    private fun anotar(ctx: Context, t: String) {
        Log.i(TAG, t)
        br.paulo.tvlauncher.observer.SofyBusTv.emit(ctx, br.paulo.tvlauncher.observer.SofyBus.Source.UPDATE, "check", detail = t)
        val hora = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        prefs(ctx).edit().putString(ESTADO, "$hora · $t").putLong(ESTADO_VERSAO, versaoAtual(ctx)).apply()
    }

    /** Chamado pelo relógio de 10 min do GuardiaoShizuku. Só faz algo a cada 6 h e com a tela apagada. */
    fun talvezVerificar(ctx: Context) {
        val app = ctx.applicationContext
        // Aviso de "versão ruim" que não pôde aparecer na abertura (acessibilidade ainda desligada): tenta de novo aqui.
        VigiaAtualizacao.avisarSePendente(app)
        // Build da Play: quem atualiza é a própria loja (a política proíbe app que se atualiza por fora). Ver AtualizacaoPlay.kt.
        if (BuildConfig.PLAY || !Config.ATUALIZACAO_AUTOMATICA || android.os.Build.VERSION.SDK_INT < 28) return
        if (ClockAge.of(prefs(app).getLong(ULTIMA, 0)) < INTERVALO_MS) return
        if (telaAcesa(app)) return   // espera a tela apagar: instalar reinicia o launcher
        // Uma noite só (Sofy, ideia 2): na janela de manutenção + backup, a atualização espera (reiniciaria o launcher no meio).
        val agoraCal = java.util.Calendar.getInstance()
        val minuto = agoraCal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + agoraCal.get(java.util.Calendar.MINUTE)
        if (runCatching { br.paulo.tvlauncher.observer.SofyNight.updateWaits(minuto, br.paulo.tvlauncher.observer.ObserverStore.quietStart(app)) }.getOrDefault(false)) return
        // Juiz de conflitos (Sofy, ideia 4): despertador perto ou tocando, jogo na nuvem, som tocando = espera a próxima conferida.
        if (!br.paulo.tvlauncher.observer.SofyJudgeTv.mayRun(app, br.paulo.tvlauncher.observer.SofyJudge.Task.UPDATE).go) return
        // Confirmações: "Bloqueado" = só confere e avisa (fica pendente para o "Instalar agora" das Configurações).
        val sozinho = ConfirmacoesTv.modo(app, Confirmacoes.Acao.ATUALIZACAO) != Confirmacoes.Modo.BLOQUEAR
        verificar(app, instalar = sozinho, soComTelaApagada = true)
    }

    /**
     * Verifica agora (botão das Configurações, com [instalar] = false só mostra o que acharia). Roda numa thread própria;
     * [fim] é chamado nela com o texto do resultado. [soComTelaApagada] (o automático): confere a tela de novo logo antes
     * de instalar, porque alguém pode ter ligado a TV durante o download.
     */
    fun verificar(ctx: Context, instalar: Boolean, soComTelaApagada: Boolean = false, fim: ((String) -> Unit)? = null) {
        if (BuildConfig.PLAY) { fim?.invoke(txt(R.string.atu_pela_play)); return }
        val app = ctx.applicationContext
        if (android.os.Build.VERSION.SDK_INT < 28) { fim?.invoke(txt(R.string.atu_android9)); return }
        if (!ocupado.compareAndSet(false, true)) { fim?.invoke(txt(R.string.atu_ocupado)); return }
        Fundo.rodar {
            var erro = false
            val r = try { verificarAgora(app, instalar, soComTelaApagada) }
                catch (e: Throwable) { erro = true; txt(R.string.atu_erro, ErroClaro.texto(app, e), "").trim() }
                finally { ocupado.set(false) }   // finally: um Error (falta de memória) deixava "ocupado" até reiniciar
            // Erro (Wi-Fi caiu, 5xx, limite da API): a próxima tentativa é em 30 min, não em 6 h. Na TV que só fica
            // apagada de madrugada, 6 h perdiam o dia.
            val agora = System.currentTimeMillis()
            prefs(app).edit().putLong(ULTIMA, if (erro) agora - INTERVALO_MS + NOVA_TENTATIVA_MS else agora).apply()
            anotar(app, r)
            fim?.invoke(r)
        }
    }

    private fun verificarAgora(app: Context, instalar: Boolean, soComTelaApagada: Boolean): String {
        limparSobras(app)
        // Canal de teste (62c): lê a lista e aceita pré-lançamento; o normal pede só o /latest (CanalAtualizacao).
        val json = CanalAtualizacao.escolher(GitHubFiles.text(CanalAtualizacao.url(Config.ATUALIZACAO_REPO, canalTeste(app))))
            ?: return txt(R.string.atu_sem_tag)
        // A tag é "v<versionCode>" (o workflow cria assim).
        val codigo = CanalAtualizacao.codigo(json.optString("tag_name")) ?: return txt(R.string.atu_sem_tag)
        val meu = instalado(app).longVersionCode
        // Troca de pacote (19/11/2026, PackageMigration.kt): no app ANTIGO, um Release com o APK do app novo
        // (sofaly-launcher*.apk) não é atualização, é a mudança para tv.sofaly.launcher. Vem ANTES do "em dia" (na Sala, 20/11/2026, vinha depois e a troca nunca começava pelo MCP): a ponte
        // tem o mesmo versionCode do app novo do mesmo Release.
        if (migration?.allowed(app, soComTelaApagada) == true) {
            val nomesRelease = HashSet<String>()
            val lista = json.optJSONArray("assets")
            for (i in 0 until (lista?.length() ?: 0)) nomesRelease += lista!!.getJSONObject(i).optString("name")
            PackageMigrationRules.pickAsset(nomesRelease, android.os.Process.is64Bit())?.let { nome ->
                return migrar(app, json, codigo, nome, instalar, soComTelaApagada)
            }
        }
        if (codigo <= meu) { prefs(app).edit().remove(PENDENTE).apply(); return txt(R.string.atu_em_dia, meu, codigo) }
        // Este mesmo Release já foi recusado pela chave: o APK não muda, então não baixa 12 MB de novo a cada 6 h.
        if (prefs(app).getLong(RECUSADA, 0L) == codigo) return prefs(app).getString(RECUSADA_TEXTO, null) ?: txt(R.string.atu_chave, codigo)
        // Instalação que já falhou [MAX_FALHAS] vezes com este código (disco cheio, dex): não baixa 12 MB a cada 6 h para
        // falhar de novo. Um Release maior tenta do zero.
        val falhas = if (prefs(app).getLong(FALHOU_CODIGO, 0L) == codigo) prefs(app).getInt(FALHOU_N, 0) else 0
        if (falhas >= MAX_FALHAS) return txt(R.string.atu_falhou, falhas, "v$codigo")
        // Atualização vigiada: um Release maior que a versão que caiu tira a pausa; uma versão que já caiu nesta TV
        // nunca é instalada de novo (nem baixa: não adianta).
        VigiaAtualizacao.aoVerRelease(app, codigo)
        if (!VigiaAtualizacao.podeInstalar(app, codigo)) { prefs(app).edit().remove(PENDENTE).apply(); return txt(R.string.atu_ruim, codigo) }
        // Versão segurada pelo servidor (item 22): caiu em outras TVs. Sem resposta do servidor, segue como antes.
        if (VersoesSeguradas.segurada(codigo)) { prefs(app).edit().remove(PENDENTE).apply(); return txt(R.string.atu_segurada, codigo) }

        // Baixa o APK da MESMA arquitetura em que este launcher está rodando: o processo de um app de 32 bits é de 32 bits
        // mesmo num aparelho de 64 (o Android escolhe pela lib nativa do APK instalado). Assim a Sala (32) segue no de 32,
        // uma TV que instalou o de 64 segue no de 64, e ninguém troca de arquitetura numa atualização automática.
        // O app novo (tv.sofaly.launcher) só procura os APKs dele; o antigo, os nomes antigos.
        val nomes = when {
            app.packageName != AppIdentity.LEGACY_PACKAGE ->
                listOf(if (android.os.Process.is64Bit()) PackageMigrationRules.ASSET_64 else PackageMigrationRules.ASSET_32)
            android.os.Process.is64Bit() -> listOf(NOME_APK_64, NOME_ANTIGO_64)
            else -> listOf(NOME_APK_32, NOME_ANTIGO_32)
        }
        // Mapa nome do arquivo -> link de download, para escolher o primeiro nome que tiver o APK e o .sha256 juntos.
        val links = links(json)
        // Partes sob demanda (refatoração G, 27/11/2026): base + só as partes em uso, em vez do APK cheio, em todas as TVs
        // desde 10/12/2026. Release sem parts.json, índice estranho ou plano incompleto: segue o APK cheio, como sempre.
        if (app.packageName != AppIdentity.LEGACY_PACKAGE && PartsInstall.enabled()) {
            atualizarPorPartes(app, links, codigo, meu, instalar, soComTelaApagada)?.let { return it }
        }
        val nomeApk = nomes.firstOrNull { links[it] != null && links["$it.sha256"] != null }
            ?: return txt(R.string.atu_sem_apk, codigo)
        val urlApk = links.getValue(nomeApk)
        val urlSha = links.getValue("$nomeApk.sha256")

        // Espaço ANTES de baixar (caça 02/12/2026): sem isto a Sala baixava 45 MB para a instalação falhar por falta de
        // espaço. O download vai para o pen drive quando há um (economiza uma cópia no interno).
        val pasta = pastaDownload(app)
        val tamanhoApk = tamanhos(json)[nomeApk] ?: 0L
        semEspaco(app, codigo, tamanhoApk, pasta)?.let { return it }
        val esperado = GitHubFiles.text(urlSha).trim().split(Regex("\\s+")).first().lowercase()
        val arquivo = File(pasta, "atualizacao.apk")
        try {
            // Dentro do try (auditoria 10/11/2026): se a rede cair no meio, o finally apaga o APK pela metade.
            GitHubFiles.download(urlApk, arquivo)
            if (sha256(arquivo) != esperado) return txt(R.string.atu_sha, codigo)

            // Confere o APK baixado (ConferenciaApk, com teste JVM): mesmo pacote, versão igual à da tag e MAIOR que a
            // instalada (lida de novo: o PC pode ter instalado outra durante o download), mesma chave, não marcada ruim.
            conferir(app, arquivo, codigo)?.let { return it }
            return instalarSeDer(app, listOf(arquivo), codigo, meu, instalar, soComTelaApagada)
        } catch (e: java.io.IOException) {
            // Disco cheio no download ou na cópia para a sessão: conta como falha deste código (para de tentar depois de
            // [MAX_FALHAS]) e volta em 6 h, não em 30 min como erro de rede. Antes repetia o download a cada 30 min.
            if (UpdateSpace.isNoSpace(e)) return falhouSemEspaco(app, codigo, tamanhoApk, pasta)
            throw e
        } finally {
            // Sempre: a sessão já copiou os bytes antes do commit. Antes ficava no cache depois do sucesso (o processo
            // morre antes do Resultado), e o Resultado podia apagar o download de uma verificação seguinte no meio.
            arquivo.delete()
        }
    }

    /**
     * Confere o APK baixado (ConferenciaApk, com teste JVM): mesmo pacote, versão igual à da tag e MAIOR que a instalada
     * (lida de novo: o PC pode ter instalado outra durante o download), mesma chave, não marcada ruim. Null = pode instalar;
     * senão, o texto do motivo. Na atualização por partes, [arquivo] é a base (part-base.apk): o Android lê o pacote, a
     * versão e a chave dela como de um APK cheio, e recusa na instalação qualquer parte com outra chave ou versão.
     */
    private fun conferir(app: Context, arquivo: File, codigo: Long): String? {
        val novo = app.packageManager.getPackageArchiveInfo(arquivo.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val atual = instalado(app)
        val conferido = ConferenciaApk.conferir(
            legivel = novo != null, pacoteApk = novo?.packageName, pacoteMeu = app.packageName,
            codigoApk = novo?.longVersionCode ?: 0L, codigoTag = codigo, codigoInstalado = atual.longVersionCode,
            mesmaChave = novo != null && mesmaChave(atual, novo), podeInstalar = VigiaAtualizacao.podeInstalar(app, codigo),
        )
        return when (conferido) {
            ConferenciaApk.Resultado.OK -> null
            // O SHA conferiu: o arquivo é o publicado. Estes não mudam baixando de novo, então ficam recusados.
            ConferenciaApk.Resultado.ILEGIVEL -> recusar(app, codigo, txt(R.string.atu_ilegivel, codigo))
            ConferenciaApk.Resultado.PACOTE -> recusar(app, codigo, txt(R.string.atu_pacote, codigo, novo?.packageName.toString()))
            ConferenciaApk.Resultado.VERSAO_TAG -> recusar(app, codigo, txt(R.string.atu_versao, codigo, novo?.longVersionCode ?: 0L))
            ConferenciaApk.Resultado.NAO_E_MAIOR -> { prefs(app).edit().remove(PENDENTE).apply(); txt(R.string.atu_em_dia, atual.longVersionCode, codigo) }
            ConferenciaApk.Resultado.RUIM -> { prefs(app).edit().remove(PENDENTE).apply(); txt(R.string.atu_ruim, codigo) }
            ConferenciaApk.Resultado.CHAVE -> recusar(app, codigo, txt(R.string.atu_chave, codigo))
        }
    }

    /** Conferido: instala agora, ou deixa pendente (verificação sem instalar, ou tela acesa na automática). */
    private fun instalarSeDer(app: Context, arquivos: List<File>, codigo: Long, meu: Long, instalar: Boolean, soComTelaApagada: Boolean,
                              porPartes: Boolean = false, apagarAntesDoCommit: () -> Unit = { arquivos.forEach { it.delete() } }): String {
        if (!instalar) { prefs(app).edit().putLong(PENDENTE, codigo).apply(); return txt(R.string.atu_disponivel, codigo, meu) }
        // A tela foi conferida só ANTES do download; se alguém ligou a TV nesse meio-tempo, não reinicia o launcher na
        // frente da pessoa: fica pendente (Configurações > Instalar agora, ou a próxima volta com a tela apagada).
        if (soComTelaApagada && telaAcesa(app)) { prefs(app).edit().putLong(PENDENTE, codigo).apply(); return txt(R.string.atu_disponivel, codigo, meu) }
        prefs(app).edit().putLong(INSTALANDO, codigo).putBoolean(POR_PARTES, porPartes).apply()
        instalarApks(app, arquivos, apagarAntesDoCommit)
        return txt(R.string.atu_instalando, codigo, meu)
    }

    /**
     * Atualização por partes: baixa o parts.json do Release, escolhe a base e as partes que esta TV usa (as já instaladas
     * e as em uso, PartsPlan.keep), baixa cada uma conferindo tamanho e SHA-256 do índice, confere a base como o APK cheio
     * e instala tudo numa sessão só (MODE_FULL_INSTALL: troca o APK cheio ou as partes de antes de uma vez).
     * Null = este Release não serve para partes (sem índice, índice estranho, de outra versão ou faltando arquivo): o
     * chamador segue com o APK cheio.
     */
    private fun atualizarPorPartes(app: Context, links: Map<String, String>, codigo: Long, meu: Long, instalar: Boolean,
                                   soComTelaApagada: Boolean): String? {
        // A instalação por partes deste código já falhou uma vez: tenta o APK cheio (que sempre funcionou) em vez de
        // repetir a mesma falha até o limite.
        if (prefs(app).getLong(PARTES_FALHOU, 0L) == codigo) return null
        val urlIndice = links[PartsPlan.INDEX] ?: return null
        val indice = PartsPlan.parse(GitHubFiles.text(urlIndice))?.takeIf { it.versionCode == codigo } ?: return null
        val instaladas = Parts.splits(app)
        // Uma parte que esta versão não conhece (de uma versão mais nova) seria apagada pelo Android: vai o APK cheio.
        if (PartsPlan.hasUnknown(instaladas)) return null
        val partes = PartsPlan.keep(instaladas, PartsInstall.inUse(app))
        val plano = PartsPlan.files(indice, PartsPlan.abi(android.os.Process.is64Bit()), partes) ?: return null
        if (plano.any { links[it.name] == null }) return null
        val raiz = pastaDownload(app)
        val total = plano.sumOf { it.size }
        semEspaco(app, codigo, total, raiz)?.let { return it }
        val pasta = File(raiz, "partes").apply { deleteRecursively(); mkdirs() }
        try {
            val arquivos = plano.map { f ->
                File(pasta, f.name).also { destino ->
                    GitHubFiles.download(links.getValue(f.name), destino)
                    if (destino.length() != f.size || sha256(destino) != f.sha256) return txt(R.string.atu_sha, codigo)
                }
            }
            conferir(app, arquivos.first(), codigo)?.let { return it }
            Log.i(TAG, "v$codigo por partes: ${plano.joinToString { it.name }}")
            return instalarSeDer(app, arquivos, codigo, meu, instalar, soComTelaApagada, porPartes = true,
                apagarAntesDoCommit = { pasta.deleteRecursively() })
        } catch (e: java.io.IOException) {
            if (UpdateSpace.isNoSpace(e)) return falhouSemEspaco(app, codigo, total, raiz)
            throw e
        } finally {
            pasta.deleteRecursively()   // a sessão já copiou os bytes antes do commit
        }
    }

    /** Release do GitHub -> mapa nome do arquivo -> link de download (o updater e as partes sob demanda leem igual). */
    fun links(release: JSONObject): Map<String, String> {
        val assets = release.optJSONArray("assets") ?: return emptyMap()
        return (0 until assets.length()).associate { i -> assets.getJSONObject(i).let { it.optString("name") to it.optString("browser_download_url") } }
    }

    /** Release do GitHub -> mapa nome do arquivo -> tamanho em bytes (0 quando o GitHub não diz). */
    fun tamanhos(release: JSONObject): Map<String, Long> {
        val assets = release.optJSONArray("assets") ?: return emptyMap()
        return (0 until assets.length()).associate { i -> assets.getJSONObject(i).let { it.optString("name") to it.optLong("size", 0L) } }
    }

    /** Onde o download vai: a pasta de cache do app no pen drive quando há um (ExternalStore), senão o cache interno. */
    private fun pastaDownload(app: Context): File = ExternalStore.cache(app, "update", File(app.cacheDir, "update"))

    private fun noPen(app: Context, pasta: File) = !pasta.absolutePath.startsWith(app.cacheDir.absolutePath)

    /** O que o Android aceita alocar no interno para instalar (getAllocatableBytes já desconta a reserva do sistema). */
    private fun livreParaInstalar(app: Context): Long = runCatching {
        val sm = app.getSystemService(android.os.storage.StorageManager::class.java)!!
        sm.getAllocatableBytes(android.os.storage.StorageManager.UUID_DEFAULT)
    }.getOrElse { android.os.Environment.getDataDirectory().usableSpace }

    private fun tamanho(app: Context, bytes: Long) = android.text.format.Formatter.formatShortFileSize(app, bytes)

    /** Null = cabe; senão o motivo, e nada é baixado. Volta a conferir na próxima verificação (6 h). */
    private fun semEspaco(app: Context, codigo: Long, apkBytes: Long, pasta: File): String? {
        val pen = noPen(app, pasta)
        val livre = livreParaInstalar(app)
        val p = prefs(app)
        val antes = if (p.getLong(SEM_ESPACO_CODIGO, 0L) == codigo) p.getLong(SEM_ESPACO_LIVRE, -1L) else -1L
        if (UpdateSpace.fits(apkBytes, pen, livre) && UpdateSpace.retryAfterNoSpace(antes, livre, apkBytes)) return null
        Log.i(TAG, "v$codigo sem espaço: precisa ${UpdateSpace.needed(apkBytes, pen)}, alocável $livre, pen=$pen")
        return txt(R.string.atu_sem_espaco, codigo, tamanho(app, UpdateSpace.needed(apkBytes, pen)), tamanho(app, livre))
    }

    /** O disco encheu no meio (download ou cópia): anota o espaço de agora; só tenta de novo quando ele crescer. */
    private fun falhouSemEspaco(app: Context, codigo: Long, apkBytes: Long, pasta: File): String {
        val livre = livreParaInstalar(app)
        anotarSemEspaco(app, codigo, livre)
        return txt(R.string.atu_sem_espaco, codigo, tamanho(app, UpdateSpace.needed(apkBytes, noPen(app, pasta))), tamanho(app, livre))
    }

    private fun anotarSemEspaco(app: Context, codigo: Long, livre: Long) {
        prefs(app).edit().putLong(SEM_ESPACO_CODIGO, codigo).putLong(SEM_ESPACO_LIVRE, livre).apply()
    }

    /**
     * Sobras de tentativas anteriores: APK do cache interno de versões antigas (que baixavam direto ali), downloads
     * pela metade de um processo morto e sessões do PackageInstaller abertas e não confirmadas. Roda antes de cada
     * verificação (uma por vez: [ocupado]).
     */
    private fun limparSobras(app: Context) {
        for (nome in listOf("atualizacao.apk", "sofaly.apk")) File(app.cacheDir, nome).delete()
        File(app.cacheDir, "partes-atualizacao").deleteRecursively()
        runCatching { pastaDownload(app).listFiles()?.forEach { it.deleteRecursively() } }
        val instalador = app.packageManager.packageInstaller
        for (s in instalador.mySessions) {
            if (android.os.Build.VERSION.SDK_INT >= 29 && s.isCommitted) continue   // instalando agora: não mexe
            runCatching { instalador.abandonSession(s.sessionId) }
        }
    }

    /**
     * App antigo: baixa e confere o APK do app NOVO (sha, pacote tv.sofaly.launcher, versão da tag, MESMA chave) e o
     * instala em silêncio. Quando o PackageInstaller responde "instalado", o [Resultado] chama PackageMigration.start.
     * Se o app novo já estiver instalado nesta versão (uma tentativa que parou depois da instalação), vai direto.
     */
    private fun migrar(app: Context, json: JSONObject, codigo: Long, nomeApk: String, instalar: Boolean, soComTelaApagada: Boolean): String {
        val novoPacote = AppIdentity.NEW_PACKAGE
        val meu = instalado(app)
        val jaTem = runCatching { app.packageManager.getPackageInfo(novoPacote, PackageManager.GET_SIGNING_CERTIFICATES) }.getOrNull()
        if (jaTem != null && jaTem.longVersionCode >= codigo && mesmaChave(meu, jaTem)) {
            if (!instalar || (soComTelaApagada && telaAcesa(app))) return txt(R.string.atu_migracao_disponivel, codigo)
            return migration?.start(app) ?: SEM_MIGRACAO
        }
        val links = links(json)
        val pasta = pastaDownload(app)
        semEspaco(app, codigo, tamanhos(json)[nomeApk] ?: 0L, pasta)?.let { return it }
        val esperado = GitHubFiles.text(links.getValue("$nomeApk.sha256")).trim().split(Regex("\\s+")).first().lowercase()
        val arquivo = File(pasta, "sofaly.apk")
        try {
            GitHubFiles.download(links.getValue(nomeApk), arquivo)
            if (sha256(arquivo) != esperado) return txt(R.string.atu_sha, codigo)
            val novo = app.packageManager.getPackageArchiveInfo(arquivo.path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return recusar(app, codigo, txt(R.string.atu_ilegivel, codigo))
            if (novo.packageName != novoPacote) return recusar(app, codigo, txt(R.string.atu_pacote, codigo, novo.packageName))
            if (novo.longVersionCode != codigo) return recusar(app, codigo, txt(R.string.atu_versao, codigo, novo.longVersionCode))
            // A mesma chave do app instalado: sem isto o app novo não recebe o dono nem os dados (e não deve).
            if (!mesmaChave(meu, novo)) return recusar(app, codigo, txt(R.string.atu_chave, codigo))
            if (!instalar || (soComTelaApagada && telaAcesa(app))) return txt(R.string.atu_migracao_disponivel, codigo)
            prefs(app).edit().putLong(INSTALANDO, codigo).apply()
            val aviso = Intent(app, Resultado::class.java).setAction(ACAO_RESULTADO).putExtra(EXTRA_MIGRACAO, true)
            val pi = PendingIntent.getBroadcast(app, 0x5AF, aviso, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            migration?.installNewApk(app, arquivo, pi.intentSender)
            return txt(R.string.atu_migracao_instalando, codigo)
        } finally { arquivo.delete() }
    }

    private const val EXTRA_MIGRACAO = "migracao"

    private fun recusar(app: Context, codigo: Long, texto: String): String {
        prefs(app).edit().putLong(RECUSADA, codigo).putString(RECUSADA_TEXTO, texto).remove(PENDENTE).apply()
        return texto
    }

    internal fun instalado(app: Context): PackageInfo =
        app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    /** Mesma chave = o conjunto de certificados de quem assinou é igual. Sem signingInfo, recusa. */
    private fun mesmaChave(a: PackageInfo, b: PackageInfo): Boolean {
        val sa = a.signingInfo?.apkContentsSigners?.map { it.toByteArray().toList() }?.toSet() ?: return false
        val sb = b.signingInfo?.apkContentsSigners?.map { it.toByteArray().toList() }?.toSet() ?: return false
        return sa.isNotEmpty() && sa == sb
    }

    private fun telaAcesa(app: Context) = app.getSystemService(PowerManager::class.java)?.isInteractive ?: true

    private fun instalarApk(app: Context, arquivo: File) = instalarApks(app, listOf(arquivo))

    /** Um APK cheio, ou a base + as partes (uma sessão só: o Android troca tudo junto ou nada). */
    private fun instalarApks(app: Context, arquivos: List<File>, apagarAntesDoCommit: () -> Unit = {}) {
        val instalador = app.packageManager.packageInstaller
        // Sessões nossas que sobraram (processo morto no meio da cópia, openSession que lançou): o Android só as expira
        // depois de dias, com os bytes ocupando espaço.
        for (velha in instalador.mySessions) runCatching { instalador.abandonSession(velha.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(arquivos.sumOf { it.length() })
        }
        val id = instalador.createSession(params)
        instalador.openSession(id).use { sessao ->
            try {
                for (arquivo in arquivos) {
                    // Um nome por arquivo na sessão ("launcher" no APK cheio, como antes).
                    val nome = if (arquivos.size == 1) "launcher" else arquivo.name
                    sessao.openWrite(nome, 0, arquivo.length()).use { saida ->
                        arquivo.inputStream().use { it.copyTo(saida) }
                        sessao.fsync(saida)
                    }
                }
            } catch (e: Exception) {
                // Erro ao copiar (ex.: disco cheio): o close() do use não desfaz a sessão; sem o abandon() ela ficava
                // órfã, com os bytes já gravados, até o Android expirar. Uma a cada tentativa que falhasse.
                try { sessao.abandon() } catch (_: Exception) {} // limpeza: abandonar uma sessão já fechada não muda nada
                throw e
            }
            val aviso = Intent(app, Resultado::class.java).setAction(ACAO_RESULTADO)
            val pi = PendingIntent.getBroadcast(app, id, aviso,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)   // MUTABLE: o sistema preenche o status
            // Apaga o download ANTES do commit (a sessão já tem os bytes). Sala 10/12/2026: o download estava no pen drive e
            // o finally o apagava DEPOIS do commit; o installPackageLI matou o processo no meio e ele "recusou morrer" por
            // 60 s (I/O no pen drive, provável). O Android cancelou o reinício (notificações, MY_PACKAGE_REPLACED) e não
            // tentou de novo: a TV ficou no launcherx, sem o nosso processo, até alguém abrir a HOME à mão. Depois do
            // commit, nada de disco: só esperar a troca.
            runCatching { apagarAntesDoCommit() }
            // A nossa HOME na frente agora? O AtualizadoReceiver a traz de volta sem esperar a acessibilidade (Home.kt).
            runCatching { br.paulo.tvlauncher.home.Home.anotarAntesDeInstalar(app, telaAcesa(app)) }
            // Device Owner: o Android instala sem perguntar. Se o processo morrer aqui, é a atualização em si.
            sessao.commit(pi.intentSender)
        }
    }

    internal fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { e -> val b = ByteArray(64 * 1024); while (true) { val n = e.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Resposta do PackageInstaller. Sucesso numa autoatualização quase nunca chega aqui: o processo é trocado antes. */
    class Resultado : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                // Sem Device Owner o Android pede confirmação: mostra a tela dele.
                @Suppress("DEPRECATION")
                val confirmar = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirmar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
            File(ctx.cacheDir, "atualizacao.apk").delete()   // versões antigas baixavam aqui
            runCatching { File(pastaDownload(ctx.applicationContext), "atualizacao.apk").delete() }
            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            if (status != PackageInstaller.STATUS_SUCCESS) {
                // Conta as falhas do código que estava instalando ([MAX_FALHAS] = para de tentar este código).
                val p = prefs(ctx); val c = p.getLong(INSTALANDO, 0L)
                if (c > 0 && status == PackageInstaller.STATUS_FAILURE_STORAGE) anotarSemEspaco(ctx.applicationContext, c, livreParaInstalar(ctx.applicationContext))
                else if (c > 0) p.edit().putLong(FALHOU_CODIGO, c).putInt(FALHOU_N, if (p.getLong(FALHOU_CODIGO, 0L) == c) p.getInt(FALHOU_N, 0) + 1 else 1).apply()
                // Falhou por partes: a próxima tentativa deste código vai pelo APK cheio (atualizarPorPartes devolve null).
                if (c > 0 && p.getBoolean(POR_PARTES, false)) p.edit().putLong(PARTES_FALHOU, c).apply()
                // A Sofy aprende a causa (lição da caça de 01/12: system_server sem memória para abrir o APK).
                br.paulo.tvlauncher.observer.SofyLessonsTv.installFailed(ctx, status, msg)
            }
            anotar(ctx, if (status == PackageInstaller.STATUS_SUCCESS) txt(R.string.atu_ok) else txt(R.string.atu_falhou, status, msg.toString()))
            // Troca de pacote: o app novo acabou de entrar (este processo não foi trocado: é outro pacote). Agora a
            // migração (fora da thread da tela; bloqueia até a transferência do dono).
            if (status == PackageInstaller.STATUS_SUCCESS && intent.getBooleanExtra(EXTRA_MIGRACAO, false)) {
                val app = ctx.applicationContext
                // Sem goAsync: a migração leva mais que o prazo de um broadcast; o processo segue vivo pela acessibilidade.
                Fundo.rodar("migracao") { anotar(app, migration?.start(app) ?: SEM_MIGRACAO) }
            }
        }
    }
}
