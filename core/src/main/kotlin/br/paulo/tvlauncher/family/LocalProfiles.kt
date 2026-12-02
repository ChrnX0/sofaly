package br.paulo.tvlauncher.family

import java.text.Normalizer

/**
 * Perfis sem conta Google ("perfis locais", plano de 01/12/2026): uma pessoa da casa que só existe dentro do launcher,
 * em cima dos perfis de verdade da ideia 11 ([PerfilDados]). Nada de usuário Android: o dono, a HOME, a acessibilidade,
 * a fila adb, o painel e o MCP só existem no usuário 0.
 *
 * Só a regra pura (sem Android), testada em LocalProfilesTest; quem guarda e lê do disco vem depois (LocalProfileStore,
 * em :system). Nada aqui muda o que já está gravado nas TVs:
 *  - o id local é `p-<slug>-<4 caracteres base36>`, só `[a-z0-9._-]`, sem `@`, até [MAX_ID] caracteres. Ele passa
 *    inalterado por [PerfilDados.sanitizar] e [PerfilDados.lerChave], então serve igual como chave curta
 *    (favoritos@p-ana-x7k2.json, ordem@...) e como id inteiro (perfil_ativo, startup_app@...);
 *  - o nome para mostrar mora em "perfil_nomes" (o mesmo das contas Google); o registro guarda só id e data de criação.
 */
object LocalProfiles {
    const val PREFIXO = "p-"
    /** No máximo tantos perfis locais. */
    const val MAX = 8
    /** No máximo tantos perfis no total (Google + locais): o backup leva 64 cópias de perfil ÷ 5 arquivos por perfil = 12. */
    const val MAX_TOTAL = 12
    /** Tamanho máximo do slug do nome dentro do id. */
    const val MAX_SLUG = 20
    /** Tamanho máximo do id inteiro (p- + 20 + - + 4 = 27 cabe; a folga protege de mudança futura). */
    const val MAX_ID = 31
    /** Quantos sufixos aleatórios [newId] tenta antes de desistir. */
    const val TENTATIVAS = 5
    private const val TAM_SUFIXO = 4
    private val SUFIXO = Regex("[a-z0-9]{$TAM_SUFIXO}")
    /** O formato exato que [newId] gera: `p-<slug>-<sufixo>` ou `p-<sufixo>`. */
    private val FORMATO = Regex("p-(?:[a-z0-9]{1,$MAX_SLUG}-)?[a-z0-9]{$TAM_SUFIXO}")
    private val BASE36 = ('a'..'z') + ('0'..'9')

    /** Um perfil local no registro: só o [id] e quando foi criado ([createdAt], ms). O nome fica em "perfil_nomes". */
    data class Entry(val id: String, val createdAt: Long)

