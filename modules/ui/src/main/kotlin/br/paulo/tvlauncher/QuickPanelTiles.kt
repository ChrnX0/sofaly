package br.paulo.tvlauncher

import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.InputDevice
import br.paulo.tvlauncher.alarm.Desligamento
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.network.Rede
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.FiltroNoturno
import br.paulo.tvlauncher.settings.SettingsHost
import java.util.Date

// O estado de cada tile do painel rápido (Wi-Fi, Bluetooth, timer, despertador, filtro, visita, som) e o tile que liga o
// protetor. Saiu de PainelRapidoActivity.kt (refatoração G, fase 5) sem mudar nada do que faz.

internal fun PainelRapidoActivity.mostrarRede(r: Rede.Resultado?) {
    when {
        r == null -> {}
        !r.conectado -> { tWifi.ligado = false; tWifi.nome("Wi-Fi"); tWifi.detalhe(getString(R.string.pp_conectar)) }
        else -> {
            tWifi.ligado = true
            tWifi.nome(r.nome)
            val sinal = getString(when (r.nivel) { 0 -> R.string.pr_sinal_bom; 1 -> R.string.pr_sinal_medio; else -> R.string.pr_sinal_fraco })
            tWifi.detalhe(sinal)   // "Sinal bom", não "433 Mbps" (jargão; crítica de design 19/11/2026)
        }
    }
}

/**
 * Bluetooth sem pedir permissão de Bluetooth: o que está conectado aparece como aparelho de entrada (o controle) ou
 * como saída de som (fone, caixa). Na Sala (dumpsys input, 11/11/2026) só o "Chromecast Remote" (bus 0x0005, Bluetooth)
 * é externo; os de fábrica (vad_keypad, gpio_keypad, cec_input, input_btrcu) não são. O virtual-remote também é
 * externo, por isso o filtro pelo nome. Filtrar por fabricante contava 5.
 */
internal fun PainelRapidoActivity.mostrarBluetooth() {
    val audio = try {
        getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
        }?.productName?.toString()
    } catch (_: Exception) { null }
    val controles = try {
        InputDevice.getDeviceIds().toList().mapNotNull { id -> InputDevice.getDevice(id) }
            .filter { it.isExternal && !it.isVirtual && !it.name.startsWith("virtual", ignoreCase = true) }
    } catch (_: Exception) { emptyList() }
    // O controle aparece com o nome de fábrica ("Chromecast Remote"), que não cabe no tile: vira "Controle".
    val nomes = listOfNotNull(audio) + controles.map {
        if (it.name.contains("remote", ignoreCase = true)) getString(R.string.pr_bt_controle) else it.name
    }
    tBluetooth.ligado = nomes.isNotEmpty()
    tBluetooth.detalhe(when {
        nomes.isEmpty() -> ""
        nomes.size == 1 -> nomes[0]
        else -> getString(R.string.pr_bt_conectados, nomes.size)
    })
}

/** Timer de suspensão (Desligamento.kt): cada OK passa para a próxima opção (15, 30, 60, 90, 120 min, desligado). */
internal fun PainelRapidoActivity.trocarTimer() {
    // O que falta (arredondado para cima) só serve de base para um timer marcado antes de guardarmos o escolhido.
    val faltam = Desligamento.marcado(this)?.let { ((it - System.currentTimeMillis() + 59_999) / 60_000).toInt() }
    val proximo = PainelRapidoActivity.proximoTimer(Desligamento.escolhido(this), faltam)
    if (proximo == null) Desligamento.cancelar(this) else Desligamento.agendar(this, proximo)
    mostrarTimer()
}

internal fun PainelRapidoActivity.mostrarTimer() {
    val em = Desligamento.marcado(this)
    tTimer.ligado = em != null
    tTimer.detalhe(if (em == null) "" else getString(R.string.pr_timer_as, DateFormat.getTimeFormat(this).format(Date(em))))
}

/** O próximo alarme do despertador: "Amanhã, 6:30", "Hoje, 22:00" ou "qua., 6:30". */
internal fun PainelRapidoActivity.mostrarDespertador() {
    val p = try { Despertador.proximo(this) } catch (_: Exception) { null }
    tDespertador.ligado = p != null
    tDespertador.detalhe(p?.let { (_, em) ->
        val hora = DateFormat.getTimeFormat(this).format(Date(em))
        val dia = when {
            DateUtils.isToday(em) -> getString(R.string.pr_hoje)
            DateUtils.isToday(em - DateUtils.DAY_IN_MILLIS) -> getString(R.string.pr_amanha)
            else -> DateFormat.format("EEE", Date(em)).toString()
        }
        "$dia $hora"
    } ?: "")
}

