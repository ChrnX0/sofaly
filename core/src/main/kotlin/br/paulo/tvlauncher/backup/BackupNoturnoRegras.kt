package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.ClockAge
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * As contas do backup noturno cifrado (BackupNoturno.kt), sem nada de Android: assim dá para testar na JVM
 * (BackupNoturnoTest). Quando roda, quando tenta de novo, que nome o arquivo leva e quais cópias velhas saem.
 */
object BackupNoturnoRegras {
    /** Quantas cópias ficam em cada lugar (TV, NAS, pendrive). Uma por noite = uma semana para trás. */
    const val MANTER = 7
    /** Horário padrão: 3:30, quando quase nunca tem alguém vendo TV. Guardado em minutos desde a meia-noite. */
    const val PADRAO_MINUTO_DO_DIA = 3 * 60 + 30
    /** TV em uso na hora marcada: tenta de novo a cada [ESPERA_MIN] minutos, no máximo [MAX_TENTATIVAS] vezes. */
    const val ESPERA_MIN = 30
    const val MAX_TENTATIVAS = 4
    /** Tela acesa conta como "ociosa" só se ninguém apertou o controle por este tempo. */
    const val OCIOSO_MIN = 30L
    /** Sem cópia boa há mais que isto (TV desligada da tomada nas noites, por exemplo): tenta logo, sem esperar a noite. */
    const val ATRASO_MS = 48L * 60 * 60 * 1000
    const val PASTA_EXTERNA = "Sofaly-backup"
    /**
     * O nome que as pastas e os arquivos tinham antes da marca Sofaly (04/12/2026). Quem já tem cópias com ele continua com
     * elas: o Drive adota a pasta antiga se não achar a nova, e o nome do arquivo antigo ainda vale na lista e na rotação.
     * "sofaly-" ordena depois de "onetv-", então ordenar pelo nome continua sendo ordenar pelo tempo.
     */
    const val PASTA_LEGADA = "OneTV-backup"

    private val NOME = Regex("""(?:sofaly|onetv)-backup-\d{8}\.json""")

