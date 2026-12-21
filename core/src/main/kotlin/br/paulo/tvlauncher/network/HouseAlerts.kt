package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.settings.Extras

/**
 * Avisos de segurança da casa por cima de qualquer app (lacuna 5, 08/12/2026): só o que importa (campainha, pessoa
 * desconhecida na câmera, alarme da casa disparou), cada tipo com a sua chave em [Extras.Chave]. Nada de aviso comum
 * por cima do filme: o resto continua sob o Não perturbe.
 *
 * Pura (sem rede nem tela), testada na JVM. Quem lê os sensores é o CasaHA (:ui); a janela é do AvisoTv.
 * Cada tipo guarda o id da entidade do Home Assistant em prefs próprias do CasaHA ([prefsChave]).
 */
object HouseAlerts {
    enum class Tipo(
        /** Chave nas prefs do CasaHA com o id da entidade que dispara este aviso. */
        val prefsChave: String,
        /** Estado da entidade que conta como "disparou". */
        val estadoDisparo: String,
        /** Domínio exigido da entidade (evita ligar o aviso a uma luz por engano). */
        val dominios: Set<String>,
        /** O interruptor do tipo (Configurações e painel). */
        val chave: Extras.Chave,
    ) {
        CAMPAINHA("campainha", "on", setOf("binary_sensor", "input_boolean", "sensor"), Extras.Chave.AVISO_CAMPAINHA),
        PESSOA("aviso_pessoa", "on", setOf("binary_sensor", "input_boolean"), Extras.Chave.AVISO_PESSOA),
        ALARME("aviso_alarme", "triggered", setOf("alarm_control_panel"), Extras.Chave.AVISO_ALARME),
    }

    /** O id é válido para o [tipo]? Vazio vale (desliga o tipo). */
    fun idValido(tipo: Tipo, id: String): Boolean =
        id.isEmpty() || (HomeAssistantRules.isValidId(id) && id.substringBefore('.') in tipo.dominios)

    /** O tipo pode mostrar agora? Interruptor ligado E uma entidade escolhida. */
    fun ativo(tipo: Tipo, interruptorLigado: Boolean, entidade: String): Boolean = interruptorLigado && entidade.isNotEmpty()

    /**
     * Detecta a passagem para o estado de disparo, uma vez só (as voltas a cada 3 s não repetem o aviso). O estado novo
     * fica guardado na mesma chamada, como na campainha (auditoria de 10/11/2026).
     */
    class Borda(private val alvo: String) {
        private var antes = ""
        @Synchronized fun disparou(estado: String): Boolean {
            val d = estado == alvo && antes != alvo
            antes = estado
            return d
        }
    }
}
