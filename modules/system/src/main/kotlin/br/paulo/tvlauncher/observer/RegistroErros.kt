package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.redactSecrets
import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.os.Build
import android.util.Log
import br.paulo.tvlauncher.ModoSeguro
import br.paulo.tvlauncher.VigiaAtualizacao
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro local de erros (05/11/2026, fila longa do brainstorm). Quando o launcher cai (exceção não tratada em
 * qualquer thread), grava a pilha num arquivo dentro da pasta do próprio app, ANTES do Android fechar o processo.
 * Assim dá para ver o que aconteceu sem PC, sem adb e sem serviço externo: a tela de Diagnóstico mostra a lista.
 *
 * Por que não basta o DropBox do Android (que o Diagnóstico já lê): ler o DropBox exige READ_LOGS, que o launcher
 * só ganha pelo shell embutido; e quem instala sem Device Owner/shell não teria nada. Este arquivo é nosso, sempre dá.
 *
 * Onde fica: filesDir/erros/erro-<data>.txt, no máximo [MAXIMO] arquivos (o mais velho sai). Nada sai da TV.
 */
object RegistroErros {
    private const val TAG = "TvLauncher.Erros"
    const val MAXIMO = 10
    private const val LIMITE_CHARS = 32_000   // uma pilha enorme (StackOverflow) não enche a pasta

    /** A mensagem do erro de mentira do adb (TESTE_ERRO): é por ela que ele não conta como queda (#2249). */
    const val MENSAGEM_TESTE = "teste do registro de erros (adb)"

    /** O arquivo gravado é o erro de teste? Puro (ErrosFiltradosTest). */
    fun deTeste(texto: String): Boolean = texto.lineSequence().any { it == "Erro: IllegalStateException: $MENSAGEM_TESTE" }

    fun pasta(ctx: Context) = File(ctx.filesDir, "erros")

    /**
     * Liga o registro no processo atual. Encadeia com o tratador que já existia (o do Android, que mostra "o app parou"
     * e fecha o processo): primeiro grava, depois deixa o Android seguir como sempre. Idempotente.
     */
    fun instalar(ctx: Context) {
        val app = ctx.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        if (anterior is Tratador) return
        Thread.setDefaultUncaughtExceptionHandler(Tratador(app, anterior))
    }

