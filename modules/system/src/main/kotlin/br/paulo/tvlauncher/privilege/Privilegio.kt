package br.paulo.tvlauncher.privilege

import br.paulo.tvlauncher.ActiveNetwork
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.observer.EsperaCrescente

/**
 * Pequenas manutenções que o launcher faz sozinho, sem o computador por perto:
 * manter o serviço de acessibilidade (AutorizaShizukuService, que hoje só trata teclas do controle — ver aquele
 * arquivo) ligado, e manter a Depuração sem fio ligada.
 *
 * Até 03/11/2026 este arquivo também era a ponte com o app Shizuku (shell via UID shell); foi removida quando o
 * Shizuku foi desinstalado — o que ele cobria e o Device Owner não alcança (pm/cmd arbitrários, ler dados de
 * outros apps) ficou sem substituto por enquanto. Ver PrivilegioDO.kt para o que passou a usar Device Owner.
 */
object Privilegio {
    private var vigiando = false   // os ouvintes da Depuração sem fio são registrados uma vez por processo
    // elapsedRealtime antes do qual quem pede respeitarEspera não religa (o vigia está na espera crescente). 0 = livre.
    @Volatile private var religarNaoAntesDe = 0L

    /**
     * O app tem WRITE_SECURE_SETTINGS? Só o adb ou o shell próprio concedem (`pm grant`); nem o Device Owner. Sem ela
     * ninguém tenta escrever em Settings.Secure/Global (revisão 03/12/2026: o build da Play instalado do zero logava a
     * recusa a cada abertura).
     */
    fun canWriteSecureSettings(ctx: Context): Boolean =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Mantém o serviço de acessibilidade (AutorizaShizukuService) ligado.
     * O Android o desliga sempre que o app leva "force-stop". Como o launcher é a tela inicial, ele sobe de novo
     * no próximo HOME e se religa aqui, escrevendo na lista de serviços ativos
     * (permitido porque o app tem WRITE_SECURE_SETTINGS, dada uma vez por adb).
     * Com Config.SERVICO_TECLAS_SEMPRE_LIGADO = false isto não faz nada.
     */
    fun religarAcessibilidade(ctx: Context) {
        if (!Config.SERVICO_TECLAS_SEMPRE_LIGADO || !canWriteSecureSettings(ctx)) return
        try {
            val cr = ctx.contentResolver
            val meu = ComponentName(ctx.packageName, TvScreens.className(TvScreens.ACCESSIBILITY_SERVICE))
            // A lista é "pacote/Classe:pacote/Classe". Comparo como ComponentName porque a forma curta (".Classe") também vale.
            val atual = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val nova = listaComNosso(atual, meu.flattenToString()) { ComponentName.unflattenFromString(it) == meu }
            if (nova != atual) {
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, nova)
                Log.i("TvLauncher.Acessibilidade", "servico de acessibilidade estava desligado; religado")
            }
            if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
        } catch (e: SecurityException) {
            Log.w("TvLauncher.Acessibilidade", "sem WRITE_SECURE_SETTINGS: nao consigo religar o servico de acessibilidade")
        }
    }

    /**
     * ENABLED_ACCESSIBILITY_SERVICES sem a nossa entrada; as outras ficam como estavam, na mesma ordem e grafia (regra pura,
     * VigiaTeclasTest). [ehNosso] reconhece a nossa entrada (forma longa ou curta).
     */
    fun listaSemNosso(atual: String, ehNosso: (String) -> Boolean): String =
        atual.split(':').filter { it.isNotBlank() && !ehNosso(it) }.joinToString(":")

    /** ENABLED_ACCESSIBILITY_SERVICES com a nossa entrada no fim, se faltar; sem ela faltar, devolve [atual] intacta. */
    fun listaComNosso(atual: String, nosso: String, ehNosso: (String) -> Boolean): String {
        val itens = atual.split(':').filter { it.isNotBlank() }
        return if (itens.any(ehNosso)) atual else (itens + nosso).joinToString(":")
    }

    /** O que o vigia do serviço de teclas faz (regra pura [acaoVigiaTeclas]). */
    enum class VigiaTeclas { NADA, ADICIONAR, ALTERNAR }
    /** Quanto o vigia espera antes de conferir: no boot o serviço liga uns 4 s depois do desbloqueio (Sala, 08/12/2026). */
    const val ESPERA_VIGIA_TECLAS_MS = 20_000L
    /** No máximo uma alternada a cada 10 min: se o serviço cai de novo logo depois, não briga com o Android. */
    const val INTERVALO_ALTERNAR_TECLAS_MS = 10 * 60_000L
    private const val PAUSA_ALTERNAR_MS = 2_000L
    private val vigiaTeclas = Any()
    @Volatile private var ultimaAlternada: Long? = null
    private val principalTeclas by lazy { Handler(Looper.getMainLooper()) }   // preguiçoso: testes de JVM puros carregam o objeto sem Looper

    /**
     * Regra pura (VigiaTeclasTest). [listado] = nosso serviço está em ENABLED_ACCESSIBILITY_SERVICES; [conectado] = o
     * serviço está de pé neste processo. Listado e desligado é o estado "crashed" do Android 14
     * (AccessibilityUserState.mCrashedServices): o serviço caiu e o sistema não o religa até o pacote ser atualizado ou
     * alguém desligar e ligar o interruptor. Só tirar da lista e pôr de volta limpa esse estado.
     */
    fun acaoVigiaTeclas(listado: Boolean, conectado: Boolean, msDesdeUltimaAlternada: Long?): VigiaTeclas = when {
        conectado -> VigiaTeclas.NADA
        !listado -> VigiaTeclas.ADICIONAR
        msDesdeUltimaAlternada != null && msDesdeUltimaAlternada < INTERVALO_ALTERNAR_TECLAS_MS -> VigiaTeclas.NADA
        else -> VigiaTeclas.ALTERNAR
    }

    /**
     * Confere, [ESPERA_VIGIA_TECLAS_MS] depois, se o serviço de teclas está de pé, e o religa se não estiver (08/12/2026:
     * depois da v491001 instalar, a Sala ficou sem as teclas do controle e sem o MCP, que sobe com o serviço).
     * Chamado depois de instalar (AtualizadoReceiver), no boot e quando a HOME aparece; um agendamento só por vez.
     */
    fun vigiarServicoTeclas(ctx: Context, motivo: String) {
        if (!Config.SERVICO_TECLAS_SEMPRE_LIGADO) return
        val app = ctx.applicationContext
        principalTeclas.removeCallbacksAndMessages(vigiaTeclas)
        principalTeclas.postAtTime({ conferirServicoTeclas(app, motivo) }, vigiaTeclas,
            SystemClock.uptimeMillis() + ESPERA_VIGIA_TECLAS_MS)
    }

    private fun conferirServicoTeclas(app: Context, motivo: String) {
        if (!canWriteSecureSettings(app)) return
        try {
            val cr = app.contentResolver
            val meu = ComponentName(app.packageName, TvScreens.className(TvScreens.ACCESSIBILITY_SERVICE))
            val lista = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').filter { it.isNotBlank() }
            val listado = lista.any { ComponentName.unflattenFromString(it) == meu }
            val agora = SystemClock.elapsedRealtime()
            when (acaoVigiaTeclas(listado, TvAccessibility.on, ultimaAlternada?.let { agora - it })) {
                VigiaTeclas.NADA -> Unit
                VigiaTeclas.ADICIONAR -> {
                    br.paulo.tvlauncher.home.Home.conferirAoConectarAte = agora + 60_000L
                    religarAcessibilidade(app)
                }
                VigiaTeclas.ALTERNAR -> {
                    Log.w("TvLauncher.Acessibilidade", "$motivo: serviço de teclas na lista mas desligado; desligo e religo")
                    ultimaAlternada = agora
                    br.paulo.tvlauncher.home.Home.conferirAoConectarAte = agora + 60_000L
                    // Relê na hora de gravar e tira só a nossa entrada: o que outro serviço mudou desde a leitura fica.
                    val atual = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        listaSemNosso(atual) { ComponentName.unflattenFromString(it) == meu })
                    // Duas escritas seguidas podem chegar juntas ao Android e ele nem notar a saída: espera um pouco.
                    principalTeclas.postDelayed({ religarAcessibilidade(app) }, PAUSA_ALTERNAR_MS)
                }
            }
        } catch (e: SecurityException) {
            Log.w("TvLauncher.Acessibilidade", "sem WRITE_SECURE_SETTINGS: nao consigo conferir o servico de teclas")
        }
    }

    /**
     * Mantém a Depuração sem fio (adb pela rede) ligada. Em 31/10/2026 ela voltou DESLIGADA depois de um reinício
     * (o de 30/10 tinha persistido; não sei dizer por que mudou), e sem ela o computador não conecta na TV.
     * Ligar é escrever 1 em "adb_wifi_enabled": é o mesmo que o interruptor das Opções do desenvolvedor faz, e o
     * Android sobe o serviço ao notar a mudança. Escrever em Settings.Global exige WRITE_SECURE_SETTINGS (dada uma vez por adb).
     * Roda no BOOT_COMPLETED (BootReceiver) e a cada vez que o launcher abre. Se já está ligada, não escreve nada.
     * Com Config.DEPURACAO_SEM_FIO_SEMPRE_LIGADA = false isto não faz nada.
     */
    fun religarDepuracaoSemFio(ctx: Context, respeitarEspera: Boolean = false) {
        if (!Config.DEPURACAO_SEM_FIO_SEMPRE_LIGADA) return
        // Durante a espera crescente do vigia (ver [vigiarDepuracaoSemFio]) os comandos do adb próprio não religam por
        // fora: senão a briga com o Android voltava pela porta dos fundos a cada comando do painel (revisão 10/11/2026).
        if (respeitarEspera && SystemClock.elapsedRealtime() < religarNaoAntesDe) return
        if (!canWriteSecureSettings(ctx)) return
        try {
            val cr = ctx.contentResolver
            // O nome é escrito por extenso porque Settings.Global.ADB_WIFI_ENABLED é @hide (não aparece no SDK público).
            // O Android esquece um aparelho pareado que passa 7 dias sem se conectar (AdbDebuggingManager,
            // adb_allowed_connection_time). Foi a provável causa da queda da Sala em 25/11/2026: o launcher perdeu o
            // shell. 0 = nunca esquece (o mesmo que "Desativar o tempo limite de autorização do adb").
            if (Settings.Global.getLong(cr, "adb_allowed_connection_time", -1L) != 0L) {
                Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
                Log.i("TvLauncher.Adb", "prazo de 7 dias do adb desligado")
            }
            if (Settings.Global.getInt(cr, "adb_wifi_enabled", 0) != 1) {
                Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                Log.i("TvLauncher.Adb", "Depuracao sem fio estava desligada; religada")
            }
        } catch (e: SecurityException) {
            Log.w("TvLauncher.Adb", "sem WRITE_SECURE_SETTINGS: nao consigo religar a Depuracao sem fio")
        }
    }

    /**
     * Olhar uma vez não basta: no boot de 31/10 o launcher abriu às 15:51:16.1 com a depuração ligada e, 0,6 s depois,
     * o Android a desligou ("Network disconnected. Disabling adbwifi": o Wi-Fi oscila durante o boot).
     * Então ficamos de olho em duas coisas enquanto o processo do launcher viver (como é a tela inicial, ele vive quase sempre):
     *  1. o ajuste "adb_wifi_enabled" mudou para 0 -> religa, se houver Wi-Fi;
     *  2. o Wi-Fi conectou -> religa 3 s depois (dá tempo da rede assentar; sem Wi-Fi o Android recusa ligar).
     * Chamado no onCreate da tela e no BootReceiver; só registra uma vez.
     */
    fun vigiarDepuracaoSemFio(ctx: Context) {
        if (!Config.DEPURACAO_SEM_FIO_SEMPRE_LIGADA || vigiando) return
        vigiando = true
        val app = ctx.applicationContext   // o contexto do app inteiro, que não morre com uma tela
        val principal = Handler(Looper.getMainLooper())
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val temWifi = { ActiveNetwork.isWifi(app) }
        // Espera crescente (privilegios-9, 10/11/2026): se o Android desliga de novo logo depois de cada religada, a
        // espera dobra (3 s, 6 s, 12 s... até 5 min) em vez de brigar com ele a cada 3 s. Ver EsperaCrescente.
        // Tudo aqui roda na thread principal (o observador e os posts usam o mesmo Handler), então não precisa trava.
        var falhas = 0
        var ultimaReligada: Long? = null   // elapsedRealtime da última religada agendada que rodou
        val religar = Runnable {
            ultimaReligada = SystemClock.elapsedRealtime()
            religarDepuracaoSemFio(app)
        }
        app.contentResolver.registerContentObserver(
            Settings.Global.getUriFor("adb_wifi_enabled"), false,
            object : ContentObserver(principal) {
                override fun onChange(selfChange: Boolean) {
                    // Ligada (inclusive a nossa própria escrita de 1): nada a fazer, e não conta como falha.
                    if (Settings.Global.getInt(app.contentResolver, "adb_wifi_enabled", 0) == 1) return
                    if (!temWifi()) return
                    val desde = ultimaReligada?.let { SystemClock.elapsedRealtime() - it }
                    falhas = EsperaCrescente.falhasAgora(falhas, desde)
                    val espera = EsperaCrescente.esperaMs(falhas)
                    falhas++
                    if (espera > EsperaCrescente.RELIGAR_BASE_MS)
                        Log.i("TvLauncher.Adb", "Depuracao sem fio desligou de novo; religo em ${espera / 1000} s")
                    principal.removeCallbacks(religar)   // um agendamento só (não empilha)
                    // Só segura os outros quando a espera já cresceu; a primeira (3 s) não impede ninguém de religar.
                    religarNaoAntesDe = if (espera > EsperaCrescente.RELIGAR_BASE_MS) SystemClock.elapsedRealtime() + espera else 0L
                    principal.postDelayed(religar, espera)
                }
            }
        )
        cm.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Wi-Fi voltou: começa a contagem de novo (as falhas de antes eram por falta de rede).
                    principal.post { falhas = 0 }
                    religarNaoAntesDe = 0L
                    principal.removeCallbacks(religar)
                    principal.postDelayed(religar, EsperaCrescente.RELIGAR_BASE_MS)
                    // VPN (AdGuard): se no boot ela subiu antes do Wi-Fi e desistiu, empurra de novo (ver PrivilegioDO).
                    // 2 min de espera, não menos: medido em 04/11/2026 que com 20 s o empurrão pegava o AdGuard no meio da
                    // reconexão dele e a CANCELAVA ("UserCanceledVpnProfileCreation"). Só age se ainda não houver VPN.
                    principal.postDelayed({ Fundo.rodar { TvOwner.reinforceVpn(app) } }, 120_000)
                    // DNS fixo fora do ar = sem internet: confere 1 min depois de a rede subir (ver Dns).
                    principal.postDelayed({ Fundo.rodar { Dns.voltarAoAutomaticoSeQuebrado(app) } }, 60_000)
                }

                /** Redes Wi-Fi já validadas (internet de pé), para pegar só a passagem de "sem validar" para "validada". */
                private val validadas = java.util.Collections.synchronizedSet(HashSet<Network>())

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val agora = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    val antes = if (agora) !validadas.add(network) else { validadas.remove(network); false }
                    // A rede ficou validada (subiu, trocou ou voltou do DNS mudo): se o DNS escolhido tinha caído, tenta ele
                    // já, sem esperar a próxima vez da espera crescente (Dns.redeValidou; no máx. 1 tentativa por minuto).
                    if (agora && !antes) Fundo.rodar("dns-rede-validou") { Dns.redeValidou(app) }
                }

                override fun onLost(network: Network) {
                    validadas.remove(network)
                }
            }
        )
        Log.i("TvLauncher.Adb", "vigiando a Depuracao sem fio")
    }
}
