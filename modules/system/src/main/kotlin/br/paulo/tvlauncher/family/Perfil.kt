package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.safeSummary
import android.accounts.AccountManager
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import java.io.File

/**
 * Perfis do launcher = as contas Google que estão na TV e, desde 01/12/2026, os perfis locais (pessoas sem conta Google,
 * [LocalProfileStore]; a lista unida é [perfis]). O perfil ATIVO é só do launcher: muda a bolinha do topo,
 * mas não troca a conta do YouTube, do Gemini etc. (isso é do Google TV, não do launcher).
 *
 * Imagem de cada perfil, em ordem de preferência:
 *  1. a foto em  <pasta de arquivos do app>/perfil-<usuario>.jpg (ou .jpeg/.png), onde <usuario> é a parte do
 *     e-mail antes do @, em minúsculas. Para colocar, por adb:
 *       adb push foto.jpg /sdcard/Android/data/br.paulo.tvlauncher/files/perfil-fulano.jpg
 *     (a primeira conta também aceita o nome antigo, perfil.jpg). Um perfil local usa o id inteiro:
 *     perfil-p-ana-x7k2.jpg (desde 01/12/2026).
 *  2. a inicial do e-mail, num círculo colorido (precisa da permissão GET_ACCOUNTS, concedida uma vez por adb:
 *       pm grant br.paulo.tvlauncher android.permission.GET_ACCOUNTS)
 *  3. um ícone de pessoa.
 *
 * Os dados ficam aqui; a imagem (foto, inicial ou ícone) é desenhada por [PerfilAvatar] (Refatoração G, 01/12/2026:
 * a parte de dados não depende de tela e pode ir para o :system).
 *
 * Quem põe a foto do item 1 sem adb é o [FotoPerfil] (13/11/2026): baixa a foto da conta quando alguém entra pelo
 * login Google, ou recebe uma imagem enviada pelo painel web. Ela não vem "sozinha" porque o Android não entrega a
 * foto da conta a apps de fora do Google.
 */
object Perfil {
    private const val TAG = "TvLauncher.Perfil"
    private const val PREFS = Prefs.LAUNCHER
    private const val CHAVE_ATIVO = "perfil_ativo"

    /** Os e-mails das contas Google da TV, na ordem do Android. Vazio se não houver conta (ou sem permissão). */
    fun contas(contexto: Context): List<String> {
        return try {
            AccountManager.get(contexto).getAccountsByType("com.google").map { it.name }
        } catch (e: Exception) {
            Log.w(TAG, "sem acesso as contas: ${e.safeSummary()}")
            emptyList()
        }
    }

    /**
     * Todos os perfis para mostrar e escolher: as contas Google primeiro (o `firstOrNull()` das TVs instaladas não
     * muda), depois os perfis locais ([LocalProfileStore]). Um local que colide com a chave de uma conta Google sai
     * ([LocalProfiles.merge]). No máximo [LocalProfiles.MAX_TOTAL]: se contas Google entram depois e passam do teto, os
     * locais do fim ficam de fora (o backup só leva as cópias de tantos perfis). [contas] continua "só contas Google".
     */
    fun perfis(contexto: Context): List<String> {
        val unida = LocalProfiles.merge(contas(contexto), LocalProfileStore.list(contexto)) { avisar(it) }
        if (unida.size > LocalProfiles.MAX_TOTAL) avisar("${unida.size - LocalProfiles.MAX_TOTAL} perfis passam do teto: fora da lista")
        return unida.take(LocalProfiles.MAX_TOTAL)
    }

    /** O mesmo aviso não enche o log a cada HOME: só quando muda. */
    @Volatile private var ultimoAviso: String? = null
    private fun avisar(t: String) { if (t != ultimoAviso) { ultimoAviso = t; Log.w(TAG, t) } }

    /** [id] é de um perfil local (sem conta Google)? */
    fun ehLocal(id: String?): Boolean = LocalProfiles.isLocal(id)

