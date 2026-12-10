package br.paulo.tvlauncher

/**
 * Biblioteca retrô da tela Jogos (21/11/2026, pedido do dono: "o hub reconhece os jogos da pasta e abre no emulador,
 * dentro da legalidade"). Só lógica, sem Android, para testar no PC (RetroLibraryTest).
 *
 * Porquê: os jogos que a pessoa já tem no pen drive (na Sala, 308 de Super Nintendo) não apareciam em lugar nenhum;
 * para jogar era preciso entrar no RetroArch e navegar por pastas.
 * Para quê: escolher o jogo pelo nome, no visual da cruz, e jogar com um OK, como num console.
 * Como: quem lê o pen drive é [RetroLibraryTv] pelo shell próprio (o mesmo caminho da aba Arquivos, que funciona até
 * no build da Play, sem "acesso a todos os arquivos"). Aqui fica: reconhecer o console pela pasta ou extensão, limpar o
 * nome, tirar repetidos e montar o pedido de abertura do emulador.
 *
 * Legalidade (decidido 21/11/2026): o Sofaly não traz jogo, não baixa jogo, não dá link para jogo e não baixa capa
 * de caixa (o acervo de capas do RetroArch não tem licença). A capa é a imagem que a pessoa deixou ao lado do jogo ou
 * uma capa desenhada pelo próprio Sofaly.
 */
object RetroLibrary {

    /**
     * Consoles reconhecidos. [extensoes] só valem sozinhas quando são exclusivas do console; as genéricas (.bin, .iso,
     * .zip, .chd, .cue, .7z) precisam de uma pasta com o nome do console. [nucleo] = núcleo do RetroArch para Android
     * da Play, em ordem de preferência (vem como módulo da Play: `lib<nucleo>.so` na pasta de bibliotecas do app; conferido na Sala em 21/11/2026,
     * 50 núcleos instalados), escolhido pelo desempenho no Chromecast 32 bits.
     */
    enum class Console(val nome: String, val extensoes: Set<String>, val pastas: Set<String>, val nucleos: List<String>) {
        NES("NES", setOf("nes", "fds", "unf", "unif"), setOf("nes", "nintendo", "famicom", "fc"), listOf("fceumm", "nestopia")),
        SNES("Super Nintendo", setOf("sfc", "smc", "swc", "fig"), setOf("snes", "sfc", "super nintendo", "supernintendo", "super famicom"), listOf("snes9x", "bsnes")),
        N64("Nintendo 64", setOf("n64", "z64", "v64"), setOf("n64", "nintendo 64", "nintendo64"), listOf("mupen64plus_next_gles3")),
        GB("Game Boy", setOf("gb"), setOf("gb", "game boy", "gameboy"), listOf("gambatte", "sameboy", "mgba")),
        GBC("Game Boy Color", setOf("gbc"), setOf("gbc", "game boy color", "gameboy color"), listOf("gambatte", "sameboy", "mgba")),
        GBA("Game Boy Advance", setOf("gba"), setOf("gba", "game boy advance", "gameboy advance"), listOf("mgba")),
        NDS("Nintendo DS", setOf("nds"), setOf("nds", "nintendo ds", "ds"), listOf("melondsds")),
        MD("Mega Drive", setOf("md", "gen", "smd"), setOf("megadrive", "mega drive", "genesis", "md"), listOf("genesis_plus_gx", "picodrive")),
        SMS("Master System", setOf("sms"), setOf("mastersystem", "master system", "sms"), listOf("genesis_plus_gx", "picodrive")),
        GG("Game Gear", setOf("gg"), setOf("gamegear", "game gear", "gg"), listOf("genesis_plus_gx", "picodrive")),
        PS1("PlayStation", setOf("pbp"), setOf("psx", "ps1", "playstation", "playstation 1"), listOf("pcsx_rearmed", "mednafen_psx_hw")),
        PSP("PSP", setOf("cso"), setOf("psp"), listOf("ppsspp")),
        ATARI2600("Atari 2600", setOf("a26"), setOf("atari2600", "atari 2600", "a2600"), listOf("stella")),
        PCE("PC Engine", setOf("pce"), setOf("pce", "pc engine", "pcengine", "turbografx"), listOf("geargrafx")),
    }

