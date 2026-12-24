package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.BackupNoturnoRegras
import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import br.paulo.tvlauncher.backup.BackupNoturno

class BackupNoturnoTest {
    private val sp = TimeZone.getTimeZone("America/Sao_Paulo")
    private val Rg = BackupNoturnoRegras

    private fun em(ano: Int, mes: Int, dia: Int, h: Int, m: Int): Long = Calendar.getInstance(sp).apply {
        clear(); set(ano, mes - 1, dia, h, m, 0)
    }.timeInMillis

    // ---------------------------------------------------------------- agendamento

    /** 24/12/2026: sem fsync antes da troca, a luz que cai deixa a cópia com 0 byte. A queda não dá para simular: olha o código. */
    @Test fun copiaERestauracaoVaoAoDiscoAntesDaTroca() {
        for (n in listOf("BackupNoturno.kt", "BackupCompleto.kt")) {
            val t = CodeSource.file(n).readText()
            assertFalse("$n grava sem fsync", Regex("\\.writeBytes\\(").containsMatchIn(t))
        }
        assertTrue(CodeSource.file("BackupNoturno.kt").readText().contains("it.write(bytes); it.fd.sync()"))
    }

    @Test fun proximaVezHojeSeAindaNaoPassou() {
        assertEquals(em(2026, 11, 11, 3, 30), Rg.proximaVez(em(2026, 11, 11, 1, 0), 3 * 60 + 30, sp))
    }

    @Test fun proximaVezAmanhaSeJaPassouOuEAgora() {
        assertEquals(em(2026, 11, 11, 3, 30), Rg.proximaVez(em(2026, 11, 10, 18, 12), 210, sp))
        assertEquals(em(2026, 11, 12, 3, 30), Rg.proximaVez(em(2026, 11, 11, 3, 30), 210, sp))   // na hora exata: amanhã
    }

    @Test fun proximaVezViraOMes() {
        assertEquals(em(2026, 12, 1, 3, 30), Rg.proximaVez(em(2026, 11, 30, 23, 0), 210, sp))
    }

    @Test fun atrasadoSoDepoisDe48hLigado() {
        val agora = em(2026, 11, 10, 12, 0)
        val h = 60 * 60 * 1000L
        assertFalse(Rg.atrasado(0, 0, agora))                        // nunca ligado
        assertFalse(Rg.atrasado(0, agora - 2 * h, agora))            // acabou de ligar: espera a noite
        assertTrue(Rg.atrasado(0, agora - 49 * h, agora))            // ligado há 49 h e nenhuma cópia
        assertFalse(Rg.atrasado(agora - 10 * h, agora - 100 * h, agora))
        assertTrue(Rg.atrasado(agora - 50 * h, agora - 100 * h, agora))
    }

    @Test fun quandoAgendarAdiantaSoSeAtrasado() {
        val agora = em(2026, 11, 10, 12, 0)
        val h = 60 * 60 * 1000L
        assertEquals(em(2026, 11, 11, 3, 30), Rg.quandoAgendar(agora, 210, agora - 5 * h, agora - 100 * h, sp))
        assertEquals(agora + 15 * 60_000L, Rg.quandoAgendar(agora, 210, agora - 60 * h, agora - 100 * h, sp))
        // Atrasado, mas a noite chega antes dos 15 min: fica a noite.
        val quase = em(2026, 11, 11, 3, 25)
        assertEquals(em(2026, 11, 11, 3, 30), Rg.quandoAgendar(quase, 210, quase - 60 * h, quase - 100 * h, sp))
    }

    @Test fun atrasadoAdiantaSoUmaVezPorDia() {
        val agora = em(2026, 11, 10, 12, 0)
        val h = 60 * 60 * 1000L
        // O alarme rodou há 2 h (TV em uso, desistiu): mesmo atrasado, fica a noite (sem laço de 15 min).
        assertEquals(em(2026, 11, 11, 3, 30), Rg.quandoAgendar(agora, 210, agora - 60 * h, agora - 100 * h, sp, ultimoAlarme = agora - 2 * h))
        // Último alarme há 25 h: pode adiantar de novo.
        assertEquals(agora + 15 * 60_000L, Rg.quandoAgendar(agora, 210, agora - 60 * h, agora - 100 * h, sp, ultimoAlarme = agora - 25 * h))
    }

    @Test fun adiamentoGuardadoSoValeNoFuturo() {
        assertTrue(Rg.adiamentoValido(2_000L, 1_000L))
        assertFalse(Rg.adiamentoValido(1_000L, 1_000L))
        assertFalse(Rg.adiamentoValido(0L, 1_000L))
    }

