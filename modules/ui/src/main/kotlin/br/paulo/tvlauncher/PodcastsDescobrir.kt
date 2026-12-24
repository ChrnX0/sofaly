package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.PodcastAssuntos
import br.paulo.tvlauncher.listen.PodcastBusca
import br.paulo.tvlauncher.listen.Podcasts
import br.paulo.tvlauncher.settings.FilePickOnTv
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.arquivosNaTv
import br.paulo.tvlauncher.settings.fazendoNaTv
import br.paulo.tvlauncher.settings.lendoNaTv
import br.paulo.tvlauncher.settings.pastaParaGravarNaTv
import java.util.Locale

/*
 * Tela Podcasts: descobrir e seguir (G fase 5, 09/12/2026). Assuntos (21/11/2026), busca e Em alta (Pro), colar o
 * endereço e deixar de seguir. Saiu de PodcastsActivity.kt sem mudar nada no que faz; o resto da tela continua lá.
 */

/** "Humor · Cultura" (no máximo dois), ou null. */
internal fun PodcastsActivity.linhaAssuntos(temas: List<PodcastAssuntos.Assunto>): String? =
    temas.take(2).takeIf { it.isNotEmpty() }?.joinToString(" · ") { nomeAssunto(it) }

internal fun PodcastsActivity.nomeAssunto(a: PodcastAssuntos.Assunto): String = getString(when (a) {
    PodcastAssuntos.Assunto.NOTICIAS -> R.string.pod_ass_noticias
    PodcastAssuntos.Assunto.HUMOR -> R.string.pod_ass_humor
    PodcastAssuntos.Assunto.CIENCIA -> R.string.pod_ass_ciencia
    PodcastAssuntos.Assunto.TECNOLOGIA -> R.string.pod_ass_tecnologia
    PodcastAssuntos.Assunto.HISTORIA -> R.string.pod_ass_historia
    PodcastAssuntos.Assunto.NEGOCIOS -> R.string.pod_ass_negocios
    PodcastAssuntos.Assunto.SAUDE -> R.string.pod_ass_saude
    PodcastAssuntos.Assunto.ESPORTES -> R.string.pod_ass_esportes
    PodcastAssuntos.Assunto.CULTURA -> R.string.pod_ass_cultura
    PodcastAssuntos.Assunto.CRIMES -> R.string.pod_ass_crimes
    PodcastAssuntos.Assunto.TV_FILMES -> R.string.pod_ass_tv_filmes
    PodcastAssuntos.Assunto.MUSICA -> R.string.pod_ass_musica
    PodcastAssuntos.Assunto.EDUCACAO -> R.string.pod_ass_educacao
    PodcastAssuntos.Assunto.INFANTIL -> R.string.pod_ass_infantil
    PodcastAssuntos.Assunto.FE -> R.string.pod_ass_fe
    PodcastAssuntos.Assunto.LAZER -> R.string.pod_ass_lazer
})

internal fun PodcastsActivity.emAltaPermitido() = PodcastBusca.disponivel() && Planos.permite(this, Planos.Recurso.PODCAST_BUSCA)

/** Os seus podcasts de cada assunto (pelo que o feed declara). */
internal fun PodcastsActivity.seguidosPorAssunto(): Map<PodcastAssuntos.Assunto, List<Podcasts.Assinatura>> =
    assinaturas.filter { !(protegido && it.explicito) }
        .flatMap { a -> PodcastAssuntos.de(feeds[a.url]?.categorias.orEmpty()).map { it to a } }
        .groupBy({ it.first }, { it.second })

/**
 * Prateleira "Assuntos": com o Em alta (Pro) aparecem todos; sem ele, só os assuntos dos podcasts que você segue
 * (não abre lista vazia). Os que você mais segue vêm primeiro; o resto na ordem fixa. Mesmo jeito dos Gêneros da
 * Rádio: quadrado na cor do assunto com as iniciais.
 */
internal fun PodcastsActivity.prateleiraAssuntos(): CruzOuvir.Prateleira? {
    val seus = seguidosPorAssunto()
    val emAlta = emAltaPermitido()
    val lista = PodcastAssuntos.Assunto.entries.filter { emAlta || (seus[it]?.isNotEmpty() == true) }
        .sortedByDescending { seus[it]?.size ?: 0 }
    if (lista.isEmpty()) return null
    return CruzOuvir.Prateleira("assuntos", getString(R.string.pod_assuntos), IconeOuvir.Tipo.GENEROS, lista.map { a ->
        val nome = nomeAssunto(a)
        val n = seus[a]?.size ?: 0
        CruzOuvir.Item("ass:${a.id}", nome,
            CruzLogica.linhas(if (n > 0) getString(R.string.pod_ass_seus, n) else null, if (emAlta) getString(R.string.pod_ass_em_alta) else null),
            cor = corAssunto(a), monograma = CapaOuvir.iniciais(nome), abrir = { abrirAssunto(a) })
    })
}

