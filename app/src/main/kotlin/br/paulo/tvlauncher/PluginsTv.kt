package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.content.Context
import android.content.Intent
import android.net.Uri
import br.paulo.tvlauncher.home.PacoteIcones
import br.paulo.tvlauncher.home.PluginWidgetsTv
import br.paulo.tvlauncher.screensaver.PluginCartao
import br.paulo.tvlauncher.screensaver.PluginCatalog
import br.paulo.tvlauncher.screensaver.PluginTile
import br.paulo.tvlauncher.screensaver.WallpaperPlugins
import br.paulo.tvlauncher.screensaver.ExtensionHealth
import br.paulo.tvlauncher.settings.Planos
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import br.paulo.tvlauncher.image.Images

/**
 * Plugins de terceiros na HOME (degrau 3, 16/11/2026). O contrato e as regras puras estão em [PluginCartao]; aqui é a
 * parte Android: achar os plugins instalados, guardar o OK do dono por (pacote, certificado) e ler o cartão de cada um.
 *
 * Segurança, em ordem: (1) nada aparece sem o OK do dono, dado nesta TV com o PIN parental (Configurações › Aparência ›
 * Plugins); (2) o OK vale só para o certificado que assinou o plugin quando o dono aceitou, então um APK trocado por
 * outro de mesmo nome perde o lugar; (3) cada leitura tem 2 s de prazo, fora da thread da tela, para um plugin lento não
 * travar a HOME; (4) o launcher só RECEBE dados do plugin, nunca manda nada para ele.
 */
object PluginsTv {
    private const val PREFS = "plugins"
    private const val PRAZO_MS = 2_000L

    // ---- Vitrine (24/11/2026): a lista do servidor, guardada; sem ela, a embutida (PluginCatalog.parse explica as regras).
    private const val VITRINE = "plugin_catalog"

    /** A vitrine atual. Não acessa a rede. */
    fun vitrine(ctx: Context): List<PluginCatalog.Entrada> =
        PluginCatalog.parse(ctx.getSharedPreferences(VITRINE, Context.MODE_PRIVATE).getString("json", null), idioma())
            ?: PluginCatalog.LISTA

    private fun idioma() = PluginCatalog.idioma(java.util.Locale.getDefault().language)

    /** Texto da linha da vitrine: o do app (traduzido) ou o que veio do servidor. */
    fun descricao(ctx: Context, e: PluginCatalog.Entrada): String = if (e.descricao != 0) ctx.getString(e.descricao) else e.texto.orEmpty()

    /** Pergunta ao servidor no máximo 1 vez por dia (fora da thread da tela). Falhou: fica a lista que já havia. */
    fun atualizarVitrine(ctx: Context) {
        val p = ctx.getSharedPreferences(VITRINE, Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - p.getLong("quando", 0) < PluginCatalog.REFRESH_MS) return
        p.edit().putLong("quando", System.currentTimeMillis()).apply()
        val texto = br.paulo.tvlauncher.player.AddonsTv.baixar(PluginCatalog.URL) ?: return
        if (PluginCatalog.parse(texto, idioma()) != null) p.edit().putString("json", texto).apply()
        PluginCatalog.bloqueados(texto)?.let { aplicarBloqueio(ctx, it) }
    }

    /** Desliga em todo lugar os pacotes que acabaram de entrar na lista de bloqueio (cartão, botão, fundo, ícones). */
    fun aplicarBloqueio(ctx: Context, lista: Set<String>) {
        for (pac in ExtensionHealth.definirBloqueados(ctx, lista)) {
            definir(ctx, pac, false)
            PluginTilesTv.definir(ctx, pac, false)
            PluginWidgetsTv.removerPacote(ctx, pac)
            WallpaperPlugins.escolhido(ctx)?.takeIf { it.pacote == pac }?.let { WallpaperPlugins.parar(ctx, it) }
            if (PacoteIcones.escolhido(ctx) == pac) PacoteIcones.escolher(ctx, "")
            runCatching { br.paulo.tvlauncher.panel.PainelArmazem.registrar(ctx, "sofy", "plugin desligado pela Sofaly (problema conhecido)", "ok") }
        }
    }

    /** Subtítulo de um plugin desligado pela Sofaly ou pela guarda de saúde; null = nenhum dos dois. */
    fun motivoDesligado(ctx: Context, pacote: String): String? = when {
        ExtensionHealth.bloqueado(ctx, pacote) -> ctx.getString(R.string.ext_off_blocked)
        ExtensionHealth.desligadoEm(ctx, pacote) > 0 -> ctx.getString(R.string.ext_off_health)
        else -> null
    }

    data class Instalado(val pacote: String, val autoridade: String, val nome: String)

