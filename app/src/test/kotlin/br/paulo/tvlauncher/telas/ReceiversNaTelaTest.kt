package br.paulo.tvlauncher.telas

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Intent
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Disco e rede na thread da tela fora das telas (caça de ANR, 15/12/2026): receptores do manifesto (boot, versão nova,
 * hora mudou, alarmes), os serviços (teclas, notificações, dono) e o trabalho que o MCP e o catálogo da IA põem na fila
 * da tela. Na TV tudo isso divide a thread com a HOME: um onReceive que lê arquivo trava a tecla de quem está vendo, e
 * passou de ~10 s, é ANR. Mesmo vigia das telas ([VigiaDisco]), mesma regra: só o que está em PERMITIDOS, com o motivo.
 * Cada caso roda o onReceive/onCreate na thread da tela e depois esvazia a fila dela (o que ele mandou para depois).
 * Exceção do caso (ambiente de teste sem o serviço do sistema) não reprova: entra no relato e o vigia segue.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ReceiversNaTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); Extras.prefs(app).edit().clear().commit() }

    private class Caso(val nome: String, val classe: String, val acao: String?, val extras: Map<String, Any> = emptyMap())

    private val receptores = listOf(
        Caso("boot", "BootReceiver", Intent.ACTION_BOOT_COMPLETED),
        Caso("versão nova", "AtualizadoReceiver", Intent.ACTION_MY_PACKAGE_REPLACED),
        Caso("hora mudou", "HoraMudouReceiver", Intent.ACTION_TIME_CHANGED),
        Caso("fuso mudou", "HoraMudouReceiver", Intent.ACTION_TIMEZONE_CHANGED),
        Caso("mídia tocando", "GatilhoReceiver", "br.paulo.tvlauncher.GATILHO_MIDIA", mapOf("tocando" to true)),
        Caso("filme acabou", "GatilhoReceiver", "br.paulo.tvlauncher.GATILHO_MIDIA", mapOf("acabou" to true)),
        Caso("trailer", "TrailerReceiver", "br.paulo.tvlauncher.TRAILER_ABERTO", mapOf("origem" to "teste")),
        Caso("rotina", "RotinaReceiver", null, mapOf("rotina_id" to 1)),
        Caso("lembrete", "LembreteReceiver", "br.paulo.tvlauncher.LEMBRETE_VARRER"),
        Caso("presença", "PresencaReceiver", null),
        Caso("retrospectiva", "RetrospectivaReceiver", null),
        Caso("agenda de perfis", "AgendaPerfisReceiver", null),
        Caso("adguard volta", "AdGuardPauseReceiver", "br.paulo.tvlauncher.ADGUARD_RETOMAR"),
        Caso("cuidar de longe", "CuidarReceiver", null),
        Caso("manutenção", "ManutencaoReceiver", null),
        Caso("backup noturno", "BackupNoturnoReceiver", null),
        Caso("desligamento", "DesligamentoReceiver", null),
        Caso("junto", "JuntoReceiver", "br.paulo.tvlauncher.JUNTO_LOCAL"),
        Caso("cast parar", "CastPrincipalReceiver", "br.paulo.tvlauncher.CAST_PARAR_PRINCIPAL"),
        Caso("ia: abrir previsão", "ControleShizukuAdbReceiver", "br.paulo.tvlauncher.IA_TESTE",
            mapOf("resposta" to """{"acoes":[{"tipo":"abrir_tela","tela":"previsao"}]}""")),
    )

    private fun receber(c: Caso) {
        val r = Class.forName("br.paulo.tvlauncher.${c.classe}").getDeclaredConstructor().newInstance() as BroadcastReceiver
        // goAsync() precisa de um PendingResult; o Robolectric dá um igual ao do sistema.
        // create() é package-private no Robolectric: chamada por reflexão.
        val pr = org.robolectric.shadows.ShadowBroadcastPendingResult::class.java
            .getDeclaredMethod("create", Int::class.javaPrimitiveType, String::class.java, android.os.Bundle::class.java, Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(null, 0, null, null, false)
        BroadcastReceiver::class.java.getMethod("setPendingResult", BroadcastReceiver.PendingResult::class.java).invoke(r, pr)
        val i = Intent(c.acao).setClassName(app, "br.paulo.tvlauncher.${c.classe}")
        c.extras.forEach { (k, v) -> when (v) { is Boolean -> i.putExtra(k, v); is Int -> i.putExtra(k, v); else -> i.putExtra(k, v.toString()) } }
        r.onReceive(app, i)
    }

    @Test fun receptoresServicosEMcpSemDiscoNaThreadDaTela() {
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val v = VigiaDisco.ligar()
        val achados = linkedMapOf<String, Map<String, String>>()
        val quedas = linkedMapOf<String, String>()
        fun fase(nome: String, bloco: () -> Unit) {
            runCatching(bloco).onFailure { quedas[nome] = "${it.javaClass.simpleName}: ${it.message?.take(160)}" }
            repeat(3) { Thread.sleep(60); runCatching { ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS) } }
            v.colher().takeIf { it.isNotEmpty() }?.let { achados[nome] = it }
        }

        receptores.forEach { c -> fase("receptor ${c.nome}") { receber(c) } }

        fase("serviço de notificações") {
            val ctl = Robolectric.buildService(Class.forName("br.paulo.tvlauncher.OuvinteNotificacoes") as Class<Service>).create()
            try { ctl.get().javaClass.getMethod("onListenerConnected").invoke(ctl.get()); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }
            finally { ctl.destroy() }
        }
        fase("serviço do dono") {
            val ctl = Robolectric.buildService(Class.forName("br.paulo.tvlauncher.OwnerAdminService") as Class<Service>).create()
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); ctl.destroy()
        }
        fase("serviço de teclas") {
            val ctl = Robolectric.buildService(Class.forName("br.paulo.tvlauncher.AutorizaShizukuService") as Class<Service>).create()
            val s = ctl.get()
            try { s.javaClass.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(s); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS) }
            // Desliga no fim: a instância estática ligada fazia outros testes da mesma JVM acharem a acessibilidade ligada.
            finally { ctl.destroy() }
        }
        // MCP: as ferramentas rodam na thread do servidor; o que elas pedem à tela entra na fila e roda aqui.
        fase("mcp: estado e apps") {
            val f = Class.forName("br.paulo.tvlauncher.mcp.McpFerramentas").getDeclaredConstructor(android.content.Context::class.java).newInstance(app)
            val chamar = f.javaClass.getMethod("chamar", String::class.java, org.json.JSONObject::class.java)
            val t = Thread { listOf("estado_tv", "apps", "clima", "agenda_hoje").forEach { n -> runCatching { chamar.invoke(f, n, org.json.JSONObject()) } } }
            t.start(); repeat(30) { if (t.isAlive) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) } }
        }
        val commits = HashMap(v.commits)
        VigiaDisco.desligar()

        println("ReceiversNaTelaTest: casos=${receptores.size + 4} quedas=$quedas")
        val falhas = achados.mapValues { VigiaDisco.naoPermitidos(it.value) }.filterValues { it.isNotEmpty() }
        println("ReceiversNaTelaTest achados:\n" + achados.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) })
        assertTrue("commit() de preferências na thread da tela (use apply ou Fundo):\n" +
            commits.entries.joinToString("\n") { "  ${it.key}: ${it.value}" }, commits.isEmpty())
        assertTrue("Disco/rede na thread da tela (leve para Fundo.rodar/goAsync ou ponha em PERMITIDOS com o motivo):\n" +
            falhas.entries.joinToString("\n") { "${it.key}:\n" + VigiaDisco.relato(it.value) }, falhas.isEmpty())
    }
}
