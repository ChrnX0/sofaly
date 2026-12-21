package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.JsonSeguro
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * As defesas do painel no navegador (ver PainelWeb.kt e o plano em painel-no-launcher.md, seção 3).
 * Nada aqui usa o Android: os testes rodam no computador (app/src/test, PainelSegurancaTest).
 */

/**
 * PIN guardado como PBKDF2-HMAC-SHA256: o arquivo de preferências nunca tem o PIN, só um "resumo" lento de calcular.
 * Lento de propósito: cada tentativa custa ~100 mil voltas de SHA-256, o que torna inútil adivinhar o PIN a partir
 * do arquivo. O sal (aleatório, por PIN) impede tabelas prontas. O número de voltas fica gravado junto, para poder
 * mudar no futuro sem invalidar o PIN já salvo.
 */
object PinSeguro {
    const val ITERACOES = 100_000
    /** Faixa que um backup pode trazer para "pin_iteracoes" (BackupCompleto.conferirTipos). */
    val ITERACOES_ACEITAS = 10_000..1_000_000
    const val MIN_DIGITOS = 6
    const val MAX_DIGITOS = 12
    private val aleatorio = SecureRandom()

    fun valido(pin: String): Boolean = pin.length in MIN_DIGITOS..MAX_DIGITOS && pin.all { it in '0'..'9' }

    fun novoSal(): ByteArray = ByteArray(16).also { aleatorio.nextBytes(it) }

    fun resumo(pin: String, sal: ByteArray, iteracoes: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), sal, iteracoes, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** Compara em tempo constante (MessageDigest.isEqual): o tempo da resposta não revela quantos bytes bateram. */
    fun confere(pin: String, sal: ByteArray, iteracoes: Int, esperado: ByteArray): Boolean =
        valido(pin) && MessageDigest.isEqual(resumo(pin, sal, iteracoes), esperado)
}

/** Checagens de cada requisição: Host, Origin e nomes de pacote. */
object ChecagensPainel {
    /** Nome de pacote Android válido. Validado antes de qualquer chamada ao sistema. */
    private val PACOTE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    fun pacoteValido(p: String?): Boolean = p != null && p.length <= 255 && PACOTE.matches(p)

    /**
     * O cabeçalho Host é um nome que conhecemos? Isto barra "DNS rebinding": um site malicioso aberto no celular de
     * alguém da casa faz o próprio domínio apontar para 192.168.1.50 e tenta falar com o painel; o navegador manda
     * o Host com o domínio DELE, que não está na lista. [nomes] = IPs da TV na rede + os nomes de Config.PAINEL_NOMES;
     * nomes da rede local de uma palavra também valem ([nomeDaRedeLocal]).
     * A porta, se vier, tem de ser a nossa.
     */
    fun hostPermitido(host: String?, nomes: Set<String>, porta: Int): Boolean {
        if (host.isNullOrEmpty()) return false
        val h = host.lowercase()
        val doisPontos = h.lastIndexOf(':')
        val (nome, portaTexto) = if (doisPontos >= 0) h.substring(0, doisPontos) to h.substring(doisPontos + 1) else h to null
        if (portaTexto != null && portaTexto != porta.toString()) return false
        return nome in nomes || nomeDaRedeLocal(nome)
    }

    /**
     * Nome que só o DNS da casa resolve: uma palavra só ("tv", "sala", "quarto"), ou ela com o domínio que o roteador
     * acrescenta (.lan, .local, .localdomain, .home.arpa). Assim cada TV pode ter o próprio nome no roteador sem mudar
     * o código. Continua barrando o "DNS rebinding": o site de fora precisa de um domínio público (com ponto e outro
     * final), e esses não passam. "localhost" fica de fora (de outro aparelho, aponta para ele mesmo).
     */
    fun nomeDaRedeLocal(nome: String): Boolean {
        val palavra = SUFIXOS_LOCAIS.firstOrNull { nome.endsWith(it) }?.let { nome.removeSuffix(it) } ?: nome
        return NOME_UMA_PALAVRA.matches(palavra) && palavra != "localhost" && !palavra.all { it.isDigit() }
    }

    /**
     * Nome base do certificado https de casa (PainelTls): uma palavra só, como o roteador cadastra ("tv", "tv-sala").
     * Sem ponto: os finais .lan e .local entram sozinhos. Fora "localhost" e números puros.
     */
    fun nomeCertificadoValido(nome: String): Boolean =
        NOME_UMA_PALAVRA.matches(nome) && nome != "localhost" && !nome.all { it.isDigit() }

