package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.QrScannerActivity
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNsdManager

/**
 * Checklist do app do celular, item 403 (achar a TV na rede e abrir com o PIN), de ponta a ponta (03/12/2026): a
 * TvsActivity de verdade procura "_tvlauncher._tcp." (o anúncio do PainelVizinhos da TV); o NsdManager do Robolectric
 * entrega o serviço achado e a resolução como o Android (endereços, TXT "nome" e "id"), e o teste olha a lista, o
 * diálogo, o que fica salvo e o painel que abre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FindOnNetworkTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private val tipo = "_tvlauncher._tcp."
    private val fpA = "a1".repeat(32)

    // ------------------------------------------------------------------ ajudas

    private fun lista(): TvsActivity = Robolectric.buildActivity(TvsActivity::class.java).setup().get()

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun todos(a: Activity) = textos(a.window.decorView).map { it.text.toString() }

    private fun comTexto(a: Activity, t: String): TextView =
        textos(a.window.decorView).firstOrNull { it.text.toString() == t } ?: error("sem \"$t\" na tela: ${todos(a)}")

    private fun linha(a: Activity, titulo: String): View = comTexto(a, titulo).parent as View

    private fun <T : View> acharNa(v: View, tipo: Class<T>): T? = when {
        tipo.isInstance(v) -> tipo.cast(v)
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { acharNa(v.getChildAt(it), tipo) }
        else -> null
    }

    private fun nsd(): ShadowNsdManager = Shadow.extract(app.getSystemService(Context.NSD_SERVICE) as NsdManager)

    private fun buscas(): List<NsdManager.DiscoveryListener> = nsd().getDiscoveryListeners(tipo).orEmpty()
    private fun resolucoes(s: NsdServiceInfo): List<NsdManager.ResolveListener> = nsd().getResolveListeners(s).orEmpty()

    private fun servico(nome: String) = NsdServiceInfo().apply { serviceName = nome; serviceType = tipo }

    /** O Android avisa que achou o serviço (o app põe na fila de resolução). */
    private fun achar(s: NsdServiceInfo) {
        buscas().single().onServiceFound(s)
        ShadowLooper.idleMainLooper()
    }

    /** O Android resolve o serviço: endereço e TXT, como o NsdManager do Android 14 entrega. */
    private fun resolver(s: NsdServiceInfo, ip: String, nome: String?, id: String?) {
        val r = NsdServiceInfo().apply {
            serviceName = s.serviceName; serviceType = s.serviceType; port = Pareamento.PORTA_HTTP
            hostAddresses = listOf(InetAddress.getByName(ip))
            if (nome != null) setAttribute("nome", nome)
            if (id != null) setAttribute("id", id)
        }
        resolucoes(s).single().onServiceResolved(r)
        ShadowLooper.idleMainLooper()
    }

    private fun anunciar(servico: String, ip: String, nome: String?, id: String?) {
        val s = servico(servico)
        achar(s)
        resolver(s, ip, nome, id)
    }

    private fun ultimoDialogo(): AlertDialog = ShadowAlertDialog.getLatestAlertDialog() ?: error("nenhum diálogo")

    /** Abre o painel com a Intent que a lista mandou e devolve o WebView. */
    private fun painel(i: Intent): Pair<PainelActivity, WebView> {
        val p = Robolectric.buildActivity(PainelActivity::class.java, i).setup().get()
        return p to acharNa(p.window.decorView, WebView::class.java)!!
    }

    // ------------------------------------------------------------------ 403

    /** A TV da rede aparece com o nome do TXT (sem o id nem o "(2)" do Android), explica o QR e abre com o PIN. */
    @Test fun foundTvShowsAndOpensWithPin() {
        val a = lista()
        comTexto(a, s(R.string.cel_vazio))
        assertEquals("procura o serviço do painel da TV", 1, buscas().size)
        anunciar("Quarto 2b3c4d5e (2)", "192.168.1.60", "Quarto", "2b3c4d5e")
        comTexto(a, s(R.string.cel_na_rede))
        comTexto(a, s(R.string.cel_achada, "192.168.1.60"))
        val t = todos(a)
        assertTrue(t.toString(), t.none { "2b3c4d5e" in it || "(2)" in it })
        assertTrue("achada não é salva", Tvs.lista(app).isEmpty())

        linha(a, "Quarto").performClick()
        ShadowLooper.idleMainLooper()
        val d = ultimoDialogo()
        assertEquals("Quarto", shadowOf(d).title.toString())
        assertEquals(s(R.string.cel_achada_explica), shadowOf(d).message.toString())
        assertEquals(s(R.string.cel_ler_qr), d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals(s(R.string.cel_abrir_pin), d.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()

        val i = shadowOf(a).nextStartedActivity ?: error("o painel não abriu")
        assertEquals(PainelActivity::class.java.name, i.component?.className)
        assertEquals("192.168.1.60", i.getStringExtra(PainelActivity.EXTRA_IP))
        assertEquals("ip:|192.168.1.60", i.getStringExtra(PainelActivity.EXTRA_CHAVE))
        assertNull("sem código de QR", i.getStringExtra(PainelActivity.EXTRA_FRAGMENTO))
        val (_, web) = painel(i)
        assertEquals("a página do PIN (http da rede de casa)", "http://192.168.1.60:8080/", shadowOf(web).lastLoadedUrl)
        assertNull("sem certificado fixado: sem ponte de downloads", shadowOf(web).getJavascriptInterface("OneTvBaixar"))
        assertTrue("abrir com o PIN não salva a TV", Tvs.lista(app).isEmpty())
    }

    @Config(qualifiers = "pt")
    @Test fun foundTvInPortuguese() {
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        comTexto(a, "Achadas na rede")
        linha(a, "Quarto").performClick()
        ShadowLooper.idleMainLooper()
        val d = ultimoDialogo()
        assertEquals("Ler o QR da TV", d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Abrir com o PIN", d.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        assertTrue(shadowOf(d).message.toString().startsWith("Para a conexão segura, leia o QR"))
    }

    /** "Ler o QR da TV" no diálogo da achada abre o leitor (o mesmo do botão de baixo). */
    @Test fun foundTvReadQrOpensScanner() {
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        linha(a, "Quarto").performClick()
        ShadowLooper.idleMainLooper()
        ultimoDialogo().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
        val r = shadowOf(a).nextStartedActivityForResult ?: error("o leitor não abriu")
        assertEquals(QrScannerActivity::class.java.name, r.intent.component?.className)
        assertEquals(7, r.requestCode)
    }

    /** Sem o TXT "nome" (TV antiga): o nome do serviço sem o id e sem o " (2)". */
    @Test fun nameFromServiceWithoutTxt() {
        val a = lista()
        anunciar("Sala 1a2b3c4d (3)", "192.168.1.61", null, "1a2b3c4d")
        comTexto(a, "Sala")
    }

    /** Segurar uma achada não abre "Esquecer" (ela nem está salva). */
    @Test fun longPressOnFoundTvDoesNothing() {
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        val l = linha(a, "Quarto")
        assertFalse(l.isLongClickable)
        assertFalse(l.performLongClick())
        ShadowLooper.idleMainLooper()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
    }

    /** Duas TVs achadas juntas: a segunda resolução só começa quando a primeira acaba, e as duas aparecem. */
    @Test fun twoTvsResolveOneAtATime() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d")
        achar(quarto); achar(sala)
        assertEquals(1, resolucoes(quarto).size)
        assertTrue("uma resolução por vez (Android 13 recusa a segunda)", resolucoes(sala).isEmpty())
        resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        assertEquals("a segunda começa depois da primeira", 1, resolucoes(sala).size)
        resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        comTexto(a, "Quarto"); comTexto(a, "Sala")
        comTexto(a, s(R.string.cel_achada, "192.168.1.60")); comTexto(a, s(R.string.cel_achada, "192.168.1.61"))
    }

    /** Uma resolução que falha não trava a fila: a próxima TV ainda aparece. */
    @Test fun failedResolveDoesNotBlockQueue() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d")
        achar(quarto); achar(sala)
        resolucoes(quarto).single().onResolveFailed(quarto, NsdManager.FAILURE_INTERNAL_ERROR)
        ShadowLooper.idleMainLooper()
        resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        comTexto(a, "Sala")
        assertTrue(todos(a).none { it == "Quarto" })
    }

    /** Só a rede de casa: endereço público ou o próprio celular não entram na lista. */
    @Test fun onlyPrivateAddresses() {
        val a = lista()
        anunciar("Fora 2b3c4d5e", "8.8.8.8", "Fora", "2b3c4d5e")
        anunciar("Local 1a2b3c4d", "127.0.0.1", "Local", "1a2b3c4d")
        val t = todos(a)
        assertFalse(t.toString(), s(R.string.cel_na_rede) in t)
        assertTrue(t.none { it == "Fora" || it == "Local" })
    }

    /** A TV pareada pelo QR que mudou de IP segue sozinha, ganha o nome anunciado e não aparece como "achada". */
    @Test fun savedTvFollowsNewIp() {
        Tvs.guardar(app, Pareamento.Tv("TV", "192.168.1.50", fpA, "", "2b3c4d5e", ""))
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        assertEquals(listOf(Pareamento.Tv("Quarto", "192.168.1.60", fpA, "", "2b3c4d5e", "")), Tvs.lista(app))
        comTexto(a, "Quarto")
        comTexto(a, s(R.string.cel_pareada_segura_curta))
        assertFalse(s(R.string.cel_na_rede) in todos(a))
    }

    /**
     * Sem certificado fixado o IP é a única prova de quem é, então a salva NÃO segue (Pareamento.seguir). Mas a TV no IP
     * novo tem de aparecer em "Achadas na rede" para abrir com o PIN: antes ela sumia (o id já estava salvo) e só o QR
     * trazia a TV de volta.
     */
    @Test fun savedTvWithoutCertificateDoesNotFollowButStillShows() {
        Tvs.guardar(app, Pareamento.Tv("TV", "192.168.1.50", "", "", "2b3c4d5e", ""))
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        val salva = Tvs.lista(app).single()
        assertEquals("não segue sem certificado", "192.168.1.50", salva.ip)
        comTexto(a, s(R.string.cel_na_rede))
        comTexto(a, s(R.string.cel_achada, "192.168.1.60"))
    }

    /** A TV salva anunciada no MESMO IP continua só na lista de salvas (sem linha repetida em "Achadas"). */
    @Test fun savedTvSameIpIsNotFoundAgain() {
        Tvs.guardar(app, Pareamento.Tv("TV", "192.168.1.60", fpA, "", "2b3c4d5e", ""))
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        assertFalse(s(R.string.cel_na_rede) in todos(a))
        assertEquals("Quarto", Tvs.lista(app).single().nome)
    }

    /**
     * Outra TV no IP que uma TV salva já usou (outra casa, ou o roteador trocou os IPs): ela aparece, e "Abrir com o PIN"
     * abre ELA pelo http, não a salva pelo https com o certificado da outra (que dava "outro certificado" e nunca o PIN).
     */
    @Test fun otherTvOnSavedIpOpensItsOwnPinPage() {
        val pais = Pareamento.Tv("Sala dos pais", "192.168.1.60", fpA, "", "aaaa0001", "Pais")
        Tvs.guardar(app, pais)
        Tvs.guardar(app, Pareamento.Tv("Sala", "192.168.1.50", "b2".repeat(32), "", "bbbb0002", ""))
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        comTexto(a, s(R.string.cel_achada, "192.168.1.60"))
        linha(a, "Quarto").performClick()
        ShadowLooper.idleMainLooper()
        ultimoDialogo().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()
        val (_, web) = painel(shadowOf(a).nextStartedActivity ?: error("o painel não abriu"))
        assertEquals("http://192.168.1.60:8080/", shadowOf(web).lastLoadedUrl)
        assertNull(shadowOf(web).getJavascriptInterface("OneTvBaixar"))
        assertEquals("a TV dos pais fica como estava", pais, Tvs.lista(app).first { it.id == "aaaa0001" })
    }

    /** Mesma situação numa casa só (o roteador deu o IP da TV salva a outra TV). */
    @Test fun otherTvOnSavedIpSingleHome() {
        Tvs.guardar(app, Pareamento.Tv("Sala", "192.168.1.60", fpA, "", "aaaa0001", ""))
        val a = lista()
        anunciar("Quarto 2b3c4d5e", "192.168.1.60", "Quarto", "2b3c4d5e")
        linha(a, "Quarto").performClick()
        ShadowLooper.idleMainLooper()
        ultimoDialogo().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()
        val (_, web) = painel(shadowOf(a).nextStartedActivity ?: error("o painel não abriu"))
        assertEquals("http://192.168.1.60:8080/", shadowOf(web).lastLoadedUrl)
    }

    // ------------------------------------------------------------------ 09/12/2026: TV some da rede, muda de IP, serviço renomeado

    /** A TV achada que desliga some da lista (onServiceLost), sem esperar fechar a tela. */
    @Test fun foundTvThatLeavesTheNetworkDisappears() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e")
        achar(quarto); resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        comTexto(a, "Quarto")
        buscas().single().onServiceLost(quarto)
        ShadowLooper.idleMainLooper()
        assertTrue("a TV desligada ficou na lista: ${todos(a)}", todos(a).none { it == "Quarto" })
        comTexto(a, s(R.string.cel_vazio))
    }

    /** A TV achada que volta com outro IP aparece uma vez só, no IP novo. */
    @Test fun foundTvThatChangesIpShowsOnce() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e")
        achar(quarto); resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        buscas().single().onServiceLost(quarto)
        ShadowLooper.idleMainLooper()
        val volta = servico("Quarto 2b3c4d5e (2)")   // o Android renomeia o serviço que volta
        achar(volta); resolver(volta, "192.168.1.70", "Quarto", "2b3c4d5e")
        assertEquals(1, textos(a.window.decorView).count { it.text.toString() == "Quarto" })
        comTexto(a, s(R.string.cel_achada, "192.168.1.70"))
        assertTrue(todos(a).none { it == s(R.string.cel_achada, "192.168.1.60") })
    }

    /** Mesmo sem aviso de "perdeu", a TV com o mesmo id em outro IP troca de linha em vez de duplicar. */
    @Test fun sameIdOnNewIpReplacesTheLine() {
        val a = lista()
        val um = servico("Quarto 2b3c4d5e"); val dois = servico("Quarto 2b3c4d5e (2)")
        achar(um); resolver(um, "192.168.1.60", "Quarto", "2b3c4d5e")
        achar(dois); resolver(dois, "192.168.1.70", "Quarto", "2b3c4d5e")
        assertEquals(1, textos(a.window.decorView).count { it.text.toString() == "Quarto" })
        comTexto(a, s(R.string.cel_achada, "192.168.1.70"))
    }

    /** Duas TVs: uma sai, a outra fica. */
    @Test fun oneOfTwoTvsLeavesTheOtherStays() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d")
        achar(quarto); resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        achar(sala); resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        buscas().single().onServiceLost(quarto)
        ShadowLooper.idleMainLooper()
        comTexto(a, "Sala")
        assertTrue(todos(a).none { it == "Quarto" })
    }

    // ------------------------------------------------------------------ 24/12/2026: resolução que nunca responde, busca antiga

    /** O serviço que some no meio da resolução (o Android pode nunca responder) não segura a TV seguinte. */
    @Test fun serviceThatVanishesWhileResolvingFreesTheQueue() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d")
        achar(quarto); achar(sala)
        buscas().single().onServiceLost(quarto)
        ShadowLooper.idleMainLooper()
        assertEquals("a próxima começa sem esperar a que sumiu", 1, resolucoes(sala).size)
        resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        comTexto(a, "Sala")
        // A resposta atrasada da que sumiu não a traz de volta.
        resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        assertTrue(todos(a).none { it == "Quarto" })
    }

    /** Resolução sem resposta nenhuma: em 10 s a fila anda; se a resposta vier depois, a TV aparece e a fila não anda em dobro. */
    @Test fun resolveWithoutAnswerGivesUpAfterTenSeconds() {
        val a = lista()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d"); val pais = servico("Pais 3c4d5e6f")
        achar(quarto); achar(sala); achar(pais)
        ShadowLooper.idleMainLooper(9, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue("ainda esperando a primeira", resolucoes(sala).isEmpty())
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(1, resolucoes(sala).size)
        resolver(quarto, "192.168.1.60", "Quarto", "2b3c4d5e")
        comTexto(a, "Quarto")
        assertTrue("a resposta atrasada não pode soltar a terceira com a segunda no ar", resolucoes(pais).isEmpty())
        resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        assertEquals(1, resolucoes(pais).size)
    }

    /** Sair da tela no meio de uma resolução e voltar: a busca nova resolve de novo, sem esperar a antiga. */
    @Test fun comingBackResolvesAgain() {
        val c = Robolectric.buildActivity(TvsActivity::class.java).setup()
        val a = c.get()
        val quarto = servico("Quarto 2b3c4d5e"); val sala = servico("Sala 1a2b3c4d")
        achar(quarto)   // nunca responde
        c.pause(); ShadowLooper.idleMainLooper()
        c.resume(); ShadowLooper.idleMainLooper()
        achar(sala)
        assertEquals("a TV achada na volta esperou a resolução de antes", 1, resolucoes(sala).size)
        resolver(sala, "192.168.1.61", "Sala", "1a2b3c4d")
        comTexto(a, "Sala")
    }

    /** A falha atrasada de uma busca já trocada não derruba a busca nova nem mostra o aviso. */
    @Test fun lateFailureOfAnOldSearchDoesNotTouchTheNewOne() {
        val c = Robolectric.buildActivity(TvsActivity::class.java).setup()
        val a = c.get()
        val antiga = buscas().single()
        c.pause(); c.resume(); ShadowLooper.idleMainLooper()
        antiga.onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        assertTrue("a busca nova está no ar", todos(a).none { it == s(R.string.cel_busca_falhou) })
        c.pause(); ShadowLooper.idleMainLooper()
        assertTrue("a busca nova continuou depois de sair da tela", buscas().none { it !== antiga })
    }

    // ------------------------------------------------------------------ a busca não começa

    /** Wi-Fi desligado ou serviço do sistema ocupado: o aviso diz o que fazer, em vez de só a lista vazia. */
    @Test fun searchThatFailsToStartSaysSoAndOffersRetryAndTypingTheAddress() {
        val a = lista()
        assertTrue(todos(a).none { it == s(R.string.cel_busca_falhou) })
        buscas().single().onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        comTexto(a, s(R.string.cel_busca_falhou))
        comTexto(a, s(R.string.cel_enviar_de_novo))
        comTexto(a, s(R.string.cel_digitar_ip))
    }

    @Test fun retryStartsANewSearchAndClearsTheNotice() {
        val a = lista()
        val morta = buscas().single()
        morta.onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        (comTexto(a, s(R.string.cel_enviar_de_novo))).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(todos(a).none { it == s(R.string.cel_busca_falhou) })
        // A que falhou nunca foi registrada no sistema (não se para): o Robolectric só a deixa na lista. Há uma nova, diferente.
        assertTrue("sem busca nova: ${buscas().size}", buscas().size == 2 && buscas().last() !== morta)
    }

    /** Ligar o Wi-Fi nos ajustes e voltar: a busca recomeça sozinha, então o aviso da busca que falhou sai da tela. */
    @Test fun comingBackWithTheNetworkOnClearsTheNotice() {
        val c = Robolectric.buildActivity(TvsActivity::class.java).setup()
        val a = c.get()
        buscas().single().onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        comTexto(a, s(R.string.cel_busca_falhou))
        c.pause(); c.resume(); ShadowLooper.idleMainLooper()
        assertTrue("o aviso ficou com a busca nova no ar", todos(a).none { it == s(R.string.cel_busca_falhou) })
    }

    @Test fun typedHomeAddressOpensThePanelWithThePin() {
        val a = lista()
        buscas().single().onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        comTexto(a, s(R.string.cel_digitar_ip)).performClick()
        ShadowLooper.idleMainLooper()
        val d = ultimoDialogo()
        val campo = acharNa(d.window!!.decorView, android.widget.EditText::class.java) ?: error("sem campo de endereço")
        campo.setText(" 192.168.1.77 ")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
        val i = shadowOf(a).nextStartedActivity ?: error("o painel não abriu")
        assertEquals(PainelActivity::class.java.name, i.component?.className)
        assertEquals("192.168.1.77", i.getStringExtra(PainelActivity.EXTRA_IP))
    }

    @Test fun typedAddressOutsideTheHomeNetworkIsRefused() {
        val a = lista()
        buscas().single().onStartDiscoveryFailed(tipo, 0)
        ShadowLooper.idleMainLooper()
        comTexto(a, s(R.string.cel_digitar_ip)).performClick()
        ShadowLooper.idleMainLooper()
        val d = ultimoDialogo()
        acharNa(d.window!!.decorView, android.widget.EditText::class.java)!!.setText("8.8.8.8")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
        assertNull("não abre nada", shadowOf(a).nextStartedActivity)
        assertEquals(s(R.string.cel_ip_invalido), shadowOf(ultimoDialogo()).message.toString())
    }
}