    /** Nome da cópia do dia: a data vai em ordem (ano primeiro), então ordenar pelo nome = ordenar pelo tempo. */
    fun nomeDoDia(quando: Long, fuso: TimeZone = TimeZone.getDefault()): String =
        "sofaly-backup-" + SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = fuso }.format(Date(quando)) + ".json"

    /** Só os arquivos com o nosso nome exato: a rotação nunca apaga outra coisa da pasta (nem no NAS, nem no pendrive). */
    fun nomeValido(nome: String) = NOME.matches(nome)

    /** Das cópias em [nomes], quais apagar para sobrarem as [manter] mais novas. Outros arquivos não entram na conta. */
    fun quaisApagar(nomes: Collection<String>, manter: Int = MANTER): List<String> =
        nomes.filter { nomeValido(it) }.sortedDescending().drop(manter)

    /** A próxima vez do horário [minutoDoDia] DEPOIS de [agora] (hoje, se ainda não passou; senão amanhã). */
    fun proximaVez(agora: Long, minutoDoDia: Int, fuso: TimeZone = TimeZone.getDefault()): Long {
        val m = minutoDoDia.coerceIn(0, 24 * 60 - 1)
        val c = Calendar.getInstance(fuso).apply {
            timeInMillis = agora
            set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= agora) c.add(Calendar.DAY_OF_MONTH, 1)   // add (e não +24 h): respeita horário de verão
        return c.timeInMillis
    }

    /** Depois de uma tentativa (feita, adiada ou desistida), o "atrasado" não adianta de novo por este tempo. */
    const val INTERVALO_ADIANTAR_MS = 24L * 60 * 60 * 1000

    /**
     * Quando agendar: a próxima noite, ou daqui a 15 min se a última cópia boa está atrasada ([atrasado]).
     * A tentativa adiantada também passa pela regra do ócio: nunca roda em cima de quem está vendo.
     * [ultimoAlarme] = quando o alarme rodou pela última vez (qualquer resultado). Se foi há menos de 24 h, NÃO adianta:
     * o adiantamento vale uma vez por dia; sem isso, TV em uso o dia todo virava um laço de 15 min + 4 adiamentos
     * com uma falha no registro a cada ~2 h.
     */
    fun quandoAgendar(agora: Long, minutoDoDia: Int, ultimoOk: Long, ligadoDesde: Long, fuso: TimeZone = TimeZone.getDefault(),
                      ultimoAlarme: Long = 0L): Long {
        val noite = proximaVez(agora, minutoDoDia, fuso)
        val adiantado = agora + 15 * 60_000L
        val podeAdiantar = ultimoAlarme <= 0L || ClockAge.of(ultimoAlarme, agora) >= INTERVALO_ADIANTAR_MS
        return if (podeAdiantar && atrasado(ultimoOk, ligadoDesde, agora) && adiantado < noite) adiantado else noite
    }

    /**
     * O alarme armado para [armadoPara] passou e não rodou? (22/12: o alarme é inexato, com janela de 1 h; um reinício
     * do app dentro da janela chamava o agendar(), que via a hora passada e o trocava pelo do dia seguinte.)
     * Vale também para a TV desligada na hora, por quanto tempo for: roda uma vez, porque depois de rodar o
     * [ultimoAlarme] (quando um alarme rodou pela última vez) passa a ser mais novo que [armadoPara].
     */
    fun alarmePerdido(armadoPara: Long, ultimoAlarme: Long, ligadoDesde: Long, agora: Long): Boolean =
        armadoPara > 0 && armadoPara <= agora && armadoPara >= ligadoDesde && ultimoAlarme < armadoPara

    /** Um adiamento guardado (TV em uso) ainda vale se cai no futuro: o agendar() normal não o pode sobrescrever. */
    fun adiamentoValido(pendenteEm: Long, agora: Long): Boolean = pendenteEm > agora

    /**
     * Atrasado = ligado há mais de 48 h e sem cópia boa nesse tempo. Conta a partir de quando foi ligado, para não
     * disparar logo que o dono liga (ele tem a linha "Fazer agora" para isso).
     */
    fun atrasado(ultimoOk: Long, ligadoDesde: Long, agora: Long): Boolean {
        val referencia = maxOf(ultimoOk, ligadoDesde)
        return referencia > 0 && ClockAge.of(referencia, agora) > ATRASO_MS
    }

    /**
     * A TV está livre para o backup? Tela apagada = sim. Com o protetor de tela na frente = sim. Tela acesa sem
     * protetor = só se NADA está tocando (filme/série não aperta tecla por horas: [tocandoMidia] = AudioManager
     * isMusicActive) e ninguém apertou o controle há [OCIOSO_MIN] min; e se não dá para ver as teclas (acessibilidade
     * desligada), não arrisca. O backup é leve, mas o PBKDF2 ocupa a CPU de 32 bits por 1 a 2 s e o envio usa a rede.
     */
    fun tvOciosa(telaAcesa: Boolean, protetorNaTela: Boolean, minutosSemTecla: Long, vejoTeclas: Boolean,
                 tocandoMidia: Boolean = false): Boolean =
        !telaAcesa || protetorNaTela || (!tocandoMidia && vejoTeclas && minutosSemTecla >= OCIOSO_MIN)

    /** Depois da tentativa [tentativa] (0 = a da hora marcada) adiada, quando tentar de novo; null = desiste por hoje. */
    fun proximaTentativa(agora: Long, tentativa: Int): Long? =
        if (tentativa + 1 > MAX_TENTATIVAS) null else agora + ESPERA_MIN * 60_000L

    /** "onetv-backup-20261110.json" -> "10/11/2026" (lista do Restaurar do Drive); outro nome fica como veio. */
    fun diaDoNome(nome: String): String =
        Regex("""(\d{4})(\d{2})(\d{2})""").find(nome)?.destructured?.let { (a, m, d) -> "$d/$m/$a" } ?: nome


    /** Anda o horário em [delta] minutos, dando a volta no relógio. */
    fun mudarHorario(minutoDoDia: Int, delta: Int): Int = Math.floorMod(minutoDoDia + delta, 24 * 60)

    // ---------------------------------------------------------------- destino da cópia extra

    /**
     * Como o destino fica guardado: "" = só na TV, "pendrive", "drive" (Google Drive), "smb:<id da conta de mídia>" ou
     * "nuvem:<id da conta de mídia>" (OneDrive, Dropbox ou Box de "Na rede", ideia 98 de 14/11/2026).
     */
    const val SO_TV = ""
    const val PENDRIVE = "pendrive"
    const val DRIVE = "drive"
    private const val PREFIXO_SMB = "smb:"
    private const val PREFIXO_NUVEM = "nuvem:"

    fun destinoSmb(id: String) = PREFIXO_SMB + id
    /** O id da conta SMB do destino, ou null se o destino não é um NAS. */
    fun idSmb(destino: String): String? = destino.takeIf { it.startsWith(PREFIXO_SMB) }?.removePrefix(PREFIXO_SMB)?.ifEmpty { null }

    fun destinoNuvem(id: String) = PREFIXO_NUVEM + id
    /** O id da conta da nuvem do destino, ou null se o destino não é OneDrive/Dropbox/Box. */
    fun idNuvem(destino: String): String? = destino.takeIf { it.startsWith(PREFIXO_NUVEM) }?.removePrefix(PREFIXO_NUVEM)?.ifEmpty { null }

    /**
     * OK na linha "Cópia extra": só na TV -> cada pasta SMB cadastrada -> pendrive -> Google Drive (só com a conta
     * conectada, [comDrive]) -> cada conta de nuvem de "Na rede" ([idsNuvem]) -> só na TV.
     */
    fun proximoDestino(atual: String, idsSmb: List<String>, comDrive: Boolean = false, idsNuvem: List<String> = emptyList()): String {
        val opcoes = listOf(SO_TV) + idsSmb.map { destinoSmb(it) } + PENDRIVE + (if (comDrive) listOf(DRIVE) else emptyList()) +
            idsNuvem.map { destinoNuvem(it) }
        val i = opcoes.indexOf(atual)
        return opcoes[(i + 1) % opcoes.size]   // destino que sumiu (conta apagada): i = -1, volta ao começo
    }

    // ---------------------------------------------------------------- motivo para a Sofy (#1910)

    /**
     * Porquê: o barramento da Sofy recebia só "night_backup falhou", sem detalhe, e o caso de reparo ficava aberto sem
     * pista (o texto da tela pode ter o nome da pasta do NAS ou da conta, dado da casa, e não vai para o barramento).
     * Para quê: o Observador e o diagnóstico sabem em que etapa e por que falhou, sem adivinhar.
     * Como: só códigos fixos: etapa + tipo do destino + motivo de [ErroMotivo] (não o nome da classe, que o R8 troca,
     * nem a mensagem, que pode ter caminho). Ex.: "parcial:pendrive:sem_destino", "montar:sem_espaco", "sem_senha".
     */
    fun motivoBus(etapa: String, destino: String? = null, erro: Throwable? = null, motivo: String? = null): String =
        listOfNotNull(etapa, destino?.let { tipoDestino(it) },
            erro?.let { br.paulo.tvlauncher.ErroMotivo.classificar(it).name.lowercase() },
            motivo?.let { slug(it) }?.ifEmpty { null }).joinToString(":")

    /** Erros que só acontecem quando a chave do Keystore sumiu, foi trocada ou invalidada (por nome: o último é classe do Android). */
    private val ERROS_DE_CHAVE_PERDIDA = setOf(
        "javax.crypto.BadPaddingException",   // inclui AEADBadTagException: a chave foi recriada e a tag GCM da senha antiga não confere
        "java.security.UnrecoverableKeyException",
        "android.security.keystore.KeyPermanentlyInvalidatedException")

    /**
     * Depois que o Keystore não abriu a senha guardada: apagar a senha (e desligar o backup) ou só pular esta noite?
     * Só apaga quando a chave foi perdida de fato ([erro] de chave perdida, ou null = a senha guardada está incompleta).
     * Qualquer outra falha (Keystore ocupado, serviço reiniciando, E/S) é passageira: apagar aqui obrigaria o dono a
     * criar a senha de novo, e a cópia de uma noite se refaz na seguinte. Pura (BackupNoturnoTest).
     */
    fun apagarSenhaGuardada(erro: Throwable?): Boolean {
        if (erro == null) return true
        var e: Throwable? = erro
        var voltas = 0
        while (e != null && voltas++ < 8) {
            var c: Class<*>? = e.javaClass
            while (c != null) { if (c.name in ERROS_DE_CHAVE_PERDIDA) return true; c = c.superclass }
            e = e.cause
        }
        return false
    }

    /** O tipo do destino sem o id da conta: "tv", "pendrive", "drive", "smb" ou "nuvem". */
    fun tipoDestino(destino: String): String = when {
        destino == PENDRIVE -> "pendrive"
        destino == DRIVE -> "drive"
        idSmb(destino) != null -> "smb"
        idNuvem(destino) != null -> "nuvem"
        else -> "tv"
    }

    /** Só a parte antes de ":" do motivo do ensaio ("arquivo estragado: <caminho>" vira "arquivo_estragado"), sem acento. */
    private fun slug(s: String): String =
        java.text.Normalizer.normalize(s.substringBefore(':'), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40)
}