    /**
     * O perfil escolhido no popup. Se nada foi escolhido (ou o perfil sumiu da TV), é o primeiro.
     * Só o processo do launcher chama (HOME, painel rápido, agenda): aproveita para acertar o perfil dos dados
     * ([sincronizarDados]), assim uma conta removida da TV não deixa os dados presos no perfil dela.
     * Cuidado: passar [todas] = [contas] (só Google) derruba um perfil local ativo para a primeira conta Google
     * (telas/PerfilLocalTest documenta). Quem já tem a lista passa a de [perfis].
     */
    fun ativa(contexto: Context, todas: List<String> = perfis(contexto)): String? {
        val salva = contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHAVE_ATIVO, null)
        val conta = if (salva != null && salva in todas) salva else todas.firstOrNull()
        sincronizarDados(contexto, conta)
        return conta
    }

    fun definirAtiva(contexto: Context, conta: String) {
        // O aviso e a HOME leem logo em seguida: apply() já muda a memória na hora (só este processo lê estas
        // preferências), sem o fsync do commit() na thread da tela (caça 03/12/2026). O arquivo dos dados vem junto.
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CHAVE_ATIVO, conta).apply()
        sincronizarDados(contexto, conta)
    }

    /**
     * Esquece o perfil escolhido (apagar o único perfil local da TV, PR 6): sem nada guardado, [ativa] volta ao
     * primeiro da lista (ou a nenhum) e os dados voltam ao compartilhado.
     */
    fun limparAtiva(contexto: Context) {
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CHAVE_ATIVO).apply()
        sincronizarDados(contexto, null)
    }

    // ---------------------------------------------------------------- perfil dos dados (ideia 11)

    /**
     * De quem são os favoritos, posições, interesses e a ordem dos apps agora ([PerfilDados]; "" = compartilhado).
     *
     * Fica num arquivo pequeno (files/perfil_dados.txt) e não nas preferências "launcher": o PlayerArmazem roda também no
     * processo ":player", e cada processo guarda a SUA cópia das SharedPreferences em memória — o player continuaria
     * gravando os favoritos no perfil antigo depois da troca. O arquivo é relido a cada uso (alguns bytes; o
     * PlayerArmazem já lê o favoritos.json do disco a cada vez), então não há cache para invalidar entre processos.
     */
    fun chaveDados(contexto: Context): String = PerfilDados.chaveAtiva(contexto)

    /**
     * A última chave mandada para a fila ([sincronizarDados]); null = conferir o arquivo de novo. Não é a chave já
     * gravada: com a gravação em segundo plano, "A -> B -> A" depressa comparava A com a gravada (ainda A), não mandava
     * nada e o arquivo terminava em B com o perfil A ativo (revisão da caça 03/12/2026).
     */
    private var chavePedida: String? = null
    private val travaPedida = Any()

    /**
     * Grava o arquivo dos dados fora da thread de quem chama (a troca vem de cliques e da HOME; caça 03/12/2026), numa
     * fila de uma thread só: duas trocas seguidas chegam ao arquivo na ordem. Enquanto isso, [PerfilDados.chaveAtiva]
     * deste processo já responde a chave nova ([PerfilDados.indoGravar]).
     */
    private val filaDados by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "perfil-dados").apply { isDaemon = true } }
    }

    /**
     * Grava a chave do perfil dos dados se mudou: a da [conta], ou "" em modo visita / sem conta. Escrita atômica
     * (temporário + troca de nome), em segundo plano. Chamada pela troca de perfil, pelo modo visita e por [ativa].
     */
    fun sincronizarDados(contexto: Context, conta: String?) {
        val chave = PerfilDados.chaveDoPerfil(conta, ModoVisita.ativo(contexto))
        val app = contexto.applicationContext ?: contexto
        // Na trava: duas trocas seguidas (HOME e agenda) entram na fila na mesma ordem em que marcam a chave pendente.
        synchronized(travaPedida) {
            if (chave == chavePedida) return
            chavePedida = chave
            val marca = PerfilDados.indoGravar(app, chave)
            try {
                filaDados.execute {
                    var ok = false
                    try { ok = gravarDados(app, chave) } finally {
                        // Não gravou: a próxima chamada tenta de novo (como antes, quando só a gravada contava).
                        if (!ok) synchronized(travaPedida) { if (chavePedida == chave) chavePedida = null }
                        PerfilDados.gravou(marca)
                    }
                }
            } catch (e: Exception) {
                chavePedida = null; PerfilDados.gravou(marca)
                Log.w(TAG, "não gravou o perfil dos dados: ${e.javaClass.simpleName}"); return
            }
        }
        // O tema do sistema é por perfil: quem entra vê o seu (e o foco do tema, se ninguém escolheu outro). Sem disco: a
        // chave vem da memória ([PerfilDados.indoGravar]) e o resto das preferências.
        runCatching { br.paulo.tvlauncher.settings.FocusStyle.ler(app) }
    }

    /** Grava [chave] no arquivo dos dados (só na [filaDados]). true = o arquivo tem a chave. */
    private fun gravarDados(app: Context, chave: String): Boolean = runCatching {
        val pasta = app.filesDir
        val arquivo = File(pasta, PerfilDados.ARQUIVO_ATIVO)
        if (chave == PerfilDados.lerChave(runCatching { arquivo.readText() }.getOrNull())) return@runCatching true
        val tmp = File(pasta, PerfilDados.ARQUIVO_ATIVO + ".tmp")
        tmp.writeText(chave)
        val ok = tmp.renameTo(arquivo)
        Log.i(TAG, "perfil dos dados: " + chave.ifEmpty { "(compartilhado)" })
        ok
    }.onFailure { Log.w(TAG, "não gravou o perfil dos dados: ${it.javaClass.simpleName}") }.getOrDefault(false)

    /** "fulano@gmail.com" -> "fulano". */
    fun usuario(conta: String): String = conta.substringBefore('@')

    // Nome da pessoa (17/11/2026, Sala: os perfis apareciam como "solbadiali", o usuário do e-mail). O Android não dá
    // o nome da conta Google a quem é de fora do Google; ele chega pelo login Google (campo "given_name"/"name") ou
    // pelo painel web. Fica só na TV, num arquivo de preferências próprio (desde 01/12/2026 no backup completo:
    // BackupCompleto.PREFS_EXTRAS).
    private const val PREFS_NOMES = "perfil_nomes"
    const val MAX_NOME = 30

    /**
     * O nome para mostrar: o guardado, ou o usuário do e-mail. Um perfil local sem nome guardado vira "Pessoa"
     * (traduzido), nunca o id "p-ana-x7k2".
     */
    fun nome(contexto: Context, conta: String): String =
        nomeParaMostrar(nomeGuardado(contexto, conta), conta) { contexto.getString(R.string.pp_pessoa) }

    /** A regra de [nome], pura (PerfilNomeTest): o [guardado] não vazio; senão [reserva] para um local; senão o usuário. */
    fun nomeParaMostrar(guardado: String?, conta: String, reserva: () -> String): String =
        guardado?.takeIf { it.isNotBlank() } ?: if (ehLocal(conta)) reserva() else usuario(conta)

    /** Só o nome guardado (null se não tem). */
    fun nomeGuardado(contexto: Context, conta: String): String? =
        contexto.getSharedPreferences(PREFS_NOMES, Context.MODE_PRIVATE).getString(conta.lowercase(), null)

    /** Nome limpo: sem quebras nem caracteres de controle, espaços juntados, até [MAX_NOME]. null = vazio. Puro. */
    fun limparNome(bruto: String?): String? {
        val t = (bruto ?: "").filter { !it.isISOControl() }.trim().replace(Regex("\\s+"), " ")
        return t.take(MAX_NOME).trim().ifEmpty { null }
    }

    /**
     * Guarda (ou apaga, com vazio) o nome de [conta]. [manual] = veio do painel; um nome do painel não é trocado depois
     * pelo do login Google ([doLogin]).
     */
    fun definirNome(contexto: Context, conta: String, nome: String?, manual: Boolean = true) {
        val k = conta.lowercase(); val n = limparNome(nome)
        contexto.getSharedPreferences(PREFS_NOMES, Context.MODE_PRIVATE).edit().apply {
            if (n == null) { remove(k); remove("manual|$k") } else { putString(k, n); if (manual) putBoolean("manual|$k", true) }
        }.apply()
    }

    /** O login Google trouxe o nome: guarda, a menos que a pessoa já tenha escolhido um pelo painel. */
    fun doLogin(contexto: Context, conta: String, nome: String?) {
        val p = contexto.getSharedPreferences(PREFS_NOMES, Context.MODE_PRIVATE)
        if (p.getBoolean("manual|" + conta.lowercase(), false)) return
        if (limparNome(nome) != null) definirNome(contexto, conta, nome, manual = false)
    }
}
