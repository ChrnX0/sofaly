package br.paulo.tvlauncher.relay

import br.paulo.tvlauncher.TvNotice
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelVizinhos
import org.json.JSONObject

/**
 * TVs de outras casas pelo api.sofaly.tv (Assistir junto sem Tailscale, 26/11/2026). A parte pura (código, apresentação,
 * números de conferência, a lista fechada da Sessão junto) está em [RelayHouses]; a tela é a [CasasActivity].
 *
 * Quem MOSTRA o código ([abrirCodigo]) é quem confirma: quando a apresentação da outra TV chega, a tela pergunta com os
 * 4 números; no OK ([confirmar]) guarda a outra e manda a apresentação daqui. Quem DIGITA o código ([usarCodigo]) recebe
 * essa apresentação, mostra os MESMOS 4 números e só guarda a outra no OK daqui também (as duas casas conferem).
 *
 * Estado em memória de propósito: um pareamento que o launcher perdeu no meio (reinício) só recomeça com código novo.
 */
object RelayCasas {
    /** "Continuar na outra TV" chegou de outra casa (ContinuarOutraTv.receber, no :ui; ligado no CoreHooks). */
    @Volatile var onContinue: (ctx: Context, body: JSONObject?, from: String) -> Unit = { _, _, _ -> }
    /** Uma chamada da Sessão junto chegou de outra casa (SessaoJunto.doRelay, no :ui; ligado no CoreHooks). */
    @Volatile var onTogether: (ctx: Context, from: String, path: String, body: JSONObject) -> Unit = { _, _, _, _ -> }

    private const val TAG = "TvLauncher.Casas"
    /** O código vale 10 min no servidor (LIMITS.pairingTtlSec); aqui a espera é a mesma. */
    const val VALIDADE_MS = 10 * 60_000L
    /** A apresentação mandada pelo celular (atalho) vale um dia: a outra TV pode estar desligada quando o celular manda. */
    const val CELULAR_ATE_MS = 24 * 60 * 60_000L

    /**
     * A outra TV chegou e espera o OK daqui, com os 4 números na tela. [devolver] true = lado que mostrou o código (no OK
     * manda a apresentação daqui); false = lado que digitou (a outra já confirmou; no OK só guarda). Revisão 27/11/2026:
     * os números são conferidos nos DOIS lados, não só em quem mostrou o código.
     */
    data class Pendente(val pedido: RelayPairing.Pedido, val numeros: String, val devolver: Boolean = true, val novo: Boolean = false)
    /** Terminou: [nome] da outra casa e os números para conferir; [erro] quando não deu. */
    data class Fim(val nome: String?, val numeros: String?, val erro: Boolean)

    @Volatile var codigo: String? = null; private set
    @Volatile private var codigoAte = 0L
    @Volatile private var esperando: String? = null
    @Volatile private var esperandoAte = 0L
    /** Lado A: B mandou o compromisso e já recebeu a apresentação daqui; falta B revelar a dele. */
    @Volatile private var ladoA: RelayCompromisso.LadoA? = null
    @Volatile private var ladoAAte = 0L
    /** Lado B: guarda a apresentação daqui até a de A chegar (só então é revelada). */
    @Volatile private var ladoB: RelayCompromisso.LadoB? = null
    @Volatile var pendente: Pendente? = null; private set
    @Volatile var fim: Fim? = null; private set
    /** A tela aberta escuta aqui (chamado fora da thread da tela). */
    @Volatile var aoMudar: (() -> Unit)? = null

    fun emAndamento(): Boolean {
        val agora = System.currentTimeMillis()
        return (codigo != null && agora < codigoAte) || (esperando != null && agora < esperandoAte) || (ladoA != null && agora < ladoAAte) || pendente != null
    }

    fun casas(ctx: Context): List<RelayTv.Pareado> = RelayTv.pareados(ctx).filter { it.tv }

