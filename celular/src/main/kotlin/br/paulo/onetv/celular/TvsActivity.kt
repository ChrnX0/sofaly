package br.paulo.onetv.celular

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.Uri
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanOptions
import java.net.Inet4Address

/**
 * Tela inicial do app: as TVs salvas (toque abre o painel), as achadas na rede (mDNS) e "Ler o QR da TV".
 * Também recebe o "Compartilhar" do Android: vai direto para a única TV ou para a última usada ([FirstRun.shareTarget]);
 * sem nenhuma das duas, pergunta qual. Sem TV salva, abre a câmera do QR sozinha ([FirstRun.openCamera]).
 */
class TvsActivity : Activity() {
    companion object {
        private const val PEDIDO_QR = 7
        private const val PEDIDO_CAMERA = 8
        /** Serviço que o launcher anuncia (PainelVizinhos.TIPO). */
        private const val TIPO_MDNS = "_tvlauncher._tcp."
        /** Prazo de uma resolução mDNS: numa rede boa ela responde em menos de um segundo. */
        private const val ESPERA_RESOLVER_MS = 10_000L
        /** O "Compartilhar" que abriu esta tela já foi usado (a tela recriada não manda de novo). */
        private const val USOU_COMPARTILHADO = "usou_compartilhado"
        /** A [EnviarActivity] devolve o "Compartilhar" com isto quando a pessoa toca "Mandar para outra TV": mostra a lista. */
        const val EXTRA_ESCOLHER = "escolher_tv"
        /** A pessoa já negou a câmera uma vez: a 1ª abertura não abre mais o leitor sozinha (o botão fica). */
        private const val NEGOU_CAMERA = "negou_camera"
        /**
         * Resultado do "Juntar TVs" que terminou sem tela na frente (girou, saiu da tela): a Activity nova mostra no onResume.
         * Antes o aviso era descartado e a pessoa nunca soube se as TVs foram ligadas (caça 09/12/2026).
         */
        @Volatile private var avisoPendente: String? = null
        @Volatile private var ativa: TvsActivity? = null
        /** Só para teste: o aviso guardado vive no processo e passaria de um teste para o outro. */
        internal fun esquecerAvisoPendente() { avisoPendente = null; ativa = null }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var lista: LinearLayout
    private lateinit var titulo: android.widget.TextView
    private val achadas = linkedMapOf<String, Pair<String, String>>()   // ip -> (nome anunciado, id; "" = TV sem id)
    /** Nome do serviço mDNS -> ip em que o achamos: para tirar da lista a TV que saiu da rede ou mudou de IP (09/12/2026). */
    private val ipDoServico = HashMap<String, String>()
    private var nsd: NsdManager? = null
    /** A busca mDNS não começou (Wi-Fi desligado, serviço do sistema ocupado): avisa, deixa tentar de novo e digitar o IP (09/12/2026). */
    private var buscaFalhou = false
    private var busca: NsdManager.DiscoveryListener? = null
    private var compartilhado: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        window.statusBarColor = Visual.FUNDO
        // Ícones escuros na barra de cima quando o fundo é claro (senão somem).
        window.navigationBarColor = Visual.FUNDO
        // Recriada (girou, tema, processo voltou) depois de usar o "Compartilhar": a Intent ainda é o ACTION_SEND e armava
        // o mesmo envio de novo (caça 02/12/2026). O estado salvo diz se ele já foi.
        if ((intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE)
            && savedInstanceState?.getBoolean(USOU_COMPARTILHADO) != true) compartilhado = intent
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Visual.FUNDO)
            setPadding(dp(20), dp(28), dp(20), dp(20))
        }
        titulo = Visual.texto(this, getString(if (compartilhado != null) R.string.cel_mandar_para else R.string.cel_titulo), 26f, negrito = true, cabecalho = true)
        raiz.addView(titulo)
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(ScrollView(this).apply { addView(lista) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(16) })
        raiz.addView(Visual.botao(this, getString(R.string.cel_ler_qr)) { lerQr() }, LinearLayout.LayoutParams(-1, -2))
        setContentView(raiz)
        // QR lido pela câmera comum do celular (caça 15/12/2026): o link do QR abre aqui, não no navegador que ficava "carregando".
        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) { linkDoQr(intent); return }
        // Veio um "compartilhar": vai direto para a única TV ou para a última usada, sem perguntar (proposta C, vieses
        // 15/12/2026). "Mandar para outra TV" na tela de envio volta aqui com EXTRA_ESCOLHER e mostra a lista.
        val salvas = Tvs.lista(this)
        if (compartilhado != null) destinoDoCompartilhar(salvas, intent)?.let { abrir(it); finish(); return }
        // Sem TV nenhuma, o único passo útil é ler o QR da TV: aberto pelo ícone, a câmera abre sozinha (proposta C). Não
        // ao girar e nunca depois de a pessoa negar a câmera (o botão "Ler o QR" continua embaixo).
        if (FirstRun.openCamera(salvas.isEmpty(), savedInstanceState != null, peloIcone = intent?.action == Intent.ACTION_MAIN,
                negouCamera = prefsPrimeiroUso().getBoolean(NEGOU_CAMERA, false))) { lerQr(); return }
        // Viés #22 (estudo de vieses 10/12/2026): com uma TV só, aberto pelo ícone, o uso mais comum é o controle; a lista
        // no meio era um toque sempre igual. Vai direto, e a lista fica atrás (voltar) para juntar outra TV ou ler um QR.
        // Só na 1ª abertura: girar ou voltar do controle não repete (savedInstanceState / onResume não chamam isto).
        if (savedInstanceState == null && compartilhado == null && intent?.action == Intent.ACTION_MAIN
            && salvas.size == 1 && ApiTv.podeUsar(salvas[0])) abrir(salvas[0])
    }

    /**
     * "Compartilhar" com o app já aberto na lista (singleTop): o Android entrega a Intent aqui, não no onCreate. Sem isto
     * o compartilhamento era descartado e a pessoa via só a lista, sem nada ter ido para a TV (caça 10/12/2026).
     */
    override fun onNewIntent(nova: Intent) {
        super.onNewIntent(nova)
        setIntent(nova)
        if (nova.action == Intent.ACTION_VIEW) { linkDoQr(nova); return }
        if (nova.action != Intent.ACTION_SEND && nova.action != Intent.ACTION_SEND_MULTIPLE) return
        compartilhado = nova
        titulo.setText(R.string.cel_mandar_para)
        destinoDoCompartilhar(Tvs.lista(this), nova)?.let { abrir(it); finish() }
    }

    /** A TV que recebe o "Compartilhar" sem perguntar ([FirstRun.shareTarget]); null = mostrar a lista. */
    private fun destinoDoCompartilhar(salvas: List<Pareamento.Tv>, i: Intent?): Pareamento.Tv? =
        FirstRun.shareTarget(salvas, ApiTv.ultima(this)?.let { Pareamento.chave(it) }, i?.getBooleanExtra(EXTRA_ESCOLHER, false) == true)
            // Arquivo só vai para TV pareada pelo QR: sem ele fica na lista (ler o QR e mandar). Antes a tela só fechava e o
            // arquivo se perdia (24/12/2026).
            ?.takeIf { i == null || ApiTv.podeUsar(it) || arquivosDe(i).isEmpty() }

    private fun prefsPrimeiroUso() = getSharedPreferences("primeiro_uso", MODE_PRIVATE)

    /**
     * Link `http://<ip>:8080/#qr=...` aberto pela câmera comum. Pergunta antes (um link de página não pode parear sozinho) e,
     * se não for um link de TV, fica na lista (sem o atalho do controle, que só vale para o ícone).
     */
    private fun linkDoQr(i: Intent) {
        val texto = i.dataString
        val lido = Pareamento.ler(texto)
        if (lido == null) { intent = Intent(this, TvsActivity::class.java); return }
        AlertDialog.Builder(this).setMessage(getString(R.string.cel_qr_link_pergunta, lido.ip))
            .setPositiveButton(android.R.string.ok) { _, _ -> tratarQr(texto) }
            .setNegativeButton(android.R.string.cancel, null).mostrar()
    }

    /** Diálogos abertos: dispensados no onDestroy, senão a recriação (girar) vaza a janela. */
    private val abertos = mutableListOf<AlertDialog>()
    private var naFrente = false
    private fun AlertDialog.Builder.mostrar(): AlertDialog = show().also { abertos += it }

    override fun onResume() {
        super.onResume(); naFrente = true; ativa = this
        // A busca nova apaga o "não deu para procurar" da anterior: desenhar vem depois, senão o aviso ficava na tela.
        procurar(); desenhar()
        avisoPendente?.let { avisoPendente = null; avisar(it) }
    }
    override fun onDestroy() {
        abertos.forEach { runCatching { it.dismiss() } }; abertos.clear()
        if (ativa === this) ativa = null
        super.onDestroy()
    }
    override fun onSaveInstanceState(estado: Bundle) {
        super.onSaveInstanceState(estado)
        estado.putBoolean(USOU_COMPARTILHADO, compartilhado == null)
    }
    override fun onPause() { naFrente = false; parar(); super.onPause() }

    private fun dp(v: Int) = Visual.dp(this, v)

    private fun desenhar() {
        lista.removeAllViews()
        val salvas = Tvs.lista(this)
        if (salvas.isEmpty()) lista.addView(Visual.texto(this, getString(R.string.cel_vazio), 17f, Visual.TEXTO_2))
        // Várias casas (degrau 3): com mais de uma casa, as TVs aparecem agrupadas, com o nome da casa em cima.
        val grupos = Pareamento.porCasa(salvas)
        for ((casa, tvs) in grupos) {
            if (grupos.size > 1) lista.addView(Visual.texto(this, nomeDaCasa(casa), 15f, Visual.TEXTO_2, cabecalho = true).apply { setPadding(0, dp(10), 0, dp(6)) })
            // Uma TV só: o IP é texto técnico e não distingue nada, então o cartão diz o estado em palavras (o IP fica ao segurar,
            // em "Esquecer"). Com várias, o IP é o que separa duas TVs de mesmo nome e continua à vista.
            val umaSo = salvas.size == 1
            for (tv in tvs) lista.addView(linha(tv.nome.ifEmpty { tv.ip },
                if (umaSo) getString(if (tv.fp.isNotEmpty()) R.string.cel_pareada_segura_curta else R.string.cel_pareada_http_curta)
                else getString(if (tv.fp.isNotEmpty()) R.string.cel_pareada_segura else R.string.cel_pareada_http, tv.ip),
                { abrir(tv) }, { esquecer(tv) }))
        }
        // Atalhos com uma TV só (o espaço vazio da lista): apps e painel completo a um toque, sem passar pelo controle.
        if (salvas.size == 1 && ApiTv.podeUsar(salvas[0]) && compartilhado == null) {
            val tv = salvas[0]; val chave = Pareamento.chave(tv)
            lista.addView(Visual.botao(this, getString(R.string.cel_ctrl_apps), primario = false) {
                startActivity(Intent(this, AppsActivity::class.java).putExtra(AppsActivity.EXTRA_CHAVE, chave))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(10) })
            lista.addView(Visual.botao(this, getString(R.string.cel_painel_completo), primario = false) {
                startActivity(Intent(this, PainelActivity::class.java).putExtra(PainelActivity.EXTRA_IP, tv.ip).putExtra(PainelActivity.EXTRA_CHAVE, chave))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        if (buscaFalhou) {
            lista.addView(Visual.texto(this, getString(R.string.cel_busca_falhou), 15f, Visual.TEXTO_2).apply { setPadding(0, dp(12), 0, dp(8)) })
            lista.addView(Visual.botao(this, getString(R.string.cel_enviar_de_novo), primario = false) { parar(); procurar(); desenhar() },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            lista.addView(Visual.botao(this, getString(R.string.cel_digitar_ip), primario = false) { digitarIp() },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        // Duas TVs (de casas diferentes) que este celular já alcança pela internet: liga uma à outra para o Assistir junto.
        // Uma por id do relay: a mesma TV salva duas vezes não conta como duas (levaria a um "confira a internet" falso).
        val comRelay = salvas.filter { RelayCelular.tv(this, it) != null }.distinctBy { RelayCelular.tv(this, it)?.id }
        if (comRelay.size >= 2) lista.addView(Visual.botao(this, getString(R.string.cel_juntar_tvs), primario = false) { juntarTvs(comRelay) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(10) })
        // Pelo id anunciado, não só pelo IP: o IP de casa se repete entre casas (caça 02/12/2026, Pareamento.jaSalva).
        val novas = achadas.filter { (ip, a) -> !Pareamento.jaSalva(salvas, ip, a.second) }
        if (novas.isNotEmpty()) {
            lista.addView(Visual.texto(this, getString(R.string.cel_na_rede), 15f, Visual.TEXTO_2, cabecalho = true).apply { setPadding(0, dp(18), 0, dp(6)) })
            for ((ip, a) in novas) lista.addView(linha(a.first, getString(R.string.cel_achada, ip), {
                val nome = a.first
                // Achada sem parear: abre o painel por http (entra com o PIN). Para o https fixado, ler o QR.
                AlertDialog.Builder(this).setTitle(nome).setMessage(R.string.cel_achada_explica)
                    .setPositiveButton(R.string.cel_ler_qr) { _, _ -> lerQr() }
                    .setNegativeButton(R.string.cel_abrir_pin) { _, _ -> abrir(Pareamento.Tv(nome, ip)) }
                    .mostrar()
            }, null))
        }
    }

    private fun linha(titulo: String, detalhe: String, toque: () -> Unit, segurar: (() -> Unit)?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = Visual.cartao(context)
        setPadding(dp(18), dp(14), dp(18), dp(14))
        // Seta no fim do nome: sem ela o cartão parecia só texto; com ela diz que dá para tocar. Decorativa (o leitor já anuncia
        // "botão"). Fica como "drawable" do próprio título para o nome continuar filho direto do cartão.
        addView(Visual.texto(context, titulo, 19f, negrito = true).apply {
            val seta = Seta(Visual.TEXTO_2, dp(10), dp(2))
            compoundDrawablePadding = dp(12)
            setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, seta, null)
        })
        addView(Visual.texto(context, detalhe, 15f, Visual.TEXTO_2))   // auditoria 27/11: 14 era a única letra abaixo de 15
        isClickable = true; isFocusable = true
        setOnClickListener { toque() }
        if (segurar != null) setOnLongClickListener { segurar(); true }
        Visual.comoBotao(this, if (segurar != null) getString(R.string.cel_esquecer) else null)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
    }

    /** Seta "›" desenhada (sem imagem): vira "‹" sozinha em idioma da direita para a esquerda (setLayoutDirection do Android espelha o drawable). */
    private class Seta(cor: Int, private val lado: Int, espessura: Int) : android.graphics.drawable.Drawable() {
        private val tinta = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = cor; style = android.graphics.Paint.Style.STROKE; strokeWidth = espessura.toFloat()
            strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        override fun getIntrinsicWidth() = lado
        override fun getIntrinsicHeight() = lado * 2
        override fun isAutoMirrored() = true
        override fun draw(c: android.graphics.Canvas) {
            val r = bounds; val x = r.left.toFloat(); val y = r.exactCenterY()
            val p = android.graphics.Path().apply { moveTo(x, y - lado); lineTo(x + lado, y); lineTo(x, y + lado) }
            c.drawPath(p, tinta)
        }
        override fun setAlpha(a: Int) { tinta.alpha = a }
        override fun setColorFilter(f: android.graphics.ColorFilter?) { tinta.colorFilter = f }
        @Deprecated("Drawable") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** Escolhe 2 TVs e manda a cada uma a chave da outra (cifrado, pelo api.sofaly.tv). */
    private fun juntarTvs(tvs: List<Pareamento.Tv>) {
        val marcadas = BooleanArray(tvs.size)
        val rotulos = RelayCelular.joinLabels(tvs) { nomeDaCasa(it) }
        AlertDialog.Builder(this).setTitle(R.string.cel_juntar_tvs)
            .setMultiChoiceItems(rotulos.toTypedArray(), marcadas) { _, i, v -> marcadas[i] = v }
            .setPositiveButton(R.string.cel_juntar_ligar) { _, _ ->
                val escolha = tvs.indices.filter { marcadas[it] }
                if (escolha.size != 2) { avisar(getString(R.string.cel_juntar_duas)); return@setPositiveButton }
                val a = tvs[escolha[0]]; val b = tvs[escolha[1]]
                val nomeA = rotulos[escolha[0]]; val nomeB = rotulos[escolha[1]]
                val app = applicationContext
                Thread {
                    val ra = RelayCelular.tv(app, a); val rb = RelayCelular.tv(app, b)
                    // Caça 10/12/2026: uma exceção aqui (cifrar, Keystore) matava o app em vez de mostrar "falhou".
                    val ok = runCatching {
                        val m = if (ra != null && rb != null) RelayCelular.apresentar(ra, nomeA, rb, nomeB, System.currentTimeMillis()) else null
                        m != null && RelayCelular.enviar(app, a, m.first) && RelayCelular.enviar(app, b, m.second)
                    }.getOrDefault(false)
                    val texto = app.getString(if (ok) R.string.cel_juntar_pronto else R.string.cel_juntar_falhou, nomeA, nomeB)
                    ui.post {
                        // A tela que pediu pode ter sido recriada: quem está na frente agora mostra; sem tela, fica para o próximo onResume.
                        val alvo = ativa
                        if (alvo != null && alvo.naFrente && !alvo.isDestroyed) alvo.avisar(texto) else avisoPendente = texto
                    }
                }.start()
            }
            .setNegativeButton(android.R.string.cancel, null).mostrar()
    }

    private fun avisar(t: String) = AlertDialog.Builder(this).setMessage(t).setPositiveButton(android.R.string.ok, null).mostrar()

    private fun esquecer(tv: Pareamento.Tv) {
        AlertDialog.Builder(this).setTitle(tv.nome.ifEmpty { tv.ip }).setMessage(getString(R.string.cel_esquecer_explica) + "\n\n" + tv.ip)
            .setPositiveButton(R.string.cel_esquecer) { _, _ -> Tvs.esquecer(this, tv); desenhar() }
            .setNegativeButton(android.R.string.cancel, null).mostrar()
    }

    private fun abrir(tv: Pareamento.Tv, lido: Pareamento.Lido? = null, peloApp: Boolean = true) {
        // Viés 11/12/2026: o primeiro QR levava ao painel de ajustes, e o controle só aparecia voltando e tocando na TV.
        // Agora o app entra com o código e abre o controle; se a TV recusar ou não responder, o painel tenta como antes.
        if (peloApp && lido != null && compartilhado == null && Pareamento.controleAposQr(lido) && ApiTv.podeUsar(tv)) {
            ApiTv.emSegundoPlano {
                val entrou = ApiTv.entrarPeloQr(tv, lido.codigo)
                runOnUiThread { if (!isDestroyed) { if (entrou) abrir(tv) else abrir(tv, lido, peloApp = false) } }
            }
            return
        }
        // Ideia 14 (estudo global 20/11): TV pareada pelo QR e nada vindo do "Compartilhar" = o controle nativo. O painel
        // completo continua a 1 toque no canto do controle (e abre sozinho quando for preciso entrar com o PIN).
        if (lido == null && compartilhado == null && ApiTv.podeUsar(tv)) {
            startActivity(Intent(this, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv)))
            return
        }
        // Item 16 (Brainstorm 26/11): foto, vídeo, música ou arquivo vão pela tela de envio, não pelo painel.
        val arquivos = compartilhado?.let { arquivosDe(it) }.orEmpty()
        if (lido == null && arquivos.isNotEmpty()) {
            if (!ApiTv.podeUsar(tv)) { android.widget.Toast.makeText(this, R.string.cel_enviar_qr, android.widget.Toast.LENGTH_LONG).show(); return }
            val e = Intent(this, EnviarActivity::class.java).putExtra(EnviarActivity.EXTRA_CHAVE, Pareamento.chave(tv))
                .putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, ArrayList(arquivos))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Repassa a leitura que a galeria deu a esta tela (a permissão vem junto com a Intent, não com o app).
            e.clipData = android.content.ClipData.newRawUri("", arquivos[0]).apply { arquivos.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            compartilhado = null
            startActivity(e)
            return
        }
        val i = Intent(this, PainelActivity::class.java).putExtra(PainelActivity.EXTRA_IP, tv.ip)
            .putExtra(PainelActivity.EXTRA_CHAVE, Pareamento.chave(tv))
        if (lido != null) i.putExtra(PainelActivity.EXTRA_FRAGMENTO, Pareamento.fragmento(lido))
        compartilhado?.let { c ->
            i.putExtra(PainelActivity.EXTRA_TITULO, c.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty())
            i.putExtra(PainelActivity.EXTRA_TEXTO, c.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            // Arquivo compartilhado sem TV pareada (revisor 26/11): o QR leva ao painel para entrar com o PIN e o arquivo
            // se perdia. Fica guardado; ao voltar desta tela, tocar na TV manda pela tela de envio.
            if (arquivos.isEmpty()) compartilhado = null
        }
        startActivity(i)
    }

    /** Arquivos que vieram do "Compartilhar" (um no SEND, vários no SEND_MULTIPLE). Texto puro não tem. */
    @Suppress("DEPRECATION")
    private fun arquivosDe(c: Intent): List<android.net.Uri> = arquivosCompartilhados(c)

    // ---------------------------------------------------------------- QR

    private fun lerQr() {
        // Caça 27/11/2026: sem a câmera liberada, o leitor (ZXing) pedia sozinho e, se a pessoa negava, mostrava
        // "Barcode Scanner: the Android camera encountered a problem, restart the device", em inglês e falso.
        // O app pede antes e, se negarem, explica do seu jeito (CameraNegadaTest confere).
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), PEDIDO_CAMERA)
            return
        }
        abrirLeitor()
    }

    override fun onRequestPermissionsResult(pedido: Int, permissoes: Array<String>, resultados: IntArray) {
        super.onRequestPermissionsResult(pedido, permissoes, resultados)
        // Vazio = a pergunta foi fechada sem resposta (tocou fora): não insiste.
        if (pedido != PEDIDO_CAMERA || resultados.isEmpty()) return
        if (resultados[0] == PackageManager.PERMISSION_GRANTED) { abrirLeitor(); return }
        prefsPrimeiroUso().edit().putBoolean(NEGOU_CAMERA, true).apply()
        // Sem explicação sugerida o Android pode não perguntar mais (só os ajustes liberam), ou a pergunta só foi
        // fechada; ele não diz qual, então o aviso não afirma bloqueio (mesmo critério do painel).
        val semExplicacao = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        val d = AlertDialog.Builder(this).setNegativeButton(android.R.string.cancel, null)
        if (semExplicacao) d.setMessage(R.string.cel_camera_no_access).setPositiveButton(R.string.cel_abrir_ajustes) { _, _ ->
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        } else d.setMessage(R.string.cel_camera_negada).setPositiveButton(R.string.cel_enviar_de_novo) { _, _ -> lerQr() }
        d.mostrar()
    }

    private fun abrirLeitor() {
        val op = ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false)
            .setPrompt(getString(R.string.cel_aponte)).setOrientationLocked(true)
        // QrScannerActivity: em pé e com janela quadrada (a CaptureActivity do ZXing abre deitada, cara de leitor de barras).
        startActivityForResult(op.createScanIntent(this).setClass(this, QrScannerActivity::class.java), PEDIDO_QR)
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onActivityResult(pedido: Int, resultado: Int, dados: Intent?) {
        super.onActivityResult(pedido, resultado, dados)
        if (pedido != PEDIDO_QR || resultado != RESULT_OK) return
        tratarQr(dados?.getStringExtra(Intents.Scan.RESULT))
    }

    /** O texto do QR da TV (lido pelo leitor do app ou vindo do link aberto pela câmera comum): guarda a TV e abre o controle. */
    private fun tratarQr(texto: String?) {
        val lido = Pareamento.ler(texto)
        if (lido == null) {
            AlertDialog.Builder(this).setMessage(R.string.cel_qr_invalido).setPositiveButton(android.R.string.ok, null).mostrar()
            return
        }
        val salvas = Tvs.lista(this)
        // A mesma TV de antes: pelo nome no Tailscale (único), pelo id ou, numa casa só, pelo IP (se o id não diz que é
        // outra). Com várias casas o IP não basta (Pareamento.antigaDoQr).
        val antiga = Pareamento.antigaDoQr(salvas, lido)
        // Certificado diferente do que o app conhecia (TV renovou, ou um QR que não veio da TV): nada da TV antiga passa
        // para a nova. Esquece a entrada com a chave de aparelho e as do relay (senão a chave ia, sem PIN, para quem tem o
        // certificado novo) e não herda o nome no Tailscale (revisão de segurança 02/12/2026). O PIN é pedido de novo.
        val certificadoNovo = antiga != null && Pareamento.certificadoMudou(antiga, lido.fp)
        if (certificadoNovo) Tvs.esquecer(this, antiga!!)
        val herda = if (certificadoNovo) null else antiga
        fun salvar(casa: String) {
            // Várias casas e a TV não achada antes: na casa escolhida, a salva sem id naquele IP é ela (senão o QR lido
            // de novo, agora com id, duplicava a TV; revisor 02/12/2026). Com outro certificado vale o mesmo que acima:
            // ela é esquecida (chaves vão embora, nada se move) e a nova entra sem herdar nada.
            val achada = if (antiga == null) Pareamento.semIdNaCasa(salvas, lido.ip, casa) else null
            val trocou = achada != null && Pareamento.certificadoMudou(achada, lido.fp)
            if (trocou) Tvs.esquecer(this, achada!!)
            val h = herda ?: achada?.takeIf { !trocou }
            // O nome mostrado é inofensivo e fica; só id, nome no Tailscale e chaves não passam num certificado novo.
            val nome = achadas[lido.ip]?.first ?: h?.nome ?: antiga?.nome ?: achada?.nome ?: "TV"
            // Lido na tela da TV: este é o certificado em que o app passa a confiar (e só nele).
            val tv = Pareamento.Tv(nome, lido.ip, lido.fp.ifEmpty { h?.fp.orEmpty() }, lido.ts.ifEmpty { h?.ts.orEmpty() },
                lido.id.ifEmpty { h?.id.orEmpty() }, casa)
            Tvs.guardar(this, tv, h)
            abrir(tv, lido)
        }
        // TV conhecida, ou a primeira TV do app: sem pergunta. TV nova com outras já salvas: "Em qual casa fica?"
        if (antiga != null || salvas.isEmpty()) salvar(antiga?.casa.orEmpty()) else perguntarCasa(salvas) { salvar(it) }
    }

    /** Nome mostrado da casa ("" = a casa sem nome, "Casa"). */
    private fun nomeDaCasa(casa: String) = casa.ifEmpty { getString(R.string.cel_casa_padrao) }

    /** Escolher uma das casas salvas ou dar nome a uma nova (outra casa, a dos pais, a praia). */
    private fun perguntarCasa(salvas: List<Pareamento.Tv>, aoEscolher: (String) -> Unit) {
        val casas = Pareamento.casas(salvas)
        val itens = (casas.map { nomeDaCasa(it) } + getString(R.string.cel_casa_nova)).toTypedArray()
        AlertDialog.Builder(this).setTitle(R.string.cel_casa_qual).setItems(itens) { _, i ->
            if (i < casas.size) { aoEscolher(casas[i]); return@setItems }
            val campo = android.widget.EditText(this).apply { setHint(R.string.cel_casa_dica); isSingleLine = true }
            AlertDialog.Builder(this).setTitle(R.string.cel_casa_nova).setView(campo)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    // Sem nome, o nome da casa padrão ou o de uma casa existente (sem olhar maiúsculas): fica nela (não
                    // cria duas casas com o mesmo título na lista).
                    aoEscolher(Pareamento.casaDigitada(campo.text.toString(), casas, getString(R.string.cel_casa_padrao)))
                }
                .setNegativeButton(android.R.string.cancel, null).mostrar()
        }.setNegativeButton(android.R.string.cancel, null).mostrar()
    }

    /** Sem a busca na rede: o endereço da TV digitado à mão (só de rede doméstica) abre o painel com o PIN, como a TV achada. */
    private fun digitarIp() {
        // O hint é só um exemplo de endereço: sem nome o leitor de tela lia "192.168.1.20" como se fosse o rótulo do campo.
        val campo = android.widget.EditText(this).apply { hint = "192.168.1.20"; contentDescription = getString(R.string.cel_digitar_ip); isSingleLine = true; inputType = android.text.InputType.TYPE_CLASS_PHONE }
        AlertDialog.Builder(this).setTitle(R.string.cel_digitar_ip).setView(campo)
            .setPositiveButton(R.string.cel_abrir_pin) { _, _ ->
                val ip = campo.text.toString().trim()
                if (!Pareamento.privado(ip)) { avisar(getString(R.string.cel_ip_invalido)); return@setPositiveButton }
                abrir(Pareamento.Tv("TV", ip))
            }.setNegativeButton(android.R.string.cancel, null).mostrar()
    }

    // ---------------------------------------------------------------- mDNS

    private fun procurar() {
        buscaFalhou = false
        val m = getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        nsd = m
        val b = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { buscaCaiu(this) }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            // TV desligada ou fora da rede: sai da lista das achadas (antes ficava até fechar a tela e o toque não levava a nada).
            override fun onServiceLost(s: NsdServiceInfo) = tirarDasAchadas(s.serviceName)
            override fun onServiceFound(s: NsdServiceInfo) { ui.post { resolverEmFila(m, s) } }
        }
        busca = b
        try { m.discoverServices(TIPO_MDNS, NsdManager.PROTOCOL_DNS_SD, b) } catch (_: Exception) { buscaCaiu(b) }
    }

    /** Só a busca de agora: a falha atrasada de uma já trocada (saiu da tela e voltou) apagava a nova, que nunca mais parava. */
    private fun buscaCaiu(b: NsdManager.DiscoveryListener) { ui.post {
        if (busca !== b) return@post
        busca = null; buscaFalhou = true; desenhar()
    } }

    private fun tirarDasAchadas(servico: String) { ui.post {
        filaResolver.removeAll { it.serviceName == servico }
        resolvendo?.takeIf { it.servico.serviceName == servico }?.let { it.sumiu = true; it.desistir() }
        val ip = ipDoServico.remove(servico) ?: return@post
        // Outro serviço do mesmo aparelho (o Android renomeia com "(2)") ainda aponta para o ip: a TV continua aí.
        if (ipDoServico.values.none { it == ip } && achadas.remove(ip) != null) desenhar()
    } }

    /**
     * Uma resolução por vez (revisor 26/11): até o Android 13 a segunda resolveService ao mesmo tempo falha com
     * FAILURE_ALREADY_ACTIVE, e com duas TVs na rede só uma aparecia. Roda na thread da tela (a fila é dela).
     */
    private val filaResolver = ArrayDeque<NsdServiceInfo>()
    /** A resolução no ar; null = a fila pode andar. */
    private var resolvendo: Resolucao? = null

    private fun resolverEmFila(m: NsdManager, s: NsdServiceInfo) {
        if (filaResolver.none { it.serviceName == s.serviceName }) filaResolver.addLast(s)
        if (resolvendo == null) resolverProxima(m)
    }

    private fun resolverProxima(m: NsdManager) {
        if (isFinishing) return
        val r = Resolucao(m, filaResolver.removeFirstOrNull() ?: return)
        resolvendo = r
        ui.postDelayed(r.semResposta, ESPERA_RESOLVER_MS)
        try { @Suppress("DEPRECATION") m.resolveService(r.servico, r) } catch (_: Exception) { ui.post { r.acabou() } }
    }

    /**
     * Uma resolução. O Android pode nunca responder por um serviço que saiu da rede, e a fila ficava parada até fechar o
     * app: agora ela anda quando o serviço some, quando a tela sai da frente ou depois de [ESPERA_RESOLVER_MS]
     * (24/12/2026). A resposta que chega depois ainda vale (a TV aparece), mas não solta a fila outra vez.
     */
    private inner class Resolucao(private val m: NsdManager, val servico: NsdServiceInfo) : NsdManager.ResolveListener {
        val semResposta = Runnable { desistir() }
        /** O serviço saiu da rede com a resolução no ar: a resposta atrasada não o traz de volta. */
        var sumiu = false

        fun desistir() {
            if (Build.VERSION.SDK_INT >= 34) try { m.stopServiceResolution(this) } catch (_: Exception) {} // já tinha acabado: nada a parar
            acabou()
        }

        fun acabou() {
            if (resolvendo !== this) return
            ui.removeCallbacks(semResposta)
            resolvendo = null
            resolverProxima(m)
        }

        override fun onResolveFailed(s: NsdServiceInfo, e: Int) { ui.post { acabou() } }

        override fun onServiceResolved(s: NsdServiceInfo) {
            ui.post { acabou() }
            val ip = (if (Build.VERSION.SDK_INT >= 34) s.hostAddresses.firstOrNull { it is Inet4Address } else @Suppress("DEPRECATION") s.host)
                ?.hostAddress ?: return
            if (!Pareamento.privado(ip)) return
            val id = Pareamento.idValido(s.attributes["id"]?.let { String(it, Charsets.UTF_8) })
            val nome = Pareamento.nomeAnunciado(s.serviceName, s.attributes["nome"]?.let { String(it, Charsets.UTF_8) }, id)
            ui.post { if (!sumiu) achou(s.serviceName, ip, nome, id) }
        }
    }

    private fun achou(servico: String, ip: String, nome: String, id: String) {
        // Item 8: TV salva que mudou de IP segue sozinha, sem ler o QR de novo.
        Pareamento.seguir(Tvs.lista(this), id, ip)?.let { Tvs.guardar(this, it) }
        // Caça 27/11: a salva com o mesmo id passa a ter o nome que a TV anuncia (não fica "TV").
        Tvs.lista(this).firstOrNull { id.isNotEmpty() && it.id == id }?.let { Tvs.renomear(this, it, nome) }
        // A salva sem certificado que não seguiu o IP novo ainda entra aqui, para abrir com o PIN
        // (checklist 403, 03/12/2026; o desenhar filtra as já salvas com Pareamento.jaSalva).
        // A mesma TV com outro IP (o roteador deu outro endereço): a linha antiga sai, não ficam duas.
        ipDoServico.put(servico, ip)?.let { antigo -> if (antigo != ip && ipDoServico.values.none { it == antigo }) achadas.remove(antigo) }
        if (id.isNotEmpty()) achadas.entries.removeAll { it.key != ip && it.value.second == id }
        if (id.isEmpty() || Tvs.lista(this).none { it.id == id && (it.ip == ip || it.fp.isNotEmpty()) })
            achadas[ip] = nome.ifEmpty { ip } to id
        desenhar()
    }

    private fun parar() {
        // A busca nova acha tudo de novo ao voltar: nada fica esperando com a tela fora da frente. Antes do Android 14 não dá
        // para parar a resolução no ar, e outra por cima seria recusada: ela segue, com o prazo dela.
        filaResolver.clear()
        if (Build.VERSION.SDK_INT >= 34) resolvendo?.desistir()
        val b = busca ?: return
        busca = null
        try { nsd?.stopServiceDiscovery(b) } catch (_: Exception) {} // limpeza: se a busca já parou, não há o que fazer
    }
}

/** Arquivos que vieram do "Compartilhar" (um no SEND, vários no SEND_MULTIPLE); só content://, file:// de outro app seria ler arquivo alheio pelo caminho. Fora da Activity para os testes chamarem sem a tela. */
fun arquivosCompartilhados(c: Intent): List<android.net.Uri> = when (c.action) {
    Intent.ACTION_SEND_MULTIPLE -> c.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM).orEmpty()
    else -> listOfNotNull(c.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
}.filter { it.scheme == "content" }
