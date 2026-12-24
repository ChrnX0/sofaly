package br.paulo.tvlauncher

import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.family.RecadoVideo

/** Configurações › Família › Família conectada: o QR do link (para mandar aos parentes) e trocar ou desligar. */
class FamiliaConectadaActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        montar(b?.getInt(LINHA, -1) ?: -1)
    }

    /** Ligar ou trocar algo refaz a tela: o foco volta à linha em que a pessoa estava, não ao "Fechar" lá de cima. */
    private var coluna: LinearLayout? = null
    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        coluna?.let { c -> estado.putInt(LINHA, (0 until c.childCount).indexOfFirst { c.getChildAt(it).isFocused }) }
    }

    private companion object { const val LINHA = "linha" }

    private fun montar(linha: Int) {
        if (!FamiliaConectada.ligado(this)) FamiliaConectada.novoLink(this)
        val link = FamiliaConectada.link(this)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        coluna = col
        col.addView(Estilo.tituloTela(this, getString(R.string.famc_titulo)))
        col.addView(Estilo.texto(this, Estilo.Papel.CORPO, getString(if (link != null) R.string.famc_texto else R.string.famc_sem_tunel)).apply { textSize = 20f },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        // Horário de silêncio (FamiliaConectada.Regras.silencioso): dito na tela para quem manda o link saber o que esperar.
        col.addView(Estilo.texto(this, Estilo.Papel.CORPO, getString(R.string.famc_silencio)),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val pronto = Estilo.linhaOpcao(this, getString(R.string.fp_fechar)).apply { setOnClickListener { finish() } }   // era "Começar"
        col.addView(pronto, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        // Degrau 4: recado em vídeo. Opt-in de quem mora aqui (desligado de fábrica) e a lista dos que chegaram.
        col.addView(Estilo.linhaOpcao(this, getString(R.string.vid_aceitar), getString(R.string.vid_aceitar_det),
            Estilo.valor(this, getString(if (RecadoVideo.aceita(this)) R.string.rec_ligado else R.string.rec_desligado), seta = false)).apply {
            setOnClickListener {
                val a = this@FamiliaConectadaActivity
                if (!RecadoVideo.aceita(a) && !PlanosTv.pedir(a, Planos.Recurso.RECADO_VIDEO)) return@setOnClickListener   // ligar: Pro
                RecadoVideo.definirAceita(a, !RecadoVideo.aceita(a)); recreateOnce()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // A lista dos vídeos olha a pasta no disco (getExternalFilesDir + um isFile por vídeo): no fundo, e a linha entra
        // no lugar dela quando a conta chega (caça de ANR, TodaTelaSoltaTest 09/12/2026; antes eram duas leituras no onCreate).
        val vagaVideos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(vagaVideos, LinearLayout.LayoutParams(-1, -2))
        val app = applicationContext
        Fundo.rodar("famc-videos") {
            val n = RecadoVideo.lista(app).size
            if (n > 0) runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                vagaVideos.addView(Estilo.linhaOpcao(this, getString(R.string.vid_lista), getString(R.string.vid_quantos, n)).apply {
                    setOnClickListener { startActivity(android.content.Intent(this@FamiliaConectadaActivity, RecadoVideoActivity::class.java)) }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
        }
        // Degrau 4: as TVs da mesma conta conversam (Sessão junto, Continuar em outra TV). Opt-in, desligado de fábrica.
        col.addView(Estilo.linhaOpcao(this, getString(R.string.junto_tvs), getString(R.string.junto_tvs_det),
            Estilo.valor(this, getString(if (EntreTvs.ligado(this)) R.string.rec_ligado else R.string.rec_desligado), seta = false)).apply {
            setOnClickListener {
                val a = this@FamiliaConectadaActivity
                // Ligar as TVs da família pede ao menos o Pro (Continuar em outra TV); o convite da sessão junto pede o Ultra.
                if (!EntreTvs.ligado(a) && !PlanosTv.pedir(a, Planos.Recurso.CONTINUAR_OUTRA_TV)) return@setOnClickListener
                EntreTvs.definir(a, !EntreTvs.ligado(a)); recreateOnce()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Validade do link: sem limite (padrão), 7 ou 30 dias. Vencido, o link vale como desligado e a tela faz outro.
        // OK abre a lista com as 3 escolhas à vista, em vez de girar um valor por toque (simplificação das telas, 15/12/2026).
        val dias = FamiliaConectada.validadeDias(this)
        val opcoesDias = FamiliaConectada.Regras.VALIDADES   // a mesma lista que o painel oferece (PanelConnectedFamily)
        col.addView(Estilo.linhaOpcao(this, getString(R.string.famc_validade), getString(R.string.famc_validade_det),
            Estilo.valor(this, getString(when (dias) { 7 -> R.string.famc_validade_7; 30 -> R.string.famc_validade_30; else -> R.string.famc_validade_sempre }), seta = false)).apply {
            setOnClickListener {
                val a = this@FamiliaConectadaActivity
                Estilo.lista(a, getString(R.string.famc_validade),
                    opcoesDias.map { getString(when (it) { 7 -> R.string.famc_validade_7; 30 -> R.string.famc_validade_30; else -> R.string.famc_validade_sempre }) },
                    marcadas = listOf(opcoesDias.indexOf(dias).coerceAtLeast(0))) { i ->
                    FamiliaConectada.definirValidade(a, opcoesDias[i]); recreateOnce()
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Trocar o link e desligar: ações raras (e desligar corta a família), então ficam um degrau abaixo, numa lista só,
        // em vez de duas linhas sempre à vista (lei de Hick; antes eram 8 linhas na coluna).
        col.addView(Estilo.linhaOpcao(this, getString(R.string.cont_mais_opcoes)).apply {
            setOnClickListener {
                val a = this@FamiliaConectadaActivity
                Estilo.lista(a, getString(R.string.famc_titulo),
                    listOf(Estilo.comInfo(getString(R.string.famc_trocar), getString(R.string.famc_trocar_det)), getString(R.string.famc_desligar)),
                    separarUltimo = true) { i ->
                    if (i == 0) { FamiliaConectada.novoLink(a); recreateOnce() } else { FamiliaConectada.desligar(a); finish() }
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        // Também pelo celular (TV primeiro, celular dentro; Paulo 15/12/2026).
        col.addView(AjustarNoCelular.linha(this, DestinoPainel.FAMILIA_CONECTADA, getString(R.string.famc_titulo)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        // Auditoria de telas (27/11/2026): os cartões tinham 300 dp e cortavam o texto ("junto e passar…"), e a coluna
        // passava da altura da tela. Agora ocupam a largura da coluna e a coluna rola.
        val rolagem = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFocusable = false; addView(col) }   // foco nas linhas, não na rolagem sem destaque (04/12/2026)
        raiz.addView(rolagem, LinearLayout.LayoutParams(0, -1, 1f))
        if (link != null) {
            val lado = (resources.displayMetrics.heightPixels * 0.55f).toInt()
            // QR só se lê com a câmera do celular: o leitor de tela não tem o que falar dele (o texto ao lado já explica), então fica fora da leitura.
            raiz.addView(ImageView(this).apply { setImageBitmap(QrCodigo.bitmap(link, lado)); importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO },
                LinearLayout.LayoutParams(lado, lado).apply { marginStart = dp(40) })
        }
        setContentView(raiz)
        (col.getChildAt(linha)?.takeIf { it.isFocusable } ?: pronto).requestFocus()
    }

}