    private class Tratador(val app: Context, val anterior: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            // try/catch amplo de propósito: um erro aqui dentro não pode esconder o erro original.
            try { gravar(app, t.name, e) } catch (_: Throwable) {} // dentro do tratador de queda nada pode lançar de novo, senão perde-se a queda original
            // Atualização vigiada: conta a queda (2 em 10 min logo depois de atualizar = versão ruim).
            try { VigiaAtualizacao.aoCair(app, e) } catch (_: Throwable) {} // dentro do tratador de queda nada pode lançar de novo, senão perde-se a queda original
            // Modo de segurança da HOME (degrau 2): 3 quedas seguidas antes de a HOME firmar = HOME mínima.
            try { ModoSeguro.aoCair(app) } catch (_: Throwable) {} // dentro do tratador de queda nada pode lançar de novo, senão perde-se a queda original
            anterior?.uncaughtException(t, e)
        }
    }

    /** Também serve para erros tratados que vale guardar (ex.: um recurso que falhou mas não derrubou o app). */
    fun gravar(ctx: Context, thread: String, e: Throwable) {
        val versao = try {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            @Suppress("DEPRECATION")
            "${pi.versionName} (${if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()})"
        } catch (_: Exception) { "?" }
        val agora = System.currentTimeMillis()
        val texto = montarTexto(agora, versao, "Android ${Build.VERSION.RELEASE} · ${Build.MODEL}", thread, e,
            runCatching { ScreenTrail.texto() }.getOrDefault(""))
        val dir = pasta(ctx)
        dir.mkdirs()
        File(dir, nomeArquivo(agora)).writeText(texto)
        podar(dir, MAXIMO)
        Log.e(TAG, "erro gravado em ${dir.path}: ${e.safeSummary()}")
    }

    /**
     * Grava um texto já montado (no formato de [montarTexto]) com o horário [quando] no nome: o mesmo horário dá o mesmo
     * arquivo, então gravar duas vezes a mesma saída (PlayerExits nos dois processos) só sobrescreve.
     */
    fun gravarTexto(ctx: Context, quando: Long, texto: String) {
        val dir = pasta(ctx)
        dir.mkdirs()
        val f = File(dir, nomeArquivo(quando))
        f.writeText(texto.redactSecrets())
        // A data do arquivo é a da saída, não a da gravação: a [Entrada.quando] (as 24 h do relatório de compatibilidade)
        // sai dela, e na primeira leitura (3 dias para trás) uma saída de anteontem contava como de agora.
        f.setLastModified(quando)
        podar(dir, MAXIMO)
    }

    /** Texto do arquivo: cabeçalho legível e a pilha completa (com as causas). Separado para o teste unitário. */
    fun montarTexto(quando: Long, versao: String, aparelho: String, thread: String, e: Throwable, telas: String = ""): String {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val pilha = sw.toString().redactSecrets().let { if (it.length > LIMITE_CHARS) it.take(LIMITE_CHARS) + "\n… (cortado)" else it }
        return buildString {
            append("Quando: ").append(SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(quando))).append('\n')
            append("Versão do launcher: ").append(versao).append('\n')
            append("Aparelho: ").append(aparelho).append('\n')
            append("Thread: ").append(thread).append('\n')
            if (telas.isNotBlank()) append("Telas: ").append(telas).append('\n')   // ScreenTrail: o que veio antes da queda
            append("Erro: ").append(resumo(e)).append("\n\n")
            append(pilha)
        }
    }

    /** "NullPointerException: mensagem" da causa mais funda (é a que costuma dizer o que houve). */
    fun resumo(e: Throwable): String {
        var raiz = e
        var voltas = 0
        while (raiz.cause != null && raiz.cause !== raiz && voltas++ < 20) raiz = raiz.cause!!
        val msg = raiz.message?.redactSecrets()?.lineSequence()?.firstOrNull()?.take(160)
        return raiz.javaClass.simpleName + (if (msg.isNullOrBlank()) "" else ": $msg")
    }

    // Nome com a data em ordem (ano primeiro): ordenar pelo nome = ordenar pelo tempo. O milissegundo evita colisão.
    fun nomeArquivo(quando: Long) = "erro-" + SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(quando)) + ".txt"

    /** Apaga os mais antigos até sobrarem [maximo]. */
    fun podar(dir: File, maximo: Int) {
        val todos = dir.listFiles { f -> f.name.startsWith("erro-") && f.name.endsWith(".txt") }?.sortedBy { it.name } ?: return
        todos.dropLast(maximo).forEach { it.delete() }
    }

    class Entrada(val arquivo: File, val quando: Long, val resumo: String, val texto: String) {
        /** O erro foi gravado por esta versão ([codigo] = versionCode)? */
        fun daVersao(codigo: Long) = daVersao(texto, codigo)
        /** Erro de mentira do adb, para provar que o registro e o envio funcionam. */
        val teste: Boolean get() = deTeste(texto)
        /** Conta como queda da versão (compatibilidade, Relatar)? Teste não; saída do :player por memória ou sinal também não (PlayerExitRules). */
        val queda: Boolean get() = !teste && PlayerExitRules.contaComoQueda(resumo)
    }

    /**
     * Pelo cabeçalho do arquivo ("Versão do launcher: 1.0 (460575)"). O relatório de compatibilidade e o "Relatar um
     * problema" só contam erros da versão instalada: uma queda da versão anterior, já corrigida, fazia o Chromecast
     * aparecer como "estável: falhou" (visto na Sala, 17/11/2026). Puro (RegistroErrosTest).
     */
    fun daVersao(texto: String, codigo: Long): Boolean =
        texto.lineSequence().firstOrNull { it.startsWith("Versão do launcher: ") }?.trim()?.endsWith("($codigo)") == true

    /** Os erros gravados, do mais recente para o mais antigo. */
    fun listar(ctx: Context): List<Entrada> {
        val arquivos = pasta(ctx).listFiles { f -> f.name.startsWith("erro-") && f.name.endsWith(".txt") } ?: return emptyList()
        return arquivos.sortedByDescending { it.name }.mapNotNull { f ->
            try {
                val t = f.readText().redactSecrets()   // arquivo de versão antiga ainda traz a URL inteira
                val resumo = t.lineSequence().firstOrNull { it.startsWith("Erro: ") }?.removePrefix("Erro: ") ?: "?"
                Entrada(f, f.lastModified(), resumo, t)
            } catch (_: Exception) { null }
        }
    }

    fun apagarTodos(ctx: Context) { pasta(ctx).listFiles()?.forEach { it.delete() } }
}
