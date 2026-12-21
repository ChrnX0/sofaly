package br.paulo.tvlauncher.web

import br.paulo.tvlauncher.ClockAge

/**
 * TV ao vivo oficial (02/12/2026): o catálogo e as regras puras da tela que toca a live que a PRÓPRIA emissora publica
 * no YouTube.
 *
 * Porquê: pôr o sinal de uma emissora no app exige autorização dela, e o Paulo não tem advogado para pedir. Para quê: a
 * pessoa assiste a live oficial dentro do Sofaly sem que o Sofaly extraia ou repasse o sinal: quem toca é o player
 * embutido oficial do YouTube (IFrame Player API), com a marca e os anúncios do YouTube. Como: [ALL] guarda só canais
 * conferidos com a live no ar (curl simples nas páginas /live, 02/12/2026); [embedHtml] monta a página do player (o
 * endereço de origem vai pelo baseUrl, que o YouTube exige: erro 153 sem ele); [fallsBack] diz quando o canal não deixa
 * tocar embutido (erros 101/150/153) e a tela passa para o app do YouTube ([youtubeAppUri]). Termos lidos em
 * developers.google.com/youtube/terms/required-minimum-functionality: nada por cima do player, viewport de pelo menos
 * 200x200 e sem mudar o que a documentação não descreve. Só lógica (sem Android), testada em LiveChannelsTest.
 */
object LiveChannels {
    /**
     * Um canal: [id] é o nome curto (extra da tela), [youtubeId] o canal do YouTube (UC...), [handle] o @nome da página
     * (null = só o id do canal), [embeds] = false quando o dono bloqueia o player embutido
     * (erro 150 conferido na Sala em 02/12: CNN Brasil, SBT News, Jovem Pan News, Sky News, NASA): o canal abre direto no app do YouTube, sem passar pelo erro.
     */
    data class Channel(val id: String, val name: String, val youtubeId: String, val handle: String?, val embeds: Boolean = true,
                       /** País da emissora (ISO 3166-1 alfa-2, minúsculas); null = internacional (Euronews, Africanews: redação de vários países). */
                       val country: String?,
                       /** Língua da transmissão (ISO 639-1): quem não tem canal do próprio país vê primeiro os na sua língua. */
                       val lang: String) {
        /** Caminho do canal no youtube.com: "@handle" ou "channel/UC...". */
        val youtubePath: String get() = handle?.let { "@$it" } ?: "channel/$youtubeId"
    }