/** Filtro noturno (ideia 42): ligado = a chave; o detalhe diz o horário em que ele age. */
internal fun PainelRapidoActivity.mostrarFiltro() {
    val ligado = Extras.ligado(this, Extras.Chave.FILTRO_NOTURNO)
    tFiltro.ligado = ligado
    tFiltro.detalhe(if (!ligado) "" else TimeText.minuteOfDay(FiltroNoturno.inicio(this)) +
        "–" + TimeText.minuteOfDay(FiltroNoturno.fim(this)))
}

internal fun PainelRapidoActivity.mostrarVisita() {
    val ativo = ModoVisita.ativo(this)
    tVisita.ligado = ativo
    tVisita.detalhe(if (ativo) getString(R.string.pr_ligado) else "")
}

/** A saída de som em uso: fone/caixa Bluetooth, receiver pelo HDMI ARC, ou a própria TV pelo HDMI. */
internal fun PainelRapidoActivity.mostrarAudio() {
    val am = getSystemService(AudioManager::class.java) ?: return
    val saidas = try { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() } catch (_: Exception) { return }
    val bt = saidas.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
        it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
    // Só diz algo quando o som sai por um lugar diferente do normal (fone ou caixa Bluetooth, receiver pelo ARC).
    tAudio.ligado = bt != null
    tAudio.detalhe(when {
        bt != null -> bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        saidas.any { it.type == AudioDeviceInfo.TYPE_HDMI_ARC || it.type == AudioDeviceInfo.TYPE_HDMI_EARC } -> getString(R.string.pr_audio_arc)
        else -> ""
    })
}

/**
 * Liga o protetor de tela agora (o nosso, ProtetorTela). App comum não tem API para isso; o shell próprio tem a
 * permissão WRITE_DREAM_STATE e chama IDreamManager.dream() direto (`service call dreams 1`: dream() é a 1ª função
 * da interface do Android 10 ao 14). O `cmd dreams start-dreaming` NÃO serve: exige root (medido na Sala, 11/11/2026,
 * "Must be root to call Dream shell commands") e o painel fechava sem ligar nada.
 *
 * Sem shell, ou se a chamada não respondeu: abre o aviso "Acesso remoto parado" com o botão Parear de novo
 * (SaudeAvisoActivity). Antes abria Settings.ACTION_DREAM_SETTINGS, que NÃO existe no Google TV ("No activity
 * found", Sala 25/11/2026): com o shell fora, o clique não fazia nada e não dizia nada.
 */
internal fun PainelRapidoActivity.ligarProtetor() {
    val app = applicationContext
    finish()
    // Com a home que escurece (o padrão), o descanso é o da HOME (ilha + papel de parede escurecendo): vai para ela.
    if (SettingsHost.homeDims(app)) {
        runCatching { startActivity(TvScreens.intent(app, TvScreens.MAIN).putExtra(TvScreens.MAIN_EXTRA_REST, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return
    }
    // Ação sem efeito (Sofy, 25/11/2026): em 6 s o protetor tem que estar na tela; se não, ela vai atrás do shell.
    br.paulo.tvlauncher.observer.SofyRepairTv.expect(app, "tile:screensaver", setOf(br.paulo.tvlauncher.observer.SofyRepair.Need.SHELL), 6_000) { TvScreensaver.isOpen() }
    Fundo.rodar {
        val r = PainelRapidoActivity.shell(app, "service call dreams 1", 10_000)
        if (!PainelRapidoActivity.chamadaRespondeu(r)) ui.post { avisarSemShell(app) }
    }
}

/** Tile que precisa do shell e ele está fora: diz isso e oferece parear de novo, em vez de não fazer nada. */
internal fun PainelRapidoActivity.avisarSemShell(app: android.content.Context) {
    val ctx: android.content.Context = TvAccessibility.service ?: app   // abre tela vindo de segundo plano
    try {
        ctx.startActivity(TvScreens.intent(ctx, TvScreens.HEALTH_WARNING).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(TvScreens.HEALTH_WARNING_EXTRA_SHELL, true)
            .putExtra(TvScreens.HEALTH_WARNING_EXTRA_MINUTES, br.paulo.tvlauncher.privilege.SaudeAcesso.minutosForaShell(app)))
    } catch (e: Exception) { android.util.Log.w("TvLauncher.Painel", "sem shell e sem aviso: ${e.safeSummary()}") }
}
