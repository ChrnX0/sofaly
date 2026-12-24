package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.AlertDialog
import android.text.format.Formatter
import android.util.Log
import br.paulo.tvlauncher.backup.StorageMode
import br.paulo.tvlauncher.home.AppStorage
import br.paulo.tvlauncher.home.Organizacao
import br.paulo.tvlauncher.panel.PainelPermissoes
import br.paulo.tvlauncher.panel.AppFailureReason
import br.paulo.tvlauncher.panel.PainelApps

/*
 * Ações sobre um app da HOME (desinstalar, liberar espaço, mudar de armazenamento, nome) que saíram da MainActivity
 * (Refatoração G, frente A, 02/12/2026). As views e o estado continuam na activity.
 */

/**
 * Pergunta antes de desinstalar (não tem volta: os dados do app somem junto). O foco começa no "Cancelar", para um
 * OK distraído não apagar nada. Quem desinstala é o PainelApps.desinstalar: em silêncio, pelo Device Owner, e
 * esperando o resultado de verdade do Android (fora da thread da tela, porque espera até 60 s).
 */
internal fun MainActivity.confirmarDesinstalar(pacote: String) {
    val nome = nomeDe(pacote)
    val dialogo = CaixaTv(this)
        .setTitle(getString(R.string.home_desinstalar_titulo, nome))
        .setMessage(R.string.home_desinstalar_aviso)
        .setNegativeButton(R.string.home_cancelar, null)
        .setPositiveButton(R.string.home_desinstalar) { _, _ ->
            mostrarAviso(getString(R.string.home_desinstalando, nome))
            Fundo.rodar("Desinstalar") {
                val motivo = PainelApps.desinstalar(this, pacote)
                Log.i("TvLauncher.Apps", "desinstalar $pacote pelo menu => ${motivo ?: "ok"}")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (motivo == null) {
                        Organizacao.mostrar(this, pacote)   // limpa a marca de oculto, se tinha (o app não existe mais)
                        mostrarAviso(getString(R.string.home_desinstalado, nome))
                        // Relê os apps do Android: o reorganizar() reusa a lista "instalados" da memória, e o card
                        // do app desinstalado ficava na tela até a próxima volta à HOME (visto na Sala, 05/11/2026).
                        preencherApps()
                    } else {
                        mostrarAviso(getString(R.string.home_desinstalar_falhou, nome, AppFailureReason.onTv(this, motivo)))
                    }
                }
            }
        }
        .show()
    dialogo.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
}

internal fun MainActivity.mostrarAviso(texto: String) = AvisoTv.rapido(this, "Apps", texto)

/**
 * Leva o app para o pen drive adotado ou de volta para a TV (AppStorage.kt). O Android fecha o app enquanto copia;
 * 1 GB leva ~1,5 min num pen drive comum. Dá para desfazer pelo mesmo menu, então não pede confirmação.
 */
/** RetroArch e afins: libera ler pen drives e arquivos (PainelPermissoes.liberarArquivos), pelo shell, fora da tela. */
internal fun MainActivity.liberarArquivos(pacote: String) {
    val nome = nomeDe(pacote)
    Fundo.rodar("Arquivos") {
        val motivo = PainelPermissoes.liberarArquivos(this, pacote)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            mostrarAviso(if (motivo == null) getString(R.string.home_arquivos_liberado, nome)
                else getString(R.string.home_arquivos_falhou, nome, motivoDosArquivos(this, motivo)))
        }
    }
}

/** O motivo do [PainelPermissoes.liberarArquivos] vem em português (o painel o traduz); na TV sai no idioma dela. */
internal fun motivoDosArquivos(ctx: android.content.Context, motivo: String): String =
    if ("acesso avançado" in motivo) ctx.getString(R.string.home_instalar_lugar_sem_shell) else AppFailureReason.onTv(ctx, motivo)

internal fun MainActivity.mudarArmazenamento(pacote: String, paraExterno: Boolean, confirmado: Boolean = false) {
    val nome = nomeDe(pacote)
    if (!confirmado) {
        // App grande: aviso antes (o que derrubou a Sala em 20/11/2026). Pesar o app lê o disco: fora da tela.
        Fundo.rodar("AppStorage") {
            val a = StorageMode.appMovel(this, pacote)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (a?.arriscado == true) StorageActivity.avisoGrande(this, nome, Formatter.formatShortFileSize(this, a.bytes)) {
                    mudarArmazenamento(pacote, paraExterno, confirmado = true)
                } else mudarArmazenamento(pacote, paraExterno, confirmado = true)
            }
        }
        return
    }
    mostrarAviso(getString(R.string.home_instalando_lugar, nome))
    Fundo.rodar("AppStorage") {
        val motivo = AppStorage.mover(this, pacote, paraExterno)
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            mostrarAviso(when {
                motivo == null && paraExterno -> getString(R.string.home_instalado_externo, nome)
                motivo == null -> getString(R.string.home_instalado_dispositivo, nome)
                motivo == "sem_adotado" -> getString(R.string.home_instalar_lugar_falhou, nome, getString(R.string.home_instalar_lugar_sem_pendrive))
                motivo == "shell" -> getString(R.string.home_instalar_lugar_falhou, nome, getString(R.string.home_instalar_lugar_sem_shell))
                else -> getString(R.string.home_instalar_lugar_falhou, nome, StorageActivity.textoDoMotivo(this, motivo))
            })
        }
    }
}

/** Depois de mostrar/ocultar: fecha a pasta aberta, relê tudo e leva o foco para [foco] (ou perto de onde estava). */
internal fun MainActivity.atualizarAposMudanca(foco: String?) {
    reorganizar()
}

internal fun MainActivity.nomeDe(pacote: String): String = instalados.firstOrNull { it.pacote == pacote }?.nome ?: pacote
