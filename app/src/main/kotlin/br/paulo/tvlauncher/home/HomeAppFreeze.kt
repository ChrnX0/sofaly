package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.observer.beforeFreeze
import br.paulo.tvlauncher.observer.startTrial
import br.paulo.tvlauncher.mostrarAviso
import br.paulo.tvlauncher.nomeDe
import android.util.Log
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.panel.AppFailureReason
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.preencherApps

/** Congelar pela tela "Todos os apps": quem pode congelar, o PIN do dono, congelar, descongelar e abrir, e congelar de
 *  novo na volta à HOME. Saiu de HomeAllApps.kt em 08/12/2026 sem mudar nada. */

internal fun MainActivity.podeCongelar() = PlayPolicy.mayFreeze(BuildConfig.PLAY, TvOwner.isOwner(this))

/** PIN do painel quando existe um (o mesmo que administra a TV; o das crianças não vale). Sem PIN, segue direto. */
internal fun MainActivity.comPinDoDono(titulo: String, acao: () -> Unit) {
    if (!PainelArmazem.temPin(this)) { acao(); return }
    PinTv.pedir(this, titulo, familia = false) { certo ->
        if (certo) acao() else AvisoTv.rapido(this, titulo, getString(R.string.trava_home_errado), 4)
    }
}

/** Congela pela tela: PIN se a ficha não diz "seguro"; o Observador guarda as conferências de antes e confere em 10 min. */
internal fun MainActivity.congelarTodos(p: String) {
    val nome = nomeDe(p)
    Fundo.rodar("TodosRisco") {
        val risco = PainelApps.risco(this, p) ?: "sem informação"
        ui.post {
            if (isDestroyed) return@post
            val fazer: () -> Unit = {
                mostrarAviso(getString(R.string.aa_freezing, nome))
                Fundo.rodar("Congelar") {
                    val antes = runCatching { ObserverTv.beforeFreeze(this) }.getOrNull()
                    val motivo = PainelApps.ocultar(this, p, true)
                    if (motivo == null && antes != null) runCatching { ObserverTv.startTrial(this, p, antes) }
                    Log.i("TvLauncher.Apps", "congelar $p pela tela Todos os apps => ${motivo ?: "ok"}")
                    ui.post {
                        if (isDestroyed) return@post
                        mostrarAviso(if (motivo == null) getString(R.string.aa_frozen_done, nome) else getString(R.string.aa_freeze_failed, nome, AppFailureReason.onTv(this, motivo)))
                        preencherApps(); lerDadosTodos(null)
                    }
                }
            }
            MenuApp.congelarComPinSeArriscado(risco, { seguir -> comPinDoDono(getString(R.string.aa_freeze), seguir) }, fazer)
        }
    }
}

/** Congelado: descongela (com o PIN do dono, como no painel) e abre; pode pedir para congelar de novo na volta. */
internal fun MainActivity.abrirCongelado(card: AllAppsScreen.Card) {
    // Versão da Play (PlayPolicy.Power.FREEZE_APPS): descongelar vale; "congelar de novo ao voltar" não existe lá.
    val opcoes = listOfNotNull<CharSequence>(getString(R.string.aa_unfreeze_open), getString(R.string.aa_unfreeze_refreeze).takeIf { podeCongelar() })
    menuAberto = Estilo.lista(this, card.name, opcoes) { i ->
        comPinDoDono(getString(R.string.aa_unfreeze_open)) {
            mostrarAviso(getString(R.string.aa_unfreezing, card.name))
            Fundo.rodar("Descongelar") {
                val motivo = PainelApps.ocultar(this, card.pkg, false)
                Log.i("TvLauncher.Apps", "descongelar ${card.pkg} pela tela Todos os apps => ${motivo ?: "ok"}")
                ui.post {
                    if (isDestroyed) return@post
                    if (motivo != null) { mostrarAviso(getString(R.string.aa_unfreeze_failed, card.name, AppFailureReason.onTv(this, motivo))); return@post }
                    val marcados = prefsApps().getStringSet("recongelar", null).orEmpty()
                    prefsApps().edit().putStringSet("recongelar", if (i == 1) marcados + card.pkg else marcados - card.pkg).apply()
                    preencherApps(); lerDadosTodos(card.pkg)
                    abrir(card.pkg)
                }
            }
        }
    }
}

/** Volta à HOME: congela de novo o que foi aberto com "congelar de novo ao voltar" (com a prova do Observador). */
internal fun MainActivity.recongelarPendentes() {
    // Nada marcado (quase sempre): volta antes de perguntar ao sistema se somos o dono (getDeviceOwnerComponent a cada
    // volta à HOME, atrace da Sala, 09/12/2026).
    val pendentes = prefsApps().getStringSet("recongelar", null).orEmpty()
    if (pendentes.isEmpty()) return
    prefsApps().edit().remove("recongelar").apply()
    // Versão da Play: nada de congelar de novo (também o que ficou marcado antes de virar a versão da Play).
    if (!podeCongelar()) return
    Fundo.rodar("Recongelar") {
        val falharam = pendentes.filter { p ->
            val antes = runCatching { ObserverTv.beforeFreeze(this) }.getOrNull()
            val motivo = PainelApps.ocultar(this, p, true)
            if (motivo == null && antes != null) runCatching { ObserverTv.startTrial(this, p, antes) }
            Log.i("TvLauncher.Apps", "congelar de novo $p na volta => ${motivo ?: "ok"}")
            motivo != null
        }
        // Sem dono quem congela é o shell, que pode ainda não ter conectado: antes o pedido era esquecido e o app ficava solto.
        val sobra = MenuApp.aindaPorCongelar(falharam, TvOwner.isOwner(this)) { p -> runCatching { packageManager.getPackageInfo(p, 0) }.isSuccess }
        // Na thread da tela, como as outras mudanças desta lista (e mesmo com a HOME já fechada).
        if (sobra.isNotEmpty()) ui.post { prefsApps().edit().putStringSet("recongelar", prefsApps().getStringSet("recongelar", null).orEmpty() + sobra).apply() }
        ui.post { if (!isDestroyed) { preencherApps(); if (todosAbertos) lerDadosTodos(null) } }
    }
}
