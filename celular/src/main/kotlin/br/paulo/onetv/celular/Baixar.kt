package br.paulo.onetv.celular

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.widget.Toast
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * Enviar e baixar arquivos no painel dentro do app (rodada 3 de depuração, 18/11/2026). O WebView sozinho não abre o
 * seletor de arquivos nem salva downloads: "Instalar APK", "Enviar arquivo", "Restaurar backup" e "Baixar" do painel
 * não faziam nada no celular.
 *
 * Baixar tem dois caminhos:
 *  - `blob:` (backup, OPML): só a página enxerga o blob, então o JS o lê e manda em pedaços base64 por [Ponte];
 *  - endereço da TV (arquivo da aba Arquivos): baixado aqui, com o cookie da sessão, aceitando no https de casa SÓ o
 *    certificado do QR (o mesmo [Pareamento.confere] do WebView). Nada é aceito "por fora" do que o WebView aceita.
 * O arquivo vai para Downloads pelo MediaStore (Android 10+, sem permissão).
 */
object Baixar {
    /** Os tipos do `accept` da página viram tipos MIME para o seletor; extensão sem tipo conhecido abre tudo. */
    fun tiposMime(accept: Array<String>?, porExtensao: (String) -> String?): Array<String> {
        val itens = accept.orEmpty().flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (itens.isEmpty()) return arrayOf("*/*")
        val tipos = itens.map { if ('/' in it) it else porExtensao(it.removePrefix(".")) }
        // Uma extensão sem tipo (ex.: .apks, .xapk) sumiria do seletor: nesse caso mostra tudo.
        if (tipos.any { it == null }) return arrayOf("*/*")
        return tipos.filterNotNull().distinct().toTypedArray()
    }

    /** Por onde um download do WebView segue. [NENHUM] = não dá para baixar: a pessoa recebe o aviso, nunca silêncio. */
    enum class Caminho { BLOB, DIRETO, NENHUM }

    /**
     * Só há ponte para `blob:` com a TV pareada pelo QR ([comPonte]); só o endereço da TV vai pelo download direto.
     * Antes, TV sem QR ou outro endereço descartavam o toque em "Baixar" sem dizer nada (revisão do celular 08/12/2026).
     */
    fun caminho(url: String, daTv: Boolean, comPonte: Boolean): Caminho = when {
        url.startsWith("blob:") -> if (comPonte) Caminho.BLOB else Caminho.NENHUM
        daTv -> Caminho.DIRETO
        else -> Caminho.NENHUM
    }

    /** Aviso "não consegui baixar" (o mesmo texto de qualquer falha de download). */
    fun avisarFalha(ctx: Context) { aviso(ctx, false, "") }

    /** Nome seguro para Downloads: sem pasta, sem caracteres de controle, nunca vazio. */
    fun nomeSeguro(bruto: String?): String {
        val n = (bruto ?: "").substringAfterLast('/').substringAfterLast('\\')
            .filter { it >= ' ' && it !in "<>:\"|?*" }.trim().trimStart('.').take(120)
        return n.ifEmpty { "arquivo" }
    }

    private fun aviso(ctx: Context, ok: Boolean, nome: String) = Handler(Looper.getMainLooper()).post {
        Toast.makeText(ctx, if (ok) ctx.getString(R.string.cel_baixado, nome) else ctx.getString(R.string.cel_baixar_falhou), Toast.LENGTH_LONG).show()
    }

    /** Cria o arquivo em Downloads (pendente até [fechar]). */
    private fun abrir(ctx: Context, nome: String, mime: String?): Pair<Uri, OutputStream>? {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, nome)
            put(MediaStore.Downloads.MIME_TYPE, mime?.takeIf { '/' in it } ?: "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return null
        val s = ctx.contentResolver.openOutputStream(uri) ?: run { ctx.contentResolver.delete(uri, null, null); return null }
        return uri to s
    }

