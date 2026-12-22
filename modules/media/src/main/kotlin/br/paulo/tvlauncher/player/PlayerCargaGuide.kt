package br.paulo.tvlauncher.player

import android.content.Context
import android.util.Log
import android.util.Xml
import br.paulo.tvlauncher.games.MeuTimeAdiante
import br.paulo.tvlauncher.network.estadoInternet
import java.io.File

/*
 * O download do guia (XMLTV) para o banco SQLite: saiu do PlayerCarga.kt (refatoração G, fase 5) sem mudar nada.
 * [PlayerCarga.guia] decide se precisa baixar (guia fresco, 1 tentativa por hora, canais com tvg-id) e chama
 * [baixarGuia]. Rede e disco: FORA da thread da tela.
 */

/** Link do guia de uma conta: o cadastrado, senão o do Xtream, senão o que a lista anuncia. */
private fun PlayerCarga.linkGuia(fonte: FonteTv, aoFalhar: (Throwable) -> Unit): String? {
    if (fonte.guia.isNotEmpty()) return fonte.guia
    fonte.xtream?.let { return Xtream.urlGuiaXmltv(it) }
    // O link do guia está só na 1ª linha da lista: lê essa linha e fecha (antes baixava a lista inteira para isso).
    return runCatching {
        abrir(fonte.endereco, MAX_LISTA).bufferedReader(Charsets.UTF_8).use { M3u.linhas(it).firstOrNull() }?.let { M3u.guiaDaLista(it) }
    }.onFailure(aoFalhar).getOrNull()
}

