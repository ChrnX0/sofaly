package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.HomeCards
import br.paulo.tvlauncher.home.HomeCardsTv
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.LocalDate
import java.util.Locale

/**
 * Chaves dos cartões da tela inicial (checklist 271-274 / 535-537, 04/12/2026), provadas sem TV: com dado cadastrado, a
 * pílula ganha o texto só com a chave ligada; desligada, some. Mesma conta que a HomePills faz ao voltar à HOME.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class HomeCardsSwitchTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private lateinit var antes: Locale

    @Before fun prepara() {
        AppContext.app = ctx
        antes = Locale.getDefault()
        Locale.setDefault(Locale("pt", "BR"))
    }

    @After fun limpa() {
        Locale.setDefault(antes)
        Extras.prefs(ctx).edit().clear().commit()
        ctx.getSharedPreferences("cartoes_cache", 0).edit().clear().commit()
    }

    private fun chave(c: Extras.Chave, sim: Boolean) = Extras.prefs(ctx).edit().putBoolean(c.name, sim).commit()

    @Test fun contagemSoComAChaveLigada() {
        HomeCardsTv.editarContagens(ctx) { listOf(HomeCards.Contagem("Viagem", LocalDate.now().plusDays(3))) }
        assertTrue("ligada de fábrica", Extras.ligado(ctx, Extras.Chave.CARTAO_CONTAGEM))
        val texto = HomeCardsTv.textoContagem(ctx)
        assertNotNull(texto); assertTrue(texto!!, texto.contains("Viagem") && texto.contains("3"))
        chave(Extras.Chave.CARTAO_CONTAGEM, false)
        assertNull(HomeCardsTv.textoContagem(ctx))
    }

    @Test fun lembreteDaCasaSoComAChaveLigada() {
        HomeCardsTv.editarLembretes(ctx) { listOf(HomeCards.LembreteCasa("Lixo reciclável", HomeCards.TODOS_OS_DIAS, null)) }
        assertTrue(Extras.ligado(ctx, Extras.Chave.CARTAO_LEMBRETE_CASA))
        val l = HomeCardsTv.textosLembretes(ctx)
        assertEquals(1, l.size); assertTrue(l[0], l[0].contains("Lixo reciclável"))
        chave(Extras.Chave.CARTAO_LEMBRETE_CASA, false)
        assertEquals(emptyList<String>(), HomeCardsTv.textosLembretes(ctx))
    }

    /** A hora do lembrete segue o 12/24 h da TV, como o relógio ao lado (24/12/2026: ficava sempre em 24 h). */
    @Test fun horaDoLembreteSegueORelogio() {
        val fonte = TimeText.patternSource
        try {
            HomeCardsTv.editarLembretes(ctx) { listOf(HomeCards.LembreteCasa("Remédio", HomeCards.TODOS_OS_DIAS, 20 * 60)) }
            TimeText.patternSource = { "HH:mm" }
            assertTrue(HomeCardsTv.textosLembretes(ctx).single().endsWith(" · 20:00"))
            TimeText.patternSource = { "h:mm" }
            val t = HomeCardsTv.textosLembretes(ctx).single()
            assertTrue(t, t.endsWith(" · 8:00"))
        } finally { TimeText.patternSource = fonte }
    }

    @Test fun servicoForaDoArSoComAChaveLigada() {
        HomeCardsTv.editarServicos(ctx) { listOf(HomeCards.Servico("Jellyfin", "http://192.0.2.10:8096")) }
        ctx.getSharedPreferences("cartoes_cache", 0).edit().putInt("falhas:Jellyfin", HomeCards.FALHAS_PARA_AVISAR).commit()
        assertTrue(Extras.ligado(ctx, Extras.Chave.CARTAO_SERVICO))
        val t = HomeCardsTv.textoServicoFora(ctx)
        assertNotNull(t); assertTrue(t!!, t.contains("Jellyfin"))
        chave(Extras.Chave.CARTAO_SERVICO, false)
        assertNull(HomeCardsTv.textoServicoFora(ctx))
        // desligada também não testa (nenhum pedido de rede sai)
        assertEquals(false, HomeCardsTv.testarServicos(ctx, forcar = true))
    }

    @Test fun cotacaoDesligadaDeFabricaELigadaMostraAsDuasPrimeiras() {
        HomeCardsTv.definirMoedas(ctx, "USD,EUR")
        ctx.getSharedPreferences("cartoes_cache", 0).edit()
            .putString("cartao_cotacoes_cache", HomeCards.cotacoesParaTexto(listOf(
                HomeCards.Cotacao("USD", 5.78, "2026-12-03"), HomeCards.Cotacao("EUR", 6.21, "2026-12-03")))).commit()
        assertEquals("desligada de fábrica", false, Extras.ligado(ctx, Extras.Chave.CARTAO_COTACAO))
        assertNull(HomeCardsTv.textoCotacao(ctx))
        assertEquals("desligada não busca na Frankfurter", false, HomeCardsTv.atualizarCotacoes(ctx))
        chave(Extras.Chave.CARTAO_COTACAO, true)
        val t = HomeCardsTv.textoCotacao(ctx)
        assertNotNull(t); assertTrue(t!!, t.contains("5,78") && t.contains("6,21"))
    }

    @Test fun modoVisitaEscondeTodos() {
        HomeCardsTv.editarContagens(ctx) { listOf(HomeCards.Contagem("Viagem", LocalDate.now().plusDays(2))) }
        HomeCardsTv.editarLembretes(ctx) { listOf(HomeCards.LembreteCasa("Lixo reciclável", HomeCards.TODOS_OS_DIAS, null)) }
        assertNotNull(HomeCardsTv.textoContagem(ctx))
        br.paulo.tvlauncher.family.ModoVisita.definir(ctx, true)
        assertNull(HomeCardsTv.textoContagem(ctx))
        assertEquals(emptyList<String>(), HomeCardsTv.textosLembretes(ctx))
        br.paulo.tvlauncher.family.ModoVisita.definir(ctx, false)
        assertNotNull(HomeCardsTv.textoContagem(ctx))
    }
}
