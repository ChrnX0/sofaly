package br.paulo.tvlauncher.privilege

import br.paulo.tvlauncher.settings.Extras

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
     *
     * Conta o [Parado] (de [parado]), não só o modo: com o plano sem o recurso, ou numa versão sem empréstimo (Play,
     * que chega aqui como [Parado.PLANO]), o servidor nunca sobe, então uma preferência de modo velha não recusa nada.
     * [Parado.SHIZUKU_OFICIAL] continua contando como empréstimo ligado (o dono ligou e há um shell emprestado na TV).
     * [rodando] cobre o intervalo em que o servidor ainda está de pé depois de o plano cair ou o modo desligar.
     */
    fun adbSoDoDono(parado: Parado, rodando: Boolean): Boolean =
        (parado == Parado.DESLIGADO || parado == Parado.PLANO) && !rodando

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

    /**
     * Comandos EXTRAS que mexem no dono ou fazem pelo adb o que na tela pede o PIN: recusados com o shell emprestado.
     * Revisão 02/12/2026 (2ª leva): receitas (aplicar/desfazer mudam apps e ajustes de uma vez), a lista de apps da hora
     * de dormir, devolver a HOME ao Google, restaurar a TV de fábrica (baseline), testar o modo de segurança. 04/12/2026:
     * o retrato da memória (heap dump com senhas e chaves, que o shell emprestado poderia ler em Android/data).
     * 10/12/2026: a IA do dono, que gasta o dinheiro dele e guarda a chave: trocar provedor/chave/teto (sofy_ai), a
     * chamada de teste (sofy_ai_test), a revisão das telas (screen_review) e o banco de prova (sofy_bench, _stop,
     * _dump com texto de telas, _clear; só o _status, que lê, fica livre). 11/12/2026: o mudo de teste (test_mute), que
     * deixaria o launcher mudo de propósito por horas. 23/12/2026: a marca de medida (measuring), que cala os alertas de lentidão.
     */
    val EXTRAS_SO_DO_DONO = setOf("migration_start", "migration_rollback", "migration_remove_legacy", "migration_auto",
        "hospede_desligar", "receitas_aplicar", "receitas_desfazer", "dormir_apps", "home_devolver", "baseline_restore",
        "modo_seguro_testar", "retrato", "sofy_ai", "sofy_ai_test", "screen_review", "sofy_bench", "sofy_bench_stop",
        "sofy_bench_dump", "sofy_bench_clear", "test_mute", "measuring")

    /**
     * O EXTRAS [comando] (com os extras que decidem: [chave] e [ligado] do "chave", [canal] do "canal") só vale para o
     * dono? Além da lista fixa: "chave" de uma [Extras.CHAVES_COM_PIN] na direção que a tela protege (a mesma regra de
     * [Extras.precisaPinNaTv]: as de família só ao desligar, as outras sempre) e "canal" quando troca (ler é livre).
     */
    fun extraSoDoDono(comando: String?, chave: String? = null, ligado: Boolean = false, canal: String? = null): Boolean =
        when (comando) {
            in EXTRAS_SO_DO_DONO -> true
            "chave" -> Extras.Chave.values().firstOrNull { it.name == chave }
                ?.let { Extras.precisaPinNaTv(it, ligadoAgora = !ligado, temPin = true) } ?: false
            "canal" -> canal != null
            else -> false
        }

    fun extraPermitido(comando: String?, adbSoDoDono: Boolean, chave: String? = null, ligado: Boolean = false,
                       canal: String? = null): Boolean = adbSoDoDono || !extraSoDoDono(comando, chave, ligado, canal)

    /**
     * Ações do ControleShizukuAdbReceiver (pelo último pedaço do nome) recusadas com o shell emprestado: OCULTAR
     * esconde/mostra apps pelo dono, o que na tela passa pelo PIN (controle parental).
     */
    val ACOES_SO_DO_DONO = setOf("OCULTAR")

    fun acaoSoDoDono(acao: String?): Boolean = acao?.substringAfterLast('.') in ACOES_SO_DO_DONO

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
