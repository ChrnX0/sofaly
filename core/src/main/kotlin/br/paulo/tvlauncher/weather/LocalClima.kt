package br.paulo.tvlauncher.weather

import android.content.Context
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.network.Endereco

/**
 * O endereço da casa para o clima (05/11/2026): o dono digita o CEP e o número (Configurações do launcher ou painel) e
 * o launcher acha as coordenadas sozinho (Endereco.kt). Não há coordenada digitada à mão nem fixa no código.
 *
 * Ordem da localização (Localizacao.kt): Wi-Fi do Android > ESTE endereço > IP da internet > o último ponto que deu certo.
 * Guardado nas preferências "launcher" (entra no backup do painel) e só na TV: nunca vai para o git nem para o APK.
 * Pelo adb (teste):
 *   am broadcast -a br.paulo.tvlauncher.LOCAL_CLIMA --es cep 01001000 --es numero 100 -n br.paulo.tvlauncher/.ControleShizukuAdbReceiver
 *   (sem --es cep = apaga o endereço)
 */
object LocalClima {
    private const val PREFS = Prefs.LAUNCHER
    const val CHAVE_NOME = "clima_local_nome"
    const val CHAVE_LAT = "clima_local_lat"
    const val CHAVE_LON = "clima_local_lon"
    const val CHAVE_CEP = "clima_local_cep"
    const val CHAVE_NUMERO = "clima_local_numero"
    /** Quando o lugar foi trocado (gravar ou limpar), em ms: a HOME compara com a hora do clima salvo ([climaDeAntes]). */
    const val CHAVE_ALTERADO = "clima_local_em"
    const val MAX_NOME = 40

    class Lugar(val nome: String, val lat: Double, val lon: Double, val cep: String = "", val numero: String = "")

    /** O endereço cadastrado (já com as coordenadas), ou null se ninguém cadastrou. */
    fun ler(ctx: Context): Lugar? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Guardado como texto: Float perderia casas decimais (e o SharedPreferences não tem Double).
        val lat = p.getString(CHAVE_LAT, null)?.toDoubleOrNull() ?: return null
        val lon = p.getString(CHAVE_LON, null)?.toDoubleOrNull() ?: return null
        if (!coordenadaValida(lat, lon)) return null
        return Lugar(p.getString(CHAVE_NOME, null).orEmpty(), lat, lon, p.getString(CHAVE_CEP, null).orEmpty(), p.getString(CHAVE_NUMERO, null).orEmpty())
    }

    fun gravar(ctx: Context, lugar: Lugar) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CHAVE_NOME, lugar.nome).putString(CHAVE_LAT, lugar.lat.toString()).putString(CHAVE_LON, lugar.lon.toString())
            .putString(CHAVE_CEP, lugar.cep).putString(CHAVE_NUMERO, lugar.numero)
            .putLong(CHAVE_ALTERADO, System.currentTimeMillis())
            .apply()
    }

    fun limpar(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(CHAVE_NOME).remove(CHAVE_LAT).remove(CHAVE_LON).remove(CHAVE_CEP).remove(CHAVE_NUMERO)
            .putLong(CHAVE_ALTERADO, System.currentTimeMillis()).apply()
    }

    /** Quando o lugar foi trocado pela última vez (ms; 0 = nunca, ou antes de existir a marca). */
    fun alteradoEm(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(CHAVE_ALTERADO, 0L)

    /**
     * O clima salvo em [salvoEm] é de antes da última troca de lugar ([alteradoEm])? Então é de outra cidade e a HOME busca
     * já, sem esperar o ciclo de 5 min nem a trava de 2 min. Pega a troca feita com a HOME pausada (Configurações,
     * painel com um app na frente), quando o ouvinte das preferências dela não está ligado (caça r29). Não compara o
     * lugar salvo com o endereço: com a localização do Wi-Fi os dois diferem sempre e a HOME buscaria a cada volta.
     * Pura (ClimaLugarTest).
     */
    fun climaDeAntes(alteradoEm: Long, salvoEm: Long): Boolean = alteradoEm > salvoEm

    /** CEP + número -> coordenadas (rede: fora da thread da tela) e grava. Devolve o lugar gravado ou o erro. */
    fun definirPorCep(ctx: Context, cep: String?, numero: String?): Result<Lugar> =
        // Sem Nominatim (a política dele não serve a app pago) em todo build desde 19/11/2026: a coordenada vem da lista
        // de cidades do APK (precisão de cidade).
        Endereco.buscar(cep, numero, CidadesOffline.lista(ctx)) { Http.getTextOrNull(it) }.map { a ->
            Lugar(a.nome, a.lat, a.lon, Endereco.limparCep(cep).orEmpty(), Endereco.limparNumero(numero).orEmpty())
                .also { gravar(ctx, it) }
        }

    /**
     * Ideia 40 (14/11/2026): para quem está fora do Brasil, o nome da cidade no lugar do CEP. Desde 19/11/2026 os
     * dois caminhos chegam à mesma precisão (a cidade, pela lista do APK); o CEP só acha a cidade sem digitar o nome.
     */
    /** O que a pessoa digitou na tela de previsão: só 8 dígitos (com ou sem hífen/ponto) é CEP; o resto, nome de cidade. Pura. */
    fun ehCep(texto: String): Boolean = texto.trim().filterNot { it == '-' || it == '.' || it == ' ' }.let { t -> t.length == 8 && t.all { it in '0'..'9' } }

    /** Grava o lugar a partir de um campo só (CEP ou nome da cidade), como pede a tela de previsão sem lugar. Fora da thread da tela. */
    fun definirPorTexto(ctx: Context, texto: String): Result<Lugar> =
        if (ehCep(texto)) definirPorCep(ctx, texto.filter { it in '0'..'9' }, null) else definirPorCidade(ctx, texto)

    fun definirPorCidade(ctx: Context, cidade: String?): Result<Lugar> =
        // Lista de cidades do APK em todo build (19/11/2026): a busca da Open-Meteo é só para uso não comercial.
        Endereco.buscarCidadeOffline(cidade, CidadesOffline.lista(ctx))
            .map { a -> Lugar(a.nome, a.lat, a.lon).also { gravar(ctx, it) } }

    /** "Centro · CEP 01001-000, nº 100" (para as telas). */
    fun descrever(l: Lugar): String {
        val cep = if (l.cep.length == 8) "CEP ${l.cep.take(5)}-${l.cep.drop(5)}" else ""
        return listOf(l.nome, listOf(cep, l.numero.takeIf { it.isNotEmpty() }?.let { "nº $it" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(", "))
            .filter { it.isNotEmpty() }.joinToString(" · ")
    }

    fun coordenadaValida(lat: Double, lon: Double) =
        !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    /** Nome limpo (uma linha, sem caracteres de controle, até [MAX_NOME]); vazio vira "Local escolhido". */
    fun limparNome(nome: String?): String {
        val n = nome.orEmpty().filter { !it.isISOControl() }.trim().take(MAX_NOME)
        return n.ifEmpty { "Local escolhido" }
    }
}
