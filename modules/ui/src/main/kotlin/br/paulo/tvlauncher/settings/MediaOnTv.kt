package br.paulo.tvlauncher.settings

import android.app.Activity
import android.text.format.Formatter
import android.view.Gravity
import android.widget.ImageView
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvDocumentsProvider.Companion.Item
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.family.FotoPerfil
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.VideosProtetor
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/*
 * Fotos e vídeos do descanso de tela e a foto do perfil, na própria TV (21/12/2026). O painel do celular só mandava o
 * arquivo; as regras (tipo, tamanho, espaço, nome) são as mesmas: quem grava é FotosProtetor, VideosProtetor e FotoPerfil.
 */

private val IMAGENS = setOf("jpg", "jpeg", "png", "webp")
private val VIDEOS = setOf("mp4", "m4v", "mov", "webm", "mkv")

/** A lista do que já está no descanso: adicionar, ver e apagar. [aoMudar] atualiza a contagem da linha das Configurações. */
internal fun ConfigLauncherActivity.midiasNaTv(video: Boolean, foco: Int = 0, quantos: Int = FilePickOnTv.PAGINA, aoMudar: () -> Unit) {
    val app = applicationContext
    val titulo = getString(if (video) R.string.tvf_videos else R.string.tvf_fotos)
    fun denovo(f: Int = 0) = midiasNaTv(video, f, quantos, aoMudar)
    foraDaTela({ (if (video) VideosProtetor.listar(app) else FotosProtetor.listar(app)).map { it to it.length() } }) { lidos ->
        val arquivos = lidos.orEmpty()
        val linhas = ArrayList<CharSequence>()
        linhas += getString(R.string.tvm_adicionar)
        linhas += getString(R.string.cfg_no_celular)
        arquivos.take(quantos).mapTo(linhas) { (f, n) -> Estilo.comInfo(f.name, Formatter.formatShortFileSize(this, n)) }
        if (arquivos.size > quantos) linhas += getString(R.string.tvf_mais)
        Estilo.lista(this, titulo, linhas, focoInicial = foco.coerceIn(0, linhas.size - 1), entrar = foco == 0) { i ->
            val f = arquivos.getOrNull(i - 2)?.first
            when {
                i == 0 -> arquivosNaTv(titulo, if (video) VIDEOS else IMAGENS, varios = true) { itens ->
                    guardarMidias(titulo, video, itens, arquivos.map { it.first.name to it.second }) { aoMudar(); denovo() }
                }
                i == 1 -> abrirQrPainel(DestinoPainel.FOTOS, titulo)
                i - 2 >= quantos || f == null -> midiasNaTv(video, i, quantos + FilePickOnTv.PAGINA, aoMudar)
                else -> verMidia(f, video, { denovo(i) }) {
                    foraDaTela({ if (video) VideosProtetor.apagar(app, f.name) else FotosProtetor.apagar(app, f.name) }) { aoMudar(); denovo(i) }
                }
            }
        }
    }
}

/** Antes de apagar, a foto aparece (nome de arquivo de câmera não diz qual é). Vídeo: só o nome. */
private fun Activity.verMidia(f: File, video: Boolean, aoVoltar: () -> Unit, apagar: () -> Unit) {
    if (video) {
        Estilo.lista(this, f.name, listOf(getString(R.string.cl_apagar)), aoVoltar = aoVoltar) { apagar() }
        return
    }
    val m = resources.displayMetrics
    val (l, a) = m.widthPixels / 2 to m.heightPixels / 2
    foraDaTela({ FotosProtetor.carregar(f, l, a) }) { foto ->
        val c = CaixaTv(this).setTitle(f.name)
            .setPositiveButton(getString(R.string.cl_apagar)) { _, _ -> apagar() }
            .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> aoVoltar() }
            .setOnCancelListener { aoVoltar() }
        if (foto != null) c.setView(ImageView(this).apply {
            adjustViewBounds = true; maxWidth = l; maxHeight = a; scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(foto)
        })
        c.show()
    }
}

private fun ConfigLauncherActivity.guardarMidias(titulo: String, video: Boolean, itens: List<Item>, ja: List<Pair<String, Long>>, aoFim: () -> Unit) {
    val app = applicationContext
    val reserva = if (video) "video" else "foto"
    val novos = FilePickOnTv.novos(itens, ja, reserva)
    val cabem = ((if (video) VideosProtetor.MAXIMO_VIDEOS else FotosProtetor.MAXIMO_FOTOS) - ja.size).coerceAtLeast(0)
    copiarNaTv(titulo, novos, cabem = cabem, copiar = { item, corpo, tamanho ->
        val nome = FilePickOnTv.nomeAceito(item.nome, reserva)
        (if (video) VideosProtetor.receber(app, nome, tamanho, corpo) else FotosProtetor.receber(app, nome, tamanho, corpo)) == null
    }) { copiados, parou ->
        val ok = copiados + itens.size - novos.size
        TvNotice.quick(this, titulo, getString(R.string.tvf_contagem, ok, itens.size) +
            if (ok < itens.size && !parou) "\n" + getString(R.string.tvf_fora) else "", 8)
        if (ok == 0) { aoFim(); return@copiarNaTv }
        // Como no painel: sem o fundo "Fotos e vídeos passando" o que se escolheu nunca apareceria.
        if (SleepingHome.background(this) != SleepingHome.BG_PHOTOS) {
            SleepingHome.setBackground(this, SleepingHome.BG_PHOTOS)
            recarregarAba()
        }
        if (SettingsHost.homeDims(this)) perguntarModoDoDescanso(aoFim) else aoFim()
    }
}

