package br.paulo.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import br.paulo.tvlauncher.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import br.paulo.tvlauncher.image.Images

/**
 * A lista de apps da HOME guardada em disco (Brainstorm 26/11/2026, item 27).
 *
 * Por quê: na abertura a frio (TV ligou, launcher reiniciou) a HOME só desenhava os apps depois de carregar o ícone e o
 * banner de TODOS (PackageManager + desenho de cada um): o cache era só em memória e morria com o processo. Como: a cada
 * volta à HOME que mudou algo, grava nome, ícone redondo e o ícone da cruz já pronto de cada app; na abertura a frio a
 * HOME desenha com eles na hora e troca pelo carregamento de verdade quando ele termina. A chave de cada app (caminho do
 * APK + atividade + pacote de ícones) vai junto: app atualizado não reaproveita o ícone velho.
 *
 * Fica no cacheDir (o Android pode apagar; a HOME só perde a pressa). Formato 2 (30/11/2026): indice.json + um PNG por
 * app com o nome do pacote (<pacote>.i.png, ícone; <pacote>.c.png, cruz). Antes (formato 1) cada mudança na lista, até o
 * uso de um app numa hora nova, regravava TODOS os PNG numa pasta nova (~40 apps x 2 PNG a cada volta do YouTube, na
 * mesma hora em que a HOME anima a volta). Agora só grava o PNG do desenho que mudou ([escritos]) e o índice.
 */
object AppsEmDisco {
    /** Sobe quando o formato muda: índice de outra versão é ignorado. */
    const val FORMATO = 2

    data class Registro(
        val pacote: String, val nome: String, val chave: String, val categoria: Int,
        /** Ícone do pacote de ícones (ou trocado à mão): a cruz o redesenha por cima do banner. */
        val doPacote: Boolean,
        /** Último uso (ms), para a 1ª ordem já sair igual à de depois. */
        val uso: Long,
    )

    class Lido(val registro: Registro, val icone: Bitmap, val cruz: Bitmap?)

    // ------------------------------------------------------------ puro (AppsEmDiscoTest)

    /** O índice em texto. [estilo] = estilo dos ícones da cruz quando foram desenhados; [versao] = versão do app. */
    fun indice(lista: List<Registro>, estilo: String, versao: Int, densidade: Float, comCruz: Set<String> = emptySet()): String = JSONObject()
        .put("formato", FORMATO).put("versao", versao).put("estilo", estilo).put("densidade", densidade.toDouble())
        .put("apps", JSONArray().apply {
            lista.forEach { r ->
                put(JSONObject().put("p", r.pacote).put("n", r.nome).put("k", r.chave).put("c", r.categoria)
                    .put("ip", r.doPacote).put("u", r.uso).put("cz", r.pacote in comCruz))
            }
        }).toString()

    class Indice(val estilo: String, val apps: List<Registro>, val comCruz: Set<String> = emptySet())

    /** Nome do PNG de um app: o pacote (só letras, números, ponto e _) + .i (ícone) ou .c (cruz). Puro. */
    fun arquivo(pacote: String, cruz: Boolean): String =
        pacote.replace(Regex("[^A-Za-z0-9._]"), "_") + if (cruz) ".c.png" else ".i.png"

    /**
     * Lê o índice. Null quando não serve: outro formato, outra versão do app (o desenho pode ter mudado) ou outra
     * densidade de tela (ícone do tamanho errado).
     */
    fun lerIndice(texto: String?, versao: Int, densidade: Float): Indice? = runCatching {
        val o = JSONObject(texto ?: return null)
        if (o.optInt("formato") != FORMATO || o.optInt("versao") != versao) return null
        if (Math.abs(o.optDouble("densidade") - densidade) > 0.001) return null
        val a = o.getJSONArray("apps")
        val cruz = HashSet<String>()
        Indice(o.getString("estilo"), (0 until a.length()).map { i ->
            a.getJSONObject(i).let {
                if (it.optBoolean("cz")) cruz += it.getString("p")
                Registro(it.getString("p"), it.getString("n"), it.getString("k"), it.optInt("c", -1), it.optBoolean("ip"), it.optLong("u"))
            }
        }, cruz)
    }.getOrNull()

    /** Precisa gravar de novo? Só quando a lista, a ordem de uso ou os desenhos mudaram (não a cada volta à HOME). */
    fun assinatura(lista: List<Registro>, estilo: String, comCruz: Set<String>): String =
        estilo + "\n" + lista.joinToString("\n") { "${it.pacote}|${it.chave}|${it.nome}|${it.doPacote}|${it.uso / 3_600_000L}|${it.pacote in comCruz}" }

    // ------------------------------------------------------------ disco

    private fun pasta(ctx: Context) = File(ctx.cacheDir, "home-apps")

    /**
     * PNG -> o Bitmap que está nele, neste processo (referência fraca: não segura a memória). O mesmo Bitmap = o mesmo PNG: não grava de
     * novo. Preenchido ao ler (a HOME a frio desenha com os bitmaps lidos) e ao gravar.
     */
    private val escritos = java.util.concurrent.ConcurrentHashMap<String, java.lang.ref.WeakReference<Bitmap>>()

