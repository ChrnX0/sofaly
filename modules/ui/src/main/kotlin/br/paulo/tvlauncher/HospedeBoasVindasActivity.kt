package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import br.paulo.tvlauncher.network.WifiVisita
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.family.ModoHospede

/**
 * Boas-vindas do modo hóspede (degrau 2, 16/11/2026). Aparece uma vez por estadia, na primeira HOME depois de ligar o
 * modo ou de encerrar a estadia anterior (ModoHospede.talvezBoasVindas). À esquerda, as regras da casa que o dono
 * escreveu e o aviso de que os logins são apagados na saída; à direita, o QR do Wi-Fi das visitas (se configurado).
 * Letra grande (lida do sofá). OK ou BACK fecham.
 */
class HospedeBoasVindasActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Estilo.fundoTela(context)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        val texto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texto.addView(Estilo.tituloTela(this, getString(R.string.hos_bv_titulo)))
        val regras = ModoHospede.regras(this).trim()
        if (regras.isNotEmpty()) {
            texto.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.hos_bv_regras)),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20) })
            texto.addView(Estilo.texto(this, Estilo.Papel.CORPO, regras).apply { textSize = 22f; setLineSpacing(0f, 1.2f) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        texto.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.hos_bv_privacidade)).apply { textSize = 18f },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        val ok = Estilo.linhaOpcao(this, getString(R.string.hos_bv_ok)).apply { setOnClickListener { finish() } }
        // As regras vão até 600 caracteres: com texto comprido (ou letra grande) a coluna passava da altura da tela e o "OK"
        // ficava fora dela. O texto rola e o botão fica sempre à vista; ▲ ▼ rolam sem tirar o foco dele (como na Ajuda).
        val rolagem = object : android.widget.ScrollView(this) {
            // Só o que sobra depois do botão: o LinearLayout mede o 1º filho com a altura toda e deixava o botão com zero.
            override fun onMeasure(larguraSpec: Int, alturaSpec: Int) {
                ok.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                val resta = MeasureSpec.getSize(alturaSpec) - ok.measuredHeight - dp(24)
                super.onMeasure(larguraSpec, MeasureSpec.makeMeasureSpec(resta.coerceAtLeast(0), MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = false; isFocusable = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(Estilo.E3))
            addView(texto)
        }
        ok.setOnKeyListener { _, tecla, e ->
            val lado = when (tecla) { android.view.KeyEvent.KEYCODE_DPAD_UP -> -1; android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 1; else -> 0 }
            if (lado != 0 && e.action == android.view.KeyEvent.ACTION_DOWN) rolagem.smoothScrollBy(0, lado * rolagem.height * 2 / 5)
            lado != 0
        }
        val coluna1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        coluna1.addView(rolagem, LinearLayout.LayoutParams(-1, -2))
        coluna1.addView(ok, LinearLayout.LayoutParams(dp(260), -2).apply { topMargin = dp(24) })
        raiz.addView(coluna1, LinearLayout.LayoutParams(0, -1, 1f))

        val qr = WifiVisita.textoQr(this)
        if (qr != null) {
            val lado = (resources.displayMetrics.heightPixels * 0.42f).toInt()
            val coluna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            coluna.addView(Estilo.texto(this, Estilo.Papel.TITULO, getString(R.string.hos_bv_wifi)).apply { gravity = Gravity.CENTER })
            coluna.addView(ImageView(this).apply { setImageBitmap(QrCodigo.bitmap(qr, lado)) },
                LinearLayout.LayoutParams(lado, lado).apply { topMargin = dp(12) })
            val senha = WifiVisita.senhaVisivel(this)
            coluna.addView(Estilo.texto(this, Estilo.Papel.CORPO,
                WifiVisita.rede(this) + if (senha.isNotEmpty()) "\n" + getString(R.string.l51_wifi_senha) + ": " + senha else "").apply {
                gravity = Gravity.CENTER; textSize = 20f
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
            raiz.addView(coluna, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(40) })
        }
        setContentView(raiz)
        ok.requestFocus()
    }

}
