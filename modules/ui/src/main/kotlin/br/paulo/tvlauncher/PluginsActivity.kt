package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import br.paulo.tvlauncher.home.PacoteIcones
import br.paulo.tvlauncher.home.PluginWidgetsTv
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.player.LojaCurada
import br.paulo.tvlauncher.screensaver.PluginCartao
import br.paulo.tvlauncher.screensaver.PluginCatalog
import br.paulo.tvlauncher.screensaver.PluginTile
import br.paulo.tvlauncher.screensaver.PluginWidget
import br.paulo.tvlauncher.screensaver.WallpaperPlugins
import br.paulo.tvlauncher.screensaver.ExtensionHealth
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.settings.textoNaTv
import java.util.concurrent.Executors
import br.paulo.tvlauncher.home.PluginTilesTv
import br.paulo.tvlauncher.home.PluginsTv

/**
 * Configurações › Aparência › Plugins (o PIN parental já foi pedido para entrar). Uma tela só, em grupos:
 * FUNDOS (plugins de fundo instalados: usar, ajustes do plugin, parar), ÍCONES (pacotes de ícones de outros
 * desenvolvedores; ficam congelados, IconPackFreezer), CARTÕES (o OK de cada cartão) e CONSEGUIR PLUGINS (a vitrine
 * PluginCatalog: Play Store, instalar do Release oficial ou QR). LOJA CURADA (21/12/2026): os apps da LojaCurada e os
 * repositórios que a pessoa somou. Pacotes e fundos de terceiros = plano Pro.
 */
