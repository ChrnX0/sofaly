package br.paulo.tvlauncher.settings

import android.app.Activity
import android.text.format.Formatter
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.PainelArquivos
import br.paulo.tvlauncher.resources.R

/*
 * Os arquivos da memória da TV, na TV (21/12/2026): nova pasta, renomear, mover, apagar e instalar um APK. Porquê: um
 * vídeo que enche a memória só saía pelo painel. Como: o mesmo [PainelArquivos] do painel, com as mesmas travas (não sai
 * da memória interna, não apaga as pastas padrão da raiz) e o mesmo Registro. Quem abre pede o PIN antes.
 */

/** Uma linha da pasta. [caminho] é relativo à raiz, como no painel. */
private class ArquivoTv(val nome: String, val caminho: String, val pasta: Boolean, val tamanho: Long)

private fun ler(caminho: String): List<ArquivoTv> {
    val l = PainelArquivos.listar(caminho).getJSONArray("itens")
    return (0 until l.length()).map { l.getJSONObject(it) }.map {
        ArquivoTv(it.optText("nome"), junto(caminho, it.optText("nome")), it.optBoolean("pasta"), it.optLong("tamanho"))
    }
}

private fun junto(pasta: String, nome: String) = if (pasta.isEmpty()) nome else "$pasta/$nome"

/** A pasta [caminho] ("" = raiz), [FilePickOnTv.PAGINA] linhas por vez. VOLTAR sobe uma pasta. */
internal fun Activity.arquivosDaTvNaTv(caminho: String = "", ate: Int = FilePickOnTv.PAGINA, foco: Int? = null) {
    val app = applicationContext
    val titulo = caminho.substringAfterLast('/').ifEmpty { getString(R.string.tvp_arquivos) }
    foraDaTela({ if (PainelArquivos.garantirAcesso(app)) ler(caminho) else null }) { itens ->
        if (itens == null) {
            AvisoTv.rapido(this, titulo, getString(if (PainelArquivos.faltaPedirNaPlay()) R.string.arq_falta else R.string.dp_erro), 8)
            return@foraDaTela
        }
        val visiveis = itens.take(ate)
        val linhas = listOf<CharSequence>(getString(R.string.tvp_pasta_nova)) +
            visiveis.map { if (it.pasta) it.nome + "/" else Estilo.comInfo(it.nome, Formatter.formatShortFileSize(this, it.tamanho)) } +
            (if (itens.size > ate) listOf(getString(R.string.tvf_mais)) else emptyList())
        val subir: (() -> Unit)? = if (caminho.isEmpty()) null else ({ arquivosDaTvNaTv(caminho.substringBeforeLast('/', "")) })
        Estilo.lista(this, titulo, linhas, focoInicial = foco, aoVoltar = subir) { i ->
            when {
                i == 0 -> textoNaTv(getString(R.string.tvp_pasta_nova), getString(R.string.tvp_pasta_nome), max = 100) { nome ->
                    mudarArquivo(caminho, "nova pasta ${junto(caminho, nome)}") { PainelArquivos.criarPasta(caminho, nome) }
                }
                i > visiveis.size -> arquivosDaTvNaTv(caminho, ate + FilePickOnTv.PAGINA, i)
                else -> opcoesDoArquivo(caminho, visiveis[i - 1])
            }
        }
    }
}

/** Faz a mudança fora da tela, anota no Registro e reabre a pasta. */
private fun Activity.mudarArquivo(pasta: String, registro: String, erro: Int = R.string.tvp_nao_gravou, mudar: () -> Unit) =
    gravarNaTv(getString(R.string.tvp_arquivos), depois = { arquivosDaTvNaTv(pasta) }) { c ->
        val r = runCatching(mudar)
        PainelArmazem.registrar(c, REGISTRO_TV, registro.take(100), if (r.isSuccess) "ok" else "recusado: ${r.exceptionOrNull()?.message}")
        if (r.isSuccess) null else getString(erro)
    }

