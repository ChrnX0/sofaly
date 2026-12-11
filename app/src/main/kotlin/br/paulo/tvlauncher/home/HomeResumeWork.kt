package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ComunidadeApps
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.LauncherApp
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.avatarDaBolinha
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.backup.StorageMode
import br.paulo.tvlauncher.mostrarAviso
import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.observer.ColdOpenDefer
import br.paulo.tvlauncher.privilege.Privilegio
import br.paulo.tvlauncher.resources.R

// O que a HOME refaz a cada volta à frente, tirado do corpo do onResume (refatoração G, 08/12/2026). O onResume chama
// cada parte no mesmo ponto de antes: a ordem das chamadas não mudou.

/** Pen drive com apps tirado e memória quase cheia: os avisos da volta à HOME. */
internal fun MainActivity.avisosDoArmazenamento() {
    // Pen drive com apps foi tirado (AppStorage): diz quais sumiram até ele voltar.
    AppStorage.ausentes(this).takeIf { it.isNotEmpty() }?.let { f ->
        mostrarAviso(getString(R.string.st_sumiram, f.joinToString(", ")))
    }
    // Memória quase cheia e pen drive como memória da TV: a Sofy sugere o maior app para mover (1x por dia).
    // Abertura a frio (ColdOpenDefer): a conta do armazenamento espera o 1º quadro da HOME; depois dele, na hora.
    ColdOpenDefer.later(LauncherApp.ADIAR_MS) {
        if (!isDestroyed) Fundo.rodar("StorageAdvice") {
            val s = runCatching { StorageMode.sugestao(applicationContext) }.getOrNull() ?: return@rodar
            runOnUiThread {
                if (!isDestroyed) mostrarAviso(getString(R.string.st_sugestao, s.first,
                    android.text.format.Formatter.formatShortFileSize(this, s.second)))
            }
        }
    }
}

/** Serviços do sistema, agendamentos, fichas dos apps, cópia diária e DNS: o fim do onResume. */
internal fun MainActivity.servicosAoVoltar() {
    // Abertura a frio (ColdOpenDefer, 11/12/2026): nada disto desenha a HOME (as threads da fila dos apps, da cópia e do DNS
    // disputavam a CPU com o 1º quadro neste aparelho). Espera o 1º quadro; nas voltas seguintes roda na hora, como antes.
    ColdOpenDefer.later(LauncherApp.ADIAR_MS) {
        if (isDestroyed) return@later
        Privilegio.religarAcessibilidade(this)
        Privilegio.vigiarServicoTeclas(this, "home")   // na lista mas desligado (Android 14 "crashed"): desliga e religa
        Privilegio.religarDepuracaoSemFio(this)   // o Android pode ter desligado a Depuração sem fio no reinício
        // Fora da thread da tela (13/11/2026): a foto da conta (AccountManager + arquivos) e os agendamentos do despertador
        // e das rotinas (AlarmManager, PendingIntent) eram 5 a 7 chamadas ao sistema a cada volta à HOME, na mesma thread
        // que atende o controle. A filaApps é uma thread só, então os agendamentos continuam um depois do outro.
        filaApps.execute {
            val foto = runCatching { avatarDaBolinha() }.getOrNull()   // a conta ativa ou uma foto pode ter mudado
            if (foto != null) ui.post { if (!isDestroyed) fotoPerfil.setImageBitmap(foto) }
            runCatching { Despertador.agendar(this) }   // garante o proximo alarme agendado
            runCatching { Rotinas.agendar(this) }       // idem para as rotinas por horário
            if (HomeConstants.fichasHome == null || catsFicha == null) {   // frase do destaque dos apps (ideia 13): fora da tela
                val json = runCatching { ComunidadeApps.fichasJuntas(this) }.getOrNull()   // ideia 70: APK + comunidade
                HomeConstants.fichasHome = runCatching { FrasesApps.ler(json ?: "{}") }.getOrDefault(emptyMap())
                catsFicha = AppShelf.sheetCategories(json)   // AppShelf (20/11/2026): categoria da Play pela ficha
            }
            // O menu do segurar OK (HomeAllApps.menuAppCruz) pergunta o risco do app na thread da tela: a tabela das
            // fichas (disco + JSON, uma vez por processo) já fica lida aqui.
            runCatching { br.paulo.tvlauncher.panel.PainelFicha.aquecer(this) }
            ComunidadeApps.talvezAtualizar(this)   // ideia 70: no máximo 1x por semana, numa thread
        }
        BackupAutomatico.talvezGravar(this)   // cópia diária das configurações (numa thread; no máximo 1x por dia)
        // DNS fixo que parou de responder deixa a TV "sem internet": confere ao voltar à HOME (fora da thread; só testa
        // a rede de verdade se o modo é fixo E a rede perdeu a validação — no caso normal custa quase nada).
        rede.execute { Dns.voltarAoAutomaticoSeQuebrado(this) }
    }
}