    /** Plugins instalados (qualquer app com um provider que responde a [acao]; padrão: cartão). */
    fun instalados(ctx: Context, acao: String = PluginCartao.ACAO): List<Instalado> {
        val pm = ctx.packageManager
        return runCatching { pm.queryIntentContentProviders(Intent(acao), 0) }.getOrDefault(emptyList())
            .mapNotNull { r ->
                val p = r.providerInfo ?: return@mapNotNull null
                if (!p.exported || p.packageName == ctx.packageName) return@mapNotNull null
                // Um provider pode ter várias autoridades ("a;b"): usamos a primeira.
                val aut = p.authority?.split(';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Instalado(p.packageName, aut, runCatching { p.applicationInfo.loadLabel(pm).toString() }.getOrDefault(p.packageName))
            }.distinctBy { it.pacote }.sortedBy { it.nome.lowercase() }
    }

    /** SHA-256 (hex) do certificado que assina [pacote], ou null (app sumiu ou tem mais de um assinante). */
    fun certificado(ctx: Context, pacote: String): String? = Sha256.signingCert(ctx, pacote)

    fun permitidos(ctx: Context): Map<String, String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun permitido(ctx: Context, pacote: String): Boolean = PluginCartao.permitido(permitidos(ctx), pacote, certificado(ctx, pacote))

    /** Liga (com o certificado de agora) ou desliga um plugin. Ligar só vale até [PluginCartao.MAX_PLUGINS]. */
    fun definir(ctx: Context, pacote: String, ligado: Boolean): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!ligado) { prefs.edit().remove(pacote).apply(); return true }
        if (ExtensionHealth.bloqueado(ctx, pacote)) return false
        val cert = certificado(ctx, pacote) ?: return false
        if (permitidos(ctx).count { it.key != pacote } >= PluginCartao.MAX_PLUGINS) return false
        prefs.edit().putString(pacote, cert).apply()
        ExtensionHealth.perdoar(ctx, pacote)
        return true
    }

    private val leitor = Executors.newCachedThreadPool { r -> Thread(r, "Plugin").apply { isDaemon = true } }

    /** Os cartões dos plugins permitidos (no máximo 3). Bloqueia até 2 s por plugin: chamar FORA da thread da tela. */
    fun cartoes(ctx: Context): List<PluginCartao.Cartao> {
        val ok = permitidos(ctx)
        if (ok.isEmpty() || !Planos.permite(ctx, Planos.Recurso.PLUGINS)) return emptyList()   // plano: Pro
        return instalados(ctx).filter { PluginCartao.permitido(ok, it.pacote, certificado(ctx, it.pacote)) }
            .take(PluginCartao.MAX_PLUGINS).mapNotNull { p ->
                val inicio = android.os.SystemClock.elapsedRealtime()
                val f = leitor.submit<Pair<Boolean, PluginCartao.Cartao?>> { ler(ctx, p) }
                val r = runCatching { f.get(PRAZO_MS, TimeUnit.MILLISECONDS) }.getOrElse { f.cancel(true); false to null }
                // Guarda de saúde: sem resposta no prazo ou erro conta falha (cartão vazio é resposta válida); seguidas, desliga.
                if (ExtensionHealth.registrar(ctx, p.pacote, r.first, android.os.SystemClock.elapsedRealtime() - inicio)) definir(ctx, p.pacote, false)
                r.second
            }
    }

    /** (respondeu, cartão): respondeu = o provider atendeu (mesmo sem linha); false = erro ou provider sumido. */
    private fun ler(ctx: Context, p: Instalado): Pair<Boolean, PluginCartao.Cartao?> = runCatching {
        val uri = Uri.parse("content://${p.autoridade}/${PluginCartao.CAMINHO}")
        // Sem projeção (todas as colunas): um plugin v1 feito com SQLite recusaria as colunas novas da v2 (world, image).
        val cursor = ctx.contentResolver.query(uri, null, null, null, null) ?: return false to null
        cursor.use { c ->
            if (!c.moveToFirst()) return true to null
            val linha = PluginCartao.COLUNAS.associateWith { col ->
                val i = c.getColumnIndex(col)
                if (i < 0) null else runCatching { c.getString(i) }.getOrNull()
            }
            // Imagem (v2) só de um provider do PRÓPRIO plugin: outra autoridade sai (o cartão fica, sem imagem).
            val c0 = PluginCartao.limpar(p.pacote, linha)
            val c1 = c0?.imagem?.let { u ->
                val dono = runCatching { ctx.packageManager.resolveContentProvider(PluginCartao.autoridade(u), 0)?.packageName }.getOrNull()
                if (dono == p.pacote) c0 else c0.copy(imagem = null)
            } ?: c0
            true to c1
        }
    }.getOrDefault(false to null)

    /** A imagem do cartão (v2), reduzida a no máximo 256 px, com o mesmo prazo de 2 s. FORA da thread da tela. */
    fun imagem(ctx: Context, c: PluginCartao.Cartao): android.graphics.drawable.Drawable? {
        val u = c.imagem ?: return null
        val f = leitor.submit<android.graphics.Bitmap?> {
            val uri = Uri.parse(u)
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { Images.decodeStream("PluginsTv", it, null, o) }
            if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return@submit null
            var amostra = 1
            while (maxOf(o.outWidth, o.outHeight) / (amostra * 2) >= 256) amostra *= 2
            ctx.contentResolver.openInputStream(uri)?.use {
                Images.decodeStream("PluginsTv", it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = amostra })
            }
        }
        val b = runCatching { f.get(PRAZO_MS, TimeUnit.MILLISECONDS) }.getOrElse { f.cancel(true); null } ?: return null
        return android.graphics.drawable.BitmapDrawable(ctx.resources, b)
    }

    /** Abre a ação do cartão, sempre presa ao pacote do plugin (sem componente nem seletor), ou o próprio app. */
    fun abrir(ctx: Context, c: PluginCartao.Cartao) {
        val i = c.acao?.let { runCatching { Intent.parseUri(it, Intent.URI_INTENT_SCHEME) }.getOrNull() }?.apply {
            component = null; selector = null; setPackage(c.pacote)
        } ?: ctx.packageManager.getLeanbackLaunchIntentForPackage(c.pacote) ?: ctx.packageManager.getLaunchIntentForPackage(c.pacote)
        ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }
}

