package br.paulo.tvlauncher

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.observer.SofyAi
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.FilePickOnTv
import br.paulo.tvlauncher.settings.iaDaSofyNaTv
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.RedeDeTeste
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Os achados do revisor automático nos PRs #2317 e #2331 (22/12/2026), cada um pela tela de verdade:
 * teto de gasto da Sofy com centavos, "Cancelar" que não cancelava, Sofaly na hora de dormir, arquivos no Android 10
 * e a vaga que um arquivo recusado gastava.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class AchadosRevisorTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val opml = """<?xml version="1.0"?><opml version="2.0"><body>""" +
        """<outline type="rss" text="Teste" xmlUrl="http://feed.exemplo.invalid/rss"/></body></opml>"""

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        RedeDeTeste.ligar { null }
    }

    @After fun limpar() { RedeDeTeste.desligar() }

    private fun esperar(ms: Long = 1500) =
        repeat((ms / 50).toInt()) { Thread.sleep(50); ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS) }

    private fun todas(v: View): List<View> =
        listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { todas(g.getChildAt(it)) } } ?: emptyList())

    private fun ultima(): Dialog = ShadowDialog.getLatestDialog()
    private fun janela() = ultima() as CaixaTv.Janela

    /** A linha clicável da caixa da frente cujo texto contém [texto]; null se não há. */
    private fun linha(texto: String): View? {
        val t = todas(ultima().window!!.decorView).firstOrNull { it is TextView && texto in it.text.toString() } ?: return null
        return generateSequence(t) { it.parent as? View }.firstOrNull { it.hasOnClickListeners() }
    }

    private fun ok(d: CaixaTv.Janela = janela()) { d.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick() }

    private fun <T : Activity> abrir(classe: Class<T>, intent: Intent? = null): T {
        val c = if (intent == null) Robolectric.buildActivity(classe) else Robolectric.buildActivity(classe, intent)
        return c.setup().get().also { esperar() }
    }

    // ---- teto de gasto

    @Test fun confirmarOTetoSemMexerNaoPerdeOsCentavos() {
        SofyAi.setBudgetCents(app, 50)
        val tela = abrir(Activity::class.java)
        tela.iaDaSofyNaTv(); esperar()
        linha(app.getString(R.string.tvp_ia_teto))!!.performClick()
        ok(); esperar()
        assertEquals("US$ 0,50 continua 0,50; 0 seria sem teto", 50L, SofyAi.budgetCents(app))
    }

    @Test fun tetoComVirgulaEhAceito() {
        SofyAi.setBudgetCents(app, 2_000)
        val tela = abrir(Activity::class.java)
        tela.iaDaSofyNaTv(); esperar()
        linha(app.getString(R.string.tvp_ia_teto))!!.performClick()
        val campo = todas(janela().window!!.decorView).filterIsInstance<EditText>().single()
        campo.setText(""); "0,75".forEach { campo.append(it.toString()) }   // passa pelos filtros do campo, como o teclado
        ok(); esperar()
        assertEquals(75L, SofyAi.budgetCents(app))
    }

    // ---- "Cancelar" que não cancela

    /** O que grava ou manda para fora não oferece desistir: antes a caixa sumia e o trabalho seguia. */
    private fun semDesistir(oQue: String) {
        val d = janela()
        assertTrue("$oQue: a caixa de espera está na tela", d.isShowing)
        assertNull("$oQue: sem botão Cancelar", d.getButton(DialogInterface.BUTTON_NEGATIVE))
        @Suppress("DEPRECATION") d.onBackPressed()
        assertTrue("$oQue: VOLTAR não esconde o que continua", d.isShowing)
    }

    @Test fun levarParaTvNovaNaoFingeQueCancela() {
        val tela = abrir(BackupNoturnoActivity::class.java)
        tela.levarParaTvNova()
        todas(janela().window!!.decorView).filterIsInstance<EditText>().single().setText("codigo-qualquer")
        ok()      // o código
        ok()      // a confirmação
        semDesistir("levar para a TV nova")
    }

    private fun arquivoOpml() = File(Environment.getExternalStorageDirectory().apply { mkdirs() }, "lista.opml").apply { writeText(opml) }

    /** Anda pelo seletor até aparecer a linha [texto] (passa pela lista de lugares, se houver mais de um). */
    private fun ateALinha(texto: String): View {
        linha(texto)?.let { return it }
        linha(app.getString(R.string.dp_memoria))?.performClick()   // mais de um lugar: entra na memória da TV
        esperar()
        return linha(texto) ?: error("o seletor não mostrou $texto")
    }

    @Test @Config(sdk = [29]) fun cancelarALeituraDoOpmlNaoImporta() {
        arquivoOpml()
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val tela = abrir(PodcastsActivity::class.java)
        tela.importarListaNaTv(); esperar()
        val arquivo = ateALinha("lista.opml")
        // Ocupa todo o trabalho de fundo: a leitura fica na fila até a pessoa cancelar.
        val trava = CountDownLatch(1)
        repeat(128) { Fundo.rodar("trava") { trava.await(30, TimeUnit.SECONDS) } }
        try {
            arquivo.performClick()
            janela().getButton(DialogInterface.BUTTON_NEGATIVE)!!.performClick()
        } finally { trava.countDown() }
        esperar(3000)
        assertEquals("cancelado não assina nada", 0, Podcasts.assinaturas(app).size)
    }

    @Test @Config(sdk = [29]) fun importarOpmlSemCancelarContinuaImportando() {
        arquivoOpml()
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val tela = abrir(PodcastsActivity::class.java)
        tela.importarListaNaTv(); esperar()
        ateALinha("lista.opml").performClick(); esperar(3000)
        assertEquals(1, Podcasts.assinaturas(app).size)
    }

    @Test @Config(sdk = [29]) fun gravarAListaDePodcastsNaoFingeQueCancela() {
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        val tela = abrir(PodcastsActivity::class.java)
        tela.exportarListaNaTv(); esperar()
        ateALinha(app.getString(R.string.dp_salvar_aqui)).performClick()
        semDesistir("gravar a lista")
    }

    // ---- Android 10

    @Test @Config(sdk = [29]) fun noAndroid10OSeletorPedeParaLerOsArquivos() {
        val tela = abrir(PodcastsActivity::class.java)
        tela.importarListaNaTv(); esperar()
        // Pedido direto da tela ou por um fragmento (vira um startActivityForResult do sistema).
        val sombra = shadowOf(tela as Activity)
        val pedidas = sombra.lastRequestedPermission?.requestedPermissions.orEmpty().toList().ifEmpty {
            sombra.nextStartedActivityForResult?.intent?.getStringArrayExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES").orEmpty().toList()
        }
        assertTrue("pediu $pedidas", android.Manifest.permission.READ_EXTERNAL_STORAGE in pedidas)
    }

    /** Só o Android 10 precisa: do 11 em diante vale o "acesso a todos os arquivos". */
    @Test fun manifestoPedeOMinimoESoNoAndroid10() {
        val m = File("src/main/AndroidManifest.xml").readText()
        for (p in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE")) {
            val bloco = Regex("<uses-permission[^>]*android\\.permission\\.$p\"[^>]*>").find(m)?.value
            assertNotNull("$p declarada", bloco)
            assertTrue("$p só até o Android 10: $bloco", "android:maxSdkVersion=\"29\"" in bloco!!)
        }
        assertTrue("sem isto o Android 10 não mostra o arquivo cru", "android:requestLegacyExternalStorage=\"true\"" in m)
    }

    // ---- hora de dormir

    @Test fun horaDeDormirMostraOSofalyEOQueJaEstavaLiberado() {
        Extras.definirTexto(app, HoraDormir.CHAVE_PERMITIDOS, "com.exemplo.sumido")
        val tela = abrir(AppsEscolhaActivity::class.java,
            Intent(app, AppsEscolhaActivity::class.java).putExtra(AppsEscolhaActivity.EXTRA_MODO, AppsEscolhaActivity.MODO_DORMIR))
        val textos = todas(tela.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
        val sofaly = app.packageManager.getApplicationLabel(app.applicationInfo).toString()
        assertTrue("$sofaly na lista: $textos", textos.any { it == sofaly })
        assertTrue("o liberado de antes dá para tirar: $textos", textos.any { it.startsWith("com.exemplo.sumido:") })
    }

    // ---- vagas do "Adicionar todos"

    @Test fun arquivoRecusadoNaoGastaAVagaDoValido() {
        val tentados = ArrayList<String>()
        val entraram = FilePickOnTv.copiarAte(listOf("grande demais", "bom", "sobrando"), 1, { false }) { _, nome ->
            tentados += nome; nome != "grande demais"
        }
        assertEquals(1, entraram)
        assertEquals("para quando enche", listOf("grande demais", "bom"), tentados)
    }
}
