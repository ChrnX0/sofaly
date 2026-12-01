package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.*
import br.paulo.tvlauncher.ConfigLauncherActivity.LinhaCfg
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.PinNaTela
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.family.UsoLocal
import br.paulo.tvlauncher.family.UsoTv
import br.paulo.tvlauncher.home.SofalyWordmark
import br.paulo.tvlauncher.home.WrapRow
import br.paulo.tvlauncher.settings.linhasAoLigar
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.HomeVpn
import br.paulo.tvlauncher.network.Velocidade
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.MtpNaRede
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.player.ContaIptv
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.privilege.PrivilegioDO
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.screensaver.SleepingLookNomes
import br.paulo.tvlauncher.settings.AjudaQr
import br.paulo.tvlauncher.settings.BuscaAjustes
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.settings.ExtrasAbas
import br.paulo.tvlauncher.settings.ExtrasTv
import br.paulo.tvlauncher.settings.Fontes
import br.paulo.tvlauncher.settings.Manual
import br.paulo.tvlauncher.settings.VisualCodigoTv
import br.paulo.tvlauncher.settings.abaAjuda
import br.paulo.tvlauncher.settings.abaAparencia
import br.paulo.tvlauncher.settings.abaAvancado
import br.paulo.tvlauncher.settings.abaConta
import br.paulo.tvlauncher.settings.abaParental
import br.paulo.tvlauncher.settings.abaSistema
import br.paulo.tvlauncher.settings.itemDaBusca
import br.paulo.tvlauncher.settings.lembrarRecente
import br.paulo.tvlauncher.settings.mostrarBusca
import br.paulo.tvlauncher.settings.pedirPinParental
import br.paulo.tvlauncher.settings.voltarAoMenu
import br.paulo.tvlauncher.settings.SidePanel
import br.paulo.tvlauncher.settings.PortasConfig
import br.paulo.tvlauncher.settings.menuDaPorta
import br.paulo.tvlauncher.settings.mostrarPortas
import br.paulo.tvlauncher.settings.guiaDaAba
import br.paulo.tvlauncher.settings.naGrade
import br.paulo.tvlauncher.settings.recolherNoSimples
import br.paulo.tvlauncher.weather.LocalClima
import java.util.concurrent.Executors

/** Aba Tela e energia (movido da ConfigLauncherActivity, Refatoração G, 01/12/2026). */

