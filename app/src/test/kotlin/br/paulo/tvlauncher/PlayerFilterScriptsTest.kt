package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.CanalBusca
import br.paulo.tvlauncher.player.ColunaRegras
import br.paulo.tvlauncher.player.Filme
import br.paulo.tvlauncher.player.M3uVod
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.Vod
import br.paulo.tvlauncher.search.BuscaUnica
import br.paulo.tvlauncher.settings.BuscaAjustes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer
import kotlin.random.Random

/**
 * Caça de 03/12/2026: [PlayerFiltro.normalizar] guardava só a-z/0-9 depois de tirar o acento, então nome de canal, filme
 * ou série em cirílico, árabe, grego, CJK, tailandês, hebraico ou devanágari virava texto vazio: a busca não achava, e as
 * séries M3U de nomes diferentes no mesmo grupo viravam UMA (a chave do [M3uVod.idSerie] ficava igual) e episódios sumiam.
 * Aqui: a prova de cada problema e a garantia de que o texto latino sai byte a byte igual ao de antes (chaves já guardadas
 * nas TVs continuam valendo).
 */
class PlayerFilterScriptsTest {
    private fun c(id: String, nome: String, g: String = "", n: Int = 0, url: String = "http://e.invalid/$id") = Canal(id, nome, n, g, url = url)

