package br.paulo.tvlauncher.telas

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.BuscaActivity
import br.paulo.tvlauncher.player.GuiaBanco
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

/**
 * "Hoje na TV" na tela Buscar (checklist 257/531, 04/12/2026), sem TV: com a caixa vazia, a busca mostra o que passa
 * agora e nas próximas horas nos canais favoritos, lido do guia guardado. Desligada (padrão), o grupo não aparece.
 * Lista de TV e guia são de teste (DadosDeTeste + um guia.db gravado aqui).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class BuscaHojeNaTvTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { Extras.prefs(app).edit().clear().commit() }

    private fun prepara() {
        AppContext.app = app
        DadosDeTeste.preparar(app, "PlayerActivity", "pt")   // chaveiro falso + lista de TV de teste
        val canal = PlayerCarga.canaisDoCache(app).first { it.nome == "Futebol Ao Vivo" }
        PlayerArmazem.definirFavoritos(app, setOf(canal.id))
        val agora = System.currentTimeMillis()
        val g = GuiaBanco.criar(File(PlayerArmazem.pasta(app), "guia.db"))
        g.lote { gravar ->
            gravar(Programa(canal.guiaId, agora - 30 * 60_000L, agora + 30 * 60_000L, "Clássico da Rodada"))
            gravar(Programa(canal.guiaId, agora + 30 * 60_000L, agora + 2 * 3_600_000L, "Mesa Redonda do Futebol"))
        }
        assertTrue(g.concluir(true))
    }

    private fun textos(v: View, saida: MutableList<String> = ArrayList()): List<String> {
        if (v is TextView && v.visibility == View.VISIBLE) saida += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) textos(v.getChildAt(i), saida)
        return saida
    }

    /** Abre a Buscar e espera a lista da caixa vazia aparecer (o índice e a busca rodam fora da thread da tela). */
    private fun telaVazia(espera: String = "Clássico da Rodada"): List<String> {
        val a = Robolectric.buildActivity(BuscaActivity::class.java).setup().get()
        var t = emptyList<String>()
        repeat(60) {
            Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            t = textos(a.window.decorView)
            if (t.any { it.contains(espera) }) return t
        }
        return t.also { a.finish() }
    }

    @Test fun ligadaDeFabrica() {
        prepara()
        assertTrue(Extras.ligado(app, Extras.Chave.HOJE_NA_TV))
    }

    @Test fun desligadaNaoMostra() {
        prepara()
        Extras.prefs(app).edit().putBoolean(Extras.Chave.HOJE_NA_TV.name, false).commit()
        val t = telaVazia()
        assertFalse(t.toString(), t.contains(app.getString(R.string.bu_hoje_tv)))
        assertFalse(t.toString(), t.any { it.contains("Clássico da Rodada") })
    }

    @Test fun ligadaMostraOQuePassaNosFavoritos() {
        prepara()
        Extras.prefs(app).edit().putBoolean(Extras.Chave.HOJE_NA_TV.name, true).commit()
        val t = telaVazia()
        assertTrue(t.toString(), t.contains(app.getString(R.string.bu_hoje_tv)))
        assertTrue(t.toString(), t.any { it.contains("Clássico da Rodada") })
    }

    /**
     * Sem lista de TV nem guia, "Hoje na TV" ainda mostra o dia da casa (a mesma fonte da rota /api/today do
     * painel e do celular): aqui, os apps da TV. Antes deste PR o grupo sumia inteiro sem guia de IPTV.
     */
    @Test fun semGuiaMostraODiaDaCasa() {
        AppContext.app = app
        val cn = ComponentName("com.exemplo.video", "com.exemplo.video.Inicio")
        val pm = shadowOf(app.packageManager)
        pm.addActivityIfNotPresent(cn)
        pm.addIntentFilterForActivity(cn, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) })
        Extras.prefs(app).edit().putBoolean(Extras.Chave.HOJE_NA_TV.name, true).commit()
        val titulo = app.getString(R.string.cruz_aplicativos)
        val t = telaVazia(titulo)
        assertTrue(t.toString(), t.contains(titulo))
        assertFalse(t.toString(), t.any { it.contains("Clássico da Rodada") })
    }
}