class PluginsActivity : Activity() {
    private val trabalho = Executors.newSingleThreadExecutor { r -> Thread(r, "Plugins").apply { isDaemon = true } }
    private var aberto: android.app.Dialog? = null
    /** As linhas da tela desenhada agora: (seção, item) -> linha. Refazer a tela devolve o foco à mesma ([montarCom]). */
    private var linhas: Map<Pair<String, String>, android.view.View> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (VigiaAtualizacao.fechada(this)) return
        montar()
        // A vitrine do servidor (1 vez por dia): vale na próxima vez que a tela abrir.
        runCatching { trabalho.execute { PluginsTv.atualizarVitrine(applicationContext) } }
    }

    override fun onDestroy() { super.onDestroy(); aberto?.dismiss(); trabalho.shutdown() }

    /** Volta de outro app (ajustes do plugin, Play Store): a lista pode ter mudado. */
    override fun onRestart() { super.onRestart(); montar() }

    private fun pro(): Boolean {
        if (Planos.permite(this, Planos.Recurso.PLUGINS)) return true
        startActivity(TvScreens.intent(this, TvScreens.MEET_PRO))
        return false
    }

    /**
     * O que a tela mostra vem de perguntas ao system_server (serviços de fundo, provedores de cartão, 6 buscas de pacotes de
     * ícones, um getApplicationInfo por item da vitrine). Porquê: feitas na thread da tela, a tela travava ao abrir e a
     * cada volta (caça de esperas de binder, 09/12/2026, BinderNaTelaTest). Como: [montar] pergunta na fila [trabalho] e
     * desenha com a resposta.
     */
    private class Carga(val fundos: List<WallpaperPlugins.Provider>, val pacotes: List<Pair<String, String>>,
        val cartoes: List<PluginsTv.Instalado>, val botoes: List<PluginsTv.Instalado>, val vitrine: List<Pair<PluginCatalog.Entrada, Boolean>>,
        val loja: List<LojaCurada.NaTv>?)

    private fun montar() {
        runCatching {
            trabalho.execute {
                val fundos = WallpaperPlugins.instalados(this)
                val pacotes = PacoteIcones.deFora(this)
                val instalados = (fundos.map { it.pacote } + pacotes.map { it.first }).toSet()
                val vitrine = PluginsTv.vitrine(this).map { e ->
                    val pac = e.pacote ?: e.lojaId?.let { LojaCurada.pacoteGuardado(this, it) }
                    e to (pac != null && (pac in instalados || instaladoNoSistema(pac)))
                }
                val c = Carga(fundos, pacotes, PluginsTv.instalados(this), PluginTilesTv.instalados(this), vitrine,
                    if (PlayPolicy.allowed(PlayPolicy.Power.INSTALL_APK, BuildConfig.PLAY)) LojaCurada.naTv(this) else null)
                runOnUiThread { if (!isDestroyed) montarCom(c) }
            }
        }
    }

    private fun montarCom(c: Carga) {
        // Molde das telas de ajuste (ColumnsScreen; passada da Sala 27/11/2026: esta ainda era a coluna única esticada,
        // com os títulos de seção no meio da lista). Agora cada tipo de plugin é uma seção do trilho à esquerda.
        val t = ColumnsScreen(this, getString(R.string.plg_titulo), getString(R.string.wp_det))
        // Escolher um pacote de ícones, instalar um plugin ou voltar da Play Store refaz a tela: quem estava numa linha
        // continua nela (24/12/2026; antes o foco caía sempre no 1º item do trilho). A linha que sumiu cede à 1ª da seção.
        val ondeEstava = linhas.entries.firstOrNull { it.value.hasFocus() }?.key
        val novas = LinkedHashMap<Pair<String, String>, android.view.View>()
        var secao = ""
        fun abrir(nome: String) = t.section(nome).also { secao = nome }
        fun android.widget.LinearLayout.por(item: String, linha: android.view.View) { novas[secao to item] = linha; addView(linha, t.lpRow()) }
        var coluna: android.widget.LinearLayout
        val fundos = c.fundos
        val pacotes = c.pacotes
        val cartoes = c.cartoes

        // ---- Fundos
        coluna = abrir(getString(R.string.wp_secao_fundos))
        if (fundos.isEmpty()) coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.wp_nenhum_fundo)))
        val escolhido = WallpaperPlugins.escolhidoId(this)
        for (f in fundos) {
            val emUso = f.id == escolhido && Tema.atual(this) == Tema.PLUGIN && WallpaperPlugins.permitido(this, f.pacote)
            val valor = Estilo.valor(this, if (emUso) getString(R.string.wp_em_uso) else "", seta = !emUso)
            // Desligado pela guarda de saúde (ExtensionHealth): o motivo no lugar do tipo, até o dono ligar de novo.
            val sub = (if (!emUso) PluginsTv.motivoDesligado(this, f.pacote) else null) ?: getString(R.string.wp_tipo_fundo)
            coluna.por(f.id, Estilo.linhaOpcao(this, f.nome, sub, valor).apply {
                setOnClickListener { menuFundo(f, emUso) }
            })
        }

        // ---- Ícones
        coluna = abrir(getString(R.string.wp_secao_icones))
        if (pacotes.isEmpty()) coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.wp_nenhum_icone)))
        for ((pac, nome) in pacotes) {
            val emUso = PacoteIcones.escolhido(this) == pac
            val valor = Estilo.valor(this, if (emUso) getString(R.string.wp_em_uso) else getString(R.string.wp_usar_icones), seta = !emUso)
            coluna.por(pac, Estilo.linhaOpcao(this, nome, getString(R.string.wp_icones_det), valor).apply {
                setOnClickListener {
                    if (!pro()) return@setOnClickListener
                    PacoteIcones.escolher(this@PluginsActivity, if (emUso) "" else pac)   // de novo no que está em uso = desliga
                    montar()
                }
            })
        }

        // ---- Cartões
        coluna = abrir(getString(R.string.wp_secao_cartoes))
        if (cartoes.isEmpty()) coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.plg_nenhum)))
        for (p in cartoes) {
            val valor = Estilo.valor(this, "", seta = false)
            fun pintar() { valor.text = getString(if (PluginsTv.permitido(this, p.pacote)) R.string.plg_ligado else R.string.plg_desligado) }
            pintar()
            val sub = (if (!PluginsTv.permitido(this, p.pacote)) PluginsTv.motivoDesligado(this, p.pacote) else null) ?: p.pacote
            coluna.por(p.pacote, Estilo.linhaOpcao(this, p.nome, sub, valor).apply {
                setOnClickListener {
                    val novo = !PluginsTv.permitido(this@PluginsActivity, p.pacote)
                    if (novo && !PlanosTv.pedir(this@PluginsActivity, Planos.Recurso.PLUGINS)) return@setOnClickListener   // ligar: Pro
                    if (!PluginsTv.definir(this@PluginsActivity, p.pacote, novo))
                        android.widget.Toast.makeText(this@PluginsActivity, getString(R.string.plg_limite, PluginCartao.MAX_PLUGINS), android.widget.Toast.LENGTH_LONG).show()
                    pintar()
                }
            })
        }

        // ---- Botões do painel rápido (PluginTile, 24/11/2026)
        val botoes = c.botoes
        coluna = abrir(getString(R.string.ext_secao_botoes))
        if (botoes.isEmpty()) coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.ext_nenhum_botao)))
        for (p in botoes) {
            val valor = Estilo.valor(this, "", seta = false)
            fun pintar() { valor.text = getString(if (PluginTilesTv.permitido(this, p.pacote)) R.string.plg_ligado else R.string.plg_desligado) }
            pintar()
            val sub = (if (!PluginTilesTv.permitido(this, p.pacote)) PluginsTv.motivoDesligado(this, p.pacote) else null) ?: p.pacote
            coluna.por(p.pacote, Estilo.linhaOpcao(this, p.nome, sub, valor).apply {
                setOnClickListener {
                    val novo = !PluginTilesTv.permitido(this@PluginsActivity, p.pacote)
                    if (novo && !PlanosTv.pedir(this@PluginsActivity, Planos.Recurso.PLUGINS)) return@setOnClickListener
                    if (!PluginTilesTv.definir(this@PluginsActivity, p.pacote, novo))
                        android.widget.Toast.makeText(this@PluginsActivity, getString(R.string.plg_limite, PluginTile.MAX), android.widget.Toast.LENGTH_LONG).show()
                    pintar()
                }
            })
        }

        // ---- Widgets de outros apps (PluginWidgetsTv, 24/11/2026): vivos na HOME; o modo de edição põe, move e tira.
        if (PluginWidgetsTv.existe(this)) {
            coluna = abrir(getString(R.string.ext_secao_widgets))
            val n = PluginWidgetsTv.escolhidos(this).size
            coluna.por("widgets", Estilo.linhaOpcao(this, getString(R.string.wdg_titulo), getString(R.string.wdg_det),
                Estilo.valor(this, "$n / ${PluginWidget.MAX}")).apply {
                setOnClickListener { if (pro()) startActivity(TvScreens.intent(this@PluginsActivity, TvScreens.WIDGET_LAYOUT)) }
            })
        }

        // ---- Loja curada (21/12/2026): os mesmos apps e repositórios do painel. Some onde a loja não pode instalar APK (Play).
        c.loja?.let { loja ->
            coluna = abrir(getString(R.string.tvr_loja))
            for (a in loja) {
                val valor = Estilo.valor(this, if (a.instalado) getString(R.string.wp_instalado) else "", seta = true)
                coluna.por(a.item.id, Estilo.linhaOpcao(this, a.item.nome, a.item.repo, valor).apply { setOnClickListener { oferecerApp(a) } })
            }
            coluna.por("somar", Estilo.linhaOpcao(this, getString(R.string.tvr_somar), getString(R.string.tvr_somar_det)).apply {
                setOnClickListener { somarRepositorio() }
            })
        }

        // ---- Conseguir plugins (vitrine)
        coluna = abrir(getString(R.string.wp_secao_descobrir))
        for ((e, ja) in c.vitrine) {
            val tipo = getString(if (e.tipo == PluginCatalog.Tipo.FUNDO) R.string.wp_tipo_fundo else R.string.wp_tipo_icones)
            val valor = Estilo.valor(this, if (ja) getString(R.string.wp_instalado) else "", seta = !ja)
            coluna.por(e.nome, Estilo.linhaOpcao(this, e.nome, listOf(tipo, PluginsTv.descricao(this, e)).filter { it.isNotEmpty() }.joinToString(" · "), valor).apply {
                setOnClickListener { if (ja) montar() else oferecer(e) }
            })
        }
        AjustarNoCelular.naColuna(this, t, coluna, DestinoPainel.PLUGINS, getString(R.string.plg_titulo))
        coluna.addView(Estilo.texto(this, Estilo.Papel.LEGENDA, getString(R.string.plg_seguranca)).apply { setPaddingRelative(0, dp(12), 0, 0) })
        setContentView(t.root)
        linhas = novas
        // Ao abrir começa no trilho: o tipo de plugin primeiro, como nas Configurações.
        t.start(ondeEstava?.let { novas[it] ?: t.firstRowOf(it.first) })
    }

    private fun instaladoNoSistema(p: String) =
        runCatching { packageManager.getApplicationInfo(p, PackageManager.MATCH_DISABLED_COMPONENTS); true }.getOrDefault(false)

    /** Fundo instalado: usar como fundo, ajustes do próprio plugin, parar de usar. */
    private fun menuFundo(f: WallpaperPlugins.Provider, emUso: Boolean) {
        val opcoes = mutableListOf<Pair<String, () -> Unit>>()
        if (!emUso) opcoes += getString(R.string.wp_usar) to {
            if (pro()) {
                if (WallpaperPlugins.usar(this, f)) montar()
                else android.widget.Toast.makeText(this, getString(R.string.wp_sem_cert), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        if (f.settings != null || emUso) opcoes += getString(R.string.wp_configurar) to { WallpaperPlugins.configurar(this, f); Unit }
        if (emUso) opcoes += getString(R.string.wp_parar) to { WallpaperPlugins.parar(this, f); montar() }
        aberto = Estilo.lista(this, f.nome, opcoes.map { it.first }) { i -> opcoes[i].second() }
    }

    private fun somarRepositorio() = textoNaTv(getString(R.string.tvr_somar), getString(R.string.tvr_somar_dica), max = 160, endereco = true) { t ->
        val erro = when {
            LojaCurada.repoDeEndereco(t) == null -> R.string.tvr_somar_dica
            LojaCurada.definirRepo(this, t, remover = false) != null -> R.string.tvm_cheia   // com o endereço certo, só falha no limite
            else -> null
        }
        if (erro != null) TvNotice.quick(this, getString(R.string.tvr_somar), getString(erro)) else montar()
    }

    /** App da loja: de onde vem, a garantia da assinatura e instalar (ou atualizar); o que a pessoa somou também dá para tirar. */
    private fun oferecerApp(a: LojaCurada.NaTv) {
        val d = br.paulo.tvlauncher.JanelaTv(this)
        val botoes = mutableListOf(Estilo.botao(this, getString(R.string.vq_fechar), primario = false).apply { setOnClickListener { d.dismiss() } })
        if (a.extra) botoes += Estilo.botao(this, getString(R.string.tvr_tirar), primario = false).apply {
            setOnClickListener { LojaCurada.definirRepo(this@PluginsActivity, a.item.repo, remover = true); d.dismiss(); montar() }
        }
        botoes += Estilo.botao(this, getString(R.string.wp_instalar)).apply {
            setOnClickListener {
                isEnabled = false
                text = getString(R.string.wp_instalando)
                val app = applicationContext
                Fundo.rodar("loja-instalar") {   // minutos: fora da fila [trabalho], que desenha a tela
                    val r = LojaCurada.instalar(app, a.item.id)
                    val ok = !r.startsWith("erro:")
                    val texto = if (ok) getString(R.string.wp_instalou, a.item.nome) else getString(R.string.wp_nao_instalou, r.removePrefix("erro:").trim())
                    TvNotice.quick(app, getString(R.string.tvr_loja), texto, 8)   // chega mesmo se a pessoa já saiu da tela
                    runOnUiThread { if (!isDestroyed) { d.dismiss(); montar() } }
                }
            }
        }
        Estilo.vestir(d, Estilo.dialogo(this, getString(R.string.tvr_loja), a.item.nome, a.item.repo + "\n\n" + getString(R.string.tvr_loja_sobre), botoes))
        d.show()
        aberto = d
        botoes.last().requestFocus()
    }

    /** Plugin da vitrine que não está na TV: Play Store, instalar do Release oficial (APK do site) e o QR da página. */
    private fun oferecer(e: PluginCatalog.Entrada) {
        val temPlay = runCatching { packageManager.getPackageInfo("com.android.vending", 0); true }.getOrDefault(false)
        val acao = PluginCatalog.acao(e, BuildConfig.PLAY, temPlay)
        val d = br.paulo.tvlauncher.JanelaTv(this)
        val botoes = mutableListOf(Estilo.botao(this, getString(R.string.vq_fechar), primario = false).apply { setOnClickListener { d.dismiss() } })
        when (acao) {
            PluginCatalog.Acao.PLAY -> botoes += Estilo.botao(this, getString(R.string.wp_abrir_play)).apply {
                setOnClickListener {
                    d.dismiss()
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${e.play}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            PluginCatalog.Acao.INSTALAR -> botoes += Estilo.botao(this, getString(R.string.wp_instalar)).apply {
                setOnClickListener {
                    if (!pro()) return@setOnClickListener
                    isEnabled = false
                    text = getString(R.string.wp_instalando)
                    val id = e.lojaId ?: return@setOnClickListener
                    trabalho.execute {
                        val r = LojaCurada.instalar(applicationContext, id)
                        runOnUiThread {
                            if (isDestroyed) return@runOnUiThread
                            d.dismiss()
                            val ok = !r.startsWith("erro:")
                            android.widget.Toast.makeText(this@PluginsActivity, if (ok) getString(R.string.wp_instalou, e.nome)
                                else getString(R.string.wp_nao_instalou, r.removePrefix("erro:").trim()), android.widget.Toast.LENGTH_LONG).show()
                            montar()
                        }
                    }
                }
            }
            PluginCatalog.Acao.SO_QR -> {}
        }
        val tela = Estilo.dialogo(this, getString(if (e.tipo == PluginCatalog.Tipo.FUNDO) R.string.wp_tipo_fundo else R.string.wp_tipo_icones),
            e.nome, listOf(PluginsTv.descricao(this, e), getString(R.string.wp_qr)).filter { it.isNotEmpty() }.joinToString("\n\n"), botoes)
        PluginCatalog.pagina(e)?.let { link ->
            val lado = Estilo.dp(this, 220)
            val qr = android.widget.ImageView(this).apply { setImageBitmap(runCatching { QrCodigo.bitmap(link, lado) }.getOrNull()) }
            (tela.getChildAt(0) as? android.widget.LinearLayout)?.addView(qr, 0, android.widget.LinearLayout.LayoutParams(lado, lado).apply {
                bottomMargin = Estilo.dp(this@PluginsActivity, 16)
            })
        }
        Estilo.vestir(d, tela)
        d.show()
        aberto = d
        botoes.last().requestFocus()
    }
}