    /**
     * O caminho do pedido como pode aparecer no log: em /cena/ e /recado/ o próprio caminho é a senha do link (quem tem o
     * token roda a cena ou mostra um recado na TV), e o logcat se lê pelo adb e entra em relato de erro. Fica só o prefixo.
     */
    fun caminhoParaLog(caminho: String): String = when {
        caminho.startsWith("/cena/") -> "/cena/…"
        caminho.startsWith("/recado/") -> "/recado/…"
        // O servidor MCP/túnel (McpServidor): o link da família e as rotas entre TVs também levam o token no caminho.
        caminho.startsWith("/familia/") -> "/familia/…"
        caminho.startsWith("/junto/") && caminho != "/junto/convite" -> "/junto/…"
        caminho.startsWith("/sofy/") && caminho != "/sofy/licoes" -> "/sofy/…"
        caminho.startsWith("/continuar/") -> "/continuar/…"
        else -> caminho
    }

    private val SUFIXOS_LOCAIS = listOf(".lan", ".local", ".localdomain", ".home.arpa")
    private val NOME_UMA_PALAVRA = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")

    /**
     * Em POST, o Origin tem de ser exatamente o próprio painel (http://<host>). Junto com o cabeçalho X-Painel
     * (que um site de fora não consegue mandar sem a nossa permissão de CORS, que não damos), isto barra CSRF:
     * um site de fora não consegue clicar "desinstalar" pelo navegador de quem já entrou no painel.
     */
    fun origemPermitida(origem: String?, host: String?): Boolean {
        if (origem == null || host == null) return false
        val o = origem.lowercase(); val h = host.lowercase()
        // https só nas portas com cadeado: a do Tailscale (o túnel decifra e repassa em http; ver [viaHttps]) e a de
        // casa, com o certificado que a TV gera (PainelTls).
        return o == "http://$h" || ((h.endsWith(":$PORTA_HTTPS") || h.endsWith(":$PORTA_HTTPS_CASA")) && o == "https://$h")
    }

    /** Cookie da sessão por http (8080). */
    const val COOKIE_HTTP = "painel_sessao"
    /** Cookie da sessão por https: outro nome, com o prefixo __Secure- (o navegador só aceita com Secure e por https). */
    const val COOKIE_HTTPS = "__Secure-painel_sessao"

    /**
     * Nome do cookie da sessão desta conexão. Cookie não separa portas: o do https 8444 iria também em texto puro para
     * o http 8080 (qualquer um na Wi-Fi força esse pedido). Com nomes diferentes, o do https é Secure e nunca sai por
     * http, e um não sobrescreve o outro (04/12/2026, revisão de segurança do painel).
     */
    fun nomeCookie(seguro: Boolean): String = if (seguro) COOKIE_HTTPS else COOKIE_HTTP

    /** A conexão chegou cifrada? A porta https de casa, ou o Host do Tailscale (o túnel decifra e repassa em http). */
    fun conexaoSegura(socketHttps: Boolean, host: String?, nomesHttps: Set<String>): Boolean =
        socketHttps || viaHttps(host, nomesHttps)

    /** Ajusta um Set-Cookie do painel para a conexão: no https vai com o nome __Secure- e o atributo Secure. */
    fun cookieDaConexao(setCookie: String, seguro: Boolean): String =
        if (!seguro || !setCookie.startsWith("$COOKIE_HTTP=")) setCookie else "__Secure-$setCookie; Secure"

    /** Porta em que o túnel (tunel/main.go, opção "rede Tailscale") atende o painel com HTTPS de verdade. */
    const val PORTA_HTTPS = 8443

    /**
     * Porta do https da rede de casa (PainelTls). NÃO é 8443: no Chromecast com Google TV o Chromecast embutido
     * (com.google.android.apps.mediashell) já escuta 8443 em todas as interfaces (medido na TV em 13/11/2026: o painel
     * gerou o certificado e o bind deu EADDRINUSE). 8444 estava livre.
     */
    const val PORTA_HTTPS_CASA = 8444

    /**
     * O pedido chegou pelo HTTPS do Tailscale? Só vale o nome completo da TV na conta (o certificado é para ele) e a
     * porta [PORTA_HTTPS]. O túnel é quem decifra; aqui a conexão chega em http vinda do próprio IP da TV.
     */
    fun viaHttps(host: String?, nomesHttps: Set<String>, porta: Int = PORTA_HTTPS): Boolean {
        if (host.isNullOrEmpty()) return false
        val h = host.lowercase()
        return h.endsWith(":$porta") && h.removeSuffix(":$porta") in nomesHttps
    }

    /**
     * [remoto] está na mesma sub-rede que [local] (prefixo /[prefixo], ex.: 24 para 192.168.1.x)? Endereços IPv4 em
     * bytes. Recusa aparelho de outra VLAN ou de rede roteada (convidados, IoT, o lado de lá da VPN), mesmo privado.
     */
    fun mesmaRede(local: ByteArray, remoto: ByteArray, prefixo: Int): Boolean {
        if (local.size != 4 || remoto.size != 4 || prefixo !in 1..32) return false
        val a = java.nio.ByteBuffer.wrap(local).int
        val b = java.nio.ByteBuffer.wrap(remoto).int
        val mascara = if (prefixo == 32) -1 else ((-1L shl (32 - prefixo)).toInt())
        return (a and mascara) == (b and mascara)
    }

