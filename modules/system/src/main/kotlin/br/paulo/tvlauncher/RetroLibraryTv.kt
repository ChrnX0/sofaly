package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Environment
import br.paulo.tvlauncher.panel.PastaArquivos
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.player.MidiaArmazem
import java.io.File

/**
 * Lado Android da biblioteca retrô ([RetroLibrary] tem a lógica). Lê os volumes pelo NOSSO shell (uid 2000), igual à
 * aba Arquivos: funciona também no build da Play, que não tem "acesso a todos os arquivos". Sem shell pareado a
 * biblioteca fica vazia e a tela explica (nada é copiado para a memória da TV, que é pequena).
 *
 * Guarda a última leitura num arquivo do cache (abrir a tela Jogos não espera o pen drive) e a "última vez" de cada
 * jogo nas prefs "jogos" (vai no backup completo junto com as escolhas dos apps).
 */
object RetroLibraryTv {
    private const val CACHE = "retro-library.txt"
    private const val PREFS = "jogos"
    private const val CHAVE_ULTIMA = "retro_ultima"

    /** Extensões procuradas (as de [RetroLibrary.Console] + genéricas + imagens de capa da própria pessoa). */
    private fun padroes(): List<String> =
        (RetroLibrary.Console.values().flatMap { it.extensoes } + RetroLibrary.GENERICAS + listOf("png", "jpg", "jpeg"))
            .distinct()

    /** `find` em cada volume de /storage (menos o "self"), só com as extensões que interessam, sem a pasta Android. */
    fun comandoBusca(): String {
        val nomes = padroes().joinToString(" -o ") { "-iname '*.$it'" }
        return "for v in /storage/*; do case \"\$v\" in */self) continue;; esac; " +
            "find \"\$v\" -path '*/Android' -prune -o -type f \\( $nomes \\) -print 2>/dev/null; done"
    }

    /**
     * Começo do aviso que o shell põe na frente da saída quando o comando passa do prazo (`ServidorShizuku.resultado`,
     * no `:adb`, que este módulo não enxerga: por isso o texto é repetido aqui; `RetroLibraryTvTest` fixa os dois).
     */
    const val AVISO_CORTADA = "[saída cortada"

    /**
     * Lê os volumes agora (bloqueia até ~40 s; chamar fora da thread da tela). Null = sem shell, ou a busca não
     * terminou no prazo (pen lento ou muito cheio) e já há uma leitura guardada: um pedaço de lista não pode
     * substituir a lista inteira, os jogos que ficaram para trás sumiriam das prateleiras sem aviso. Sem leitura
     * guardada, o pedaço serve (melhor alguns jogos que nenhum), sem a última linha, que pode ter vindo pela metade,
     * e sem gravar no cache (a próxima abertura tenta a lista inteira de novo).
     */
    fun ler(ctx: Context): List<RetroLibrary.Jogo>? {
        val saida = TvShell.run(ctx, comandoBusca(), 40_000) ?: return null
        if (saida.startsWith(AVISO_CORTADA)) {
            if (guardada(ctx).isNotEmpty()) return null
            return RetroLibrary.montar(saida.trimEnd().substringBeforeLast('\n', ""))
        }
        try { File(ctx.cacheDir, CACHE).writeText(saida) } catch (_: Exception) {} // cache é só aceleração; sem ele a lista é montada de novo
        return RetroLibrary.montar(saida)
    }

    /** A última leitura guardada (instantâneo para abrir a tela). */
    fun guardada(ctx: Context): List<RetroLibrary.Jogo> = try {
        RetroLibrary.montar(File(ctx.cacheDir, CACHE).readText())
    } catch (_: Exception) { emptyList() }

