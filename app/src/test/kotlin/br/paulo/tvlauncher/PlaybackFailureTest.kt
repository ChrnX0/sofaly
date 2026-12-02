package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.Falhas
import br.paulo.tvlauncher.player.PlaybackFailure
import br.paulo.tvlauncher.player.PlaybackFailure.Kind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O vídeo não abre (caça 02/12/2026, build 483706): o filme do Xtream com endereço em 404 ficava só com o título e
 * "0:00". Aqui: o que para na hora, o que tenta de novo (2, 4 e 8 s) e que caixa aparece no fim.
 * Códigos do Media3 (PlaybackException): 1003 tempo esgotado, 2001 sem conexão, 2002 tempo de rede, 2004 HTTP com erro,
 * 2005 arquivo não existe, 2006 sem permissão, 3001 arquivo malformado, 4001 decodificador.
 */
class PlaybackFailureTest {
    private val http = 2004

    /** As decisões das tentativas 1, 2, 3, 4... até parar. */
    private fun ate(codigo: Int, status: Int?): List<PlaybackFailure.Decision> {
        val l = mutableListOf<PlaybackFailure.Decision>()
        var n = 1
        while (true) { val d = PlaybackFailure.decide(codigo, status, n++); l += d; if (d.fatal || n > 10) return l }
    }

    @Test fun arquivo_404_para_na_hora_sem_insistir() {
        val d = PlaybackFailure.decide(http, 404, 1)
        assertTrue(d.fatal)
        assertNull(d.retryInMs)
        assertEquals(Kind.GONE, d.kind)
        assertEquals(Kind.GONE, PlaybackFailure.decide(http, 410, 1).kind)
        assertTrue(PlaybackFailure.decide(http, 410, 1).fatal)
        // pasta da rede / pendrive: o arquivo sumiu
        assertEquals(PlaybackFailure.Decision(null, Kind.GONE), PlaybackFailure.decide(PlaybackFailure.ERROR_FILE_NOT_FOUND, null, 1))
    }

    @Test fun so_404_e_410_cortam_as_tentativas_do_media3() {
        assertTrue(PlaybackFailure.noRetry(404))
        assertTrue(PlaybackFailure.noRetry(410))
        for (s in listOf(null, 400, 401, 403, 408, 429, 458, 500, 502, 503, 512)) assertFalse("$s", PlaybackFailure.noRetry(s))
    }

    @Test fun recusa_tenta_tres_vezes_e_para() {
        // 403 pode ser o limite de telas que se solta (a conexão de antes fechando): as 3 tentativas de sempre ficam.
        val l = ate(http, 403)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, null), l.map { it.retryInMs })
        assertTrue(l.all { it.kind == Kind.REFUSED })
        for (s in listOf(400, 401, 458, 512)) assertEquals("$s", Kind.REFUSED, PlaybackFailure.kind(http, s))
        assertEquals(Kind.REFUSED, PlaybackFailure.kind(PlaybackFailure.ERROR_NO_PERMISSION, null))
    }

    @Test fun servidor_5xx_tenta_tres_vezes_e_para() {
        for (s in listOf(500, 502, 503, 504)) {
            val l = ate(http, s)
            assertEquals("$s", 4, l.size)
            assertEquals(Kind.SERVER, l.last().kind)
            assertTrue(l.last().fatal)
        }
    }

    @Test fun sem_resposta_tenta_tres_vezes_e_para() {
        for (c in listOf(2001, 2002, 1003)) {
            val l = ate(c, null)
            assertEquals("$c", listOf(2_000L, 4_000L, 8_000L, null), l.map { it.retryInMs })
            assertEquals(Kind.NETWORK, l.last().kind)
        }
    }

    @Test fun formato_ou_decodificador_para_na_hora_como_antes() {
        for (c in listOf(3001, 3003, 4001, 4003, 5001, 1000)) {
            val d = PlaybackFailure.decide(c, null, 1)
            assertTrue("$c", d.fatal)
            assertEquals("$c", Kind.UNPLAYABLE, d.kind)
        }
    }

    @Test fun tentativa_fora_da_conta_para() {
        assertTrue(PlaybackFailure.decide(2001, null, 0).fatal)
        assertTrue(PlaybackFailure.decide(2001, null, 4).fatal)
    }

    // ---------------------------------------------------------------- a mensagem de cada falha

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val linha = Regex("""<string name="([a-z0-9_]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)

    private fun textos(pasta: File): Map<String, String> = pasta.listFiles { f -> f.extension == "xml" }.orEmpty()
        .flatMap { x -> linha.findAll(x.readText()).map { it.groupValues[1] to it.groupValues[2] }.toList() }.toMap()

    @Test fun cada_falha_tem_frase_e_causa_em_todas_as_linguas() {
        val pastas = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") && File(f, "strings.xml").exists() }!!
        assertTrue(pastas.size >= 27)
        val erros = mutableListOf<String>()
        for (p in pastas.sortedBy { it.name }) {
            val t = textos(p)
            for (k in Kind.entries) for (parte in listOf("title", "cause")) {
                val chave = PlaybackFailure.messageKey(k, parte)
                val v = t[chave]
                when {
                    v.isNullOrBlank() -> erros += "${p.name}: falta $chave"
                    !Falhas.semCodigo(v) -> erros += "${p.name}/$chave com código cru: $v"
                    Regex("""\bOK\b|[◀▶▲▼]|\bVOLTAR\b|\bBACK\b""").containsMatchIn(v) -> erros += "${p.name}/$chave ensina tecla: $v"
                }
            }
        }
        assertTrue(erros.joinToString("\n"), erros.isEmpty())
    }

    @Test fun cada_falha_diz_uma_coisa_diferente() {
        val en = textos(File(res, "values"))
        val frases = Kind.entries.map { en[PlaybackFailure.messageKey(it, "title")] }
        assertEquals(frases.size, frases.toSet().size)
        assertEquals("This video is no longer on the server", en[PlaybackFailure.messageKey(Kind.GONE, "title")])
    }

    @Test fun o_player_mostra_a_caixa_de_cada_falha() {
        val src = CodeSource.file("VodActivity.kt").readText()
        for (k in Kind.entries) for (parte in listOf("title", "cause"))
            assertTrue("VodActivity não usa ${PlaybackFailure.messageKey(k, parte)}", "R.string.${PlaybackFailure.messageKey(k, parte)}" in src)
        // a saída e o tentar de novo estão na caixa; a linha antiga "VOLTAR para sair" não volta
        assertTrue("R.string.home_sair" in src && "R.string.tentar_de_novo" in src)
        assertFalse("R.string.vod_erro)" in src)
        // o Media3 do player de filmes não insiste no 404
        assertTrue("setLoadErrorHandlingPolicy(VodLoadPolicy())" in src)
    }
}
