package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.weather.Eclipse
import br.paulo.tvlauncher.weather.Localizacao

/**
 * O clima mostrado na HOME: o ponto de onde ele vem, o ícone que a busca mandou, chuva agora, eclipse e dia/noite.
 * Refatoração G (04/12/2026): estes campos estavam soltos na MainActivity só para um arquivo alcançar; agora ficam
 * juntos aqui e a MainActivity guarda um só ([br.paulo.tvlauncher.MainActivity.climaEstado]). Mesmos tipos, valores
 * iniciais e @Volatile.
 */
class HomeWeatherState {
    @Volatile var pontoAtual: Localizacao.Ponto? = null
    var ultimoChuvaAgora = false   // chuva provável agora: só o ícone (o fundo segue a chuva de verdade)
    var iconeClima: String? = null        // icone que o CLIMA mandou na ultima busca (o eclipse so o substitui enquanto dura)
    var ceuCoberto = false                // nuvens ou chuva (codigo > 2): o eclipse nao seria visto, entao fica o icone do clima
    var eclipseAgora: Eclipse.Estado? = null   // null = nao ha eclipse neste minuto
    /**
     * Dia/noite andando com o relógio, sem rede (auditoria 10/11/2026, home-3): antes só mudava numa busca de clima que deu
     * certo, e sem internet o sol ficava depois do pôr. Chamado por HomeWeatherTasks.eclipse.
     */
    var ultimoEDia: Boolean? = null
    // Saíram da MainActivity em 07/12/2026 (refatoração G), com os mesmos valores iniciais.
    var ultimoCodigo = -1
    var ultimoChovendo = false
    /** Asas da barra única: a linha do clima só aparece na forma curta (guarda-chuva + %); a frase fica para a Ilha. */
    var chuvaSoCurta = false
    var ultimaChance = -1   // a última chance passada a mostrarChance
    var ultimaTemp: Int? = null   // a temperatura mostrada no topo (para a linha "Hoje" da previsao bater com ela)
}
