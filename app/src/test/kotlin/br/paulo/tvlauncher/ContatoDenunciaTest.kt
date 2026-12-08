package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** O aviso das listas dá o contato para denunciar conteúdo, o e-mail de suporte do build (Play completa, 07/12/2026). */
class ContatoDenunciaTest {
    @Test fun avisoMostraOContatoDoBuild() {
        val a = CodeSource.file("ListasTermosActivity.kt").readText()
        assertTrue(a.contains("getString(R.string.listas_termos_denuncia, BuildConfig.SUPORTE_EMAIL)"))
    }

    @Test fun avisoDosAddonsTambemDaOContato() {
        val a = CodeSource.file("AddonInstallDialog.kt").readText()
        assertTrue(a.contains("R.string.listas_termos_denuncia, BuildConfig.SUPORTE_EMAIL"))
    }

    @Test fun todasAsLinguasTemOEndereco() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val arquivos = res.listFiles { d -> d.isDirectory && File(d, "strings_denuncia.xml").isFile }!!
        assertTrue("faltam línguas: ${arquivos.size}", arquivos.size >= 28)
        for (d in arquivos) assertTrue(d.name, File(d, "strings_denuncia.xml").readText().contains("%1\$s"))
    }
}