    private fun minha(ctx: Context): ByteArray? {
        val eu = RelayTv.identidade(ctx) ?: return null
        return RelayHouses.apresentacao(eu.id, eu.edPub, eu.xPub, PainelVizinhos.nomeDaTv(ctx))
    }

    private fun avisar() = runCatching { aoMudar?.invoke() }

    fun limpar() { codigo = null; esperando = null; ladoA = null; ladoB = null; pendente = null; fim = null }

    /** Lado A: pede um código ao servidor. Bloqueia (rede). Null = não deu (sem internet, servidor fora). */
    fun abrirCodigo(ctx: Context): String? {
        limpar()
        val r = runCatching { RelayTv.pedir(ctx, "POST", "/v1/pairing") }.getOrNull() ?: return null
        val c = if (r.codigo == 201) runCatching { JSONObject(r.corpo).optText("code") }.getOrNull() else null
        if (c == null || !RelayHouses.CODIGO.matches(c)) { Log.w(TAG, "código: HTTP ${r.codigo}"); return null }
        codigo = c; codigoAte = System.currentTimeMillis() + VALIDADE_MS
        RelayTv.ajustar(ctx)
        return c
    }

    /** Lado B: usa o código digitado. Bloqueia. false = código errado/vencido ou sem rede. */
    /** Como foi o código digitado. Sem rede ou com o servidor fora não é "código errado" (04/12/2026: a tela dizia que era). */
    enum class Uso { OK, ERRADO, SEM_REDE }

    /**
     * Pura: [http] = código da resposta (null = nem chegou: sem rede, DNS, tempo esgotado); [tv] = id que voltou;
     * [minhaId] = o desta TV. 5xx/408/429 = o serviço não pôde agora, não o código.
     */
    fun usoDe(http: Int?, tv: String?, minhaId: String?): Uso = when {
        http == null || http >= 500 || http == 408 || http == 429 -> Uso.SEM_REDE
        http != 200 || tv == null || !RelayCrypto.ID_RE.matches(tv) || tv == minhaId -> Uso.ERRADO   // minhaId: o código desta própria TV
        else -> Uso.OK
    }

    fun usarCodigo(ctx: Context, digitado: String): Uso {
        limpar()
        val c = RelayHouses.codigo(digitado) ?: return Uso.ERRADO
        val minha = minha(ctx) ?: return Uso.ERRADO   // identidade ilegível (Keystore): como antes; não é a rede
        val lado = RelayCompromisso.LadoB(minha)
        // Só o compromisso vai agora; a apresentação sai depois que a de A chegar (ver RelayHouses).
        val r = runCatching { RelayTv.pedir(ctx, "POST", "/v1/pairing/$c", lado.compromisso) }.getOrNull()
        val tv = if (r?.codigo == 200) runCatching { JSONObject(r.corpo).optText("tv") }.getOrNull() else null
        val uso = usoDe(r?.codigo, tv, RelayTv.identidade(ctx)?.id)
        if (uso != Uso.OK || tv == null) { Log.w(TAG, "usar código: HTTP ${r?.codigo ?: "sem resposta"}"); return uso }
        esperando = tv; esperandoAte = System.currentTimeMillis() + VALIDADE_MS; ladoB = lado.also { it.esperarDe(tv) }
        RelayTv.ajustar(ctx)
        return Uso.OK
    }