/** A home só escurece: trocar para o descanso de tela ou manter. A mesma pergunta das fotos da rede (MidiaRedeFotos). */
private fun ConfigLauncherActivity.perguntarModoDoDescanso(aoFim: () -> Unit) {
    val modo = getString(R.string.sh_modo); val escurecer = getString(R.string.sh_modo_escurecer); val descanso = getString(R.string.sh_modo_descanso)
    Estilo.lista(this, getString(R.string.net_photos_dim_title),
        listOf(getString(R.string.net_photos_dim_switch, descanso), getString(R.string.net_photos_dim_keep, escurecer)),
        rodape = getString(R.string.net_photos_dim_text, modo, escurecer, descanso), aoVoltar = aoFim) { i ->
        if (i == 0) { SettingsHost.setHomeDims(this, false); recarregarAba() }
        aoFim()
    }
}

/** Para de ler quando a pessoa cancela: quem recebe apaga o próprio temporário e nada fica pela metade. */
private class LeituraCancelavel(corpo: InputStream, private val parou: AtomicBoolean) : FilterInputStream(corpo) {
    private fun conferir() { if (parou.get()) throw IOException("cancelado") }
    override fun read(): Int { conferir(); return super.read() }
    override fun read(b: ByteArray, off: Int, len: Int): Int { conferir(); return super.read(b, off, len) }
}

/** Copia [itens] um a um com "3 / 12" na tela. [aoFim] recebe quantos entraram e se a pessoa cancelou. */
private fun Activity.copiarNaTv(titulo: String, itens: List<Item>, copiar: (Item, InputStream, Long) -> Boolean, cabem: Int = itens.size,
                                aoFim: (Int, Boolean) -> Unit) {
    if (itens.isEmpty() || cabem <= 0) { aoFim(0, false); return }
    val app = applicationContext
    val parou = AtomicBoolean(false)
    val passo = Estilo.texto(this, Estilo.Papel.CORPO, "1 / ${itens.size}").apply { gravity = Gravity.CENTER }
    val caixa = CaixaTv(this).setTitle(titulo).setView(passo)
        .setNegativeButton(getString(R.string.cl_cancelar)) { _, _ -> parou.set(true) }
        .setOnCancelListener { parou.set(true) }.show()
    Fundo.rodar("copiar-na-tv") {
        val total = FilePickOnTv.copiarAte(itens, cabem, { parou.get() }) { i, item ->
            runOnUiThread { passo.text = "${i + 1} / ${itens.size}" }
            runCatching {
                FilePickOnTv.ler(app, item.id) { tamanho, corpo -> copiar(item, LeituraCancelavel(corpo, parou), tamanho) }
            }.getOrDefault(false)
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            caixa.dismiss()
            aoFim(total, parou.get())
        }
    }
}

/** A foto da bolinha do perfil a partir de um arquivo (a da conta Google continua na linha "Buscar foto da conta"). */
internal fun ConfigLauncherActivity.fotoPerfilNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvf_foto_perfil)
    foraDaTela({
        val todos = Perfil.perfis(app)
        todos.map { Triple(it, Perfil.nome(app, it), FotoPerfil.arquivo(app, it, todos) != null) }
    }) { lidos ->
        val perfis = lidos.orEmpty()
        val conhecidos = perfis.map { it.first }
        fun escolher(p: Triple<String, String, Boolean>) = arquivosNaTv(titulo, IMAGENS) { itens ->
            copiarNaTv(titulo, itens, { _, corpo, tamanho ->
                FotoPerfil.receber(app, p.first, tamanho, corpo, manual = true, conhecidos = conhecidos) == null
            }) { ok, parou ->
                if (!parou) TvNotice.quick(this, titulo, getString(if (ok > 0) R.string.tvf_foto_ok else R.string.tvf_fora), 8)
            }
        }
        fun abrir(p: Triple<String, String, Boolean>) {
            if (!p.third) { escolher(p); return }
            Estilo.lista(this, p.second, listOf(getString(R.string.tvf_escolher), getString(R.string.cl_apagar))) { i ->
                if (i == 0) escolher(p)
                else foraDaTela({ FotoPerfil.remover(app, p.first, conhecidos) }) { TvNotice.quick(this, titulo, getString(R.string.tvf_foto_tirada), 6) }
            }
        }
        when (perfis.size) {
            0 -> aviso(getString(R.string.dp_vazia))
            1 -> abrir(perfis[0])
            else -> Estilo.lista(this, titulo, perfis.map { it.second }) { abrir(perfis[it]) }
        }
    }
}
