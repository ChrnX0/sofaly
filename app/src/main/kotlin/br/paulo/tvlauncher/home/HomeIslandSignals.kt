package br.paulo.tvlauncher.home

import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.widget.LinearLayout
import android.view.View
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.player.Gravacoes
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.home.HomeConstants.ILHA_VERMELHO
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.Agenda
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.family.ModoVisita

/**
 * Os sinais da Ilha (refatoração G, 14/12/2026): o que ela lê fora da thread da tela (lembrete, agenda, céu, Sofy, recado,
 * resumo e os indicadores de gravação, não perturbe, visita e fone) e o trilho que desenha esses indicadores. A montagem
 * da pílula fica em HomeIsland.kt e a fila de cada quadro em HomeIslandUpdate.kt.
 */

private const val WRAP = android.view.ViewGroup.LayoutParams.WRAP_CONTENT

/** Cinza claro dos ícones do trilho quando o tema não pinta o ícone (era o mesmo literal escrito três vezes). */
private const val ILHA_TRILHO_CINZA = 0xFFD9D5CF.toInt()

/** Fora da thread da tela: o que a Ilha lê de banco/agenda/sistema. Modo visita fecha a agenda (como no "Bom dia") e o resumo de uso. */
internal fun MainActivity.lerFontesIlha() {
    val agora = System.currentTimeMillis()
    val hm = android.text.format.DateFormat.getTimeFormat(this)
    ilha.lembrete = runCatching {
        LembretesTv.listar(this).filter { it.inicio + BarraIlha.LEMBRETE_ATRASO_MS > agora }.minByOrNull { it.inicio }
            ?.let { "${it.titulo} · ${hm.format(java.util.Date(it.inicio))}" to it.inicio }
    }.getOrNull()
    val visita = runCatching { ModoVisita.ativo(this) }.getOrDefault(false)
    ilha.agenda = if (visita) null else runCatching {
        Agenda.eventosDaTv(this, agora - BarraIlha.AGENDA_ATRASO_MS, agora + BarraIlha.AGENDA_JANELA_MS)
            .filter { !it.diaInteiro && it.inicio + BarraIlha.AGENDA_ATRASO_MS > agora }.minByOrNull { it.inicio }
            ?.let { "${it.titulo} · ${hm.format(java.util.Date(it.inicio))}" to it.inicio }
    }.getOrNull()
    // Céu da noite: só evento de verdade, visível daqui, com céu limpo; a pílula entra 3 h antes e sai no fim.
    ilha.ceu = runCatching {
        br.paulo.tvlauncher.weather.NightSkyTv.semEsperar(this, agora)?.takeIf { br.paulo.tvlauncher.weather.NightSky.naIlha(it, agora) }
            ?.let { br.paulo.tvlauncher.weather.NightSkyTv.textoIlha(this, it) to it.kind }
    }.getOrNull()
    // A Sofy (24/11/2026): o recado dela para a home e, de manhã, o que ela viu e fez de madrugada.
    ilha.sofy = runCatching { br.paulo.tvlauncher.observer.SofyTv.islandLine(this) }.getOrNull()
    ilha.sofyManha = runCatching { br.paulo.tvlauncher.observer.SofyTv.morningLine(this) }.getOrNull()
    // Recado da família não lido (Brainstorm item 10): fica na Ilha até alguém marcar como lido no painel rápido.
    ilha.recado = runCatching {
        br.paulo.tvlauncher.family.Mural.linhaIlha(br.paulo.tvlauncher.family.Mural.visiveis(this),
            { getString(R.string.mur_ilha_um, it) }, { n, u -> getString(R.string.mur_ilha_varios, n, u) })
    }.getOrNull()
    // Retrospectiva da semana (caça 03/12/2026): a mesma linha do descanso, fora da thread da tela. "Sua TV no ano" fica
    // só no descanso (idle), não na HOME ativa; no modo visita, nada (SleepingIsland.resumo).
    ilha.resumo = runCatching { br.paulo.tvlauncher.screensaver.SleepingIsland.resumo(this, agora) }.getOrNull()
    val ind = HashSet<BarraIlha.Indicador>()
    if (runCatching { Gravacoes.resumoParaHome(this) }.getOrNull() != null) ind += BarraIlha.Indicador.GRAVANDO   // grava no ":player"
    if (runCatching { NaoPerturbeTv.motivoAgora(this) }.getOrNull() != null) ind += BarraIlha.Indicador.NAO_PERTURBE
    if (visita) ind += BarraIlha.Indicador.VISITA
    if (foneLigado()) ind += BarraIlha.Indicador.FONE
    ilha.indicadores = ind
}

/** Fone com fio, Bluetooth (A2DP/BLE) ou aparelho auditivo como saída de som agora. */
internal fun MainActivity.foneLigado(): Boolean = runCatching {
    val am = getSystemService(android.media.AudioManager::class.java) ?: return false
    val fones = setOf(android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
        android.media.AudioDeviceInfo.TYPE_HEARING_AID)
    am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any { it.type in fones }
}.getOrDefault(false)

/** Desenha no trilho da pílula os indicadores da vez (gravando, não perturbe, visita, fone) e o "+N" dos que não couberam. */
internal fun MainActivity.pintarTrilho(t: BarraIlha.Trilho) {
    val box = ilha.trilho ?: return
    if (t == ilha.trilhoMostrado) return
    ilha.trilhoMostrado = t
    box.removeAllViews()
    for (i in t.mostrar) {
        val ic: Drawable = when (i) {
            BarraIlha.Indicador.GRAVANDO -> IconeLinha(IconeLinha.Tipo.GRAVAR, corDada = ILHA_VERMELHO)
            BarraIlha.Indicador.NAO_PERTURBE -> IconeLinha(IconeLinha.Tipo.LUA, fracaoLua = 0.22, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.LUA, ILHA_TRILHO_CINZA))
            BarraIlha.Indicador.VISITA -> IconeLinha(IconeLinha.Tipo.PESSOA, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.PESSOA, ILHA_TRILHO_CINZA))
            BarraIlha.Indicador.FONE -> IconeLinha(IconeLinha.Tipo.FONE, corDada = IconeLinha.corDoTema(IconeLinha.Tipo.FONE, ILHA_TRILHO_CINZA))
        }
        box.addView(ImageView(this).apply { setImageDrawable(ic) }, LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginStart = dp(6) })
    }
    if (t.resto > 0) box.addView(texto(Estilo.Leitura.DICA, textoClaro, fonteUi).apply { text = "+${t.resto}"; includeFontPadding = false },
        LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(6) })
    box.visibility = if (t.mostrar.isEmpty()) View.GONE else View.VISIBLE
}
