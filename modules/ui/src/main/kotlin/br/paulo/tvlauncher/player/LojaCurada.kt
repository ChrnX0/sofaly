package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.GitHubFiles
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.screensaver.PluginCatalog
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject

/**
 * Loja curada (10/11/2026, ideia G; li no Projectivy e no FLauncher, que listam apps "de confiança" para TV). Uma lista
 * FIXA, escrita aqui no código, de apps abertos que publicam o APK no GitHub Releases. Nada de busca livre: o painel só
 * oferece estes, e o launcher baixa direto do Release oficial de cada projeto.
 *
 * Como confere que o APK é de quem diz ser:
 *  1. só baixa de `github.com/<repo>` da lista, por HTTPS (verificação de TLS normal, nunca desligada);
 *  2. lê o APK baixado e tira o SHA-256 do certificado de quem assinou;
 *  3. na PRIMEIRA instalação de cada app da lista, guarda pacote + assinatura ("confiar no primeiro uso"); daí em diante,
 *     um APK com outro pacote ou outra assinatura é recusado. O próprio Android também recusa atualizar com outra chave.
 *
 * Não verificado: as assinaturas de cada projeto não estão fixadas no código porque a nuvem onde isto foi escrito não
 * alcança o GitHub desses repositórios; os nomes dos arquivos dos Releases também não foram conferidos (o [escolherApk]
 * aceita os padrões mais comuns: armeabi-v7a, universal, ou um APK só). A TV é 32 bits: APK só arm64 é recusado.
 */
object LojaCurada {
    private const val TAG = "TvLauncher.Loja"
    private const val PREFS = "loja_curada"
    const val LIMITE = 300L shl 20   // 300 MB

    class Item(val id: String, val nome: String, val repo: String, val descricao: String)

    val CATALOGO = listOf(
        Item("smarttube", "SmartTube", "yuliskov/SmartTube", "YouTube para TV, sem anúncios"),
        Item("jellyfin", "Jellyfin", "jellyfin/jellyfin-androidtv", "Cliente do servidor de mídia Jellyfin"),
        Item("justplayer", "Just Player", "moneytoo/Player", "Player de vídeo leve (ExoPlayer)"),
        Item("newpipe", "NewPipe", "TeamNewPipe/NewPipe", "YouTube e outros, sem conta"),
        // Card Jogos (14/11/2026): jogar os jogos do PC na TV. Não verifiquei os nomes dos APKs da release (escolherApk
        // procura pela ABI no nome); a Play Store também tem o Moonlight (com.limelight).
        Item("moonlight", "Moonlight", "moonlight-stream/moonlight-android", "Jogar os jogos do PC na TV"),
        // Xbox na TV (15/11/2026, dono: "xbox tb"): XStreaming, código aberto, joga do Xbox de casa e do Xbox Cloud.
        // Só no GitHub (não está na Play Store). Pacote com.xstreaming (li no build.gradle do projeto).
        Item("xstreaming", "XStreaming", "Geocld/XStreaming", "Jogar do Xbox e do Xbox Cloud na TV"),
    ) + PluginCatalog.itensLoja()   // plugins de fundo e pacotes de ícones (18/11/2026), também na vitrine da TV

    /** Ideia 69: até quantos repositórios a pessoa pode somar à lista fixa. */
    const val MAX_REPOS = 20
    private const val PREFIXO_EXTRA = "gh:"

    // ---------------------------------------------------------------- puro

