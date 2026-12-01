package br.paulo.tvlauncher.family

import android.accounts.AccountManager
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Prefs
import java.io.File

/**
 * Perfis do launcher = as contas Google que estão na TV. O perfil ATIVO é só do launcher: muda a bolinha do topo,
 * mas não troca a conta do YouTube, do Gemini etc. (isso é do Google TV, não do launcher).
 *
 * Imagem de cada perfil, em ordem de preferência:
 *  1. a foto em  <pasta de arquivos do app>/perfil-<usuario>.jpg (ou .jpeg/.png), onde <usuario> é a parte do
 *     e-mail antes do @, em minúsculas. Para colocar, por adb:
 *       adb push foto.jpg /sdcard/Android/data/br.paulo.tvlauncher/files/perfil-fulano.jpg
 *     (a primeira conta também aceita o nome antigo, perfil.jpg)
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
            Log.w(TAG, "sem acesso as contas: $e")
            emptyList()
        }
    }

    /**
     * A conta escolhida no popup. Se nada foi escolhido (ou a conta sumiu da TV), é a primeira.
     * Só o processo do launcher chama (HOME, painel rápido, agenda): aproveita para acertar o perfil dos dados
     * ([sincronizarDados]), assim uma conta removida da TV não deixa os dados presos no perfil dela.
     */
    fun ativa(contexto: Context, todas: List<String> = contas(contexto)): String? {
        val salva = contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHAVE_ATIVO, null)
        val conta = if (salva != null && salva in todas) salva else todas.firstOrNull()
        sincronizarDados(contexto, conta)
        return conta
    }

    fun definirAtiva(contexto: Context, conta: String) {
        // commit (e não apply): o aviso e a HOME leem logo em seguida, e o arquivo dos dados vem junto.
        contexto.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CHAVE_ATIVO, conta).commit()
        sincronizarDados(contexto, conta)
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

    @Volatile private var chaveGravada: String? = null

    /**
     * Grava a chave do perfil dos dados se mudou: a da [conta], ou "" em modo visita / sem conta. Escrita atômica
     * (temporário + troca de nome). Chamada pela troca de perfil, pelo modo visita e por [ativa].
     */
    fun sincronizarDados(contexto: Context, conta: String?) {
        val chave = PerfilDados.chaveDoPerfil(conta, ModoVisita.ativo(contexto))
        if (chave == chaveGravada) return
        runCatching {
            val pasta = contexto.filesDir
            if (chave == chaveDados(contexto)) { chaveGravada = chave; return }
            val tmp = File(pasta, PerfilDados.ARQUIVO_ATIVO + ".tmp")
            tmp.writeText(chave)
            if (tmp.renameTo(File(pasta, PerfilDados.ARQUIVO_ATIVO))) chaveGravada = chave
            Log.i(TAG, "perfil dos dados: " + chave.ifEmpty { "(compartilhado)" })
        }.onFailure { Log.w(TAG, "não gravou o perfil dos dados: ${it.javaClass.simpleName}") }
    }

    /** "fulano@gmail.com" -> "fulano". */
    fun usuario(conta: String): String = conta.substringBefore('@')

    // Nome da pessoa (17/11/2026, Sala: os perfis apareciam como "solbadiali", o usuário do e-mail). O Android não dá
    // o nome da conta Google a quem é de fora do Google; ele chega pelo login Google (campo "given_name"/"name") ou
    // pelo painel web. Fica só na TV, num arquivo de preferências próprio (desde 01/12/2026 no backup completo:
    // BackupCompleto.PREFS_EXTRAS).
    private const val PREFS_NOMES = "perfil_nomes"
    const val MAX_NOME = 30

    /** O nome para mostrar: o guardado, ou o usuário do e-mail. */
    fun nome(contexto: Context, conta: String): String =
        contexto.getSharedPreferences(PREFS_NOMES, Context.MODE_PRIVATE).getString(conta.lowercase(), null)
            ?.takeIf { it.isNotBlank() } ?: usuario(conta)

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
