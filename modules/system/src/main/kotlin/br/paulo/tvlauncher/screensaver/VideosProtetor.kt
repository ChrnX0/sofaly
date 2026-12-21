package br.paulo.tvlauncher.screensaver

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import br.paulo.tvlauncher.ExternalStore
import java.io.File
import java.io.InputStream

/**
 * Vídeos do protetor de tela (02/12/2026, comparação com Aerial, Ambient mode da Samsung e Calm).
 *
 * Porquê: o protetor já passava fotos e vídeos, mas o painel só aceitava FOTO; vídeo só entrava por pasta da rede ou
 * pelas pastas da TV. Quem queria um vídeo seu no descanso tinha que ir até a TV.
 * Para quê: mandar um vídeo do computador ou do celular pelo painel e vê-lo rodando em laço atrás do relógio, sem som.
 * Como: mesma ideia de [FotosProtetor] (pasta PRIVADA do launcher, que vai para o pen drive quando há, nome validado,
 * arquivo gravado num temporário e conferido antes do nome final). Vídeo é grande: limite maior, confere o espaço
 * livre antes e confere o começo do arquivo (MP4/MOV ou WebM/MKV), já que não dá para "abrir como imagem". O
 * ProtetorTela junta esta pasta às fotos e ao resto; a troca de item continua a de [FotosProtetor.TROCA_MS].
 */
object VideosProtetor {
    const val LIMITE_BYTES = 600L * 1024 * 1024
    const val MAXIMO_VIDEOS = 30
    private const val FOLGA_BYTES = 300L * 1024 * 1024   // o que a TV precisa continuar tendo livre depois do envio
    private val EXTENSOES = setOf("mp4", "m4v", "mov", "webm", "mkv")

    private fun interno(ctx: Context) = File(ctx.filesDir, "videos-protetor")
    fun pasta(ctx: Context): File = ExternalStore.filesMover(ctx, "videos-protetor", interno(ctx))
    private fun pastas(ctx: Context): List<File> = ExternalStore.juntas(pasta(ctx), interno(ctx))

    /** Mesma regra dos nomes de foto (letras, números, espaço, . - _; nada de "/" ou ".."), com extensão de vídeo. */
    fun nomeValido(nome: String): Boolean =
        nome.length in 5..100 && Regex("""[\p{L}\p{N} ._-]+""").matches(nome) && !nome.startsWith(".") &&
            nome.substringAfterLast('.', "").lowercase() in EXTENSOES

    fun listar(ctx: Context): List<File> = pastas(ctx).flatMap { d -> d.listFiles { f -> f.isFile && nomeValido(f.name) }.orEmpty().toList() }
        .distinctBy { it.name }.sortedBy { it.name.lowercase() }

    fun apagar(ctx: Context, nome: String): Boolean =
        nomeValido(nome) && pastas(ctx).map { File(it, nome) }.filter { it.isFile }.map { it.delete() }.any { it }

    /**
     * O começo do arquivo parece ser do formato que a extensão diz? MP4/M4V/MOV: "ftyp" (ou um dos átomos antigos do
     * MOV) nos bytes 4 a 7. WebM/MKV: a assinatura EBML 1A 45 DF A3. Pura (VideosProtetorTest).
     */
    fun pareceVideo(nome: String, inicio: ByteArray): Boolean {
        if (inicio.size < 12) return false
        return when (nome.substringAfterLast('.', "").lowercase()) {
            "webm", "mkv" -> inicio[0] == 0x1A.toByte() && inicio[1] == 0x45.toByte() && inicio[2] == 0xDF.toByte() && inicio[3] == 0xA3.toByte()
            "mp4", "m4v", "mov" -> String(inicio, 4, 4, Charsets.ISO_8859_1) in setOf("ftyp", "moov", "mdat", "free", "wide", "skip")
            else -> false
        }
    }

    /** O espaço livre dá para [tamanho] e ainda sobra a folga? Pura. */
    fun cabe(livre: Long, tamanho: Long): Boolean = livre - tamanho >= FOLGA_BYTES

    /**
     * Recebe um vídeo do painel. Devolve null se deu certo, ou o motivo em português. Fora da thread da tela
     * (quem chama é a thread da conexão do painel).
     */
    fun receber(ctx: Context, nome: String, tamanho: Long, corpo: InputStream): String? {
        if (!nomeValido(nome)) return "nome inválido (use letras, números, espaço, . - _ e termine em .mp4, .webm, .mkv, .m4v ou .mov)"
        if (tamanho <= 0 || tamanho > LIMITE_BYTES) return "vídeo vazio ou maior que 600 MB"
        if (listar(ctx).size >= MAXIMO_VIDEOS) return "já tem $MAXIMO_VIDEOS vídeos; apague alguns antes"
        val dir = pasta(ctx).apply { mkdirs() }
        if (!cabe(dir.usableSpace, tamanho)) return "a TV não tem espaço livre para este vídeo"
        dir.listFiles { f -> f.name.startsWith(".envio") && f.name.endsWith(".tmp") &&
            ClockAge.of(f.lastModified()) > 3_600_000L }?.forEach { it.delete() }
        val tmp = File.createTempFile(".envio", ".tmp", dir)
        try {
            tmp.outputStream().use { saida -> corpo.copyTo(saida) }
            val inicio = ByteArray(12)
            val lidos = tmp.inputStream().use { it.read(inicio) }
            if (lidos < 12 || !pareceVideo(nome, inicio)) return "o arquivo não parece ser um vídeo desse formato"
            synchronized(this) {
                val todas = pastas(ctx)
                val destino = File(dir, FotosProtetor.nomeLivre(nome) { n -> todas.any { File(it, n).exists() } })
                if (!tmp.renameTo(destino)) return "não consegui gravar o vídeo na TV"
            }
            return null
        } finally { tmp.delete() }
    }
}