    /** Extensões que só contam com a pasta do console (sozinhas não dizem nada). */
    val GENERICAS = setOf("bin", "iso", "zip", "7z", "chd", "cue", "img")

    /**
     * Extensões exclusivas de um console que também são de outro formato comum: ".md" é Markdown (LEIAME.md, README.md).
     * Só viram jogo com a pasta do console (Mega Drive), senão todo texto .md do pen drive aparecia como jogo.
     */
    private val SO_COM_PASTA = setOf("md")

    /** [portugues] = tradução ou versão brasileira marcada no nome ("(PT-BR)", "(BR)"): vira um selo na tela. */
    class Jogo(val caminho: String, val console: Console, val nome: String, val regiao: Int, val capa: String?,
               val portugues: Boolean = false)

    private val IMAGENS = setOf("png", "jpg", "jpeg", "webp")

    private fun extensao(arquivo: String) = arquivo.substringAfterLast('/').substringAfterLast('.', "").lowercase()
    private fun normal(s: String) = s.lowercase().replace('_', ' ').replace('-', ' ').trim()

    /** O console de [caminho]: uma pasta com o nome dele (a mais próxima do arquivo vence) ou a extensão exclusiva. */
    fun console(caminho: String): Console? {
        val ext = extensao(caminho)
        val pastas = caminho.split('/').dropLast(1).map(::normal).reversed()
        val pelaPasta = pastas.firstNotNullOfOrNull { p -> Console.values().firstOrNull { p in it.pastas } }
        val pelaExtensao = Console.values().firstOrNull { ext in it.extensoes && ext !in SO_COM_PASTA }
        return when {
            pelaExtensao != null -> pelaExtensao   // .sfc é SNES mesmo numa pasta "Jogos"
            ext in SO_COM_PASTA -> Console.values().firstOrNull { ext in it.extensoes && pelaPasta == it }
            ext in GENERICAS -> pelaPasta
            else -> null
        }
    }

    /**
     * Nome para a tela: sem extensão, sem as marcas de catálogo ("(USA)", "[!]", "(Rev 1)"), "_" vira espaço e
     * "Legend of Zelda, The" vira "The Legend of Zelda".
     */
    fun nomeLimpo(caminho: String): String {
        var n = caminho.substringAfterLast('/')
        while ('.' in n && extensao(n).let { e -> e in GENERICAS || Console.values().any { e in it.extensoes } })
            n = n.substringBeforeLast('.')   // "Knights of the Round .sfc.sfc" (visto no pen drive da Sala)
        n = n.replace(Regex("""\s*[\(\[][^)\]]*([\)\]]|$)"""), "")   // "(USA)", "[!]" e o "(BR" sem fechar
            .replace('_', ' ').replace(Regex("""\s+"""), " ").trim()
        // "Legend of Zelda, The - ..." e "Lion King The" (sem vírgula, comum em coleções) viram "The Legend...".
        val artigo = Regex("""^(.*?),? (The)(\s+-.*)?$""").find(n)
            ?: Regex("""^(.*), (A|An|O|Os|As)(\s+-.*)?$""").find(n)
        if (artigo != null && artigo.groupValues[1].isNotBlank())
            n = artigo.groupValues[2] + " " + artigo.groupValues[1] + artigo.groupValues[3]
        return n.ifEmpty { caminho.substringAfterLast('/') }
    }