    /** Só canais conferidos (02/12/2026) com live no ar naquele dia. TV Brasil, TV Senado, Canção Nova e RedeTV só tinham evento agendado: ficam de fora até terem live contínua. */
    val ALL = listOf(
        // SBT e Record News passaram a recusar o player embutido (erro 150 nas duas, Sala, 10/12/2026): direto no app. O mesmo sinal
        // (curl em embed/live_stream) apontou Euronews English, ABC News Live, WION e RTVE Noticias.
        Channel("sbt", "SBT", "UCR3TOnFWDeAlT-Ho6LueDmg", "sbt", embeds = false, country = "br", lang = "pt"),
        Channel("record-news", "Record News", "UCuiLR4p6wQ3xLEm15pEn1Xw", "recordnews", embeds = false, country = "br", lang = "pt"),
        Channel("cnn-brasil", "CNN Brasil", "UCvdwhh_fDyWccR42-rReZLw", "CNNbrasil", embeds = false, country = "br", lang = "pt"),
        Channel("sbt-news", "SBT News", "UC376n347Ob5Lwzq2WGzF1AA", "SBTNews", embeds = false, country = "br", lang = "pt"),
        Channel("jovem-pan-news", "Jovem Pan News", "UCP391YRAjSOdM_bwievgaZA", "jovempannews", embeds = false, country = "br", lang = "pt"),
        Channel("tv-aparecida", "TV Aparecida", "UCfYrK5JU5EznsnK3wQE7iIg", "TVAparecida", country = "br", lang = "pt"),
        Channel("canal-rural", "Canal Rural", "UCPumJ2ayrr-JDsA9JDCUDDQ", "canalrural", country = "br", lang = "pt"),
        // Internacionais (em inglês), conferidos no ar em 02/12/2026 pela página /live de cada canal.
        Channel("al-jazeera", "Al Jazeera English", "UCNye-wNBqNL5ZzHSJj3l8Bg", "aljazeeraenglish", country = "qa", lang = "en"),
        Channel("france-24", "France 24 English", "UCCCPCZNChQdGa9EkATeye4g", "france24", country = "fr", lang = "en"),
        Channel("euronews", "Euronews English", "UCSrZ3UV4jOidv8ppoVuvW9Q", "euronews", embeds = false, country = null, lang = "en"),
        // Mais países (02/12/2026): a página /live de cada um mostrou, no próprio player, o nome do canal, "assistindo agora" e o mesmo
        // channelId daqui. São emissoras públicas ou jornalísticas que publicam o sinal delas no YouTube; se o dono bloquear o player
        // embutido, a tela cai no app do YouTube sozinha.
        Channel("dw-news", "DW News", "UCknLrEdhRCp1aegoMqRaCZg", "dwnews", country = "de", lang = "en"),
        Channel("euronews-pt", "Euronews Português", "UCUmEPYxmnyQDeRUcFkslmQw", "euronewspt", country = null, lang = "pt"),
        Channel("france-24-es", "France 24 Español", "UCUdOoVWuWmgo1wByzcsyKDQ", "france24_es", country = "fr", lang = "es"),
        Channel("nhk-world", "NHK World-Japan", "UCSPEjw8F2nQDtmUKPFNF7_A", "NHKWORLDJAPAN", country = "jp", lang = "en"),
        Channel("abc-australia", "ABC News Australia", "UCVgO39Bk5sMo66-6o6Spn6Q", "abcnewsaustralia", country = "au", lang = "en"),
        Channel("sky-news", "Sky News", "UCoMdktPbSTixAyNGwb-UYkQ", "skynews", embeds = false, country = "gb", lang = "en"),
        // Idiomas para quem mora no Brasil (02/12/2026): a página /live mostrou o nome do canal no player, a contagem de quem assiste e o mesmo channelId daqui.
        Channel("dw-es", "DW Español", "UCT4Jg8h03dD0iN3Pb5L0PMA", "DWEspanol", country = "de", lang = "es"),
        Channel("euronews-es", "Euronews Español", "UCyoGb3SMlTlB8CLGVH4c8Rw", "euronewses", country = null, lang = "es"),
        Channel("euronews-it", "Euronews Italiano", "UC1mX9vuLOYf8fhaXS_KcDRg", "euronewsit", country = null, lang = "it"),
        Channel("euronews-fr", "Euronews Français", "UCW2QcKZiU8aUGg4yxCIditg", "euronewsfr", country = null, lang = "fr"),
        Channel("euronews-de", "Euronews Deutsch", "UCACdxU3VrJIJc7ujxtHWs1w", "euronewsde", country = null, lang = "de"),
        Channel("abc-news-live", "ABC News Live (EUA)", "UCBi2mrWuNuyYy4gbM6fU18Q", "ABCNews", embeds = false, country = "us", lang = "en"),
        // Mais quatro (02/12/2026, mesma prova): WION (Índia, privado), CBS News 24/7, NBC News NOW e Bloomberg Television (EUA). Fora de propósito:
        // canais controlados por governo sem independência editorial (TRT World, RT, CGTN, Press TV), decisão do coordenador.
        Channel("wion", "WION", "UC_gUM8rL-Lrg6O3adPW9K1g", "WION", embeds = false, country = "in", lang = "en"),
        Channel("cbs-news", "CBS News 24/7", "UC8p1vwvWtl6T73JiExfWs1g", "CBSNews", country = "us", lang = "en"),
        Channel("nbc-news-now", "NBC News NOW", "UCeY0bbntWzzVIaj2z3QigXg", "NBCNews", country = "us", lang = "en"),
        Channel("bloomberg", "Bloomberg Television", "UCIALMKvObZNtJ6AmdCLP7Lg", "markets", country = "us", lang = "en"),
        Channel("rtve-noticias", "RTVE Noticias (Espanha)", "UC7QZIf0dta-XPXsp9Hv4dTw", "RTVEnoticias", embeds = false, country = "es", lang = "es"),
        Channel("tv5monde", "TV5MONDE", "UCJsZHPR1jqKu-soDmKNMBFg", "tv5monde", country = "fr", lang = "fr"),
        Channel("africanews", "Africanews", "UC1_E8NeF5QHY2dtdLRBCCLA", "africanews", country = null, lang = "en"),
        Channel("nasa", "NASA", "UCLA_DiR1FfKNvjuUpBHmylQ", "nasa", embeds = false, country = "us", lang = "en"),
    )

    fun byId(id: String?): Channel? = ALL.firstOrNull { it.id == id?.trim() }

    /** Escolhas do filtro de país da tela (03/12/2026): [ALL_COUNTRIES] = todos; [INTERNATIONAL] = os sem país; senão o código. */
    const val ALL_COUNTRIES = ""
    const val INTERNATIONAL = "intl"

    /**
     * A ordem da tela: primeiro os canais do país da TV, depois os na língua dela, depois o resto, cada grupo na ordem de
     * [ALL]. Porquê: a lista mistura 8 países e 6 línguas; quem mora no Brasil quer o SBT em cima, quem mora em Portugal
     * (sem canal português) quer a Euronews em português antes da NHK. [tvCountry]/[tvLang] vêm do idioma do sistema.
     */
    fun ordered(tvCountry: String?, tvLang: String?, list: List<Channel> = ALL): List<Channel> {
        val pais = tvCountry?.trim()?.lowercase().orEmpty()
        val lingua = tvLang?.trim()?.lowercase().orEmpty()
        return list.sortedBy { c -> when {
            pais.isNotEmpty() && c.country == pais -> 0
            lingua.isNotEmpty() && c.lang == lingua -> 1
            else -> 2
        } }   // sortedBy é estável: dentro de cada grupo fica a ordem de ALL
    }

