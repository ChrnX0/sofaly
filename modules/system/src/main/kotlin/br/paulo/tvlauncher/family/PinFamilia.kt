package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.panel.PinSeguro

/**
 * PIN das crianças (ideia 34): um segundo PIN, opcional, para destravar coisas NA FRENTE da criança (categoria oculta,
 * canal bloqueado, sair do modo simples, mexer na HOME, desligar a hora de dormir ou o tempo de tela). O PIN do painel
 * continua administrando a TV (painel, MCP, Configurações) e também vale nesses lugares: quem sabe o maior sabe o menor.
 * Guardado do mesmo jeito que o do painel (só o resumo PBKDF2, ver [PinSeguro]).
 */
object PinFamilia {
    enum class Novo { OK, INVALIDO, IGUAL_AO_PAINEL }

    /** O PIN novo das crianças pode ser gravado? Igual ao do painel não serve: daria o PIN do painel a quem só devia ter o outro. */
    fun conferirNovo(pin: String, igualAoPainel: Boolean): Novo = when {
        !PinSeguro.valido(pin) -> Novo.INVALIDO
        igualAoPainel -> Novo.IGUAL_AO_PAINEL
        else -> Novo.OK
    }

    /**
     * Confere um PIN digitado na TV. Primeiro o das crianças (o que mais se digita ali), depois o do painel. Cada
     * conferência é um PBKDF2 de ~1 s nesta TV: o do painel só roda se o das crianças falhou.
     * Não serve para uma caixa que conta erros (revisão de 02/12/2026): não diz QUAL dos dois acertou, e só o dos pais
     * pode zerar o contador. Essas caixas conferem os dois em separado e usam TentativasPin.conferido (PinFamiliaGateTest).
     */
    fun confereNaTv(pin: String, temFamilia: Boolean, confereFamilia: (String) -> Boolean, conferePainel: (String) -> Boolean): Boolean =
        (temFamilia && confereFamilia(pin)) || conferePainel(pin)
}
