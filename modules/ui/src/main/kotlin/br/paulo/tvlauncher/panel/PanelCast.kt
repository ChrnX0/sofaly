package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.takeSafe
import android.content.Context
import br.paulo.tvlauncher.CastComandoReceiver
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastFailure
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.network.CastFiles
import br.paulo.tvlauncher.network.CastOutroProcesso
import br.paulo.tvlauncher.network.CastToTv
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.VideosProtetor
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Painel web: "Transmitir para outra TV" as fotos e vídeos que a pessoa mandou para o descanso.
 * Porquê: a foto ou o vídeo já está na TV (aba Fotos); mandar para a TV do quarto é um clique, sem baixar e subir de novo.
 * Para quê: o celular escolhe a TV de destino e o arquivo; o Chromecast busca o arquivo pela rede da casa (CastFiles).
 * Como: GET aparelhos (procura 3 s), POST enviar (de=foto|video, nome, aparelho), POST parar, GET estado. Só aparelhos achados
 * pela última procura podem ser alvo (o painel não manda para um endereço escolhido por quem chama). O caminho do arquivo vem da
 * lista do descanso pelo NOME (nunca um caminho). O resultado do envio aparece em "estado" (falha, tocando).
 * Liga com: CastToTv/CastFiles (envio), FotosProtetor/VideosProtetor (os arquivos), PainelArmazem (registro).
 */
internal object PanelCast {
    @Volatile private var ultimos: List<CastDevice> = emptyList()
    @Volatile private var ultimoEstado: String = ""
    /** A transmissão do "que toca agora" mora no :player: só então o estado vem de lá (consultar à toa subiria o processo). */
    @Volatile private var noPlayer = false

    fun rotear(app: Context, metodo: String, rota: String, consulta: Map<String, String>, ip: String): Pair<Int, JSONObject>? {
        val get = metodo == "GET"; val post = metodo == "POST"
        return when {
            get && rota == "aparelhos" -> aparelhos(app)
            get && rota == "agora" -> pedirAoPlayer(app, CastComandoReceiver.ACAO_CONSULTA)
            get && rota == "estado" -> 200 to estado(app)
            post && rota == "parar" -> { CastToTv.parar(); ultimoEstado = ""; if (noPlayer || CastOutroProcesso.playerVivo(app)) { pedirAoPlayer(app, CastComandoReceiver.ACAO_PARAR); noPlayer = false }; PainelArmazem.registrar(app, ip, "transmitir: parar", "ok"); 200 to JSONObject().put("ok", true) }
            post && rota == "enviar" -> enviar(app, consulta, ip)
            else -> null
        }
    }

    /** O estado das DUAS transmissões (principal e `:player`): vale a que está ativa; as duas nunca ficam ativas juntas ([CastOutroProcesso]). */
    private fun estado(app: Context): JSONObject {
        if (!CastToTv.transmitindo && (noPlayer || CastOutroProcesso.playerVivo(app))) {
            val r = pedirAoPlayer(app, CastComandoReceiver.ACAO_ESTADO)
            if (r.first == 200 && (r.second.optBoolean("transmitindo") || noPlayer)) { if (r.second.optBoolean("transmitindo")) noPlayer = true; return r.second }
            // O :player não respondeu (congelado ou morto) e era a ele que o painel mandou: diz que não sabe em vez de afirmar que parou.
            if (r.first != 200 && noPlayer) return JSONObject().put("transmitindo", JSONObject.NULL).put("destino", JSONObject.NULL).put("situacao", "desconhecido")
        }
        // Parada de fora (outro celular, o menu do player): o último estado guardado não pode seguir dizendo "tocando".
        val situacao = if (!CastToTv.transmitindo && ultimoEstado in setOf("tocando", "enviando")) "acabou" else ultimoEstado
        return JSONObject().put("transmitindo", CastToTv.transmitindo)
            .put("destino", CastToTv.destino?.takeIf { CastToTv.transmitindo }?.name ?: JSONObject.NULL)
            .put("situacao", situacao)
    }

