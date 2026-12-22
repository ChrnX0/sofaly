package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.screensaver.FotosProtetor
import java.io.File
import org.json.JSONObject

/**
 * Fotos do protetor vindas de uma pasta da rede (ideia 27, 14/11/2026): a pasta de um PC ou NAS (compartilhamento SMB)
 * ou do Nextcloud/WebDAV que já está em "Na rede". Antes só havia o envio manual pelo painel (FotosProtetor.kt).
 * Não é Google Fotos (decisão de 04/11/2026: exigiria conta e API do Google).
 *
 * Como funciona: em "Na rede", dentro de uma pasta com fotos, a linha "Usar estas fotos no protetor" grava a origem
 * (conta + caminho, SEM senha: a senha continua só no MidiaArmazem, cifrada). [sincronizar] copia até
 * [FotosProtetor.MAXIMO_FOTOS] fotos para uma pasta privada do launcher, já reduzidas para a tela (1920 px, JPEG 85,
 * ~300 KB cada), e apaga as que sumiram da pasta. O protetor mostra as cópias, então funciona mesmo com o PC desligado.
 * Sincroniza ao escolher a pasta e, depois, quando o protetor abre e a última cópia tem mais de [INTERVALO_MS].
 *
 * A origem fica num arquivo (não SharedPreferences): quem escolhe é o processo ":player" (tela Na rede) e quem lê é o
 * processo principal (protetor); SharedPreferences não é seguro entre processos.
 */
object FotosRede {
    private const val TAG = "TvLauncher.FotosRede"
    const val INTERVALO_MS = 6 * 60 * 60_000L
    private const val MAX_BYTES = 15 * 1024 * 1024   // o mesmo teto do envio pelo painel

    /** De onde vêm as fotos. [tipo] = um tipo de Pastas.TIPOS ou WEBDAV; [caminho] = id da pasta na listagem daquela conta. */
    data class Origem(val conta: String, val tipo: String, val caminho: String, val nome: String)

    val TIPOS_ACEITOS = Pastas.TIPOS + ContaMidia.WEBDAV   // SMB, FTP, FTPS, SFTP, NFS e WebDAV

    /** Cópias reduzidas: vão para o pen drive quando há um (ExternalStore.filesMover, Paulo 29/11/2026). */
    private fun interno(ctx: Context) = File(ctx.noBackupFilesDir, "fotos-rede")
    fun pasta(ctx: Context): File = br.paulo.tvlauncher.ExternalStore.filesMover(ctx, "fotos-rede", interno(ctx))
    private fun arquivoOrigem(ctx: Context) = File(ctx.noBackupFilesDir, "fotos-rede-origem.json")

    // ---------------------------------------------------------------- origem (só texto; testes em FotosRedeTest)

    fun paraJson(o: Origem, ultima: Long = 0L): String = JSONObject().put("conta", o.conta).put("tipo", o.tipo)
        .put("caminho", o.caminho).put("nome", o.nome).put("ultima", ultima).toString()

    fun deJson(t: String?): Pair<Origem, Long>? = runCatching {
        val j = JSONObject(t ?: return null)
        val o = Origem(j.getString("conta"), j.getString("tipo"), j.optText("caminho"), j.optText("nome"))
        if (o.conta.isEmpty() || o.tipo !in TIPOS_ACEITOS) null else o to j.optLong("ultima", 0L)
    }.getOrNull()

    fun origem(ctx: Context): Origem? {
        aCaminho.get()?.let { return it.origem }
        return deJson(runCatching { arquivoOrigem(ctx).readText() }.getOrNull())?.first
    }

    private fun ultima(ctx: Context): Long = deJson(runCatching { arquivoOrigem(ctx).readText() }.getOrNull())?.second ?: 0L

    /** Uma escolha deste processo que ainda está indo para o disco (null = parar de usar). */
    private class Escolha(val origem: Origem?)
    private val aCaminho = java.util.concurrent.atomic.AtomicReference<Escolha?>(null)