    /**
     * O corpo pode ir para o leitor de JSON do Android sem estourar a pilha? Necessária porque esse leitor é recursivo:
     * um "[[[[..." de 512 KB estoura a pilha (StackOverflowError, que derruba o processo inteiro do launcher).
     *
     * Desde 10/11/2026 é UMA regra só, a do JsonSeguro.corpoAceitavel (lote do #9): se o corpo começa com [ ou {
     * (depois de espaço e comentários, como o org.json lê), tem de ser JSON ESTRITO com no máximo [max] níveis; aspa
     * simples, comentário escondendo "[[[[", nível negativo e string sem fim são recusados. Corpo que não começa com
     * [ ou { (texto, formulário) passa, porque o org.json não desce nenhum nível nele. Antes havia aqui uma varredura
     * própria, parecida mas não igual: duas regras para a mesma coisa acabam divergindo.
     */
    fun jsonRaso(texto: String, max: Int = 16): Boolean = JsonSeguro.corpoAceitavel(texto, max)

    // ------------------------------------------------------------ arquivos (aba Arquivos do painel)

    /** Pastas de topo que o painel não mostra nem deixa mexer: dados de apps (o Android já barra, mas não mostra). */
    val PASTAS_FECHADAS = setOf("android")

    /** As pastas que o Android cria no topo e alguns apps esperam encontrar (em minúsculas). */
    private val PASTAS_PADRAO = setOf("alarms", "audiobooks", "dcim", "documents", "download", "movies", "music",
        "notifications", "pictures", "podcasts", "recordings", "ringtones")

    /**
     * [relativo] é uma pasta padrão do topo (Download, DCIM...)? SEM diferenciar maiúsculas (auditoria 10/11/2026): a
     * memória interna do Android não diferencia, então "download" abre a mesma pasta "Download" e passava pela guarda.
     */
    fun pastaPadraoTopo(relativo: String): Boolean = !relativo.contains('/') && relativo.lowercase() in PASTAS_PADRAO

    /**
     * Um nome NOVO de arquivo ou pasta (criar, enviar, renomear). Além de [nomeExistenteValido], só o que o XML 1.0
     * aceita: U+FFFE, U+FFFF e metade solta de par substituto quebravam a listagem inteira da pasta na unidade de rede
     * (WebDAV, 02/12/2026), então ninguém cria um nome assim por aqui.
     */
    fun nomeArquivoValido(nome: String?): Boolean =
        nomeExistenteValido(nome) && nome!!.codePoints().allMatch { DavLogica.xmlAceita(it) }

    /**
     * Um nome de arquivo ou pasta que JÁ pode estar no disco (um pedaço só do caminho): listar, abrir, apagar. Barra o
     * que permitiria sair da pasta ("..", barra), caracteres de controle (quebram listagem e cabeçalho) e nomes enormes.
     * Não usa a regra do XML (revisor 02/12/2026): um arquivo com U+FFFF no nome, vindo de outro app ou de um pendrive,
     * sumia do painel e do MTP e não havia como apagá-lo nem renomeá-lo sem ser na própria TV.
     */
    fun nomeExistenteValido(nome: String?): Boolean {
        if (nome.isNullOrEmpty() || nome.length > 200 || nome == "." || nome == "..") return false
        if (nome.trim().isEmpty()) return false
        return nome.none { it == '/' || it == '\\' || it.code < 0x20 || it.code == 0x7f }
    }

    /**
     * [nome] tem metade solta de par substituto? Em UTF-8 ela vira "?" e o nome que volta do navegador apontaria OUTRO
     * arquivo ("a?b"): o painel (JSON) não mostra esses; o MTP mostra, porque fala UTF-16 e pede pelo número do objeto.
     */
    fun metadeSolta(nome: String): Boolean = nome.codePoints().anyMatch { it in 0xD800..0xDFFF }

    /**
     * Caminho relativo à memória interna ("" = a raiz; "Download/Filmes"). Cada pedaço tem de ser um nome válido, e o
     * primeiro não pode ser uma pasta fechada. A conferência final (o caminho real, com links resolvidos, ficar dentro
     * da raiz) é feita em PainelArquivos com o sistema de arquivos de verdade.
     */
    fun caminhoRelativoValido(rel: String?): Boolean {
        if (rel == null || rel.length > 1000) return false
        if (rel.isEmpty()) return true
        val partes = rel.split('/')
        // Regra de quem já existe: chegar a um arquivo antigo de nome estranho para abrir ou apagar. Quem cria confere o
        // nome novo com nomeArquivoValido (PainelArquivos.resolver com deveExistir=false, receber, criarPasta, mover).
        if (partes.any { !nomeExistenteValido(it) }) return false
        return partes[0].lowercase() !in PASTAS_FECHADAS
    }