    /** Quanto a região agrada (menor = melhor): sem marca ou Brasil, depois EUA/Mundo, Europa, Japão, o resto. */
    fun regiao(caminho: String): Int {
        val n = caminho.substringAfterLast('/').lowercase()
        return when {
            "(brazil" in n || "(b)" in n || portugues(caminho) -> 0
            "(usa" in n || "(world" in n || "(u)" in n || "(ue)" in n -> 1
            "(europe" in n || "(e)" in n -> 2
            "(japan" in n || "(j)" in n -> 3
            Regex("""[\(\[]""").containsMatchIn(n) -> 4
            else -> 0
        }
    }

    /** Tradução ou versão brasileira marcada no nome. */
    fun portugues(caminho: String): Boolean =
        Regex("""[\(\[](pt-br|ptbr|br|br-u|brazil|portugu[eê]s)[\)\]-]?""", RegexOption.IGNORE_CASE)
            .containsMatchIn(caminho.substringAfterLast('/'))

    /** Arquivo que não é jogo de ninguém: pastas internas de apps, ocultos, lixo do macOS. */
    private fun ignorar(caminho: String): Boolean {
        val partes = caminho.split('/')
        return partes.any { it.startsWith('.') } || "/Android/" in caminho || "/LOST.DIR/" in caminho || "/System Volume Information/" in caminho ||
            partes.last().startsWith("._")
    }

    /**
     * Monta a biblioteca a partir da saída de `find <raiz> -type f` (uma linha por arquivo; `\r` do adb ignorado).
     * Repetidos (mesmo console e mesmo nome limpo) ficam um só, o da região preferida; entre formatos do mesmo jogo
     * o `.cue` vence (é ele que diz ao núcleo quais arquivos formam o disco; [arquivosDoCue] lista os que vão junto). Ordem: console, depois nome.
     */
    fun montar(saidaFind: String): List<Jogo> {
        val linhas = saidaFind.split(Regex("""\r?\n""")).map { it.trim() }.filter { it.startsWith('/') && !ignorar(it) }
        val imagens = linhas.filter { extensao(it) in IMAGENS }
            .associateBy { it.substringBeforeLast('.').lowercase() }
        val jogos = linhas.mapNotNull { c ->
            val con = console(c) ?: return@mapNotNull null
            Jogo(c, con, nomeLimpo(c), regiao(c), imagens[c.substringBeforeLast('.').lowercase()], portugues(c))
        }
        return agrupar(jogos)
    }

    /** Repetidos (mesmo console e nome limpo) ficam um só; ordem: console, depois nome. */
    private fun agrupar(jogos: List<Jogo>): List<Jogo> = jogos.groupBy { it.console to it.nome.lowercase() }.values
        .map { grupo -> grupo.minWith(compareBy<Jogo> { it.regiao }.thenBy { extensao(it.caminho) != "cue" }.thenBy { it.caminho }) }
        .sortedWith(compareBy<Jogo> { it.console.ordinal }.thenBy { it.nome.lowercase() })

    // ---------------------------------------------------------------- jogos de pastas da rede ("Na rede")

    /**
     * Um jogo que mora numa pasta da rede tem o caminho `rede://<id da conta>/<caminho na conta>` (o id, nunca a senha:
     * quem baixa busca a conta no armazém cifrado). Os que moram no pen drive continuam com o caminho de `/storage`.
     */
    const val PREFIXO_REDE = "rede://"

    fun ehRede(caminho: String) = caminho.startsWith(PREFIXO_REDE)

    fun caminhoRede(contaId: String, relativo: String) = PREFIXO_REDE + contaId + "/" + relativo

    class ArquivoRede(val contaId: String, val relativo: String)

    /** Separa um caminho `rede://...` em conta e caminho dentro dela; null se não for desse formato. */
    fun lerRede(caminho: String): ArquivoRede? {
        if (!ehRede(caminho)) return null
        val resto = caminho.removePrefix(PREFIXO_REDE)
        val i = resto.indexOf('/')
        if (i <= 0 || i == resto.length - 1) return null
        return ArquivoRede(resto.substring(0, i), resto.substring(i + 1))
    }