    /**
     * O pedaço do nome que entra no id. Por quê: o id vira nome de arquivo e chave de preferência, então só `[a-z0-9]`.
     * Como: tira os acentos ("Mãe" -> "mae", "João" -> "joao"), joga fora o resto (espaço, emoji, pontuação) e corta em
     * [MAX_SLUG]. Nome só com emoji ou vazio dá "".
     */
    fun slug(nome: String?): String {
        val semAcento = Normalizer.normalize(nome.orEmpty(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return semAcento.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(MAX_SLUG)
    }

    /** Quatro caracteres base36 ao acaso, o sufixo padrão de [newId] (os testes passam o seu, previsível). */
    fun randomSuffix(): String = String(CharArray(TAM_SUFIXO) { BASE36.random() })

    /**
     * Id novo para a pessoa [nome]. Para quê: criar um perfil local sem colidir com nenhum perfil que já existe.
     * Como: `p-<slug>-<sufixo>` (ou `p-<sufixo>` sem slug), tentando [TENTATIVAS] sufixos de [aleatorio]. Um id só vale
     * se passa inalterado por [PerfilDados.lerChave] (o VALIDA + sanitizar) e não está em [ocupadas]. [ocupadas] =
     * [PerfilDados.sanitizar] de cada conta Google mais os ids locais existentes (quem chama monta). Devolve null se
     * todos colidirem (ou o sorteio vier inválido): quem chama avisa e não cria.
     */
    fun newId(nome: String?, ocupadas: Set<String>, aleatorio: () -> String = ::randomSuffix): String? {
        val s = slug(nome)
        repeat(TENTATIVAS) {
            val sufixo = aleatorio()
            if (!SUFIXO.matches(sufixo)) return@repeat
            val id = if (s.isEmpty()) "$PREFIXO$sufixo" else "$PREFIXO$s-$sufixo"
            if (id.length <= MAX_ID && isLocal(id) && id !in ocupadas) return id
        }
        return null
    }

    /**
     * [id] é de um perfil local? Por quê: separar a pessoa sem conta da conta Google (que sempre tem `@`) sem guardar
     * marca à parte. Como: começa com [PREFIXO], não tem `@`, passa inalterado por [PerfilDados.lerChave] (só
     * `[a-z0-9._-]`, nada de "/" que viraria caminho de arquivo) e tem o formato exato de [newId] ([FORMATO]: "p-.",
     * "p--" e afins ficam de fora, porque o id vira nome de arquivo e libera apagar pelo painel).
     */
    fun isLocal(id: String?): Boolean =
        id != null && id.startsWith(PREFIXO) && id.length in (PREFIXO.length + 1)..MAX_ID && '@' !in id &&
            PerfilDados.lerChave(id) == id && FORMATO.matches(id)

    /** Ainda cabe mais um perfil local? [google] e [locais] = quantos existem hoje. Para quê: travar o "+" com aviso. */
    fun canCreate(google: Int, locais: Int): Boolean = locais < MAX && google + locais < MAX_TOTAL

    /**
     * A lista de perfis para mostrar e escolher: contas Google primeiro (o `firstOrNull()` das TVs instaladas não muda),
     * depois os locais. Um local que colide com o [PerfilDados.sanitizar] de uma conta Google adicionada depois SAI da
     * lista (os dois dividiriam favoritos e posições) e o caso vai para [aviso] (log). Locais inválidos ou repetidos
     * também saem.
     */
    fun merge(google: List<String>, locais: List<String>, aviso: (String) -> Unit = {}): List<String> {
        val chavesGoogle = google.map { PerfilDados.sanitizar(it) }.toSet()
        val vistos = HashSet<String>()
        val saida = ArrayList<String>(google.size + locais.size)
        saida.addAll(google)
        for (id in locais) {
            when {
                !isLocal(id) -> aviso("perfil local inválido fora da lista: $id")
                id in chavesGoogle -> aviso("perfil local $id colide com uma conta Google: fora da lista")
                !vistos.add(id) -> aviso("perfil local repetido: $id")
                else -> saida.add(id)
            }
        }
        return saida
    }

    /**
     * O registro em texto: uma linha por perfil, `id<TAB>criadoEm`. Por quê texto e não JSON: o :core não tem o plugin
     * de serialização, e a regra do JSON tipado vale para APIs de fora. Só entra o que [isLocal] aceita.
     */
    fun encode(perfis: List<Entry>): String =
        perfis.filter { isLocal(it.id) && it.createdAt >= 0 }.joinToString("\n") { "${it.id}\t${it.createdAt}" }

    /**
     * Lê o registro de [encode]. Qualquer linha estragada (id inválido, data que não é número, coluna a mais ou a menos)
     * faz devolver a lista vazia: um registro mexido à mão não vira nome de arquivo estranho. Linhas em branco são
     * ignoradas; id repetido fica só a primeira vez; no máximo [MAX].
     */
    fun decode(texto: String?): List<Entry> {
        if (texto.isNullOrBlank()) return emptyList()
        val saida = ArrayList<Entry>()
        val vistos = HashSet<String>()
        for (linha in texto.lines()) {
            if (linha.isBlank()) continue
            val partes = linha.trim().split('\t')
            if (partes.size != 2) return emptyList()
            val id = partes[0]
            val criado = partes[1].toLongOrNull()
            if (!isLocal(id) || criado == null || criado < 0) return emptyList()
            if (vistos.add(id)) saida.add(Entry(id, criado))
        }
        return saida.take(MAX)
    }

    // ---------------------------------------------------------------- criar, renomear e apagar na TV (PR 5 + PR 6)

    /** O que fazer quando alguém pede para criar (ou renomear) um perfil pela TV. */
    enum class Gate {
        /** Pode seguir. */
        FREE,
        /** Pede o PIN dos pais antes. */
        PIN,
        /** Não deixa (modo visita). */
        BLOCKED,
    }

    /**
     * Criar/renomear pela TV pode seguir? Por quê: uma visita não deixa perfis na TV, e uma criança no perfil dela não
     * enche a TV de perfis. Como: [visita] bloqueia sempre; com perfil de criança ativo ([criancaAtiva]) ou a HOME
     * trancada ([homeTrancada]), pede o PIN dos pais quando há PIN ([temPin]); sem PIN definido não dá para pedir (o
     * mesmo do TravaHome), então segue.
     */
    fun createGate(visita: Boolean, criancaAtiva: Boolean, homeTrancada: Boolean, temPin: Boolean): Gate = when {
        visita -> Gate.BLOCKED
        (criancaAtiva || homeTrancada) && temPin -> Gate.PIN
        else -> Gate.FREE
    }

    /** Onde mora um arquivo que o apagar tira. */
    enum class Place {
        /** files/player (favoritos@chave.json e os outros de [PerfilDados.ARQUIVOS_POR_PERFIL]). */
        PLAYER_FILES,
        /** noBackupFilesDir/midia_recente (capas "pacote@chave.jpg" do Continuar). */
        COVERS,
        /** getExternalFilesDir (a foto "perfil-<id>.jpg"). */
        PHOTOS,
    }

    /** Guardados com regra própria, que o lado Android esquece pela função de cada um. */
    enum class Store {
        /** MidiaRecente: os registros do Continuar com este perfil. */
        RECENT_MEDIA,
        /** AppProfileTv: a ficha dos apps deste perfil. */
        APP_PROFILE,
        /** SofyHabitsTv: os hábitos (volume por hora) deste perfil. */
        SOFY_HABITS,
        /** AgendaPerfisTv: as trocas agendadas para este perfil. */
        FAMILY_SCHEDULE,
        /** ServicosSync: a sincronização Trakt/Simkl presa a este perfil. */
        MOVIE_SYNC,
        /** LocalProfileStore: a linha do registro. Vem primeiro: daí em diante a HOME já não vê o perfil (nem o reativa). */
        REGISTRY,
    }

    /** Um alvo do apagar ([cleanupPlan]). */
    sealed class Target {
        data class DeleteFile(val place: Place, val name: String) : Target()
        data class RemoveKey(val prefs: String, val key: String) : Target()
        data class RemoveFromSet(val prefs: String, val key: String, val value: String) : Target()
        data class Forget(val store: Store, val key: String) : Target()
    }

    /** O que existe hoje na TV, para o plano achar os nomes que dependem de listar (capas, fotos, chaves do catálogo). */
    data class Known(
        val covers: Collection<String> = emptyList(),
        val photos: Collection<String> = emptyList(),
        val playerKeys: Collection<String> = emptyList(),
    )

    // Os arquivos de preferências que o apagar mexe. Nomes repetidos aqui de propósito (os donos são privados em outros
    // módulos); o LocalProfilesTest confere cada um contra o texto do dono.
    const val LAUNCHER_PREFS = br.paulo.tvlauncher.Prefs.LAUNCHER   // ordem@chave, perfis_crianca
    const val PLAYER_PREFS = br.paulo.tvlauncher.Prefs.PLAYER       // chaves da CatalogActivity
    const val EXTRAS_PREFS = br.paulo.tvlauncher.Prefs.EXTRAS       // Extras: startup_app@id
    const val NAMES_PREFS = "perfil_nomes"       // Perfil: nome e manual|id
    const val PHOTO_PREFS = "foto_perfil"        // FotoPerfil: manual|id
    private val EXT_FOTO = listOf("jpg", "jpeg", "png")

    /**
     * Tudo o que apagar o perfil local [id] (chave curta [chave]) tira da TV. Para quê: não sobrar nada preso a um id
     * que não existe mais (favoritos, capas, sincronização...). Como: devolve a lista; quem executa é o lado Android.
     * Só um id local ([isLocal]) com [chave] = [PerfilDados.sanitizar] dele; qualquer outra coisa (conta Google, id
     * mexido) devolve a lista vazia. NUNCA entra um arquivo ou chave sem `@chave`/`_chave`: a cópia compartilhada
     * (favoritos.json, "ordem", "marco_filmes_") fica intacta (teste). As regras "perfil:id" da SoSe não entram: uma
     * condição de perfil que não existe nunca casa, então a regra já fica parada sozinha.
     */
    fun cleanupPlan(id: String, chave: String, conhecidos: Known = Known()): List<Target> {
        if (!isLocal(id) || PerfilDados.sanitizar(id) != chave || chave != id) return emptyList()
        val alvos = ArrayList<Target>()
        alvos += Target.Forget(Store.REGISTRY, id)
        // os 5 arquivos do player por perfil
        for (base in PerfilDados.ARQUIVOS_POR_PERFIL.sorted()) alvos += Target.DeleteFile(Place.PLAYER_FILES, PerfilDados.nomeArquivo(base, chave))
        // capas do Continuar: "pacote@chave.jpg"
        val capa = Regex("[^@/\\\\]+@" + Regex.escape(chave) + "\\.jpg")
        conhecidos.covers.filter { capa.matches(it) }.sorted().forEach { alvos += Target.DeleteFile(Place.COVERS, it) }
        // a foto "perfil-<id>.jpg" (e .jpeg/.png postas por adb)
        val fotos = EXT_FOTO.map { "perfil-$id.$it" }.toSet()
        conhecidos.photos.filter { it in fotos }.sorted().forEach { alvos += Target.DeleteFile(Place.PHOTOS, it) }
        // preferências
        alvos += Target.RemoveKey(LAUNCHER_PREFS, PerfilDados.chavePrefs("ordem", chave))
        val catalogo = Regex("[a-z0-9]+_[a-z0-9]+_" + Regex.escape(chave))   // "${nome}_${kind}_<chave>" da CatalogActivity
        conhecidos.playerKeys.filter { catalogo.matches(it) }.sorted().forEach { alvos += Target.RemoveKey(PLAYER_PREFS, it) }
        alvos += Target.RemoveKey(EXTRAS_PREFS, "startup_app@$id")
        alvos += Target.RemoveKey(EXTRAS_PREFS, br.paulo.tvlauncher.settings.SystemLook.chaveDoPerfil(chave))   // o tema do perfil
        alvos += Target.RemoveKey(EXTRAS_PREFS, br.paulo.tvlauncher.settings.FocusStyle.chaveDoPerfil(chave))   // o foco do perfil (caça 02/12/2026)
        alvos += Target.RemoveFromSet(LAUNCHER_PREFS, "perfis_crianca", chave)
        alvos += Target.RemoveKey(NAMES_PREFS, id)
        alvos += Target.RemoveKey(NAMES_PREFS, "manual|$id")
        alvos += Target.RemoveKey(PHOTO_PREFS, "manual|$id")
        // guardados com regra própria
        alvos += Target.Forget(Store.RECENT_MEDIA, chave)
        alvos += Target.Forget(Store.APP_PROFILE, chave)
        alvos += Target.Forget(Store.SOFY_HABITS, chave)
        alvos += Target.Forget(Store.FAMILY_SCHEDULE, id)
        alvos += Target.Forget(Store.MOVIE_SYNC, chave)
        return alvos.filter { seguro(it, id, chave) }
    }

    /** A trava final do [cleanupPlan]: cada alvo leva o perfil no nome (nunca a cópia compartilhada). */
    private fun seguro(t: Target, id: String, chave: String): Boolean = when (t) {
        is Target.DeleteFile -> '/' !in t.name && '\\' !in t.name && when (t.place) {
            Place.PLAYER_FILES, Place.COVERS -> t.name.contains("@$chave.")
            Place.PHOTOS -> t.name.startsWith("perfil-$id.")
        }
        is Target.RemoveKey -> t.key.endsWith("@$chave") || t.key.endsWith("_$chave") || t.key == id || t.key == "manual|$id"
        is Target.RemoveFromSet -> t.value == chave
        is Target.Forget -> t.key == chave || t.key == id
    }
}
