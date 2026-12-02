package br.paulo.tvlauncher.web

/**
 * Relatório do navegador para provar um site na TV sem olhar a tela (02/12/2026).
 *
 * Porquê: a Revisão conferia sites de referência (bbc, archive.org, youtube.com/tv, pluto, netflix) só por foto; sem número
 * ninguém sabe se "ficou em branco" foi erro de rede, DRM negado ou página lenta.
 * Para quê: `EXTRAS --es o browser_estado` devolve uma linha com o que aconteceu (carregou? em quantos ms? erro? vídeo achado?
 * DRM pedido e concedido? tela cheia entrou/saiu? quantas abas? memória), e a Revisão cola a linha no relatório.
 * Como: a BrowserActivity (processo :browser) avisa cada evento aqui e grava [line] em `browser-estado.txt` no cacheDir;
 * o comando do adb lê o arquivo (o mesmo caminho do `live_estado`). Lógica pura, sem Android, testada na JVM.
 */
class BrowserReport {
    private var url = ""
    private var title = ""
    private var startedAt = 0L
    private var finishedAt = 0L
    private var progress = 0
    private var mainError = ""
    private var httpError = ""
    private var drmGranted = 0
    private var drmDenied = 0
    private var fullscreenIn = 0
    private var fullscreenOut = 0
    private var videoKinds = emptyMap<String, Int>()
    private var tabs = 1

    fun pageStarted(url: String, now: Long) {
        this.url = url; title = ""; startedAt = now; finishedAt = 0L; progress = 0; mainError = ""; httpError = ""
        videoKinds = emptyMap()
    }

    fun pageFinished(url: String, title: String, now: Long) { this.url = url; this.title = title; finishedAt = now; progress = 100 }
    fun progress(p: Int) { progress = p.coerceIn(0, 100) }

    /** Erro de rede/SSL do quadro principal; erros de imagem ou script de fora não contam. */
    fun networkError(code: Int, description: String, mainFrame: Boolean) { if (mainFrame) mainError = "$code ${description.trim()}".trim() }
    fun httpError(status: Int, mainFrame: Boolean) { if (mainFrame && status >= 400) httpError = status.toString() }

    fun drm(granted: Boolean) { if (granted) drmGranted++ else drmDenied++ }
    fun fullscreen(entered: Boolean) { if (entered) fullscreenIn++ else fullscreenOut++ }
    fun tabs(n: Int) { tabs = n }

    fun videos(urls: List<String>) {
        videoKinds = urls.mapNotNull { VideoSniffer.kindOf(it)?.name }.groupingBy { it }.eachCount()
    }

    /** Uma linha `chave=valor`, estável para o teste e para quem lê no adb. [pssKb] < 0 = sem medida. */
    fun line(now: Long, pssKb: Long = -1): String {
        val estado = when {
            mainError.isNotEmpty() -> "erro"
            httpError.isNotEmpty() -> "http"
            finishedAt > 0 -> "pronto"
            startedAt > 0 -> "carregando"
            else -> "parado"
        }
        val ms = when { finishedAt > 0 -> finishedAt - startedAt; startedAt > 0 -> now - startedAt; else -> 0L }
        val v = if (videoKinds.isEmpty()) "0" else videoKinds.entries.sortedBy { it.key }.joinToString("+") { "${it.value}${it.key}" }
        return listOf(
            "estado=$estado", "url=${url.ifEmpty { "-" }}", "titulo=${title.replace('\n', ' ').take(60).ifEmpty { "-" }}",
            "ms=$ms", "progresso=$progress", "erro=${mainError.ifEmpty { "-" }}", "http=${httpError.ifEmpty { "-" }}",
            "videos=$v", "drm=$drmGranted/$drmDenied", "telaCheia=$fullscreenIn/$fullscreenOut", "abas=$tabs",
            "pssMb=${if (pssKb < 0) "-" else (pssKb / 1024).toString()}", "em=$now",
        ).joinToString(" ")
    }

    companion object { const val ARQUIVO = "browser-estado.txt" }
}
