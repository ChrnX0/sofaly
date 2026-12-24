package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.panel.PastaArquivos
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.MidiaArmazem
import java.io.File

/**
 * ROMs das pastas do "Na rede" na tela Jogos (pedido do dono: "ROMs da rede = qualquer pasta em Na rede", junto com as
 * do pen drive). A lógica de nomes está em [RetroLibrary] (`montarRede`, `unir`); aqui fica a varredura das contas.
 *
 * Porquê: só o pen drive aparecia; quem guarda as ROMs no PC ou no NAS tinha de abrir o RetroArch e navegar.
 * Para quê: escolher o jogo pelo nome, igual aos do pen drive; ao abrir, [RetroLibraryTv.abrir] baixa o jogo da conta
 * (a rede só é tocada nesse momento) e entrega ao RetroArch.
 * Como: passeia pelas pastas de cada conta com o mesmo [PastaArquivos] da tela "Na rede" (SMB, FTP, FTPS, SFTP, NFS),
 * com teto de pastas, de arquivos e de tempo, e guarda o resultado num arquivo do cache (a tela abre sem esperar a
 * rede). Contas de nuvem ficam de fora: cada pasta delas é uma chamada de internet.
 */
object RetroLibraryRede {
    private const val CACHE = "retro-rede.txt"

    /** Contas que a varredura passeia (as nuvens não). */
    val TIPOS = setOf(ContaMidia.SMB, ContaMidia.FTP, ContaMidia.FTPS, ContaMidia.SFTP, ContaMidia.NFS)

    /** Tetos por conta: um NAS enorme não prende a tela nem a rede da casa. */
    const val MAX_PASTAS = 300
    const val MAX_ARQUIVOS = 20_000
    const val MAX_NIVEIS = 6
    const val MAX_MS = 30_000L

    /**
     * [cortada] = parou num teto antes de ver tudo; [falhou] = nem a pasta de partida abriu (conta fora do ar);
     * [semTempo] = o teto foi o do relógio: a mesma pasta pode dar mais ou menos na próxima vez.
     */
    class Varredura(val arquivos: List<String>, val cortada: Boolean, val falhou: Boolean, val semTempo: Boolean = false)

    /**
     * A lista da conta depois de uma varredura (caminhos na conta). Fora do ar: a guardada. Sem tempo de ver tudo: a
     * guardada e o que achou agora. Os outros tetos (pastas, arquivos, níveis) param sempre no mesmo lugar, então a lista
     * nova vale: antes ela era jogada fora, e num NAS com uma pasta funda demais jogo novo nunca aparecia (caça 24/12/2026).
     */
    fun juntar(v: Varredura?, guardadas: List<String>): List<String> = when {
        v == null || v.falhou -> guardadas
        v.semTempo -> (guardadas + v.arquivos).distinct()
        else -> v.arquivos
    }

    /** Pastas que o sistema do servidor cria e que nunca têm jogo. */
    private fun lixo(nome: String) = nome.startsWith(".") || nome.startsWith("@") || nome.startsWith("$") ||
        nome.equals("System Volume Information", ignoreCase = true) || nome.equals("lost+found", ignoreCase = true)

    /**
     * Passeia por [pasta] a partir de [inicio], em largura (as pastas de cima primeiro), e devolve os caminhos
     * (relativos à conta) dos arquivos que a biblioteca reconhece como jogo. Erro numa subpasta só a pula; a pasta de
     * partida com erro é [Varredura.falhou]. [agora] existe para o teste correr o relógio.
     */
    fun varrer(pasta: PastaArquivos, inicio: String, agora: () -> Long = System::currentTimeMillis): Varredura {
        val fim = agora() + MAX_MS
        val achados = ArrayList<String>()
        var fila = listOf(inicio)
        var nivel = 0; var pastas = 0; var vistos = 0; var cortada = false; var abriuAlguma = false
        var semTempo = false
        fun parou() = pastas >= MAX_PASTAS || vistos >= MAX_ARQUIVOS || agora() > fim
        varredura@ while (fila.isNotEmpty()) {
            val proxima = ArrayList<String>()
            for (dir in fila) {
                if (parou()) { cortada = true; semTempo = agora() > fim; break@varredura }
                pastas++
                val itens = try { pasta.listar(dir) } catch (_: Exception) { continue }
                abriuAlguma = true
                for (i in itens) {
                    if (i.nome.isEmpty() || '/' in i.nome || '\\' in i.nome || lixo(i.nome)) continue
                    val caminho = if (dir.isEmpty()) i.nome else "$dir/${i.nome}"
                    if (i.pasta) { if (nivel + 1 < MAX_NIVEIS) proxima += caminho else cortada = true }
                    else {
                        vistos++
                        if (RetroLibrary.console(caminho) != null) achados += caminho
                    }
                }
            }
            fila = proxima; nivel++
        }
        return Varredura(achados, cortada, falhou = !abriuAlguma, semTempo = semTempo)
    }

    // ---------------------------------------------------------------- cache e leitura das contas

    /** Linhas guardadas (caminhos `rede://...`) agrupadas por conta. */
    private fun lerCache(ctx: Context): Map<String, List<String>> = try {
        File(ctx.cacheDir, CACHE).readLines().filter { it.isNotBlank() }
            .groupBy { RetroLibrary.lerRede(it)?.contaId ?: "" }.filterKeys { it.isNotEmpty() }
    } catch (_: Exception) { emptyMap() }

    private fun contas(ctx: Context): List<ContaMidia> = MidiaArmazem.contas(ctx).filter { it.tipo in TIPOS }

    private fun montar(linhas: Collection<String>, contasVivas: Set<String>): List<RetroLibrary.Jogo> =
        RetroLibrary.montarRede(linhas.mapNotNull { RetroLibrary.lerRede(it) }.filter { it.contaId in contasVivas })

    /** A última varredura guardada, só das contas que ainda existem (abrir a tela não espera a rede). */
    fun guardada(ctx: Context): List<RetroLibrary.Jogo> {
        val vivas = contas(ctx).mapTo(HashSet()) { it.id }
        return montar(lerCache(ctx).values.flatten(), vivas)
    }

    /**
     * Varre as contas agora (bloqueia; chamar fora da thread da tela). O que fica de cada conta: [juntar].
     */
    fun ler(ctx: Context): List<RetroLibrary.Jogo> {
        val contas = contas(ctx)
        val antes = lerCache(ctx)
        val novas = LinkedHashMap<String, List<String>>()
        for (c in contas) {
            val guardadas = antes[c.id].orEmpty().mapNotNull { RetroLibrary.lerRede(it)?.relativo }
            val v = try { Pastas.abrir(c).use { varrer(it, Pastas.inicio(c)) } } catch (_: Exception) { null }
            novas[c.id] = juntar(v, guardadas).map { RetroLibrary.caminhoRede(c.id, it) }
        }
        try { File(ctx.cacheDir, CACHE).writeText(novas.values.flatten().joinToString("\n")) } catch (_: Exception) {} // cache é só aceleração; sem ele a lista é montada de novo
        return montar(novas.values.flatten(), novas.keys)
    }
}