    /** A função de antes, copiada SÓ aqui, para o teste de ouro. Não use fora do teste. */
    private val acentosAntigos = Regex("""\p{Mn}+""")
    private val naoAlfanumAntigo = Regex("""[^a-z0-9]+""")
    private fun normalizarAntigo(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(acentosAntigos, "").lowercase().replace(naoAlfanumAntigo, " ").trim()

    /** A id de série de antes (mesma conta do M3uVod.idSerie antigo), para provar que as ids latinas não mudam. */
    private fun idSerieAntiga(nome: String, grupo: String): String {
        val n = normalizarAntigo(Vod.nomeLimpo(nome)).filter { it.isLetterOrDigit() }
        val chave = n + "|" + normalizarAntigo(grupo)
        return "m" + Integer.toHexString(chave.hashCode()) + n.take(24)
    }

    // ---------------------------------------------------------------- (a) a busca acha em qualquer escrita

    private val canais = listOf(
        c("ru", "Первый канал HD"), c("ar", "الجزيرة الإخبارية"), c("zh", "中央电视台新闻"), c("th", "ช่อง 3 HD"),
        c("hi", "दूरदर्शन नेशनल"), c("el", "ΕΡΤ Ειδήσεις"), c("he", "כאן 11"), c("ja", "テレビ朝日"), c("ko", "연합뉴스TV"),
        c("pt", "Globo Notícias"),
    )

    @Test fun buscaDeCanalEmOutrasEscritas() {
        assertEquals(listOf("ru"), PlayerFiltro.buscar(canais, "первый").map { it.id })
        assertEquals(listOf("ru"), PlayerFiltro.buscar(canais, "ПЕРВЫЙ КАНАЛ").map { it.id })   // caixa alta
        assertEquals(listOf("ar"), PlayerFiltro.buscar(canais, "الجزيرة").map { it.id })
        assertEquals(listOf("zh"), PlayerFiltro.buscar(canais, "新闻").map { it.id })          // no meio do nome (sem espaço)
        assertEquals(listOf("th"), PlayerFiltro.buscar(canais, "ช่อง").map { it.id })
        assertEquals(listOf("hi"), PlayerFiltro.buscar(canais, "दूरदर्शन").map { it.id })
        assertEquals(listOf("el"), PlayerFiltro.buscar(canais, "ειδησεις").map { it.id })      // sem o acento grego
        assertEquals(listOf("he"), PlayerFiltro.buscar(canais, "כאן").map { it.id })
        assertEquals(listOf("ja"), PlayerFiltro.buscar(canais, "朝日").map { it.id })
        assertEquals(listOf("ko"), PlayerFiltro.buscar(canais, "뉴스").map { it.id })
        assertEquals(listOf("pt"), PlayerFiltro.buscar(canais, "noticias").map { it.id })     // o latino segue igual
    }

    @Test fun buscaDeFilmeESerieEmOutrasEscritas() {
        val filmes = listOf(Filme("1", "f", "Брат 2"), Filme("2", "f", "千と千尋の神隠し"), Filme("3", "f", "Matrix"))
        assertEquals(listOf("1"), Vod.buscar(filmes, "брат").map { it.id })
        assertEquals(listOf("2"), Vod.buscar(filmes, "千尋").map { it.id })
        val series = listOf(Serie("a", "f", "Друзья"), Serie("b", "f", "النهاية"), Serie("c", "f", "Dark"))
        assertEquals(listOf("a"), Series.buscar(series, "друзья").map { it.id })
        assertEquals(listOf("b"), Series.buscar(series, "النهاية").map { it.id })
    }

    @Test fun buscaUnicaEPedidoDeCanalAchamNoMeioEmEscritaSemEspaco() {
        // A busca única (HOME) e o "coloca no canal X" (voz/IA): palavra CJK curta no meio do nome também vale.
        assertEquals(listOf("zh"), BuscaUnica.filtrar(canais, "新闻") { it.nome }.map { it.id })
        // Revisão de 03/12/2026: o meio continua "só contém" (3), o começo do nome vale mais; senão um ideograma comum
        // ("台") ficava com a mesma nota em todo nome que o tivesse em qualquer ponto.
        assertEquals(3, BuscaUnica.pontos("中央电视台新闻", BuscaUnica.palavras("新闻")))
        assertEquals(3, BuscaUnica.pontos("中央电视台新闻", BuscaUnica.palavras("台")))
        assertEquals(1, BuscaUnica.pontos("中央电视台新闻", BuscaUnica.palavras("中央")))
        assertEquals(1, BuscaUnica.pontos("台湾台", BuscaUnica.palavras("台")))
        assertEquals(listOf("zh"), CanalBusca.buscar(canais, "新闻").map { it.canal.id })
        assertEquals(listOf("ru"), CanalBusca.buscar(canais, "первый канал").map { it.canal.id })
        // Latino continua pedindo 4 letras para casar no meio da palavra ("sic" não acha "music box").
        assertTrue(CanalBusca.buscar(listOf(c("m", "Music Box")), "sic").isEmpty())
    }

    @Test fun pedidoDeCanalCjkDeUmIdeogramaSoNaoCasaNoMeio() {
        // Revisão de 03/12/2026: "台" (estação) está no nome de quase todo canal chinês; no meio do nome, um ideograma só
        // não é pedaço de nome, como as 3 letras do latino ("sic" em "music"). Dois ou mais já são ("卫视" = satélite).
        val cn = listOf(c("a", "中央电视台新闻"), c("b", "湖南卫视"), c("c", "浙江卫视"), c("d", "台湾台"))
        assertEquals(listOf("d"), CanalBusca.buscar(cn, "台").map { it.canal.id })
        assertEquals(setOf("b", "c"), CanalBusca.buscar(cn, "卫视").map { it.canal.id }.toSet())
        // Tailandês é alfabético (sem espaço, mas letra por letra): no meio, as mesmas 4+ letras do latino.
        val th = listOf(c("t", "ช่องข่าว"))
        assertEquals(listOf("t"), CanalBusca.buscar(th, "ข่าว").map { it.canal.id })
        assertTrue(CanalBusca.buscar(th, "อง").isEmpty())
    }

    @Test fun buscaNosAjustesComATvEmOutraLingua() {
        // A busca dos ajustes usa a língua da TV: em russo, japonês, árabe... não achava linha nenhuma.
        val e = listOf(BuscaAjustes.Entrada(1, "Размер текста", "Шрифт на экране"), BuscaAjustes.Entrada(2, "画面の明るさ", ""),
            BuscaAjustes.Entrada(3, "حجم الخط", ""))
        assertEquals(listOf(1), BuscaAjustes.procurar(e, "текст", emptyList()).map { it.aba })
        assertEquals(listOf(1), BuscaAjustes.procurar(e, "шрифт", emptyList()).map { it.aba })
        assertEquals(listOf(2), BuscaAjustes.procurar(e, "明るさ", emptyList()).map { it.aba })
        assertEquals(listOf(3), BuscaAjustes.procurar(e, "الخط", emptyList()).map { it.aba })
    }

    // ---------------------------------------------------------------- (a) séries M3U não se juntam mais

    @Test fun seriesDiferentesEmOutraEscritaNoMesmoGrupoNaoViramUma() {
        val lista = listOf(
            c("r1", "Друзья S01E01", url = "http://s/series/u/p/1.mp4", g = "Сериалы"),
            c("r2", "Сваты S01E01", url = "http://s/series/u/p/2.mp4", g = "Сериалы"),
            c("a1", "النهاية S01E01", url = "http://s/series/u/p/3.mp4", g = "مسلسلات"),
            c("a2", "الهيبة S01E01", url = "http://s/series/u/p/4.mp4", g = "مسلسلات"),
            c("z1", "琅琊榜 S01E01", url = "http://s/series/u/p/5.mp4", g = "电视剧"),
            c("z2", "甄嬛传 S01E01", url = "http://s/series/u/p/6.mp4", g = "电视剧"),
        )
        val cat = M3uVod.montar(lista, "f")
        assertEquals(listOf("Друзья", "Сваты", "النهاية", "الهيبة", "琅琊榜", "甄嬛传"), cat.series.map { it.nome })
        // Cada uma com o próprio episódio 1 (antes o 2º sumia no distinctBy do número).
        for (s in cat.series) assertEquals(1, cat.episodios.getValue(s.id).getValue(1).size)
        assertNotEquals(M3uVod.idSerie("Друзья", "Сериалы"), M3uVod.idSerie("Сваты", "Сериалы"))
    }

    @Test fun nomeSoDeSimboloOuEmojiNaoViraChaveVazia() {
        assertEquals("", PlayerFiltro.normalizar("★★★ 🎬"))   // não há letra: a busca segue sem achar por isso
        val lista = listOf(
            c("s1", "★★★ S01E01", url = "http://s/series/u/p/1.mp4", g = "Séries"),
            c("s2", "🎬🎬 S01E01", url = "http://s/series/u/p/2.mp4", g = "Séries"),
            c("s3", "♥ S01E01", url = "http://s/series/u/p/3.mp4", g = "Séries"),
        )
        val cat = M3uVod.montar(lista, "f")
        assertEquals(3, cat.series.size)
        assertEquals(3, cat.series.map { it.id }.toSet().size)
        // A id nunca corta um emoji ao meio (meio par de surrogates estragaria a chave gravada em JSON).
        val longa = M3uVod.idSerie("🎬".repeat(30), "g")
        assertFalse(Character.isHighSurrogate(longa.last()))
        // "Hoje na TV": dois programas só de símbolo no mesmo horário são duas linhas, não uma.
        fun cand(t: String, n: Int) = Lembretes.Candidato("c$n", "C$n", n, Programa("g$n", 1000, 2000, t))
        assertEquals(2, BuscaUnica.agrupar(listOf(cand("⚽⚽", 1), cand("🎾", 2))).size)
        assertEquals(1, BuscaUnica.agrupar(listOf(cand("Новости", 1), cand("НОВОСТИ", 2))).size)   // o mesmo programa junta
        assertEquals(2, BuscaUnica.agrupar(listOf(cand("Новости", 1), cand("Время", 2))).size)
    }

    // ---------------------------------------------------------------- (b) latino: a mesma saída de antes

    private val amostrasLatinas = listOf(
        "Esporte Interativo HD", "BR: Globo FHD", "[PT] RTP 1 HD", "ESPN 4K", "SporTV 2", "Notícias", "Ação & Aventura",
        "São Paulo F.C.", "Crème brûlée", "Ñandú", "Über Größe", "Straße", "Øresund", "Æon Flux", "Łódź", "Đà Nẵng", "Kraków",
        "Yıldız TV", "İstanbul", "Çağrı", "Şahin", "Ğ", "Ærø", "œuvre", "ﬁlm", "Canal²", "½ hora", "Ⅻ", "ª º", "™ TV",
        "  muitos   espaços  ", "a-b_c.d/e", "", " ", "---", "Mulher-Maravilha 1984", "O Senhor dos Anéis: Os Anéis de Poder 2022",
        "Vietnamese Tiếng Việt", "Hà Nội", "Ångström Å", "KK", "é", "́e", "aःb", "1⃣", "x҈y",
        "Čeština Šumava Žilina", "Hrvatska Ćevapi Đ", "Português Ĩ Ũ", "ỹ ẽ", "dž ǅ Ǆ", "ĳ Ĳ", "ŉ", "ſ", "ǈ", "Ꝺ", "ꞵ",
    )

    @Test fun latinoSaiIgualAoDeAntes() {
        for (s in amostrasLatinas) assertEquals("\"$s\"", normalizarAntigo(s), PlayerFiltro.normalizar(s))
        // As ids de série M3U já gravadas (Continuar, vistos) são as mesmas para todo nome com letra ou número. Só o nome
        // sem nenhum ("---") muda de propósito: antes todos esses viravam a mesma id do grupo.
        for (s in amostrasLatinas.filter { normalizarAntigo(Vod.nomeLimpo(it)).isNotEmpty() })
            assertEquals("id \"$s\"", idSerieAntiga(s, "Séries"), M3uVod.idSerie(s, "Séries"))
        assertNotEquals(M3uVod.idSerie("---", "Séries"), M3uVod.idSerie("***", "Séries"))
    }

    /**
     * Revisão de 03/12/2026: o grupo entra na conta da id, e lista árabe, russa ou chinesa costuma pôr título em inglês
     * num grupo na própria escrita. Esse grupo era "" (ou só a parte latina) na id gravada: a id de série latina continua
     * a mesma em QUALQUER grupo, senão o "Continuar", os vistos, o TMDB, os favoritos e a capa da HOME zeravam.
     */
    @Test fun idDeSerieLatinaNaoMudaComGrupoEmOutraEscrita() {
        val grupos = listOf("مسلسلات أجنبية", "Сериалы", "VOD | Сериалы", "电视剧 HBO", "ΣΕΙΡΕΣ", "סדרות", "ซีรีส์",
            "Séries", "Series ★", "Netflix 🇪🇸", "ＶＯＤ", "", "★")
        val nomes = listOf("Breaking Bad", "Friends", "Game of Thrones", "Dark", "La Casa de Papel (2017)", "Ñandú 2")
        for (g in grupos) for (n in nomes) assertEquals("\"$n\" em \"$g\"", idSerieAntiga(n, g), M3uVod.idSerie(n, g))
        // E pelo montar (a id que vai para o Serie.chave gravado).
        val cat = M3uVod.montar(listOf(c("bb", "Breaking Bad S01E01", url = "http://s/series/u/p/1.mp4", g = "مسلسلات أجنبية")), "f")
        assertEquals(idSerieAntiga("Breaking Bad", "مسلسلات أجنبية"), cat.series.single().id)
    }

    /**
     * Nome com parte latina E parte em outra escrita ("CCTV体育", "Кино 2023") muda de id DE PROPÓSITO: a id antiga só via
     * a parte latina, e "CCTV体育" e "CCTV新闻" no mesmo grupo viravam uma série só (episódios sumiam). Quem tinha essa
     * id antiga perde o "Continuar"/vistos daquela série uma vez; é o preço de separar as que estavam juntas.
     */
    @Test fun nomeMisturadoGanhaIdPropria() {
        assertEquals(idSerieAntiga("CCTV体育", "体育"), idSerieAntiga("CCTV新闻", "体育"))           // antes: a mesma série
        assertNotEquals(M3uVod.idSerie("CCTV体育", "体育"), M3uVod.idSerie("CCTV新闻", "体育"))
        assertNotEquals(idSerieAntiga("CCTV体育", "体育"), M3uVod.idSerie("CCTV体育", "体育"))     // muda: documentado
    }

    /**
     * Todo caractere de escrita latina, comum (pontuação, símbolos, números) ou herdada (acentos), sozinho e entre
     * letras: a saída é a de antes. A única exceção de propósito é o bloco de formas de largura cheia/meia (FF00-FFEF),
     * que agora vira o caractere normal ("ＣＣＴＶ１" = "cctv1"; antes sumia).
     */
    @Test fun todoCaractereLatinoComumOuHerdadoSaiIgual() {
        val escritas = setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED)
        var vistos = 0
        for (cp in 0..0x10FFFF) {
            if (cp in 0xD800..0xDFFF || cp in 0xFF00..0xFFEF || !Character.isDefined(cp)) continue
            if (Character.UnicodeScript.of(cp) !in escritas) continue
            val ch = String(Character.toChars(cp))
            for (s in listOf(ch, "a${ch}b", "Á${ch}1", "${ch}́x", "Z $ch")) {
                assertEquals("U+%04X em \"%s\"".format(cp, s), normalizarAntigo(s), PlayerFiltro.normalizar(s))
            }
            vistos++
        }
        assertTrue(vistos > 5_000)
    }

