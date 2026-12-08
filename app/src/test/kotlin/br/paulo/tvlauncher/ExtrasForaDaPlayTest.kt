package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Riscos da Play, item 17 (08/12/2026): o plugin Extras é um APK de fora; na build da Play ele não pode ligar função
 * dentro do app da loja. O portão fica em [br.paulo.tvlauncher.home.ExtrasPlugin.autorizado], que o provider e o
 * Cuidar de longe consultam; aqui só se confere que ele continua amarrado a BuildConfig.PLAY e que quem usa o plugin
 * passa por ele.
 */
class ExtrasForaDaPlayTest {
    @Test fun autorizadoNuncaValeNaPlay() {
        val f = CodeSource.file("ExtrasPlugin.kt").readText()
        assertTrue(f.contains("!BuildConfig.PLAY && runCatching { PluginsTv.permitido(ctx, PACOTE) }"))
    }

    @Test fun providerEOCuidarDeLongeSoUsamOPortao() {
        assertTrue(CodeSource.file("ExtrasProvider.kt").readText().contains("!ExtrasPlugin.autorizado(ctx)"))
        val c = CodeSource.file("CuidarDeLongeTv.kt").readText()
        assertTrue(c.contains("if (!ExtrasPlugin.autorizado(app) || !ativo(app, CuidarDeLonge.Aviso.NAO_LIGOU)) return false"))
        // Ninguém mais pergunta direto por PluginsTv.permitido(…PACOTE): só o portão.
        val diretos = listOf("ExtrasProvider.kt", "CuidarDeLongeTv.kt", "CuidarDeLongeActivity.kt").count { CodeSource.file(it).readText().contains("permitido(ctx, ExtrasPlugin.PACOTE") }
        assertTrue(diretos == 0)
    }
}
