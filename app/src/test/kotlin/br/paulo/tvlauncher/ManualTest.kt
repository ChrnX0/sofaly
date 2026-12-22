package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.Manual
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ajuda e manual (14/11/2026): cada assunto de [Manual.TOPICOS] tem título, resumo e texto em inglês (values/) e em
 * português (values-pt/; o texto em assets/help/ desde 04/12/2026), sem sobra de um lado só; e o texto cita caminhos de menu que existem.
 */
class ManualTest {
    // Os testes de unidade rodam com a pasta do módulo (app/) como diretório atual.
    private fun arquivo(rel: String): File = listOf("src/main/$rel", "app/src/main/$rel").map(::File).first { it.isFile }

    /** Títulos e resumos (res/<pasta>/strings_ajuda.xml) mais os corpos (assets/help/<pasta>.xml, HelpText), crus. */
    private fun strings(pasta: String): Map<String, String> =
        listOf("res/$pasta/strings_ajuda.xml", "assets/help/$pasta.xml").flatMap { rel ->
            Regex("""<string name="(aj_[^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(arquivo(rel).readText()).map { it.groupValues[1] to it.groupValues[2] }.toList()
        }.toMap()

    @Test fun cadaAssuntoTemAsTresPartesNosDoisIdiomas() {
        for (pasta in listOf("values", "values-pt")) {
            val s = strings(pasta)
            for (id in Manual.TOPICOS) for (p in Manual.Parte.values()) {
                val nome = Manual.recurso(id, p)
                assertTrue("$pasta: falta $nome", s[nome]?.isNotBlank() == true)
            }
        }
    }

    @Test fun osDoisIdiomasTemAsMesmasChaves() = assertEquals(strings("values").keys, strings("values-pt").keys)

    @Test fun nenhumAssuntoSobrandoForaDaLista() {
        val ids = strings("values-pt").keys.mapNotNull { Regex("""aj_(\w+)_titulo""").matchEntire(it)?.groupValues?.get(1) }
        assertEquals(Manual.TOPICOS.toSet(), ids.toSet())
        assertEquals("assunto repetido", Manual.TOPICOS.size, Manual.TOPICOS.toSet().size)
    }

    /** Aspas retas somem no aapt e apóstrofo sem barra quebra o build: no manual, só aspas curvas e \'. */
    @Test fun semAspasRetasNemApostrofoSolto() {
        for (pasta in listOf("values", "values-pt")) for ((nome, v) in strings(pasta)) {
            assertFalse("$pasta/$nome tem aspas retas", v.contains('"'))
            assertFalse("$pasta/$nome tem apóstrofo sem barra", Regex("""(?<!\\)'""").containsMatchIn(v))
        }
    }

    /**
     * O que vem depois de "Configurações › " é uma das seis PORTAS (ConfigDoors, 23/11/2026), no mesmo idioma. As abas de
     * dentro de uma porta (Casa e automações, Acesso remoto, Avançado, Ajuda) só valem com a porta antes: quem abre as
     * Configurações não vê "Avançado" na primeira tela.
     */
    @Test fun abasCitadasExistem() {
        fun abas(pasta: String): Set<String> {
            val nomes = listOf("cfg2_aba_inicio", "cl_aba_conta", "cfg2_aba_familia", "cl_aba_energia", "cfg3_porta_casa_rede", "cfgg_g5",   // cfgg_g5: o grupo "Casa e celular" das Configurações em grupos
                "cl_aba_sistema")
            val dir = arquivo("res/$pasta/strings.xml").absoluteFile.parentFile!!
            val todas = dir.listFiles { a -> a.name.endsWith(".xml") }!!.joinToString("\n") { it.readText() }
            return nomes.map { n -> Regex("""<string name="$n">([^<]+)</string>""").find(todas)!!.groupValues[1] }.toSet()
        }
        for ((pasta, raiz) in listOf("values" to "Settings", "values-pt" to "Configurações")) {
            val validas = abas(pasta)
            // Depois de "Configurações › " vem o nome de uma aba (e então " ›", pontuação ou o resto da frase).
            for ((nome, v) in strings(pasta)) for (m in Regex("""$raiz › """).findAll(v)) {
                val resto = v.substring(m.range.last + 1)
                assertTrue("$pasta/$nome cita uma porta que não existe: “${resto.take(30)}”",
                    validas.any { aba -> resto.startsWith(aba) && (resto.length == aba.length || !resto[aba.length].isLetter()) })
            }
        }
    }

