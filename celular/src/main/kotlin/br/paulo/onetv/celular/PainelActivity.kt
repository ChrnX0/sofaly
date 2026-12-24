package br.paulo.onetv.celular

import android.annotation.SuppressLint
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.provider.Settings
import android.content.pm.PackageManager
import android.webkit.PermissionRequest
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.KeyEvent
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import br.paulo.tvlauncher.optText

/**
 * O painel da TV dentro do app (WebView). Só três coisas próprias:
 *  - certificado: no https de casa (porta 8444), aceita SÓ o certificado cuja impressão veio no QR da TV
 *    ([Pareamento.confere]). Qualquer outro erro de TLS, ou outro endereço, é recusado como num navegador.
 *  - volume: os botões de volume do celular apertam volume+/volume- na TV (a mesma rota do Controle do painel).
 *  - fora de casa: se a TV de casa não responde e a TV mandou o nome do Tailscale, tenta o https do Tailscale.
 *  - arquivos: o seletor do `<input type=file>` e os downloads ([Baixar]).
 *  - câmera e microfone: só para o https da TV pareada (o WebView nega calado se o app não responder).
 */
class PainelActivity : Activity() {
    companion object {
        const val EXTRA_IP = "ip"
        /** Pareamento.chave da TV salva (várias casas: o IP sozinho pode ser de outra casa). */
        const val EXTRA_CHAVE = "chave"
        const val EXTRA_FRAGMENTO = "fragmento"
        const val EXTRA_TITULO = "titulo"
        const val EXTRA_TEXTO = "texto"

        /** O que a página pode pedir e a permissão do Android que cada um precisa. */
        private val PERMISSOES = mapOf(
            PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA,
            PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO,
        )
    }