    /**
     * Ideia 69: "dono/nome" a partir do que a pessoa colou ("dono/nome", "github.com/dono/nome",
     * "https://github.com/dono/nome/releases" ...). Null = não é um repositório do GitHub. Só github.com: o download
     * continua preso a `github.com/<repo>/releases/download/` e ao HTTPS normal.
     */
    fun repoDeEndereco(texto: String): String? {
        var t = texto.trim().removeSuffix("/")
        t = t.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        if (t.startsWith("github.com/", true)) t = t.substring("github.com/".length)
        else if (t.contains("://") || t.contains('.') && t.substringBefore('/').contains('.')) return null
        val partes = t.split('/')
        if (partes.size < 2) return null
        val dono = partes[0]; val nome = partes[1].removeSuffix(".git")
        if (!Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})").matches(dono)) return null
        if (!Regex("[A-Za-z0-9._-]{1,100}").matches(nome) || nome == "." || nome == "..") return null
        return "$dono/$nome"
    }

    /** As arquiteturas do aparelho viram os apelidos que aparecem em nome de APK. */
    private fun apelidos(abi: String): List<String> = when (abi) {
        "armeabi-v7a" -> listOf("armeabi-v7a", "armeabi_v7a", "armv7", "arm32", "-arm.", "_arm.")
        "arm64-v8a" -> listOf("arm64-v8a", "arm64_v8a", "arm64", "aarch64")
        "x86_64" -> listOf("x86_64", "x64", "amd64")
        "x86" -> listOf("x86", "i686")
        else -> listOf(abi)
    }

    /**
     * Qual arquivo do Release instalar. Ideia 69: segue as arquiteturas DO APARELHO, na ordem dele
     * (`Build.SUPPORTED_ABIS`: numa TV 32 bits só armeabi-v7a; numa 64 bits arm64 primeiro). Depois o universal; se só
     * existe UM .apk e ele não cita arquitetura que o aparelho não roda, esse. Ignora .apk de debug. Null = nenhum serve.
     */
    fun escolherApk(nomes: List<String>, abis: List<String> = listOf("armeabi-v7a", "armeabi")): String? {
        val apks = nomes.filter { it.endsWith(".apk", ignoreCase = true) && !it.contains("debug", ignoreCase = true) }
        fun cita(n: String, abi: String) = apelidos(abi).any { n.contains(it, true) }
        // x86 também casa com x86_64: confere a mais específica antes.
        fun arqDe(n: String) = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").firstOrNull { cita(n, it) }
        for (abi in abis) apks.firstOrNull { arqDe(it) == abi }?.let { return it }
        apks.firstOrNull { it.contains("universal", true) }?.let { return it }
        return apks.filter { n -> arqDe(n).let { it == null || it in abis } }.singleOrNull()
    }

    /** O que a pessoa somou, guardado como JSON: lista de "dono/nome", sem repetidos, até [MAX_REPOS]. Puro. */
    fun lerRepos(json: String?): List<String> = runCatching {
        val a = JSONArray(json ?: "[]")
        (0 until a.length()).mapNotNull { repoDeEndereco(a.optText(it)) }.distinct().take(MAX_REPOS)
    }.getOrDefault(emptyList())

    /** O item de um repositório somado: id "gh:dono/nome", nome = o do repositório. */
    fun itemExtra(repo: String) = Item(PREFIXO_EXTRA + repo, repo.substringAfter('/'), repo, "")

    /** Confere o APK baixado contra o que foi guardado na 1ª instalação. Null = pode; senão, o motivo. Puro. */
    fun conferir(pacote: String, assinaturas: Set<String>, guardado: Pair<String, Set<String>>?): String? {
        if (assinaturas.isEmpty()) return "APK sem assinatura legível"
        if (guardado == null) return null   // primeira vez: confiar e guardar
        if (guardado.first != pacote) return "o pacote mudou (${guardado.first} -> $pacote)"
        if (guardado.second != assinaturas) return "a assinatura mudou: não é de quem publicou antes"
        return null
    }

    fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // ---------------------------------------------------------------- na TV

    private val ocupada = AtomicBoolean(false)

    /** Lista para o painel: nome, descrição e o que foi guardado (se já instalou). */
    fun json(ctx: Context): JSONArray = JSONArray().apply {
        itens(ctx).forEach { i ->
            val g = guardado(ctx, i.id)
            put(JSONObject().put("id", i.id).put("nome", i.nome).put("descricao", i.descricao).put("repo", i.repo)
                .put("pacote", g?.first ?: JSONObject.NULL).put("instalado", g?.first?.let { instalado(ctx, it) } ?: false)
                .put("extra", i.id.startsWith(PREFIXO_EXTRA)))
        }
    }

    /** A lista fixa e, depois, os repositórios que a pessoa somou (ideia 69). */
    fun itens(ctx: Context): List<Item> = CATALOGO + repos(ctx).filter { r -> CATALOGO.none { it.repo.equals(r, true) } }.map(::itemExtra)

    fun repos(ctx: Context): List<String> = lerRepos(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("repos_extras", null))

    /** Um app da seção "Loja curada" da TV (PluginsActivity): [extra] = repositório que a pessoa somou, dá para tirar. */
    class NaTv(val item: Item, val instalado: Boolean, val extra: Boolean)

    /** Os itens da loja sem os plugins, que a TV já mostra na vitrine própria. Pura. */
    fun semPlugins(itens: List<Item>, plugins: List<Item> = PluginCatalog.itensLoja()): List<Item> {
        val ids = plugins.map { it.id }.toSet()
        return itens.filter { it.id !in ids }
    }

    /** O que a TV mostra (21/12/2026; antes a loja só existia no painel). Pergunta ao PackageManager: fora da thread da tela. */
    fun naTv(ctx: Context): List<NaTv> = semPlugins(itens(ctx)).map { i ->
        NaTv(i, pacoteGuardado(ctx, i.id)?.let { instalado(ctx, it) } ?: false, i.id.startsWith(PREFIXO_EXTRA))
    }

    /** Soma ou tira um repositório. Erro em texto, ou null se deu certo. Tirar não apaga a assinatura guardada.
     * Uma troca por vez: a tela da TV e o painel mexem na mesma lista. */
    @Synchronized
    fun definirRepo(ctx: Context, texto: String, remover: Boolean): String? {
        val repo = repoDeEndereco(texto) ?: return "endereço inválido: use dono/nome ou o link do GitHub"
        val atual = repos(ctx)
        val nova = if (remover) atual.filterNot { it.equals(repo, true) }
            else { if (atual.size >= MAX_REPOS) return "já há $MAX_REPOS repositórios"; (atual + repo).distinctBy { it.lowercase() } }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("repos_extras", JSONArray(nova).toString()).apply()
        return null
    }

    /** O pacote que a 1ª instalação de [id] guardou (vitrine de plugins: saber se já está instalado), ou null. */
    fun pacoteGuardado(ctx: Context, id: String): String? = guardado(ctx, id)?.first

    private fun instalado(ctx: Context, pacote: String) = try { ctx.packageManager.getPackageInfo(pacote, 0); true } catch (e: Exception) { false }

    private fun guardado(ctx: Context, id: String): Pair<String, Set<String>>? {
        val o = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(id, null) ?: return null
        return try {
            val j = JSONObject(o); val a = j.getJSONArray("assinaturas")
            j.getString("pacote") to (0 until a.length()).map { a.getString(it) }.toSet()
        } catch (e: Exception) { null }
    }

    private fun guardar(ctx: Context, id: String, pacote: String, ass: Set<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(id, JSONObject().put("pacote", pacote).put("assinaturas", JSONArray(ass.toList())).toString()).apply()
    }

    /**
     * O endereço do APK é de um Release do próprio [repo]? No GitHub "Dono/App" e "dono/app" são o mesmo projeto, e a
     * resposta traz a grafia do dono: comparando letra por letra, quem digitou em minúsculas não instalava nunca.
     */
    fun doProjeto(url: String, repo: String): Boolean =
        url.startsWith("https://github.com/$repo/releases/download/", ignoreCase = true)

    /** Baixa e instala o item [id]. Bloqueia (minutos): fora da thread da tela. Devolve um texto para o painel. */
    fun instalar(ctx: Context, id: String): String {
        val item = itens(ctx).firstOrNull { it.id == id } ?: return "erro: app fora da lista"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "erro: precisa do Android 9"
        if (!ocupada.compareAndSet(false, true)) return "erro: já tem uma instalação em andamento"
        // O arquivo temporário é criado DENTRO do try: se falhar (disco cheio), o finally ainda solta o "ocupada".
        // Antes ficava fora, e uma falha aqui deixava a loja presa em "já tem uma instalação em andamento" até reiniciar.
        var criado: File? = null
        try {
            val tmp = File.createTempFile("loja", ".apk", ctx.cacheDir).also { criado = it }
            val rel = JSONObject(GitHubFiles.text("https://api.github.com/repos/${item.repo}/releases/latest", readMs = 60_000))
            val assets = rel.optJSONArray("assets") ?: JSONArray()
            val nomes = (0 until assets.length()).map { assets.getJSONObject(it).optText("name") }
            val nome = escolherApk(nomes, Build.SUPPORTED_ABIS.toList()) ?: return "erro: o Release ${rel.optText("tag_name")} não tem APK para esta TV"
            val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.first { it.optText("name") == nome }
            val url = asset.optText("browser_download_url")
            if (!doProjeto(url, item.repo)) return "erro: endereço do APK fora do projeto"
            if (asset.optLong("size") > LIMITE) return "erro: APK maior que 300 MB"
            GitHubFiles.download(url, tmp, readMs = 60_000, maxBytes = LIMITE)
            @Suppress("DEPRECATION")
            val info = ctx.packageManager.getPackageArchiveInfo(tmp.path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return "erro: o arquivo baixado não é um APK válido"
            val ass = info.signingInfo?.apkContentsSigners?.map { sha256(it.toByteArray()) }?.toSet() ?: emptySet()
            conferir(info.packageName, ass, guardado(ctx, item.id))?.let { return "erro: $it" }
            // Pelo mesmo caminho do painel (PainelApps.instalar): dono, shell próprio ou a regra da versão da Play.
            val r = tmp.inputStream().use { PainelApps.instalar(ctx, it, tmp.length()) }
            if (r.motivo != null) return "erro: ${r.motivo}"
            guardar(ctx, item.id, info.packageName, ass)
            Log.i(TAG, "${item.nome} ${r.versao} instalado (${info.packageName})")
            return "instalado: ${item.nome} ${r.versao ?: ""}".trim()
        } catch (e: Exception) {
            Log.w(TAG, "instalar $id falhou: ${e.safeSummary()}")
            return "erro: ${br.paulo.tvlauncher.ErroMotivo.fraseEmPt(e)}"
        } finally {
            criado?.delete(); ocupada.set(false)
        }
    }
}