    /**
     * Monta os jogos das pastas da rede a partir dos caminhos relativos de cada conta. Console, nome e região vêm do
     * caminho DENTRO da conta (o id da conta não pode virar "pasta de console"); sem capa (não há imagem ao lado para ler).
     */
    fun montarRede(arquivos: List<ArquivoRede>): List<Jogo> = agrupar(arquivos.mapNotNull { a ->
        if (ignorar("/" + a.relativo) || a.relativo.any { it == '\n' || it == '\r' }) return@mapNotNull null
        val con = console(a.relativo) ?: return@mapNotNull null
        Jogo(caminhoRede(a.contaId, a.relativo), con, nomeLimpo(a.relativo), regiao(a.relativo), null, portugues(a.relativo))
    })

    /** Pen drive e rede numa lista só. O mesmo jogo nos dois lugares fica com a cópia local (abre sem baixar). */
    fun unir(locais: List<Jogo>, rede: List<Jogo>): List<Jogo> {
        if (rede.isEmpty()) return locais
        val tem = locais.mapTo(HashSet()) { it.console to it.nome.lowercase() }
        return (locais + rede.filter { (it.console to it.nome.lowercase()) !in tem })
            .sortedWith(compareBy<Jogo> { it.console.ordinal }.thenBy { it.nome.lowercase() })
    }

    /** Quantos jogos por console, na ordem dos consoles (prateleira "Consoles"). */
    fun porConsole(jogos: List<Jogo>): List<Pair<Console, Int>> =
        jogos.groupingBy { it.console }.eachCount().toList().sortedBy { it.first.ordinal }

    /** "Continuar": os jogados (caminho -> última vez em ms), o mais recente primeiro, no máximo [max]. */
    fun continuar(jogos: List<Jogo>, ultimaVez: Map<String, Long>, max: Int = 10): List<Jogo> =
        jogos.filter { (ultimaVez[it.caminho] ?: 0L) > 0L }.sortedByDescending { ultimaVez[it.caminho] }.take(max)

    /** Raiz de um volume em `/storage/<id>` (null fora de /storage). O emulado é `/storage/emulated/0`. */
    fun raizDoVolume(caminho: String): String? {
        val p = caminho.split('/')
        if (p.size < 4 || p[1] != "storage") return null
        return if (p[2] == "emulated") "/storage/emulated/${p.getOrNull(3) ?: return null}" else "/storage/${p[2]}"
    }

    // ---------------------------------------------------------------- abrir no RetroArch

    const val RETROARCH = "com.retroarch"
    const val RETROARCH_ATIVIDADE = "com.retroarch.browser.retroactivity.RetroActivityFuture"

    /**
     * Caminho 2 (escolhido pelo dono 21/11/2026): o RetroArch da Play não pede permissão de arquivos, mas lê a própria
     * pasta `Android/data/com.retroarch/files` em qualquer volume. Copiamos o jogo para lá NO MESMO pen drive (não gasta
     * a memória da TV, que tem ~800 MB livres). Null = o jogo não está num volume /storage.
     */
    fun destinoNoEmulador(caminho: String, pacote: String = RETROARCH): String? {
        val raiz = raizDoVolume(caminho) ?: return null
        return "$raiz/Android/data/$pacote/files/sofaly/${caminho.substringAfterLast('/')}"
    }