    @Test fun midiaTocandoNaoEOciosa() {
        assertFalse(Rg.tvOciosa(true, false, 999, true, tocandoMidia = true))   // filme sem apertar tecla
        assertTrue(Rg.tvOciosa(false, false, 0, false, tocandoMidia = true))    // tela apagada
        assertTrue(Rg.tvOciosa(true, true, 0, false, tocandoMidia = true))      // protetor na frente
    }

    @Test fun tentativasAte4VezesDe30Min() {
        val agora = 1_000_000L
        assertEquals(agora + 30 * 60_000L, Rg.proximaTentativa(agora, 0))
        assertEquals(agora + 30 * 60_000L, Rg.proximaTentativa(agora, 3))
        assertNull(Rg.proximaTentativa(agora, 4))
    }

    @Test fun ocioSoSemNinguemVendo() {
        assertTrue(Rg.tvOciosa(telaAcesa = false, protetorNaTela = false, minutosSemTecla = 0, vejoTeclas = false))
        assertTrue(Rg.tvOciosa(true, true, 0, false))
        assertTrue(Rg.tvOciosa(true, false, 30, true))
        assertFalse(Rg.tvOciosa(true, false, 29, true))
        assertFalse(Rg.tvOciosa(true, false, 999, false))   // sem acessibilidade não dá para saber: não arrisca
    }

    @Test fun horarioDaAVolta() {
        assertEquals(0, Rg.mudarHorario(23 * 60 + 30, 30))
        assertEquals(23 * 60 + 30, Rg.mudarHorario(0, -30))
        assertEquals("03:30", TimeText.minuteOfDay(210))   // o texto do horário (era Rg.hhmm; limpeza G: TimeText)
    }

    // ---------------------------------------------------------------- nomes, rotação e destino

    @Test fun nomeDoDiaUsaOFuso() {
        assertEquals("sofaly-backup-20261111.json", Rg.nomeDoDia(em(2026, 11, 11, 3, 30), sp))
        assertTrue(Rg.nomeValido("sofaly-backup-20261111.json"))
        assertTrue(Rg.nomeValido("onetv-backup-20261111.json"))   // o nome de antes da marca Sofaly continua valendo (lista e rotação)
        assertFalse(Rg.nomeValido("onetv-backup-20261111.json.tmp"))
        assertFalse(Rg.nomeValido("../onetv-backup-20261111.json"))
        assertFalse(Rg.nomeValido("backup-20261111.json"))   // as do BackupAutomatico não entram na conta
    }

    @Test fun rotacaoSoApagaNossasCopiasAlemDas7() {
        val nomes = (1..10).map { "onetv-backup-202611%02d.json".format(it) } + listOf("fotos.jpg", "onetv-backup-20261111.json.tmp")
        assertEquals((1..3).map { "onetv-backup-202611%02d.json".format(it) }, Rg.quaisApagar(nomes).sorted())
        assertTrue(Rg.quaisApagar(nomes.take(7)).isEmpty())
    }

    @Test fun rotacaoMisturaNomeNovoEAntigoPelaData() {
        val velhos = (1..5).map { "onetv-backup-202611%02d.json".format(it) }
        val novos = (6..10).map { "sofaly-backup-202611%02d.json".format(it) }
        // 10 cópias: ficam as 7 mais novas, saem os dias 1 a 3 (todos do nome de antes da marca)
        assertEquals((1..3).map { "onetv-backup-202611%02d.json".format(it) }, Rg.quaisApagar(velhos + novos).sorted())
        assertEquals("Sofaly-backup", Rg.PASTA_EXTERNA)
        assertEquals("OneTV-backup", Rg.PASTA_LEGADA)
    }

