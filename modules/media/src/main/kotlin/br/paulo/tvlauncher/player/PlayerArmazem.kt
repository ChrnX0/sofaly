package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.StoredFile
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.takeSafe
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.family.PerfilDados
import java.io.File
import java.util.UUID
import org.json.JSONObject

/**
 * Player universal, passo 2 (06/11/2026): onde o player guarda as coisas dele na TV.
 *
 * - As contas (links de lista, usuário e senha do Xtream) ficam CIFRADAS (AES-GCM) com uma chave do Android Keystore,
 *   que nunca sai do aparelho, no arquivo files/player/contas.json. Ele fica fora das preferências "launcher", que o
 *   backup do painel exporta (BackupConfig): senha de IPTV não pode ir num JSON baixado. É arquivo, e não
 *   SharedPreferences, porque quem grava é o processo do launcher e quem lê é o do player (":player"), e cada processo
 *   guarda a sua própria cópia das preferências em memória (o player veria a conta velha).
 * - O último canal fica em files/player/ultimo.json (a HOME também lê). Antes do 06/11 era a preferência "player".
 * - Cache de canais e do guia: arquivos em files/player/. O de conta Xtream sai sem senha (ver PlayerDados.canaisParaJson);
 *   o de lista M3U guarda os endereços como vieram (podem levar usuário e senha) e por isso nunca sai do interno.
 */
object PlayerArmazem {
    private const val TAG = "TvLauncher.Player"
    private const val APELIDO = "player_fontes"

