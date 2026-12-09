package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.ErroMotivo

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.DeviceName
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.Fundo
import android.content.Context
import android.os.Process
import android.util.Log
import br.paulo.tvlauncher.ConectarClaudeActivity
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.LoginGoogle
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.network.HomeLan
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupConfig
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.backup.MudarDeTvRegras
import br.paulo.tvlauncher.family.FotoPerfil
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.mcp.ChaveAcesso
import br.paulo.tvlauncher.mcp.DesafiosChave
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.SofyMotion
import br.paulo.tvlauncher.observer.SofyTv
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Congelar
import br.paulo.tvlauncher.privilege.PrimeiraPoderes
import br.paulo.tvlauncher.privilege.SaudeAcesso
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.VideosProtetor
import br.paulo.tvlauncher.settings.AltoContraste
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.txt
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel no navegador SERVIDO PELO PRÓPRIO LAUNCHER (04/11/2026), sem PC: em qualquer celular ou computador da casa,
 * abrir http://<IP da TV>:8080/ (ou http://tv:8080/ com o nome cadastrado no roteador), digitar o PIN
 * definido nas Configurações do launcher e administrar a TV. Plano completo: painel-no-launcher.md.
 * Com cadeado (13/11/2026): o mesmo painel em https://tv:8444/, com o certificado que a TV gera (PainelTls.kt).
 *
 * Fase 1: entrar com PIN, lista de apps com ícone, ocultar/reexibir, desinstalar e backup (baixar/restaurar).
 * Fase 2: permissões de cada app, instalar APK e a aba Arquivos (memória interna: listar, enviar, baixar, apagar).
 *
 * Custo: com o painel DESLIGADO (o padrão), nenhum socket nem thread; [ajustar] só lê uma preferência. Ligado e
 * parado, uma thread presa no accept() e nada mais (sem timer, sem alarme). Atendendo, até 3 threads de prioridade
 * baixa, que morrem depois de 30 s sem trabalho.
 *
 * Segurança (seção 3 do plano), na ordem em que cada requisição passa:
 *  1. A conexão tem de chegar pela rede local (Wi-Fi/cabo), não pela VPN, de um endereço privado.
 *  2. O Host tem de ser um nome nosso (barra DNS rebinding). Em POST, Origin = o próprio painel e o cabeçalho
 *     X-Painel (barra CSRF).
 *  3. Fora a página e o login, tudo exige sessão (cookie HttpOnly, SameSite=Strict).
 *  4. Desinstalar e restaurar backup exigem o PIN redigitado nos últimos 5 min.
 *  5. PIN errado: bloqueio crescente e, com 20 erros, o painel se desliga (só volta pelas Configurações da TV).
 *  Não existe rota de shell genérico: cada ação é uma função fixa, e o pacote é validado antes de tudo.
 */
object PainelWeb {
    internal const val TAG = "TvLauncher.Painel"
    const val COOKIE = ChecagensPainel.COOKIE_HTTP
    internal const val LIMITE_CORPO = 4 * 1024   // login e ações: corpo pequeno
    private const val TEMPO_LEITURA_MS = 15_000
    private const val PRAZO_TLS_MS = 10_000L

    @Volatile private var servidor: ServerSocket? = null
    /** A porta https da rede de casa (PainelTls, 13/11/2026): o mesmo painel, com o certificado que a TV gera. */
    @Volatile internal var servidorTls: ServerSocket? = null
    internal lateinit var app: Context

    val sessoes = Sessoes({ System.currentTimeMillis() })

    /** Entrada pelo QR da TV (EntrarPeloQrActivity): um código de uso único, 2 min. */
    val codigoEntrada = CodigoEntrada({ System.currentTimeMillis() })

    /**
     * Gera um código novo e devolve o endereço que vai no QR, ou null se o painel não está no ar. O código vai depois
     * do # (fragmento): o navegador não o manda em pedido nenhum nem o põe no Referer; o app.js lê e manda por POST.
     */
    fun linkEntradaQr(destino: DestinoPainel? = null): String? {
        if (!ligado()) return null
        val base = endereco() ?: return null
        return base + DestinoPainel.fragmento(codigoEntrada.novo(), destino) + sufixoApp()   // ideia 43: abre já na página certa
    }

    /** Ideia 101 ([QrDoApp]): certificado https e nome do Tailscale para o app de celular. */
    private fun sufixoApp(): String {
        val der = try { PainelTls.emissao()?.servidor?.encoded } catch (_: Exception) { null }
        val ts = if (::app.isInitialized) TunelTailscale.nome(app) else null
        val id = if (::app.isInitialized) runCatching { PainelVizinhos.idDaTv(app) }.getOrNull() else null
        return QrDoApp.sufixo(der, ts, id)
    }

    /**
     * Primeira configuração pelo celular (ideia 97, [PrimeiraConfig]): código de uso único de 15 min e o "modo" que
     * deixa a porta abrir sem PIN. O modo só vale enquanto a tela do QR está na TV (EntrarPeloQrActivity sem PIN).
     */
    val codigoPrimeira = CodigoEntrada({ System.currentTimeMillis() }, PrimeiraConfig.VALIDADE_MS)
    @Volatile internal var modoPrimeira = false

    /**
     * Liga o modo da primeira configuração, abre a porta (sem PIN) e devolve o endereço do QR: `#primeira=<código>`.
     * Null se a TV já tem PIN (aí vale o "Entrar pelo celular" de sempre) ou se não está em rede nenhuma.
     */
    fun linkPrimeiraConfig(ctx: Context): String? {
        app = ctx.applicationContext
        if (PainelArmazem.temPin(app)) return null
        val base = endereco() ?: return null
        modoPrimeira = true
        ajustar(app)   // a porta abre numa thread à parte: até a pessoa apontar o celular, já está de pé
        return base + "#primeira=" + codigoPrimeira.novo() + sufixoApp()
    }

