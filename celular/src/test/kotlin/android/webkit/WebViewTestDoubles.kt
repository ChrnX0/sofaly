package android.webkit

// No pacote android.webkit só porque os construtores de WebResourceError e SslErrorHandler são do pacote (escondidos
// no SDK): os testes de fluxo do celular (checklist 406) chamam o WebViewClient do PainelActivity como o WebView faria.

/** Um erro de carregamento qualquer (o PainelActivity só olha se é do quadro principal). */
class TestWebResourceError(private val code: Int = WebViewClient.ERROR_HOST_LOOKUP, private val text: String = "net::ERR_NAME_NOT_RESOLVED") :
    WebResourceError() {
    override fun getErrorCode(): Int = code
    override fun getDescription(): CharSequence = text
}

/** Guarda a resposta do app ao erro de certificado: seguir ([proceeded]) ou parar ([cancelled]). */
class TestSslErrorHandler : SslErrorHandler() {
    var proceeded = false
    var cancelled = false
    override fun proceed() { proceeded = true }
    override fun cancel() { cancelled = true }
}
