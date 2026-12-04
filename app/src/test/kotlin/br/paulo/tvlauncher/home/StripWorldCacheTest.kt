package br.paulo.tvlauncher.home

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Os cards de cada mundo ficam guardados para a volta (StripLayer, 04/12/2026): ▲▼ entre mundos já vistos não cria views.
 * Muda um item (outro objeto: nome, ícone, progresso ou etiqueta novos) e o mundo é refeito, como antes.
 * O número de [medirTroca] sai no log do teste (System.err) para comparar com e sem a guarda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class StripWorldCacheTest {
    @After fun voltar() { HomeDrawDebug.comando(null) }

    private fun itens(prefixo: String, n: Int) = (0 until n).map { i ->
        if (i % 2 == 0) HomeCruz.Item("app:$prefixo.$i", "App $prefixo $i", "", ColorDrawable(0xFF336699.toInt() + i), abrir = {})
        else HomeCruz.Item("sofaly:$prefixo$i", "Item $prefixo $i", "", IconeCruz(IconeCruz.Tipo.TV, IconeCruz.Estilo.LINHA), abrir = {},
            progresso = if (i == 1) 0.4f else null)
    }

    private fun montar(): Pair<StripLayer, List<HomeCruz.Categoria>> {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val strip = StripLayer(act)
        act.setContentView(strip, ViewGroup.LayoutParams(1920, 1080))
        val mundos = CruzLogica.Categoria.entries.take(2)
        val cats = mundos.mapIndexed { i, m -> HomeCruz.Categoria(m, "Mundo $i", ColorDrawable(0), itens("m$i", 14)) }
        return strip to cats
    }

    private fun raizes(strip: StripLayer): List<View> = (0 until strip.childCount).map { strip.getChildAt(it) }

    @Test fun voltaComOsMesmosCards() {
        val (strip, cats) = montar()
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = 0)
        val primeiro = raizes(strip)
        strip.mostrar(cats, 1, 0, focada = true, animar = false, direcao = 1)
        val segundo = raizes(strip)
        assertTrue("o outro mundo tem cards próprios", segundo.any { it !in primeiro })
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = -1)
        val volta = raizes(strip)
        assertEquals("mesmo número de filhos na volta", primeiro.size, volta.size)
        for (i in primeiro.indices) assertSame("filho $i é o mesmo da 1ª vez", primeiro[i], volta[i])
        assertTrue("os cards da volta estão à vista", strip.cardsVisiveis().isNotEmpty())
    }

    @Test fun itemNovoRefazOMundo() {
        val (strip, cats) = montar()
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = 0)
        val primeiro = raizes(strip)
        strip.mostrar(cats, 1, 0, focada = true, animar = false, direcao = 1)
        // o mesmo mundo com um item trocado (outro objeto, mesmo id: o nome mudou)
        val c0 = cats[0]
        val novo = c0.itens.toMutableList().also { val k = it[3]; it[3] = HomeCruz.Item(k.id, "Outro nome", k.sub, k.icone, k.abrir) }
        val cats2 = listOf(HomeCruz.Categoria(c0.cat, c0.nome, c0.icone, novo), cats[1])
        strip.mostrar(cats2, 0, 0, focada = true, animar = false, direcao = -1)
        val volta = raizes(strip)
        assertTrue("item novo: os cards são refeitos", volta.filter { it !in primeiro }.size >= 14)
    }

    @Test fun mesmoConteudoEmObjetoNovoVolta() {
        val (strip, cats) = montar()
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = 0)
        val card = strip.cardsVisiveis().first()
        strip.mostrar(cats, 1, 0, focada = true, animar = false, direcao = 1)
        // a HOME atualizou (HomeCruz.definir): objetos novos, mesmo conteúdo
        val cats2 = cats.map { c -> HomeCruz.Categoria(c.cat, c.nome, c.icone, c.itens.map { HomeCruz.Item(it.id, it.nome, it.sub, it.icone, it.abrir, progresso = it.progresso) }) }
        strip.mostrar(cats2, 0, 0, focada = true, animar = false, direcao = -1)
        assertSame("mesmo conteúdo: o card guardado volta", card, strip.cardsVisiveis().first())
    }

    @Test fun desligadaRefazSempre() {
        HomeDrawDebug.comando("guardar_cards")
        val (strip, cats) = montar()
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = 0)
        val card = strip.cardsVisiveis().first()
        strip.mostrar(cats, 1, 0, focada = true, animar = false, direcao = 1)
        strip.mostrar(cats, 0, 0, focada = true, animar = false, direcao = -1)
        assertNotSame("sem a guarda, o card é outro", card, strip.cardsVisiveis().first())
    }

    /** ▲▼ entre dois mundos de 14 cards, com e sem a guarda: tempo da troca (mostrar + layout) e alocação. */
    @Test fun medirTroca() {
        fun rodar(guardar: Boolean): Pair<Double, Long> {
            HomeDrawDebug.comando(if (guardar) null else "guardar_cards")
            val (strip, cats) = montar()
            // ThreadMXBean por reflexão (o java.lang.management não entra no classpath dos testes do Android)
            val mx = runCatching { Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null) }.getOrNull()
            val metodo = runCatching { Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType) }.getOrNull()
            val aloc: () -> Long = { if (mx != null && metodo != null) metodo.invoke(mx, Thread.currentThread().id) as Long else 0L }
            fun troca(i: Int) {
                strip.mostrar(cats, i % 2, 0, focada = true, animar = false, direcao = 1)
                strip.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
                strip.layout(0, 0, 1920, 1080)
            }
            for (i in 0 until 40) troca(i)   // aquece
            ShadowLooper.idleMainLooper()
            val n = 200
            val a0 = aloc(); val t0 = System.nanoTime()
            for (i in 0 until n) troca(i)
            val ms = (System.nanoTime() - t0) / 1e6 / n
            return ms to (aloc() - a0) / n
        }
        val (semMs, semB) = rodar(false)
        val (comMs, comB) = rodar(true)
        System.err.println("TROCA_DE_MUNDO 14 cards: sem guarda %.3f ms e %d B por troca; com guarda %.3f ms e %d B".format(semMs, semB, comMs, comB))
        assertTrue("a guarda não pode alocar mais que refazer", comB <= semB)
    }
}