    /**
     * Gravar a escolha tem fsync (caça 03/12/2026: travava a tela Na rede no OK). Sai da thread da tela por uma fila de
     * uma thread só, que mantém a ordem: "usar" seguido de "parar" não pode chegar ao disco ao contrário. Até gravar,
     * [origem] responde com [aCaminho], então a linha redesenhada logo depois já mostra a escolha nova.
     */
    private val fila by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "fotos-rede-origem").apply { isDaemon = true } }
    }

    /**
     * Só para testes: espera as escolhas na fila chegarem ao disco. A fila e [aCaminho] são do object, que sobrevive de um
     * teste para o outro na mesma JVM; sem esperar, o teste seguinte via a escolha do anterior como "já em uso".
     */
    fun awaitPendingChoice() { fila.submit {}.get(10, java.util.concurrent.TimeUnit.SECONDS) }

    /** Escolhe a pasta (e copia as fotos na hora, fora da tela) ou, com null, para de usar e apaga as cópias. */
    fun escolher(ctx: Context, o: Origem?) {
        val app = ctx.applicationContext
        val e = Escolha(o)
        aCaminho.set(e)
        fila.execute {
            try {
                if (o == null) {
                    arquivoOrigem(app).delete()
                    Fundo.rodar { synchronized(this) { listOf(pasta(app), interno(app)).forEach { d -> d.listFiles()?.forEach { it.delete() } } } }
                } else {
                    // Troca atômica (caça 02/12/2026): writeText direto deixava o arquivo vazio com o disco cheio ou o
                    // processo morto no meio (a pasta escolhida sumia).
                    br.paulo.tvlauncher.player.PlayerCarga.gravarAtomico(arquivoOrigem(app), paraJson(o))
                    Fundo.rodar { sincronizar(app) }
                }
            } catch (ex: Exception) {
                Log.w(TAG, "escolher: ${ex.javaClass.simpleName}")
            } finally {
                aCaminho.compareAndSet(e, null)
            }
        }
    }

    /** O protetor abriu: se a cópia estiver velha, renova em segundo plano (as fotos novas entram no próximo protetor). */
    fun talvezSincronizar(ctx: Context, agora: Long = System.currentTimeMillis()) {
        if (precisa(origem(ctx) != null, ultima(ctx), agora)) Fundo.rodar { sincronizar(ctx.applicationContext) }
    }

    fun precisa(temOrigem: Boolean, ultima: Long, agora: Long): Boolean = temOrigem && (ClockAge.of(ultima, agora) >= INTERVALO_MS || agora < ultima)

    /** As cópias locais, para o protetor (junto das enviadas pelo painel). */
    fun listar(ctx: Context): List<File> =
        if (origem(ctx) == null) emptyList()
        else br.paulo.tvlauncher.ExternalStore.juntas(pasta(ctx), interno(ctx))
            .flatMap { d -> d.listFiles { f -> f.isFile && f.name.endsWith(".jpg") }.orEmpty().toList() }
            .distinctBy { it.name }.sortedBy { it.name }

    // ---------------------------------------------------------------- regras puras

    /** As fotos de uma listagem, por nome, no máximo [max]. */
    fun fotosDa(entradas: List<Upnp.Entrada>, max: Int = FotosProtetor.MAXIMO_FOTOS): List<Upnp.Entrada> =
        entradas.filter { !it.pasta && it.tipo == Upnp.Tipo.FOTO }.sortedBy { it.titulo.lowercase() }.take(max)

    /** Nome local estável para o arquivo remoto (o mesmo caminho dá o mesmo nome; nada de "/" nem ".."). */
    fun nomeLocal(caminho: String): String {
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(caminho.toByteArray(Charsets.UTF_8))
        return h.take(12).joinToString("") { "%02x".format(it) } + ".jpg"
    }

    /** O que baixar (remotos sem cópia) e o que apagar (cópias cujo remoto sumiu). */
    fun plano(remotos: List<String>, locais: Set<String>): Pair<List<String>, List<String>> {
        val porNome = remotos.associateBy { nomeLocal(it) }
        return remotos.filter { nomeLocal(it) !in locais } to locais.filter { it !in porNome }
    }

    // ---------------------------------------------------------------- cópia (rede: fora da thread da tela)

    /** Lista a pasta, baixa as fotos novas, apaga as que sumiram. Erro de rede: fica com as cópias de antes. */
    fun sincronizar(ctx: Context) = synchronized(this) {
        val o = origem(ctx) ?: return@synchronized
        val c = MidiaArmazem.conta(ctx, o.conta)
        if (c == null) { Log.i(TAG, "a conta da pasta foi removida: parando"); escolher(ctx, null); return@synchronized }
        val fotos = try {
            fotosDa(if (o.tipo == ContaMidia.WEBDAV) WebDav.listar(c, o.caminho) else Pastas.listar(c, o.caminho))
        } catch (e: Exception) { Log.w(TAG, "listar: ${e.safeSummary()}"); return@synchronized }
        val dir = pasta(ctx).apply { mkdirs() }
        val locais = dir.listFiles()?.map { it.name }?.toSet().orEmpty()
        val (baixar, apagar) = plano(fotos.map { it.id }, locais)
        apagar.forEach { File(dir, it).delete() }
        var ok = 0
        for (caminho in baixar) {
            if (origem(ctx) != o) return@synchronized   // trocaram a pasta no meio: a próxima cópia cuida
            try {
                val bytes = (if (o.tipo == ContaMidia.WEBDAV) baixarDav(c, caminho) else Pastas.lerTudo(c, caminho, MAX_BYTES)) ?: continue
                val bmp = reduzir(bytes) ?: continue
                // Nome único: o player (escolher) e o protetor (talvezSincronizar) podem copiar ao mesmo tempo, em
                // processos diferentes; com o mesmo .tmp um renomeava a foto pela metade do outro.
                val tmp = File(dir, ".baixando.${android.os.Process.myPid()}.${Thread.currentThread().id}.tmp")
                // compress() devolve false com o disco cheio e deixa o JPEG pela metade; a decodificação aceita o pedaço e
                // o plano achava que a foto já existia, então ela nunca vinha inteira (caça 02/12/2026, disco cheio).
                val gravou = runCatching { tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) } }.getOrDefault(false)
                bmp.recycle()
                if (!gravou || tmp.length() == 0L || !tmp.renameTo(File(dir, nomeLocal(caminho)))) { tmp.delete(); continue }
                ok++
            } catch (e: Throwable) { Log.w(TAG, "foto: ${e.safeSummary()}") }   // OutOfMemoryError incluso: pula essa foto
        }
        // Só grava a data se a pasta escolhida ainda é esta: senão a cópia longa trazia de volta a pasta antiga
        // (ou religava uma que a pessoa mandou parar).
        if (origem(ctx) == o) br.paulo.tvlauncher.player.PlayerCarga.gravarAtomico(arquivoOrigem(ctx), paraJson(o, System.currentTimeMillis()))
        Log.i(TAG, "pasta sincronizada: ${fotos.size} fotos, $ok novas, ${apagar.size} apagadas")
    }

    private fun baixarDav(c: ContaMidia, caminho: String): ByteArray? {
        val url = WebDav.urlTocar(c, caminho) ?: return null
        return Http.call(Http.Request(url, headers = WebDav.cabecalhoAuth(c), connectMs = 6000, readMs = 20000, userAgent = null,
            redirects = Http.Redirects.None)) { r ->   // a senha não segue redirecionamento
            // Passou do teto (pelo Content-Length ou lendo): null, sem guardar a foto pela metade.
            if (r.code !in 200..299 || r.contentLength > MAX_BYTES) null else r.bytes(MAX_BYTES, cut = false)
        }
    }

    /** Reduz para a tela (o mesmo cálculo do FotosProtetor) e gira pelo EXIF (lido de um arquivo temporário). */
    private fun reduzir(bytes: ByteArray): Bitmap? {
        val tmp = File.createTempFile("foto", ".bin")
        return try {
            tmp.writeBytes(bytes)
            FotosProtetor.carregar(tmp, 1920, 1080)
        } finally { tmp.delete() }
    }
}
