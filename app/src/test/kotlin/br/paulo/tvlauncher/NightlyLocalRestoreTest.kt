package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.BackupNoturno
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça de 03/12/2026 (achado 24): as 7 cópias trancadas que o backup noturno guarda NA TV (filesDir/backups-cifrados)
 * eram listadas no painel e conferidas toda noite, mas ninguém as restaurava nem baixava; só a do Google Drive voltava.
 * Agora: linha "Restaurar uma cópia desta TV" na tela do backup e, no painel, baixar/restaurar cada cópia (PIN de novo).
 */
class NightlyLocalRestoreTest {
    private fun corpo(texto: String, de: String, ate: String): String {
        val i = texto.indexOf(de); val j = texto.indexOf(ate, i + 1)
        assertTrue("não achei $de", i >= 0 && j > i)
        return texto.substring(i, j)
    }

    /** Só um nome de cópia nossa, dentro da pasta e que existe: nada de "../" ou outro arquivo da pasta. */
    @Test fun localCopyOnlyResolvesOurNamesInsideTheFolder() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261201.json", "trancada".toByteArray())
            File(dir, "outra.json").writeText("não")
            assertEquals("trancada", BackupNoturno.localCopy(dir, "onetv-backup-20261201.json")?.readText())
            assertNull(BackupNoturno.localCopy(dir, "onetv-backup-20261130.json"))   // não existe
            assertNull(BackupNoturno.localCopy(dir, "outra.json"))
            assertNull(BackupNoturno.localCopy(dir, "../onetv-backup-20261201.json"))
            assertNull(BackupNoturno.localCopy(dir, ""))
        } finally { dir.deleteRecursively() }
    }

    /** A tela da TV tem a linha e ela restaura pelo mesmo caminho do Drive: senha do backup, importar, reiniciar. */
    @Test fun tvScreenRestoresACopyKeptOnTheTv() {
        val tela = CodeSource.file("BackupNoturnoActivity.kt").readText()
        assertTrue("falta a linha", "R.string.bkn_restaurar_local" in tela)
        val listar = corpo(tela, "private fun restoreLocalCopy", "internal fun pedirSenhaRestaurar")
        assertTrue("lista as cópias da TV", "BackupNoturno.listar(" in listar)
        assertTrue("sem cópia avisa", "R.string.bkn_nenhuma_local" in listar)
        assertTrue("lê a cópia da TV pelo nome validado", "BackupNoturno.localCopy(" in listar)
        val restaurar = corpo(tela, "internal fun pedirSenhaRestaurar", "private fun pedirSenha()")
        assertTrue("restaura pelo BackupCompleto", "BackupCompleto.importar(" in restaurar)
        assertTrue("senha errada tem aviso", "CofreBackup.SenhaErrada" in restaurar)
    }

    /** No painel: baixar e restaurar cada cópia da TV, os dois com o PIN de novo (a cópia leva os segredos da casa). */
    @Test fun panelDownloadsAndRestoresACopyKeptOnTheTv() {
        val rotas = CodeSource.file("PanelRoutes.kt").readText()
        assertTrue("/api/backup/noturno/copia" in rotas)
        assertTrue("/api/backup/noturno/restaurar" in rotas)
        val backup = CodeSource.file("PanelBackup.kt").readText()
        val baixar = corpo(backup, "fun PainelWeb.backupNoturnoCopia", "\n}\n")
        assertTrue("baixar pede o PIN de novo", "sessoes.elevada(token)" in baixar)
        assertTrue("só nome validado", "BackupNoturno.localCopy(" in baixar)
        val restaurar = corpo(backup, "fun PainelWeb.backupNoturnoRestaurar", "\n}\n")
        assertTrue("restaurar pede o PIN de novo", "sessoes.elevada(token)" in restaurar)
        assertTrue("restaura como completo", "completo = true) { BackupCompleto.importar" in restaurar)
        val js = listOf("src/main/assets/painel/app.js", "app/src/main/assets/painel/app.js").map(::File).first { it.isFile }.readText()
        val noturno = corpo(js, "function desenharNoturno", "async function carregarNoturno")
        assertTrue("botão baixar", "/api/backup/noturno/copia" in noturno)
        assertTrue("botão restaurar", "/api/backup/noturno/restaurar" in noturno)
    }
}
