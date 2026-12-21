package br.paulo.tvlauncher

import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.paulo.tvlauncher.PainelRapidoActivity.Tile
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.home.IconeCard
import br.paulo.tvlauncher.home.PluginTilesTv
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.PainelBlocos
import br.paulo.tvlauncher.panel.PainelBlocosTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras

// A grade de blocos do painel rápido (Wi-Fi, Bluetooth, timer... e os botões de outros apps) e o molde de cada bloco.
// Saiu de PainelRapidoActivity.kt (refatoração G, fase 5) sem mudar nada do que faz.

internal fun PainelRapidoActivity.tiles(): View {
    tWifi = tile("wifi", "Wi-Fi") {
        // Ideia 54: com visita em casa e o Wi-Fi das visitas gravado, o OK mostra o QR (visita não mexe na rede da TV).
        if (ModoVisita.ativo(this) && WifiVisita.configurado(this)) WifiVisita.mostrarQr(this)
        else abrirEFechar(Intent(Settings.ACTION_WIFI_SETTINGS))
    }
    // Fones e caixas em um clique (BluetoothAudioActivity, 01/12/2026); parear um novo fica lá dentro.
    tBluetooth = tile("bluetooth", "Bluetooth") { abrirEFechar(Intent(this, BluetoothAudioActivity::class.java)) }
    tTimer = tile("timer", getString(R.string.pr_timer)) { trocarTimer() }
    val dormir = tile("dormir", getString(R.string.pr_dormir)) {
        val app = applicationContext
        finish()
        ui.postDelayed({ Desligamento.apagarTela(app) }, 300)
        // Sofy: em 8 s a tela tem que estar apagada.
        br.paulo.tvlauncher.observer.SofyRepairTv.expect(app, "tile:sleep", afterMs = 8_000) {
            app.getSystemService(android.os.PowerManager::class.java)?.isInteractive == false
        }
    }
    val protetor = tile("protetor", getString(R.string.pr_protetor)) { ligarProtetor() }
    // Áudio (17/11/2026): a "Saída de áudio" do sistema (a mesma do painel do Google: TV, fone, caixa Bluetooth).
    // Antes abria Tela e som, que começa em HDMI-CEC e deixa o som lá embaixo. Sem esse diálogo (ou sem permissão
    // para abri-lo), volta para Tela e som.
    tAudio = tile("audio", getString(R.string.pp_audio)) {
        try { startActivity(Intent(PainelRapidoActivity.SAIDA_AUDIO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
        catch (_: Exception) { abrirEFechar(Intent(Settings.ACTION_SOUND_SETTINGS)) }
    }
    tDespertador = tile("despertador", getString(R.string.pr_despertador)) {
        abrirEFechar(TvScreens.intent(this, TvScreens.ALARMS))
    }
    tVisita = tile("visita", getString(R.string.pr_visita)) {
        // Modo hóspede (degrau 2): a visita só sai com o PIN, e sai junto com o hóspede.
        if (ModoHospede.ativo(this)) ModoHospede.desligarComPin(this) { mostrarVisita() }
        else { ModoVisita.definir(this, !ModoVisita.ativo(this)); mostrarVisita() }
    }
    tVisita.alterna = true
    mostrarVisita()
    // Casa (13/11/2026): as luzes e cenas do Home Assistant (CasaActivity), no lugar do "Google Home" do painel
    // do Google (a tela da casa do Google não tem intent público; ver Home.abrirGoogleHome).
    val casa = tile("casa", getString(R.string.pr_casa)) { abrirEFechar(Intent(this, CasaActivity::class.java)) }
    // Cenas (14/11/2026, ideia 4; degrau 3: sempre, com as cenas prontas Dormir, Novela e Jogo).
    val cenas = tile("cena", getString(R.string.pr_cenas)) { abrirEFechar(Intent(this, CenasActivity::class.java)) }
    // Ideia 42 (14/11/2026): filtro noturno e DNS também podem virar bloco; quais e em que ordem é escolha de
    // quem usa (Configurações > Aparência > Blocos do painel rápido, PainelBlocos). Sem escolha = o painel de antes.
    tFiltro = tile("filtro", getString(R.string.pb_filtro)) {
        Extras.alternar(this, Extras.Chave.FILTRO_NOTURNO)
        mostrarFiltro()
    }
    tFiltro.alterna = true
    mostrarFiltro()
    val dns = tile("dns", getString(R.string.pb_dns)) { abrirEFechar(Intent(this, DnsActivity::class.java)) }
    dns.detalhe(Dns.rotulo(this))
    val porId = mapOf("wifi" to tWifi, "bluetooth" to tBluetooth, "timer" to tTimer, "dormir" to dormir, "protetor" to protetor,
        "audio" to tAudio, "despertador" to tDespertador, "visita" to tVisita, "casa" to casa, "cenas" to cenas,
        "filtro" to tFiltro, "dns" to dns)
    val visiveis = PainelBlocos.visiveis(PainelBlocosTv.escolhidos(this)) { id ->
        when (id) {
            "casa" -> CasaHA.configurado(this)
            "cenas" -> true   // degrau 3: a tela Cenas oferece as prontas (Dormir, Novela, Jogo) mesmo sem nenhuma criada
            else -> id in porId
        }
    }
    // Grade de 3 cartões (prévia aprovada 26/11/2026), na ordem escolhida em Blocos do painel rápido.
    val grade = android.widget.GridLayout(this).apply { columnCount = 3; clipChildren = false; clipToPadding = false }
    for (id in PainelBlocos.linhas(visiveis).flatten()) noGrid(grade, porId.getValue(id).casca.also { blocosNaTela += it })
    botoesDePlugins(grade)
    return grade
}

/**
 * Botões de outros apps (PluginTile, 24/11/2026): lidos fora da thread da tela e postos numa linha a mais no fim da
 * grade, só se houver algum ligado. O OK pede ao app a ação dele e redesenha com a resposta (ligado/desligado).
 */
/** Um cartão na grade de 3, a coluna esticada por igual (a grade se arruma sozinha linha a linha). */
private fun PainelRapidoActivity.noGrid(grade: android.widget.GridLayout, v: View) {
    grade.addView(v, android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED),
        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)).apply {
        width = 0; setMargins(dp(5), dp(4), dp(5), dp(6))
    })
}

