package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import br.paulo.onetv.celular.ApiTv
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.ControleNotificacao
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.TeclaRecebedor
import br.paulo.onetv.celular.Tvs
import org.json.JSONObject
import org.junit.After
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.util.concurrent.TimeUnit

/**
 * Rodada final de depuração (24/12/2026): o controle, a notificação e o "tocando agora" falam sempre com a TV que
 * mostram, com duas TVs salvas, TV esquecida ou com IP novo, sessão caída e resposta atrasada. De ponta a ponta contra a
 * [TvFalsa] (a Sala); o Quarto fica em 127.0.0.2, que não atende.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class RemoteFollowsTheTvTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private lateinit var f: TvFalsa

    @Before fun preparar() {
        FakeKeystore.install(); ShadowToast.reset()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.registerReceiver(TeclaRecebedor(), IntentFilter(ControleNotificacao.ACAO), Context.RECEIVER_NOT_EXPORTED)
        f = TvFalsa()
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        f.responder("/api/tela/tecla", """{"ok":true}""")
        f.responder("/api/tela/texto", """{"ok":true}""")
        f.responder("/api/aparelho/emitir", """{"precisaPin":true}""", 403)
        f.responder("/api/relay/parear", """{"precisaPin":true}""", 403)
    }

    @After fun parar() { TvFalsa.drenar(); f.parar(); CookieManager.getInstance().removeAllCookies(null) }

    private fun todas(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { todas(v.getChildAt(it)) } else emptyList()
    private fun textos(a: Activity) = todas(a.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun nm() = app.getSystemService(NotificationManager::class.java)
    private fun notificacao(): Notification? = shadowOf(nm()).getNotification(ControleNotificacao.ID)
    private fun titulo() = notificacao()?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun pedidos(caminho: String) = f.pedidos.filter { it.caminho == caminho }

    private fun sala(ip: String = "127.0.0.1") = Pareamento.Tv("Sala", ip, f.fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }
    private fun quarto() = Pareamento.Tv("Quarto", "127.0.0.2", "f".repeat(64), "", "bbbb0002", "").also { Tvs.guardar(app, it) }
    private fun intentDe(tv: Pareamento.Tv) = Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))
    private fun abrir(tv: Pareamento.Tv): ActivityController<ControleActivity> =
        Robolectric.buildActivity(ControleActivity::class.java, intentDe(tv)).setup()

    /** Deixa a pergunta de 2 s andar: [n] voltas, com o tempo de rede de verdade entre elas. */
    private fun voltas(n: Int) = repeat(n) {
        ShadowLooper.idleMainLooper(2_100, TimeUnit.MILLISECONDS)
        TvFalsa.esperar(300) { false }
    }

    // ------------------------------------------------------------------ notificação

    /** Título "Sala" e outra TV usada depois (um "Compartilhar" para o Quarto): os botões continuam sendo da Sala. */
    @Test fun notificationButtonsControlTheTvInTheTitle() {
        val sala = sala(); val quarto = quarto()
        ControleNotificacao.mostrar(app, sala)
        ApiTv.lembrar(app, quarto)
        assertEquals("Sala", titulo())
        notificacao()!!.actions[1].actionIntent.send()
        assertTrue("a tecla não foi para a TV do título", TvFalsa.esperar { pedidos("/api/tela/tecla").size == 1 })
    }

    /** Voltar ao controle da Sala faz dela a última usada de novo (é para ela que o bloco e o Compartilhar vão). */
    @Test fun returningToTheRemoteMakesThatTvTheLastUsed() {
        val sala = sala(); val quarto = quarto()
        val c = abrir(sala)
        c.pause(); ApiTv.lembrar(app, quarto); c.resume()
        assertEquals("Sala", titulo())
        assertEquals("Sala", ApiTv.ultima(app)?.nome)
    }

    @Test fun notificationButtonSaysWhenTheTvDoesNotAnswer() {
        val quarto = quarto()
        ApiTv.lembrar(app, quarto); ControleNotificacao.mostrar(app, quarto)
        notificacao()!!.actions[1].actionIntent.send()
        assertTrue("botão mudo com a TV fora do ar", TvFalsa.esperar(10_000) { ShadowToast.getTextOfLatestToast() == s(R.string.cel_ctrl_sem_tv) })
    }

    @Test fun notificationButtonSaysWhenTheCertificateChanged() {
        val outra = Pareamento.Tv("Sala", "127.0.0.1", "e".repeat(64), "", "aaaa0001", "").also { Tvs.guardar(app, it) }
        ApiTv.lembrar(app, outra); ControleNotificacao.mostrar(app, outra)
        notificacao()!!.actions[1].actionIntent.send()
        assertTrue("botão mudo com o certificado trocado", TvFalsa.esperar(10_000) { ShadowToast.getTextOfLatestToast() == s(R.string.cel_ctrl_cert_novo) })
        assertTrue(pedidos("/api/tela/tecla").isEmpty())
    }

    // ------------------------------------------------------------------ a tela segue a TV

    /** Controle do Quarto aberto e a pessoa toca na notificação da Sala: a tela (singleTop) passa a ser da Sala. */
    @Test fun openRemoteSwitchesToTheTvOfTheNewIntent() {
        val sala = sala(); val quarto = quarto()
        val c = abrir(quarto)
        assertTrue("Quarto" in textos(c.get()))
        c.pause().newIntent(intentDe(sala)).resume()
        ShadowLooper.idleMainLooper()
        assertTrue("continuou na TV antiga: ${textos(c.get())}", "Sala" in textos(c.get()))
        assertFalse("Quarto" in textos(c.get()))
        assertEquals("Sala", titulo())
    }

    /** O texto começado para o Quarto não aparece na tela da Sala: um toque em Enviar o mandaria para a TV errada. */
    @Test fun draftForOneTvDoesNotFollowToAnother() {
        val sala = sala(); val quarto = quarto()
        val c = abrir(quarto)
        campo(c.get()).setText("boa noite")
        c.pause().newIntent(intentDe(quarto)).resume(); ShadowLooper.idleMainLooper()
        assertEquals("a mesma TV perdeu o rascunho", "boa noite", campo(c.get()).text.toString())
        c.pause().newIntent(intentDe(sala)).resume(); ShadowLooper.idleMainLooper()
        assertTrue("Sala" in textos(c.get()))
        assertEquals("", campo(c.get()).text.toString())
    }

    /** "Conectar outra TV" por cima: a lista esqueceu a TV deste controle. Ao voltar, ele fecha e não traz a notificação de volta. */
    @Test fun remoteOfAForgottenTvClosesWithoutNotification() {
        val sala = sala()
        val c = abrir(sala)
        assertEquals("Sala", titulo())
        c.pause()
        Tvs.esquecer(app, sala)
        assertNull(titulo())
        c.resume()
        assertTrue("o controle de uma TV esquecida ficou aberto", c.get().isFinishing)
        assertNull("a notificação da TV esquecida voltou", titulo())
        assertNull(ApiTv.ultima(app))
    }

    /** A TV mudou de IP e a lista (mDNS) já sabe: o controle aberto usa o endereço novo ao voltar. */
    @Test fun remoteUsesTheNewAddressAfterTheListLearnedIt() {
        val antiga = sala(ip = "127.0.0.2")
        val c = abrir(antiga)
        c.pause()
        sala(ip = "127.0.0.1")
        f.pedidos.clear()
        c.resume()
        assertTrue("continuou perguntando ao IP antigo", TvFalsa.esperar(10_000) { pedidos("/api/estado").isNotEmpty() })
    }

    /** A TV disse o próprio nome depois de a tela abrir ("TV" até então): o topo mostra o nome certo ao voltar. */
    @Test fun headerShowsTheNameTheTvTold() {
        val semNome = Pareamento.Tv("TV", "127.0.0.1", f.fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }
        val c = abrir(semNome)
        assertTrue(TvFalsa.esperar(10_000) { Tvs.lista(app).single().nome == "Sala" })
        c.pause().resume()
        assertTrue("o topo ficou com o nome antigo: ${textos(c.get())}", "Sala" in textos(c.get()))
    }

    // ------------------------------------------------------------------ sessão caída

    /**
     * Sessão caída sem chave: o painel abre sozinho UMA vez para o PIN. Quem volta dele sem entrar fica no controle (antes
     * ele reabria a cada volta e a pessoa não conseguia sair do painel), e a tecla continua abrindo quando ela quiser.
     */
    @Test fun comingBackFromThePinDoesNotReopenThePanelByItself() {
        f.responder("/api/estado", """{"logado":false}""")
        f.responder("/api/tela/tecla", """{"erro":"entre"}""", 401)
        val c = abrir(sala())
        val a = c.get()
        assertTrue("sem o painel na 1ª vez", TvFalsa.esperar(10_000) { shadowOf(a).peekNextStartedActivity() != null })
        assertEquals(PainelActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        c.pause().resume()
        voltas(2)
        assertNull("o painel reabriu sozinho", shadowOf(a).nextStartedActivity)
        assertTrue(s(R.string.cel_ctrl_entrar) in textos(a))
        todas(a.window.decorView).first { it.contentDescription == s(R.string.cel_ctrl_play) }.performClick()
        assertTrue("a tecla da pessoa não abriu o painel", TvFalsa.esperar(10_000) { shadowOf(a).peekNextStartedActivity() != null })
    }

    /** Entrou pelo painel web noutro lugar (ou a TV voltou a aceitar): a pergunta de 2 s continua viva e limpa o aviso. */
    @Test fun askingContinuesAfterASessionDrop() {
        f.responder("/api/estado", """{"logado":false}""")
        val c = abrir(sala())
        assertTrue(TvFalsa.esperar(10_000) { s(R.string.cel_ctrl_entrar) in textos(c.get()) })
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        assertTrue("o aviso ficou preso: a pergunta parou", TvFalsa.esperar(15_000) {
            ShadowLooper.idleMainLooper(2_100, TimeUnit.MILLISECONDS); s(R.string.cel_ctrl_entrar) !in textos(c.get())
        })
    }

    // ------------------------------------------------------------------ texto

    private fun campo(a: Activity) = a.findViewById<EditText>(R.id.controle_campo)

    /** O que a pessoa digita enquanto o texto anterior viaja não some, e o mesmo texto não vai duas vezes. */
    @Test fun textTypedWhileSendingIsKept() {
        f.atrasoDe["/api/tela/texto"] = 700
        val a = abrir(sala()).get()
        val campo = campo(a)
        campo.setText("filme")
        campo.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND)
        campo.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND)
        campo.append("s")
        assertTrue(TvFalsa.esperar(10_000) { pedidos("/api/tela/tecla").isNotEmpty() })
        TvFalsa.esperar(1_500) { false }
        assertEquals("s", campo.text.toString())
        assertEquals(listOf("filme"), pedidos("/api/tela/texto").map { JSONObject(it.corpo).getString("texto") })
    }

    /** A TV recusou: o texto volta para o campo, junto do que foi digitado depois, para tentar de novo. */
    @Test fun refusedTextComesBackToTheField() {
        f.responder("/api/tela/texto", """{"erro":"x"}""", 500)
        f.atrasoDe["/api/tela/texto"] = 400
        val a = abrir(sala()).get()
        val campo = campo(a)
        campo.setText("filme")
        campo.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND)
        campo.append("s")
        assertTrue(TvFalsa.esperar(10_000) { s(R.string.cel_ctrl_recusou) in textos(a) })
        assertEquals("filmes", campo.text.toString())
    }

    /** O texto entrou mas o "entrar" foi recusado: a tela diz, em vez de parecer que deu certo. */
    @Test fun refusedEnterAfterTheTextIsShown() {
        f.responder("/api/tela/tecla", """{"erro":"x"}""", 500)
        val a = abrir(sala()).get()
        campo(a).setText("filme")
        campo(a).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND)
        assertTrue(TvFalsa.esperar(10_000) { pedidos("/api/tela/tecla").isNotEmpty() })
        assertTrue("a falha do entrar passou calada: ${textos(a)}", TvFalsa.esperar(3_000) { s(R.string.cel_ctrl_recusou) in textos(a) })
        assertEquals("o texto já está na TV", "", campo(a).text.toString())
    }

    // ------------------------------------------------------------------ capa

    /** Sair e voltar enquanto a capa baixa: ela aparece (antes era jogada fora e marcada como já mostrada). */
    @Test fun coverThatArrivesAfterReturningIsShown() {
        val png = java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        f.responder("/api/extras/tocando", """{"ligado":true,"titulo":"Filme","app":"X","tocando":true,"capa":true}""")
        f.responderBytes("/api/extras/tocando/capa", png)
        f.atrasoDe["/api/extras/tocando/capa"] = 1_000
        val c = abrir(sala())
        assertTrue(TvFalsa.esperar(10_000) { pedidos("/api/extras/tocando/capa").isNotEmpty() })
        c.pause().resume()
        val capa = todas(c.get().window.decorView).filterIsInstance<ImageView>().first()
        assertTrue("a capa nunca apareceu", TvFalsa.esperar(5_000) { capa.visibility == View.VISIBLE })
    }
}
