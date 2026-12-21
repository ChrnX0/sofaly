package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.StoredFile
import android.content.Context
import android.util.Log

/**
 * Onde moram os perfis locais (pessoas sem conta Google, plano de 01/12/2026, PR 3): o registro de [LocalProfiles]
 * (uma linha `id<TAB>criadoEm` por perfil) numas preferências próprias, [PREFS], que vão no backup completo
 * (BackupCompleto.PREFS_EXTRAS). O nome de cada um fica em "perfil_nomes" ([Perfil.definirNome]), como o das contas.
 *
 * Só o processo do launcher lê isto (HOME, painel rápido, agenda, adb): o ":player" continua lendo só o
 * files/perfil_dados.txt ([Perfil.sincronizarDados]).
 *
 * Por que guarda a lista em memória: [Perfil.ativa] roda a cada HOME e, numa TV de 32 bits, não vale reparsear o texto
 * toda vez. A lista decodificada fica junto do texto de onde saiu: as preferências já moram em memória (ler é um
 * HashMap), e só um texto diferente (outra escrita, backup restaurado, outro Context nos testes) é decodificado de novo.
 */
object LocalProfileStore {
    private const val TAG = "TvLauncher.Perfil"
    /** As preferências do registro. O nome entra no AuditoriaTempoTest pelo regex `const val PREFS...`. */
    const val PREFS = "local_profiles"
    private const val CHAVE = "lista"

    @Volatile private var textoLido: String? = null
    @Volatile private var listaLida: List<LocalProfiles.Entry> = emptyList()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Os perfis locais guardados, na ordem em que foram criados. Vazio se não há nenhum (ou o registro estragou). */
    @Synchronized
    fun entries(ctx: Context): List<LocalProfiles.Entry> {
        val texto = prefs(ctx).getString(CHAVE, null).orEmpty()
        if (texto != textoLido) {
            listaLida = LocalProfiles.decode(texto)
            textoLido = texto
            if (texto.isNotBlank() && listaLida.isEmpty()) Log.w(TAG, "registro dos perfis locais estragado: ignorado")
        }
        return listaLida
    }

    /** Só os ids, na ordem de [entries]. É o que [Perfil.perfis] junta às contas Google. */
    fun list(ctx: Context): List<String> = entries(ctx).map { it.id }

    /**
     * Cria um perfil local para [nome] e devolve o id (null = não cabe mais um, [LocalProfiles.canCreate], ou não achou
     * um id livre). O id evita a chave de toda conta Google da TV e dos locais que já existem; o nome vai para
     * "perfil_nomes" como se viesse do painel (manual: o login Google nunca o troca). Grava com apply: quem chama
     * (adb, painel rápido) lê a lista logo em seguida, e a memória das preferências já muda na hora; o commit() fazia o
     * fsync na thread da tela, no OK do diálogo (caça 03/12/2026).
     */
    @Synchronized
    fun add(ctx: Context, nome: String?, agora: Long = System.currentTimeMillis()): String? {
        val atuais = entries(ctx)
        val google = Perfil.contas(ctx)
        if (!LocalProfiles.canCreate(google.size, atuais.size)) return null
        val ocupadas = google.map { PerfilDados.sanitizar(it) }.toSet() + atuais.map { it.id }
        val id = LocalProfiles.newId(nome, ocupadas) ?: return null
        val texto = LocalProfiles.encode(atuais + LocalProfiles.Entry(id, agora))
        StoredFile.keepUnreadable(prefs(ctx), CHAVE) { LocalProfiles.decode(it).isNotEmpty() }
        prefs(ctx).edit().putString(CHAVE, texto).apply()
        textoLido = null   // a próxima leitura decodifica o texto novo
        Perfil.definirNome(ctx, id, nome, manual = true)
        Log.i(TAG, "perfil local criado")
        return id
    }

    /**
     * Tira [id] do registro (apagar pela TV, PR 6). Só a linha do registro: o resto (nome, favoritos, capas...) quem
     * apaga é o plano [LocalProfiles.cleanupPlan]. Devolve true se o id estava lá. A HOME relê logo depois: apply()
     * já muda a memória (o commit() fazia o fsync na thread da tela, no OK do diálogo).
     */
    @Synchronized
    fun remove(ctx: Context, id: String): Boolean {
        val atuais = entries(ctx)
        if (atuais.none { it.id == id }) return false
        val texto = LocalProfiles.encode(atuais.filter { it.id != id })
        StoredFile.keepUnreadable(prefs(ctx), CHAVE) { LocalProfiles.decode(it).isNotEmpty() }
        val p = prefs(ctx).edit()
        if (texto.isEmpty()) p.remove(CHAVE) else p.putString(CHAVE, texto)
        p.apply()
        textoLido = null
        Log.i(TAG, "perfil local apagado")
        return true
    }
}
