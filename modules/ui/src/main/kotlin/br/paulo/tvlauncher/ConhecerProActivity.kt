package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.settings.CobrancaPlay
import br.paulo.tvlauncher.settings.Planos

/**
 * "Conhecer o Pro" (degrau 1, venda sem atrito, 15/11/2026): os três planos lado a lado e um QR que leva o celular à
 * página dos planos (APK do site, sem cobrança). No build da Play ([Planos.VENDA_ATIVA]) os cartões Pro e Ultra abrem
 * a compra da própria Play (CobrancaPlay.kt) e o QR some.
 */
class ConhecerProActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, getString(R.string.pl_titulo)))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.pl_texto)),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val atual = Planos.atual(this)
        for ((plano, nome, itens) in listOf(
            Triple(Planos.Plano.BASICO, R.string.pl_basico, R.string.pl_basico_itens),
            Triple(Planos.Plano.PRO, R.string.pl_pro, R.string.pl_pro_itens),
            Triple(Planos.Plano.ULTRA, R.string.pl_ultra, R.string.pl_ultra_itens),
        )) {
            val cartao = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(16), dp(14), dp(16), dp(14))
                background = Estilo.fundo(context, if (plano == atual) 0x33FFFFFF else 0x1AFFFFFF, Estilo.RAIO, Estilo.VIDRO_BORDA)
                addView(Estilo.texto(context, Estilo.Papel.TITULO, getString(nome)).apply { textSize = 22f })
                addView(Estilo.texto(context, Estilo.Papel.CORPO).apply {
                    Estilo.marcadores(this, getString(itens))
                    // Era 1.3 para todos: em japonês e russo a lista do Pro passava do cartão (24/11/2026). A fonte das escritas
                    // altas (japonês, chinês…) já traz o espaço entre linhas.
                    setLineSpacing(0f, if (br.paulo.tvlauncher.home.EscritaAlta.tem(text)) 1.0f else 1.15f) },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
            // Build da Play: Pro e Ultra viram botões que abrem a compra da própria Play, com o preço que ela manda.
            val produto = when (plano) { Planos.Plano.PRO -> CobrancaPlay.PRODUTO_PRO; Planos.Plano.ULTRA -> CobrancaPlay.PRODUTO_ULTRA; else -> null }
            if (Planos.VENDA_ATIVA && produto != null) {
                val botao = Estilo.texto(this, Estilo.Papel.CORPO,
                    if (plano == atual) getString(R.string.pl_seu_plano)
                    else CobrancaPlay.preco(produto)?.let { getString(R.string.pl_assinar_preco, it) } ?: getString(R.string.pl_assinar))
                cartao.addView(botao, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
                cartao.isFocusable = true
                cartao.setOnFocusChangeListener { v, f -> v.scaleX = if (f) 1.04f else 1f; v.scaleY = v.scaleX }
                cartao.setOnClickListener {
                    if (plano == atual) return@setOnClickListener
                    if (!CobrancaPlay.comprar(this, produto) { recreateOnce() })
                        android.widget.Toast.makeText(this, R.string.pl_loja_indisponivel, android.widget.Toast.LENGTH_LONG).show()
                }
            } else if (plano == atual && Planos.VENDA_ATIVA) {
                cartao.addView(Estilo.texto(this, Estilo.Papel.CORPO, getString(R.string.pl_seu_plano)),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
            linha.addView(cartao, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(16) })
        }
        // Os preços chegam da Play um pouco depois de abrir: redesenha uma vez quando chegarem.
        if (Planos.VENDA_ATIVA && CobrancaPlay.preco(CobrancaPlay.PRODUTO_PRO) == null && savedInstanceState == null)
            CobrancaPlay.atualizar(this) { runOnUiThread { if (!isFinishing && CobrancaPlay.preco(CobrancaPlay.PRODUTO_PRO) != null) recreateOnce() } }
        // QR para a página dos planos: só no APK do site. Na Play a compra é dentro do app (a loja proíbe mandar pagar fora).
        if (!Planos.VENDA_ATIVA) linha.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true   // a tela precisa de um foco para o VOLTAR e o controle andarem
            // 160 dp (era 180): com a promessa embaixo, a coluna passava da altura da tela em japonês (TelasTest, 02/12/2026).
            addView(ImageView(context).apply { setImageBitmap(runCatching { QrCodigo.bitmap(Planos.PAGINA, dp(160)) }.getOrNull()) },
                LinearLayout.LayoutParams(dp(160), dp(160)))
            addView(Estilo.texto(context, Estilo.Papel.LEGENDA, getString(R.string.pl_qr)).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(dp(200), -2).apply { topMargin = dp(8) })
            // A promessa mora aqui, ao lado dos preços: embaixo dos cartões ela era espremida a 0 px em russo, grego e
            // japonês, onde a lista do Pro ocupa a altura toda (caça de defeitos 02/12/2026, TelasTest nas 26 línguas).
            addView(promessa().apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(200), -2).apply { topMargin = dp(12) })
        }, LinearLayout.LayoutParams(-2, -2))
        raiz.addView(linha, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        // Os três cartões ficam do tamanho do maior. Altura -1 cortava o texto (o cartão ficava na altura da coluna do QR),
        // então iguala depois de medir: o mínimo de cada um passa a ser a maior altura.
        linha.post {
            val cartoes = (0 until linha.childCount).map { linha.getChildAt(it) }.filter { it.isFocusable.not() || it.background != null }.filter { it is LinearLayout && it.background != null }
            val h = cartoes.maxOfOrNull { it.height } ?: 0
            if (h > 0) cartoes.forEach { it.minimumHeight = h }
        }
        // A promessa (Paulo, 01/12/2026): o que é grátis continua grátis. Nada do Básico passa para um plano pago
        // (PlanosTest.promessaDoBasico). A página dos planos do site recebe a mesma frase quando o Paulo aprovar as fotos.
        if (Planos.VENDA_ATIVA) raiz.addView(promessa(), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        // Rola quando não cabe: com a letra do sistema a 130% a lista do Pro passava do cartão e cortava "Todos os temas,
        // backup..." (auditoria letra130, 02/12/2026). Sem foco nos cartões (APK do site), o ↓ rola a própria ScrollView.
        setContentView(android.widget.ScrollView(this).apply { isFillViewport = true; addView(raiz) })
        (linha.getChildAt(3) ?: linha.getChildAt(1))?.requestFocus()
    }

    private fun promessa() = Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.pl_promessa))

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
}