    /**
     * Texto misturado: as palavras latinas que saem são exatamente as de antes (as regras por palavra latina, como
     * "esporte"/"sport" do [ColunaRegras.ehEsporte] e os países do [CanalBusca], não mudam); só se somam as de outra escrita.
     */
    @Test fun emTextoMisturadoAsPalavrasLatinasSaoAsDeAntes() {
        val pool = ("abcxyzABCXYZ0189 -.:|/áéçãÕÜñ́̈" + "свтжЁЙёй" + "αβγΣςάΌ" + "الجزيرة" + "中文新闻" + "テレビガー" +
            "한국어" + "ช่องไทย" + "हिन्दी" + "שלום" + "★🎬").codePoints().toArray()
        val r = Random(20261203)
        repeat(20_000) {
            val s = buildString { repeat(r.nextInt(1, 14)) { appendCodePoint(pool[r.nextInt(pool.size)]) } }
            val novas = PlayerFiltro.normalizar(s).split(' ').filter { p -> p.isNotEmpty() && p.all { it in 'a'..'z' || it in '0'..'9' } }
            val antigas = normalizarAntigo(s).split(' ').filter { it.isNotEmpty() }
            assertEquals("\"$s\"", antigas, novas)
        }
        assertTrue(ColunaRegras.ehEsporte("Спорт sport", "x"))
        assertTrue(ColunaRegras.ehEsporte("体育ESPN", "x"))      // a marca colada no CJK ainda é palavra solta
        assertTrue(ColunaRegras.ehEsporte("Sportклуб", "x"))
    }