/** Baixa o guia de todas as contas para [arquivo] (via um temporário em [pasta]) e o abre; sem guia novo, fica o antigo. */
internal fun PlayerCarga.baixarGuia(ctx: Context, canais: List<Canal>, ids: Set<String>, pasta: File, arquivo: File, agora: Long, guardar: Boolean): Guia {
    // Grava num arquivo temporário com nome único (o player e a HOME são processos diferentes e podem baixar ao
    // mesmo tempo) e só no fim troca o nome: quem estiver lendo o guia antigo continua lendo, sem ver nada pela metade.
    val tmp = File(pasta, "guia.db.${android.os.Process.myPid()}.${System.nanoTime()}.tmp")
    var total = 0
    // O motivo da última falha: sem internet antes ou depois do pedido = falta de internet; senão, o servidor.
    var falha: FalhaGuia? = null
    fun falhou(tinhaInternet: Boolean) { falha = if (tinhaInternet && estadoInternet(ctx).first) FalhaGuia.SERVIDOR else FalhaGuia.SEM_INTERNET }
    val gravador = runCatching { GuiaBanco.criar(tmp) }
        .onFailure { Log.w(TAG, "guia: não criou o banco (${it.javaClass.simpleName})") }.getOrNull()
    if (gravador != null) {
        val (desde, fimDaJanela) = GuiaConsulta.janela(agora, ids.size)
        // Quem lê o arquivo conta só o miolo (14 h); o que vem depois passa por aoLerAlem e entra se couber (LimiteGuia).
        val limite = LimiteGuia(agora + GuiaConsulta.HORAS_MIN * 3_600_000L, fimDaJanela, Xmltv.MAX_PROGRAMAS_BANCO, gravador::cortar)
        var discoFalhou = false
        // Segundo guia (ideia 15): os canais (guiaId) que receberam programa do guia principal. Só os ids (texto curto),
        // do tamanho da lista de canais com guia; some no fim do download.
        val comPrograma = HashSet<String>()
        val fontes = PlayerArmazem.fontes(ctx)
        // "Meu time" com alcance de dias (ideia 16): além da janela, só as partidas que casam com as palavras.
        val palavras = MediaHost.guideWords(ctx)
        val adiante = palavras.takeIf { it.isNotEmpty() }?.let { MeuTimeAdiante.Coletor(it, agora) }
        val alem = if (adiante != null) agora + MeuTimeAdiante.JANELA_MS else fimDaJanela
        try {
            for (fonte in fontes) {
                if (limite.resta <= 0 || discoFalhou) break
                val falhaDasOutras = falha
                val tinhaAntes = estadoInternet(ctx).first
                val link = linkGuia(fonte) { falhou(tinhaAntes) } ?: continue
                // O xmltv.php do Xtream monta o guia inteiro antes de mandar o 1º byte: com milhares de canais isso passa de
                // 30 s (visto na Sala: SocketTimeoutException). Por isso 120 s de espera e até 3 tentativas (5 s e 15 s entre elas).
                for (tentativa in 0 until 3) {
                    if (tentativa > 0) Thread.sleep(if (tentativa == 1) 5_000L else 15_000L)
                    val tinhaInternet = estadoInternet(ctx).first
                    val r = runCatching {
                        abrir(link, MAX_GUIA, leitura = 120_000).use { entrada ->
                            // Cada tentativa é um lote: se a rede cair no meio, o lote é desfeito (sem programa repetido).
                            val vistos = HashSet<String>()   // desta tentativa: só valem se o lote for gravado
                            limite.lote {
                                gravador.lote { inserir ->
                                    val gravar = { p: Programa -> if (limite.aceita(p)) { inserir(p); vistos += p.guiaId } }
                                    Xmltv.lerEmFluxo(Xml.newPullParser(), Xmltv.abrir(entrada), ids, desde, limite.miolo, limite.resta, alem,
                                        { p -> gravar(p); adiante?.oferecer(p.guiaId, p.inicio, p.fim, p.titulo) }, gravar)
                                }
                            }.also { comPrograma += vistos }
                        }
                    }.onFailure { Log.w(TAG, "guia de ${fonte.servidorVisivel} (tentativa ${tentativa + 1}): ${it.javaClass.simpleName}"); falhou(tinhaInternet) }
                    if (r.isSuccess) { falha = falhaDasOutras; break }   // a 1ª tentativa caiu e a 2ª deu certo: esta conta não falhou
                    // Erro do banco (disco cheio, por exemplo) não é da rede: baixar de novo (até 150 MB) não resolve.
                    if (r.exceptionOrNull() is android.database.SQLException) { discoFalhou = true; break }
                    // XML com defeito é erro fixo: baixar de novo (até 150 MB) daria o mesmo erro. Só a rede merece nova tentativa.
                    // Mas tenta UMA vez mais: servidor de IPTV às vezes devolve uma página de erro (HTML) com status 200.
                    if (r.exceptionOrNull() is org.xmlpull.v1.XmlPullParserException && tentativa >= 1) break
                }
            }
            // Segundo guia (ideia 15): depois do principal de TODAS as contas, o extra de cada conta preenche só os
            // canais dela que ficaram sem nenhum programa. Uma tentativa só: é complemento, não vale segurar o player.
            for (fonte in fontes) {
                if (fonte.guiaExtra.isEmpty() || limite.resta <= 0 || discoFalhou) continue
                val prefixo = "${fonte.id}:"
                val mescla = GuiaExtra.Mescla(GuiaExtra.faltando(
                    canais.filter { it.id.startsWith(prefixo) }.map { it.guiaId to it.nome }, comPrograma))
                if (mescla.vazia) continue
                val r = runCatching {
                    abrir(fonte.guiaExtra, MAX_GUIA, leitura = 120_000).use { entrada ->
                        val vistos = HashSet<String>()
                        limite.lote {
                            gravador.lote { inserir ->
                                Xmltv.lerExtraEmFluxo(Xml.newPullParser(), Xmltv.abrir(entrada), mescla, desde, limite.ate, limite.resta) { p ->
                                    if (limite.aceita(p)) { inserir(p); vistos += p.guiaId }
                                }
                            }
                        }.also { comPrograma += vistos; Log.i(TAG, "guia extra de ${fonte.servidorVisivel}: ${vistos.size} canais preenchidos") }
                    }
                }.onFailure { Log.w(TAG, "guia extra de ${fonte.servidorVisivel}: ${it.javaClass.simpleName}") }
                if (r.exceptionOrNull() is android.database.SQLException) discoFalhou = true
            }
            total = limite.linhas
            // Grava a lista à parte já agora (antes de trocar o banco): o varrerDepois logo abaixo a usa. Só o que não está no banco.
            if (total > 0) gravarAtomico(arquivoAdiante(ctx),
                MeuTimeAdiante.paraJson(adiante?.partidas().orEmpty().filter { it.inicio >= limite.ate }))
        } finally {
            // Disco cheio no índice: o banco novo fica sem versão (inútil) e não pode tomar o lugar do antigo.
            if (!gravador.concluir(indexar = total > 0)) total = 0
        }
        // Sem endereço nem conta: diz, na próxima vez que o guia aparecer vazio, se foi o provedor ou o download.
        Log.i(TAG, "guia: $total programas em ${comPrograma.size} de ${ids.size} canais com id, até ${(limite.ate - agora) / 3_600_000L} h à frente" +
            (falha?.let { ", falha: $it" } ?: ""))
    }
    if (total > 0) {
        // Trocar o nome é tudo ou nada: ou fica o guia antigo inteiro, ou o novo inteiro.
        for (fim in listOf("-journal", "-wal", "-shm")) File(arquivo.path + fim).delete()
        if (tmp.renameTo(arquivo)) {
            GuiaBanco.apagar(tmp)
            MediaHost.onGuideUpdated(ctx)   // guia novo: os lembretes do "Meu time" se refazem com ele
            abrirGuia(arquivo, guardar)?.let { return it }
        }
    }
    GuiaBanco.apagar(tmp)
    // Fica com o guia antigo, com a data dele. Quem segura a próxima tentativa é a marca (FalhaGuia.podeTentar): antes a data
    // do arquivo era adiantada, e o guia vencido passava por fresco mesmo com a internet de volta.
    anotarTentativa(ctx, System.currentTimeMillis(), falha)
    return abrirGuia(arquivo, guardar) ?: Guia(emptyList())
}