    /**
     * Fecha e libera o arquivo ([ok]) ou o apaga. Devolve se ele ficou mesmo pronto em Downloads: com o disco cheio, o
     * fechar ou o liberar falham, e o aviso dizia "baixado" (ou o app caía, na thread do download direto; 24/12/2026).
     */
    private fun fechar(ctx: Context, uri: Uri, s: OutputStream, ok: Boolean): Boolean {
        val gravado = try { s.close(); true } catch (_: Exception) { false }
        val pronto = ok && gravado && try {
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) > 0
        } catch (_: Exception) { false }
        if (!pronto) try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {} // limpeza do arquivo parcial; se não apagar, o sistema recolhe depois
        return pronto
    }

    /** Arquivo servido pela TV: baixa aqui, em segundo plano. */
    /**
     * [aoCair] roda na tela quando a TV responde 401 (sessão do painel caída): o painel recarrega e mostra o PIN, como o
     * controle e o Transmitir já fazem; antes o aviso era "tente de novo", que não resolvia (09/12/2026).
     */
    fun direto(ctx: Context, tv: Pareamento.Tv, url: String, nome: String, mime: String?, aoCair: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        Thread({
            var ok = false
            var caiu = false
            var destino: Pair<Uri, OutputStream>? = null
            try {
                val u = URL(url)
                val c = u.openConnection() as HttpURLConnection
                if (c is HttpsURLConnection && u.host == tv.ip) {
                    // https de casa: certificado próprio da TV. Aceita só o do QR, como o WebView (onReceivedSslError).
                    val fixo = object : X509TrustManager {
                        override fun checkClientTrusted(chain: Array<X509Certificate>, tipo: String) = throw java.security.cert.CertificateException()
                        override fun checkServerTrusted(chain: Array<X509Certificate>, tipo: String) {
                            if (chain.isEmpty() || !Pareamento.confere(tv, chain[0].encoded)) throw java.security.cert.CertificateException("não é o certificado da TV")
                        }
                        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                    }
                    c.sslSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(fixo), null) }.socketFactory
                    c.hostnameVerifier = javax.net.ssl.HostnameVerifier { h, _ -> h == tv.ip }   // o certificado já foi fixado
                }
                // Sem seguir redirecionamento: o cookie da sessão do painel, posto à mão, iria junto para outro endereço.
                c.instanceFollowRedirects = false
                CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                c.connectTimeout = 15_000; c.readTimeout = 60_000
                try {
                    val codigo = c.responseCode
                    if (codigo == 401) caiu = true
                    if (codigo == 200) {
                        destino = abrir(app, nome, mime ?: c.contentType)
                        destino?.let { (_, s) -> c.inputStream.use { it.copyTo(s, 64 * 1024) }; ok = true }
                    }
                } finally { c.disconnect() }
            } catch (_: Exception) { ok = false }
            destino?.let { (uri, s) -> ok = fechar(app, uri, s, ok) }
            if (caiu) Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, app.getString(R.string.cel_ctrl_entrar), Toast.LENGTH_LONG).show()
                aoCair?.invoke()
            } else aviso(app, ok, nome)
        }, "Baixar").start()
    }

    /** JS que lê um `blob:` da página e o passa em pedaços para [Ponte]. */
    fun jsDoBlob(url: String, nome: String, mime: String?): String {
        fun q(s: String) = org.json.JSONObject.quote(s)
        return """(async function(){var id=-1;try{var r=await fetch(${q(url)});var b=await r.blob();
id=OneTvBaixar.inicio(window.__oneTvNome||${q(nome)},b.type||${q(mime ?: "")});window.__oneTvNome=null;if(id<0)return;
var t=393216;for(var i=0;i<b.size;i+=t){var a=new Uint8Array(await b.slice(i,i+t).arrayBuffer());var s='';
for(var j=0;j<a.length;j+=8192)s+=String.fromCharCode.apply(null,a.subarray(j,j+8192));OneTvBaixar.parte(id,btoa(s));}
OneTvBaixar.fim(id,true);}catch(e){OneTvBaixar.fim(id,false);}})()"""
    }

    /** Guarda o nome do `<a download>` antes do clique (o WebView não o repassa ao DownloadListener para `blob:`). */
    const val JS_NOME = "(function(){if(window.__oneTvClique)return;window.__oneTvClique=1;var c=HTMLAnchorElement.prototype.click;" +
        "HTMLAnchorElement.prototype.click=function(){if(this.download)window.__oneTvNome=this.download;return c.apply(this,arguments);};})()"

    /** Recebe o blob em pedaços. Só a página da TV fica no WebView ([PainelActivity] manda o resto ao navegador). */
    /**
     * [permitida] diz se a página aberta agora pode gravar: o WebView expõe a ponte a TODA página que carrega, e a TV
     * também abre em http (primeira configuração), onde qualquer aparelho da rede pode se passar pelo IP dela.
     */
    class Ponte(private val ctx: Context, private val permitida: () -> Boolean = { true }) {
        private val abertos = HashMap<Int, Triple<Uri, OutputStream, String>>()
        private var proximo = 1

        @JavascriptInterface @Synchronized fun inicio(nome: String?, mime: String?): Int {
            if (!permitida()) { aviso(ctx, false, ""); return -1 }   // página em http: sem gravar, mas com aviso
            val n = nomeSeguro(nome)
            val d = try { abrir(ctx, n, mime) } catch (_: Exception) { null } ?: run { aviso(ctx, false, n); return -1 }
            val id = proximo++
            abertos[id] = Triple(d.first, d.second, n)
            return id
        }

        @JavascriptInterface @Synchronized fun parte(id: Int, base64: String?) {
            val a = abertos[id] ?: return
            try { a.second.write(Base64.decode(base64 ?: "", Base64.DEFAULT)) } catch (_: Exception) { fim(id, false) }
        }

        /**
         * A tela fechou (ou a página foi embora) com um blob pela metade: fecha o fluxo e apaga o arquivo pendente, senão
         * ele ficava em Downloads como "pendente" e o fluxo aberto vazava (caça 09/12/2026).
         */
        @Synchronized fun abandonar() {
            for ((_, a) in abertos) fechar(ctx, a.first, a.second, false)
            abertos.clear()
        }

        @JavascriptInterface @Synchronized fun fim(id: Int, ok: Boolean) {
            val a = abertos.remove(id) ?: run { if (id < 0) aviso(ctx, false, ""); return }
            aviso(ctx, fechar(ctx, a.first, a.second, ok), a.third)
        }
    }
}