    // ---------------------------------------------------------------- (d) acentos: só latino, grego e cirílico

    @Test fun tiraAcentoLatinoGregoECirilicoMasNaoAsMarcasQueSaoLetra() {
        assertEquals("ελλαδα", PlayerFiltro.normalizar("Ελλάδα"))
        assertEquals("κοσμοσ", PlayerFiltro.normalizar("ΚΌΣΜΟΣ"))            // sigma final = sigma
        assertEquals(PlayerFiltro.normalizar("κόσμος"), PlayerFiltro.normalizar("ΚΟΣΜΟΣ"))
        assertEquals("елка и", PlayerFiltro.normalizar("Ёлка Й"))
        // Tailandês e devanágari: a vogal/marca faz parte da palavra e fica (sem ela "ช่อง" viraria outra palavra).
        assertEquals("ช่อง", PlayerFiltro.normalizar("ช่อง"))
        assertEquals("हिन्दी", PlayerFiltro.normalizar("हिन्दी"))
        assertNotEquals(PlayerFiltro.normalizar("หนัง"), PlayerFiltro.normalizar("หนง"))
        // Japonês: o ten-ten distingue sílabas ("ガ" não é "カ"); a saída volta composta (NFC).
        assertEquals("ガ", PlayerFiltro.normalizar("ガ"))
        assertNotEquals(PlayerFiltro.normalizar("ガ"), PlayerFiltro.normalizar("カ"))
        assertEquals("한국", PlayerFiltro.normalizar("한국"))
        assertEquals("テレビー", PlayerFiltro.normalizar("テレビー"))          // a marca de som longo é parte da palavra
    }