/** Uma cor por assunto: grafite com um toque de laranja, estável pelo id (só a paleta, 27/11/2026). */
internal fun PodcastsActivity.corAssunto(a: PodcastAssuntos.Assunto): Int = Estilo.corCapa(a.name)

/**
 * Abre a lista de um assunto na prateleira de resultados: primeiro os seus daquele tema (✓), depois o Em alta do
 * tema no Podcast Index (Pro). Voltar retorna à prateleira Assuntos.
 */
internal fun PodcastsActivity.abrirAssunto(a: PodcastAssuntos.Assunto) {
    val seus = (seguidosPorAssunto()[a] ?: emptyList()).map { s ->
        PodcastBusca.Resultado(s.url, s.titulo, s.autor, s.capa.ifEmpty { feeds[s.url]?.capa.orEmpty() }, s.explicito, feeds[s.url]?.categorias.orEmpty())
    }
    val emAlta = emAltaPermitido()
    val titulo = nomeAssunto(a)
    deAssunto = a
    if (!emAlta) { buscaAtual = null; resultados = titulo to seus; focarDepois = "res" to null; montar(); return }
    procurar(titulo, deAssunto = a) {
        // Só entra o que o próprio podcast declara desse assunto: um servidor antigo (sem cat=) devolveria o
        // Em alta geral, e ele apareceria com o nome do assunto. Sem tema conhecido, fica de fora.
        val fora = PodcastBusca.emAlta(Locale.getDefault().language, a)
            .filter { a in PodcastAssuntos.de(it.categorias) }
        (seus + fora).distinctBy { Podcasts.normalizar(it.url) }
    }
}

internal fun PodcastsActivity.remover(a: Podcasts.Assinatura) {
    val app = applicationContext
    Fundo.rodar("podcast") {
        Podcasts.desassinar(app, a.url)
        runOnUiThread {
            AvisoTv.rapido(app, a.titulo, getString(R.string.pod_removido), 3)
            if (aberto == a.url) { aberto = null; focarDepois = "meus" to null }
            recarregar()
        }
    }
}

internal fun PodcastsActivity.pedirEndereco() {
    val act = this
    val campo = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; isSingleLine = true; textSize = 20f; hint = "https://" }
    val moldura = FrameLayout(this).apply { setPaddingRelative(Estilo.dp(act, 20), Estilo.dp(act, 8), Estilo.dp(act, 20), 0); addView(campo) }
    val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.pod_colar)).setView(moldura)
        .setPositiveButton(android.R.string.ok) { _, _ -> adicionar(campo.text.toString().trim()) }
        .setNegativeButton(android.R.string.cancel, null).create()
    d.setOnShowListener { campo.requestFocus() }
    d.show()
}

/** Lista de podcasts de outro app (OPML), de um arquivo da TV, do pen drive ou da rede (21/12/2026; antes só no painel). */
fun PodcastsActivity.importarListaNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvf_opml_importar)
    arquivosNaTv(titulo, setOf("opml", "xml")) { itens ->
        // Duas etapas: ler o arquivo (pode desistir, nada muda) e só depois assinar (já não dá para desistir).
        lendoNaTv(titulo, {
            // Lista vazia = arquivo grande demais.
            FilePickOnTv.ler(app, itens[0].id) { tamanho, corpo ->
                if (tamanho > OPML_MAX_BYTES) emptyList() else listOf(corpo.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            }
        }) { lido ->
            fun avisar(texto: String) = AvisoTv.rapido(app, titulo, texto, 8)
            val texto = lido?.firstOrNull()
            if (texto == null) { avisar(getString(if (lido == null) R.string.tvf_fora else R.string.tvf_opml_grande)); return@lendoNaTv }
            fazendoNaTv(titulo, { Podcasts.importarOpml(app, texto) }) { r ->
                val (seguidos, fora) = r ?: (0 to 0)
                avisar(if (seguidos + fora == 0) getString(R.string.tvf_fora) else getString(R.string.tvf_contagem, seguidos, seguidos + fora))
                if (seguidos > 0) { focarDepois = "meus" to null; recarregar() }
            }
        }
    }
}

