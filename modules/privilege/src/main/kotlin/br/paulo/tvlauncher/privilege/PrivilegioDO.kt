package br.paulo.tvlauncher.privilege

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.TvOwner
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.network.HomeVpn
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.DocumentPickerActivity
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.ProtetorTela
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.Fundo

/**
 * O núcleo de privilégio por Device Owner (DPM), no MESMO processo do launcher — sem app intermediário.
 *
 * Diferente do shell próprio ([GuardiaoShizuku], que fala no UID de shell): este usa os poderes de ADMINISTRADOR DO APARELHO
 * que já temos (ver AdminReceiver). O Dhizuku existe para EMPRESTAR esses poderes a outros apps por IPC; como nós somos
 * o dono E quem consome, chamamos o DevicePolicyManager direto, em processo. Mais integrado e sem copiar código de ninguém.
 *
 * Limite honesto: isto NÃO alcança o que é exclusivo do UID de shell (pm/cmd arbitrários, ler dados de outros apps) —
 * aquilo continua sendo o shell próprio. Aqui ficam: ocultar/suspender apps, instalar/desinstalar calado, permissões, quiosque.
 */
object PrivilegioDO {
    private const val TAG = "TvLauncher.DO"

    private fun dpm(ctx: Context) = ctx.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    private fun admin(ctx: Context) = AppIdentity.admin(ctx)

    fun somosDonos(ctx: Context): Boolean = try { dpm(ctx).isDeviceOwnerApp(ctx.packageName) } catch (e: Exception) { false }

    /** Chamado no onCreate (fora da thread da tela). Fixa o nosso protetor e aplica as otimizações. Idempotente e barato. */
    fun aplicar(ctx: Context) {
        Fundo.rodar("PrivilegioDO") {
            // Os dois escrevem em Settings.Secure: precisam de WRITE_SECURE_SETTINGS (adb/shell próprio), não do dono.
            if (Privilegio.canWriteSecureSettings(ctx)) {
                if (Config.FIXAR_PROTETOR) fixarProtetor(ctx)
                semDormirPeloSistema(ctx)
            }
            if (somosDonos(ctx)) {
                // Autoconcede as nossas proprias permissoes perigosas, de forma FIXA: o usuario (ou um reset de permissoes)
                // nao consegue revogar. E o "nunca perder privilegios", pelo caminho permanente — nao depende de adb nem Shizuku.
                Config.PERMISSOES_FIXAS.forEach { conceder(ctx, ctx.packageName, it) }
                if (br.paulo.tvlauncher.home.HomeHandoverRules.fixaHomeDoDono(br.paulo.tvlauncher.home.Home.devolvida(ctx))) fixarHome(ctx)
                fixarSeletor(ctx)
                if (Config.OTIMIZAR_MEMORIA) Config.APPS_OCULTAR.forEach { ocultar(ctx, it, true) }
                aplicarVpnDaCasa(ctx)   // a VPN que a família escolheu nas Configurações (HomeVpn), se houver
                ExtrasDO.aplicar(ctx)   // janela de atualização, apps críticos travados, diário de DNS (ver ExtrasDO.kt)
            }
        }
    }

