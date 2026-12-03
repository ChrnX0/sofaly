package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.network.CastFiles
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

    fun rotear(app: Context, metodo: String, rota: String, consulta: Map<String, String>, ip: String): Pair<Int, JSONObject>? {
        val get = metodo == "GET"; val post = metodo == "POST"
        return when {
            get && rota == "aparelhos" -> aparelhos(app)
            get && rota == "estado" -> 200 to estado()
            post && rota == "parar" -> { CastToTv.parar(); ultimoEstado = ""; PainelArmazem.registrar(app, ip, "transmitir: parar", "ok"); 200 to JSONObject().put("ok", true) }
            post && rota == "enviar" -> enviar(app, consulta, ip)
            else -> null
        }
    }

    private fun estado() = JSONObject().put("transmitindo", CastToTv.transmitindo)
        .put("destino", CastToTv.destino?.takeIf { CastToTv.transmitindo }?.name ?: JSONObject.NULL)
        .put("situacao", ultimoEstado)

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
        val arquivo = when (q["de"]) {
            "foto" -> FotosProtetor.listar(app).firstOrNull { it.name == nome }
            "video" -> VideosProtetor.listar(app).firstOrNull { it.name == nome }
            else -> null
        } ?: return 404 to JSONObject().put("erro", "esse arquivo não existe")
        val job = CastFiles.paraJob(arquivo, arquivo.nameWithoutExtension)
            ?: return 409 to JSONObject().put("erro", "a TV está sem rede ou o formato não vale")
        ultimoEstado = "enviando"
        CastToTv.enviar(app, destino, job) { st, identidadeMudou ->
            ultimoEstado = when {
                st is CastSession.State.Playing -> "tocando"
                st is CastSession.State.Failed -> if (identidadeMudou) "identidade" else "falhou"
                st == CastSession.State.Ended || st == CastSession.State.Finished -> "acabou"
                else -> ultimoEstado
            }
        }
        PainelArmazem.registrar(app, ip, "transmitir ${q["de"]} ${nome.take(60)} para ${destino.name.take(40)}", "ok")
        return 200 to JSONObject().put("ok", true)
    }
}