/**
 * Botões de outros apps no painel rápido ([PluginTile], 24/11/2026). Mesmas regras dos cartões: OK do dono com PIN
 * preso ao certificado, no máximo [PluginTile.MAX], prazo de 2 s por leitura/clique fora da thread da tela, guarda de
 * saúde. O OK fica em prefs próprias: ligar o cartão de um app não liga o botão dele, e vice-versa.
 */
object PluginTilesTv {
    private const val PREFS = "plugin_tiles"
    private const val PRAZO_MS = 2_000L
    private val leitor = Executors.newCachedThreadPool { r -> Thread(r, "PluginTile").apply { isDaemon = true } }

    fun instalados(ctx: Context) = PluginsTv.instalados(ctx, PluginTile.ACAO)

    private fun permitidos(ctx: Context): Map<String, String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    fun permitido(ctx: Context, pacote: String): Boolean = PluginCartao.permitido(permitidos(ctx), pacote, PluginsTv.certificado(ctx, pacote))

    fun definir(ctx: Context, pacote: String, ligado: Boolean): Boolean {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!ligado) { prefs.edit().remove(pacote).apply(); return true }
        if (ExtensionHealth.bloqueado(ctx, pacote)) return false
        val cert = PluginsTv.certificado(ctx, pacote) ?: return false
        if (permitidos(ctx).count { it.key != pacote } >= PluginTile.MAX) return false
        prefs.edit().putString(pacote, cert).apply()
        ExtensionHealth.perdoar(ctx, pacote)
        return true
    }

    private fun comPrazo(ctx: Context, pacote: String, tarefa: () -> Pair<Boolean, PluginTile.Botao?>): PluginTile.Botao? {
        val inicio = android.os.SystemClock.elapsedRealtime()
        val f = leitor.submit<Pair<Boolean, PluginTile.Botao?>> { tarefa() }
        val r = runCatching { f.get(PRAZO_MS, TimeUnit.MILLISECONDS) }.getOrElse { f.cancel(true); false to null }
        if (ExtensionHealth.registrar(ctx, pacote, r.first, android.os.SystemClock.elapsedRealtime() - inicio)) definir(ctx, pacote, false)
        return r.second
    }

    private fun ler(ctx: Context, p: PluginsTv.Instalado): Pair<Boolean, PluginTile.Botao?> = runCatching {
        val cursor = ctx.contentResolver.query(Uri.parse("content://${p.autoridade}/${PluginTile.CAMINHO}"), PluginTile.COLUNAS, null, null, null)
            ?: return false to null
        cursor.use { c ->
            if (!c.moveToFirst()) return true to null
            true to PluginTile.limpar(p.pacote, PluginTile.COLUNAS.associateWith { col ->
                val i = c.getColumnIndex(col); if (i < 0) null else runCatching { c.getString(i) }.getOrNull()
            })
        }
    }.getOrDefault(false to null)

    /** Os botões ligados (no máximo [PluginTile.MAX]), com a autoridade para o clique. FORA da thread da tela. */
    fun botoes(ctx: Context): List<Pair<PluginsTv.Instalado, PluginTile.Botao>> {
        val ok = permitidos(ctx)
        if (ok.isEmpty() || !Planos.permite(ctx, Planos.Recurso.PLUGINS)) return emptyList()
        return instalados(ctx).filter { PluginCartao.permitido(ok, it.pacote, PluginsTv.certificado(ctx, it.pacote)) }
            .take(PluginTile.MAX).mapNotNull { p -> comPrazo(ctx, p.pacote) { ler(ctx, p) }?.let { p to it } }
    }

    /** OK no botão: o app faz a ação dele; devolve a linha nova (ou null se ele não respondeu). FORA da thread da tela. */
    fun clicar(ctx: Context, p: PluginsTv.Instalado): PluginTile.Botao? = comPrazo(ctx, p.pacote) {
        val uri = Uri.parse("content://${p.autoridade}/${PluginTile.CAMINHO}")
        val feito = runCatching { ctx.contentResolver.call(uri, PluginTile.METODO_CLIQUE, null, null); true }.getOrDefault(false)
        if (!feito) false to null else ler(ctx, p)
    }
}