    fun aspas(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Sufixo do arquivo temporário da cópia: o `find` da biblioteca não o reconhece como jogo. */
    const val SUFIXO_TEMP = ".sofaly-part"

    /** Onde o `cp` em segundo plano guarda o próprio número de processo (o shell uid 2000 escreve aqui). */
    const val ARQ_PID = "/data/local/tmp/sofaly-retro.pid"

    /**
     * A cópia de um jogo grande não cabe no prazo de um comando do shell (o adb corta e a fila única trava). Por isso
     * ela roda em segundo plano (`cp` com `exec`, o número do processo vai para [ARQ_PID]) e a TV pergunta a cada
     * segundo, com comandos curtos, quanto já foi ([comandoEstado]). O `cp` escreve em `destino.sofaly-part`; só
     * [comandoFinalizar] (tamanho conferido, `mv` no mesmo volume) dá o nome certo: corte no meio, cancelamento ou pen
     * puxado nunca deixam um jogo pela metade com o nome do jogo.
     */
    fun comandoTamanhos(arquivos: List<String>) = "stat -c %s " + arquivos.joinToString(" ") { aspas(it) } + " 2>/dev/null"

    /** Tamanho de [destino] se já estiver lá, ou -1. */
    fun comandoExistente(destino: String) = "[ -f ${aspas(destino)} ] && stat -c %s ${aspas(destino)} || echo -1"

    /** Cria a pasta, limpa o resto de uma cópia anterior e solta o `cp` em segundo plano; "ok" quando o processo já existe. */
    fun comandoIniciar(origem: String, destino: String): String {
        val tmp = aspas(destino + SUFIXO_TEMP); val pid = aspas(ARQ_PID)
        val interno = aspas("echo \$\$ > $pid; exec cp ${aspas(origem)} $tmp")
        return "mkdir -p ${aspas(destino.substringBeforeLast('/'))} && rm -f $tmp $pid && { " +
            "nohup sh -c $interno >/dev/null 2>&1 & i=0; " +
            "while [ ! -s $pid ] && [ \$i -lt 30 ]; do sleep 0.1; i=\$((i+1)); done; [ -s $pid ] && echo ok; }"
    }

    /** Duas linhas: `run` ou `fim` (o `cp` ainda existe?) e os bytes já escritos no temporário. */
    fun comandoEstado(destino: String): String {
        val pid = aspas(ARQ_PID)
        return "p=\$(cat $pid 2>/dev/null); ${ehOCp(destino)}if [ -n \"\$p\" ] && ehcp \"\$p\"; then echo run; else echo fim; fi; " +
            "stat -c %s ${aspas(destino + SUFIXO_TEMP)} 2>/dev/null || echo 0"
    }

    class Estado(val rodando: Boolean, val copiado: Long)

    fun lerEstado(saida: String?): Estado? {
        val l = saida?.split(Regex("""\r?\n"""))?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return null
        if (l.size < 2 || (l[0] != "run" && l[0] != "fim")) return null
        return Estado(l[0] == "run", l[1].toLongOrNull() ?: return null)
    }

    fun lerTamanhos(saida: String?): List<Long> =
        saida?.split(Regex("""\r?\n"""))?.mapNotNull { it.trim().toLongOrNull() }.orEmpty()

    /** Só vira [destino] se o temporário tem o tamanho da origem; senão apaga o temporário. "ok" = copiado. */
    fun comandoFinalizar(origem: String, destino: String): String {
        val tmp = aspas(destino + SUFIXO_TEMP)
        fun tam(c: String) = "\$(stat -c %s $c)"
        return "{ [ ${tam(tmp)} = ${tam(aspas(origem))} ] && mv -f $tmp ${aspas(destino)} && rm -f ${aspas(ARQ_PID)} && echo ok; } " +
            "|| { rm -f $tmp ${aspas(ARQ_PID)}; }"
    }

    /**
     * Jogo baixado da rede: o app grava em `Android/data/<app>/files` (só ele escreve ali) e o shell, que escreve na
     * pasta do RetroArch, move o arquivo para lá (rename no mesmo volume; sem rename, copia). Só vira [destino] com o
     * tamanho conferido; senão apaga o que sobrou. "ok" = pronto.
     */
    fun comandoMoverDoApp(origem: String, destino: String, tamanho: Long): String {
        val o = aspas(origem); val t = aspas(destino + SUFIXO_TEMP); val d = aspas(destino)
        return "mkdir -p ${aspas(destino.substringBeforeLast('/'))} && rm -f $t && { mv -f $o $t 2>/dev/null || { cp $o $t && rm -f $o; }; } && " +
            "[ \"\$(stat -c %s $t)\" = $tamanho ] && mv -f $t $d && echo ok || { rm -f $t $o; }"
    }

    /** Para o `cp` e apaga o temporário. */
    fun comandoCancelar(destino: String) =
        "p=\$(cat ${aspas(ARQ_PID)} 2>/dev/null); ${ehOCp(destino)}ehcp \"\$p\" && kill \"\$p\" 2>/dev/null; " +
            "rm -f ${aspas(destino + SUFIXO_TEMP)} ${aspas(ARQ_PID)}; echo ok"

    /**
     * Define no shell a função `ehcp N`: verdadeira só se o processo N é o nosso `cp` (a linha de comando dele em
     * /proc/N/cmdline tem o temporário desta cópia como argumento). O número fica num arquivo; se o `cp` já acabou e o
     * sistema deu o mesmo número a outro processo, nem "ainda roda" nem `kill` podem valer para ele. Número vazio ou
     * com letra não passa (o `/proc/` + lixo nem é lido).
     */
    private fun ehOCp(destino: String) =
        "ehcp() { case \"\$1\" in ''|*[!0-9]*) return 1;; esac; tr '\\0' '\\n' < /proc/\"\$1\"/cmdline 2>/dev/null | " +
            "grep -qxF -- ${aspas(destino + SUFIXO_TEMP)}; }; "

    fun percentual(copiado: Long, total: Long): Int =
        if (total <= 0) 0 else (copiado.coerceIn(0, total) * 100 / total).toInt()

    /**
     * Arquivos que um `.cue` cita (linhas `FILE "Jogo (Track 1).bin" BINARY`), como caminhos relativos à pasta do cue:
     * sem repetir, sem o próprio cue, e sem nada que saia da pasta (`..` ou caminho absoluto). Copiar só o `.cue`
     * deixaria o núcleo sem os dados do disco.
     */
    fun arquivosDoCue(texto: String): List<String> =
        Regex("""^\s*FILE\s+(?:"([^"]+)"|(\S+))""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
            .findAll(texto.removePrefix("\uFEFF"))
            .map { (it.groupValues[1].ifEmpty { it.groupValues[2] }).trim().replace('\\', '/') }
            .filter { it.isNotEmpty() && !it.startsWith('/') && it.split('/').none { p -> p == ".." } }
            .filter { extensao(it) != "cue" }
            .distinct().toList()

    /**
     * Extras do Intent que abre [rom] direto no RetroArch (ROM e núcleo), no formato que outros frontends usam
     * (Pegasus, Daijishō). [dirNucleos] = `nativeLibraryDir` do RetroArch: a versão da Play extrai ali os núcleos que
     * vêm da Play (ex.: `libsnes9x.so`, conferido na Sala em 21/11/2026). Sem CONFIGFILE: um caminho errado faria o
     * RetroArch criar outra configuração e "perder" a da pessoa. Abrir o jogo ainda não foi testado na TV.
     */
    fun extrasRetroArch(rom: String, nucleo: String, dirNucleos: String): Map<String, String> = mapOf(
        "ROM" to rom,
        "LIBRETRO" to "$dirNucleos/lib$nucleo.so",
        "QUITFOCUS" to "",
    )

    /**
     * O primeiro núcleo de [console] que o RetroArch tem instalado. [modulos] = `ApplicationInfo.splitNames` do RetroArch
     * (módulos da Play: "core_snes9x", "core_snes9x.config.armeabi_v7a"...). Null = nenhum: a pessoa baixa no RetroArch
     * (só o próprio app pode pedir os módulos dele à Play).
     */
    fun nucleoInstalado(console: Console, modulos: Collection<String>): String? {
        val tem = modulos.filter { it.startsWith("core_") && '.' !in it }.map { it.removePrefix("core_") }.toSet()
        return console.nucleos.firstOrNull { it in tem }
    }
}
