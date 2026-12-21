package br.paulo.tvlauncher

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import br.paulo.tvlauncher.resources.R

/**
 * Abre uma tela a pedido de quem tocou num item e, se o Android recusar, AVISA em vez de não fazer nada.
 * Por quê: os itens da busca única faziam `try { startActivity(...) } catch (_: Exception) {}`; a tela não abria e a
 * pessoa ficava sem saber se tocou errado, se o app travou ou se a busca falhou. Agora ela vê "Couldn't open" (texto que
 * a Cruz já usa, traduzido) e o motivo vai para o log. [iniciar] só existe para o teste provocar a recusa.
 */
object AbrirOuAvisar {
    private const val TAG = "TvLauncher.AbrirOuAvisar"

    /** true = a tela abriu; false = o Android recusou e a pessoa foi avisada. */
    fun tela(ctx: Context, intent: Intent, iniciar: (Intent) -> Unit = { ctx.startActivity(it) }): Boolean = try {
        iniciar(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "não abriu ${intent.component?.shortClassName ?: intent.action}: ${e::class.java.simpleName}")
        Toast.makeText(ctx, R.string.cruz_nao_abriu, Toast.LENGTH_SHORT).show()
        false
    }
}
