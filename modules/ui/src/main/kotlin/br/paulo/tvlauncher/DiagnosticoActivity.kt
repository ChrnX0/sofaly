package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.network.AdGuardStore
import br.paulo.tvlauncher.network.AdGuardTv
import br.paulo.tvlauncher.network.DiagnosticoInternet
import br.paulo.tvlauncher.observer.Diagnostico
import br.paulo.tvlauncher.observer.RegistroErros
import br.paulo.tvlauncher.observer.VitaisTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.settings.CorSegura
import br.paulo.tvlauncher.settings.Fontes
import java.util.concurrent.Executors

private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/**
 * Tela do "diagnóstico de 1 botão" (aberta pela 1ª linha das Configurações do launcher). Ao abrir, roda TODAS as
 * verificações de uma vez (Wi-Fi, internet, DNS, VPN e o histórico dos apps) e vai preenchendo a tela conforme cada
 * uma termina. OK num app mostra o que aconteceu com ele (texto completo do crash ou o motivo do encerramento).
 * Toda a lógica fica em Diagnostico.kt; aqui é só tela. Estilo copiado do ConfigLauncherActivity de propósito.
 */
class DiagnosticoActivity : Activity() {
    // 4 threads: as verificações de rede esperam a rede (até ~9 s o DNS), não a CPU; rodar juntas encurta a espera.
    private val trabalho = Executors.newFixedThreadPool(4)
    /** Só para o "em uma frase" (não espera na fila do [trabalho]); encerrado no onDestroy. */
    private val frasePool = Executors.newSingleThreadExecutor()
    private var fraseEmCurso: java.util.concurrent.Future<*>? = null
    private val ui = Handler(Looper.getMainLooper())

    // Cores e fontes do sistema de design (Estilo): as mesmas da HOME e das Configurações.
    private val textoClaro = Estilo.TEXTO
    private val textoSuave = Estilo.TEXTO_2
    private val cores = intArrayOf(Estilo.ACENTO, Estilo.ATENCAO, Estilo.ERRO)   // ok, atenção, falha
    private val fonteMedia = Fontes.nunito(600)

