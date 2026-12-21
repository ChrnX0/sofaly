package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.player.SessaoJunto

/**
 * Cartões da Sessão junto no processo principal: o convite recebido ("Sala chama para assistir X junto · Entrar /
 * Agora não"). Também guarda a lista de TVs para o player (ele não tem a do túnel): ver [JuntoTvsProvider].
 */
class SessaoJuntoActivity : Activity() {
    companion object {
        const val EXTRA_MODO = "modo"
        const val MODO_CONVITE = "convite"
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        val c = SessaoJunto.convitePendente() ?: run { finish(); return }
        val nome = EntreTvs.nome(this, c.de)
        val canal = JuntoRegras.tipoDaChave(c.chave) == JuntoRegras.Tipo.CANAL
        val agoraNao = Estilo.botao(this, getString(R.string.junto_agora_nao), primario = false).apply {
            setOnClickListener { SessaoJunto.recusar(); finish() }
        }
        val entrar = Estilo.botao(this, getString(R.string.junto_entrar)).apply {
            setOnClickListener {
                SessaoJunto.aceitar(this@SessaoJuntoActivity)
                // Canal: abre a TV ao vivo; ela procura o canal pelo nome (o id muda de lista para lista).
                if (canal) try {
                    startActivity(Intent(this@SessaoJuntoActivity, PlayerActivity::class.java))
                } catch (_: Exception) {} // leitura opcional do convite; sem ele a tela abre vazia e pede de novo
                finish()
            }
        }
        val texto = getString(if (canal) R.string.junto_convite_canal else R.string.junto_convite_texto, c.titulo)
        setContentView(Estilo.dialogo(this, null, getString(R.string.junto_convite_titulo, nome), texto, listOf(agoraNao, entrar), larguraDp = 760))
        entrar.post { entrar.requestFocus() }
    }
}