    @Test fun largurasEDigitosDeOutrasEscritas() {
        assertEquals("cctv1", PlayerFiltro.normalizar("ＣＣＴＶ１"))
        assertEquals("テレビ", PlayerFiltro.normalizar("ﾃﾚﾋﾞ"))
        assertEquals("cctv5 体育", PlayerFiltro.normalizar("CCTV5体育"))       // latino e CJK colados: duas palavras
        assertEquals("mbc 2", PlayerFiltro.normalizar("MBC ٢"))              // dígito árabe-índico = 2
        assertEquals("قناه", PlayerFiltro.normalizar("قنـــاة"))              // tatweel (alongamento) não separa; ة = ه
    }

    @Test fun arabePersaEHebraico() {
        // ZWNJ/ZWJ (U+200C/U+200D) no meio da palavra persa só mudam a forma da letra: não separam, e quem digita sem
        // ele acha ("می‌خواهم" = "میخواهم").
        assertEquals("ميخواهم", PlayerFiltro.normalizar("می\u200Cخواهم"))   // ی = ي (ver (g))
        assertEquals(PlayerFiltro.normalizar("میخواهم"), PlayerFiltro.normalizar("می\u200Dخواهم"))
        assertEquals("a b", PlayerFiltro.normalizar("a\u200Cb"))                 // no latino segue separando, como antes
        // Vogais e hamza do árabe e pontos do hebraico saem, como o acento latino: "احمد" acha "أحمد".
        assertEquals("احمد", PlayerFiltro.normalizar("أحمد"))
        assertEquals("محمد", PlayerFiltro.normalizar("مُحَمَّد"))
        assertEquals("الاخباريه", PlayerFiltro.normalizar("الإخبارية"))   // ة = ه (ver (g))
        assertEquals("שלום", PlayerFiltro.normalizar("שָׁלוֹם"))
        assertEquals(listOf("ar"), PlayerFiltro.buscar(canais, "الاخبارية").map { it.id })
    }