    fun ultimaVez(ctx: Context): Map<String, Long> = try {
        val o = org.json.JSONObject(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHAVE_ULTIMA, "{}")!!)
        o.keys().asSequence().associateWith { o.getLong(it) }
    } catch (_: Exception) { emptyMap() }

    private fun marcarJogado(ctx: Context, caminho: String) {
        val m = (ultimaVez(ctx) + (caminho to System.currentTimeMillis())).entries
            .sortedByDescending { it.value }.take(50).associate { it.key to it.value }   // só os 50 mais recentes
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CHAVE_ULTIMA, org.json.JSONObject(m as Map<*, *>).toString()).apply()
    }

    enum class Resultado { ABRIU, SEM_NUCLEO, FALHOU, CANCELADO }

    /** Intervalo entre as perguntas "quanto já foi?" da cópia (os testes baixam isto). */
    @Volatile var passoMs: Long = 1000

    /** Sem nenhum byte novo por tantas perguntas seguidas, a cópia é dada como travada (pen puxado, shell caído). */
    private const val PERGUNTAS_PARADO = 30

    /**
     * Copia [origem] para [destino] e, se for um `.cue`, também cada arquivo que ele cita (na mesma pasta relativa).
     * Cada arquivo copia em segundo plano no shell e passa por temporário ([RetroLibrary.comandoIniciar]); a TV pergunta
     * o andamento a cada [passoMs] e chama [progresso] (0..100, pelos bytes de todos os arquivos juntos). [cancelado]
     * é perguntado no mesmo ritmo: true para o `cp` e apaga o temporário. Não há prazo fixo: o tamanho do jogo não
     * importa, só a cópia parada ([PERGUNTAS_PARADO]) é abandonada. False se qualquer parte falhar ou for cancelada.
     */
    fun copiarComAcompanhantes(
        ctx: Context, origem: String, destino: String,
        progresso: (Int) -> Unit = {}, cancelado: () -> Boolean = { false },
    ): Boolean {
        val extras = if (origem.endsWith(".cue", ignoreCase = true)) {
            val texto = TvShell.run(ctx, "cat ${RetroLibrary.aspas(origem)}", 10_000) ?: return false
            RetroLibrary.arquivosDoCue(texto).also { if (it.isEmpty()) return false }   // cue sem FILE não é disco
        } else emptyList()
        val pastaOrigem = origem.substringBeforeLast('/')
        val pastaDestino = destino.substringBeforeLast('/')
        val pares = listOf(origem to destino) + extras.map { "$pastaOrigem/$it" to "$pastaDestino/$it" }
        val tamanhos = RetroLibrary.lerTamanhos(TvShell.run(ctx, RetroLibrary.comandoTamanhos(pares.map { it.first }), 10_000))
        if (tamanhos.size != pares.size) return false   // algum arquivo citado não existe
        val total = tamanhos.sum()
        var feito = 0L
        for ((i, par) in pares.withIndex()) {
            val ok = copiarUm(ctx, par.first, par.second, tamanhos[i], cancelado) { parte ->
                progresso(RetroLibrary.percentual(feito + parte, total))
            }
            if (!ok) return false
            feito += tamanhos[i]
        }
        progresso(100)
        return true
    }

    private fun copiarUm(
        ctx: Context, origem: String, destino: String, total: Long,
        cancelado: () -> Boolean, parcial: (Long) -> Unit,
    ): Boolean {
        val ja = TvShell.run(ctx, RetroLibrary.comandoExistente(destino), 10_000)?.trim()?.toLongOrNull() ?: return false
        if (ja == total) { parcial(total); return true }   // já copiado antes
        if (TvShell.run(ctx, RetroLibrary.comandoIniciar(origem, destino), 15_000)?.contains("ok") != true) return false
        fun parar(): Boolean { TvShell.run(ctx, RetroLibrary.comandoCancelar(destino), 10_000); return false }
        var parado = 0; var ultimo = -1L; var semResposta = 0
        while (true) {
            try { Thread.sleep(passoMs) } catch (_: InterruptedException) { return parar() }
            if (cancelado()) return parar()
            val e = RetroLibrary.lerEstado(TvShell.run(ctx, RetroLibrary.comandoEstado(destino), 10_000))
            if (e == null) { if (++semResposta >= 3) return parar(); continue }
            semResposta = 0
            parcial(e.copiado)
            if (!e.rodando) break
            if (e.copiado == ultimo) { if (++parado >= PERGUNTAS_PARADO) return parar() } else { parado = 0; ultimo = e.copiado }
        }
        return TvShell.run(ctx, RetroLibrary.comandoFinalizar(origem, destino), 10_000)?.contains("ok") == true
    }

    /**
     * Abre [jogo] no RetroArch. Caminho 2 (escolha do dono): copia o jogo para a pasta do próprio RetroArch NO MESMO
     * pen drive (o RetroArch da Play só lê a pasta dele) e abre com ROM + o primeiro núcleo do console que ele tem
     * instalado. Sem núcleo nenhum: abre o RetroArch para a pessoa baixar (o download é dele, pela Play).
     * Bloqueia até a cópia acabar (com [progresso] e [cancelado], ver [copiarComAcompanhantes]): chamar fora da thread da tela.
     * Não verificado na TV até o teste da Sala (21/11/2026); o caminho 1 (abrir direto do pen drive) entra aqui se o
     * teste mostrar que o RetroArch aceita.
     */
    fun abrir(
        ctx: Context, jogo: RetroLibrary.Jogo,
        progresso: (Int) -> Unit = {}, cancelado: () -> Boolean = { false },
    ): Resultado {
        val rede = RetroLibrary.lerRede(jogo.caminho)
        val destinoLocal = if (rede == null) RetroLibrary.destinoNoEmulador(jogo.caminho) ?: return Resultado.FALHOU else null
        // Pasta dos núcleos e módulos instalados (mudam a cada atualização do RetroArch: perguntar sempre).
        val info = try { ctx.packageManager.getApplicationInfo(RetroLibrary.RETROARCH, 0) }
            catch (_: Exception) { return Resultado.FALHOU }
        val nucleo = RetroLibrary.nucleoInstalado(jogo.console, info.splitNames?.toList().orEmpty())
        if (nucleo == null) {
            val i = ctx.packageManager.getLaunchIntentForPackage(RetroLibrary.RETROARCH)
                ?: ctx.packageManager.getLeanbackLaunchIntentForPackage(RetroLibrary.RETROARCH)
            try { i?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: Exception) { android.util.Log.w("RetroLibraryTv", "não abriu a tela: ${e::class.java.simpleName}") }
            return Resultado.SEM_NUCLEO
        }
        val destino: String
        if (rede != null) {
            // Jogo de pasta da rede: baixa da conta (só agora a rede é tocada) e entrega na pasta do RetroArch.
            val conta = MidiaArmazem.contas(ctx).firstOrNull { it.id == rede.contaId && it.tipo in RetroLibraryRede.TIPOS }
                ?: return Resultado.FALHOU
            val baixado: String? = try {
                Pastas.abrir(conta).use { baixarParaEmulador(ctx, it, rede.relativo, volumesDoApp(ctx), progresso, cancelado) }
            } catch (_: Exception) { null }
            destino = baixado ?: return if (cancelado()) Resultado.CANCELADO else Resultado.FALHOU
        } else {
            destino = destinoLocal!!
            if (!copiarComAcompanhantes(ctx, jogo.caminho, destino, progresso, cancelado))
                return if (cancelado()) Resultado.CANCELADO else Resultado.FALHOU
        }
        val i = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(RetroLibrary.RETROARCH, RetroLibrary.RETROARCH_ATIVIDADE)
            for ((k, v) in RetroLibrary.extrasRetroArch(destino, nucleo, info.nativeLibraryDir)) putExtra(k, v)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        return try { ctx.startActivity(i); marcarJogado(ctx, jogo.caminho); Resultado.ABRIU }
            catch (_: Exception) { Resultado.FALHOU }
    }

    // ---------------------------------------------------------------- jogo de pasta da rede

    /** Folga que o volume precisa ter além do jogo (o resto da vida do RetroArch e do app também grava ali). */
    private const val FOLGA = 50L * 1024 * 1024

    /**
     * Um volume onde o app pode gravar (`getExternalFilesDirs`): a pasta do app nele ([pasta], onde o download fica
     * até o shell mover), a raiz do volume no shell ([raiz], ex.: `/storage/1234-ABCD`), se é removível (pen) e quanto sobra.
     */
    class Volume(val pasta: File, val raiz: String, val removivel: Boolean, val livre: Long)

    private fun volumesDoApp(ctx: Context): List<Volume> = ctx.getExternalFilesDirs(null).filterNotNull().mapNotNull {
        val raiz = RetroLibrary.raizDoVolume(it.path) ?: return@mapNotNull null
        Volume(it, raiz, runCatching { Environment.isExternalStorageRemovable(it) }.getOrDefault(false), it.usableSpace)
    }

    private fun juntar(pasta: String, nome: String) = if (pasta.isEmpty()) nome else "$pasta/$nome"

    /** Lê até 64 KB do começo de [rel] (um `.cue` é um texto pequeno). */
    private fun lerComeco(pasta: PastaArquivos, rel: String): String = pasta.ler(rel, 0).use { e ->
        val b = ByteArray(65536); var n = 0
        while (n < b.size) { val r = e.read(b, n, b.size - n); if (r < 0) break; n += r }
        String(b, 0, n, Charsets.UTF_8)
    }

    /** Grava [rel] em [destino] aos poucos, avisando os bytes feitos. False se cancelou, falhou ou veio com outro tamanho. */
    private fun baixar(pasta: PastaArquivos, rel: String, destino: File, tamanho: Long, cancelado: () -> Boolean, parcial: (Long) -> Unit): Boolean =
        try {
            pasta.ler(rel, 0).use { entrada ->
                destino.outputStream().use { saida ->
                    val buf = ByteArray(64 * 1024); var n = 0L
                    while (true) {
                        if (cancelado()) return false
                        val lido = entrada.read(buf)
                        if (lido < 0) break
                        saida.write(buf, 0, lido); n += lido
                        parcial(n)
                    }
                    n == tamanho
                }
            }
        } catch (_: Exception) { false }

    /**
     * Baixa o jogo [relativo] (e, num `.cue`, cada arquivo que ele cita) de [pasta] para a pasta do RetroArch, no mesmo
     * volume (de preferência o pen drive, que tem espaço; a memória da TV é pequena). Cada arquivo baixa para um
     * temporário do app (`rede-tmp`, apagado no fim, em erro ou ao cancelar) e o shell só dá o nome final com o tamanho
     * conferido ([RetroLibrary.comandoMoverDoApp]): corte no meio nunca deixa jogo pela metade com o nome do jogo.
     * Já baixado antes (mesmo tamanho): não baixa de novo. Devolve o caminho do arquivo principal, ou null se falhou
     * (sem espaço, conta fora do ar, arquivo citado faltando) ou foi cancelado. Bloqueia: chamar fora da thread da tela.
     */
    fun baixarParaEmulador(
        ctx: Context, pasta: PastaArquivos, relativo: String, volumes: List<Volume>,
        progresso: (Int) -> Unit = {}, cancelado: () -> Boolean = { false },
    ): String? {
        val dirConta = relativo.substringBeforeLast('/', "")
        val principal = relativo.substringAfterLast('/')
        val partes = try {
            if (principal.endsWith(".cue", ignoreCase = true)) {
                val extras = RetroLibrary.arquivosDoCue(lerComeco(pasta, relativo))
                if (extras.isEmpty()) return null   // cue sem FILE não é disco
                listOf(principal) + extras
            } else listOf(principal)
        } catch (_: Exception) { return null }
        val tamanhos = try { partes.map { pasta.tamanho(juntar(dirConta, it)) } } catch (_: Exception) { return null }
        if (tamanhos.any { it <= 0 }) return null   // algum arquivo citado não existe
        val total = tamanhos.sum()
        val ordem = volumes.sortedByDescending { it.removivel }   // pen primeiro: a memória da TV é pequena
        val destinoDe = ordem.associateWith { RetroLibrary.destinoNoEmulador(it.raiz + "/x")!!.substringBeforeLast('/') }
        for ((v, d) in destinoDe) {   // já está lá de uma vez anterior?
            if (partes.indices.all { i -> TvShell.run(ctx, RetroLibrary.comandoExistente("$d/${partes[i]}"), 10_000)?.trim()?.toLongOrNull() == tamanhos[i] }) {
                progresso(100); return "$d/$principal"
            }
        }
        val volume = ordem.firstOrNull { it.livre >= total + FOLGA } ?: return null
        val d = destinoDe[volume]!!
        val tmp = File(volume.pasta, "rede-tmp")
        tmp.deleteRecursively()
        try {
            var feito = 0L
            for ((i, parte) in partes.withIndex()) {
                val arq = File(tmp, parte + RetroLibrary.SUFIXO_TEMP)
                arq.parentFile?.mkdirs()
                val base = feito
                if (!baixar(pasta, juntar(dirConta, parte), arq, tamanhos[i], cancelado) { progresso(RetroLibrary.percentual(base + it, total)) }) return null
                if (TvShell.run(ctx, RetroLibrary.comandoMoverDoApp(arq.path, "$d/$parte", tamanhos[i]), 120_000)?.contains("ok") != true) return null
                feito += tamanhos[i]
            }
            progresso(100)
            return "$d/$principal"
        } finally { tmp.deleteRecursively() }
    }
}
