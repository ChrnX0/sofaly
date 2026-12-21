package br.paulo.tvlauncher

import android.app.Activity
import android.widget.LinearLayout
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras

/**
 * Atalho "Ajustar no celular" de dentro de uma tela da TV (Paulo, 15/12/2026, "TV primeiro, celular dentro").
 * Porquê: a tela inteira existe na TV (regra de 14/12: o celular é só um facilitador), mas digitar e listas longas são
 * mais fáceis no celular. Para quê: quem quiser sai da TV com o QR e o celular abre o painel já no cartão equivalente
 * ([DestinoPainel]). Como: uma linha a mais no fim da tela, com as mesmas travas do QR das Configurações
 * (painel desligado = aviso; trava de criança ligada = PIN dos pais antes).
 */
object AjustarNoCelular {

    /** A linha pronta (título "Ajustar no celular", explicação genérica), no estilo de toda lista. */
    fun linha(act: Activity, destino: DestinoPainel, tituloTela: String): LinearLayout =
        Estilo.linhaOpcao(act, act.getString(R.string.cfg_no_celular), act.getString(R.string.cfg_no_celular_det)).apply {
            setOnClickListener { abrir(act, destino, tituloTela) }
        }

    /** Mostra o QR que leva o celular ao cartão [destino] do painel. */
    fun abrir(act: Activity, destino: DestinoPainel, tituloTela: String) {
        val mostrar = {
            act.startActivity(TvScreens.intent(act, TvScreens.PANEL_QR)
                .putExtra(TvScreens.PANEL_QR_EXTRA_TARGET, destino.name)
                .putExtra(TvScreens.PANEL_QR_EXTRA_TITLE, tituloTela))
        }
        when {
            !PainelArmazem.podeLigar(act) || !PainelWeb.ligado() ->
                AvisoTv.rapido(act, tituloTela, act.getString(R.string.cl_ligue_painel))
            PainelArmazem.temPin(act) && (PlayerArmazem.parental(act).ligado ||
                Extras.ligado(act, Extras.Chave.HORA_DORMIR) || Extras.ligado(act, Extras.Chave.PIN_HOME)) ->
                PerfilCriancaTv.pedirPinPais(act, act.getString(R.string.cl_pin_painel)) { if (it) mostrar() }
            else -> mostrar()
        }
    }

    /** Mesma linha nas telas do molde de colunas: entra na seção [sec] com a explicação na coluna da direita. */
    fun naColuna(act: Activity, t: ColumnsScreen, sec: LinearLayout, destino: DestinoPainel, tituloTela: String) {
        val l = linha(act, destino, tituloTela)
        t.describe(l) { ColumnsScreen.Info(null, act.getString(R.string.cfg_no_celular), act.getString(R.string.cfg_no_celular_det)) }
        sec.addView(l, t.lpRow())
    }
}