    // ---------------------------------------------------------------- (e) erro de digitação só em alfabeto

    /**
     * Revisão de 03/12/2026: com as chaves CJK, a tolerância de 1-2 letras erradas do [CanalBusca] e da [BuscaUnica]
     * passou a valer em ideograma, kana, hangul e nas abugidas, contando cada caractere como uma letra latina. Canais de
     * província diferem em UM ideograma ("湖南卫视" x "湖北卫视", "东方" x "西方") e o [CanalBusca.escolher] toca o 1º
     * resultado: voz ou IA tocavam o canal errado. Fora dos alfabetos (latino, cirílico, grego, armênio, georgiano) o
     * nome tem de bater certo.
     */
    @Test fun erroDeDigitacaoSoValeEmAlfabeto() {
        val hunan = c("hn", "湖南卫视"); val hubei = c("hb", "湖北卫视")
        assertEquals(listOf("hn"), CanalBusca.buscar(listOf(hunan, hubei), "湖南卫视").map { it.canal.id })
        assertEquals(listOf("hb"), CanalBusca.buscar(listOf(hunan, hubei), "湖北卫视").map { it.canal.id })
        assertTrue(CanalBusca.escolher(listOf(hubei), "湖南卫视", { true }) is CanalBusca.Escolha.NaoAchou)
        assertTrue(CanalBusca.escolher(listOf(hunan), "湖北卫视", { true }) is CanalBusca.Escolha.NaoAchou)
        assertTrue(CanalBusca.buscar(listOf(c("xf", "西方卫视")), "东方卫视").isEmpty())
        assertTrue(CanalBusca.buscar(listOf(c("tb", "テレビ東京")), "テレビ東北").isEmpty())       // kana + kanji
        assertTrue(CanalBusca.buscar(listOf(c("kb", "연합뉴스")), "연합뉴수").isEmpty())            // hangul
        assertTrue(CanalBusca.buscar(listOf(c("th", "ไทยรัฐ")), "ไทยรัด").isEmpty())                // tailandês (abugida)
        assertTrue(CanalBusca.buscar(listOf(c("hi", "आज तकनीक")), "आज तकनीख").isEmpty())         // devanágari (abugida)
        assertTrue(CanalBusca.buscar(listOf(c("ar", "الجزيرة")), "الجزيرت").isEmpty())            // árabe (abjad)
        assertTrue(CanalBusca.buscar(listOf(c("mx", "CCTV5体育")), "CCTV5新育").isEmpty())         // parte CJK do nome misto
        // O latino (e o cirílico/grego) seguem tolerantes, também na parte latina de um nome misto.
        assertEquals(listOf("g"), CanalBusca.buscar(listOf(c("g", "TV Globo")), "glob0").map { it.canal.id })
        assertEquals(listOf("g"), CanalBusca.buscar(listOf(c("g", "TV Globo")), "glbo").map { it.canal.id })
        assertEquals(listOf("ru"), CanalBusca.buscar(canais, "перый").map { it.canal.id })
        assertEquals(listOf("el"), CanalBusca.buscar(canais, "ειδησις").map { it.canal.id })
        assertEquals(listOf("mx"), CanalBusca.buscar(listOf(c("mx", "CCTV5体育")), "CCVT5体育").map { it.canal.id })
        // A busca única (HOME) e a dos ajustes: a mesma regra na tolerância de uma letra.
        assertEquals(null, BuscaUnica.pontosNorm("湖北卫视", BuscaUnica.palavras("湖南卫视"), tolerante = true))
        assertEquals(null, BuscaUnica.pontosNorm("ไทยรัฐ", BuscaUnica.palavras("ไทยรัด"), tolerante = true))
        assertEquals(null, BuscaUnica.pontosNorm("абв台", BuscaUnica.palavras("абвг"), tolerante = true))
        assertEquals(4, BuscaUnica.pontosNorm(PlayerFiltro.normalizar("Первый канал"), BuscaUnica.palavras("првый"), tolerante = true))
        assertEquals(4, BuscaUnica.pontosNorm("netflix", BuscaUnica.palavras("netflx"), tolerante = true))
        assertTrue(BuscaUnica.filtrar(listOf(hubei), "湖南卫视", tolerante = true) { it.nome }.isEmpty())
    }