    private lateinit var principal: View
    private lateinit var lista: LinearLayout
    private var noDetalhe = false
    private var focoAntes: View? = null   // a linha do app aberto: volta o foco para ela no BACK
    // Número da rodada atual. "Verificar de novo" no meio da carga começa outra rodada; os resultados que chegarem da
    // rodada velha são jogados fora (senão apps e erros apareciam duas vezes na lista nova).
    private var geracao = 0
    /** A linha da pausa do AdGuard está no meio de um pedido (PIN, pausar ou retomar): OK fica sem efeito até acabar. */
    private var pausaOcupada = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        principal = montarTela()
        setContentView(principal)
        verificar()
    }

    override fun onDestroy() {
        super.onDestroy()
        trabalho.shutdownNow()
        frasePool.shutdownNow()
    }

    /** BACK no detalhe de um app volta para a lista, não fecha a tela. */
    @Deprecated("Activity simples, sem AndroidX")
    override fun onBackPressed() {
        if (noDetalhe) { noDetalhe = false; setContentView(principal); focoAntes?.requestFocus(); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---------------------------------------------------------------- tela principal

    private fun montarTela(): View {
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, getString(R.string.diag_titulo)))
        lista = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPaddingRelative(0, dp(4), 0, dp(4))
        }
        raiz.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            // A rolagem não pega o foco (caça de D-pad, 07/12/2026): sem altura ainda, ela ficava com o foco no lugar do
            // "Verificar de novo", sem destaque, e as linhas que chegam depois não eram alcançadas pelas setas.
            isFocusable = false
            addView(lista)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(16) })
        return raiz
    }

    /** Limpa a lista e roda tudo de novo (é o que o "Verificar de novo" faz). */
    private fun verificar() {
        val g = ++geracao
        lista.removeAllViews()
        // Botão compacto, não uma caixa da largura da tela (passada das telas 27/11/2026; Paulo, 26/11: esticado "dá uma
        // sensação ruim"). A explicação fica para quem usa leitor de tela.
        val refazer = Estilo.botao(this, getString(R.string.diag_refazer)).apply {
            contentDescription = getString(R.string.diag_refazer) + ". " + getString(R.string.diag_refazer_det)
            setOnClickListener { verificar() }
        }
        lista.addView(refazer, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(8); marginStart = dp(4) })
        refazer.requestFocus()

        secao(getString(R.string.cfg_sec_rede))
        // Sem a linha "Resumo" (crítica de design 19/11/2026): repetia a "Em uma frase" logo embaixo; fica só a frase.
        // "A internet caiu? Em uma frase" (InternetEmUmaFrase): junta histórico, roteador, DNS e teste HTTP. Thread
        // própria para não esperar na fila das 4 verificações acima.
        // A frase com a causa e os sinais passa de 3 linhas quando algo falha (DNS, provedor): cortada, perdia a causa.
        val frase = info(getString(R.string.diag_frase), getString(R.string.diag_verificando)).also { longas += it; adicionar(it) }
        fraseEmCurso?.cancel(true)   // "Verificar de novo" não empilha medições: a anterior é largada
        fraseEmCurso = frasePool.submit {
            val r = try { DiagnosticoInternet.explicar(applicationContext) } catch (e: Exception) { null }
            ui.post {
                if (isDestroyed || g != geracao) return@post
                frase.mostrar(if (r == null) Diagnostico.Item(getString(R.string.diag_frase), "erro", 2)
                    else Diagnostico.Item(getString(R.string.diag_frase), r.frase + "\n" + r.sinais.joinToString(" · "), r.nivel))
            }
        }
        val wifi = info("Wi-Fi", getString(R.string.diag_verificando)).also { adicionar(it) }
        val internet = info("Internet", getString(R.string.diag_verificando)).also { adicionar(it) }
        val dns = info("DNS", getString(R.string.diag_verificando)).also { adicionar(it) }
        val vpn = info("VPN", getString(R.string.diag_verificando)).also { adicionar(it) }
        val sofaly = info("Sofaly", getString(R.string.diag_verificando)).also { adicionar(it) }

        // Cada verificação numa thread; cada linha aparece quando a sua chega.
        fun rodar(i: Int, linha: TextView, f: () -> Diagnostico.Item) = trabalho.execute {
            val r = try { f() } catch (e: Exception) { Diagnostico.Item(linha.text.toString().substringBefore('\n'), ErroClaro.texto(this, e), 2) }
            ui.post {
                if (isDestroyed || g != geracao) return@post
                linha.mostrar(r)
                // Wi-Fi com falha vira botão que abre o Wi-Fi do sistema: o erro passa a ter saída (crítica de design 19/11/2026).
                if (i == 0 && r.nivel == 2 && r.titulo != Diagnostico.CABO) virarAcao(linha) {
                    try { startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } catch (e: Exception) { /* TV sem tela de Wi-Fi: o botão só não abre nada, o erro já está na linha */ }
                }
            }
        }
        rodar(0, wifi) { Diagnostico.wifi(this) }
        rodar(1, internet) { Diagnostico.internet(this) }
        rodar(2, dns) { Diagnostico.dns(this) }
        rodar(3, vpn) { Diagnostico.vpn(this) }
        rodar(4, sofaly) { Diagnostico.servico(this) }
        // Conta AdGuard DNS do dono ligada (27/11/2026): consultas e bloqueios das últimas 24 h no servidor da TV.
        if (br.paulo.tvlauncher.network.AdGuardStore.ligada(this)) {
            val adguard = info("AdGuard DNS", getString(R.string.diag_verificando)).also { adicionar(it) }
            rodar(5, adguard) {
                val r = br.paulo.tvlauncher.network.AdGuardTv.resumo(applicationContext)
                if (r == null) Diagnostico.Item("AdGuard DNS", "—", 1)
                else Diagnostico.Item("AdGuard DNS", getString(R.string.diag_adguard, r.consultas, r.bloqueadas, r.porcentoBloqueado), 0)
            }
            // Pausa de 5 min (01/12/2026): saída rápida quando um app ou site não abre por causa do DNS.
            val pausa = info(getString(R.string.adg_pausar), getString(R.string.diag_verificando)).also { adicionar(it) }
            virarAcao(pausa) { alternarPausa(pausa, g) }
            mostrarPausa(pausa, g)
        }

        secao(getString(R.string.diag_apps))
        val carregando = info(getString(R.string.diag_lendo), "…").also { adicionar(it) }
        trabalho.execute {
            val apps = Diagnostico.appsDaTv(this)
            val ocorr = Diagnostico.ocorrencias(this, apps.map { it.first })
            val podeLer = Diagnostico.podeLerCrashes(this)
            // Os erros do próprio launcher (arquivos) também aqui, fora da thread da tela (caça 03/12/2026).
            val vitais = VitaisTv.item(this)
            val erros = RegistroErros.listar(this)
            ui.post {
                if (isDestroyed || g != geracao) return@post
                lista.removeView(carregando)
                if (!podeLer) adicionar(info(getString(R.string.diag_sem_perm),
                    getString(R.string.diag_sem_perm_det), 1))
                // Primeiro quem teve problema (mais recente no topo), depois o resto em ordem alfabética.
                val nomes = apps.toMap()
                val comProblema = ocorr.entries.sortedByDescending { it.value.first().quando }
                for ((pacote, l) in comProblema) {
                    val ult = l.first()
                    val nivel = if (l.any { it.grave }) 2 else 1
                    val quando = DateUtils.getRelativeTimeSpanString(ult.quando, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    // Apps fora do menu da TV (ex.: Google Play Services) não estão em [nomes]: pede o nome ao sistema.
                    val nome = nomes[pacote] ?: Diagnostico.rotuloDe(this, pacote)
                    val resumo = if (ult.resumo.isBlank()) "" else " — ${ult.resumo}"
                    adicionar(linha(nome, "$quando: ${ult.tipo}$resumo" + (if (l.size > 1) " (+${l.size - 1})" else ""), nivel) {
                        mostrarDetalhe(nome, pacote, l)
                    })
                }
                for ((pacote, nome) in apps) if (pacote !in ocorr)
                    adicionar(linha(nome, getString(R.string.diag_nada), 0) { mostrarDetalhe(nome, pacote, emptyList()) })
                mostrarErrosDoLauncher(vitais, erros)
            }
        }
    }

    // ---------------------------------------------------------------- pausa do AdGuard DNS

    /**
     * Mostra na linha o estado da pausa: "pausado até 14:32" (OK volta a bloquear) ou "pausar 5 minutos". Sem o DNS do
     * AdGuard ativo e sem pausa, a linha sai (não há o que pausar). Lê o DNS fora da thread da tela.
     */
    private fun mostrarPausa(linha: TextView, g: Int) {
        val app = applicationContext
        Fundo.rodar("diag-adguard-pausa") {
            val ate = AdGuardStore.pausaAte(app)   // vencida e o alarme não tocou: mostra igual, o OK devolve o bloqueio
            val ativo = AdGuardTv.dnsAtivo(app)
            ui.post {
                if (isDestroyed || g != geracao) return@post
                when {
                    // Passou da hora e a pausa segue: a TV está tentando devolver o bloqueio (sem rede ou AdGuard fora).
                    // "Pausado até" com um horário que já passou não dizia isso (revisão do #794).
                    ate != null && ate <= System.currentTimeMillis() ->
                        linha.montarLinha(getString(R.string.adg_tentando), getString(R.string.adg_retomar), 1, linha.hasFocus())
                    ate != null -> linha.montarLinha(getString(R.string.adg_pausado,
                        DateUtils.formatDateTime(this, ate, DateUtils.FORMAT_SHOW_TIME)), getString(R.string.adg_retomar), 1, linha.hasFocus())
                    ativo -> linha.montarLinha(getString(R.string.adg_pausar), getString(R.string.adg_pausar_det), -1, linha.hasFocus())
                    else -> lista.removeView(linha)
                }
            }
        }
    }

    /**
     * OK na linha da pausa: pausado volta a bloquear; senão pausa por 5 minutos. Com o controle dos pais ligado, pausar
     * também tira o filtro das crianças, então pede o PIN dos pais (o do painel; o das crianças não vale aqui).
     */
    private fun alternarPausa(linha: TextView, g: Int) {
        // Um pedido por vez: um 2º OK enquanto o 1º roda dava "não consegui" falso ou desfazia a pausa logo em seguida.
        if (pausaOcupada) return
        pausaOcupada = true
        val app = applicationContext
        val titulo = (linha.tag as? Conteudo)?.titulo ?: getString(R.string.adg_pausar)
        linha.montarLinha(titulo, getString(R.string.diag_verificando), -1, linha.hasFocus())
        fun depois(ok: Boolean, falha: Int = R.string.adg_falhou) = ui.post {
            pausaOcupada = false
            if (isDestroyed) return@post
            if (!ok) TvNotice.quick(this, "AdGuard DNS", getString(falha), 4)
            mostrarPausa(linha, g)
        }
        val pausar = { Fundo.rodar("diag-adguard-pausa") { depois(try { AdGuardTv.pausar(app) != null } catch (e: Exception) { false }) } }
        Fundo.rodar("diag-adguard-pausa") {
            if (AdGuardStore.pausaAte(app) != null) {
                // OK manual que não trouxe o bloqueio de volta: diz na hora (o aviso automático só sai na 1ª falha). Pausa
                // apagada sem AdGuard (conta desligada, DNS trocado à mão) não é falha: a escolha da pessoa fica.
                val voltou = try { AdGuardTv.retomar(app) } catch (e: Exception) { false }
                depois(voltou || AdGuardStore.pausaAte(app) == null,
                    if (AdGuardTv.ultimaFalhaFoiRede) R.string.adg_sem_rede else R.string.adg_volta_falhou)
                return@rodar
            }
            val pin = AdGuardStore.familiaLigada(app) && PainelArmazem.temPin(app)
            ui.post {
                if (isDestroyed || g != geracao) { pausaOcupada = false; return@post }
                if (!pin) { pausar(); return@post }
                PinTv.pedir(this, getString(R.string.adg_pin), aoCancelar = { pausaOcupada = false; mostrarPausa(linha, g) }) { certo ->
                    if (certo) pausar()
                    else { pausaOcupada = false; TvNotice.quick(this, getString(R.string.adg_pin), getString(R.string.trava_home_errado), 4); mostrarPausa(linha, g) }
                }
            }
        }
    }

    /**
     * Seção do registro local de erros (RegistroErros.kt): os crashes do PRÓPRIO launcher, gravados por ele mesmo.
     * Fica por último, depois dos apps, porque a lista dos apps chega depois (lida numa thread).
     */
    private fun mostrarErrosDoLauncher(vitais: Diagnostico.Item, erros: List<RegistroErros.Entrada>) {
        secao(getString(R.string.diag_erros))
        vitais.let { adicionar(info(it.titulo, it.detalhe, it.nivel)) }   // degrau 2: quedas e travadas dos últimos 7 dias (VitaisLocais.kt)
        if (erros.isEmpty()) { adicionar(info(getString(R.string.diag_sem_erros), getString(R.string.diag_sem_erros_det, RegistroErros.MAXIMO), 0)); return }
        for (e in erros) {
            val quando = DateUtils.getRelativeTimeSpanString(e.quando, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
            // Na lista só o tipo do erro ("NullPointerException"); a mensagem crua ("... on a null object reference")
            // fica no detalhe, junto da pilha (#518: texto técnico com "null" no meio da tela).
            adicionar(linha(e.resumo.substringBefore(':').trim().ifEmpty { e.resumo }, quando.toString(), 2) { mostrarTexto(getString(R.string.diag_erro), e.arquivo.name, e.texto) })
        }
        adicionar(linha(getString(R.string.diag_apagar), getString(R.string.diag_apagar_det), -1) {
            val app = applicationContext
            Fundo.rodar("Diagnostico") { RegistroErros.apagarTodos(app); br.paulo.tvlauncher.observer.ErrosTratados.apagar(app); ui.post { if (!isDestroyed) verificar() } }
        })
    }

    /** Mostra um texto longo (a pilha de um erro) na mesma tela de detalhe dos apps. */
    private fun mostrarTexto(titulo: String, subtitulo: String, conteudo: String) {
        focoAntes = currentFocus
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, titulo))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA).apply { text = subtitulo })   // sem dicas de teclas (regra do Paulo, 26/11)
        val corpo = texto(18f, textoClaro, Typeface.MONOSPACE).apply { text = conteudo; setPaddingRelative(dp(8), dp(8), dp(8), dp(8)) }
        val rolagem = ScrollView(this).apply { isFocusable = true; addView(corpo) }
        raiz.addView(rolagem, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(16) })
        noDetalhe = true
        setContentView(raiz)
        rolagem.requestFocus()
    }

    // ---------------------------------------------------------------- detalhe de um app

    /** Troca a tela pelo histórico completo de um app. A rolagem é pelas setas do controle (a ScrollView tem o foco). */
    private fun mostrarDetalhe(nome: String, pacote: String, l: List<Diagnostico.Ocorrencia>) {
        focoAntes = currentFocus
        val sb = StringBuilder()
        if (l.isEmpty()) sb.append(getString(R.string.diag_app_ok))
        for (o in l) {
            sb.append("■ ").append(DateUtils.formatDateTime(this, o.quando,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY))
                .append(" — ").append(o.tipo).append("\n")
            // Do texto do DropBox, as primeiras 25 linhas bastam: cabeçalho + o erro + o começo da pilha.
            sb.append(o.texto.lines().take(25).joinToString("\n")).append("\n\n")
        }
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Estilo.fundoTela(context)   // o grafite da HOME (sistema de design)
            setPaddingRelative(dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL + 9), dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        }
        raiz.addView(Estilo.tituloTela(this, nome))
        raiz.addView(Estilo.texto(this, Estilo.Papel.LEGENDA).apply { text = pacote })   // sem dicas de teclas (regra do Paulo, 26/11)
        val corpo = texto(18f, textoClaro, Typeface.MONOSPACE).apply { text = sb; setPaddingRelative(dp(8), dp(8), dp(8), dp(8)) }
        val rolagem = ScrollView(this).apply {
            isFocusable = true
            isVerticalScrollBarEnabled = true
            addView(corpo)
        }
        raiz.addView(rolagem, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(16) })
        noDetalhe = true
        setContentView(raiz)
        rolagem.requestFocus()
    }

    // ---------------------------------------------------------------- peças

    private fun adicionar(v: View) = lista.addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })

    private fun secao(titulo: String) = lista.addView(Estilo.secao(this, titulo))

    private fun linha(titulo: String, detalhe: String, nivel: Int, aoClicar: () -> Unit): TextView = TextView(this).apply {
        montarLinha(titulo, detalhe, nivel)
        isFocusable = true
        isClickable = true
        Estilo.comoBotao(this)
        background = Estilo.superficie(context, false)
        setOnClickListener { aoClicar() }
        // Foco igual ao das outras telas: pílula branca e texto escuro. As cores do texto vêm de spans, então a linha
        // é remontada com as cores "no foco" (guardadas em [Conteudo]) em vez de só trocar a cor do TextView.
        setOnFocusChangeListener { v, temFoco ->
            v.background = Estilo.superficie(context, temFoco)
            (v.tag as? Conteudo)?.let { (v as TextView).montarLinha(it.titulo, it.detalhe, it.nivel, temFoco) }
            v.animate().scaleX(if (temFoco) Estilo.ESCALA_LINHA else 1f).scaleY(if (temFoco) Estilo.ESCALA_LINHA else 1f)
                .setDuration(Estilo.FOCO_MS).start()
        }
    }

    /** Linhas que podem passar de 3 linhas (a frase da internet). */
    private val longas = HashSet<TextView>()

    /** Torna uma linha de informação focável e clicável, com o mesmo foco das linhas de ação ([linha]). */
    private fun virarAcao(t: TextView, aoClicar: () -> Unit) {
        if (t.isFocusable) return
        t.isFocusable = true
        t.isClickable = true
        Estilo.comoBotao(t)
        t.background = Estilo.superficie(this, false)
        t.setOnClickListener { aoClicar() }
        t.setOnFocusChangeListener { v, temFoco ->
            v.background = Estilo.superficie(this, temFoco)
            (v.tag as? Conteudo)?.let { (v as TextView).montarLinha(it.titulo, it.detalhe, it.nivel, temFoco) }
        }
    }

    private fun info(titulo: String, detalhe: String, nivel: Int = -1): TextView = TextView(this).apply {
        montarLinha(titulo, detalhe, nivel)
        setPaddingRelative(dp(20), dp(10), dp(20), dp(10))
    }

    private fun TextView.mostrar(item: Diagnostico.Item) = montarLinha(item.titulo, item.detalhe, item.nivel, hasFocus())

    /** O que a linha mostra, guardado na própria linha para remontar com as cores certas quando o foco muda. */
    private data class Conteudo(val titulo: String, val detalhe: String, val nivel: Int)

    /** "✓ Título" (sinal e cor do nível; -1 = sem sinal) e o detalhe embaixo, menor e suave. */
    private fun TextView.montarLinha(titulo: String, detalhe: String, nivel: Int, foco: Boolean = false) {
        tag = Conteudo(titulo, detalhe, nivel)
        val claro = if (foco) Estilo.TEXTO_NO_FOCO else textoClaro
        val suave = if (foco) Estilo.TEXTO_NO_FOCO_2 else textoSuave
        val sb = SpannableStringBuilder()
        if (nivel in 0..2) {
            // Elevação 16.4: o sinal muda com o nível (✓ ok, ! atenção, ✕ falha), além da cor.
            sb.append(arrayOf(CorSegura.SINAL_OK, CorSegura.SINAL_ATENCAO, CorSegura.SINAL_FALHA)[nivel] + "  ")
            sb.setSpan(ForegroundColorSpan(if (foco) Estilo.TEXTO_NO_FOCO else cores[nivel]), 0, sb.length, 0)
            sb.setSpan(AbsoluteSizeSpan(dp(18), false), 0, sb.length, 0)
        }
        val ini0 = sb.length
        sb.append(titulo)
        sb.setSpan(AbsoluteSizeSpan(dp(20), false), ini0, sb.length, 0)
        sb.setSpan(ForegroundColorSpan(claro), ini0, sb.length, 0)
        sb.setSpan(TypefaceSpan(fonteMedia), ini0, sb.length, 0)
        val ini = sb.length
        sb.append("\n").append(detalhe)
        sb.setSpan(AbsoluteSizeSpan(dp(18), false), ini, sb.length, 0)
        sb.setSpan(ForegroundColorSpan(suave), ini, sb.length, 0)
        text = sb
        maxLines = if (this in longas) 8 else 3
        ellipsize = TextUtils.TruncateAt.END
        setPaddingRelative(dp(20), dp(14), dp(20), dp(14))
    }


    private fun texto(sp: Float, cor: Int, fonte: Typeface? = null): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(cor)
        if (fonte != null) typeface = fonte
    }
}