    /**
     * Algo chegou na caixa postal. true = era uma apresentação (tratada ou descartada aqui); false = não é comigo
     * (envelope cifrado: segue o caminho normal do RelayTv).
     */
    fun chegou(ctx: Context, de: String, dados: ByteArray): Boolean {
        if (dados.isEmpty() || (dados[0] != RelayHouses.APRESENTACAO && dados[0] != RelayHouses.COMPROMISSO)) return false
        val eu = RelayTv.identidade(ctx) ?: return true
        val agora = System.currentTimeMillis()
        if (dados[0] == RelayHouses.COMPROMISSO) { compromissoChegou(ctx, de, dados, agora); return true }
        val p = RelayHouses.lerApresentacao(dados, de) ?: return true
        when {
            // B: a apresentação de A chegou; só agora B revela a dele e os dois mostram os mesmos números.
            esperando == de && agora < esperandoAte && pendente == null && ladoB != null -> {
                val rev = ladoB!!.aoReceberApresentacao(dados, de) ?: return true
                esperando = null; ladoB = null
                val ok = runCatching { RelayTv.pedir(ctx, "POST", "/v1/envelope/$de", rev.revelar).codigo == 201 }.getOrDefault(false)
                if (!ok) { Log.w(TAG, "revelar: servidor não guardou"); return true }
                pendente = Pendente(rev.resultado.outra, rev.resultado.numeros, devolver = false, novo = true)
                avisar()
                if (aoMudar == null) abrirTela(ctx)
            }
            // A: B revelou a apresentação dele; tem que ser a do compromisso (senão alguém trocou no caminho).
            ladoA != null && agora < ladoAAte && pendente == null -> {
                val r = ladoA!!.aoReceberRevelacao(dados, de)
                if (r != null) ladoA = null
                if (r == null) { Log.w(TAG, "apresentação de $de não bate com o compromisso: descartada"); return true }
                pendente = Pendente(r.outra, r.numeros, devolver = true, novo = true)
                avisar()
                if (aoMudar == null) abrirTela(ctx)
            }
            // A: TV antiga (sem compromisso) digitou o nosso código. Números antigos, de 4 dígitos. Uma vez só.
            codigo != null && agora < codigoAte && pendente == null -> {
                codigo = null
                pendente = Pendente(p, RelayHouses.conferencia(eu.xPub, p.xPub))
                avisar()
                if (aoMudar == null) abrirTela(ctx)
            }
            else -> Log.i(TAG, "apresentação de $de fora de hora: ignorada")
        }
        return true
    }

    /** A: alguém digitou o nosso código e mandou o compromisso. Responde na hora com a apresentação daqui. */
    private fun compromissoChegou(ctx: Context, de: String, dados: ByteArray, agora: Long) {
        if (codigo == null || agora >= codigoAte || pendente != null || ladoA != null) { Log.i(TAG, "compromisso de $de fora de hora: ignorado"); return }
        val a = RelayCompromisso.LadoA(minha(ctx) ?: return)
        val minha = a.aoReceberCompromisso(dados, de) ?: return
        codigo = null   // o código é de uso único
        val ok = runCatching { RelayTv.pedir(ctx, "POST", "/v1/envelope/$de", minha).codigo == 201 }.getOrDefault(false)
        if (!ok) { Log.w(TAG, "apresentação daqui: servidor não guardou"); return }
        ladoA = a; ladoAAte = agora + VALIDADE_MS
    }

    /** A: OK na tela. Guarda a outra TV e manda a apresentação daqui. Bloqueia (rede). */
    fun confirmar(ctx: Context): Boolean {
        val p = pendente ?: return false
        pendente = null
        if (!p.devolver || p.novo) {   // compromisso: as duas apresentações já foram trocadas; só falta guardar a outra aqui
            guardar(ctx, p.pedido)
            fim = Fim(p.pedido.nome, p.numeros, erro = false)
            avisar()
            return true
        }
        val corpo = minha(ctx) ?: return false
        val ok = runCatching { RelayTv.pedir(ctx, "POST", "/v1/envelope/${p.pedido.id}", corpo).codigo == 201 }.getOrDefault(false)
        if (ok) guardar(ctx, p.pedido)
        fim = Fim(p.pedido.nome, p.numeros, erro = !ok)
        avisar()
        return ok
    }

    fun recusar() { pendente = null; avisar() }