    // ---------------------------------------------------------------- (f) dígito de outra escrita = dígito ASCII

    /**
     * Revisão de 03/12/2026: o dígito de outra escrita virava 0-9 mas com a marca de "outra escrita", e o ASCII com a de
     * latino: "شبکه۳" saía "شبکه3" (colado) e "شبکه3" saía "شبکه 3"; "MBC٢" saía "mbc 2" e "MBC2" "mbc2". Agora é igual.
     */
    @Test fun digitoDeOutraEscritaSeComportaComoAscii() {
        assertEquals(PlayerFiltro.normalizar("شبکه3"), PlayerFiltro.normalizar("شبکه۳"))
        assertEquals("شبكه 3", PlayerFiltro.normalizar("شبکه۳"))                  // ک = ك (ver (g))
        assertEquals(PlayerFiltro.normalizar("MBC2"), PlayerFiltro.normalizar("MBC٢"))
        assertEquals("mbc2", PlayerFiltro.normalizar("MBC٢"))
        assertEquals("2023", PlayerFiltro.normalizar("٢٠٢٣"))
        assertEquals("डीडी 1", PlayerFiltro.normalizar("डीडी१"))                                 // devanágari
        assertEquals(listOf("f"), PlayerFiltro.buscar(listOf(c("f", "شبکه 3")), "شبکه۳").map { it.id })
        assertEquals(listOf("m"), PlayerFiltro.buscar(listOf(c("m", "MBC2")), "MBC٢").map { it.id })
        assertEquals(M3uVod.idSerie("MBC2", "x"), M3uVod.idSerie("MBC٢", "x"))
    }

    // ---------------------------------------------------------------- (g) variantes de letra do árabe/persa/urdu

    /**
     * Revisão de 03/12/2026: sem tolerância a erro no árabe (ver [erroDeDigitacaoSoValeEmAlfabeto]), as variantes de
     * grafia (não são erro) deixaram de se achar: o persa digita "ک"/"ی" onde o árabe tem "ك"/"ي", "ة" e "ه" e "ى" e "ي"
     * se trocam no fim da palavra. O [PlayerFiltro.normalizar] dobra para UMA forma, a do árabe (como o Lucene):
     * ک→ك, ی/ى→ي, ة/ۀ/ھ/ہ→ه, أ/إ/آ/ٱ→ا.
     */
    private val variantes = listOf(
        "شبکه 3" to "شبكه 3",               // kaf persa U+06A9 x kaf árabe U+0643
        "ایران" to "ايران",                 // yeh persa U+06CC x yeh árabe U+064A
        "الجزيره" to "الجزيرة",             // heh x teh marbuta
        "مصری" to "مصرى",                   // yeh persa x alef maqsura
        "قناة الحياة" to "قناه الحياه",     // teh marbuta x heh
        "روسيا اليوم" to "روسیا الیوم",     // yeh árabe x yeh persa
        "أحمد" to "احمد", "إيمان" to "ايمان", "آسيا" to "اسيا", "ٱلله" to "الله",   // alef com hamza, madda, wasla
        "خانۀ" to "خانه", "خانه\u0654" to "خانه",  // heh com yeh em cima (persa), junta ou separada
        "ھند" to "هند", "ہند" to "هند", "ۂ" to "ه",   // heh do urdu (doachashmee, goal)
    )

    /** Texto copiado de PDF (formas de apresentação) e "ۀ" com sinal vocálico em cima também viram a forma comum. */
    @Test fun formasDeApresentacaoEVogalSobreOEzafe() {
        assertEquals(PlayerFiltro.normalizar("قناة"), PlayerFiltro.normalizar("\uFED7\uFEE8\uFE8E\uFE93"))
        assertEquals(PlayerFiltro.normalizar("لا"), PlayerFiltro.normalizar("\uFEFB"))
        assertEquals("خانه", PlayerFiltro.normalizar("خانۀ"))
        assertEquals("خانه", PlayerFiltro.normalizar("خانۀ\u064E"))
        // A ligadura latina "ﬁ" (FB01, fora do bloco árabe) continua como antes.
        assertEquals("a b", PlayerFiltro.normalizar("a\uFB01b"))
        assertEquals("ە", PlayerFiltro.normalizar("ە"))
    }

