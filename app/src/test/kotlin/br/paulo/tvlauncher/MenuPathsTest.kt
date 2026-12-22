package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.RecadoVideo
import br.paulo.tvlauncher.player.IdadesTmdb
import br.paulo.tvlauncher.player.IdadesTmdb.RatingSource
import br.paulo.tvlauncher.settings.ageDetail
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Caça 03/12/2026: textos da TV que mandavam a pessoa a um caminho que não existe ou contavam uma fonte que não é a
 * usada (aviso do vídeo da família sem o passo "Família conectada", "On the network" na gravação, "classificação do
 * TMDB" quando quem classifica é o Trakt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MenuPathsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Before fun prepara() { AppContext.app = ctx }

    @Test @Config(qualifiers = "en")
    fun familyVideoNoticeGoesThroughFamilyLink() {
        assertEquals("To watch: Settings › Family and visitors › Family link › Family videos.", RecadoVideo.whereToWatch(ctx))
    }

    @Test @Config(qualifiers = "pt")
    fun avisoDoVideoPassaPelaFamiliaConectada() {
        assertEquals("Para assistir: Configurações › Família e visitas › Família conectada › Vídeos da família.", RecadoVideo.whereToWatch(ctx))
    }

    @Test fun ratingSourceFollowsContractAndKeys() {
        assertEquals(RatingSource.TMDB, IdadesTmdb.ratingSource(useTmdb = true, tmdbKey = "t", traktKey = "k"))
        assertEquals(RatingSource.NONE, IdadesTmdb.ratingSource(useTmdb = true, tmdbKey = "", traktKey = "k"))
        assertEquals(RatingSource.TRAKT, IdadesTmdb.ratingSource(useTmdb = false, tmdbKey = "t", traktKey = "k"))
        assertEquals(RatingSource.NONE, IdadesTmdb.ratingSource(useTmdb = false, tmdbKey = "t", traktKey = " "))
    }

    @Test @Config(qualifiers = "en")
    fun maximumAgeRowNamesTheRealSource() {
        val trakt = ctx.getString(ageDetail(RatingSource.TRAKT))
        assertTrue(trakt, "Trakt" in trakt && "TMDB" !in trakt)
        val tmdb = ctx.getString(ageDetail(RatingSource.TMDB))
        assertTrue(tmdb, "TMDB" in tmdb && "Trakt" !in tmdb)
        val nenhuma = ctx.getString(ageDetail(RatingSource.NONE))
        assertFalse(nenhuma, "TMDB" in nenhuma || "Trakt" in nenhuma)
    }

    // ---------- textos lidos direto dos XML (todas as línguas) ----------

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun textos(pasta: File): Map<String, String> {
        val f = DocumentBuilderFactory.newInstance()
        return pasta.listFiles { a -> a.name.endsWith(".xml") }.orEmpty().flatMap { arq ->
            val doc = runCatching { f.newDocumentBuilder().parse(arq) }.getOrNull() ?: return@flatMap emptyList()
            val nos = doc.getElementsByTagName("string")
            (0 until nos.length).map { nos.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
    }

    private val linguas get() = res.listFiles { d -> d.isDirectory && d.name.matches(Regex("""values(-[a-z]{2}(-r[A-Z]{2})?)?""")) }.orEmpty()

    /** O nome antigo ("Na rede") na língua da pasta [d], como o painel o traduz (i18n-<l>.js); null = sem painel nela. */
    private fun nomeAntigo(d: File): String? {
        val l = when (d.name) { "values" -> "en"; "values-pt", "values-pt-rPT" -> return "Na rede"; "values-in" -> "id"
            "values-zh-rCN" -> "zh"; else -> d.name.removePrefix("values-") }
        val arq = File(res.parentFile, "assets/painel/i18n-$l.js").takeIf { it.isFile } ?: return null
        return arq.readLines().singleOrNull { it.startsWith("\"Na rede\":") }?.substringAfter("\":\"")?.substringBeforeLast("\"")
    }

    /**
     * A tela de mídia da rede chama "Network"/"Rede"/...: a gravação cita esse nome, não o antigo "On the network". Só
     * conter o nome novo não basta: "Hálózat" está dentro de "Hálózaton" e "Ağ" dentro de "Ağda" (o nome antigo em hu e tr).
     */
    @Test fun recordingStringsNameTheNetworkScreen() {
        val erros = mutableListOf<String>()
        for (d in linguas) {
            val t = textos(d)
            val rede = t["rede_titulo"] ?: continue
            val antigo = nomeAntigo(d)?.takeIf { !it.equals(rede, ignoreCase = true) }
            for (k in listOf("grv_reserva_explica", "grv_sem_smb", "grv_sem_nuvem")) {
                val s = t[k] ?: continue
                if (rede !in s) erros += "${d.name}/$k não cita a tela \"$rede\": $s"
                // "In rete" termina no nome novo ("in Rete" está certo): aí só a grafia exata (ou com minúscula) conta.
                val usaAntigo = antigo != null && if (antigo.lowercase().endsWith(rede.lowercase()))
                    antigo in s || antigo.replaceFirstChar { it.lowercase() } in s else s.contains(antigo, ignoreCase = true)
                if (usaAntigo) erros +="${d.name}/$k ainda usa o nome antigo \"$antigo\": $s"
            }
        }
        assertEquals(emptyList<String>(), erros)
    }

    /** O aviso do vídeo monta o caminho com os nomes da própria TV: cada língua tem um só %1$s e nenhum caminho fixo. */
    @Test fun familyVideoNoticeHasNoHardCodedPath() {
        for (d in linguas) {
            val s = textos(d)["vid_onde"] ?: continue
            assertTrue("${d.name}/vid_onde: $s", "%1\$s" in s && "›" !in s)
        }
    }

    /** A ajuda não promete "TMDB, Brasil primeiro": a fonte depende do contrato e da chave (a linha da idade conta). */
    @Test fun familyHelpDoesNotPromiseTmdb() {
        for (d in linguas) {
            val t = textos(d)
            for (k in listOf("aj_familia_texto", "aj_familia_texto_play")) {
                val s = t[k] ?: continue
                assertFalse("${d.name}/$k ainda promete o TMDB", "TMDB" in s)
            }
        }
    }
}
