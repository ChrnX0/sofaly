package br.paulo.tvlauncher.telas

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.settings.Grupo
import android.content.pm.PackageInfo
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.FilaAppsActivity
import br.paulo.tvlauncher.VigiaAtualizacao
import br.paulo.tvlauncher.VigiaRegras
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.backup.MudarDeTvRegras
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Configurações › Sistema › Atualização, sem TV (checklist 229 e 231; 04/12/2026):
 * - 229 Seus apps voltando: com apps da outra TV faltando, a linha diz quantos e abre a fila; a fila mostra um por vez
 *   ("App 1 de 3"), "Abrir na Play Store" abre a página do app, instalar (voltar da loja) passa ao próximo, "Pular" tira
 *   da fila, no fim diz "Seus apps voltaram" e "Ir para a tela inicial" limpa a fila; sem fila a tela nem abre;
 * - 231 Modo seguro: a versão cai 2 vezes logo depois de instalar, com a fila na pilha do erro (o caminho real do
 *   tratador de quedas, VigiaAtualizacao.aoCair); a fila passa a fechar sozinha com o aviso, e a linha "Modo seguro"
 *   aparece dizendo qual tela ficou desligada; OK religa a tela e a atualização (a versão ruim continua proibida).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class FilaEModoSeguroFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun texto(v: View, t: String): TextView? {
        if (v is TextView && v.text.toString() == t && v.visibility == View.VISIBLE) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { texto(g.getChildAt(it), t) } }
    }

    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)

    private fun abrirSistema(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 6)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    /** Como o MudarDeTv.receber grava a fila quando a TV nova recebe tudo da antiga. */
    private fun filaDaOutraTv() {
        val apps = listOf(MudarDeTvRegras.App("com.netflix.ninja", "Netflix"),
            MudarDeTvRegras.App("com.globo.play", "Globoplay"), MudarDeTvRegras.App("com.spotify.tv.android", "Spotify"))
        app.getSharedPreferences("mudar_tv", Context.MODE_PRIVATE).edit()
            .putString("fila", MudarDeTvRegras.appsParaJson(apps)).putStringSet("pulados", emptySet()).commit()
    }

    private fun instalar(pacote: String) = shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = pacote })

    @Test fun seusAppsVoltandoUmPorVez() {
        filaDaOutraTv()
        assertEquals(3, MudarDeTv.faltam(app))
        val c = abrirSistema()
        val l = linha(c.window.decorView, s(R.string.mtv_fila_titulo))!!
        assertTrue(textos(l).toString(), textos(l).contains(s(R.string.mtv_fila_cfg_det, 3)))
        l.performClick()
        assertEquals(FilaAppsActivity::class.java.name, shadowOf(app).nextStartedActivity.component!!.className)
        c.finish()

        val ctl = Robolectric.buildActivity(FilaAppsActivity::class.java).setup()
        val f = ctl.get()
        val raiz = f.window.decorView
        assertTrue(textos(raiz).contains(s(R.string.mtv_fila_texto, 1, 3)))
        assertTrue(textos(raiz).contains("Netflix"))
        assertTrue("o foco começa em Abrir", texto(raiz, s(R.string.mtv_fila_abrir))!!.isFocused)

        texto(raiz, s(R.string.mtv_fila_abrir))!!.performClick()
        val loja = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, loja.action)
        assertEquals("market://details?id=com.netflix.ninja", loja.dataString)

        // Instalou na loja e voltou: aparece o próximo.
        instalar("com.netflix.ninja")
        ctl.pause().resume()
        assertTrue(textos(raiz).contains(s(R.string.mtv_fila_texto, 2, 3)))
        assertTrue(textos(raiz).contains("Globoplay"))

        // Pular tira o Globoplay da fila.
        texto(raiz, s(R.string.mtv_fila_pular))!!.performClick()
        assertTrue(textos(raiz).contains("Spotify"))
        assertEquals(1, MudarDeTv.faltam(app))

        instalar("com.spotify.tv.android")
        ctl.pause().resume()
        assertTrue(textos(raiz).contains(s(R.string.mtv_fila_pronto)))
        assertTrue(textos(raiz).contains(s(R.string.mtv_fila_fim)))
        assertNull("Pular some no fim", texto(raiz, s(R.string.mtv_fila_pular)))
        assertNull("Depois some no fim", texto(raiz, s(R.string.mtv_fila_depois)))
        texto(raiz, s(R.string.mtv_ir_inicio))!!.performClick()
        assertTrue(f.isFinishing)
        assertTrue("a fila acabou", MudarDeTv.fila(app).isEmpty())

        // Sem fila, a linha some das Configurações e a tela não abre.
        val c2 = abrirSistema()
        assertNull(linha(c2.window.decorView, s(R.string.mtv_fila_titulo)))
        c2.finish()
        assertTrue(Robolectric.buildActivity(FilaAppsActivity::class.java).setup().get().isFinishing)
    }

    @Test fun depoisFechaEAFilaContinua() {
        filaDaOutraTv()
        val f = Robolectric.buildActivity(FilaAppsActivity::class.java).setup().get()
        texto(f.window.decorView, s(R.string.mtv_fila_depois))!!.performClick()
        assertTrue(f.isFinishing)
        assertEquals(3, MudarDeTv.faltam(app))
    }

    @Test fun modoSeguroDesligaATelaQueDerrubouEOkReliga() {
        val v = BuildConfig.VERSION_CODE.toLong()
        // A TV estava na versão anterior: esta acabou de chegar e está sob vigia.
        // Antes, espera a abertura do LauncherApp (VigiaAtualizacao.aoIniciar, em segundo plano) gravar o arquivo: ela
        // lê, muda e troca o arquivo inteiro, e se terminasse depois desta linha apagaria a "versão anterior" (vigiando
        // = 0) e as quedas abaixo não contariam (falhou assim na CI do #1691, com a fila de fundo mais ocupada).
        val arqVigia = File(app.filesDir, "vigia-atualizacao.txt")
        repeat(100) { if (!arqVigia.exists()) Thread.sleep(50) }
        arqVigia.writeText(VigiaRegras.paraTexto(VigiaRegras.Estado(versaoVista = v - 1)))
        filaDaOutraTv()
        assertNull("sem queda, sem linha", VigiaAtualizacao.textoPausa(app))

        // Duas quedas dentro da fila, pelo tratador de quedas de verdade.
        repeat(2) {
            val erro = IllegalStateException("caiu").apply {
                stackTrace = arrayOf(StackTraceElement("br.paulo.tvlauncher.FilaAppsActivity", "mostrar", "FilaAppsActivity.kt", 60),
                    StackTraceElement("android.app.Activity", "performResume", "Activity.java", 1))
            }
            VigiaAtualizacao.aoCair(app, erro)
        }
        assertTrue(VigiaAtualizacao.pausada(app))
        assertFalse("a versão ruim não reinstala", VigiaAtualizacao.podeInstalar(app, v))
        val pausa = VigiaAtualizacao.textoPausa(app)!!
        assertEquals(s(R.string.vig_pausada_tela, v, s(R.string.mtv_fila_titulo)), pausa)

        // A tela que derrubou fecha sozinha e avisa. Só o create: finish() no onCreate faz o Android pular direto para o
        // onDestroy (o setup() do Robolectric chamaria o onResume mesmo assim, o que na TV não acontece).
        val bloqueada = Robolectric.buildActivity(FilaAppsActivity::class.java).create().get()
        assertTrue(bloqueada.isFinishing)
        assertEquals(s(R.string.vig_tela_bloqueada), ShadowToast.getTextOfLatestToast())

        val c = abrirSistema().apply { abrirGrupo(Grupo.SISTEMA) }   // a linha mora em Sistema e avançado (ConfigGroups)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val l = linha(c.window.decorView, s(R.string.cfg_vig_liberar))!!
        assertTrue(textos(l).toString(), textos(l).contains(pausa))
        l.performClick()
        assertEquals("a linha some", View.GONE, l.visibility)
        assertFalse(VigiaAtualizacao.pausada(app))
        assertNull(VigiaAtualizacao.textoPausa(app))
        assertFalse("a versão ruim continua proibida", VigiaAtualizacao.podeInstalar(app, v))
        assertTrue("uma versão nova pode", VigiaAtualizacao.podeInstalar(app, v + 1))
        c.finish()

        // A fila volta a abrir.
        ShadowLooper.idleMainLooper(1100, TimeUnit.MILLISECONDS)
        val deNovo = Robolectric.buildActivity(FilaAppsActivity::class.java).setup().get()
        assertFalse(deNovo.isFinishing)
        assertTrue(textos(deNovo.window.decorView).contains("Netflix"))

        val c2 = abrirSistema().apply { abrirGrupo(Grupo.SISTEMA) }
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertNull("sem modo seguro, sem linha", linha(c2.window.decorView, s(R.string.cfg_vig_liberar)))
        c2.finish()
    }
}
