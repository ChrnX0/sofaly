package br.paulo.tvlauncher.privilege

/**
 * Quando o launcher pode emprestar o shell a outros apps (servidor do Shizuku embutido, 15/11/2026, "poder máximo").
 * Só lógica pura (sem Android), testada em RegrasEmprestimoTest.
 *
 * O servidor fica PARADO (e nenhum app recebe nada) se:
 *  - o dono não ligou (padrão de fábrica: desligado);
 *  - o plano não inclui o recurso (ponto único: Planos, recurso PODER_EMPRESTADO);
 *  - o app Shizuku oficial está instalado: os dois servidores brigariam pelos mesmos apps clientes, e quem tem o
 *    oficial já escolheu usar ele.
 */
object RegrasEmprestimo {
    enum class Modo { DESLIGADO, SOB_DEMANDA, SEMPRE }

    enum class Parado { NAO, DESLIGADO, PLANO, SHIZUKU_OFICIAL }

    /** Pacote do app Shizuku oficial (o "gerente" deles). */
    const val PACOTE_SHIZUKU_OFICIAL = "moe.shizuku.privileged.api"

    /** A permissão que os apps clientes PEDEM. O launcher não a define (definir conflitava com o app oficial). */
    const val PERMISSAO_CLIENTE = "moe.shizuku.manager.permission.API_V23"

    fun parado(modo: Modo, planoPermite: Boolean, oficialInstalado: Boolean): Parado = when {
        modo == Modo.DESLIGADO -> Parado.DESLIGADO
        !planoPermite -> Parado.PLANO
        oficialInstalado -> Parado.SHIZUKU_OFICIAL
        else -> Parado.NAO
    }

    /**
     * Revisão 02/12/2026 (lending-F1): o uid 2000 ainda é só de quem está no computador? Com o shell emprestado podendo
     * rodar (modo ligado ou servidor de pé), qualquer app autorizado roda comandos como o adb, com a permissão DUMP, e
     * chega ao ControleShizukuAdbReceiver. Daí trocava o PIN do painel e se aprovava sozinho. Então, com o empréstimo
     * ligado, o adb deixa de valer como prova de dono para o que mexe no PIN e no dono ([EXTRAS_SO_DO_DONO]).
     * O app Shizuku oficial (que também empresta o shell) fica de fora: quem o instalou já confiou o shell a esses
     * apps; mesmo assim, trocar um PIN que já existe pede tecla física na TV ([pinPeloAdb]).
     */
    fun adbSoDoDono(modo: Modo, rodando: Boolean): Boolean = modo == Modo.DESLIGADO && !rodando

    enum class PinPeloAdb { DEFINE, PERGUNTA_NA_TV, RECUSA }

    /**
     * O que fazer com um PAINEL_PIN que chegou pelo adb. Com o shell emprestado: recusa (o PIN se troca nas
     * Configurações da TV). Sem PIN ainda: define na hora (testes por adb numa TV nova continuam só pelo adb). Com PIN:
     * pergunta na TV e só uma tecla física do controle confirma (o shell injeta tecla, mas não tecla de aparelho real).
     */
    fun pinPeloAdb(adbSoDoDono: Boolean, temPin: Boolean): PinPeloAdb = when {
        !adbSoDoDono -> PinPeloAdb.RECUSA
        temPin -> PinPeloAdb.PERGUNTA_NA_TV
        else -> PinPeloAdb.DEFINE
    }

    /** Comandos EXTRAS que mexem no dono ou passam por cima do PIN: recusados pelo adb com o shell emprestado. */
    val EXTRAS_SO_DO_DONO = setOf("migration_start", "migration_rollback", "migration_remove_legacy", "migration_auto",
        "hospede_desligar")

    fun extraPermitido(comando: String?, adbSoDoDono: Boolean): Boolean = adbSoDoDono || comando !in EXTRAS_SO_DO_DONO

    /** Lido das preferências: texto desconhecido (versão futura, arquivo mexido) = desligado. */
    fun modoDe(texto: String?): Modo = Modo.values().firstOrNull { it.name == texto } ?: Modo.DESLIGADO

    /** O app pede o Shizuku? (lista de permissões que o próprio app declara no manifesto) */
    fun ehCliente(pedidas: Array<String>?): Boolean = pedidas?.contains(PERMISSAO_CLIENTE) == true

    /**
     * Comando de partida do servidor, o mesmo que o starter do Shizuku monta: app_process apontando para o APK do
     * launcher, numa sessão nova (setsid), sem entrada nem saída, para sobreviver ao fim do shell do adb. O
     * redirecionamento fica no GRUPO "( ... )": senão o subshell segura a saída do adb aberta (medido em 04/11: 20 s).
     * "sleep 2" no fim: se o shell do adb fechasse na hora, levaria junto o subshell antes do setsid (medido em 04/11).
     */
    fun comandoPartida(apk: String, libs: String): String {
        require(apk.none { it.isWhitespace() || it in "'\"`$;&|<>()\\" }) { "caminho do APK inesperado" }
        require(libs.none { it.isWhitespace() || it in "'\"`$;&|<>()\\" }) { "caminho das libs inesperado" }
        return "(cd / && CLASSPATH=$apk exec setsid /system/bin/app_process -Djava.class.path=$apk " +
            "-Dshizuku.library.path=$libs /system/bin --nice-name=$NOME_PROCESSO $CLASSE) </dev/null >/dev/null 2>&1 & " +
            "sleep 2; echo disparado"
    }

    const val NOME_PROCESSO = "shizuku_server"
    const val CLASSE = "rikka.shizuku.server.ShizukuService"
}
