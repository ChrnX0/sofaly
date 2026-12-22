package br.paulo.tvlauncher.settings

import android.os.Bundle
import android.content.pm.PackageManager
import android.app.Fragment
import android.Manifest
import android.app.Activity
import android.content.Context
import android.os.Build
import android.text.format.Formatter
import br.paulo.tvlauncher.DocumentIds
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvDocumentsProvider
import br.paulo.tvlauncher.TvDocumentsProvider.Companion.Item
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.panel.PainelArquivos
import br.paulo.tvlauncher.panel.PastaGravavel
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.takeSafe
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Escolher arquivo ou pasta na própria TV, pelo controle (21/12/2026; Paulo: "nada o que eu faça no celular pode faltar na
 * TV"). Porquê: fotos e vídeos do descanso, a foto do perfil e a lista de podcasts só entravam por um arquivo mandado do
 * celular. Para quê: pegar o arquivo de onde ele já está. Como: os mesmos lugares do seletor de documentos
 * ([TvDocumentsProvider]: memória da TV, pen drive e "Na rede"), em listas; VOLTAR sobe uma pasta.
 */
object FilePickOnTv {
    /** Linhas por vez: a lista cria uma vista por linha, e uma pasta de fotos passa de mil. */
    const val PAGINA = 60

    /** O que aparece numa pasta: as subpastas e, se há [extensoes], os arquivos desses tipos. Vazio = só pastas. Pura. */
    fun visiveis(itens: List<Item>, extensoes: Set<String>): List<Item> =
        itens.filter { it.pasta || it.nome.substringAfterLast('.', "").lowercase() in extensoes }

    /**
     * Nome que FotosProtetor e VideosProtetor aceitam: o mesmo ajuste que a página do painel faz antes de enviar (o que
     * não for letra, número, espaço, ponto, hífen ou sublinhado vira "_"). [reserva] = nome quando não sobra nada. Pura.
     */
    /** Copia [itens] em ordem até entrarem [cabem]; devolve quantos entraram. */
    fun <T> copiarAte(itens: List<T>, cabem: Int, parou: () -> Boolean, copiar: (Int, T) -> Boolean): Int {
        var ok = 0
        for ((i, item) in itens.withIndex()) {
            if (ok >= cabem || parou()) break   // um recusado não gasta vaga: segue até encher
            if (copiar(i, item)) ok++
        }
        return ok
    }

    fun nomeAceito(nome: String, reserva: String): String {
        val base = nome.substringBeforeLast('.').replace(Regex("""[^\p{L}\p{N} ._-]"""), "_").trimStart('.', ' ').takeSafe(90)
        return base.ifBlank { reserva } + "." + nome.substringAfterLast('.', "").lowercase()
    }

    /** Os [itens] que ainda não estão em [ja] (nome aceito, tamanho): "Adicionar todos" duas vezes não duplica nada. Pura. */
    fun novos(itens: List<Item>, ja: Collection<Pair<String, Long>>, reserva: String): List<Item> =
        itens.filter { (nomeAceito(it.nome, reserva) to it.tamanho) !in ja }

    /** Abre o arquivo [id], entrega o tamanho e o conteúdo a [usar] e fecha tudo. Rede e disco: nunca na thread da tela. */
    fun <T> ler(ctx: Context, id: DocumentIds.Id, usar: (Long, InputStream) -> T): T {
        if (id.tipo == DocumentIds.LOCAL) {
            val f = TvDocumentsProvider.arquivoLocal(ctx, id) ?: throw FileNotFoundException("fora da pasta")
            return f.inputStream().use { usar(f.length(), it) }
        }
        val c = TvDocumentsProvider.conta(ctx, id) ?: throw FileNotFoundException("conta")
        return Pastas.abrir(c).use { p ->
            val caminho = TvDocumentsProvider.caminhoRede(c, id)
            val tamanho = p.tamanho(caminho)   // antes de abrir: o FTP tem um canal só
            p.ler(caminho, 0).use { usar(tamanho, it) }
        }
    }

    /** Grava [texto] num arquivo novo de [pasta] e devolve o nome que ficou ("-2" se já existia). Fora da thread da tela. */
    fun gravar(ctx: Context, pasta: DocumentIds.Id, nome: String, texto: String): String {
        val id = pasta.filho(DocumentIds.nomeLivre(nome, TvDocumentsProvider.listar(ctx, pasta).map { it.nome }.toSet()))
        if (id.tipo == DocumentIds.LOCAL) {
            (TvDocumentsProvider.arquivoLocal(ctx, id) ?: throw FileNotFoundException("fora da pasta")).writeText(texto)
        } else {
            val c = TvDocumentsProvider.conta(ctx, id)?.takeIf { Pastas.gravavel(it) } ?: throw FileNotFoundException("só leitura")
            Pastas.abrir(c).use { p ->
                (p as PastaGravavel).escrever(TvDocumentsProvider.caminhoRede(c, id)).use { it.write(texto.toByteArray()) }
            }
        }
        return id.nome
    }
}

/** Lê algo local e rápido fora da thread da tela, sem caixa na frente. [aoLer] recebe null se falhou. */
internal fun <T : Any> Activity.foraDaTela(ler: () -> T?, aoLer: (T?) -> Unit) {
    Fundo.rodar("ler-na-tv") {
        val r = runCatching(ler).getOrNull()
        runOnUiThread { if (!isFinishing && !isDestroyed) aoLer(r) }
    }
}

/** Escolhe um arquivo de uma das [extensoes]; com [varios], cada pasta também oferece "Adicionar todos". */
internal fun Activity.arquivosNaTv(titulo: String, extensoes: Set<String>, varios: Boolean = false, aoEscolher: (List<Item>) -> Unit) =
    lugaresNaTv(Escolha(titulo, extensoes, varios, aoEscolher, null))

/** Escolhe uma pasta em que dá para gravar. */
internal fun Activity.pastaParaGravarNaTv(titulo: String, aoEscolher: (DocumentIds.Id) -> Unit) =
    lugaresNaTv(Escolha(titulo, emptySet(), false, {}, aoEscolher))

private class Escolha(val titulo: String, val extensoes: Set<String>, val varios: Boolean, val arquivos: (List<Item>) -> Unit,
                      val pasta: ((DocumentIds.Id) -> Unit)?) {
    /** O app já enxerga todos os arquivos? Sem isso o Android 11+ mostra as pastas vazias, sem dar erro. */
    var acesso = false
}

private fun Activity.lugaresNaTv(e: Escolha) {
    if (faltaPermissaoNoAndroid10()) {
        fragmentManager.beginTransaction().add(PedidoArquivos().also { it.aoPermitir = { lugaresNaTv(e) }; it.titulo = e.titulo }, null)
            .commitAllowingStateLoss()
        return
    }
    val app = applicationContext
    foraDaTela({ e.acesso = Build.VERSION.SDK_INT < 30 || PainelArquivos.temAcesso(); TvDocumentsProvider.lugares(app).filter { e.pasta == null || it.gravavel } }) { lidos ->
        val lugares = lidos.orEmpty()
        if (lugares.isEmpty()) { TvNotice.quick(this, e.titulo, getString(R.string.dp_vazia)); return@foraDaTela }
        fun mostrar(foco: Int) {
            Estilo.lista(this, e.titulo, lugares.map { l ->
                val info = l.resumo ?: l.livre?.let { getString(R.string.dp_livre, Formatter.formatShortFileSize(this, it)) }
                Estilo.comInfo(l.titulo, info.orEmpty())
            }, focoInicial = foco) { i -> abrirPasta(e, lugares[i].raiz, lugares[i].titulo) { mostrar(i) } }
        }
        // Um lugar só: não há o que escolher, e VOLTAR na primeira pasta fecha.
        if (lugares.size == 1) abrirPasta(e, lugares[0].raiz, lugares[0].titulo) {} else mostrar(0)
    }
}

private fun Activity.abrirPasta(e: Escolha, pasta: DocumentIds.Id, nome: String, voltar: () -> Unit) {
    val app = applicationContext
    val semAcesso = pasta.tipo == DocumentIds.LOCAL && !e.acesso
    val ler = {
        // Pede o acesso ao shell próprio, uma vez (na versão da Play, abre o aviso para a pessoa permitir).
        if (semAcesso) { if (PainelArquivos.garantirAcesso(app)) e.acesso = true else throw SecurityException("arquivos") }
        FilePickOnTv.visiveis(TvDocumentsProvider.listar(app, pasta), e.extensoes)
    }
    val aoLer = { itens: List<Item>? ->
        if (itens == null || (itens.isEmpty() && e.pasta == null)) {
            TvNotice.quick(this, nome, getString(if (itens == null) R.string.dp_erro else R.string.dp_vazia), 6)
            voltar()
        } else mostrarPasta(e, pasta, nome, itens, voltar)
    }
    // Só a rede e o pedido de acesso demoram para merecer a caixa "Verificando…" (num pen drive ela piscaria a cada pasta).
    if (pasta.tipo == DocumentIds.NET || semAcesso) lendoNaTv(nome, ler, aoLer) else foraDaTela(ler, aoLer)
}

private fun Activity.mostrarPasta(e: Escolha, pasta: DocumentIds.Id, nome: String, itens: List<Item>, voltar: () -> Unit,
                                  quantos: Int = FilePickOnTv.PAGINA, foco: Int = 0) {
    val linhas = ArrayList<Pair<CharSequence, (Int) -> Unit>>()
    fun linha(rotulo: CharSequence, aoClicar: (Int) -> Unit) { linhas.add(Pair(rotulo, aoClicar)) }
    e.pasta?.let { gravar -> linha(getString(R.string.dp_salvar_aqui)) { gravar(pasta) } }
    val arquivos = itens.filterNot { it.pasta }
    if (e.varios && arquivos.size > 1) linha(getString(R.string.tvf_todos, arquivos.size)) { e.arquivos(arquivos) }
    for (item in itens.take(quantos)) {
        if (item.pasta) linha("${item.nome}/") { i -> abrirPasta(e, item.id, item.nome) { mostrarPasta(e, pasta, nome, itens, voltar, quantos, i) } }
        else linha(Estilo.comInfo(item.nome, Formatter.formatShortFileSize(this, item.tamanho))) { e.arquivos(listOf(item)) }
    }
    if (itens.size > quantos) linha(getString(R.string.tvf_mais)) { i ->
        mostrarPasta(e, pasta, nome, itens, voltar, quantos + FilePickOnTv.PAGINA, i)
    }
    Estilo.lista(this, nome, linhas.map { it.first }, focoInicial = foco, aoVoltar = voltar) { i -> linhas[i].second(i) }
}

private val PERMISSOES_ANDROID_10 = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

/** Só o Android 10 (o app começa nele): do 11 em diante vale o "acesso a todos os arquivos". */
private fun Activity.faltaPermissaoNoAndroid10() =
    Build.VERSION.SDK_INT < 30 && PERMISSOES_ANDROID_10.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

/**
 * Pede a permissão de arquivos e volta a quem pediu. É um fragmento para servir a qualquer tela que abre o seletor, sem
 * cada uma tratar a resposta.
 */
@Suppress("DEPRECATION")
class PedidoArquivos : Fragment() {
    var aoPermitir: (() -> Unit)? = null
    var titulo: String = ""

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null) requestPermissions(PERMISSOES_ANDROID_10, 1)
    }

    override fun onRequestPermissionsResult(codigo: Int, permissoes: Array<out String>, resultados: IntArray) {
        val tela = activity ?: return
        fragmentManager?.beginTransaction()?.remove(this)?.commitAllowingStateLoss()
        if (resultados.isNotEmpty() && resultados.all { it == PackageManager.PERMISSION_GRANTED }) aoPermitir?.invoke()
        else TvNotice.quick(tela, titulo, getString(R.string.dp_erro), 6)
    }
}