    /**
     * Trava a nossa MainActivity como HOME, pelo Device Owner (04/11/2026). Até aqui a HOME era só "o único launcher
     * ativo": se o launcherx do Google voltar a ser ativado (ou uma atualização trouxer outro launcher), o Android
     * podia abrir o dele no botão HOME. A preferência persistente do DO vence qualquer escolha do usuário ou do sistema
     * e sobrevive a reinícios. Idempotente: o PackageManager ignora a mesma preferência já gravada.
     * Para desfazer: clearPackagePersistentPreferredActivities(admin, nosso pacote).
     */
    private fun fixarHome(ctx: Context) {
        try {
            val filtro = android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_HOME)
                addCategory(android.content.Intent.CATEGORY_DEFAULT)
            }
            val nossa = ComponentName(ctx, TvScreens.className(TvScreens.MAIN))   // a MainActivity fica no :app
            dpm(ctx).addPersistentPreferredActivity(admin(ctx), filtro, nossa)
            val resolvida = ctx.packageManager.resolveActivity(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0
            )?.activityInfo
            Log.i(TAG, "HOME persistente => ${nossa.flattenToShortString()} (resolve hoje para ${resolvida?.packageName}/${resolvida?.name})")
        } catch (e: Exception) {
            Log.w(TAG, "fixarHome falhou: ${e.safeSummary()}")
        }
    }

    /**
     * Devolve a HOME ao Google (02/12/2026): tira as preferências persistentes do dono (a HOME e o seletor, que vêm no mesmo pacote) e
     * repõe só o seletor. O Device Owner continua; o que sai é a HOME fixa. Desfaz: [reterHome]. Só como dono.
     */
    fun soltarHome(ctx: Context): Boolean {
        if (!somosDonos(ctx)) return false
        return try {
            dpm(ctx).clearPackagePersistentPreferredActivities(admin(ctx), ctx.packageName)
            fixarSeletor(ctx)
            Log.i(TAG, "HOME devolvida ao Google (seletor de documentos mantido)")
            true
        } catch (e: Exception) { Log.w(TAG, "soltarHome falhou: ${e.safeSummary()}"); false }
    }

    /** Põe a HOME fixa do dono de novo (depois de [soltarHome]). */
    fun reterHome(ctx: Context): Boolean {
        if (!somosDonos(ctx)) return false
        fixarHome(ctx)
        return true
    }

    /**
     * O seletor de pastas e arquivos do Sofaly como padrão (21/11/2026, DocumentPickerActivity). No Google TV esses
     * pedidos caem num "stub" do sistema que só diz "nenhum app compatível"; sem isto, o Android ainda mostraria a
     * escolha entre o stub e o nosso a cada vez. Pedidos com e sem tipo (o filtro com tipo não casa pedido sem tipo).
     * Para desfazer: clearPackagePersistentPreferredActivities(admin, nosso pacote), que também solta a HOME.
     */
    private fun fixarSeletor(ctx: Context) {
        try {
            val nossa = ComponentName(ctx, DocumentPickerActivity::class.java)
            val acoes = listOf(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE, android.content.Intent.ACTION_OPEN_DOCUMENT,
                android.content.Intent.ACTION_CREATE_DOCUMENT, android.content.Intent.ACTION_GET_CONTENT)
            for (acao in acoes) for (comTipo in listOf(false, true)) {
                if (acao == android.content.Intent.ACTION_OPEN_DOCUMENT_TREE && comTipo) continue
                val filtro = android.content.IntentFilter(acao).apply {
                    addCategory(android.content.Intent.CATEGORY_DEFAULT)
                    if (acao != android.content.Intent.ACTION_OPEN_DOCUMENT_TREE) addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    if (comTipo) addDataType("*/*")
                }
                dpm(ctx).addPersistentPreferredActivity(admin(ctx), filtro, nossa)
            }
            Log.i(TAG, "seletor de documentos persistente => ${nossa.flattenToShortString()}")
        } catch (e: Exception) {
            Log.w(TAG, "fixarSeletor falhou: ${e.safeSummary()}")
        }
    }

    /**
     * Aponta o screensaver do sistema para o nosso [ProtetorTela], aposentando o de fábrica. Usa WRITE_SECURE_SETTINGS
     * (dada ao app uma vez por adb — a mesma que religa a acessibilidade). Assim o app se autoconfigura: não depende de adb.
     */
    private fun fixarProtetor(ctx: Context) {
        try {
            val cr = ctx.contentResolver
            val nosso = ComponentName(ctx, ProtetorTela::class.java).flattenToShortString()   // "pacote/classe": com o pacote novo o ".ProtetorTela" curto apontava para tv.sofaly.launcher.ProtetorTela, que não existe
            if (Settings.Secure.getString(cr, "screensaver_components") != nosso) {
                Settings.Secure.putString(cr, "screensaver_components", nosso)
                Settings.Secure.putString(cr, "screensaver_enabled", "1")
                Settings.Secure.putString(cr, "screensaver_activate_on_sleep", "1")
                Log.i(TAG, "protetor do sistema fixado em $nosso")
            }
        } catch (e: Exception) {
            Log.w(TAG, "fixarProtetor falhou (sem WRITE_SECURE_SETTINGS?): ${e.safeSummary()}")
        }
    }

    /**
     * Quem desliga a TV sem uso é o launcher ([AutoDesligar], "Nunca" por padrão), não o Android. O reset de 10/11/2026
     * deixou o "dormir após 1 h" do sistema (sleep_timeout) ligado, e ele apagou a TV com o launcher em "Nunca".
     * Por isso o launcher põe o do sistema em nunca (-1) toda vez que abre. Usa WRITE_SECURE_SETTINGS, como o protetor.
     */
    private fun semDormirPeloSistema(ctx: Context) {
        try {
            val cr = ctx.contentResolver
            if (Settings.Secure.getInt(cr, "sleep_timeout", -1) != -1) {
                Settings.Secure.putInt(cr, "sleep_timeout", -1)
                Log.i(TAG, "dormir do sistema desligado (sleep_timeout=-1); quem desliga é o AutoDesligar")
            }
        } catch (e: Exception) {
            Log.w(TAG, "semDormirPeloSistema falhou (sem WRITE_SECURE_SETTINGS?): ${e.safeSummary()}")
        }
    }

    /**
     * Oculta (ou mostra) um app pelo Device Owner (sem dono: congela pelo shell, ver Congelar.kt). Ocultar = o app some e para de rodar: libera a memória que ele segurava,
     * sem desinstalar. Reversível a qualquer momento com [ocultar] (…, false). Devolve true se o estado mudou.
     */
    fun ocultar(ctx: Context, pacote: String, oculto: Boolean): Boolean = try {
        // Antes da 1ª mudança, a foto de como a TV estava (FactoryBaseline, "Como estava antes da Sofaly").
        if (oculto) runCatching { FactoryBaseline.garantirFoto(ctx) }
        // Dono de rede Wi-Fi salva não é ocultado/congelado: a rede da casa poderia sumir junto (WifiOwners). Já oculto =
        // nada a travar (não paga o shell). Shell que nunca funcionou nesta TV = só o que já se sabe (revisão do #766).
        if (oculto && !estaOculto(ctx, pacote) &&
            !WifiOwners.liberado(ctx, pacote, consultarShell = SaudeAcesso.shellEsperado(ctx))) false
        // Sem Device Owner (12/11/2026): congela pelo shell próprio (pm disable-user, ver Congelar.kt). BLOQUEIA até ~20 s.
        else if (!somosDonos(ctx)) Congelar.definir(ctx, pacote, oculto)
        else {
            // Mostrar de volta um app que foi congelado pelo shell (antes de o launcher virar dono) também o descongela.
            if (!oculto && Congelar.congelado(ctx, pacote)) Congelar.definir(ctx, pacote, false)
            dpm(ctx).setApplicationHidden(admin(ctx), pacote, oculto).also {
                Log.i(TAG, "ocultar($pacote, $oculto) => mudou=$it")
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "ocultar $pacote falhou: ${e.safeSummary()}"); false
    }

    /** O tempo até o descanso de tela, em ms (a regra mora no [TvOwner.screenTimeout], ver [fixarProtetor]). */
    fun tempoDescanso(ctx: Context): Int = TvOwner.screenTimeout(ctx)

    /** Grava o tempo do descanso pelo dono ([TvOwner.setScreenTimeout]). Devolve se gravou. */
    fun definirTempoDescanso(ctx: Context, ms: Int): Boolean = TvOwner.setScreenTimeout(ctx, ms)

    /**
     * Fixa [pacote] como "VPN sempre ativa" (null = nenhuma). Idempotente: só grava se mudou. lockdown = false de
     * propósito: se o app da VPN cair, a TV continua com internet (sem VPN) em vez de ficar sem rede nenhuma.
     * Desde 01/12/2026 o pacote é o que a família escolhe nas Configurações ([HomeVpn]); antes era um valor fixo no
     * código (Config.VPN_FIXA, AdGuard VPN), retirado porque quebrou o 1-Stream e brigaria com a VPN da família.
     */
    fun vpnSempreAtiva(ctx: Context, pacote: String?): Boolean = try {
        if (!somosDonos(ctx)) false
        else {
            val atual = dpm(ctx).getAlwaysOnVpnPackage(admin(ctx))
            if (atual != pacote) {
                dpm(ctx).setAlwaysOnVpnPackage(admin(ctx), pacote, false)
                Log.i(TAG, "VPN sempre ativa: $atual => $pacote")
            }
            true
        }
    } catch (e: Exception) {
        Log.w(TAG, "vpnSempreAtiva($pacote) falhou: ${e.safeSummary()}"); false
    }

    /**
     * Aplica a VPN da casa ([HomeVpn]): fixa a escolhida, ou desfaz a que nós fixamos antes se a escolha virou "nenhuma".
     * Nunca tira uma VPN sempre ativa posta por outra pessoa (ver [HomeVpn.plan]). Sem Device Owner, não faz nada.
     */
    fun aplicarVpnDaCasa(ctx: Context): Boolean {
        if (!PlayPolicy.allowed(PlayPolicy.Power.HOME_VPN, BuildConfig.PLAY) || !somosDonos(ctx)) return false
        val atual = vpnFixada(ctx)
        val acao = HomeVpn.plan(HomeVpn.chosen(ctx), HomeVpn.aplicada(ctx), atual) ?: return true   // já está como deve
        // vpnSempreAtiva engole a exceção do Android: confere o que ficou de fato no sistema
        vpnSempreAtiva(ctx, acao.ifEmpty { null })
        val ok = (vpnFixada(ctx) ?: "") == acao
        if (ok) HomeVpn.marcarAplicada(ctx, acao)
        // a trava de "parar/limpar" segue o app da VPN fixada agora (ExtrasDO.pacotesCriticos), não só no boot
        ExtrasDO.travarCriticos(ctx, Extras.ligado(ctx, Extras.Chave.TRAVAR_CRITICOS))
        return ok
    }

    /**
     * Empurrão na VPN sempre ativa: se o app fixado ([HomeVpn.chosen]) não está com túnel de pé, tira e põe de novo o
     * "sempre ativa" — o Android então reinicia o serviço de VPN do app.
     *
     * Por quê (medido em 04/11/2026): no boot o sistema inicia o AdGuard VPN ANTES de o Wi-Fi estar pronto; ele termina
     * "Disconnected cause=ConnectionLost" e não tenta de novo — a TV fica sem VPN até alguém abrir o app. Já quando o
     * "sempre ativa" é (re)aplicado com a rede de pé, ele conecta na hora. Chamado quando o Wi-Fi conecta
     * (Privilegio.vigiarDepuracaoSemFio) e no relógio do guardião. Não faz nada se já há VPN de pé.
     */
    fun reforcarVpn(ctx: Context) {
        val pacote = HomeVpn.chosen(ctx)
        if (pacote.isEmpty() || !PlayPolicy.allowed(PlayPolicy.Power.HOME_VPN, BuildConfig.PLAY) || !somosDonos(ctx) || vpnDePe(ctx)) return
        try {
            dpm(ctx).setAlwaysOnVpnPackage(admin(ctx), null, false)
            dpm(ctx).setAlwaysOnVpnPackage(admin(ctx), pacote, false)
            Log.i(TAG, "VPN sem túnel: 'sempre ativa' reaplicado para $pacote")
        } catch (e: Exception) { Log.w(TAG, "reforcarVpn falhou: ${e.safeSummary()}") }
    }

    /** Pacote fixado hoje como "VPN sempre ativa" (null = nenhum ou sem Device Owner). Usado pelo Diagnóstico. */
    fun vpnFixada(ctx: Context): String? = try {
        if (somosDonos(ctx)) dpm(ctx).getAlwaysOnVpnPackage(admin(ctx)) else null
    } catch (e: Exception) { null }

    private fun vpnDePe(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
    } catch (e: Exception) { true }   // na dúvida, não mexe

    /** Oculto pelo Device Owner OU congelado pelo shell (pm disable-user): para quem olha a TV, dá no mesmo. */
    fun estaOculto(ctx: Context, pacote: String): Boolean = Congelar.congelado(ctx, pacote) || try {
        somosDonos(ctx) && dpm(ctx).isApplicationHidden(admin(ctx), pacote)
    } catch (e: Exception) { false }

    /**
     * Concede uma permissao perigosa a [pacote] de forma FIXA (PERMISSION_GRANT_STATE_GRANTED): fica concedida e o usuario
     * nao pode revogar pela interface. So funciona para permissoes que o app declara no manifesto. Para o nosso proprio
     * pacote, e assim que garantimos READ_CALENDAR, localizacao etc. sem o `pm grant` manual por adb.
     */
    fun conceder(ctx: Context, pacote: String, permissao: String): Boolean = try {
        if (!somosDonos(ctx)) false
        else dpm(ctx).setPermissionGrantState(admin(ctx), pacote, permissao,
            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED).also {
            Log.i(TAG, "conceder($pacote, $permissao) => ok=$it")
        }
    } catch (e: Exception) { Log.w(TAG, "conceder $permissao falhou: ${e.safeSummary()}"); false }

    /**
     * Política de uma permissão perigosa de [pacote] (painel no navegador): GRANTED/DENIED = fixada pelo launcher;
     * DEFAULT = o app pede e quem decide é a pessoa na TV. Devolve null se não somos donos ou o Android recusou.
     */
    fun estadoPermissao(ctx: Context, pacote: String, permissao: String): Int? = try {
        if (!somosDonos(ctx)) null else dpm(ctx).getPermissionGrantState(admin(ctx), pacote, permissao)
    } catch (e: Exception) { null }

    /** Muda a política (um dos PERMISSION_GRANT_STATE_*). DEFAULT destrava sem tirar o que já estava concedido. */
    fun definirPermissao(ctx: Context, pacote: String, permissao: String, estado: Int): Boolean = try {
        somosDonos(ctx) && dpm(ctx).setPermissionGrantState(admin(ctx), pacote, permissao, estado).also {
            Log.i(TAG, "definirPermissao($pacote, $permissao, $estado) => ok=$it")
        }
    } catch (e: Exception) { Log.w(TAG, "definirPermissao $permissao falhou: ${e.safeSummary()}"); false }

    // 04/11/2026 (faxina, item 28 da revisão): saíram suspender(), desinstalar() e restricao(), que ninguém chamava.
    // O desinstalar() era também o poder mais perigoso do arquivo (remover app em silêncio). Se um dia precisar, as
    // chamadas do DPM são setPackagesSuspended, PackageInstaller.uninstall e add/clearUserRestriction (ver o git).
}
