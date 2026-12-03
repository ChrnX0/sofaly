package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.Manual
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ajuda e manual (14/11/2026): cada assunto de [Manual.TOPICOS] tem título, resumo e texto em inglês (values/) e em
 * português (values-pt/), sem sobra de um lado só; e o texto cita caminhos de menu que existem.
 */
class ManualTest {
    // Os testes de unidade rodam com a pasta do módulo (app/) como diretório atual.
    private fun arquivo(rel: String): File = listOf("src/main/$rel", "app/src/main/$rel").map(::File).first { it.isFile }

    private fun strings(pasta: String): Map<String, String> =
        Regex("""<string name="(aj_[^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(arquivo("res/$pasta/strings_ajuda.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2] }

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
            val nomes = listOf("cfg2_aba_inicio", "cl_aba_conta", "cfg2_aba_familia", "cl_aba_energia", "cfg3_porta_casa_rede",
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
                assertTrue("$pasta: variante de $id igual ao texto do site", play != base)
                assertFalse("$pasta: $id na Play fala em .apk", play!!.contains("apk", ignoreCase = true))
                // "filmes" (sem IPTV, PlayGates2Test) não fala de instalar nada; os de instalação apontam a Google Play.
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

    /**
     * Assunto "Tela inicial" (varredura de 03/12/2026): a ajuda ainda ensinava a cruz (◀ ▶ trocando de categoria) e mandava
     * procurar "Jeito da tela inicial: cruz ou barra embaixo" e "Legenda dos ícones" no Ajuste fino, que saíram em 01/12.
     * Na barra única (StripHome.passo) ▲ ▼ trocam a categoria, ▲ na 1ª sobe para a barra de cima e ◀ ▶ andam nos cards.
     * Em todas as línguas o texto cita as duas setas e linhas que existem no Ajuste fino, com o nome daquela língua.
     */
    @Test fun inicioDescreveABarraUnica() {
        // As teclas que o texto ensina são as do código.
        val cima = br.paulo.tvlauncher.home.StripHome.passo(br.paulo.tvlauncher.home.CruzLogica.Tecla.CIMA, cat = 0, sel = 0)
        assertTrue("▲ no 1º mundo sobe para a barra de cima", cima.subirTopo)
        assertEquals("▼ troca o mundo", br.paulo.tvlauncher.home.CruzLogica.Tecla.DIREITA,
            br.paulo.tvlauncher.home.StripHome.passo(br.paulo.tvlauncher.home.CruzLogica.Tecla.BAIXO, cat = 0, sel = 0).tecla)
        assertEquals("▶ anda nos cards", br.paulo.tvlauncher.home.CruzLogica.Tecla.BAIXO,
            br.paulo.tvlauncher.home.StripHome.passo(br.paulo.tvlauncher.home.CruzLogica.Tecla.DIREITA, cat = 1, sel = 0).tecla)

        val res = arquivo("res/values/strings_ajuda.xml").absoluteFile.parentFile!!.parentFile!!
        val pastas = res.listFiles { d -> d.isDirectory && d.name.startsWith("values") && File(d, "strings_ajuda.xml").isFile }!!
        assertTrue(pastas.size >= 28)
        for (d in pastas) {
            val texto = strings(d.name)["aj_inicio_texto"]
            assertTrue("${d.name}: falta aj_inicio_texto", texto?.isNotBlank() == true)
            val todas = d.listFiles { a -> a.name.endsWith(".xml") }!!.joinToString("\n") { it.readText() }
            fun nome(n: String) = Regex("""<string name="$n">([^<]+)</string>""").find(todas)?.groupValues?.get(1)
            assertTrue("${d.name}: o texto não fala de ▲ ▼ (trocar a categoria)", texto!!.contains("▲ ▼"))
            assertTrue("${d.name}: o texto não fala de ◀ ▶ (andar nos cards)", texto.contains("◀ ▶"))
            for (linha in listOf("ft_titulo", "st_formato", "st_anim_mundo")) {
                val n = nome(linha) ?: continue
                assertTrue("${d.name}: o texto não cita a linha “$n” ($linha) do Ajuste fino", texto.contains(n, ignoreCase = true))
            }
        }
        val en = strings("values")["aj_inicio_texto"]!!
        val pt = strings("values-pt")["aj_inicio_texto"]!!
        for (velho in listOf("cross", "Home screen layout", "Icon labels")) assertFalse("inglês ainda cita “$velho”", en.contains(velho))
        for (velho in listOf("cruz", "Jeito da tela inicial", "Legenda dos ícones")) assertFalse("português ainda cita “$velho”", pt.contains(velho))
    }

    @Test fun vizinhoDaAVolta() {
        val n = Manual.TOPICOS.size
        assertEquals(1, Manual.vizinho(0, 1))
        assertEquals(n - 1, Manual.vizinho(0, -1))
        assertEquals(0, Manual.vizinho(n - 1, 1))
        assertEquals("aj_tv_texto", Manual.recurso("tv", Manual.Parte.TEXTO))
    }
}
