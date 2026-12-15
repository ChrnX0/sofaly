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
 * Códigos do Media3 (PlaybackException): 1003 tempo esgotado, 2001 sem conexão, 2002 tempo de rede, 2003 tipo de conteúdo
 * errado, 2004 HTTP com erro, 2005 arquivo não existe, 2006 sem permissão, 2007 http sem TLS proibido, 2008 posição
 * fora do arquivo, 3001 arquivo malformado, 4001 decodificador. A política do Media3 (VodLoadPolicy) está no
 * VodLoadPolicyTest, com as exceções de verdade.
 */
class PlaybackFailureTest {
    private val http = 2004

    /** As decisões das tentativas 1, 2, 3, 4... até parar. */
    private fun ate(codigo: Int, status: Int?, tocou: Boolean = false): List<PlaybackFailure.Decision> {
        val l = mutableListOf<PlaybackFailure.Decision>()
        var n = 1
        while (true) { val d = PlaybackFailure.decide(codigo, status, n++, started = tocou); l += d; if (d.fatal || n > 10) return l }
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

    @Test fun o_que_corta_as_tentativas_do_media3() {
        // antes de tocar: 404/410 (o arquivo não está lá), 401 e 512 (conta recusada)
        for (s in listOf(404, 410, 401, 512)) assertTrue("$s", PlaybackFailure.noRetry(s, started = false))
        for (s in listOf(null, 400, 403, 408, 429, 458, 500, 502, 503)) assertFalse("$s", PlaybackFailure.noRetry(s, started = false))
        // tocando: 404/410 é um pedaço do HLS que falhou de passagem e merece as tentativas; a conta recusada continua
        assertFalse(PlaybackFailure.noRetry(404, started = true))
        assertFalse(PlaybackFailure.noRetry(410, started = true))
        assertTrue(PlaybackFailure.noRetry(401, started = true))
        assertTrue(PlaybackFailure.noRetry(512, started = true))
    }

    @Test fun pedaco_do_hls_em_404_com_o_filme_tocando_tenta_tres_vezes() {
        // Xtream .m3u8 ou transcode do Plex/Jellyfin: um segmento em 404 no meio do filme não é "não está mais no servidor".
        for (s in listOf(404, 410)) {
            val l = ate(http, s, tocou = true)
            assertEquals("$s", listOf(2_000L, 4_000L, 8_000L, null), l.map { it.retryInMs })
            assertTrue("$s", l.all { it.kind == Kind.SERVER })
        }
        // o arquivo do pendrive ou da pasta que sumiu continua parando na hora
        assertTrue(PlaybackFailure.decide(PlaybackFailure.ERROR_FILE_NOT_FOUND, null, 1, started = true).fatal)
    }

    @Test fun recusa_de_limite_de_telas_tenta_tres_vezes_e_para() {
        // 403 e 458 podem ser o limite de telas que se solta (a conexão de antes fechando): as 3 tentativas de sempre ficam.
        for (s in listOf(403, 458)) {
            val l = ate(http, s)
            assertEquals("$s", listOf(2_000L, 4_000L, 8_000L, null), l.map { it.retryInMs })
            assertTrue("$s", l.all { it.kind == Kind.REFUSED })
        }
        assertEquals(Kind.REFUSED, PlaybackFailure.kind(http, 400))
        assertEquals(Kind.REFUSED, PlaybackFailure.kind(PlaybackFailure.ERROR_NO_PERMISSION, null))
    }

    @Test fun conta_recusada_401_ou_512_para_na_hora() {
        // senha errada (401) ou conta bloqueada no Xtream (512): pedir de novo dá a mesma resposta
        for (tocou in listOf(false, true)) for (s in listOf(401, 512)) {
            val d = PlaybackFailure.decide(http, s, 1, started = tocou)
            assertTrue("$s tocou=$tocou", d.fatal)
            assertEquals("$s", Kind.REFUSED, d.kind)
        }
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

    @Test fun tipo_errado_http_sem_tls_e_posicao_fora_param_na_hora() {
        // 2003, 2007 e 2008 são da família 2xxx (rede), mas o mesmo pedido dá a mesma resposta: não tocar, sem tentativas
        assertEquals(listOf(2003, 2007, 2008), listOf(PlaybackFailure.ERROR_INVALID_CONTENT_TYPE,
            PlaybackFailure.ERROR_CLEARTEXT_NOT_PERMITTED, PlaybackFailure.ERROR_READ_POSITION_OUT_OF_RANGE))
        for (c in listOf(2003, 2007, 2008)) for (tocou in listOf(false, true))
            assertEquals("$c", PlaybackFailure.Decision(null, Kind.UNPLAYABLE), PlaybackFailure.decide(c, null, 1, started = tocou))
    }

    @Test fun arquivo_local_sem_permissao_para_na_hora() {
        // 2006 sem HTTP: o sistema não deixa ler o arquivo; esperar 2, 4 e 8 s não muda nada (antes insistia 14 s)
        for (tocou in listOf(false, true))
            assertEquals(PlaybackFailure.Decision(null, Kind.REFUSED), PlaybackFailure.decide(PlaybackFailure.ERROR_NO_PERMISSION, null, 1, started = tocou))
        // com resposta HTTP 403 (limite de telas) as tentativas de sempre continuam
        assertEquals(2_000L, PlaybackFailure.decide(PlaybackFailure.ERROR_NO_PERMISSION, 403, 1).retryInMs)
    }

    @Test fun tentativa_fora_da_conta_para() {
        assertTrue(PlaybackFailure.decide(2001, null, 0).fatal)
        assertTrue(PlaybackFailure.decide(2001, null, 4).fatal)
    }

    @Test fun fonte_do_proprio_dono_tem_texto_neutro() {
        for (u in listOf("file:///storage/ABCD-1234/Filmes/a.mkv", "content://media/external/video/1", "smb://casa/Filmes/a.mkv",
            "arq://nas/Filmes/a.mkv", "webdav://nuvem/Filmes/a.mkv", "SMB://casa/a.mkv"))
            assertTrue(u, PlaybackFailure.localSource(u))
        for (u in listOf(null, "", "http://provedor.exemplo:8080/movie/u/p/1.mkv", "https://cdn.exemplo/a.m3u8",
            "jellyfin://conta/item", "plex://conta/item?p=1"))
            assertFalse("$u", PlaybackFailure.localSource(u))
        assertEquals("vod_fail_gone_title_local", PlaybackFailure.messageKey(Kind.GONE, "title", local = true))
        assertEquals("vod_fail_gone_cause_local", PlaybackFailure.messageKey(Kind.GONE, "cause", local = true))
        assertEquals("vod_fail_refused_cause_local", PlaybackFailure.messageKey(Kind.REFUSED, "cause", local = true))
        // o que já é neutro não ganha cópia
        assertEquals("vod_fail_refused_title", PlaybackFailure.messageKey(Kind.REFUSED, "title", local = true))
        assertEquals("vod_fail_unplayable_cause", PlaybackFailure.messageKey(Kind.UNPLAYABLE, "cause", local = true))
        assertEquals("vod_fail_gone_cause", PlaybackFailure.messageKey(Kind.GONE, "cause"))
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
            for (k in Kind.entries) for (parte in listOf("title", "cause")) for (local in listOf(false, true)) {
                val chave = PlaybackFailure.messageKey(k, parte, local)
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
        // a versão do próprio dono não fala de provedor nem de conta, em nenhuma causa
        for (k in Kind.entries) {
            val c = en[PlaybackFailure.messageKey(k, "cause", local = true)].orEmpty()
            assertFalse("$k: $c", Regex("provider|account", RegexOption.IGNORE_CASE).containsMatchIn(c))
        }
        assertFalse(en[PlaybackFailure.messageKey(Kind.GONE, "title", local = true)].orEmpty().contains("server"))
    }

    @Test fun o_player_mostra_a_caixa_de_cada_falha() {
        // A caixa de falha (falhou/textosFalha/tentarDeNovo) mudou para VodPlayback.kt na refatoração G (03/12/2026).
        val src = CodeSource.file("VodPlayback.kt").readText()
        for (k in Kind.entries) for (parte in listOf("title", "cause")) for (local in listOf(false, true))
            assertTrue("VodActivity não usa ${PlaybackFailure.messageKey(k, parte, local)}",
                "R.string.${PlaybackFailure.messageKey(k, parte, local)}" in src)
        // a saída e o tentar de novo estão na caixa; a linha antiga "VOLTAR para sair" não volta
        assertTrue("R.string.home_sair" in src && "R.string.tentar_de_novo" in src)
        assertFalse("R.string.vod_erro)" in src)
    }

    /**
     * Só a ligação fica aqui (o que a política faz está no VodLoadPolicyTest, com as exceções do Media3): a tela usa a
     * VodLoadPolicy com o "já tocou" dela, liga esse sinal no STATE_READY e o passa também à própria decisão.
     */
    @Test fun o_player_liga_o_ja_tocou_e_zera_as_tentativas() {
        val src = CodeSource.file("VodActivity.kt").readText()
        // a política lê o sinal (AtomicBoolean) e não a tela: um lambda com a tela prendia a VodActivity no Loader do Media3
        assertTrue("setLoadErrorHandlingPolicy(VodLoadPolicy { sinal.get() })" in src)
        assertTrue("val sinal = tocouSinal" in src)
        assertTrue(Regex("set\\(v\\) = tocouSinal\\.set\\(v\\)").containsMatchIn(src))
        // os eventos do player moraram no VodActivity.kt até a fase 5 da refatoração G (VodPlayerEvents.kt)
        val eventos = CodeSource.file("VodPlayerEvents.kt").readText()
        assertTrue(Regex("Player\\.STATE_READY -> \\{[^}]*jaTocou = true").containsMatchIn(eventos))
        assertTrue("started = jaTocou" in eventos)
        assertTrue("fonteLocal = PlaybackFailure.localSource(direto)" in src)
        // cada player novo (a volta do onStop) começa com as 3 tentativas inteiras
        val tocar = src.substringAfter("internal fun tocar() {").substringBefore("p.prepare()")
        assertTrue(Regex("\\btentativas = 0\\b").containsMatchIn(tocar))
        assertTrue("player novo julga a 1ª carga como abertura", Regex("\\bjaTocou = false\\b").containsMatchIn(tocar))
    }
}