    private fun aparelhos(app: Context): Pair<Int, JSONObject> {
        val feito = CountDownLatch(1)
        var achados: List<CastDevice> = emptyList()
        CastToTv.procurar(app) { achados = it; feito.countDown() }
        if (!feito.await(10, TimeUnit.SECONDS)) return 504 to JSONObject().put("erro", "a procura demorou demais")
        ultimos = achados
        return 200 to JSONObject().put("aparelhos", JSONArray().apply {
            achados.forEach { put(JSONObject().put("id", it.id).put("nome", it.name).put("modelo", it.model ?: JSONObject.NULL)) }
        })
    }

    private fun enviar(app: Context, q: Map<String, String>, ip: String): Pair<Int, JSONObject> {
        val destino = ultimos.firstOrNull { it.id == q["aparelho"] } ?: return 400 to JSONObject().put("erro", "procure as TVs de novo")
        val nome = q["nome"].orEmpty()
        if (q["de"] == "agora") {
            ultimoEstado = ""   // o "falhou" de um envio de arquivo anterior não vale para este
            // O que toca está no processo :player (canal ao vivo ou rádio): ele monta o plano e envia (CastAgora).
            val r = pedirAoPlayer(app, CastComandoReceiver.ACAO_ENVIAR) {
                putExtra("host", destino.host); putExtra("porta", destino.port); putExtra("id", destino.id)
                putExtra("nome", destino.name); putExtra("modelo", destino.model)
            }
            if (!r.second.has("erro")) noPlayer = true
            PainelArmazem.registrar(app, ip, "transmitir o que toca para ${destino.name.takeSafe(40)}", if (r.second.has("erro")) r.second.optText("erro") else "ok")
            return if (r.second.optText("erro") == "nada") 409 to JSONObject().put("erro", "nada está tocando para transmitir") else r
        }
        val arquivo = when (q["de"]) {
            "foto" -> FotosProtetor.listar(app).firstOrNull { it.name == nome }
            "video" -> VideosProtetor.listar(app).firstOrNull { it.name == nome }
            else -> null
        } ?: return 404 to JSONObject().put("erro", "esse arquivo não existe")
        val job = runCatching { CastFiles.paraJob(arquivo, arquivo.nameWithoutExtension) }.getOrNull()
            ?: return 409 to JSONObject().put("erro", "a TV está sem rede ou o formato não vale")
        ultimoEstado = "enviando"
        // CastToTv.enviar para a transmissão do :player: a partir daqui o estado é o deste processo. Com noPlayer ainda true, o fim ou a
        // falha deste envio saía como o estado velho do :player ("parada"), não como "falhou"/"acabou" (caça 10/12/2026).
        noPlayer = false
        var tocou = false   // se já tocou antes de falhar: queda no meio × não chegou a tocar (CastFailure)
        CastToTv.enviar(app, destino, job) { st, identidadeMudou ->
            if (st is CastSession.State.Playing) tocou = true
            ultimoEstado = when {
                st is CastSession.State.Playing -> "tocando"
                st is CastSession.State.Failed -> if (identidadeMudou) "identidade" else CastFailure.situacao(CastFailure.of(st.reason, tocou))
                st == CastSession.State.Ended || st == CastSession.State.Finished -> "acabou"
                else -> ultimoEstado
            }
        }
        PainelArmazem.registrar(app, ip, "transmitir ${q["de"]} ${nome.takeSafe(60)} para ${destino.name.takeSafe(40)}", "ok")
        return 200 to JSONObject().put("ok", true)
    }

    /** Manda o pedido ao `:player` (broadcast ordenado explícito) e espera a resposta em JSON por até 4 s. */
    private fun pedirAoPlayer(app: Context, acao: String, extras: android.content.Intent.() -> Unit = {}): Pair<Int, JSONObject> {
        val feito = CountDownLatch(1)
        var texto: String? = null
        val i = android.content.Intent(acao).setClassName(app.packageName, CastComandoReceiver::class.java.name).apply(extras)
        app.sendOrderedBroadcast(i, null, object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, r: android.content.Intent) { texto = resultData; feito.countDown() }
        }, android.os.Handler(android.os.Looper.getMainLooper()), android.app.Activity.RESULT_OK, null, null)
        if (!feito.await(4, TimeUnit.SECONDS)) return 504 to JSONObject().put("erro", "o player não respondeu")
        return 200 to (runCatching { JSONObject(texto.orEmpty().ifEmpty { "{}" }) }.getOrDefault(JSONObject()))
    }
}