    @Test fun variantesDoArabeEPersaViramUmaSo() {
        for ((a, b) in variantes) {
            assertEquals("\"$a\" x \"$b\"", PlayerFiltro.normalizar(a), PlayerFiltro.normalizar(b))
            assertEquals("\"$a\" x \"$b\"", PlayerFiltro.sameNameKey(a), PlayerFiltro.sameNameKey(b))
            assertEquals("\"$a\" x \"$b\"", M3uVod.idSerie(a, "مسلسلات"), M3uVod.idSerie(b, "مسلسلات"))
            assertEquals("\"$a\" x \"$b\"", Vod.chaveNome(a), Vod.chaveNome(b))
        }
        // A forma escolhida (documentada no normalizar): a do árabe.
        assertEquals("شبكه 3", PlayerFiltro.normalizar("شبکه ۳"))
        assertEquals("ايران", PlayerFiltro.normalizar("ایران"))
        assertEquals("قناه الحياه", PlayerFiltro.normalizar("قناة الحياة"))
        assertEquals("مصري", PlayerFiltro.normalizar("مصرى"))
        // Letras que são outras de verdade continuam outras: "گ" (gaf) não é "ك", "ت" não é "ة".
        assertNotEquals(PlayerFiltro.normalizar("گل"), PlayerFiltro.normalizar("كل"))
        assertNotEquals(PlayerFiltro.normalizar("الجزيرت"), PlayerFiltro.normalizar("الجزيرة"))
    }

    @Test fun variantesDoArabeSeAchamNasTresBuscas() {
        for ((a, b) in variantes) for ((nome, termo) in listOf(a to b, b to a)) {
            val msg = "nome \"$nome\", busca \"$termo\""
            val canal = c("x", nome)
            assertEquals(msg, listOf("x"), CanalBusca.buscar(listOf(canal), termo).map { it.canal.id })
            val e = CanalBusca.escolher(listOf(canal), termo, { true })
            assertTrue(msg, e is CanalBusca.Escolha.Achou && e.canal.id == "x")
            assertTrue(msg, BuscaUnica.pontosNorm(PlayerFiltro.normalizar(nome), BuscaUnica.palavras(termo), tolerante = true) != null)
            assertEquals(msg, listOf("x"), PlayerFiltro.buscar(listOf(canal), termo).map { it.id })
        }
        // Escolhe o canal certo entre os dois de verdade diferentes.
        val lista = listOf(c("j", "الجزيرة"), c("r", "روسيا اليوم"))
        assertEquals("j", (CanalBusca.escolher(lista, "الجزيره", { true }) as CanalBusca.Escolha.Achou).canal.id)
        assertEquals("r", (CanalBusca.escolher(lista, "روسیا الیوم", { true }) as CanalBusca.Escolha.Achou).canal.id)
    }

    @Test fun hebraicoELatinoNaoMudamComAsVariantesDoArabe() {
        // Hebraico: letra final (ם, ך, ן) segue como está; nada do árabe se aplica.
        assertEquals("שלום", PlayerFiltro.normalizar("שָׁלוֹם"))
        assertEquals("כאן 11", PlayerFiltro.normalizar("כאן 11"))
        assertEquals("מלך", PlayerFiltro.normalizar("מלך"))
        assertNotEquals(PlayerFiltro.normalizar("מלך"), PlayerFiltro.normalizar("מלכ"))
        assertEquals("הכי", PlayerFiltro.normalizar("הכי"))
        // Latino: o mesmo de antes (o teste de ouro cobre tudo; aqui nomes de canal árabes transliterados).
        for (s in listOf("Al Jazeera", "Shabakeh 3", "Iran TV", "Rotana Cinema", "MBC Masr", "Ñandú"))
            assertEquals(normalizarAntigo(s), PlayerFiltro.normalizar(s))
        // Misto: a parte latina sai igual, a árabe dobra.
        assertEquals("mbc مصر", PlayerFiltro.normalizar("MBC مصر"))
        assertEquals("rt روسيا اليوم", PlayerFiltro.normalizar("RT روسیا الیوم"))
    }
}