    private fun guardar(ctx: Context, p: RelayPairing.Pedido) {
        RelayTv.parear(ctx, RelayTv.Pareado(p.id, p.xPub, p.nome, tv = true))
        RelayTv.ajustar(ctx)
        Log.i(TAG, "casa conectada: ${p.id}")
    }

    /**
     * O celular [de] (pareado com o PIN) apresentou a TV de outra casa ([RelayHouses.lerCasa]). Guarda e avisa na tela.
     * Vale por [CELULAR_ATE_MS] (a TV desligada recebe quando ligar, no mesmo dia). Nunca vira "casa" um celular pareado
     * nem esta própria TV.
     */
    fun doCelular(ctx: Context, de: RelayTv.Pareado, m: RelayEnvelope.Mensagem) {
        val c = RelayHouses.lerCasa(m) ?: return
        val agora = System.currentTimeMillis()
        val motivo = when {
            agora - m.t > CELULAR_ATE_MS -> "chegou atrasado"
            c.id == RelayTv.identidade(ctx)?.id -> "é esta TV"
            RelayTv.pareados(ctx).any { it.id == c.id && !it.tv } -> "é um celular"
            else -> null
        }
        if (motivo != null) {
            br.paulo.tvlauncher.panel.PainelArmazem.registrar(ctx, "fora de casa: ${de.nome}", "outra casa ignorada", motivo)
            return
        }
        RelayTv.parear(ctx, RelayTv.Pareado(c.id, c.xPub, c.nome, tv = true))
        RelayTv.ajustar(ctx)
        Log.i(TAG, "casa conectada pelo celular: ${c.id}")
        br.paulo.tvlauncher.panel.PainelArmazem.registrar(ctx, "fora de casa: ${de.nome}", "outra casa conectada: ${c.nome}", "ok")
        br.paulo.tvlauncher.TvNotice.quick(ctx, ctx.getString(br.paulo.tvlauncher.resources.R.string.casas_titulo),
            ctx.getString(br.paulo.tvlauncher.resources.R.string.casas_pelo_celular, c.nome, de.nome), 8)
    }

    fun remover(ctx: Context, id: String) { if (casas(ctx).any { it.id == id }) RelayTv.esquecer(ctx, id) }

    private fun abrirTela(ctx: Context) {
        runCatching {
            ctx.startActivity(br.paulo.tvlauncher.TvScreens.intent(ctx, br.paulo.tvlauncher.TvScreens.HOUSES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(TAG, "tela: ${it.javaClass.simpleName}") }
    }

    // ---------------------------------------------------------------- Sessão junto pelo relay

    /** Host que a Sessão junto usa para uma casa do relay (as do Tailscale são "sofaly-<nome>" ou "onetv-<nome>"). */
    const val PREFIXO = "relay:"
    fun host(id: String) = PREFIXO + id
    fun idDoHost(host: String): String? = host.removePrefix(PREFIXO).takeIf { host.startsWith(PREFIXO) && RelayCrypto.ID_RE.matches(it) }

    /** Manda uma chamada da Sessão junto para a casa [id]. Bloqueia. true = o servidor guardou. */
    fun enviarJunto(ctx: Context, id: String, caminho: String, corpo: JSONObject?): Boolean {
        val casa = casas(ctx).firstOrNull { it.id == id } ?: return false
        val m = RelayHouses.junto(caminho, corpo, System.currentTimeMillis()) ?: return false
        return RelayTv.enviar(ctx, casa, m)
    }

    fun receberJunto(ctx: Context, de: RelayTv.Pareado, m: RelayEnvelope.Mensagem) {
        val (caminho, corpo) = RelayHouses.lerJunto(m) ?: run { Log.w(TAG, "fora da lista: ${m.tipo.take(20)}"); return }
        if (caminho == "/continuar") onContinue(ctx, corpo, host(de.id))
        else onTogether(ctx, host(de.id), caminho, corpo)
    }
}