private fun PainelRapidoActivity.botoesDePlugins(grade: android.widget.GridLayout) {
    val app = applicationContext
    fundo.execute {
        val lista = runCatching { PluginTilesTv.botoes(app) }.getOrDefault(emptyList())
        if (lista.isEmpty()) return@execute
        ui.post {
            if (isFinishing || isDestroyed) return@post
            for (par in lista) {
                val (instalado, b) = par
                lateinit var t: Tile
                fun aplicar(n: br.paulo.tvlauncher.screensaver.PluginTile.Botao) {
                    t.nome(n.titulo)
                    t.detalhe(n.detalhe)
                    t.ligado = n.estado == br.paulo.tvlauncher.screensaver.PluginTile.Estado.LIGADO
                }
                t = tile(b.icone, b.titulo) {
                    fundo.execute {
                        val novo = runCatching { PluginTilesTv.clicar(app, instalado) }.getOrNull()
                        ui.post { if (!isDestroyed && novo != null) aplicar(novo) }
                    }
                }
                aplicar(b)
                blocosNaTela += t.casca
                noGrid(grade, t.casca)
            }
        }
    }
}

/**
 * Um tile no molde do Google: ícone solto (18 dp) à esquerda; nome (18 sp) e, só quando diz algo, o detalhe (16 sp).
 * Uma coluna (Brainstorm 26/11): o texto tem a largura toda do painel, ~200 dp.
 */
private fun PainelRapidoActivity.tile(tipoIcone: String, titulo: String, aoClicar: () -> Unit): Tile {
    val icone = IconeCard(this, tipoIcone)
    val tit = Estilo.texto(this, Estilo.Papel.CORPO, titulo).apply {
        // Até 2 linhas (caça 02/12/2026: "Bildschirmsch…", "Προφύλαξη οθ…"): nome longo quebra em vez de cortar; palavra
        // única longa quebra no hífen suave da tradução (de/nl), com o hífen aparecendo só quando quebra.
        textSize = PainelRapidoActivity.TILE_SP; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
        hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
    }
    val det = Estilo.texto(this, Estilo.Papel.LEGENDA, "").apply {
        textSize = PainelRapidoActivity.DETALHE_SP; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false; visibility = View.INVISIBLE
    }
    // O cartão das Fileiras (prévia aprovada 26/11/2026): caixa com o ícone no centro; nome e estado embaixo.
    val caixa = FrameLayout(this).apply {
        addView(icone, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
    }
    val casca = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false; clipToPadding = false
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        addView(caixa, LinearLayout.LayoutParams(-1, dp(PainelRapidoActivity.TILE_DP)))
        addView(tit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(det, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        setOnClickListener { aoClicar() }
    }
    val t = this.Tile(casca, caixa, icone, tit, det)
    casca.setOnFocusChangeListener { v, foco ->
        t.pintar()
        // Passada na TV (12/11): o tile da última linha ganhava o foco cortado pela borda do painel. Rola até caber.
        if (foco) v.post { mostrarLinhaInteira(v) }
        caixa.animate().scaleX(if (foco) Estilo.ESCALA_CARD else 1f).scaleY(if (foco) Estilo.ESCALA_CARD else 1f).setDuration(Estilo.FOCO_MS).start()
    }
    t.pintar()
    t.falar()
    return t
}