    /** As escolhas do filtro: os países que têm canal, na ordem de [ordered] (o da TV primeiro), e [INTERNATIONAL] se houver. */
    fun countryChoices(tvCountry: String?, tvLang: String?): List<String> =
        ordered(tvCountry, tvLang).map { it.country ?: INTERNATIONAL }.distinct()

    /** Os canais de uma escolha do filtro, na ordem de [ordered]. Escolha que não existe mais = todos. */
    fun filtered(choice: String?, tvCountry: String?, tvLang: String?): List<Channel> {
        val todos = ordered(tvCountry, tvLang)
        val c = choice?.trim()?.lowercase().orEmpty()
        if (c == ALL_COUNTRIES) return todos
        val sel = todos.filter { (it.country ?: INTERNATIONAL) == c }
        return sel.ifEmpty { todos }
    }

    /** Origem que o YouTube vê como "quem está embutindo" (Referer do baseUrl da página). */
    const val ORIGIN = "https://sofaly.tv/"

    /** O endereço da live do canal no player embutido (a live em andamento, sem precisar saber o id do vídeo). */
    fun embedUrl(c: Channel): String =
        "https://www.youtube.com/embed/live_stream?channel=${c.youtubeId}&autoplay=1&enablejsapi=1&playsinline=1&rel=0&origin=https://sofaly.tv"

    /** O mesmo endereço que a página /live do canal usa no app do YouTube da TV (aparece nos metadados da página: al:android:url). */
    fun youtubeAppUri(c: Channel): String = "vnd.youtube://www.youtube.com/${c.youtubePath}/live?feature=applinks"

    /**
     * Erros do player: 101 e 150 = o dono não deixa tocar embutido; 153 = faltou o Referer (nosso). Nos três a tela
     * abre o app do YouTube. Os outros (2, 5, 100...) são falha do vídeo naquele momento: só avisa.
     */
    /** Estado do player do YouTube (onStateChange) em palavras: -1 sem início, 0 acabou, 1 tocando, 2 pausado, 3 carregando, 5 na fila. */
    fun stateName(code: Int): String = when (code) {
        -1 -> "sem-inicio"; 0 -> "acabou"; 1 -> "tocando"; 2 -> "pausado"; 3 -> "carregando"; 5 -> "na-fila"; else -> "estado-$code"
    }

    fun fallsBack(code: Int): Boolean = code == 101 || code == 150 || code == 153

    /**
     * Recusa lembrada (10/12/2026). Porquê: a lista fixa de [Channel.embeds] envelhece (SBT e Record News passaram a dar
     * 150), e cada OK num canal que recusa custava ~4 s de tela preta: o processo `:browser` nascendo, o WebView subindo
     * e o YouTube respondendo "não pode embutir" ~2,4 s depois. Para quê: da 2ª vez em diante o canal abre direto no app
     * do YouTube, da própria lista, sem nem subir o `:browser`. Como: a tela do player grava o instante da recusa
     * ([refusalKey], prefs do player); a lista lê e decide com [opensEmbedded]. Só 101 e 150 (decisão do dono do canal);
     * o 153 é defeito nosso (Referer) e não pode ficar escondido. Passados [REFUSAL_TTL_MS], tenta embutido de novo: o
     * dono pode voltar a liberar.
     */
    fun ownerRefuses(code: Int): Boolean = code == 101 || code == 150

    const val REFUSAL_TTL_MS = 7L * 24 * 60 * 60 * 1000

    fun refusalKey(c: Channel): String = "live_recusa_${c.id}"

    /** true = abre no player embutido; false = direto no app do YouTube. Relógio que voltou atrás conta como sem recusa. */
    fun opensEmbedded(c: Channel, refusedAt: Long, now: Long): Boolean =
        c.embeds && !(refusedAt > 0 && ClockAge.of(refusedAt, now) < REFUSAL_TTL_MS)

    /**
     * A página que a tela carrega com `loadDataWithBaseURL(ORIGIN, html, ...)`. Preta, o player ocupa tudo e NADA fica por
     * cima (regra do YouTube). O JS avisa a tela dos erros por `SofalyLive.erro(codigo)` e deixa OK/Play chamarem `alternar()`.
     */
    fun embedHtml(c: Channel): String = """
        <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}iframe{position:fixed;inset:0;width:100%;height:100%;border:0}</style></head>
        <body><iframe id="p" src="${embedUrl(c)}" allow="autoplay; encrypted-media; fullscreen" allowfullscreen></iframe>
        <script>
        var player;
        function onYouTubeIframeAPIReady(){player=new YT.Player('p',{events:{
          onReady:function(e){e.target.playVideo();},
          onStateChange:function(e){if(window.SofalyLive)SofalyLive.estado(e.data);},
          onError:function(e){if(window.SofalyLive)SofalyLive.erro(e.data);}}});}
        function alternar(){if(!player)return;player.getPlayerState()==1?player.pauseVideo():player.playVideo();}
        </script><script src="https://www.youtube.com/iframe_api"></script></body></html>
    """.trimIndent()
}