    // internal: o backup completo guarda uma cópia para desfazer, se a restauração falhar no meio
    fun arquivoContas(ctx: Context) = File(pasta(ctx), "contas.json")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.PLAYER, Context.MODE_PRIVATE)

    fun pasta(ctx: Context): File = File(ctx.filesDir, "player").apply { mkdirs() }

    /**
     * Catálogos baixados (canais, filmes e séries de cada conta, até dezenas de MB; sem senha): baixam de novo, então
     * vão para o pen drive quando há um (ExternalStore, Paulo 29/11/2026). Sem pen drive, a pasta [pasta] de sempre.
     * As contas, o último canal, o guia (SQLite) e os canais de lista M3U ([arquivoCanais]) ficam no interno.
     */
    fun pastaCatalogo(ctx: Context): File = br.paulo.tvlauncher.ExternalStore.files(ctx, "player-catalog", pasta(ctx)) {
        File(ctx.filesDir, "player").listFiles { f -> ehCatalogo(f.name) }?.forEach { it.delete() }
    }

    /**
     * O cache de canais da conta. Conta Xtream: no catálogo (pode ir para o pen drive; sai sem senha). Lista M3U: no
     * interno, com um nome que [ehCatalogo] não aceita (a limpeza do interno não o apaga): os endereços dos canais vão
     * como vieram, e numa lista de revenda levam usuário e senha (http://host/U/P/123). O pen drive é FAT sem cifra, e
     * quem o tira (ou abre a unidade de rede) leria a senha em milhares de linhas (caça r27, 03/12/2026). O cache M3U com
     * o nome antigo (no pen drive ou no interno) é apagado na primeira vez de cada conta no processo.
     */
    fun arquivoCanais(ctx: Context, fonte: FonteTv): File {
        if (PlayerDados.cacheSemSegredo(fonte)) return File(pastaCatalogo(ctx), nomeCanais(fonte))
        if (m3uLimpas.add(fonte.id)) runCatching {
            pastaCatalogo(ctx).listFiles { f -> f.name == "${fonte.id}.canais.json" || f.name.startsWith("${fonte.id}.canais.json.tmp-") ||
                // e a cópia binária dele (CatalogBin), que também leva os endereços
                f.name == "${fonte.id}.canais.json.bin" || f.name.startsWith("${fonte.id}.canais.json.bin.tmp-") }
                ?.forEach { it.delete() }
        }
        return File(pasta(ctx), nomeCanais(fonte))
    }

    private val m3uLimpas = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Nome do cache de canais: o de lista M3U não casa com [ehCatalogo] (fica no interno; ver [arquivoCanais]). */
    fun nomeCanais(fonte: FonteTv): String =
        if (PlayerDados.cacheSemSegredo(fonte)) "${fonte.id}.canais.json" else "${fonte.id}.m3u-canais.json"

    /** Arquivo de catálogo (pode ir para o pen drive), inclusive as cópias binárias (CatalogBin) e os temporários de uma gravação que não terminou. */
    fun ehCatalogo(nome: String): Boolean =
        Regex("""^[A-Za-z0-9_-]+\.(canais|filmes|series)\.json(\.bin)?(\.tmp-[0-9a-f]+)?$""").matches(nome)

    // ---------------------------------------------------------------- contas

    /** Há conta cadastrada? (só olha se o arquivo existe: barato o bastante para a HOME chamar a cada desenho) */
    /** Versão da Play enxuta (PlayPolicy.Power.LIVE_TV_LISTS): contas de TV ao vivo não existem; tudo abaixo vê "nenhuma". */
    private fun contasExistem() = PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY)

    fun temContas(ctx: Context): Boolean = contasExistem() && File(File(ctx.filesDir, "player"), "contas.json").exists()

    fun fontes(ctx: Context): List<FonteTv> = if (!contasExistem()) emptyList() else fontesOuNull(ctx) ?: emptyList()

    /**
     * Para o backup completo: as contas, ou null se o arquivo existe e não deu para ler. [fontes] devolve lista vazia
     * nesse caso, e o backup guardava "nenhuma conta"; restaurar a cópia depois apagava as contas da TV. A TV ao vivo
     * aberta usa para distinguir "apagou todas" de "não deu para ler agora".
     */
    fun fontesParaBackup(ctx: Context): List<FonteTv>? = if (!contasExistem()) emptyList() else fontesOuNull(ctx)

    private class ContasLidas(val caminho: String, val data: Long, val tamanho: Long, val fontes: java.lang.ref.SoftReference<List<FonteTv>>)
    @Volatile private var contasLidas: ContasLidas? = null

    /** As contas; null se o arquivo existe mas não deu para ler (Keystore fora, arquivo estragado). */
    private fun fontesOuNull(ctx: Context): List<FonteTv>? = synchronized(contasTrava) { fontesOuNullSemTrava(ctx) }

    // Trava só da leitura: a abertura do player pede as contas cedo (aquecer o Keystore) e a carga pede de novo; a 2ª
    // espera a 1ª em vez de decifrar em dobro (#1595, Sala: o Keystore a frio custa ~2 s no processo :player).
    private val contasTrava = Any()

    private fun fontesOuNullSemTrava(ctx: Context): List<FonteTv>? {
        val f = arquivoContas(ctx)
        if (!f.exists()) return emptyList()
        // Decifrar com o Keystore custava ~0,5 s a cada abertura da TV na Sala (#1595): guarda a lista lida enquanto o
        // arquivo (caminho, data, tamanho) for o mesmo; mudou a conta, o arquivo muda e lê de novo. SoftReference.
        val data = f.lastModified(); val tamanho = f.length()
        contasLidas?.takeIf { it.caminho == f.path && it.data == data && it.tamanho == tamanho }?.fontes?.get()?.let { return it }
        val t0 = android.os.SystemClock.elapsedRealtime()
        return lerContas(f)?.also { Log.i(TAG, "contas decifradas em ${android.os.SystemClock.elapsedRealtime() - t0} ms") }?.also { contasLidas = ContasLidas(f.path, data, tamanho, java.lang.ref.SoftReference(it)) }
    }

    private fun lerContasOuFalhar(f: File): List<FonteTv> {
        val (dados, iv) = StoredFile.sealed(f.readText())
        return PlayerDados.fontesDeJson(decifrar(dados, iv))
    }

    private fun lerContas(f: File): List<FonteTv>? =
        runCatching { lerContasOuFalhar(f) }.onFailure { Log.w(TAG, "contas ilegíveis: ${it.javaClass.simpleName}") }.getOrNull()

    /**
     * Um contas.json que nunca vai abrir vai para o lado (contas.json.ilegivel) e a lista recomeça, para a pessoa poder
     * cadastrar de novo. Null (soluço do Keystore, erro de leitura): nada muda.
     */
    private fun recomecarContas(ctx: Context): List<FonteTv>? {
        val f = arquivoContas(ctx)
        val e = runCatching { lerContasOuFalhar(f) }.exceptionOrNull() ?: return null
        if (!StoredFile.neverOpens(e) || !StoredFile.setAside(f)) return null
        contasLidas = null
        return emptyList()
    }

    /**
     * Ler, mudar e gravar as contas sob uma trava de ARQUIVO: o player (:player) e o launcher gravam o mesmo
     * contas.json, e o @Synchronized só vale dentro de um processo (uma conta nova sumia quando o player promovia um
     * servidor reserva com a lista antiga). Não deu para ler agora: não muda nada (antes virava lista vazia e a conta nova
     * apagava todas as outras).
     */
    private fun <T> mudarContas(ctx: Context, falha: T, f: (List<FonteTv>) -> T): T = synchronized(this) {
        runCatching {
            java.io.RandomAccessFile(File(pasta(ctx), "contas.lock"), "rw").use { r ->
                r.channel.lock().use { f(fontesOuNull(ctx) ?: recomecarContas(ctx) ?: return@use falha) }
            }
        }.onFailure { Log.w(TAG, "contas: ${it.javaClass.simpleName}") }.getOrDefault(falha)
    }

    private fun gravar(ctx: Context, fontes: List<FonteTv>): Boolean = runCatching {
        val (dados, iv) = cifrar(PlayerDados.fontesParaJson(fontes))
        // Quem grava esquece a lista guardada: (data, tamanho) iguais — duas gravações no mesmo milissegundo, texto do
        // mesmo tamanho — serviam a lista VELHA (TrocaEnderecoTest vermelho na main, 09/12/2026). Outro processo
        // continua valendo pela data e pelo tamanho do arquivo.
        contasLidas = null
        try {
            // Temporário único + fsync + troca de nome: TV desligando no meio deixa o arquivo antigo inteiro.
            PlayerCarga.gravarAtomico(arquivoContas(ctx), JSONObject().put("dados", dados).put("iv", iv).toString())
        } finally { contasLidas = null }
    }.onFailure { Log.w(TAG, "não gravou as contas: ${it.javaClass.simpleName}") }.getOrDefault(false)

    /** Troca TODAS as contas pelas da lista (restauração do backup completo; o Keystore desta instalação cifra de novo). */
    fun substituirContas(ctx: Context, fontes: List<FonteTv>): Boolean {
        if (!contasExistem()) return true   // backup da versão completa restaurado na da Play: as contas de TV ficam de fora
        return synchronized(this) {
            runCatching {
                java.io.RandomAccessFile(File(pasta(ctx), "contas.lock"), "rw").use { r ->
                    r.channel.lock().use {
                        if (fontes.isEmpty()) {
                            contasLidas = null
                            arquivoContas(ctx).delete()
                            true
                        } else gravar(ctx, fontes)
                    }
                }
            }.onFailure { Log.w(TAG, "contas: ${it.javaClass.simpleName}") }.getOrDefault(false)
        }
    }

    /** Cria uma conta nova (id gerado). Devolve a conta, ou o motivo de não ter criado. */
    fun adicionar(ctx: Context, nome: String, tipo: String, endereco: String, usuario: String = "", senha: String = "", guia: String = "",
                  reservas: String = "", guiaExtra: String = ""): Result<FonteTv> {
        if (!contasExistem()) return Result.failure(IllegalStateException("TV ao vivo por lista não existe nesta versão"))
        // Play: sem o "Concordo" dos termos nenhuma lista entra, por nenhum caminho (tela, painel web, adb).
        if (!ListTerms.given(ctx)) return Result.failure(IllegalStateException("aceite os termos das listas na TV antes de cadastrar"))
        val nova = PlayerDados.criar(UUID.randomUUID().toString().take(8), nome, tipo, endereco, usuario, senha, guia, reservas, guiaExtra).getOrElse { return Result.failure(it) }
        return mudarContas(ctx, Result.failure(IllegalStateException("não consegui ler as contas salvas"))) { atuais ->
            if (atuais.size >= 8) Result.failure(IllegalStateException("já há 8 contas; apague uma antes"))
            else if (gravar(ctx, atuais + nova)) Result.success(nova) else Result.failure(IllegalStateException("não consegui gravar"))
        }
    }

    /**
     * O servidor reserva `servidor` respondeu e o principal não: ele vira o principal (e o antigo vai para as reservas).
     * Assim o próximo carregamento, os filmes e o endereço de cada canal já usam o que funciona.
     */
    fun promoverServidor(ctx: Context, id: String, servidor: String): Boolean = mudarContas(ctx, false) { atuais ->
        val f = atuais.firstOrNull { it.id == id }
        if (f == null || f.endereco == servidor || servidor !in f.reservas) false
        else {
            val nova = f.copy(endereco = servidor, reservas = listOf(f.endereco) + f.reservas.filter { it != servidor })
            gravar(ctx, atuais.map { if (it.id == id) nova else it })
        }
    }

    /**
     * Troca só o endereço (servidor Xtream ou link M3U) de uma conta (07/12/2026: o provedor mudou de endereço; apagar e
     * recriar perdia favoritos e "Continuar", porque o id da conta mudava). Mantém id, nome, usuário, senha, guias,
     * reservas (menos o que virou principal) e a ordem. A lista guardada fica para mostrar, mas envelhece para baixar de
     * novo; o aviso de servidor fora some até falhar de novo.
     */
    fun trocarEndereco(ctx: Context, id: String, novo: String): Result<FonteTv> {
        val r = mudarContas(ctx, Result.failure(IllegalStateException("não consegui ler as contas salvas"))) { atuais ->
            val f = atuais.firstOrNull { it.id == id } ?: return@mudarContas Result.failure(IllegalArgumentException("a conta não existe mais"))
            val reservas = f.reservas.filter { it != novo.trim() && Xtream.normalizarServidor(it) != Xtream.normalizarServidor(novo) }
            val nova = PlayerDados.criar(f.id, f.nome, f.tipo, novo, f.usuario, f.senha, f.guia, reservas.joinToString(","), f.guiaExtra)
                .getOrElse { return@mudarContas Result.failure(it) }
            if (nova.endereco == f.endereco) Result.failure(IllegalArgumentException("é o mesmo endereço"))
            else if (gravar(ctx, atuais.map { if (it.id == id) nova else it })) Result.success(nova)
            else Result.failure(IllegalStateException("não consegui gravar"))
        }
        r.onSuccess { PlayerCarga.envelhecerCache(ctx, id); ServidorSaude.deuCerto(ctx, id) }
        return r
    }

    /**
     * Vencimento de cada lista (só nome e data, sem senha nem endereço), gravado a cada login pelo PlayerCarga, para a
     * HOME avisar antes de vencer sem precisar de rede. expiraEm null = a lista não informa: sai do arquivo.
     */
    @Synchronized
    fun definirVencimento(ctx: Context, id: String, nome: String, expiraEm: Long?) {
        val o = runCatching { JSONObject(lerArquivo(ctx, "vencimentos.json") ?: "{}") }.getOrDefault(JSONObject())
        if (expiraEm == null) o.remove(id) else o.put(id, JSONObject().put("nome", nome).put("expira", expiraEm))
        gravarArquivo(ctx, "vencimentos.json", o.toString())
    }

    /** (nome, vencimento em segundos) das listas que ainda existem. */
    fun vencimentos(ctx: Context): List<Pair<String, Long>> {
        val o = runCatching { JSONObject(lerArquivo(ctx, "vencimentos.json") ?: return emptyList()) }.getOrNull() ?: return emptyList()
        val ids = fontes(ctx).map { it.id }.toSet()
        return o.keys().asSequence().filter { it in ids }.mapNotNull { k ->
            o.optJSONObject(k)?.let { v -> v.optText("nome") to v.optLong("expira").takeIf { it > 0 } }?.let { (n, e) -> e?.let { n to it } }
        }.toList()
    }

    fun apagar(ctx: Context, id: String): Boolean {
        var antes: List<FonteTv> = emptyList()
        val apagou = mudarContas(ctx, false) { atuais ->
            antes = atuais
            atuais.any { it.id == id } && gravar(ctx, atuais.filter { it.id != id })
        }
        if (!apagou) return false
        // Fora da trava das contas (lembretes e gravações têm a deles) e antes de apagar o cache, que diz quais canais
        // as outras contas têm.
        MediaHost.onAccountRemoved(ctx, id) { PlayerCarga.canaisDoCache(ctx, antes) }
        PlayerCarga.apagarCache(ctx, id)
        esquecerCanalDaConta(ctx, id)
        return true
    }

    /**
     * O último canal (cartão TV e "Continuar assistindo") e a volta da ilha guardam nome e id do canal. Se ele era da conta
     * apagada, somem junto: senão a HOME seguiria oferecendo um canal que não existe mais (visto na TV em 22/12/2026).
     */
    private fun esquecerCanalDaConta(ctx: Context, conta: String) {
        val prefixo = "$conta:"   // PlayerDados.juntar põe a conta na frente do id
        if (ultimo(ctx)?.id?.startsWith(prefixo) == true) File(pasta(ctx), "ultimo.json").delete()
        if (prefs(ctx).getString("ultimo", null)?.startsWith(prefixo) == true) prefs(ctx).edit().remove("ultimo").apply()
        if (saida(ctx)?.first?.startsWith(prefixo) == true) limparSaida(ctx)
        tirarCapasDaConta(ctx, prefixo)
    }

    /** O destaque de Filmes/Séries da HOME (e o "Continuar" do painel) também guarda o título: sai se era desta conta. */
    private fun tirarCapasDaConta(ctx: Context, prefixo: String) {
        for (serie in listOf(false, true)) {
            val chave = capaHome(ctx, serie).ficha?.chave ?: continue
            if (chave.startsWith(prefixo)) tirarCapaHome(ctx, serie, chave)
        }
    }

    // ---------------------------------------------------------------- favoritos, recentes e categoria escolhida
    // Arquivos (e não prefs) pelo mesmo motivo do ultimo.json: quem grava é o player, mas a HOME pode querer ler
    // (ex.: uma linha "Favoritos" na HOME). Sem senha nem endereço: só os ids dos canais.

    fun favoritos(ctx: Context): Set<String> = PlayerLista.idsDeJson(lerDoPerfil(ctx, "favoritos.json"), PlayerLista.MAX_FAVORITOS).toSet()
    // Id que é URL (formato antigo, ver IdCanal) fica até migrarIdsAntigos trocá-lo: descartar aqui apagaria o favorito
    // de uma conta que ainda não carregou. Nenhum código novo cria id com URL (M3u.ler usa IdCanal.estavel).
    fun definirFavoritos(ctx: Context, ids: Set<String>) = gravarNoPerfil(ctx, "favoritos.json", PlayerLista.idsParaJson(ids))

    fun recentes(ctx: Context): List<String> = PlayerLista.idsDeJson(lerArquivo(ctx, "recentes.json"), PlayerLista.MAX_RECENTES)
    fun definirRecentes(ctx: Context, ids: List<String>) = gravarArquivo(ctx, "recentes.json", PlayerLista.idsParaJson(ids))

    /**
     * player-8 (10/11/2026): troca os ids antigos (a URL do canal) pelos ids estáveis (IdCanal) em favoritos, recentes,
     * canais bloqueados e último canal. Roda a cada carga de canais, mas só grava se achou id antigo (barato no resto das
     * vezes). Chamar fora da thread da tela, com os canais já juntados (PlayerCarga.canais).
     */
    fun migrarIdsAntigos(ctx: Context, canais: List<Canal>) {
        if (canais.isEmpty()) return   // sem canais não dá para achar o id novo: tenta na próxima carga
        val contas = fontes(ctx).mapTo(HashSet()) { it.id }   // conta por conta: a que está fora do ar espera (IdCanal.migrar)
        IdCanal.migrar(favoritos(ctx).toList(), canais, contas)?.let { definirFavoritos(ctx, it.toCollection(LinkedHashSet())) }
        IdCanal.migrar(recentes(ctx), canais, contas)?.let { definirRecentes(ctx, it) }
        mudarParental(ctx) { p -> IdCanal.migrar(p.canais.toList(), canais, contas)?.let { p.copy(canais = it.toCollection(LinkedHashSet())) } ?: p }
        // O último canal de antes de 06/11 (preferência "player") podia guardar a URL: não serve mais, sai.
        if (prefs(ctx).contains("ultimo")) prefs(ctx).edit().remove("ultimo").apply()
        val u = ultimo(ctx) ?: return
        if (!IdCanal.pareceUrl(u.id)) return
        val novo = IdCanal.migrarUm(u.id, canais, contas)
        if (novo == u.id) return   // conta fora do ar agora: tenta na próxima carga
        val c = novo?.let { id -> canais.firstOrNull { it.id == id } }
        if (c != null) definirUltimoCanal(ctx, c, u.programas) else File(pasta(ctx), "ultimo.json").delete()
    }

    /** Grupos escondidos pelo usuário e grupos adultos que ele liberou com o PIN (ver PlayerFiltro.ocultasEfetivas). */
    fun gruposEscondidos(ctx: Context): Set<String> = PlayerLista.idsDeJson(lerArquivo(ctx, "ocultas.json"), 500).toSet()
    fun definirGruposEscondidos(ctx: Context, g: Set<String>) = gravarArquivo(ctx, "ocultas.json", PlayerLista.idsParaJson(g))
    fun gruposLiberados(ctx: Context): Set<String> = PlayerLista.idsDeJson(lerArquivo(ctx, "liberadas.json"), 500).toSet()
    fun definirGruposLiberados(ctx: Context, g: Set<String>) = gravarArquivo(ctx, "liberadas.json", PlayerLista.idsParaJson(g))

    /** Onde parou em cada filme/episódio (chave = Filme.chave). */
    fun posicoes(ctx: Context): Map<String, Posicao> = Vod.posicoesDeJson(lerDoPerfil(ctx, "posicoes.json"))
    fun definirPosicoes(ctx: Context, p: Map<String, Posicao>) = gravarNoPerfil(ctx, "posicoes.json", Vod.posicoesParaJson(p))

    /**
     * Muda UMA posição (lê, troca, grava): "marcar como assistido" na tela não apaga o que o vídeo gravou depois da
     * última leitura dela. null = esquece a posição.
     */
    @Synchronized
    fun definirPosicao(ctx: Context, chave: String, p: Posicao?) = comTravaDeDados(ctx) {
        val m = posicoes(ctx)
        definirPosicoes(ctx, if (p == null) m - chave else Vod.registrar(m, chave, p))
    }

    /**
     * Ler, mudar e gravar sob uma trava de ARQUIVO (24/12/2026): o player e as telas de Filmes e Séries (:player) gravam os
     * mesmos arquivos que a voz, o painel e a sincronia (processo do launcher), e o @Synchronized só vale dentro de um
     * processo. Sem conseguir a trava (disco cheio), grava assim mesmo: perder o ponto do vídeo seria pior que a corrida.
     * Quem chama já está no @Synchronized: dois FileLock do mesmo processo dariam OverlappingFileLockException.
     */
    private fun <T> comTravaDeDados(ctx: Context, f: () -> T): T {
        val arq = runCatching { java.io.RandomAccessFile(File(pasta(ctx), "dados.lock"), "rw") }
            .onFailure { Log.w(TAG, "dados.lock: ${it.javaClass.simpleName}") }.getOrNull() ?: return f()
        return arq.use { r ->
            val trava = runCatching { r.channel.lock() }.onFailure { Log.w(TAG, "dados.lock: ${it.javaClass.simpleName}") }.getOrNull()
            try { f() } finally { trava?.release() }
        }
    }

    /**
     * Muda as posições sobre uma leitura NOVA, com a mesma trava do [definirPosicao] (caça 02/12/2026): a sincronia
     * com Trakt/Simkl e a ficha de série gravavam um mapa lido antes e apagavam o que outro caminho gravou no meio.
     */
    @Synchronized
    fun mudarPosicoes(ctx: Context, f: (Map<String, Posicao>) -> Map<String, Posicao>) = comTravaDeDados(ctx) {
        val m = posicoes(ctx)
        val n = f(m)
        if (n != m) definirPosicoes(ctx, n)
    }

    /** Grava só o que a tela mudou (de [antes] para [depois]) sobre o que está no disco agora. */
    fun aplicarMudancas(ctx: Context, antes: Map<String, Posicao>, depois: Map<String, Posicao>) {
        val mudadas = (antes.keys + depois.keys).filter { antes[it] != depois[it] }
        if (mudadas.isEmpty()) return
        mudarPosicoes(ctx) { m -> HashMap(m).apply { for (k in mudadas) { val p = depois[k]; if (p == null) remove(k) else put(k, p) } } }
    }

    /**
     * Filmes ou séries marcados como "interesse" (OK segurado 2 s na grade). Só as chaves, na ordem em que entraram.
     * Um arquivo para cada tela: assim uma tela aberta por trás nunca grava por cima do que a outra mudou.
     */
    fun interesses(ctx: Context, series: Boolean): Set<String> =
        PlayerLista.idsDeJson(lerDoPerfil(ctx, arquivoInteresses(series)), Vod.MAX_INTERESSES).toCollection(LinkedHashSet())
    fun definirInteresses(ctx: Context, series: Boolean, chaves: Set<String>) = gravarNoPerfil(ctx, arquivoInteresses(series), PlayerLista.idsParaJson(chaves))

    /**
     * Lê, muda e grava os Interesses numa vez só, com a trava do objeto (caça 02/12/2026): a tela gravava a cópia que
     * tinha na memória e apagava o que a sincronia acabara de trazer (e a sincronia seguinte tirava do serviço também).
     */
    @Synchronized
    fun mudarInteresses(ctx: Context, series: Boolean, f: (Set<String>) -> Set<String>): Set<String> = comTravaDeDados(ctx) {
        val atuais = interesses(ctx, series)
        val novos = f(atuais)
        if (novos != atuais) definirInteresses(ctx, series, novos)
        novos
    }
    private fun arquivoInteresses(series: Boolean) = if (series) "interesses_series.json" else "interesses_filmes.json"

    /** Último episódio aberto em cada série (chave = Serie.chave). */
    fun ultimosEpisodios(ctx: Context): Map<String, UltimoEpisodio> = Series.ultimosDeJson(lerDoPerfil(ctx, "series_ultimos.json"))
    fun definirUltimosEpisodios(ctx: Context, u: Map<String, UltimoEpisodio>) = gravarNoPerfil(ctx, "series_ultimos.json", Series.ultimosParaJson(u))

    /**
     * Muda o "Continuar" das séries sobre uma leitura NOVA (24/12/2026): a tela de Séries gravava a cópia da memória e
     * trazia de volta a série que a voz ou o painel tinham tirado, e apagava a que eles tinham acabado de abrir.
     */
    @Synchronized
    fun mudarUltimosEpisodios(ctx: Context, f: (Map<String, UltimoEpisodio>) -> Map<String, UltimoEpisodio>) = comTravaDeDados(ctx) {
        val m = ultimosEpisodios(ctx)
        val n = f(m)
        if (n != m) definirUltimosEpisodios(ctx, n)
    }

    /**
     * Arte do último filme e da última série abertos (files/player/capas_home.json), para o fundo dos cards Filmes e
     * Séries na HOME (CapaAtalho): as imagens de cena (backdrop) e o pôster, para quando não houver cena. Só endereços
     * de imagem: nada de senha (as imagens do Xtream são links públicos, quase sempre do TMDB).
     */
    data class CapaHome(val poster: String, val cenas: List<String>, val ficha: FichaHome? = null)

    /**
     * A ficha curta do último filme/episódio para o destaque da HOME (12/11/2026, dono: "por que não aparecem as
     * informações como no launcher do Google?"): título, "T1 E4", nota, gênero, ano, duração e sinopse. [chave] é a da
     * posição salva (Filme.chave / Episodio.chave), para a HOME calcular "você parou em 34%" e "faltam 1 h 18 min".
     */
    data class FichaHome(
        val titulo: String,
        val episodio: String = "",
        val nota: Float? = null,
        val ano: Int? = null,
        val genero: String = "",
        val duracaoMin: Int? = null,
        val sinopse: String = "",
        val chave: String = "",
    )

    /**
     * Tira do título o ano que a HOME já mostra ao lado ("Bass ex Machina 2026" + "2026 · ★ 7,0", visto na Sala, item 619).
     * Ficha gravada por uma versão antiga ou por outro caminho guarda o título com o ano; a regra vale na leitura, para
     * cobrir também o que já está no disco. Só tira o ano que é o próprio [FichaHome.ano] (ver [Vod.nomeTela]).
     */
    fun fichaSemAnoNoTitulo(f: FichaHome): FichaHome = f.copy(titulo = Vod.nomeTela(Idioma.semMarca(f.titulo), f.ano).ifEmpty { f.titulo })

    fun capaHome(ctx: Context, serie: Boolean): CapaHome = runCatching {
        val o = JSONObject(lerArquivo(ctx, "capas_home.json") ?: "{}").optJSONObject(if (serie) "serie" else "filme")
            ?: return CapaHome("", emptyList())
        val cs = o.optJSONArray("cenas")
        val f = o.optJSONObject("ficha")?.let {
            FichaHome(it.optText("titulo"), it.optText("ep"), Vod.notaDaLista(it.optDouble("nota").takeIf { n -> !n.isNaN() }),   // 10 redondo guardado antes de 24/11 não aparece
                it.optInt("ano").takeIf { a -> a > 0 }, it.optText("genero"), it.optInt("dur").takeIf { d -> d > 0 },
                it.optText("sinopse"), it.optText("chave")).let(::fichaSemAnoNoTitulo)
        }?.takeIf { it.titulo.isNotEmpty() }
        CapaHome(o.optText("poster"), if (cs == null) emptyList() else (0 until cs.length()).map { cs.optText(it) }.filter { it.isNotEmpty() }, f)
    }.getOrDefault(CapaHome("", emptyList()))

    @Synchronized
    fun definirCapaHome(ctx: Context, serie: Boolean, poster: String, cenas: List<String>, ficha: FichaHome? = null) {
        if (poster.isEmpty() && cenas.isEmpty() && ficha == null) return
        val o = runCatching { JSONObject(lerArquivo(ctx, "capas_home.json") ?: "{}") }.getOrDefault(JSONObject())
        val item = JSONObject().put("poster", poster.take(500))
            .put("cenas", org.json.JSONArray().apply { cenas.take(Vod.MAX_CENAS).forEach { put(it.take(500)) } })
        if (ficha != null) item.put("ficha", JSONObject().put("titulo", ficha.titulo.takeSafe(120)).put("ep", ficha.episodio.takeSafe(40))
            .put("nota", ficha.nota?.toDouble() ?: JSONObject.NULL).put("ano", ficha.ano ?: 0).put("genero", ficha.genero.takeSafe(80))
            .put("dur", ficha.duracaoMin ?: 0).put("sinopse", ficha.sinopse.takeSafe(400)).put("chave", ficha.chave.take(120)))
        gravarArquivo(ctx, "capas_home.json", o.put(if (serie) "serie" else "filme", item).toString())
    }

    /**
     * Tira o destaque da HOME quando ele é deste filme/série (17/11/2026: 20 s de um filme aberto por engano viravam o
     * destaque até o próximo filme, sem jeito de tirar). O card volta ao convite padrão.
     */
    @Synchronized
    fun tirarCapaHome(ctx: Context, serie: Boolean, chave: String): Boolean {
        val o = runCatching { JSONObject(lerArquivo(ctx, "capas_home.json") ?: "{}") }.getOrDefault(JSONObject())
        val tipo = if (serie) "serie" else "filme"
        if (chave.isEmpty() || o.optJSONObject(tipo)?.optJSONObject("ficha")?.optText("chave") != chave) return false
        o.remove(tipo)
        gravarArquivo(ctx, "capas_home.json", o.toString())
        return true
    }

    /** Séries que a pessoa tirou do Continuar à mão, com o último episódio daquela hora (o Trakt só as traz de volta se for além). */
    fun seriesTiradas(ctx: Context): Map<String, Pair<Int, Int>> = Series.tiradasDeJson(lerDoPerfil(ctx, "series_tirados.json"))
    @Synchronized
    fun lembrarTirada(ctx: Context, serieChave: String, ultimo: UltimoEpisodio) = comTravaDeDados(ctx) {
        gravarNoPerfil(ctx, "series_tirados.json", Series.tiradasParaJson((seriesTiradas(ctx) - serieChave) + (serieChave to (ultimo.temporada to ultimo.numero))))
    }

    /** O histórico por título (HistoricoEstavel), por perfil: sobrevive à troca de conta IPTV. */
    fun historicoEstavel(ctx: Context): List<HistoricoEstavel.Entrada> = HistoricoEstavel.deJson(lerDoPerfil(ctx, "historico_estavel.json"))
    fun definirHistoricoEstavel(ctx: Context, l: List<HistoricoEstavel.Entrada>) = gravarNoPerfil(ctx, "historico_estavel.json", HistoricoEstavel.paraJson(l))
    /** Muda quando o arquivo do livro muda (tamanho + data): a passada de [HistoricoEstavel] só roda de novo se algo mudou. */
    fun assinaturaLivro(ctx: Context): Int {
        val pasta = pasta(ctx)
        val f = File(pasta, PerfilDados.nomeLeitura("historico_estavel.json", PerfilDados.chaveAtiva(ctx)) { File(pasta, it).exists() })
        return (f.length() * 31 + f.lastModified()).hashCode()
    }

    /** Quantos episódios de cada série já foram vistos (chave = Serie.chave), para a etiqueta e os "Assistidos". */
    fun progressoSeries(ctx: Context): Map<String, ProgressoSerie> = Series.progressoDeJson(lerDoPerfil(ctx, "series_progresso.json"))
    fun definirProgressoSeries(ctx: Context, p: Map<String, ProgressoSerie>) = gravarNoPerfil(ctx, "series_progresso.json", Series.progressoParaJson(p))

    /** Como [mudarUltimosEpisodios], para o progresso. */
    @Synchronized
    fun mudarProgressoSeries(ctx: Context, f: (Map<String, ProgressoSerie>) -> Map<String, ProgressoSerie>) = comTravaDeDados(ctx) {
        val m = progressoSeries(ctx)
        val n = f(m)
        if (n != m) definirProgressoSeries(ctx, n)
    }

    /**
     * O progresso de UMA série. Guarda só as que ainda estão no "último episódio" (até 200) mais esta: o arquivo não
     * cresce sem fim.
     */
    fun guardarProgressoSerie(ctx: Context, chave: String, p: ProgressoSerie) = mudarProgressoSeries(ctx) { m ->
        val abertas = ultimosEpisodios(ctx)
        m.filterKeys { it in abertas || it == chave } + (chave to p)
    }

    /**
     * Controle parental (ControleParental): canais e categorias bloqueados, e se está ligado. Arquivo, e não prefs: quem
     * grava são as Configurações (processo do launcher) e quem lê é o player (":player").
     */
    fun parental(ctx: Context): ControleParental.Regras {
        val f = File(pasta(ctx), "parental.json")
        val existe = f.exists()
        val texto = if (existe) StoredFile.read(f) else null
        val r = ControleParental.resolver(existe, texto != null, texto, parentalBoa)
        if (existe && ControleParental.deJsonOuNull(texto) != null) parentalBoa = r
        else if (existe) android.util.Log.w("PlayerArmazem", "parental.json existe mas não leu: protegendo (última regra boa ou modo fechado)")
        return r
    }
    // Última regra lida sem erro neste processo: se o arquivo estragar depois, vale ela e não "desligado".
    @Volatile private var parentalBoa: ControleParental.Regras? = null

    /**
     * As categorias de [grupos] que somem das telas (refatoração G, 04/12/2026: a mesma conta estava copiada em seis telas):
     * as escondidas à mão, as adultas não liberadas e as bloqueadas no controle parental (VodFiltro.ocultas). Lê arquivos:
     * fora da thread da tela. [regras] muda só para quem precisa de outra regra (IdadesTmdb, busca com modo infantil).
     */
    fun gruposOcultos(ctx: Context, grupos: Collection<String>, regras: ControleParental.Regras = parental(ctx)): Set<String> =
        VodFiltro.ocultas(grupos, gruposEscondidos(ctx), gruposLiberados(ctx), regras)
    // Grava o que receber: canal bloqueado pelo id antigo (URL) só sai pela migração (migrarIdsAntigos), que o troca pelo
    // id novo. Filtrar aqui soltava o bloqueio se alguém mexesse nas Configurações antes de o player abrir (revisão 10/11).
    fun definirParental(ctx: Context, r: ControleParental.Regras): Boolean {
        gravarArquivo(ctx, "parental.json", ControleParental.paraJson(r))
        return parental(ctx) == r   // confere lendo de volta: gravarArquivo não diz se falhou
    }

    /**
     * Muda as regras de AGORA: lê, aplica [f] e grava na mesma trava. A TV, o painel, a troca de perfil e a migração de ids
     * mexem no mesmo arquivo; quem gravava uma cópia lida antes desfazia o bloqueio ou o modo infantil que outro acabara de
     * ligar. Devolve como ficou, ou null se não gravou. [f] não pode chamar outra função com trava daqui.
     */
    @Synchronized
    fun mudarParental(ctx: Context, f: (ControleParental.Regras) -> ControleParental.Regras): ControleParental.Regras? = comTravaDeDados(ctx) {
        val antes = parental(ctx)
        val nova = f(antes)
        if (nova == antes || definirParental(ctx, nova)) nova else null
    }

    /**
     * Sites liberados no navegador do modo infantil ([br.paulo.tvlauncher.web.BrowserKids]). Arquivo, e não prefs (caça
     * 03/12/2026): o :browser grava ao liberar e as Configurações (processo do launcher) mostram e tiram. Sem o arquivo
     * ainda, vale a lista antiga das prefs "browser_kids" (versões de 02/12/2026); a primeira gravação passa para o arquivo.
     */
    fun kidsSites(ctx: Context): Set<String> {
        val arq = File(pasta(ctx), br.paulo.tvlauncher.web.BrowserKids.SITES_FILE)
        val texto = if (arq.exists()) lerArquivo(ctx, arq.name)
            else runCatching { ctx.getSharedPreferences("browser_kids", Context.MODE_PRIVATE).getString("sites", null) }.getOrNull()
        return br.paulo.tvlauncher.web.BrowserKids.parse(texto)
    }

    fun setKidsSites(ctx: Context, sites: Set<String>): Boolean {
        gravarArquivo(ctx, br.paulo.tvlauncher.web.BrowserKids.SITES_FILE, br.paulo.tvlauncher.web.BrowserKids.toJson(sites))
        return kidsSites(ctx) == sites   // confere lendo de volta: gravarArquivo não diz se falhou
    }

    /** A última categoria escolhida na lista (só o player usa: preferência basta). */
    fun categoria(ctx: Context): String? = prefs(ctx).getString("categoria", null)
    fun definirCategoria(ctx: Context, chave: String) = prefs(ctx).edit().putString("categoria", chave).apply()

    private fun lerArquivo(ctx: Context, nome: String): String? = StoredFile.read(File(pasta(ctx), nome))

    /**
     * Perfis de verdade (ideia 11): favoritos, posições, últimos episódios e interesses são do perfil ativo
     * ([PerfilDados]). Lê o arquivo do perfil se existir; senão o compartilhado de antes (nada some). O perfil é relido
     * do disco a cada chamada ([Perfil.chaveDados]): vale igual no processo do launcher e no ":player".
     */
    private fun lerDoPerfil(ctx: Context, base: String): String? {
        require(base in PerfilDados.ARQUIVOS_POR_PERFIL)
        val pasta = pasta(ctx)
        return lerArquivo(ctx, PerfilDados.nomeLeitura(base, PerfilDados.chaveAtiva(ctx)) { File(pasta, it).exists() })
    }

    /** Grava sempre no arquivo do perfil ativo; o compartilhado nunca é apagado nem sobrescrito por um perfil. */
    private fun gravarNoPerfil(ctx: Context, base: String, texto: String) {
        require(base in PerfilDados.ARQUIVOS_POR_PERFIL)
        gravarArquivo(ctx, PerfilDados.nomeEscrita(base, PerfilDados.chaveAtiva(ctx)), texto)
    }

    /** Escrita atômica: grava ao lado e troca o nome (TV desligada no meio deixa o arquivo antigo inteiro). */
    private fun gravarArquivo(ctx: Context, nome: String, texto: String) {
        // Quem grava aqui partiu do que leu: se a leitura falhou (ou o arquivo está estragado), ver [StoredFile].
        if (!StoredFile.mayReplace(File(pasta(ctx), nome))) { Log.w(TAG, "não gravou $nome: o que há lá não foi lido"); return }
        runCatching {
            // Nome temporário único: dois gravadores ao mesmo tempo (o player e a tela de Séries, ou dois salvar() do
            // fim do vídeo) escreviam no MESMO .tmp e o arquivo trocado podia sair misturado (JSON inválido = lista vazia).
            val tmp = File.createTempFile("$nome.", ".tmp", pasta(ctx))
            try {
                tmp.writeText(texto)
                if (!tmp.renameTo(File(pasta(ctx), nome))) throw java.io.IOException("renameTo falhou")
            } finally { tmp.delete() }
        }.onFailure { Log.w(TAG, "não gravou $nome: ${it.javaClass.simpleName}") }
    }

    // ---------------------------------------------------------------- uso

    /**
     * O último canal assistido. Arquivo (files/player/ultimo.json), e não preferência: quem grava é o player (":player") e
     * quem também lê é a HOME, para o "Continuar" do disco da TV; preferência ficaria velha no processo da HOME.
     */
    /** O último canal e o que passa nele (até 4 programas, gravados pelo player), para o destaque da HOME. */
    // guiaId (12/11/2026): a HOME consulta o guia em cache e mostra o programa de AGORA, mesmo horas depois de o player
    // ter gravado (os 4 programas gravados envelhecem). Vazio em ultimo.json antigo: a HOME procura o canal na lista.
    data class Ultimo(val id: String, val numero: Int, val nome: String, val programas: List<Programa> = emptyList(), val guiaId: String = "")

    // Arquivo, e não prefs: o player roda em outro processo (":player"), e prefs não se veem entre processos na hora.
    fun ultimo(ctx: Context): Ultimo? = runCatching {
        val o = JSONObject(File(File(ctx.filesDir, "player"), "ultimo.json").readText())
        val ps = o.optJSONArray("p")
        val programas = if (ps == null) emptyList() else (0 until minOf(ps.length(), 4)).mapNotNull { i ->
            ps.optJSONObject(i)?.let { Programa("", it.optLong("i"), it.optLong("f"), it.optText("t").takeSafe(80), it.optText("d").takeSafe(240)) }
        }
        Ultimo(o.getString("id"), o.optInt("numero"), o.optText("nome").takeSafe(60), programas, o.optText("g").take(120))
    }.getOrNull()

    // ---- saída do player (ilha "Voltar para o canal", 15/12/2026)
    // Fica FORA de files/player: a memória do "ultimoLiberado" da HOME olha os arquivos dessa pasta, e a marca muda
    // a cada saída. Arquivo (não prefs) porque quem grava é o processo ":player" e quem lê é a HOME.
    private fun arquivoSaida(ctx: Context) = File(ctx.filesDir, "player_saida.json")

    /** Marca que a pessoa saiu do canal [id] agora (a HOME oferece a volta por alguns minutos). */
    fun marcarSaida(ctx: Context, id: String, agora: Long = System.currentTimeMillis()) {
        val destino = arquivoSaida(ctx)
        val tmp = File.createTempFile("player_saida.", ".tmp", ctx.filesDir)
        try {
            tmp.writeText(JSONObject().put("id", id).put("em", agora).toString())
            if (!tmp.renameTo(destino)) destino.writeText(tmp.readText())
        } catch (e: Exception) {
            Log.w(TAG, "saida: ${e.javaClass.simpleName}")
        } finally { tmp.delete() }
    }

    /** Canal e instante da última saída do player, ou null. */
    fun saida(ctx: Context): Pair<String, Long>? = runCatching {
        val o = JSONObject(arquivoSaida(ctx).readText())
        o.getString("id").takeIf { it.isNotEmpty() }?.let { it to o.getLong("em") }
    }.getOrNull()

    fun limparSaida(ctx: Context) { arquivoSaida(ctx).delete() }

    fun ultimoCanal(ctx: Context): String? = ultimo(ctx)?.id ?: prefs(ctx).getString("ultimo", null)?.takeUnless(IdCanal::pareceUrl)

    /** Grava o canal (e os próximos programas, se o guia já carregou). Escrita atômica: grava ao lado e troca o nome. */
    fun definirUltimoCanal(ctx: Context, c: Canal, programas: List<Programa> = emptyList()) {
        val ps = org.json.JSONArray()
        programas.take(4).forEach { ps.put(JSONObject().put("i", it.inicio).put("f", it.fim).put("t", it.titulo.takeSafe(80)).put("d", it.descricao.takeSafe(240))) }
        gravarArquivo(ctx, "ultimo.json", JSONObject().put("id", c.id).put("numero", c.numero).put("nome", c.nome.takeSafe(60)).put("g", c.guiaId).put("p", ps).toString())
    }

    // ---------------------------------------------------------------- cifra (mesma receita do IaArmazem)

    fun cifrar(texto: String): Pair<String, String> {
        val s = br.paulo.tvlauncher.KeystoreAes.cifrar(APELIDO, texto.toByteArray(Charsets.UTF_8))
        return s.dadosB64 to s.ivB64
    }

    fun decifrar(dados: String, iv: String): String {
        return String(br.paulo.tvlauncher.KeystoreAes.decifrarB64(APELIDO, dados, iv), Charsets.UTF_8)
    }
}