    private lateinit var web: WebView
    private var ponte: Baixar.Ponte? = null
    private lateinit var tv: Pareamento.Tv
    private var tentouFora = false
    /** A página aberta agora falhou? (o WebView chama onPageFinished também para a que falhou) */
    private var paginaFalhou = false
    /** Alguma página já abriu: ela recebeu o "Compartilhar" e o código do QR, que não vão de novo ([resto]). */
    private var entregue = false
    /** Houve falha desde a última página que abriu: o histórico guarda o endereço que não respondeu. */
    private var historicoComFalha = false
    private var certRecusado = false   // o https da TV foi recusado por causa da chave: o aviso diz isso, não "sem TV"
    private lateinit var semTvTexto: TextView
    // A página aberta agora é o https da TV (certificado fixado)? Só então a ponte de downloads grava. Lida pela ponte,
    // que roda fora da thread da tela.
    @Volatile private var paginaSegura = false
    /** Aviso próprio quando a TV não responde (no lugar da página de erro do WebView). */
    private lateinit var semTv: View
    /** Quem espera a resposta do seletor de arquivos aberto pela página (no máximo um por vez). */
    private var escolha: ValueCallback<Array<Uri>>? = null
    private val pedidoArquivo = 41
    /** Pedido de câmera/microfone da página esperando a resposta do Android (no máximo um por vez). */
    private var midia: PermissionRequest? = null
    private val pedidoMidia = 42
    private var aviso: AlertDialog? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Visual.atualizar(this)
        window.statusBarColor = Visual.FUNDO
        // Ícones escuros na barra de cima quando o fundo é claro (senão somem).
        window.navigationBarColor = Visual.FUNDO
        val ip = intent.getStringExtra(EXTRA_IP)
        // Checklist 403 (03/12/2026): a TV achada na rede (não salva) vem com a chave "ip:|<ip>". Procurar pelo IP aqui
        // pegava OUTRA TV salva que já usou aquele IP (outra casa, ou o roteador trocou os IPs) e abria o https dela com o
        // certificado dela: "outro certificado" e nunca a página do PIN. Com a chave, só a TV salva com ela; senão, o http.
        val chave = intent.getStringExtra(EXTRA_CHAVE)
        tv = Tvs.porChave(this, chave) ?: (if (chave == null) Tvs.porIp(this, ip) else null)
            ?: ip?.takeIf { Pareamento.privado(it) }?.let { Pareamento.Tv("TV", it) } ?: run { finish(); return }
        web = WebView(this).apply {
            setBackgroundColor(Visual.FUNDO)
            settings.javaScriptEnabled = true      // o painel é uma página com scripts
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = Cliente()
            webChromeClient = Seletor()
            // Ponte só de escrita em Downloads; só a TV carrega aqui (shouldOverrideUrlLoading manda o resto para fora).
            // Só com a TV pareada pelo QR (certificado fixado): uma "TV" achada pela rede pode ser qualquer aparelho
            // anunciando o nome, e com a ponte gravaria arquivos em Downloads sem a pessoa pedir.
            // E só grava com a página atual em https da TV (caça 01/12): o http da primeira configuração fica sem ponte.
            if (tv.fp.isNotEmpty()) addJavascriptInterface(Baixar.Ponte(applicationContext) { paginaSegura }.also { ponte = it }, "OneTvBaixar")
            setDownloadListener { url, _, disposicao, mime, _ ->
                val nome = Baixar.nomeSeguro(URLUtil.guessFileName(url, disposicao, mime))
                when (Baixar.caminho(url, daTv(Uri.parse(url)), tv.fp.isNotEmpty())) {
                    Baixar.Caminho.BLOB -> evaluateJavascript(Baixar.jsDoBlob(url, nome, mime), null)
                    Baixar.Caminho.DIRETO -> Baixar.direto(this@PainelActivity, tv, url, nome, mime) { if (!isDestroyed) web.reload() }
                    Baixar.Caminho.NENHUM -> Baixar.avisarFalha(this@PainelActivity)
                }
            }
        }
        CookieManager.getInstance().setAcceptCookie(true)
        // Caça 27/11/2026: sem a TV (desligada, outra rede), o WebView mostrava a própria página de erro: "Webpage not
        // available", o endereço do Tailscale (onetv-...) e "net::ERR_NAME_NOT_RESOLVED". Agora vai um aviso do app.
        semTv = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE
            setBackgroundColor(Visual.FUNDO)
            val m = Visual.dp(this@PainelActivity, 24); setPadding(m, m, m, m)
            semTvTexto = Visual.texto(this@PainelActivity, getString(R.string.cel_ctrl_sem_tv), 20f).apply { gravity = Gravity.CENTER }
            addView(semTvTexto, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = m })
            addView(Visual.botao(this@PainelActivity, getString(R.string.cel_enviar_de_novo)) { tentarDeNovo() }, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(FrameLayout(this).apply { addView(web, -1, -1); addView(semTv, -1, -1) })
        val endereco = primeiroEndereco()
        // Sessão caída e chave de aparelho guardada: entra sem PIN antes de abrir (revisor 26/11).
        if (tv.fp.isNotEmpty() && !endereco.startsWith("http://")) ApiTv.emSegundoPlano {
            val r = ApiTv.estado(tv)
            if (r.codigo == 200 && r.json?.optBoolean("logado") == false) ApiTv.reentrar(tv)
            // Caça 27/11: logado, a TV diz o próprio nome ("aparelho"); a lista deixa de mostrar "TV".
            if (r.codigo == 200) r.json?.optText("aparelho")?.let { Tvs.renomear(applicationContext, tv, it) }
            if (r.codigo == 200) Visual.guardarLook(applicationContext, r.json?.optText("visual"))   // tema da TV (28/11/2026)
            runOnUiThread { if (!isDestroyed) web.loadUrl(endereco) }
        } else web.loadUrl(endereco)
    }

    /** Casa + o código do QR (entrar sem PIN) e, se veio de "Compartilhar", o que mandar (o painel pergunta antes). */
    private fun primeiroEndereco(): String {
        // Primeira configuração: a TV ainda não tem https pronto para o assistente; o QR é http e vale assim.
        val primeira = intent.getStringExtra(EXTRA_FRAGMENTO).orEmpty().startsWith("#primeira=")
        return (if (primeira) "http://${tv.ip}:${Pareamento.PORTA_HTTP}/" else Pareamento.enderecoCasa(tv)) + resto()
    }

    /**
     * O que vai depois do endereço: a consulta do "Compartilhar" e o código do QR. Vale igual para o endereço de casa e o
     * de fora (24/12/2026: fora de casa o painel abria sem o link compartilhado). Vazio depois que uma página já abriu.
     */
    private fun resto(): String {
        if (entregue) return ""
        val fragmento = intent.getStringExtra(EXTRA_FRAGMENTO).orEmpty()
        val titulo = intent.getStringExtra(EXTRA_TITULO).orEmpty()
        val texto = intent.getStringExtra(EXTRA_TEXTO).orEmpty()
        val consulta = if (titulo.isEmpty() && texto.isEmpty()) "" else {
            val url = Regex("https?://\\S+").find(texto)?.value.orEmpty()
            "?titulo=" + Uri.encode(titulo) + "&texto=" + Uri.encode(if (url.isNotEmpty()) "" else texto) + "&url=" + Uri.encode(url)
        }
        return consulta + fragmento
    }

    /** "Tentar de novo" do aviso: casa primeiro, de novo, e o Tailscale depois. */
    private fun tentarDeNovo() {
        semTv.visibility = View.GONE
        tentouFora = false
        certRecusado = false
        web.loadUrl(primeiroEndereco())
    }

    private fun daTv(u: Uri): Boolean = Pareamento.daTv(tv, u.scheme, u.host, if (u.port == -1 && u.scheme == "https") 443 else if (u.port == -1) 80 else u.port)

    private inner class Seletor : WebChromeClient() {
        override fun onPermissionRequest(pedido: PermissionRequest) {
            val o = pedido.origin
            // Só o https da TV (certificado fixado, casa ou Tailscale): o http e qualquer outro endereço ficam sem.
            val recursos = pedido.resources.filter { it in PERMISSOES }
            if (o.scheme != "https" || !daTv(o) || tv.fp.isEmpty() || recursos.isEmpty()) { pedido.deny(); return }
            val faltam = recursos.map { PERMISSOES.getValue(it) }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (faltam.isEmpty()) { pedido.grant(recursos.toTypedArray()); return }
            midia?.deny()   // um pedido esquecido deixaria a página esperando para sempre
            midia = pedido
            requestPermissions(faltam.toTypedArray(), pedidoMidia)
        }

        override fun onPermissionRequestCanceled(pedido: PermissionRequest) { if (midia === pedido) midia = null }

        override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
            escolha?.onReceiveValue(null)   // um seletor esquecido aberto travaria o próximo clique da página
            escolha = cb
            val tipos = Baixar.tiposMime(p.acceptTypes) { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
            val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).apply {
                type = if (tipos.size == 1) tipos[0] else "*/*"
                if (tipos.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, tipos)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
            }
            return try { @Suppress("DEPRECATION") startActivityForResult(i, pedidoArquivo); true }
            catch (_: Exception) {
                // Sem gerenciador de arquivos o toque no "enviar" da página não fazia nada; agora o app diz por quê.
                escolha = null; cb.onReceiveValue(null)
                Toast.makeText(this@PainelActivity, R.string.cel_sem_seletor, Toast.LENGTH_LONG).show()
                true
            }
        }
    }

    override fun onRequestPermissionsResult(codigo: Int, permissoes: Array<String>, resultados: IntArray) {
        super.onRequestPermissionsResult(codigo, permissoes, resultados)
        if (codigo != pedidoMidia) return
        val pedido = midia ?: return
        midia = null
        // Confere o estado em vez da resposta: cobre a pergunta fechada sem resposta (resultados vazios).
        val dados = pedido.resources.filter { r -> PERMISSOES[r]?.let { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } == true }
        if (dados.isEmpty()) pedido.deny() else pedido.grant(dados.toTypedArray())
        // Negada e o Android não sugere explicar: pode ser bloqueio de vez ou só a pergunta fechada, e ele não diz qual.
        // Por isso o aviso não afirma "bloqueada": diz que não há acesso e oferece os ajustes para o caso de ele não perguntar.
        permissoes.firstOrNull {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(it)
        }?.let { avisarSemAcesso(it) }
    }

    private fun avisarSemAcesso(permissao: String) {
        if (isFinishing || isDestroyed) return
        aviso?.dismiss()
        aviso = AlertDialog.Builder(this)
            .setMessage(if (permissao == Manifest.permission.CAMERA) R.string.cel_camera_no_access else R.string.cel_mic_no_access)
            .setPositiveButton(R.string.cel_abrir_ajustes) { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onActivityResult(pedido: Int, resultado: Int, dados: Intent?) {
        if (pedido != pedidoArquivo) { @Suppress("DEPRECATION") super.onActivityResult(pedido, resultado, dados); return }
        val cb = escolha ?: return
        escolha = null
        val clip = dados?.clipData
        val uris = when {
            resultado != RESULT_OK -> null
            clip != null && clip.itemCount > 0 -> Array(clip.itemCount) { clip.getItemAt(it).uri }
            dados?.data != null -> arrayOf(dados.data!!)
            else -> null
        }
        cb.onReceiveValue(uris)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val sobe = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (sobe || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (e.action == KeyEvent.ACTION_DOWN) {
                // A mesma chamada do botão de volume do Controle do painel (cookie da sessão e X-Painel incluídos).
                val tecla = Pareamento.teclaDoVolume(sobe)
                web.evaluateJavascript("typeof chamar==='function'&&chamar('POST','/api/tela/tecla',{tecla:'$tecla'}).catch(()=>{})", null)
            }
            return true   // o volume do celular não muda
        }
        return super.dispatchKeyEvent(e)
    }

    @Deprecated("Activity simples, sem AndroidX")
    override fun onBackPressed() { if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed() }

    override fun onDestroy() {
        // Caça 10/12/2026: tela fechada com o seletor de arquivos aberto deixava o callback do WebView sem resposta.
        escolha?.onReceiveValue(null); escolha = null
        aviso?.dismiss()
        ponte?.abandonar(); if (::web.isInitialized) web.destroy(); super.onDestroy()
    }

    private inner class Cliente : WebViewClient() {
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, erro: SslError) {
            val u = Uri.parse(erro.url)
            val casa = u.scheme == "https" && u.host == tv.ip && u.port == Pareamento.PORTA_HTTPS
            val der = try { erro.certificate.x509Certificate?.encoded } catch (_: Exception) { null }
            if (casa && Pareamento.confere(tv, der)) { handler.proceed(); return }
            handler.cancel()
            if (casa) certRecusado = true
            // O aviso sai daqui: depois do cancel() o WebView não chama onReceivedError, e a tela ficava preta, sem dizer
            // nada e sem botão (Android 14 no emulador, 24/12/2026). Imagem de outro site recusada não é a chave da TV.
            if (daTv(u)) avisarChaveTrocada(view)
        }

        private fun avisarChaveTrocada(view: WebView) {
            paginaFalhou = true
            historicoComFalha = true
            view.stopLoading()
            semTvTexto.text = getString(R.string.cel_cert_outro)
            semTv.visibility = View.VISIBLE
        }

        // Só endereços da própria TV ficam no app; o resto (ajuda, sites) abre no navegador.
        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
            if (daTv(req.url)) return false
            if (Pareamento.abreFora(req.url.scheme)) try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, req.url)) }
                catch (_: Exception) { Toast.makeText(this@PainelActivity, R.string.cel_link_nao_abre, Toast.LENGTH_LONG).show() }
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            paginaSegura = url != null && url.startsWith("https://") && daTv(Uri.parse(url))
            paginaFalhou = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript(Baixar.JS_NOME, null)
            if (paginaFalhou) return
            entregue = true
            // Sem isto o Voltar ia para o endereço que não respondeu, e não para fora do painel.
            if (historicoComFalha) { historicoComFalha = false; view.clearHistory() }
        }

        override fun onReceivedError(view: WebView, req: WebResourceRequest, erro: WebResourceError) {
            if (!req.isForMainFrame) return
            paginaFalhou = true
            historicoComFalha = true
            if (certRecusado) {   // chave da TV mudou: tentar o Tailscale não adianta e "sem TV" seria a causa errada
                avisarChaveTrocada(view)
                return
            }
            semTvTexto.text = getString(R.string.cel_ctrl_sem_tv)
            val fora = Pareamento.enderecoFora(tv)
            if (!tentouFora && fora != null) {
                tentouFora = true
                view.loadUrl(fora + resto())   // fora de casa: o https do Tailscale (o celular precisa estar na conta Tailscale)
                return
            }
            view.stopLoading()
            semTv.visibility = View.VISIBLE
        }
    }
}