    fun ler(ctx: Context): Pair<String, List<Lido>>? = runCatching {
        val dir = pasta(ctx)
        val f = File(dir, "indice.json")
        if (!f.isFile) return null
        val ind = lerIndice(f.readText(), BuildConfig.VERSION_CODE, ctx.resources.displayMetrics.density) ?: return null
        val lidos = ind.apps.mapNotNull { r ->
            val nomeI = arquivo(r.pacote, false)
            val ic = Images.decodeFile("home/AppsEmDisco", File(dir, nomeI).path) ?: return@mapNotNull null
            escritos[nomeI] = java.lang.ref.WeakReference(ic)
            val cz = if (r.pacote in ind.comCruz) {
                val nomeC = arquivo(r.pacote, true)
                Images.decodeFile("home/AppsEmDisco", File(dir, nomeC).path)?.also { escritos[nomeC] = java.lang.ref.WeakReference(it) }
            } else null
            Lido(r, ic, cz)
        }
        ind.estilo to lidos
    }.getOrNull()

    /**
     * Grava o índice e só os PNG cujo desenho mudou (ou que faltam). Cada PNG vai para um .tmp e é trocado de uma vez,
     * e o índice vai por último: uma queda no meio deixa no máximo o desenho novo de um app no lugar do velho.
     * PNG de app que saiu da lista é apagado. Devolve false se algo falhou (quem chama tenta de novo na próxima vez).
     */
    fun gravar(ctx: Context, estilo: String, itens: List<Triple<Registro, Drawable, Bitmap?>>): Boolean {
        val dir = pasta(ctx)
        return runCatching {
            File(ctx.cacheDir, "home-apps.novo").deleteRecursively(); File(ctx.cacheDir, "home-apps.velho").deleteRecursively()
            dir.mkdirs()
            val usados = HashSet<String>()
            val comCruz = HashSet<String>()
            // Antes do 1º PNG trocado, o índice velho sai: se a gravação cair no meio, não sobra índice dizendo um estilo
            // (BANNER) em cima de PNGs de outro (REDONDO). Sem índice, a HOME a frio só monta do zero, uma vez.
            val arqIndice = File(dir, "indice.json")
            val antesDeTrocar = { if (arqIndice.exists()) arqIndice.delete() }
            for ((r, icone, cruz) in itens) {
                val b = bitmapDe(icone)
                guardarPng(dir, arquivo(r.pacote, false), b, antesDeTrocar).also { usados += it }
                cruz?.takeIf { !it.isRecycled }?.let { guardarPng(dir, arquivo(r.pacote, true), it, antesDeTrocar); usados += arquivo(r.pacote, true); comCruz += r.pacote }
            }
            val tmp = File(dir, "indice.json.tmp")
            tmp.writeText(indice(itens.map { it.first }, estilo, BuildConfig.VERSION_CODE, ctx.resources.displayMetrics.density, comCruz))
            if (!tmp.renameTo(arqIndice)) error("não deu para trocar o índice")
            dir.listFiles()?.forEach { f ->
                if (f.name != "indice.json" && f.name !in usados) { f.delete(); escritos.remove(f.name) }
            }
        }.isSuccess
    }

    /** Grava [b] em [nome] só se o PNG não existe ou guarda outro desenho. Devolve [nome]. */
    private fun guardarPng(dir: File, nome: String, b: Bitmap, antesDeTrocar: () -> Unit): String {
        val f = File(dir, nome)
        if (f.isFile && escritos[nome]?.get() === b) return nome
        trocarArquivo(dir, nome, { png(b, it) }, antesDeTrocar)
        escritos[nome] = java.lang.ref.WeakReference(b)
        return nome
    }

    /**
     * Grava [nome] por um .tmp e troca de uma vez. Disco cheio: o compress devolve false e deixa um PNG cortado; ele não
     * pode virar o arquivo de verdade nem entrar em [escritos] (o atalho de identidade pularia o arquivo para sempre).
     * [antesDeTrocar] só roda quando o .tmp ficou bom, logo antes da troca. Falhou: o arquivo velho fica e lança erro.
     * Lógica pura (sem Bitmap), testada no AppsEmDiscoTest, que roda em todo build.
     */
    fun trocarArquivo(dir: File, nome: String, escrever: (File) -> Boolean, antesDeTrocar: () -> Unit) {
        val f = File(dir, nome)
        val tmp = File(dir, "$nome.tmp")
        if (!runCatching { escrever(tmp) }.getOrDefault(false) || tmp.length() <= 0L) { tmp.delete(); error("não deu para gravar $nome") }
        antesDeTrocar()
        if (!tmp.renameTo(f)) { tmp.delete(); error("não deu para trocar $nome") }
    }

    private fun png(b: Bitmap, f: File): Boolean = runCatching { FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)

    private fun bitmapDe(d: Drawable): Bitmap {
        (d as? BitmapDrawable)?.bitmap?.takeIf { !it.isRecycled }?.let { return it }
        val l = d.intrinsicWidth.takeIf { it > 0 } ?: 192
        val a = d.intrinsicHeight.takeIf { it > 0 } ?: 192
        return Images.create("home/AppsEmDisco", l, a, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, l, a); d.draw(Canvas(it)) }
    }
}
