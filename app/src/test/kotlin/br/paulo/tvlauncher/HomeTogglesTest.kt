package br.paulo.tvlauncher

import android.accounts.Account
import android.accounts.AccountManager
import android.graphics.drawable.ColorDrawable
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.RetrospectivaAno
import br.paulo.tvlauncher.games.Jogos
import br.paulo.tvlauncher.games.JogosTv
import br.paulo.tvlauncher.home.HomeAppLoader
import br.paulo.tvlauncher.input.VozFoco
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.CorDoFundo
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.Calendar

/**
 * Chaves da tela inicial provadas sem TV (checklist 267/532 Jogar, 265/530 agenda de todas as contas, 259/559 Sua TV
 * no ano, 245/526 cor do fundo, 561 modo jogo, 266/529 ler o foco; 04/12/2026): o mesmo caminho que a HOME, a agenda e o protetor usam, com a chave ligada e desligada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class HomeTogglesTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Before fun prepara() { AppContext.app = ctx }

    @Test fun categoriaJogarTiraOsJogosDaLinhaDeApps() {
        val jogo = Jogos.CONHECIDOS.keys.first()
        val itens = listOf(HomeAppLoader.Item(jogo, "Jogo", ColorDrawable()), HomeAppLoader.Item("com.exemplo.app", "App", ColorDrawable()))
        assertEquals("ligada de fábrica", true, Extras.ligado(ctx, Extras.Chave.CARD_JOGOS))
        assertEquals(listOf("com.exemplo.app"), HomeAppLoader.visible(ctx, itens, emptyMap()).map { it.pacote })
        Extras.definir(ctx, Extras.Chave.CARD_JOGOS, false)
        assertEquals(setOf(jogo, "com.exemplo.app"), HomeAppLoader.visible(ctx, itens, emptyMap()).map { it.pacote }.toSet())
    }

    @Test fun agendaDeTodasAsContasOuSoDoPerfil() {
        val am = shadowOf(AccountManager.get(ctx))
        am.addAccount(Account("ana@gmail.com", "com.google")); am.addAccount(Account("bia@gmail.com", "com.google"))
        Perfil.definirAtiva(ctx, "bia@gmail.com")
        assertEquals("ligada de fábrica: as duas", listOf("ana@gmail.com", "bia@gmail.com"), Agenda.contas(ctx))
        Extras.definir(ctx, Extras.Chave.AGENDA_TODAS, false)
        assertEquals("desligada: só a do perfil ativo", listOf("bia@gmail.com"), Agenda.contas(ctx))
    }

    @Test fun suaTvNoAnoSoEmDezembroEComAChave() {
        val dez = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 15, 20, 0, 0) }.timeInMillis
        // O ano já montado (cache do dia): 812 h de TV. A montagem real lê o UsageStatsManager, que só a TV tem.
        ctx.getSharedPreferences("retrospectiva", 0).edit().putString("ano", org.json.JSONObject().put("em", dez).put("ano", 2026)
            .put("min", 812 * 60L).put("apps", org.json.JSONArray(listOf("YouTube"))).put("canal", org.json.JSONObject.NULL).put("minCanal", 0L)
            .toString()).commit()
        val c = RetrospectivaAno.cartao(ctx, dez)
        assertNotNull("ligada de fábrica, em dezembro", c)
        assertEquals(true, c!!.second.contains("812"))
        val nov = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 15, 20, 0, 0) }.timeInMillis
        assertNull("fora de dezembro não aparece", RetrospectivaAno.cartao(ctx, nov))
        Extras.definir(ctx, Extras.Chave.RETROSPECTIVA_ANO, false)
        assertNull("desligada", RetrospectivaAno.cartao(ctx, dez))
    }

    @Test fun corDeDestaqueTiradaDoFundoSoComAChave() {
        val branco = 0xFFFFFFFF.toInt(); val laranja = 0xFFE07B39.toInt()
        Tema.definir(ctx, Tema.GALERIA)
        Extras.definirNumero(ctx, "cor_do_fundo", laranja)   // o que CorDoFundo.guardar grava quando a pintura do dia carrega
        assertEquals("desligada de fábrica: branco", branco, CorDoFundo.foco(ctx, branco))
        Extras.definir(ctx, Extras.Chave.COR_DO_FUNDO, true)
        assertEquals("ligada: a cor da pintura", laranja, CorDoFundo.foco(ctx, branco))
        Tema.definir(ctx, Tema.ESCURO)
        assertEquals("tema Escuro não tem pintura: branco", branco, CorDoFundo.foco(ctx, branco))
    }

    @Test fun modoJogoSoComUmJogoNaFrenteEAChave() {
        val jogo = Jogos.CONHECIDOS.keys.first()
        JanelaNaFrente.apareceu(jogo)
        try {
            assertEquals("ligado de fábrica", true, JogosTv.modoJogoAgora(ctx))
            Extras.definir(ctx, Extras.Chave.MODO_JOGO, false)
            assertEquals(false, JogosTv.modoJogoAgora(ctx))
            Extras.definir(ctx, Extras.Chave.MODO_JOGO, true)
            JanelaNaFrente.apareceu("com.exemplo.app")
            assertEquals("app que não é jogo", false, JogosTv.modoJogoAgora(ctx))
        } finally { JanelaNaFrente.apareceu(null) }
    }

    @Test fun lerOFocoSoOuveComAChave() {
        val a = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        VozFoco.aoRetomar(a)
        assertNull("desligada de fábrica: nenhum ouvinte de foco", a.window.decorView.getTag(R.id.voice_focus_listener))
        Extras.definir(ctx, Extras.Chave.LER_FOCO, true)
        VozFoco.aoRetomar(a)
        assertNotNull("ligada: ouve o foco da tela", a.window.decorView.getTag(R.id.voice_focus_listener))
    }
}
