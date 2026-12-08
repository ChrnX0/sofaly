package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.DesfazerRegras
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.aparenciaMudou
import br.paulo.tvlauncher.congelarAtras
import br.paulo.tvlauncher.descongelar

/**
 * Prévia ao vivo (painel ao lado, 25/11/2026). Com as Configurações no painel ao lado (ScreenStyle.PANEL) a HOME fica
 * pausada mas à vista. Porquê: a proposta B pede que a pessoa veja a HOME mudar enquanto mexe na aparência. Como: entre o
 * onPause e o onStop, a HOME ouve as mesmas preferências que o Desfazer vigia; se a aparência mudou (as mesmas assinaturas
 * do onResume), ela se refaz ali mesmo. Atrás de uma tela opaca o onStop chega logo e desliga o ouvinte (nada roda à toa).
 * O Ajuste fino (FineTuneActivity) tem o seu ouvinte, ligado no onCreate e solto no onDestroy.
 * Saiu da MainActivity na refatoração G (08/12/2026) com o mesmo comportamento; liga e desliga em HomePreview.kt.
 * O SharedPreferences guarda os ouvintes por referência fraca: quem os segura é este objeto, no campo tarefasPrevia.
 */
internal class HomePreviewTasks(private val a: MainActivity) {
    /** As do Desfazer e mais "extras", onde ficam as opções da barra única e os visuais prontos (só para a prévia). */
    val prefs = DesfazerRegras.PREFS_VIGIADAS + "extras"
    val tarefa = Runnable { if (a.aparencia.previaLigada && !a.isFinishing && !a.isDestroyed && a.aparenciaMudou()) { a.descongelar(); a.recriar("previa") } }
    val ouvinte = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        a.ui.removeCallbacks(tarefa); a.ui.postDelayed(tarefa, HomeConstants.PREVIA_ESPERA_MS)
    }
    val congelar = Runnable { a.congelarAtras() }

    private val refazerAjuste = Runnable { if (!a.isDestroyed && a.assinaturaDoLayout() != a.aparencia.assinaturaLayout) a.recriar("ajuste") }
    val ouvinteAjuste = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        a.window?.decorView?.let { it.removeCallbacks(refazerAjuste); it.postDelayed(refazerAjuste, 120) }
    }
}
