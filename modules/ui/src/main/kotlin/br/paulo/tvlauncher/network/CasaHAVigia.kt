package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.DeviceName
import br.paulo.tvlauncher.TvNotice
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import br.paulo.tvlauncher.Gatilhos
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.family.RecadoImagem
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import org.json.JSONObject

// Vigia do Home Assistant (fase 5 da refatoração G, 09/12/2026): o tique que publica o estado da TV (sensor.tv_<nome>)
// e vigia campainha, pessoa e alarme saiu de CasaHA.kt para cá, como extensões do mesmo objeto, sem mudar comportamento.
// A hora da campainha (campainhaEm, marcarCampainha, aoTocarCampainha) continua no objeto: é estado que outros leem.

// ---------------------------------------------------------------- vigia: estado da TV e campainha

private val vigiaUi by lazy { Handler(Looper.getMainLooper()) }
@Volatile private var vigiaRodando = false
private var vigiaUltimoPublicado = ""
private var vigiaUltimoEnvio = 0L
// Uma volta por vez, numa thread só: com o Home Assistant lento (até 15 s por pedido) as voltas não se empilham.
private val vigiaTrabalho = java.util.concurrent.Executors.newSingleThreadExecutor()
private val vigiaOcupado = java.util.concurrent.atomic.AtomicBoolean(false)

private val vigiaTique = object : Runnable {
    override fun run() {
        val c = vigiaContexto ?: return
        if (!vigiaRodando) return
        // Volta anterior ainda rodando: pula esta (a próxima vem no próximo tique).
        if (vigiaOcupado.compareAndSet(false, true)) vigiaTrabalho.execute {
            try { CasaHA.vigiar(c) } catch (_: Exception) {} finally { vigiaOcupado.set(false) } // vigia periódico: a próxima rodada tenta de novo, o finally libera o ocupado
        }
        // Campainha a cada 3 s só com a tela acesa: apagada, o aviso nem aparece (AvisoTv descarta), basta 30 s.
        val telaAcesa = c.getSystemService(PowerManager::class.java)?.isInteractive != false
        // Com a casa configurada e a tela acesa, 5 s: o sensor da TV avisa "pausou" a tempo de a luz acender. Cada volta
        // só lê as sessões de mídia da própria TV; o POST ao Home Assistant sai só quando algo muda (publicarEstado).
        vigiaUi.postDelayed(this, when {
            !telaAcesa -> 30_000L
            HouseAlerts.Tipo.entries.any { CasaHA.avisoAtivo(c, it) } -> 3_000L
            CasaHA.configurado(c) -> 5_000L
            else -> 30_000L
        })
    }
}
@Volatile private var vigiaContexto: Context? = null

/** Chamado quando o serviço de acessibilidade conecta (processo vivo o tempo todo). */
fun CasaHA.iniciar(ctx: Context) {
    vigiaContexto = ctx.applicationContext
    if (vigiaRodando) return
    vigiaRodando = true; vigiaUi.post(vigiaTique)
}

private fun CasaHA.vigiar(ctx: Context) {
    if (!configurado(ctx)) return
    try { publicarEstado(ctx) } catch (_: Exception) {} // publicar o estado é periódico; o próximo ciclo repete
    for (tipo in HouseAlerts.Tipo.entries) {
        // Interruptor desligado: nem pergunta ao Home Assistant, e zera a borda para o próximo "ligar" não disparar por estado velho.
        if (!avisoAtivo(ctx, tipo)) { vigiaBordas[tipo]?.disparou(""); continue }
        val estado = try { JSONObject(String(pedir(ctx, "GET", "/api/states/${entidadeDoAviso(ctx, tipo)}"))).optText("state") } catch (e: Exception) { continue }
        val borda = vigiaBordas.getOrPut(tipo) { HouseAlerts.Borda(tipo.estadoDisparo) }
        if (borda.disparou(estado)) {   // o estado já ficou guardado antes de buscar a foto
            if (tipo == HouseAlerts.Tipo.CAMPAINHA) tocouCampainha(ctx) else dispararSeguranca(ctx, tipo)
        }
    }
}

private val vigiaBordas = java.util.concurrent.ConcurrentHashMap<HouseAlerts.Tipo, HouseAlerts.Borda>()

/** Pessoa desconhecida e alarme: foto da câmera (se houver) por cima do que passa, com som e prioridade que atravessa o Não perturbe. */
private fun CasaHA.dispararSeguranca(ctx: Context, tipo: HouseAlerts.Tipo) {
    val camera = texto(ctx, CHAVE_CAMERA)
    val foto = if (camera.isEmpty()) null else try { fotoCamera(ctx, camera) } catch (e: Exception) { null }
    val (titulo, texto) = when (tipo) {
        HouseAlerts.Tipo.PESSOA -> ctx.getString(R.string.casa_aviso_pessoa) to ctx.getString(R.string.casa_aviso_pessoa_det)
        else -> ctx.getString(R.string.casa_aviso_alarme) to ctx.getString(R.string.casa_aviso_alarme_det)
    }
    TvNotice.show(ctx, titulo, texto, 30, sound = true, keepIfScreenOff = false,
        image = foto?.let { RecadoImagem.decodificar(it) }, priority = NaoPerturbe.Tipo.SEGURANCA)
}

private fun CasaHA.tocouCampainha(ctx: Context) {
    marcarCampainha(ctx)
    runCatching { aoTocarCampainha?.invoke() }
    Gatilhos.disparar(ctx, Gatilhos.Evento.CAMPAINHA)   // elevação 10.6
    val camera = texto(ctx, CHAVE_CAMERA)
    val foto = if (camera.isEmpty()) null else try { fotoCamera(ctx, camera) } catch (e: Exception) { null }
    TvNotice.show(ctx, ctx.getString(R.string.casa_campainha), ctx.getString(R.string.casa_alguem_porta), 30, sound = true, keepIfScreenOff = false,
        image = foto?.let { RecadoImagem.decodificar(it) }, priority = NaoPerturbe.Tipo.CAMPAINHA)
}

/** Publica sensor.tv_<nome> no Home Assistant quando muda, e de novo a cada 5 min (o HA esquece ao reiniciar). */
fun CasaHA.publicarEstado(ctx: Context) {
    val ligada = ctx.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    val app = JanelaNaFrente.pacote ?: ""
    val nome = DeviceName.or(ctx, "Sala")
    val atributos = JSONObject().put("friendly_name", "TV $nome").put("app", app).put("icon", "mdi:television")
    // Mídia (11/11/2026): "pausou o filme, acende a luz baixa" e "me avisa quando acabar" viram automações do HA.
    val midia = try { TocandoAgoraTv.json(ctx) } catch (e: Exception) { JSONObject().put("ligado", false) }
    atributosMidia(midia, atributos)
    val corpo = JSONObject().put("state", if (ligada) "ligada" else "dormindo").put("attributes", atributos).toString()
    if (corpo == vigiaUltimoPublicado && ClockAge.of(vigiaUltimoEnvio) < 5 * 60_000) return
    pedir(ctx, "POST", "/api/states/${idDaTv(nome)}", corpo)
    vigiaUltimoPublicado = corpo; vigiaUltimoEnvio = System.currentTimeMillis()
}