    /** [canonico] (caminho real) está dentro de [raiz] (ou é ela)? Comparação por pedaço: "/a/bc" não está em "/a/b". */
    fun dentroDe(canonico: String, raiz: String): Boolean =
        // separador do sistema: "/" no Android; a barra invertida só existe na bancada de testes rodando no Windows
        canonico == raiz || canonico.startsWith(raiz.trimEnd(java.io.File.separatorChar) + java.io.File.separatorChar)

    /**
     * Texto que o painel manda digitar na TV (`input text '...'` no shell). Só letras sem acento, números, espaço e
     * . , @ _ - : sem aspas, ponto e vírgula, $, crase, barra ou quebra de linha, nada escapa das aspas simples.
     */
    private val TEXTO_TV = Regex("^[A-Za-z0-9 .,@_\\-]{1,100}$")
    fun textoTvValido(t: String?): Boolean = t != null && TEXTO_TV.matches(t)
}

/**
 * Primeira configuração pelo celular (ideia 97, 14/11/2026). Numa TV que ainda não tem PIN, a tela "Configurar pelo
 * celular" mostra um QR com um código de uso único ([CodigoEntrada] com [VALIDADE_MS]); o celular abre o painel num
 * assistente de 5 passos, e o PRIMEIRO passo cria o PIN. Só depois disso o resto (idioma, TV ao vivo, cidade,
 * serviços) é gravado, com a sessão normal do painel.
 *
 * Por que é seguro abrir o painel sem PIN: a porta só abre enquanto a tela do QR está na TV (modo ativo), só aceita
 * a rede da casa (como sempre), e só cria o PIN quem tem o código que está NA TELA. Com PIN já criado, recusa sempre:
 * ninguém troca o PIN de uma TV configurada por aqui. Objeto puro, testado na JVM.
 */
object PrimeiraConfig {
    /** 15 min: o código é gasto no passo do PIN, e a pessoa pode demorar a achar o celular e ler o QR. */
    const val VALIDADE_MS = 15 * 60_000L

    enum class Recusa(val status: Int, val mensagem: String) {
        JA_TEM_PIN(409, "esta TV já tem PIN: entre com ele"),
        FORA_DO_MODO(403, "abra \"Configurar pelo celular\" na TV e leia o QR de novo"),
        PIN_INVALIDO(400, "o PIN precisa ter de 6 a 12 números"),
        CODIGO(403, "este QR venceu ou já foi usado: na TV, abra \"Configurar pelo celular\" de novo"),
    }

    /** Null = pode criar o PIN (falta só gastar o código). A ordem importa: TV com PIN recusa antes de olhar o resto. */
    fun conferir(temPin: Boolean, modoAtivo: Boolean, pin: String?): Recusa? = when {
        temPin -> Recusa.JA_TEM_PIN
        !modoAtivo -> Recusa.FORA_DO_MODO
        pin == null || !PinSeguro.valido(pin) -> Recusa.PIN_INVALIDO
        else -> null
    }
}

/**
 * Ideia 101: o que o QR da TV leva a mais para o app de celular (One TV), no fim do "#qr=..." / "#primeira=...":
 *  - `fp`: SHA-256 do certificado https da TV (porta 8444), em hex minúsculo. O app passa a aceitar SÓ esse
 *    certificado nesse endereço (fixação). Só quem está na frente da TV vê o QR, por isso ele é a prova de confiança.
 *  - `ts`: o nome no Tailscale, para o app abrir o painel fora de casa.
 * O navegador comum ignora os dois (o fragmento "#..." nunca vai ao servidor; app.js só tolera os campos).
 */
object QrDoApp {
    private val NOME_TS = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*\\.ts\\.net$")

    fun impressao(der: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private val ID = Regex("^[0-9a-f]{8}$")

    /**
     * "&fp=...&ts=...&id=..." (cada um só se existir e for válido), ou "". O id (PainelVizinhos.idDaTv, o mesmo do mDNS)
     * deixa o celular achar a TV de novo quando o IP dela muda (Brainstorm 26/11, item 8).
     */
    fun sufixo(certificadoDer: ByteArray?, nomeTailscale: String?, idTv: String? = null): String {
        val fp = certificadoDer?.let { "&fp=" + impressao(it) }.orEmpty()
        val ts = nomeTailscale?.lowercase()?.takeIf { NOME_TS.matches(it) }?.let { "&ts=$it" }.orEmpty()
        val id = idTv?.takeIf { ID.matches(it) }?.let { "&id=$it" }.orEmpty()
        return fp + ts + id
    }
}
