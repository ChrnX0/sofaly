package br.paulo.tvlauncher.web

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
     * (null = só o id do canal), [hls] o fluxo oficial quando o próprio órgão publica um e a licença deixa tocar direto
     * (TV Câmara, CC BY 4.0): então toca no nosso player em vez do player do YouTube. [embeds] = false quando o dono bloqueia o player embutido
     * (erro 150 conferido na Sala em 02/12: CNN Brasil, SBT News, Jovem Pan News, Canal Gov, Sky News, NASA): o canal abre direto no app do YouTube, sem passar pelo erro.
     */
    data class Channel(val id: String, val name: String, val youtubeId: String, val handle: String?, val hls: String? = null, val embeds: Boolean = true) {
        /** Caminho do canal no youtube.com: "@handle" ou "channel/UC...". */
        val youtubePath: String get() = handle?.let { "@$it" } ?: "channel/$youtubeId"
    }

    /** Só canais conferidos (02/12/2026) com live no ar naquele dia. TV Brasil, TV Senado, Canção Nova e RedeTV só tinham evento agendado: ficam de fora até terem live contínua. */
    val ALL = listOf(
        Channel("sbt", "SBT", "UCR3TOnFWDeAlT-Ho6LueDmg", "sbt"),
        Channel("record-news", "Record News", "UCuiLR4p6wQ3xLEm15pEn1Xw", "recordnews"),
        Channel("cnn-brasil", "CNN Brasil", "UCvdwhh_fDyWccR42-rReZLw", "CNNbrasil", embeds = false),
        Channel("sbt-news", "SBT News", "UC376n347Ob5Lwzq2WGzF1AA", "SBTNews", embeds = false),
        Channel("jovem-pan-news", "Jovem Pan News", "UCP391YRAjSOdM_bwievgaZA", "jovempannews", embeds = false),
        Channel("tv-aparecida", "TV Aparecida", "UCfYrK5JU5EznsnK3wQE7iIg", "TVAparecida"),
        Channel("canal-gov", "Canal Gov", "UCjaWLFTNqLkq3ZY2BJ4NYRg", "CanalGov", embeds = false),
        Channel("canal-rural", "Canal Rural", "UCPumJ2ayrr-JDsA9JDCUDDQ", "canalrural"),
        // Internacionais (em inglês), conferidos no ar em 02/12/2026 pela página /live de cada canal.
        Channel("al-jazeera", "Al Jazeera English", "UCNye-wNBqNL5ZzHSJj3l8Bg", "aljazeeraenglish"),
        Channel("france-24", "France 24 English", "UCCCPCZNChQdGa9EkATeye4g", "france24"),
        Channel("euronews", "Euronews English", "UCSrZ3UV4jOidv8ppoVuvW9Q", "euronews"),
        // Mais países (02/12/2026): a página /live de cada um mostrou, no próprio player, o nome do canal, "assistindo agora" e o mesmo
        // channelId daqui. São emissoras públicas ou jornalísticas que publicam o sinal delas no YouTube; se o dono bloquear o player
        // embutido, a tela cai no app do YouTube sozinha.
        Channel("dw-news", "DW News", "UCknLrEdhRCp1aegoMqRaCZg", "dwnews"),
        Channel("euronews-pt", "Euronews Português", "UCUmEPYxmnyQDeRUcFkslmQw", "euronewspt"),
        Channel("france-24-es", "France 24 Español", "UCUdOoVWuWmgo1wByzcsyKDQ", "france24_es"),
        Channel("nhk-world", "NHK World-Japan", "UCSPEjw8F2nQDtmUKPFNF7_A", "NHKWORLDJAPAN"),
        Channel("abc-australia", "ABC News Australia", "UCVgO39Bk5sMo66-6o6Spn6Q", "abcnewsaustralia"),
        Channel("sky-news", "Sky News", "UCoMdktPbSTixAyNGwb-UYkQ", "skynews", embeds = false),
        // Idiomas para quem mora no Brasil (02/12/2026): a página /live mostrou o nome do canal no player, a contagem de quem assiste e o mesmo channelId daqui.
        Channel("dw-es", "DW Español", "UCT4Jg8h03dD0iN3Pb5L0PMA", "DWEspanol"),
        Channel("euronews-es", "Euronews Español", "UCyoGb3SMlTlB8CLGVH4c8Rw", "euronewses"),
        Channel("euronews-it", "Euronews Italiano", "UC1mX9vuLOYf8fhaXS_KcDRg", "euronewsit"),
        Channel("euronews-fr", "Euronews Français", "UCW2QcKZiU8aUGg4yxCIditg", "euronewsfr"),
        Channel("euronews-de", "Euronews Deutsch", "UCACdxU3VrJIJc7ujxtHWs1w", "euronewsde"),
        Channel("abc-news-live", "ABC News Live (EUA)", "UCBi2mrWuNuyYy4gbM6fU18Q", "ABCNews"),
        // Mais quatro (02/12/2026, mesma prova): WION (Índia, privado), CBS News 24/7, NBC News NOW e Bloomberg Television (EUA). Fora de propósito:
        // canais controlados por governo sem independência editorial (TRT World, RT, CGTN, Press TV), decisão do coordenador.
        Channel("wion", "WION", "UC_gUM8rL-Lrg6O3adPW9K1g", "WION"),
        Channel("cbs-news", "CBS News 24/7", "UC8p1vwvWtl6T73JiExfWs1g", "CBSNews"),
        Channel("nbc-news-now", "NBC News NOW", "UCeY0bbntWzzVIaj2z3QigXg", "NBCNews"),
        Channel("bloomberg", "Bloomberg Television", "UCIALMKvObZNtJ6AmdCLP7Lg", "markets"),
        Channel("rtve-noticias", "RTVE Noticias (Espanha)", "UC7QZIf0dta-XPXsp9Hv4dTw", "RTVEnoticias"),
        Channel("tv5monde", "TV5MONDE", "UCJsZHPR1jqKu-soDmKNMBFg", "tv5monde"),
        Channel("africanews", "Africanews", "UC1_E8NeF5QHY2dtdLRBCCLA", "africanews"),
        Channel("nasa", "NASA", "UCLA_DiR1FfKNvjuUpBHmylQ", "nasa", embeds = false),
        // TV Câmara: a Câmara dos Deputados libera a retransmissão ao vivo do sinal dela sob CC BY 4.0 (camara.leg.br/tv/562840-t),
        // com a marca d'água dela, que vai gravada no vídeo (canto superior direito) e NÃO pode ser coberta, cortada nem retirada.
        // O fluxo é o do próprio portal (HLS 1080p, conferido em 02/12/2026).
        Channel("tv-camara", "TV Câmara", "UC-ZkSRh-7UEuwXJQ9UMCFJA", null, hls = "https://stream3.camara.gov.br/tv1/manifest.m3u8"),
    )

    fun byId(id: String?): Channel? = ALL.firstOrNull { it.id == id?.trim() }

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
