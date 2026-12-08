package br.paulo.tvlauncher

import android.app.Activity
import android.os.Bundle
import br.paulo.tvlauncher.player.ListTerms
import br.paulo.tvlauncher.resources.R

/**
 * Termos antes de cadastrar uma lista de canais (Play completa, 07/12/2026): o Sofaly é só o player, a pessoa traz as
 * listas e responde por elas. O foco começa em "Agora não"; "Concordo" guarda o aceite ([ListTerms]) e fecha, e a pessoa
 * volta à tela de contas para cadastrar.
 */
class ListasTermosActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val concordo = Estilo.botao(this, getString(R.string.listas_termos_sim)).apply {
            setOnClickListener { ListTerms.remember(this@ListasTermosActivity); finish() }
        }
        val agoraNao = Estilo.botao(this, getString(R.string.listas_termos_nao)).apply { setOnClickListener { finish() } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.listas_termos_titulo), getString(R.string.listas_termos_texto) + "\n\n" + getString(R.string.listas_termos_denuncia, BuildConfig.SUPORTE_EMAIL),
            listOf(agoraNao, concordo), larguraDp = 720))
        agoraNao.requestFocus()
    }
}