internal fun ConfigLauncherActivity.abaEnergia(c: LinearLayout) {
    // OK passa para a próxima opção da lista e grava na hora.
    val opcoes = listOf(60_000, 5 * 60_000, 10 * 60_000, 15 * 60_000, 30 * 60_000, Int.MAX_VALUE)
    fun rotuloTempo(ms: Int) = if (ms == Int.MAX_VALUE) getString(R.string.cfg_nunca) else getString(R.string.cfg_min, ms / 60_000)
    lateinit var linhaDescanso: LinhaCfg
    linhaDescanso = linha(getString(R.string.cl_protetor), getString(R.string.cl_protetor_det),
        valor = rotuloTempo(PrivilegioDO.tempoDescanso(this))) {
        val atual = PrivilegioDO.tempoDescanso(this)
        // Próxima opção depois da atual; se o valor atual não estiver na lista (mudado por fora), começa da primeira.
        val proximo = opcoes[(opcoes.indexOf(atual) + 1) % opcoes.size]
        if (PrivilegioDO.definirTempoDescanso(this, proximo)) linhaDescanso.valor(rotuloTempo(proximo))
        else linhaDescanso.detalhe(getString(R.string.cfg_nao_gravou_do))
    }
    c.addView(linhaDescanso, lp())
    // Home que vai escurecendo (Paulo, 28/11/2026) ou o descanso de tela de antes. OK alterna e grava na hora.
    fun rotuloModo(dim: Boolean) = getString(if (dim) R.string.sh_modo_escurecer else R.string.sh_modo_descanso)
    lateinit var linhaModo: LinhaCfg
    linhaModo = linha(getString(R.string.sh_modo), getString(R.string.sh_modo_det),
        valor = rotuloModo(br.paulo.tvlauncher.home.HomeDimmer.on(this))) {
        val novo = !br.paulo.tvlauncher.home.HomeDimmer.on(this)
        br.paulo.tvlauncher.home.HomeDimmer.set(this, novo); linhaModo.valor(rotuloModo(novo))
    }
    c.addView(linhaModo, lp())
    // Home que adormece (SleepingHome, 21/11/2026): a faixa de baixo roda sozinha (15 s, 30 s, 1 min ou desligado) e o
    // vidro atrás dela é opcional. Substituem as escolhas do protetor antigo (relógios, widgets, 14 liga/desliga).
    fun rotuloRodar(sg: Int) = when (sg) { 0 -> getString(R.string.sh_rodar_desl); 60 -> getString(R.string.sh_rodar_min); else -> getString(R.string.sh_rodar_s, sg) }
    lateinit var linhaRodar: LinhaCfg
    linhaRodar = linha(getString(R.string.sh_rodar), getString(R.string.sh_rodar_det), valor = rotuloRodar(SleepingHome.rotateSeconds(this))) {
        val novo = SleepingHome.nextRotate(SleepingHome.rotateSeconds(this))
        SleepingHome.setRotate(this, novo); linhaRodar.valor(rotuloRodar(novo))
    }
    c.addView(linhaRodar, lp())
    // Fundo do descanso (Paulo, 22/11/2026: "deixar o user fazer o que ele quiser"): o da home (padrão), outro tema só
    // no descanso, uma foto/GIF/vídeo só do descanso, ou fotos e vídeos passando (painel, pasta da rede, pastas da TV).
    fun rotuloFundo(v: String) = when (v) {
        SleepingHome.BG_HOME -> getString(R.string.sh_fundo_home)
        SleepingHome.BG_PHOTOS -> getString(R.string.sh_fundo_fotos)
        SleepingHome.BG_FILE -> SleepingHome.file(this)?.name ?: getString(R.string.sh_fundo_arquivo)
        else -> runCatching { br.paulo.tvlauncher.settings.Tema.valueOf(v).nome }.getOrDefault(v)
    }
    lateinit var linhaFundo: LinhaCfg
    linhaFundo = linha(getString(R.string.sh_fundo), getString(R.string.sh_fundo_det), valor = rotuloFundo(SleepingHome.background(this))) {
        val opcoes = SleepingHome.backgroundOptions(this)
        val nomes = opcoes.map { if (it == SleepingHome.BG_FILE) getString(R.string.sh_fundo_arquivo) else rotuloFundo(it) }
        Estilo.lista(this, getString(R.string.sh_fundo), nomes, marcadas = listOf(opcoes.indexOf(SleepingHome.background(this)))) { i ->
            val escolha = opcoes.getOrNull(i) ?: return@lista
            if (escolha != SleepingHome.BG_FILE) { SleepingHome.setBackground(this, escolha); linhaFundo.valor(rotuloFundo(escolha)); return@lista }
            // Um arquivo só do descanso: as mesmas pastas do "Meu fundo" (fotos, GIFs e vídeos).
            trabalho.execute {
                val arquivos = br.paulo.tvlauncher.home.FundoMeuDados.candidatos()
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (arquivos.isEmpty()) { aviso(getString(R.string.fm_vazio)); return@runOnUiThread }
                    val repetidos = arquivos.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
                    val nomesArq = arquivos.map { f -> if (f.name in repetidos) "${f.parentFile?.name ?: "?"}/${f.name}" else f.name }
                    Estilo.lista(this, getString(R.string.sh_fundo_arquivo), nomesArq,
                        marcadas = listOf(arquivos.indexOfFirst { it == SleepingHome.file(this) })) { k ->
                        val f = arquivos.getOrNull(k) ?: return@lista
                        SleepingHome.setFile(this, f); SleepingHome.setBackground(this, SleepingHome.BG_FILE)
                        linhaFundo.valor(rotuloFundo(SleepingHome.BG_FILE))
                    }
                }
            }
        }
    }
    c.addView(linhaFundo, lp())
    lateinit var linhaVidro: LinhaCfg
    linhaVidro = linha(getString(R.string.sh_vidro), getString(R.string.sh_vidro_det), chave = SleepingHome.glass(this)) {
        SleepingHome.setGlass(this, !SleepingHome.glass(this)); linhaVidro.ligado(SleepingHome.glass(this))
    }
    c.addView(linhaVidro, lp())
    // Jeito dos widgets do descanso (25/11/2026): a hora (7 jeitos), o que passa embaixo e o canto (SleepingLook).
    fun linhaLook(titulo: Int, det: Int, chave: String, nomes: List<Int>, atual: () -> Int, valores: List<String>) {
        lateinit var l: LinhaCfg
        l = linha(getString(titulo), getString(det), valor = getString(nomes[atual()])) {
            Estilo.lista(this, getString(titulo), nomes.map { getString(it) }, marcadas = listOf(atual())) { i ->
                val v = valores.getOrNull(i) ?: return@lista
                SleepingLook.set(this, chave, v); l.valor(getString(nomes[i]))
            }
        }
        c.addView(l, lp())
    }
    linhaLook(R.string.slk_hora, R.string.slk_hora_det, SleepingLook.KEY_CLOCK, SleepingLookNomes.CLOCK,
        { SleepingLook.clock(this).ordinal }, SleepingLook.Clock.entries.map { it.name })
    linhaLook(R.string.slk_cartao, R.string.slk_cartao_det, SleepingLook.KEY_CARD, SleepingLookNomes.CARD,
        { SleepingLook.card(this).ordinal }, SleepingLook.Card.entries.map { it.name })
    linhaLook(R.string.slk_lugar, R.string.slk_lugar_det, SleepingLook.KEY_PLACE, SleepingLookNomes.PLACE,
        { SleepingLook.place(this).ordinal }, SleepingLook.Place.entries.map { it.name })
    // (11/11/2026) Saiu a linha "Estilo do protetor": o protetor é um só (o da Galeria) e o TEMA decide o fundo
    // (pintura na Galeria, wallpaper escuro no Escuro). O "clássico" escolhido por engano deixava o Escuro diferente.
    // Desligar sozinha (AutoDesligar): depois de X min sem ninguém apertar o controle, avisa por 60 s e apaga a TV.
    fun rotuloDesligar(m: Int) = if (m == 0) getString(R.string.cfg_nunca) else if (m % 60 == 0) "${m / 60} h" else "$m min"
    lateinit var linhaDesligar: LinhaCfg
    linhaDesligar = linha(getString(R.string.cl_desligar), getString(R.string.cl_desligar_det),
        valor = rotuloDesligar(AutoDesligar.minutos(this))) {
        val o = AutoDesligar.OPCOES
        val proximo = o[(o.indexOf(AutoDesligar.minutos(this)) + 1) % o.size]
        AutoDesligar.definir(this, proximo)
        linhaDesligar.valor(rotuloDesligar(proximo))
    }
    c.addView(linhaDesligar, lp())
    linhasAoLigar(c)   // "Ao ligar a TV" (StartupApp): o que abre quando a TV acende
    linhaQr(c, DestinoPainel.FOTOS, R.string.qrd_fotos, R.string.qrd_fotos_det)
    linhaQr(c, DestinoPainel.MURAL, R.string.qrd_mural, R.string.qrd_mural_det)
    extrasDaAba(c, ExtrasAbas.Aba.ENERGIA)
}