    /**
     * Versão da Play (achado da Revisão, 03/12/2026, versão 484649): a ajuda prometia "o launcher confere sozinho e instala"
     * e "instalar .apks", que a Play não tem (sem REQUEST_INSTALL_PACKAGES; PlayPolicy.INSTALL_APK). Lá o texto é a
     * variante "_play"; no APK do site, o de sempre.
     */
    @Test fun naPlayOTextoNaoPrometeAutoatualizacaoNemApk() {
        assertEquals("aj_sistema_texto_play", Manual.recurso("sistema", Manual.Parte.TEXTO, play = true))
        assertEquals("aj_sistema_texto", Manual.recurso("sistema", Manual.Parte.TEXTO, play = false))
        assertEquals("aj_sistema_titulo", Manual.recurso("sistema", Manual.Parte.TITULO, play = true))
        assertEquals("aj_tv_texto", Manual.recurso("tv", Manual.Parte.TEXTO, play = true))
        // Todas as línguas do app (menos o klingon) têm a variante; senão a Play mostraria o inglês.
        val res = arquivo("res/values/strings_ajuda.xml").absoluteFile.parentFile!!.parentFile!!
        val pastas = res.listFiles { d -> d.isDirectory && d.name.startsWith("values") && d.name != "values-b+tlh" &&
            File(d, "strings_ajuda.xml").isFile }!!.map { it.name }
        assertTrue(pastas.size >= 28)
        for (pasta in pastas) {
            val s = strings(pasta)
            for (id in Manual.PLAY_TEXT) {
                val base = s[Manual.recurso(id, Manual.Parte.TEXTO)]
                val play = s[Manual.recurso(id, Manual.Parte.TEXTO, play = true)]
                assertTrue("$pasta: falta a variante da Play de $id", play?.isNotBlank() == true)
                // Desde 07/12 (Play completa) filmes/servicos/familia/voz são iguais ao texto de sempre (PlayGates2Test);
                // só os que falam de instalar/atualizar seguem diferentes e sem .apk.
                if (id in setOf("filmes", "servicos", "familia", "voz")) continue
                assertTrue("$pasta: variante de $id igual ao texto do site", play != base)
                assertFalse("$pasta: $id na Play fala em .apk", play!!.contains("apk", ignoreCase = true))
                if (id in setOf("sistema", "celular")) assertTrue("$pasta: $id na Play não cita a Google Play", play.contains("Google Play"))
            }
        }
        val pt = strings("values-pt")[Manual.recurso("sistema", Manual.Parte.TEXTO, play = true)]!!
        assertFalse(pt.contains("confere sozinho"))
        // A loja curada baixa APK do GitHub e instala por PainelApps.instalar, que a Play recusa: não entra na ajuda de lá.
        assertFalse(strings("values-pt")[Manual.recurso("celular", Manual.Parte.TEXTO, play = true)]!!.contains("loja curada"))
        assertFalse(strings("values")[Manual.recurso("celular", Manual.Parte.TEXTO, play = true)]!!.contains("curated store"))
        assertTrue(CodeSource.file("AjudaActivity.kt").readText().contains("Manual.recurso(id, parte, BuildConfig.PLAY)"))
    }

    @Test fun vizinhoDaAVolta() {
        val n = Manual.TOPICOS.size
        assertEquals(1, Manual.vizinho(0, 1))
        assertEquals(n - 1, Manual.vizinho(0, -1))
        assertEquals(0, Manual.vizinho(n - 1, 1))
        assertEquals("aj_tv_texto", Manual.recurso("tv", Manual.Parte.TEXTO))
    }
}
