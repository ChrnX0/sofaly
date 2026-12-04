package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.TextView
import br.paulo.tvlauncher.panel.QrCodigo

class RelatarProblemaActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        // O que vai junto lê os vitais e os arquivos de erro (caça 03/12/2026): fora da thread da tela, e a tela se completa
        // quando chega (o texto do "vai junto", o QR e o Enviar).
        var d: RelatarProblema.Dados? = null
        val r = RelatarProblema.rotulos(this)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        val texto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texto.addView(Estilo.tituloTela(this, getString(R.string.rel_titulo)))
        texto.addView(Estilo.texto(this, Estilo.Papel.CORPO, getString(R.string.rel_texto)).apply { textSize = 20f },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        // O que a pessoa escreve (o teclado da TV tem microfone). Vai junto no relato, limpo no servidor.
        val campo = EditText(this).apply {
            hint = getString(R.string.rel_escreva)
            val ref = Estilo.texto(context, Estilo.Papel.CORPO)
            textSize = ref.textSize / resources.displayMetrics.scaledDensity   // o tamanho do Papel CORPO, não um número à mão
            setTextColor(ref.currentTextColor)
            setHintTextColor(Estilo.texto(context, Estilo.Papel.LEGENDA).currentTextColor)
            maxLines = 3
            filters = arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        texto.addView(campo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        texto.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.rel_vai_junto)),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        // O que vai junto, sem o cabeçalho em branco para a pessoa escrever.
        val junto = Estilo.texto(this, Estilo.Papel.LEGENDA, "…").apply { textSize = 18f }
        texto.addView(junto, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val situacao: TextView = Estilo.texto(this, Estilo.Papel.CORPO, "").apply { visibility = android.view.View.GONE }
        val botoes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val enviar = Estilo.linhaOpcao(this, getString(R.string.rel_enviar))
        enviar.setOnClickListener {
            val dados = d ?: return@setOnClickListener   // ainda lendo o que vai junto
            enviar.isEnabled = false
            situacao.visibility = android.view.View.VISIBLE; situacao.text = getString(R.string.rel_enviando)
            val relato = RelatarProblema.envio(dados, campo.text?.toString().orEmpty())
            Fundo.rodar("Relatar") {
                val res = RelatarProblema.enviar(applicationContext, relato)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    situacao.text = getString(when (res) {
                        RelatarProblema.Resultado.ENVIADO -> R.string.rel_enviado
                        RelatarProblema.Resultado.COTA -> R.string.rel_cota
                        RelatarProblema.Resultado.FALHOU -> R.string.rel_falhou
                    })
                    enviar.isEnabled = res == RelatarProblema.Resultado.FALHOU   // falhou: pode tentar de novo
                }
            }
        }
        val fechar = Estilo.linhaOpcao(this, getString(R.string.fp_fechar)).apply { setOnClickListener { finish() } }
        botoes.addView(enviar, LinearLayout.LayoutParams(dp(260), -2))
        botoes.addView(fechar, LinearLayout.LayoutParams(dp(200), -2).apply { marginStart = dp(16) })
        texto.addView(botoes, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
        texto.addView(situacao, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        raiz.addView(texto, LinearLayout.LayoutParams(0, -2, 1f))
        setContentView(raiz)
        val app = applicationContext
        Fundo.rodar("relatar-dados") {
            val lidos = RelatarProblema.dados(app)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                d = lidos
                junto.text = RelatarProblema.corpo(lidos, r).substringAfter("---\n").trim()
                // Reserva: o QR do e-mail de suporte, só quando o build tem um.
                RelatarProblema.destino(BuildConfig.SUPORTE_EMAIL, lidos, r)?.let { mailto ->
                    val lado = (resources.displayMetrics.heightPixels * 0.42f).toInt()
                    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                    col.addView(ImageView(this).apply { setImageBitmap(QrCodigo.bitmap(mailto, lado)) }, LinearLayout.LayoutParams(lado, lado))
                    col.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.rel_email)).apply { gravity = Gravity.CENTER },
                        LinearLayout.LayoutParams(lado, -2).apply { topMargin = dp(8) })
                    raiz.addView(col, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(40) })
                }
            }
        }
        campo.requestFocus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
}