    @Test fun gravarLocalSubstituiNoMesmoDiaERoda() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            for (d in 1..8) BackupNoturno.gravarLocal(dir, "onetv-backup-202611%02d.json".format(d), "copia $d".toByteArray())
            File(dir, "outra.txt").writeText("fica")
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261108.json", "de novo".toByteArray())
            val restam = dir.list()!!.sorted()
            assertEquals((2..8).map { "onetv-backup-202611%02d.json".format(it) } + "outra.txt", restam)
            assertEquals("de novo", File(dir, "onetv-backup-20261108.json").readText())
        } finally { dir.deleteRecursively() }
    }

    @Test fun escritaQueFalhaNaoDeixaTmpNemPerdeACopiaDoDia() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261108.json", "boa".toByteArray())
            val cheio: (File, ByteArray) -> Unit = { f, _ -> f.writeText("meio"); throw java.io.IOException("No space left on device") }
            try { BackupNoturno.gravarLocal(dir, "onetv-backup-20261108.json", "nova".toByteArray(), cheio); fail() } catch (_: java.io.IOException) {}
            assertEquals(listOf("onetv-backup-20261108.json"), dir.list()!!.sorted())
            assertEquals("boa", File(dir, "onetv-backup-20261108.json").readText())
        } finally { dir.deleteRecursively() }
    }

    @Test fun restoDeTmpDeQuedaAnteriorELimpo() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            File(dir, "onetv-backup-20261101.json.tmp").writeText("lixo")
            File(dir, "outro.tmp").writeText("de outro programa")
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261102.json", "ok".toByteArray())
            assertEquals(listOf("onetv-backup-20261102.json", "outro.tmp"), dir.list()!!.sorted())
        } finally { dir.deleteRecursively() }
    }

    @Test fun discoCheioComSeteCopiasLiberaAMaisVelhaETentaDeNovo() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            for (d in 1..7) BackupNoturno.gravarLocal(dir, "onetv-backup-202611%02d.json".format(d), "c$d".toByteArray())
            var tentativas = 0
            val umaFalha: (File, ByteArray) -> Unit = { f, b ->
                if (tentativas++ == 0) throw java.io.IOException("No space left on device") else f.writeBytes(b)
            }
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261108.json", "nova".toByteArray(), umaFalha)
            assertEquals((2..8).map { "onetv-backup-202611%02d.json".format(it) }, dir.list()!!.sorted())
            assertEquals("nova", File(dir, "onetv-backup-20261108.json").readText())
        } finally { dir.deleteRecursively() }
    }

    @Test fun discoCheioSemOutraCopiaNaoApagaNada() {
        val dir = Files.createTempDirectory("bkn").toFile()
        try {
            BackupNoturno.gravarLocal(dir, "onetv-backup-20261101.json", "unica".toByteArray())
            val cheio: (File, ByteArray) -> Unit = { _, _ -> throw java.io.IOException("No space left on device") }
            try { BackupNoturno.gravarLocal(dir, "onetv-backup-20261102.json", "n".toByteArray(), cheio); fail() } catch (_: java.io.IOException) {}
            assertEquals(listOf("onetv-backup-20261101.json"), dir.list()!!.sorted())
        } finally { dir.deleteRecursively() }
    }

    @Test fun destinoDaAVoltaEConhecidoSumido() {
        val ids = listOf("a1", "b2")
        assertEquals("smb:a1", Rg.proximoDestino("", ids))
        assertEquals("smb:b2", Rg.proximoDestino("smb:a1", ids))
        assertEquals("pendrive", Rg.proximoDestino("smb:b2", ids))
        assertEquals("", Rg.proximoDestino("pendrive", ids))
        assertEquals("", Rg.proximoDestino("smb:apagada", ids))
        assertEquals("pendrive", Rg.proximoDestino("", emptyList()))
        // Google Drive entra depois do pendrive, só com a conta conectada.
        assertEquals("drive", Rg.proximoDestino("pendrive", ids, comDrive = true))
        assertEquals("", Rg.proximoDestino("drive", ids, comDrive = true))
        assertEquals("", Rg.proximoDestino("drive", ids, comDrive = false))   // conta desconectada: volta ao começo
        assertEquals("10/11/2026", Rg.diaDoNome("onetv-backup-20261110.json"))
        assertEquals("outro.json", Rg.diaDoNome("outro.json"))
        assertEquals("a1", Rg.idSmb("smb:a1")); assertNull(Rg.idSmb("pendrive")); assertNull(Rg.idSmb("smb:"))
        // Nuvem de "Na rede" (ideia 98): depois do Drive, uma por conta; conta apagada volta ao começo.
        assertEquals("nuvem:n1", Rg.proximoDestino("drive", ids, comDrive = true, idsNuvem = listOf("n1", "n2")))
        assertEquals("nuvem:n2", Rg.proximoDestino("nuvem:n1", ids, idsNuvem = listOf("n1", "n2")))
        assertEquals("", Rg.proximoDestino("nuvem:n2", ids, idsNuvem = listOf("n1", "n2")))
        assertEquals("nuvem:n1", Rg.proximoDestino("pendrive", ids, idsNuvem = listOf("n1")))
        assertEquals("n1", Rg.idNuvem("nuvem:n1")); assertNull(Rg.idNuvem("smb:n1")); assertNull(Rg.idNuvem("nuvem:"))
    }

    // ---------------------------------------------------------------- motivo para a Sofy (#1910)

    @Test fun motivoBusDizEtapaDestinoEMotivoSemNomeDaCasa() {
        assertEquals("sem_senha", Rg.motivoBus("sem_senha"))
        assertEquals("montar:sem_espaco", Rg.motivoBus("montar", erro = java.io.IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals("parcial:pendrive:sem_destino",
            Rg.motivoBus("parcial", Rg.PENDRIVE, br.paulo.tvlauncher.ErroMotivo.SemDestino("pendrive ausente")))
        // A conta do NAS e o nome da pasta nunca entram: só o tipo do destino e o motivo classificado.
        val nas = Rg.motivoBus("parcial", Rg.destinoSmb("conta-123"), java.net.SocketTimeoutException("\\\\NAS-DA-CASA\\fotos"))
        assertEquals("parcial:smb:sem_rede", nas)
        assertFalse(nas.contains("NAS-DA-CASA") || nas.contains("conta-123"))
        assertEquals("parcial:nuvem:inesperado", Rg.motivoBus("parcial", Rg.destinoNuvem("x"), IllegalStateException("?")))
        assertEquals("parcial:drive:sem_permissao", Rg.motivoBus("parcial", Rg.DRIVE, SecurityException("negado")))
        // Ensaio: só o começo do motivo, sem acento nem o caminho de dentro do arquivo.
        assertEquals("ensaio:arquivo_estragado", Rg.motivoBus("ensaio", motivo = "arquivo estragado: files/x.json"))
        assertEquals("ensaio:nao_abre_com_a_senha_guardada", Rg.motivoBus("ensaio", motivo = "não abre com a senha guardada"))
        assertEquals("ensaio", Rg.motivoBus("ensaio", motivo = "   "))
    }

    // ---------------------------------------------------------------- Keystore: perdida de fato x falha passageira

    @Test fun chavePerdidaApagaASenhaGuardada() {
        // A chave foi recriada: a tag GCM da senha antiga não confere. Também embrulhada por outra exceção.
        assertTrue(Rg.apagarSenhaGuardada(javax.crypto.AEADBadTagException("tag mismatch")))
        assertTrue(Rg.apagarSenhaGuardada(javax.crypto.BadPaddingException("x")))
        assertTrue(Rg.apagarSenhaGuardada(java.security.UnrecoverableKeyException("Key blob corrupted")))
        assertTrue(Rg.apagarSenhaGuardada(RuntimeException("falhou", javax.crypto.AEADBadTagException("tag"))))
        assertTrue(Rg.apagarSenhaGuardada(null))   // senha guardada incompleta (sem o IV): nunca abrirá
    }

    @Test fun falhaPassageiraDoKeystoreNaoApagaASenha() {
        assertFalse(Rg.apagarSenhaGuardada(java.security.ProviderException("Keystore busy")))
        assertFalse(Rg.apagarSenhaGuardada(java.security.KeyStoreException("serviço reiniciando")))
        assertFalse(Rg.apagarSenhaGuardada(java.io.IOException("binder morreu")))
        assertFalse(Rg.apagarSenhaGuardada(IllegalStateException("Keystore ocupado")))
        assertFalse(Rg.apagarSenhaGuardada(RuntimeException("falhou", java.io.IOException("x"))))
    }

    @Test fun soApagaASenhaSeADecisaoMandar() {
        // O único lugar que apaga senha_dados fica depois do "if (apagarSenhaGuardada(...))" e antes do pulo da noite.
        val fonte = CodeSource.file("BackupNoturno.kt").readText()
        val apaga = fonte.indexOf("remove(\"senha_dados\")")
        assertTrue(apaga > 0)
        assertEquals("só um lugar apaga a senha", apaga, fonte.lastIndexOf("remove(\"senha_dados\")"))
        val decide = fonte.lastIndexOf("if (BackupNoturnoRegras.apagarSenhaGuardada(", apaga)
        assertTrue("a decisão vem antes de apagar", decide in 1 until apaga)
        assertFalse("não decifra com runCatching e apaga em qualquer falha", "runCatching { PlayerArmazem.decifrar" in fonte)
    }

    @Test fun todaFalhaDoBackupNoturnoMandaMotivoParaASofy() {
        val fonte = CodeSource.file("BackupNoturno.kt").readText()
        val falhas = fonte.lines().filter { "registrar(app, false" in it }
        assertTrue("achou as falhas", falhas.size >= 7)
        falhas.forEach { assertTrue("sem motivo: ${it.trim()}", "motivoBus(" in it) }
        assertTrue("o motivo chega ao barramento", Regex("""SofyBus\.Source\.BACKUP, "night_backup", ok, motivo\)""").containsMatchIn(fonte))
    }
}