private fun Activity.opcoesDoArquivo(pasta: String, a: ArquivoTv) {
    val app = applicationContext
    val opcoes = ArrayList<OpcaoTv>()
    if (a.pasta) opcoes += OpcaoTv(getString(R.string.tvp_pasta_abrir)) { arquivosDaTvNaTv(a.caminho) }
    // Na versão enxuta da Play, instalar de fora não existe (PlayPolicy): a opção nem aparece.
    if (!a.pasta && a.nome.endsWith(".apk", ignoreCase = true) && PlayPolicy.allowed(PlayPolicy.Power.INSTALL_APK, BuildConfig.PLAY))
        opcoes += OpcaoTv(getString(R.string.tvp_instalar)) {
            confirmarNaTv(getString(R.string.tvp_instalar), a.nome, getString(R.string.tvp_instalar), { arquivosDaTvNaTv(pasta) }) {
                AvisoTv.rapido(this, a.nome, getString(R.string.tvp_instalando))
                gravarNaTv(a.nome, depois = { arquivosDaTvNaTv(pasta) }) { c ->
                    val f = PainelArquivos.paraBaixar(a.caminho)
                    val r = f.inputStream().use { PainelApps.instalar(c, it, f.length()) }
                    PainelArmazem.registrar(c, REGISTRO_TV, "instalar ${r.pacote ?: a.nome}", r.motivo ?: "ok")
                    if (r.motivo == null) null else getString(R.string.wp_nao_instalou, a.nome)
                }
            }
        }
    opcoes += OpcaoTv(getString(R.string.pp_renomear)) {
        textoNaTv(getString(R.string.pp_renomear), getString(R.string.al_op_nome), a.nome, max = 200) { nome ->
            mudarArquivo(pasta, "mover ${a.caminho} -> ${junto(pasta, nome)}", R.string.tvp_mover_erro) { PainelArquivos.mover(app, a.caminho, pasta, nome) }
        }
    }
    opcoes += OpcaoTv(getString(R.string.st_mover)) { destinoDoArquivo("", a, pasta) }
    opcoes += OpcaoTv(getString(R.string.cl_apagar)) {
        confirmarNaTv(a.nome, getString(if (a.pasta) R.string.tvp_pasta_apagar else R.string.tvp_arquivo_apagar), getString(R.string.cl_apagar), { arquivosDaTvNaTv(pasta) }) {
            mudarArquivo(pasta, "apagar ${a.caminho}", R.string.tvp_apagar_erro) { PainelArquivos.apagar(app, a.caminho) }
        }
    }
    listaNaTv(a.nome, opcoes)
}

/** Escolhe a pasta para onde vai [a]: a 1ª linha é "aqui", as outras descem. */
private fun Activity.destinoDoArquivo(destino: String, a: ArquivoTv, origem: String) {
    val app = applicationContext
    foraDaTela({ ler(destino).filter { it.pasta && it.caminho != a.caminho } }) { pastas ->
        val l = pastas ?: return@foraDaTela AvisoTv.rapido(this, a.nome, getString(R.string.dp_erro), 8)
        val subir = { if (destino.isEmpty()) arquivosDaTvNaTv(origem) else destinoDoArquivo(destino.substringBeforeLast('/', ""), a, origem) }
        Estilo.lista(this, getString(R.string.st_mover) + ": " + a.nome, listOf<CharSequence>(Estilo.comInfo(getString(R.string.dp_salvar_aqui), "/$destino")) + l.map { it.nome + "/" },
            aoVoltar = subir) { i ->
            if (i > 0) destinoDoArquivo(l[i - 1].caminho, a, origem)
            else mudarArquivo(origem, "mover ${a.caminho} -> ${junto(destino, a.nome)}", R.string.tvp_mover_erro) { PainelArquivos.mover(app, a.caminho, destino, a.nome) }
        }
    }
}
