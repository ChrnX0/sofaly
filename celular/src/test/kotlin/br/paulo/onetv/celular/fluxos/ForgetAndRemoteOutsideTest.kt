package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.quicksettings.Tile
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.TextView
import br.paulo.onetv.celular.ApiTv
import br.paulo.onetv.celular.ChaveAparelho
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.ControleBloco
import br.paulo.onetv.celular.ControleNotificacao
import br.paulo.onetv.celular.PainelActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.TeclaRecebedor
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.shadows.ShadowBroadcastReceiver
import org.robolectric.shadows.ShadowLooper

/**
 * Checklist do app do celular, itens 404 (esquecer uma TV), 410 (controle na notificação) e 411 (bloco nas
 * Configurações rápidas), de ponta a ponta (03/12/2026): a TvsActivity, a ControleActivity, o TeclaRecebedor e o
 * ControleBloco de verdade, com a [TvFalsa] no lugar da TV.
 *
 * Costuras: a notificação sai do NotificationManager do Robolectric e os botões dela são disparados pelo próprio
 * PendingIntent (o recebedor ganha um goAsync() de verdade; chamar onReceive à mão daria null). O bloco usa o
 * startActivityAndCollapse(PendingIntent) no Android 14, que fala com o IQSService do sistema: o teste põe um
 * IQSService de mentira (Proxy) no campo mService e guarda o PendingIntent que o bloco mandaria abrir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ForgetAndRemoteOutsideTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int, vararg a: Any) = app.getString(id, *a)
    private var tvFalsa: TvFalsa? = null
    private val base = "https://127.0.0.1:8444/"
    private val chaveDeAparelho = "ab".repeat(32)

    @Before fun preparar() {
        FakeKeystore.install()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // O recebedor do manifesto não tem intent-filter (só o próprio app manda): o Robolectric só entrega broadcast a
        // recebedores registrados, então o teste registra um TeclaRecebedor de verdade para a ação da notificação.
        app.registerReceiver(TeclaRecebedor(), IntentFilter(ControleNotificacao.ACAO), Context.RECEIVER_NOT_EXPORTED)
    }

    @After fun parar() {
        TvFalsa.drenar()
        tvFalsa?.parar()
        CookieManager.getInstance().removeAllCookies(null)
    }

    // ------------------------------------------------------------------ ajudas

    private fun textos(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun todos(a: Activity) = textos(a.window.decorView).map { it.text.toString() }

    private fun comTexto(a: Activity, t: String): TextView =
        textos(a.window.decorView).firstOrNull { it.text.toString() == t } ?: error("sem \"$t\": ${todos(a)}")

    private fun linha(a: Activity, titulo: String): View = comTexto(a, titulo).parent as View

    private fun ultimoDialogo(): AlertDialog = ShadowAlertDialog.getLatestAlertDialog() ?: error("nenhum diálogo")

    private fun nm() = app.getSystemService(NotificationManager::class.java)
    private fun notificacao(): Notification? = shadowOf(nm()).getNotification(ControleNotificacao.ID)

    private fun prefs(nome: String) = app.getSharedPreferences(nome, Context.MODE_PRIVATE)

    private fun teclas() = tvFalsa!!.pedidos.filter { it.caminho == "/api/tela/tecla" }

    /** A TV salva pelo QR no https da TvFalsa: o mesmo fp, o mesmo ip 127.0.0.1. */
    private fun sala(): Pareamento.Tv = Pareamento.Tv("Sala", "127.0.0.1", tvFalsa!!.fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }

    private fun quarto(ip: String = "192.168.0.20", casa: String = ""): Pareamento.Tv =
        Pareamento.Tv("Quarto", ip, "f".repeat(64), "", "bbbb0002", casa).also { Tvs.guardar(app, it) }

    /** A TvFalsa ligada como a TV de verdade responde a uma sessão aberta sem PIN. */
    private fun tvNoAr(): TvFalsa = TvFalsa().also { f ->
        tvFalsa = f
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        f.responder("/api/tela/tecla", """{"ok":true}""")
        f.responder("/api/aparelho/emitir", """{"precisaPin":true}""", 403)
        f.responder("/api/relay/parear", """{"precisaPin":true}""", 403)
    }

    /** Tudo que o app guarda por TV, como fica depois de usar o controle, a chave de aparelho e o relay. */
    private fun comTudoGuardado(tv: Pareamento.Tv) {
        val k = Pareamento.chave(tv)
        assertTrue("o chaveiro de teste falhou", ChaveAparelho.guardar(app, tv, chaveDeAparelho))
        prefs("aparelho").edit().putString("ip:${tv.casa}|${tv.ip}", "antiga").commit()
        prefs("relay").edit().putString("tv:$k", """{"id":"relay-$k","x":"AAAA"}""").commit()
        prefs("controle").edit().putBoolean("fora_perguntou:$k", true).commit()
        CookieManager.getInstance().setCookie("https://${tv.ip}:8444/", "painel_sessao=s-${tv.id}")
    }

    private fun abrirControle(tv: Pareamento.Tv?) = Robolectric.buildActivity(ControleActivity::class.java,
        Intent(app, ControleActivity::class.java).apply { tv?.let { putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(it)) } })

    /** O botão [i] da notificação, apertado como o Android aperta: o PendingIntent dele. */
    private fun apertar(n: Notification, i: Int) { n.actions[i].actionIntent.send() }

    /** O TeclaRecebedor registrado e o último goAsync() dele (terminado = o processo foi liberado). */
    private fun recebedor(): ShadowBroadcastReceiver {
        val r: BroadcastReceiver = shadowOf(app).registeredReceivers.single { it.broadcastReceiver is TeclaRecebedor }.broadcastReceiver
        return Shadow.extract(r)
    }

    private fun terminou(): Boolean {
        val p = recebedor().originalPendingResult ?: return false
        return Shadow.extract<ShadowBroadcastPendingResult>(p).future.isDone
    }

    /** O bloco do Android 14 com um IQSService de mentira: devolve o PendingIntent que o bloco mandou abrir. */
    private fun bloco(): Pair<ControleBloco, () -> PendingIntent?> {
        val b = Robolectric.setupService(ControleBloco::class.java)
        var aberto: PendingIntent? = null
        val iqs = Class.forName("android.service.quicksettings.IQSService")
        val falso = java.lang.reflect.Proxy.newProxyInstance(iqs.classLoader, arrayOf(iqs)) { _, m, args ->
            if (m.name == "startActivity") aberto = args?.getOrNull(1) as? PendingIntent
            when (m.returnType) {
                java.lang.Boolean.TYPE -> false
                Integer.TYPE -> 0
                else -> null
            }
        }
        android.service.quicksettings.TileService::class.java.getDeclaredField("mService").apply { isAccessible = true }.set(b, falso)
        return b to { aberto }
    }

    // ------------------------------------------------------------------ 404: esquecer uma TV

    /** Segurar a linha da TV pergunta antes; "Cancelar" não mexe em nada. */
    @Test fun forgetAsksFirstAndCancelKeepsEverything() {
        tvNoAr()
        val a = sala(); quarto()
        comTudoGuardado(a)
        ApiTv.lembrar(app, a)
        ControleNotificacao.mostrar(app, a)
        val lista = Robolectric.buildActivity(TvsActivity::class.java).setup().get()
        assertTrue(linha(lista, "Sala").performLongClick())
        val d = ultimoDialogo()
        assertEquals("Sala", shadowOf(d).title.toString())
        assertEquals(s(R.string.cel_esquecer_explica) + "\n\n127.0.0.1", shadowOf(d).message.toString())
        assertEquals(s(R.string.cel_esquecer), d.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals(s(android.R.string.cancel), d.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(setOf("Sala", "Quarto"), Tvs.lista(app).map { it.nome }.toSet())
        assertTrue(todos(lista).contains("Sala"))
        assertEquals(chaveDeAparelho, ChaveAparelho.ler(app, a))
        assertTrue(prefs("relay").contains("tv:id:aaaa0001"))
        assertEquals("id:aaaa0001", prefs("controle").getString("ultima", null))
        assertNotNull(notificacao())
        assertTrue(tvFalsa!!.pedidos.isEmpty())
    }

    /**
     * Esquecer a última TV usada: some da lista, e com ela a chave de aparelho (a nova e a do formato antigo), as chaves
     * do relay, a "última TV", a notificação do controle, o "já perguntou fora de casa" e o cookie da sessão do painel.
     * Só no celular: nenhum pedido vai à TV (quem revoga o acesso é o painel da TV, em "Celulares com acesso").
     */
    @Test fun forgetLastUsedTvClearsItsAccessAndNotification() {
        tvNoAr()
        val a = sala(); val b = quarto()
        comTudoGuardado(a); comTudoGuardado(b)
        ApiTv.lembrar(app, a)
        ControleNotificacao.mostrar(app, a)
        assertNotNull(notificacao())
        val lista = Robolectric.buildActivity(TvsActivity::class.java).setup().get()
        linha(lista, "Sala").performLongClick()
        ultimoDialogo().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse("a linha da TV esquecida ficou", todos(lista).contains("Sala"))
        assertTrue(todos(lista).contains("Quarto"))
        assertEquals(listOf("Quarto"), Tvs.lista(app).map { it.nome })
        assertFalse(prefs("aparelho").contains("id:aaaa0001"))
        assertFalse(prefs("aparelho").contains("ip:|127.0.0.1"))
        assertNull(ChaveAparelho.ler(app, a))
        assertFalse(prefs("relay").contains("tv:id:aaaa0001"))
        assertFalse(prefs("controle").contains("ultima"))
        assertNull(ApiTv.ultima(app))
        assertNull("a notificação do controle ficou para uma TV esquecida", notificacao())
        assertFalse("o \"já perguntou fora de casa\" ficou", prefs("controle").contains("fora_perguntou:id:aaaa0001"))
        val cookie = CookieManager.getInstance().getCookie(base).orEmpty()
        assertFalse("o cookie da sessão da TV esquecida ficou: $cookie", cookie.contains("s-aaaa0001"))
        // A outra TV continua inteira.
        assertEquals(chaveDeAparelho, ChaveAparelho.ler(app, b))
        assertTrue(prefs("relay").contains("tv:id:bbbb0002"))
        assertTrue(prefs("controle").getBoolean("fora_perguntou:id:bbbb0002", false))
        assertTrue(CookieManager.getInstance().getCookie("https://192.168.0.20:8444/").orEmpty().contains("s-bbbb0002"))
        assertTrue("esquecer não fala com a TV", tvFalsa!!.pedidos.isEmpty())
    }

    /** Esquecer outra TV (não a última usada): a notificação e a "última TV" ficam. */
    @Test fun forgetOtherTvKeepsNotificationAndLastTv() {
        tvNoAr()
        val a = sala(); val b = quarto()
        comTudoGuardado(b)
        ApiTv.lembrar(app, a)
        ControleNotificacao.mostrar(app, a)
        val lista = Robolectric.buildActivity(TvsActivity::class.java).setup().get()
        linha(lista, "Quarto").performLongClick()
        assertEquals("Quarto", shadowOf(ultimoDialogo()).title.toString())
        ultimoDialogo().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(listOf("Sala"), Tvs.lista(app).map { it.nome })
        assertEquals(a, ApiTv.ultima(app))
        assertNotNull(notificacao())
        assertNull(ChaveAparelho.ler(app, b))
        assertFalse(prefs("relay").contains("tv:id:bbbb0002"))
    }

    /**
     * Duas casas com o mesmo IP (192.168.0.20 nas duas): o cookie do WebView é por endereço, então esquecer a TV de uma
     * casa não pode deslogar a TV da outra casa que ainda está salva.
     */
    @Test fun forgetKeepsCookieOfAnotherSavedTvOnSameIp() {
        tvNoAr()
        val casaA = quarto("192.168.0.20", "Praia")
        val casaB = Pareamento.Tv("Sala da praia", "192.168.0.20", "e".repeat(64), "", "cccc0003", "Cidade").also { Tvs.guardar(app, it) }
        CookieManager.getInstance().setCookie("https://192.168.0.20:8444/", "painel_sessao=comum")
        Tvs.esquecer(app, casaA)
        assertEquals(listOf(casaB), Tvs.lista(app))
        assertTrue(CookieManager.getInstance().getCookie("https://192.168.0.20:8444/").orEmpty().contains("painel_sessao=comum"))
    }

    /** Esquecer a última TV salva: a lista mostra o "nenhuma TV ainda", e o bloco rápido passa a abrir a lista. */
    @Test fun forgetLastSavedTvShowsEmptyListAndTileOpensList() {
        tvNoAr()
        val a = sala()
        ApiTv.lembrar(app, a)
        ControleNotificacao.mostrar(app, a)
        val lista = Robolectric.buildActivity(TvsActivity::class.java).setup().get()
        linha(lista, "Sala").performLongClick()
        ultimoDialogo().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(todos(lista).contains(s(R.string.cel_vazio)))
        assertTrue(Tvs.lista(app).isEmpty())
        assertNull(notificacao())

        val (b, aberto) = bloco()
        b.onClick()
        val i = shadowOf(aberto() ?: error("o bloco não abriu nada")).savedIntent
        assertEquals(TvsActivity::class.java.name, i.component?.className)
    }

    /**
     * Esquecer limpa o que o ApiTv lembra desta TV só na memória (TV que recusou a chave, recusou o relay): lida de novo
     * pelo QR no mesmo processo, o app pede a chave de aparelho de novo, em vez de esperar o app fechar.
     */
    @Test fun forgetLetsRepairedTvAskForDeviceKeyAgain() {
        val f = tvNoAr()
        // Uma TV que recusa a chave de vez (403 sem precisaPin): o ApiTv para de pedir neste processo.
        f.responder("/api/aparelho/emitir", """{"erro":"recusado"}""", 403)
        // Um id só deste teste: o ApiTv é um object e o que ele lembra por TV atravessa os testes do mesmo processo.
        val a = Pareamento.Tv("Sala", "127.0.0.1", f.fp, "", "dddd0004", "").also { Tvs.guardar(app, it) }
        CookieManager.getInstance().setCookie(base, "painel_sessao=x")
        assertEquals(200, ApiTv.estado(a).codigo)
        assertTrue(TvFalsa.esperar { f.pedidos.any { it.caminho == "/api/aparelho/emitir" } })
        assertEquals(200, ApiTv.estado(a).codigo)
        assertEquals("recusou de vez: não pede de novo", 1, f.pedidos.count { it.caminho == "/api/aparelho/emitir" })

        Tvs.esquecer(app, a)
        Tvs.guardar(app, a)   // o QR da mesma TV lido de novo
        CookieManager.getInstance().setCookie(base, "painel_sessao=y")
        assertEquals(200, ApiTv.estado(a).codigo)
        assertEquals("depois de esquecer e ler o QR, pede a chave de novo", 2, f.pedidos.count { it.caminho == "/api/aparelho/emitir" })
    }

    // ------------------------------------------------------------------ 410: controle na notificação

    /** Abrir o controle deixa a notificação da TV: título, texto, tela bloqueada, canal discreto, 3 botões e o toque. */
    @Test fun remoteLeavesNotificationForThatTv() {
        tvNoAr()
        val tv = sala()
        abrirControle(tv).setup()
        assertEquals("id:aaaa0001", prefs("controle").getString("ultima", null))
        val n = notificacao() ?: error("sem notificação")
        assertEquals("Sala", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(s(R.string.cel_notif_texto), n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertEquals("controle", n.channelId)
        val canal = nm().getNotificationChannel("controle") ?: error("sem canal")
        assertEquals(NotificationManager.IMPORTANCE_LOW, canal.importance)
        assertEquals(s(R.string.cel_notif_canal), canal.name.toString())
        assertEquals(Notification.VISIBILITY_PUBLIC, canal.lockscreenVisibility)
        assertEquals(listOf(s(R.string.cel_ctrl_vol_menos), s(R.string.cel_ctrl_play), s(R.string.cel_ctrl_vol_mais)),
            n.actions.map { it.title.toString() })
        val toque = shadowOf(n.contentIntent).savedIntent
        assertEquals(ControleActivity::class.java.name, toque.component?.className)
        assertEquals("id:aaaa0001", toque.getStringExtra(ControleActivity.EXTRA_CHAVE))
        // Os botões vão ao recebedor do próprio app.
        n.actions.forEach {
            val i = shadowOf(it.actionIntent).savedIntent
            assertEquals(TeclaRecebedor::class.java.name, i.component?.className)
            assertEquals(ControleNotificacao.ACAO, i.action)
        }
    }

    /** Com o controle fechado, cada botão manda a tecla certa para a TV, com a sessão e os cabeçalhos do painel. */
    @Test fun notificationButtonsSendKeysWithAppClosed() {
        val f = tvNoAr()
        val tv = sala()
        CookieManager.getInstance().setCookie(base, "painel_sessao=abc")
        val c = abrirControle(tv).setup()
        val n = notificacao() ?: error("sem notificação")
        c.pause().stop().destroy()
        f.pedidos.clear()

        apertar(n, 1)
        assertTrue("a tecla não chegou", TvFalsa.esperar { teclas().size == 1 })
        val p = teclas().single()
        assertEquals("POST", p.metodo)
        assertEquals("play", JSONObject(p.corpo).getString("tecla"))
        assertEquals(1, JSONObject(p.corpo).length())
        assertEquals("1", p.cabecalhos["x-painel"])
        assertEquals("https://127.0.0.1:8444", p.cabecalhos["origin"])
        assertEquals("application/json", p.cabecalhos["content-type"])
        assertTrue(p.cabecalhos["cookie"].orEmpty().contains("painel_sessao=abc"))
        assertTrue("o goAsync não terminou", TvFalsa.esperar { terminou() })

        apertar(n, 0)
        assertTrue(TvFalsa.esperar { teclas().size == 2 })
        assertEquals("volume-", JSONObject(teclas()[1].corpo).getString("tecla"))
        apertar(n, 2)
        assertTrue(TvFalsa.esperar { teclas().size == 3 })
        assertEquals("volume+", JSONObject(teclas()[2].corpo).getString("tecla"))
    }

    /** Sessão caída (401): o botão da notificação avisa que é preciso entrar de novo, em vez de ficar mudo. */
    @Test fun notificationButtonWarnsWhenSessionExpired() {
        val f = tvNoAr()
        f.responder("/api/tela/tecla", """{"erro":"entrar"}""", 401)
        val tv = sala()
        ApiTv.lembrar(app, tv)
        ControleNotificacao.mostrar(app, tv)
        apertar(notificacao()!!, 1)
        assertTrue("a tecla não chegou", TvFalsa.esperar { teclas().size == 1 })
        assertTrue("o goAsync não terminou", TvFalsa.esperar { terminou() })
        ShadowLooper.idleMainLooper()
        assertEquals(s(R.string.cel_ctrl_entrar), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    /** Só as teclas da notificação passam: outra tecla ou outra ação não mandam nada. */
    @Test fun receiverIgnoresOtherKeysAndActions() {
        val f = tvNoAr()
        ApiTv.lembrar(app, sala())
        fun mandar(acao: String, tecla: String?) = app.sendBroadcast(Intent(acao).setPackage(app.packageName)
            .apply { tecla?.let { putExtra(ControleNotificacao.EXTRA_TECLA, it) } })
        mandar(ControleNotificacao.ACAO, "dormir")
        mandar(ControleNotificacao.ACAO, "ligar")
        mandar(ControleNotificacao.ACAO, null)
        mandar("br.paulo.onetv.celular.OUTRA", "play")
        TvFalsa.esperar(800) { false }
        assertTrue(f.pedidos.isEmpty())
        assertFalse("tecla recusada não segura o processo", recebedor().wentAsync())
    }

    /** Sem "última TV" (nunca abriu o controle, ou esqueceu): o botão não manda nada a ninguém. */
    @Test fun receiverWithoutLastTvDoesNothing() {
        val f = tvNoAr()
        sala()
        app.sendBroadcast(Intent(ControleNotificacao.ACAO).setPackage(app.packageName).putExtra(ControleNotificacao.EXTRA_TECLA, "play"))
        TvFalsa.esperar(800) { false }
        assertTrue(f.pedidos.isEmpty())
    }

    /** TV desligada e sem as chaves do relay: o botão não derruba o app e libera o processo. */
    @Test fun receiverWithTvOffDoesNotCrash() {
        val f = tvNoAr()
        val tv = sala()
        ApiTv.lembrar(app, tv)
        ControleNotificacao.mostrar(app, tv)
        f.parar()
        apertar(notificacao()!!, 1)
        assertTrue("o goAsync não terminou com a TV desligada", TvFalsa.esperar(10_000) { terminou() })
        assertTrue(f.pedidos.isEmpty())
    }

    /** Vários toques seguidos na notificação chegam à TV na ordem em que foram dados (uma fila só, como no controle). */
    @Test fun notificationKeysArriveInOrder() {
        val f = tvNoAr()
        val tv = sala()
        ApiTv.lembrar(app, tv)
        ControleNotificacao.mostrar(app, tv)
        val n = notificacao()!!
        val ordem = listOf(0, 1, 2, 2, 0, 1, 2, 0, 0, 1, 2, 1)
        ordem.forEach { apertar(n, it) }
        assertTrue(TvFalsa.esperar(20_000) { teclas().size == ordem.size })
        val nomes = listOf("volume-", "play", "volume+")
        assertEquals(ordem.map { nomes[it] }, teclas().map { JSONObject(it.corpo).getString("tecla") })
    }

    /**
     * Tecla que esperou mais de [TeclaRecebedor.ESPERA_MAX_MS] na fila (TV fora do ar segurando o envio anterior) é
     * jogada fora e o goAsync termina: vários toques seguidos não passam do prazo do Android para o receiver.
     */
    @Test fun staleNotificationKeyIsDroppedAndReceiverFinishes() {
        tvNoAr()
        val tv = sala()
        ApiTv.lembrar(app, tv)
        ControleNotificacao.mostrar(app, tv)
        val n = notificacao()!!
        val trava = java.util.concurrent.CountDownLatch(1)
        ApiTv.emOrdem { trava.await(10, java.util.concurrent.TimeUnit.SECONDS) }   // a fila ocupada por um envio lento
        apertar(n, 1)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(TeclaRecebedor.ESPERA_MAX_MS + 1_000))
        trava.countDown()
        val acabou = java.util.concurrent.CountDownLatch(1)
        ApiTv.emOrdem { acabou.countDown() }
        assertTrue(acabou.await(10, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("a tecla velha não pode chegar na TV", teclas().isEmpty())
        assertTrue("o goAsync tem de terminar", TvFalsa.esperar(5_000) { terminou() })
    }

    // ------------------------------------------------------------------ 411: bloco nas Configurações rápidas

    /** O bloco aparece como "Controle da TV", sem estado de ligado (é um atalho). */
    @Test fun tileShowsLabel() {
        val (b, _) = bloco()
        b.onStartListening()
        assertEquals(s(R.string.cel_bloco), b.qsTile.label.toString())
        assertEquals(Tile.STATE_INACTIVE, b.qsTile.state)
    }

    /** Primeiro uso (nenhuma TV usada no controle): o bloco abre a lista de TVs, numa tarefa nova. */
    @Test fun tileWithoutTvOpensList() {
        val (b, aberto) = bloco()
        b.onClick()
        val i = shadowOf(aberto() ?: error("o bloco não abriu nada")).savedIntent
        assertEquals(TvsActivity::class.java.name, i.component?.className)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    /** Com uma TV usada: abre o controle, que sem chave na Intent fala com a última TV (o nome dela no topo). */
    @Test fun tileWithLastTvOpensRemoteOfThatTv() {
        tvNoAr()
        sala(); quarto()
        ApiTv.lembrar(app, Tvs.lista(app).first { it.nome == "Sala" })
        val (b, aberto) = bloco()
        b.onClick()
        val i = shadowOf(aberto() ?: error("o bloco não abriu nada")).savedIntent
        assertEquals(ControleActivity::class.java.name, i.component?.className)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertNull(i.getStringExtra(ControleActivity.EXTRA_CHAVE))
        val c = Robolectric.buildActivity(ControleActivity::class.java, i).setup().get()
        assertFalse(c.isFinishing)
        assertTrue(todos(c).contains("Sala"))
        assertFalse(todos(c).contains("Quarto"))
    }

    /** A última TV foi salva sem o QR (sem certificado): o controle nativo não serve, abre o painel e fecha. */
    @Test fun tileLastTvWithoutCertificateOpensPanel() {
        val tv = Pareamento.Tv("Antiga", "192.168.0.30").also { Tvs.guardar(app, it) }
        ApiTv.lembrar(app, tv)
        val (b, aberto) = bloco()
        b.onClick()
        val i = shadowOf(aberto() ?: error("o bloco não abriu nada")).savedIntent
        val c = Robolectric.buildActivity(ControleActivity::class.java, i).setup().get()
        assertTrue(c.isFinishing)
        val painel = shadowOf(c).nextStartedActivity ?: error("o painel não abriu")
        assertEquals(PainelActivity::class.java.name, painel.component?.className)
        assertEquals("192.168.0.30", painel.getStringExtra(PainelActivity.EXTRA_IP))
        assertEquals(Pareamento.chave(tv), painel.getStringExtra(PainelActivity.EXTRA_CHAVE))
    }
}