/** Grava a lista de podcasts num arquivo que qualquer app de podcast lê. */
fun PodcastsActivity.exportarListaNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvf_opml_exportar)
    pastaParaGravarNaTv(titulo) { pasta ->
        fazendoNaTv(titulo, { FilePickOnTv.gravar(app, pasta, "podcasts-sofaly.opml", Podcasts.exportarOpml(app)) }) { nome ->
            AvisoTv.rapido(app, titulo, if (nome == null) getString(R.string.dp_erro) else getString(R.string.tvm_salvo) + ": " + nome, 8)
        }
    }
}

private const val OPML_MAX_BYTES = 500_000L   // o mesmo teto da página do painel

internal fun PodcastsActivity.pedirBusca() {
    val act = this
    val campo = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT; isSingleLine = true; textSize = 20f }
    val moldura = FrameLayout(this).apply { setPaddingRelative(Estilo.dp(act, 20), Estilo.dp(act, 8), Estilo.dp(act, 20), 0); addView(campo) }
    val d = CaixaTv(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(getString(R.string.pod_buscar)).setView(moldura)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val t = campo.text.toString().trim()
            if (t.length >= 2) procurar(getString(R.string.ra_resultado, t)) { PodcastBusca.buscar(t, Locale.getDefault().language) }
        }
        .setNegativeButton(android.R.string.cancel, null).create()
    d.setOnShowListener { campo.requestFocus() }
    d.show()
}

/** Lista vazia: o motivo real (cota do dia, servidor fora, sem rede) ou "nenhum podcast". */
internal fun PodcastsActivity.textoVazio(): Int = when (PodcastBusca.ultimaFalha) {
    PodcastBusca.Falha.COTA -> R.string.pod_busca_cota
    PodcastBusca.Falha.FORA -> R.string.pod_busca_fora
    PodcastBusca.Falha.REDE -> R.string.pod_busca_rede
    PodcastBusca.Falha.NENHUMA -> R.string.pod_busca_nada
}

internal fun PodcastsActivity.procurar(titulo: String, deAssunto: PodcastAssuntos.Assunto? = null, buscar: () -> List<PodcastBusca.Resultado>) {
    this.deAssunto = deAssunto
    val esta = Any()
    buscaAtual = esta
    val app = applicationContext
    Fundo.rodar("podcast") {
        val r = runCatching(buscar).getOrDefault(emptyList())
        runOnUiThread {
            if (isDestroyed || buscaAtual !== esta) return@runOnUiThread
            resultados = titulo to r
            if (r.isEmpty()) AvisoTv.rapido(app, titulo, getString(textoVazio()), 5)
            focarDepois = "res" to null
            montar()
        }
    }
}

/** O motivo em português de [Podcasts.adicionar] no idioma da TV (caça 02/12/2026). */
internal fun PodcastsActivity.motivoNaTv(m: String?): String {
    val (f, n) = Podcasts.falha(m)
    return when (f) {
        Podcasts.Falha.SERVIDOR -> getString(R.string.pod_e_servidor, n ?: 0)
        Podcasts.Falha.LIMITE -> getString(R.string.pod_e_limite, n ?: Podcasts.MAX_ASSINATURAS)
        Podcasts.Falha.NAO_E_FEED -> getString(R.string.pod_e_nao_feed)
        Podcasts.Falha.ENDERECO -> getString(R.string.pod_e_endereco)
        Podcasts.Falha.REDE -> getString(R.string.pod_e_rede)
    }
}

internal fun PodcastsActivity.adicionar(url: String) {
    if (url.length < 8) return
    val app = applicationContext
    AvisoTv.rapido(app, getString(R.string.pod_titulo), getString(R.string.pod_adicionando), 3)
    Fundo.rodar("podcast") {
        val r = Podcasts.adicionar(app, url)
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            r.onSuccess { nome ->
                AvisoTv.rapido(app, nome, getString(R.string.pod_adicionado), 4)
                // Abre o podcast recém-seguido com o foco no episódio MAIS NOVO (visto na TV 17/11/2026: o foco
                // ficava em "Colar o endereço", e o OK seguinte pegava o episódio mais antigo).
                aberto = Podcasts.normalizar(url); focarDepois = "eps" to null
                recarregar()
            }
             .onFailure { AvisoTv.rapido(app, getString(R.string.pod_colar), getString(R.string.pod_nao_deu, motivoNaTv(it.message)), 8) }
        }
    }
}