    /** A tela do QR saiu: o código deixa de valer e, se o PIN não foi criado, a porta fecha de novo. */
    fun sairPrimeiraConfig(ctx: Context) {
        app = ctx.applicationContext
        modoPrimeira = false
        codigoPrimeira.cancelar()
        ajustar(app)
    }

    @Volatile internal var tentativas: ControleTentativas? = null
    /** Erros de PIN por IP (só dentro de synchronized(travaPin)); o global acima ficou para o ataque espalhado. */
    internal val tentativasIp = TentativasPorIp({ System.currentTimeMillis() })

    /** Entrar com a digital (ideia 99, [ChaveAcesso]): desafios de uso único, para cadastrar e para entrar. */
    internal val desafiosChave = DesafiosChave({ System.currentTimeMillis() })
    internal val travaPin = Any()   // um PBKDF2 por vez: muitas tentativas juntas não derrubam a CPU da TV

    /**
     * Até 6 threads atendendo e até 24 conexões esperando; além disso a conexão é recusada. 6 (10/11/2026; antes 4):
     * os eventos ao vivo ([MAX_EVENTOS] janelas) e o vídeo da tela seguram uma thread cada enquanto estão abertos, e
     * um envio e um download grandes juntos ainda têm de deixar a página responder. Thread parada custa ~1 MB.
     * 8 (24/11/2026): o microfone e a câmera do celular (PanelStream) seguram mais uma thread cada.
     */
    private val pool by lazy {
        ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS, ArrayBlockingQueue(24)) { r ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "Painel-atende")
        }.apply { allowCoreThreadTimeOut(true) }
    }

    /**
     * Prazo TOTAL do aperto de mão TLS (15/11/2026). O soTimeout só limita cada leitura: um aparelho mandando 1 byte a
     * cada 14 s prendia uma thread para sempre, e 6 dessas derrubavam o painel inteiro (8080 junto). Uma thread só,
     * criada no primeiro https e encerrada quando fica 30 s sem nada para vigiar.
     */
    private val vigiaTls by lazy {
        java.util.concurrent.ScheduledThreadPoolExecutor(1) { r -> Thread(r, "Painel-vigiaTls").apply { isDaemon = true } }.apply {
            removeOnCancelPolicy = true
            setKeepAliveTime(30, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
    }

    /** Faz o aperto de mão TLS em até [PRAZO_TLS_MS]; estourou, fecha a conexão (o startHandshake lança IOException). */
    private fun apertoDeMao(c: javax.net.ssl.SSLSocket) {
        val prazo = vigiaTls.schedule({ fechar(c) }, PRAZO_TLS_MS, TimeUnit.MILLISECONDS)
        try { c.startHandshake() } finally { prazo.cancel(false) }
    }

    @Volatile private var iniciando = false
    @Volatile internal var geracao = 0   // cada iniciar() ganha um número; uma thread de bind antiga não mexe no estado da nova

    fun ligado(): Boolean = servidor?.isClosed == false

    /** Liga ou desliga conforme as preferências (ver PainelArmazem.podeLigar). Barato e idempotente: chamar à vontade. */
    @Synchronized fun ajustar(ctx: Context) {
        app = ctx.applicationContext
        // Sem PIN, só abre no modo da primeira configuração (tela do QR na TV): o assistente cria o PIN pelo celular.
        val deve = PainelArmazem.podeLigar(app) || (modoPrimeira && !PainelArmazem.temPin(app)) ||
            MudarDeTv.recebendo()   // elevação 19.7: só enquanto a tela "Trazer de outra TV" está aberta
        if (deve && !ligado() && !iniciando) iniciar() else if (!deve && (ligado() || iniciando)) parar()
    }

    /** Só chamar dentro de synchronized(travaPin): assim todas as threads usam o MESMO contador. */
    internal fun controle(): ControleTentativas = tentativas ?: ControleTentativas(
        { System.currentTimeMillis() }, PainelArmazem.falhas(app),
    ) { PainelArmazem.definirFalhas(app, it) }.also { tentativas = it }

    /** Chamado pelas Configurações quando o PIN muda ou o painel é religado: derruba as sessões e zera os erros. */
    @Synchronized fun recomecar(ctx: Context) {
        app = ctx.applicationContext
        sessoes.encerrarTodas()
        senhasDav.limpar()
        tentativas?.zerar()
        tentativasIp.zerar()
        ajustar(ctx)
    }

    /**
     * PIN trocado pelo próprio painel: o mesmo que [recomecar] faz para a troca na TV (senhas do WebDAV guardadas e o
     * contador de erros recomeçam), mas mantém a sessão de quem trocou, para não cair da página no meio do uso.
     */
    internal fun pinTrocadoPeloPainel(token: String?) {
        sessoes.encerrarOutras(token)
        senhasDav.limpar()
        synchronized(travaPin) { tentativas?.zerar(); tentativasIp.zerar() }
        revogarTodosAparelhos(manter = token)
    }

    /**
     * PIN trocado na TV (Config ou adb): recomeça como [recomecar] e tira o acesso dos celulares pareados (chave e
     * relay). Revisor 26/11: quem troca o PIN espera fechar a porta, e a chave de aparelho não vence nunca.
     */
    @Synchronized fun pinTrocado(ctx: Context) {
        recomecar(ctx)
        revogarTodosAparelhos()
    }

    /** Abre a porta numa thread própria (abrir socket na thread da tela é proibido no Android) e fica no accept(). */
    private fun iniciar() {
        iniciando = true
        val minha = ++geracao
        Thread({
            val s = ServerSocket()
            try {
                s.reuseAddress = true   // religar logo depois de desligar não dá "endereço em uso"
                // 0.0.0.0 (só IPv4): a checagem da conexão (redeLocal) decide quem pode falar.
                s.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), Config.PAINEL_PORTA), 16)
            } catch (e: IOException) {
                Log.w(TAG, "não consegui abrir a porta ${Config.PAINEL_PORTA}: $e")
                try { s.close() } catch (_: IOException) {}
                synchronized(this) { if (geracao == minha) iniciando = false }
                return@Thread
            }
            synchronized(this) {
                // Desligaram (ou religaram) enquanto abria? Então esta porta não vale mais: fecha já.
                if (geracao != minha || !iniciando) { try { s.close() } catch (_: IOException) {}; return@Thread }
                servidor = s
                iniciando = false
            }
            Log.i(TAG, "painel ligado na porta ${Config.PAINEL_PORTA}")
            PainelVizinhos.ligar(app)   // anuncia esta TV e procura as outras na rede (mDNS)
            AnuncioUpnp.ligar(app)      // e o atalho "<TV> · painel" na tela "Rede" do Windows (SSDP)
            iniciarTls(minha)
            aceitar(s, https = false)
            // Saiu do laço: se não foi um parar() (a porta ainda é a atual), limpa para o próximo ajustar() religar.
            synchronized(this) { if (servidor === s) servidor = null }
            try { s.close() } catch (_: IOException) {}
        }, "Painel-aceita").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }

    @Synchronized private fun parar() {
        iniciando = false
        geracao++
        try { servidor?.close() } catch (_: IOException) {}
        servidor = null
        try { servidorTls?.close() } catch (_: IOException) {}
        servidorTls = null
        sessoes.encerrarTodas()
        PainelVizinhos.desligar()
        AnuncioDav.desligar()
        AnuncioUpnp.desligar()
        Log.i(TAG, "painel desligado")
    }

    // ---------------------------------------------------------------- https na rede de casa (13/11/2026)

    /**
     * Abre a porta https ([PainelTls.PORTA]) junto com a http. O certificado é carregado (ou feito, na primeira vez)
     * numa thread própria: gerar chave leva alguns milissegundos e ler o Keystore também não é coisa da thread da tela.
     * Sem certificado (Keystore com defeito), o painel segue só em http.
     */
    private fun iniciarTls(minha: Int) {
        Fundo.rodar("Painel-https") {
            // O IP entra no certificado: espera a rede aparecer (até ~5 min) se o painel ligou antes do Wi-Fi.
            var rede = redes().entries.minByOrNull { it.key }
            var tentativas = 0
            while (rede == null && tentativas++ < 10) {
                try { Thread.sleep(30_000) } catch (_: InterruptedException) { return@rodar }
                if (geracao != minha) return@rodar
                HomeLan.forget()
                rede = redes().entries.minByOrNull { it.key }
            }
            val e = PainelTls.garantir(app, rede?.key, rede?.value ?: 24) ?: return@rodar
            cuidarCertificadoPublico(minha)
            abrirTls(minha, e)
        }
    }

    /**
     * Item 26 (opção A): pede e renova o certificado público `*.<id>.lan.sofaly.tv` enquanto o painel está ligado,
     * agora e a cada [PublicCertificate.CICLO_MS]. Laço sem fim, por isso Thread própria (regra do Fundo). O certificado
     * novo vale no próximo aperto de mão: a porta não precisa reabrir.
     */
    private fun cuidarCertificadoPublico(minha: Int) {
        Thread({
            while (geracao == minha) {
                runCatching { PublicCertificate.cuidar(app) }.onFailure { Log.w(TAG, "certificado público: $it") }
                try { Thread.sleep(PublicCertificate.CICLO_MS) } catch (_: InterruptedException) { return@Thread }
            }
        }, "Painel-cert-publico").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }

    /** Abre a porta https com este certificado e fica no accept() até parar() ou uma renovação fechar a porta. */
    internal fun abrirTls(minha: Int, e: CertificadoX509.Emissao) {
        var s: javax.net.ssl.SSLServerSocket? = null
        for (vez in 1..3) {   // logo depois de renovar, a porta velha pode demorar um instante para soltar
            val novo = PainelTls.contexto(app, e).serverSocketFactory.createServerSocket() as javax.net.ssl.SSLServerSocket
            try {
                novo.reuseAddress = true
                novo.enabledProtocols = PainelTls.protocolos(novo.supportedProtocols)
                novo.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), PainelTls.PORTA), 16)
                s = novo
                break
            } catch (ex: IOException) {
                try { novo.close() } catch (_: IOException) {}
                if (vez == 3) { Log.w(TAG, "não consegui abrir a porta https ${PainelTls.PORTA}: $ex"); return }
                try { Thread.sleep(500) } catch (_: InterruptedException) { return }
            }
        }
        val porta = s ?: return
        synchronized(this) {
            if (geracao != minha || servidor == null) { try { porta.close() } catch (_: IOException) {}; return }
            servidorTls = porta
        }
        Log.i(TAG, "painel https ligado na porta ${PainelTls.PORTA}")
        if (PainelDav.ligado(app)) AnuncioDav.ligar(app)
        aceitar(porta, https = true)
        synchronized(this) { if (servidorTls === porta) servidorTls = null }
        try { porta.close() } catch (_: IOException) {}
    }

    internal fun ligadoTls(): Boolean = servidorTls?.isClosed == false

    /**
     * A chave "Unidade de rede" mudou (TV ou painel): liga ou desliga o anúncio na rede. O servidor em si não precisa
     * de nada: cada pedido confere a chave (PainelDav.ligado).
     */
    fun unidadeRedeMudou(ctx: Context) {
        app = ctx.applicationContext
        if (ligadoTls() && PainelDav.ligado(app)) AnuncioDav.ligar(app) else AnuncioDav.desligar()
    }

    /** O endereço da unidade de rede para mostrar na TV e no painel (o nome do certificado), ou null com https fechado. */
    fun enderecoUnidade(ctx: Context): String? =
        if (!ligadoTls()) null else "https://${PainelTls.nome(ctx)}:${PainelTls.PORTA}${DavLogica.PREFIXO}/"

    /** Nomes aceitos no Host da porta https: os do certificado e os IPs da TV (sempre com :8444). */
    private fun nomesTls(): Set<String> = ipsDaRede().let { ips ->
        PainelTls.nomesNoCertificado() + ips + PublicCertRules.nomes(PublicCertificate.id(app), ips)   // item 26: <ip>.<id>.lan.sofaly.tv
    }

    /** O Host vale para a porta por onde o pedido chegou? */
    internal fun hostOk(host: String?, https: Boolean): Boolean =
        if (https) ChecagensPainel.viaHttps(host, nomesTls(), PainelTls.PORTA)
        else ChecagensPainel.hostPermitido(host, nomesPermitidos(), Config.PAINEL_PORTA) || ChecagensPainel.viaHttps(host, nomesHttps())

    private fun aceitar(s: ServerSocket, https: Boolean) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (e: IOException) {
                if (s.isClosed) break   // parar() fechou a porta: fim
                // Erro passageiro (ex.: faltou descritor de arquivo): não deixa o painel morrer em silêncio.
                Log.w(TAG, "accept falhou: $e")
                try { Thread.sleep(200) } catch (_: InterruptedException) { break }
                continue
            }
            if (!redeLocal(c)) { fechar(c); continue }
            try {
                pool.execute { atender(c, https) }
            } catch (e: RejectedExecutionException) {
                fechar(c)   // fila cheia: alguém está martelando o painel
            }
        }
    }

    private fun fechar(c: Socket) = try { c.close() } catch (_: IOException) {}

    // ---------------------------------------------------------------- de onde vem a conexão

    /** IPv4 da TV na rede de casa -> tamanho do prefixo da sub-rede (ex.: "192.168.1.50" -> 24); lido em [HomeLan]. */
    internal fun redes(): Map<String, Int> = HomeLan.networks()

    fun ipsDaRede(): Set<String> = HomeLan.ips()

    /** O endereço para digitar no navegador (o primeiro IP da rede), ou null sem rede. */
    fun endereco(): String? = HomeLan.panelUrl()

    /** A conexão veio da rede de casa, na mesma sub-rede (ver [HomeLan.fromHome]). */
    private fun redeLocal(c: Socket): Boolean = HomeLan.fromHome(c)

    private fun nomesPermitidos(): Set<String> = ipsDaRede() + Config.PAINEL_NOMES + nomesTailscale()

    /** Com a "rede Tailscale" ligada, o nome completo (…ts.net) também atende em https na porta 8443 (o túnel decifra). */
    internal fun nomesHttps(): Set<String> {
        if (!TunelTailscale.redeLigada(app)) return emptySet()
        return setOfNotNull(TunelTailscale.nome(app)?.lowercase())
    }

    /** Opção "rede Tailscale" ligada: o nome da TV na conta (curto e completo), que o túnel repassa para cá. */
    private fun nomesTailscale(): Set<String> {
        if (!TunelTailscale.redeLigada(app)) return emptySet()
        val completo = TunelTailscale.nome(app) ?: return emptySet()
        return setOf(completo, completo.substringBefore('.'))
    }

    /**
     * Saída de resposta longa (vídeo ao vivo, eventos) com prazo de escrita (auditoria 10/11/2026). No Java o tempo do
     * socket só vale para LER: se o aparelho do outro lado some sem fechar a conexão (notebook dormiu, Wi-Fi caiu), o
     * write fica preso até o TCP desistir (~15 min), segurando a thread e a vaga do vídeo ("já tem alguém vendo").
     * Um vigia confere a cada 2 s; um write parado há mais de [PRAZO_MS] fecha o socket, o write lança IOException e
     * a rota libera a vaga no finally dela.
     */
    private class EscritaVigiada(private val dentro: java.io.OutputStream, private val c: Socket) : java.io.OutputStream() {
        @Volatile private var escrevendoDesde = 0L   // 0 = nenhum write em andamento
        @Volatile private var fim = false
        private val vigia = Thread({
            while (!fim) {
                try { Thread.sleep(2_000) } catch (e: InterruptedException) { break }
                val desde = escrevendoDesde
                if (desde != 0L && ClockAge.of(desde) > PRAZO_MS) { fechar(c); break }
            }
        }, "painel-vigia-escrita").apply { isDaemon = true; start() }

        private inline fun vigiado(bloco: () -> Unit) {
            escrevendoDesde = System.currentTimeMillis()
            try { bloco() } finally { escrevendoDesde = 0L }
        }
        override fun write(b: Int) = vigiado { dentro.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = vigiado { dentro.write(b, off, len) }
        override fun flush() = vigiado { dentro.flush() }
        override fun close() { fim = true; vigia.interrupt() }   // não fecha o socket: quem fecha é o atender()

        companion object { const val PRAZO_MS = 10_000L }
    }

    // ---------------------------------------------------------------- atender uma requisição

    /** O token da sessão deste pedido: o cookie do http ou o do https, conforme a conexão (um não vale no outro). */
    internal fun tokenDe(req: Requisicao, https: Boolean): String? = PainelHttp.cookie(req.cabecalho("cookie"),
        ChecagensPainel.nomeCookie(ChecagensPainel.conexaoSegura(https, req.cabecalho("host"), nomesHttps())))

    /** [arquivo] != null: o corpo é esse arquivo, mandado aos pedaços (download da aba Arquivos). */
    internal class Resposta(val codigo: Int, val tipo: String?, val corpo: ByteArray, val extras: Map<String, String> = emptyMap(),
                           val arquivo: File? = null, val fluxo: ((java.io.OutputStream) -> Unit)? = null,
                           val range: String? = null,   // cabeçalho Range do pedido, para arquivo (vídeo pula para o meio)
                           /** Fluxo que também LÊ (WebSocket do celular, PanelStream): fica parado este tempo sem dado = fim. 0 = sem prazo. */
                           val leituraMs: Int = 0) {
        /** Na conexão cifrada, o Set-Cookie da sessão sai com o nome __Secure- e Secure. */
        fun paraConexao(seguro: Boolean): Resposta {
            val c = extras["Set-Cookie"] ?: return this
            if (!seguro) return this
            return Resposta(codigo, tipo, corpo, extras + ("Set-Cookie" to ChecagensPainel.cookieDaConexao(c, true)), arquivo, fluxo, range, leituraMs)
        }
    }

    /** Rotas que recebem o corpo como fluxo, direto para o disco (arquivo de vários GB não cabe na memória). */
    private val ROTAS_FLUXO = setOf("/api/arquivos/enviar", "/api/apps/instalar", "/api/fotos/enviar", "/api/videos/enviar", "/api/perfil/foto")

    internal fun json(codigo: Int, o: JSONObject, extras: Map<String, String> = emptyMap()) =
        Resposta(codigo, "application/json; charset=utf-8", o.toString().toByteArray(), extras)

    internal fun erro(codigo: Int, mensagem: String, extra: JSONObject.() -> Unit = {}) =
        json(codigo, JSONObject().put("erro", mensagem).apply(extra))

    /** [https]: chegou pela porta https (a conversa TLS acontece aqui, no primeiro read, não na thread do accept). */
    private fun atender(c: Socket, https: Boolean) {
        var ip = c.inetAddress.hostAddress ?: "?"
        try {
            c.soTimeout = TEMPO_LEITURA_MS
            if (c is javax.net.ssl.SSLSocket) apertoDeMao(c)
            val entrada = c.getInputStream().buffered(8192)
            val saida = c.getOutputStream().buffered(16 * 1024)
            val resposta = try {
                // Quem veio pelo túnel Tailscale: o túnel escreve a origem (PROXY v1) e só vale se a conexão é da própria
                // TV. O PIN passa a ser contado por aparelho Tailscale (OrigemTunel). Só na porta http.
                if (!https) OrigemTunel.ler(entrada, ip in ipsDaRede())?.let { ip = it }
                val req = PainelHttp.lerCabecalhos(entrada, chunkedEm = { https && DavLogica.ehDav(it) && PainelDav.ligado(app) })
                // A TV como unidade de rede (WebDAV, PainelDav.kt): só na porta https e com a chave ligada. Responde
                // ela mesma (métodos e corpos próprios do WebDAV) e a conexão fecha no finally.
                if (https && PainelDav.meu(req) && PainelDav.ligado(app)) {
                    PainelDav.atender(PainelDav.ambiente(app), req, entrada, saida, ip, hostOk(req.cabecalho("host"), true)) { conferirSenhaDav(it, ip) }
                    return
                }
                // O corpo: nas rotas de fluxo fica na conexão (a rota lê depois de conferir sessão e PIN); nas outras
                // é lido já, com limite (só a restauração de backup aceita um corpo maior). Antes de ler um byte do
                // corpo, as checagens baratas (nome, origem e, nos corpos grandes, sessão): quem não passa nem ocupa
                // a thread mandando megabytes (auditoria 10/11/2026).
                val barrado = if (req.caminho !in ROTAS_FLUXO) antesDoCorpo(req, https) else null
                if (barrado == null && req.caminho !in ROTAS_FLUXO) req.lerCorpo(limiteCorpo(req.caminho))
                // Recusado: drena o corpo (sem guardar) para o navegador conseguir ler a resposta; ver descartarCorpo.
                else if (barrado != null) req.descartarCorpo(limiteCorpo(req.caminho))
                when {
                    barrado != null -> barrado
                    // JSON aninhado demais estoura a pilha do leitor do Android e derruba o launcher: recusa antes.
                    // A cena por link não lê o corpo (Atalhos do iPhone e Home Assistant às vezes mandam formulário).
                    req.caminho !in ROTAS_FLUXO && !req.caminho.startsWith("/cena/") && req.corpo.isNotEmpty() &&
                        !ChecagensPainel.jsonRaso(req.corpoTexto()) -> erro(400, "JSON inválido")
                    else -> try {
                        // Sofy (lição do #931): rota que já pediu o PIN não pode dar certo depois sem ele. Só observa.
                        val elevada = sessoes.elevada(tokenDe(req, https))
                        rotear(req, ip, https).paraConexao(ChecagensPainel.conexaoSegura(https, req.cabecalho("host"), nomesHttps())).also { r ->
                            runCatching { br.paulo.tvlauncher.observer.SofyLessonsTv.panelSaw(app, req.metodo, req.caminho, r.codigo, r.corpo, elevada) {
                                if (req.caminho in ROTAS_FLUXO) null else req.corpoTexto() } }
                        }
                    } catch (e: StackOverflowError) {
                        // Defesa em profundidade: um leitor recursivo (JSON) que escapou do jsonRaso. É Error, não
                        // Exception: sem este catch subiria até o tratador do Android e fecharia o launcher inteiro.
                        Log.w(TAG, "pilha estourou em ${req.metodo} ${ChecagensPainel.caminhoParaLog(req.caminho)}")
                        erro(400, "pedido inválido")
                    } catch (e: PainelArquivos.Erro) {
                        erro(e.codigo, e.message ?: "erro")
                    } catch (e: IOException) {
                        throw e   // a conexão caiu no meio (ex.: envio cancelado): nada a responder
                    } catch (e: Exception) {
                        // Erro nosso no meio de uma rota: responde 500 em vez de fechar a conexão calado.
                        Log.w(TAG, "erro em ${req.metodo} ${ChecagensPainel.caminhoParaLog(req.caminho)}: $e")
                        br.paulo.tvlauncher.observer.ErrosTratados.anotar("painel ${req.metodo} ${ChecagensPainel.caminhoParaLog(req.caminho)}", e)
                        erro(500, "erro na TV: ${ErroMotivo.fraseEmPt(e)}")
                    }
                }
            } catch (e: ErroHttp) {
                erro(e.codigo, e.message ?: "pedido inválido")
            }
            val arq = resposta.arquivo
            val fluxoResp = resposta.fluxo
            if (fluxoResp != null) {
                c.soTimeout = resposta.leituraMs   // vídeo ao vivo: a rota escreve o cabeçalho e o corpo até acabar (PainelExtras.video)
                EscritaVigiada(saida, c).use { fluxoResp(it) }
            } else if (arq == null) {
                PainelHttp.escrever(saida, resposta.codigo, resposta.tipo, resposta.corpo, resposta.extras)
            } else {
                // Arquivo: abre ANTES de mandar o cabeçalho (se sumiu, ainda dá para responder 404) e manda em pedaços.
                // O tamanho é o do arquivo aberto; se ele crescer no meio, mandamos só os bytes anunciados.
                val fluxo = try { java.io.FileInputStream(arq) } catch (e: IOException) { null }
                if (fluxo == null) {
                    val r = erro(404, "não existe (talvez apagado na TV)")
                    PainelHttp.escrever(saida, r.codigo, r.tipo, r.corpo)
                } else fluxo.use {
                    val total = arq.length()
                    val f = PainelHttp.faixa(resposta.range, total)
                    if (f != null && f.first < 0) {
                        val r = erro(416, "intervalo fora do arquivo")
                        PainelHttp.escrever(saida, r.codigo, r.tipo, r.corpo, mapOf("Content-Range" to "bytes */$total"))
                        return@use
                    }
                    val tamanho = if (f == null) total else f.second - f.first + 1
                    val extras = HashMap(resposta.extras).apply { put("Accept-Ranges", "bytes") }
                    if (f != null) {
                        extras["Content-Range"] = "bytes ${f.first}-${f.second}/$total"
                        var pular = f.first
                        while (pular > 0) { val n = it.skip(pular); if (n <= 0) break; pular -= n }
                    }
                    PainelHttp.escreverCabecalho(saida, if (f == null) 200 else 206, resposta.tipo, tamanho, extras)
                    val buf = ByteArray(64 * 1024)
                    var faltam = tamanho
                    while (faltam > 0) {
                        val n = it.read(buf, 0, minOf(buf.size.toLong(), faltam).toInt())
                        if (n < 0) break
                        saida.write(buf, 0, n)
                        faltam -= n
                    }
                    saida.flush()
                }
            }
        } catch (e: IOException) {
            // conexão caiu ou demorou demais: nada a responder
        } catch (e: Exception) {
            Log.w(TAG, "erro atendendo $ip: $e")
        } finally {
            fechar(c)
        }
    }

    private fun limiteCorpo(caminho: String): Int = when (caminho) {
        "/api/backup/restaurar" -> BackupConfig.LIMITE_BYTES
        PainelExtras.ROTA_FOTO -> PainelExtras.LIMITE_FOTO
        PainelIdeias.ROTA_OPML -> PainelIdeias.LIMITE_OPML
        "/api/backup/completo/restaurar" -> BackupCompleto.LIMITE_BYTES * 2 + 1024   // o cofre em Base64 + a senha
        "/api/mudar/receber" -> BackupCompleto.LIMITE_BYTES * 4   // elevação 19.7: o cofre + a lista de apps, cifrados e em Base64
        else -> LIMITE_CORPO
    }

    // ---------------------------------------------------------------- página

    private val TIPOS = mapOf(
        "/" to ("index.html" to "text/html; charset=utf-8"),
        "/app.js" to ("app.js" to "text/javascript; charset=utf-8"),
        "/i18n.js" to ("i18n.js" to "text/javascript; charset=utf-8"),   // ideia 76: escolhe a língua do navegador
        "/i18n-en.js" to ("i18n-en.js" to "text/javascript; charset=utf-8"),   // as línguas do app (14 em 17/11/2026, 26 em 24/11/2026)
        "/i18n-es.js" to ("i18n-es.js" to "text/javascript; charset=utf-8"),
        "/i18n-fr.js" to ("i18n-fr.js" to "text/javascript; charset=utf-8"),
        "/i18n-de.js" to ("i18n-de.js" to "text/javascript; charset=utf-8"),
        "/i18n-it.js" to ("i18n-it.js" to "text/javascript; charset=utf-8"),
        "/i18n-pl.js" to ("i18n-pl.js" to "text/javascript; charset=utf-8"),
        "/i18n-ru.js" to ("i18n-ru.js" to "text/javascript; charset=utf-8"),
        "/i18n-tr.js" to ("i18n-tr.js" to "text/javascript; charset=utf-8"),
        "/i18n-ar.js" to ("i18n-ar.js" to "text/javascript; charset=utf-8"),
        "/i18n-hi.js" to ("i18n-hi.js" to "text/javascript; charset=utf-8"),
        "/i18n-id.js" to ("i18n-id.js" to "text/javascript; charset=utf-8"),
        "/i18n-ja.js" to ("i18n-ja.js" to "text/javascript; charset=utf-8"),
        "/i18n-ko.js" to ("i18n-ko.js" to "text/javascript; charset=utf-8"),
        "/i18n-zh.js" to ("i18n-zh.js" to "text/javascript; charset=utf-8"),
        "/i18n-nl.js" to ("i18n-nl.js" to "text/javascript; charset=utf-8"),
        "/i18n-sv.js" to ("i18n-sv.js" to "text/javascript; charset=utf-8"),
        "/i18n-da.js" to ("i18n-da.js" to "text/javascript; charset=utf-8"),
        "/i18n-nb.js" to ("i18n-nb.js" to "text/javascript; charset=utf-8"),
        "/i18n-fi.js" to ("i18n-fi.js" to "text/javascript; charset=utf-8"),
        "/i18n-cs.js" to ("i18n-cs.js" to "text/javascript; charset=utf-8"),
        "/i18n-el.js" to ("i18n-el.js" to "text/javascript; charset=utf-8"),
        "/i18n-hu.js" to ("i18n-hu.js" to "text/javascript; charset=utf-8"),
        "/i18n-ro.js" to ("i18n-ro.js" to "text/javascript; charset=utf-8"),
        "/i18n-uk.js" to ("i18n-uk.js" to "text/javascript; charset=utf-8"),
        "/i18n-vi.js" to ("i18n-vi.js" to "text/javascript; charset=utf-8"),
        "/i18n-th.js" to ("i18n-th.js" to "text/javascript; charset=utf-8"),
        "/style.css" to ("style.css" to "text/css; charset=utf-8"),
        "/extras.js" to ("extras.js" to "text/javascript; charset=utf-8"),
        "/companion.js" to ("companion.js" to "text/javascript; charset=utf-8"),   // celular como parceiro (24/11/2026)
        "/companion-worklet.js" to ("companion-worklet.js" to "text/javascript; charset=utf-8"),   // ouvido dos bipes (AudioWorklet)
        "/ui.js" to ("ui.js" to "text/javascript; charset=utf-8"),   // casca do painel: navegação, Início, avisos
        "/busca.js" to ("busca.js" to "text/javascript; charset=utf-8"),   // busca rápida (Ctrl+K)
        "/navigation.js" to ("navigation.js" to "text/javascript; charset=utf-8"),   // índice da página e aba Tudo
        "/shortcuts.js" to ("shortcuts.js" to "text/javascript; charset=utf-8"),   // Seus atalhos, "Conversa com" e Desfazer
        "/sofy-page.js" to ("sofy-page.js" to "text/javascript; charset=utf-8"),   // aba Sofy: recados, porquê e Desfazer
        "/patterns.js" to ("patterns.js" to "text/javascript; charset=utf-8"),   // os mesmos padrões da TV: objetivos, visuais prontos, pedido
        "/arquivos.js" to ("arquivos.js" to "text/javascript; charset=utf-8"),   // prévia e organizar arquivos
        "/controle.js" to ("controle.js" to "text/javascript; charset=utf-8"),   // digitar ao vivo e touchpad
        "/chave.js" to ("chave.js" to "text/javascript; charset=utf-8"),   // ideia 99: entrar com a digital
        "/emprestimo.js" to ("emprestimo.js" to "text/javascript; charset=utf-8"),   // shell emprestado (Shizuku)
        "/addons.js" to ("addons.js" to "text/javascript; charset=utf-8"),   // addons no formato do Stremio (16/11/2026)
        "/plugins.js" to ("plugins.js" to "text/javascript; charset=utf-8"),   // plugins de terceiros (24/11/2026)
        "/storage.js" to ("storage.js" to "text/javascript; charset=utf-8"),   // pen drive e armazenamento (20/11/2026)
        "/jsqr.js" to ("jsqr.js" to "text/javascript; charset=utf-8"),   // leitor de QR (jsQR 1.4.0, Apache 2.0) para o celular sem BarcodeDetector
        "/primeira.js" to ("primeira.js" to "text/javascript; charset=utf-8"),   // ideia 97: assistente da 1ª configuração
        "/certificado.js" to ("certificado.js" to "text/javascript; charset=utf-8"),   // cartão "Instalar como app (https)"
        "/cadeado.js" to ("cadeado.js" to "text/javascript; charset=utf-8"),   // leva ao https quem já confia (16/11/2026)
        // "Adicionar à tela inicial" no celular: nome, ícone e atalhos (10/11/2026).
        "/manifest.webmanifest" to ("manifest.webmanifest" to "application/manifest+json; charset=utf-8"),
        "/icone-192.png" to ("icone-192.png" to "image/png"),
        "/icone-512.png" to ("icone-512.png" to "image/png"),
        "/icone-mascaravel.png" to ("icone-mascaravel.png" to "image/png"),
        "/icone-apple.png" to ("icone-apple.png" to "image/png"),
        // Favicon da marca (versão simplificada para tamanho pequeno, 20/11/2026). Nomes novos de propósito: o navegador
        // guarda o ícone da aba pelo endereço e não pedia de novo o icone-192.png (o Brave seguia com um ícone antigo).
        "/sofaly-favicon.svg" to ("sofaly-favicon.svg" to "image/svg+xml"),
        "/lock.svg" to ("lock.svg" to "image/svg+xml"),   // cadeado dos apps protegidos (style.css; a CSP não aceita data:)
        "/sofaly-favicon-32.png" to ("sofaly-favicon-32.png" to "image/png"),
        "/sofaly-favicon-180.png" to ("sofaly-favicon-180.png" to "image/png"),
        "/favicon.ico" to ("sofaly-favicon-32.png" to "image/png"),   // o navegador pede sozinho; sem isso, 404 no registro
        "/jmuxer.min.js" to ("jmuxer.min.js" to "text/javascript; charset=utf-8"),
        "/ia.js" to ("ia.js" to "text/javascript; charset=utf-8"),   // aba "Conectar uma IA" (10/11/2026)
        "/sofy.js" to ("sofy.js" to "text/javascript; charset=utf-8"),   // a Sofy desenhada em SVG (20/11/2026)
        "/ideias.js" to ("ideias.js" to "text/javascript; charset=utf-8"),   // ideias de 12/11/2026 (aba Extras)
        "/cuidar.js" to ("cuidar.js" to "text/javascript; charset=utf-8"),   // Cuidar de longe (ideias 77-79)
        "/sw.js" to ("sw.js" to "text/javascript; charset=utf-8"),   // avisos no celular (Web Push): o service worker
        // Fonte Manrope (a mesma da TV), só as letras latinas: 12 KB cada (visual de 13/11/2026).
        "/manrope-400.woff2" to ("manrope-400.woff2" to "font/woff2"),
        "/manrope-600.woff2" to ("manrope-600.woff2" to "font/woff2"),
        // Nunito (a letra da marca Sofaly), só títulos e o nome; variável, letras latinas (16/11/2026).
        "/nunito.woff2" to ("nunito.woff2" to "font/woff2"),
        "/offline.html" to ("offline.html" to "text/html; charset=utf-8"),   // tela "A TV não respondeu" do app instalado (sw.js)
    )

    internal fun estatico(caminho: String): Resposta? {
        val (arquivo, tipo) = TIPOS[caminho] ?: return null
        val bytes = app.assets.open("painel/$arquivo").use { it.readBytes() }
        return Resposta(200, tipo, bytes)
    }

    // ---------------------------------------------------------------- login

    // Os dois helpers abaixo fazem o cookie do http (nome simples). Na conexão cifrada o [paraConexao] troca para o nome
    // __Secure- com Secure (ChecagensPainel.cookieDaConexao): outro nome, então um não sobrescreve o outro e o login por
    // http continua funcionando mesmo com sessão aberta no https (o laço de PIN que o "Secure" de nome único causava).
    internal fun cookieSessao(token: String) = mapOf("Set-Cookie" to "$COOKIE=$token; Path=/; HttpOnly; SameSite=Strict")
    internal fun cookieApagado() = mapOf("Set-Cookie" to "$COOKIE=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0")

    internal val eventosAbertos = java.util.concurrent.atomic.AtomicInteger(0)
    // Fluxo mais novo de cada sessão: abrir de novo (a página voltou a ficar visível) encerra o anterior dessa sessão,
    // em vez de esperar o ping descobrir que a conexão velha morreu e ocupar uma das [MAX_EVENTOS] vagas até lá.
    internal val eventosDaSessao = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** Senhas da unidade de rede já conferidas (ver DavLogica.CacheSenha): um PBKDF2 a cada 15 min, não a cada pedido. */
    internal val senhasDav = DavLogica.CacheSenha({ System.currentTimeMillis() })

    // ---------------------------------------------------------------- digital do celular (ideia 99)

    // ---------------------------------------------------------------- papéis e convites (elevação 18.1, PapeisPainel)

    @Synchronized internal fun convites() = PapeisPainel.validos(PapeisPainel.deJson(prefsPapeis().getString("convites", null)), System.currentTimeMillis())
    @Synchronized internal fun salvarConvites(l: List<PapeisPainel.Convite>) { prefsPapeis().edit().putString("convites", PapeisPainel.paraJson(l)).commit() }

    // ---------------------------------------------------------------- estado que as áreas do painel compartilham
    // (os tratadores de cada área estão nos arquivos Panel*.kt / Painel*.kt deste pacote, como extensões de PainelWeb)

    /** O login do Drive começado pelo painel (um por vez: começar outro encerra este). Fica fora da lista do conector. */
    @Volatile internal var loginDrive: LoginGoogle.Sessao? = null

    internal fun corpoJson(req: Requisicao): JSONObject? = try { JSONObject(req.corpoTexto()) } catch (e: Exception) { null }

    /** Roteador UniFi: certificado lido no passo 1 e ainda não confirmado: (endereço, impressão). Só ele pode ser confirmado. */
    @Volatile internal var certificadoPendente: Pair<String, String>? = null
}
