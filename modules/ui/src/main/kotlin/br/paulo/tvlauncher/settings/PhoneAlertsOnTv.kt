package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.Avisos
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R

/*
 * Avisos que a TV manda ao celular e os lembretes da grade, na TV (21/12/2026). Porquê: um celular vendido continuava
 * recebendo até alguém abrir o painel. Como: as mesmas chaves (Avisos, LembretesTv). Inscrever um celular é dele: só o
 * navegador do próprio aparelho pode aceitar receber.
 */

/** O nome de cada tipo no idioma da TV ([Avisos.Tipo.rotulo] é a chave, em português, do painel). */
private fun nomeDoAviso(t: Avisos.Tipo): Int = when (t) {
    Avisos.Tipo.LEMBRETE -> R.string.tvp_av_lembrete
    Avisos.Tipo.GRAVACAO -> R.string.tvp_av_gravacao
    Avisos.Tipo.ALARME_PERDIDO -> R.string.tvp_av_alarme_perdido
    Avisos.Tipo.CHUVA -> R.string.tvp_av_chuva
    Avisos.Tipo.ERRO_NOVO -> R.string.tvp_av_erro
    Avisos.Tipo.TV_MADRUGADA -> R.string.tvp_av_madrugada
    Avisos.Tipo.VERSAO_NOVA -> R.string.tvp_av_versao
    Avisos.Tipo.PRESENCA -> R.string.tvp_av_presenca
    Avisos.Tipo.AJUDA -> R.string.tvp_av_ajuda
    Avisos.Tipo.DESEMPENHO -> R.string.tvp_av_desempenho
    Avisos.Tipo.INTERNET_VOLTOU -> R.string.tvp_av_internet
    Avisos.Tipo.ARMAZENAMENTO -> R.string.tvp_av_armazenamento
    Avisos.Tipo.DIGITAR -> R.string.tvp_av_digitar
    Avisos.Tipo.ALARME_TOCOU -> R.string.tvp_av_alarme_tocou
    Avisos.Tipo.SOFY -> R.string.tvp_av_sofy
    Avisos.Tipo.CERTIFICADO -> R.string.tvp_av_certificado
}

/** Os celulares que recebem (OK tira), o teste e, embaixo, cada tipo de aviso (OK liga e desliga). */
internal fun ConfigLauncherActivity.avisosNoCelularNaTv(foco: Int? = null) {
    val app = applicationContext
    val titulo = getString(R.string.tvp_avisos)
    foraDaTela({ Avisos.inscricoes(app) to Avisos.Tipo.values().map { Avisos.ligado(app, it) } }) { r ->
        val (celulares, ligados) = r ?: return@foraDaTela
        if (celulares.isEmpty()) aviso(getString(R.string.tvp_avisos_nenhum))
        val tipos = Avisos.Tipo.values()
        val teste = if (celulares.isEmpty()) emptyList() else listOf(getString(R.string.tvp_avisos_testar))
        val linhas = celulares.map { Estilo.comInfo(it.nome, dataEHora(it.desde)) } + teste + tipos.map { getString(nomeDoAviso(it)) }
        val valores: List<CharSequence?> = celulares.map { null } + teste.map { null } +
            ligados.map { getString(if (it) R.string.emd_ligado else R.string.emp_modo_desligado) }
        val primeiroTipo = celulares.size + teste.size
        Estilo.lista(this, titulo, linhas, valores = valores, focoInicial = foco) { i ->
            when {
                i < celulares.size -> confirmarNaTv(celulares[i].nome, null, getString(R.string.tvr_tirar), { avisosNoCelularNaTv(i) }) {
                    gravarNaTv(titulo, depois = { avisosNoCelularNaTv() }) { c ->
                        if (!Avisos.removerPorId(c, celulares[i].endpoint.takeLast(16))) return@gravarNaTv getString(R.string.tvp_nao_gravou)
                        PainelArmazem.registrar(c, REGISTRO_TV, "avisos no celular: aparelho removido", "ok")
                        null
                    }
                }
                i < primeiroTipo -> foraDaTela({ Avisos.testar(app) }) { t ->
                    // "2 de 3 aceitos" vira "2/3": os números dizem o mesmo em qualquer idioma.
                    aviso(teste[0] + ": " + Regex("""\d+""").findAll(t.orEmpty()).joinToString("/") { it.value }.ifEmpty { "0" })
                    avisosNoCelularNaTv(i)
                }
                else -> foraDaTela({ Avisos.definir(app, tipos[i - primeiroTipo], !ligados[i - primeiroTipo]) }) { avisosNoCelularNaTv(i) }
            }
        }
    }
}

/** Os programas da guia que vão avisar ("Meu time" ou marcados à mão). OK apaga. */
internal fun ConfigLauncherActivity.lembretesDaGradeNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_av_lembrete)
    foraDaTela({ LembretesTv.listar(app).sortedBy { it.inicio } }) { lidos ->
        val lista = lidos ?: return@foraDaTela
        if (lista.isEmpty()) { aviso(getString(R.string.tvp_lembretes_nenhum)); return@foraDaTela }
        Estilo.lista(this, titulo, lista.map { Estilo.comInfo(it.titulo, it.canalNome + " · " + dataEHora(it.inicio)) }) { i ->
            confirmarNaTv(getString(R.string.tvp_lembrete_apagar), lista[i].titulo, getString(R.string.cl_apagar), { lembretesDaGradeNaTv() }) {
                gravarNaTv(titulo) { c -> if (LembretesTv.apagar(c, lista[i].chave)) null else getString(R.string.tvp_nao_gravou) }
            }
        }
    }
}
