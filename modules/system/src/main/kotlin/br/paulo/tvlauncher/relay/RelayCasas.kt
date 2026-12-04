package br.paulo.tvlauncher.relay

import br.paulo.tvlauncher.TvNotice
import android.content.Context
import android.content.Intent
import android.util.Log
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
    /** Lado A: B mandou o compromisso e já recebeu a apresentação daqui; falta B revelar a dele. */
    private class Oferta(val de: String, val compromisso: ByteArray, val minha: ByteArray, val ate: Long)
    /** Terminou: [nome] da outra casa e os números para conferir; [erro] quando não deu. */
    data class Fim(val nome: String?, val numeros: String?, val erro: Boolean)

    @Volatile var codigo: String? = null; private set
    @Volatile private var codigoAte = 0L
    @Volatile private var esperando: String? = null
    @Volatile private var esperandoAte = 0L
    @Volatile private var oferta: Oferta? = null
    /** Lado B: a apresentação daqui, guardada até a de A chegar (só então é revelada). */
    @Volatile private var revelar: ByteArray? = null
    @Volatile var pendente: Pendente? = null; private set
    @Volatile var fim: Fim? = null; private set
    /** A tela aberta escuta aqui (chamado fora da thread da tela). */
    @Volatile var aoMudar: (() -> Unit)? = null

    fun emAndamento(): Boolean {
        val agora = System.currentTimeMillis()
        return (codigo != null && agora < codigoAte) || (esperando != null && agora < esperandoAte) || oferta != null || pendente != null
    }

    fun casas(ctx: Context): List<RelayTv.Pareado> = RelayTv.pareados(ctx).filter { it.tv }

    private fun minha(ctx: Context): ByteArray? {
        val eu = RelayTv.identidade(ctx) ?: return null
        return RelayHouses.apresentacao(eu.id, eu.edPub, eu.xPub, PainelVizinhos.nomeDaTv(ctx))
    }

    private fun avisar() = runCatching { aoMudar?.invoke() }

    fun limpar() { codigo = null; esperando = null; oferta = null; revelar = null; pendente = null; fim = null }

    /** Lado A: pede um código ao servidor. Bloqueia (rede). Null = não deu (sem internet, servidor fora). */
    fun abrirCodigo(ctx: Context): String? {
        limpar()
        val r = runCatching { RelayTv.pedir(ctx, "POST", "/v1/pairing") }.getOrNull() ?: return null
        val c = if (r.codigo == 201) runCatching { JSONObject(r.corpo).optString("code") }.getOrNull() else null
        if (c == null || !RelayHouses.CODIGO.matches(c)) { Log.w(TAG, "código: HTTP ${r.codigo}"); return null }
        codigo = c; codigoAte = System.currentTimeMillis() + VALIDADE_MS
        RelayTv.ajustar(ctx)
        return c
    }

    /** Lado B: usa o código digitado. Bloqueia. false = código errado/vencido ou sem rede. */
    fun usarCodigo(ctx: Context, digitado: String): Boolean {
        limpar()
        val c = RelayHouses.codigo(digitado) ?: return false
        val minha = minha(ctx) ?: return false
        // Só o compromisso vai agora; a apresentação sai depois que a de A chegar (ver RelayHouses).
        val r = runCatching { RelayTv.pedir(ctx, "POST", "/v1/pairing/$c", RelayHouses.compromisso(minha)) }.getOrNull() ?: return false
        val tv = if (r.codigo == 200) runCatching { JSONObject(r.corpo).optString("tv") }.getOrNull() else null
        if (tv == null || !RelayCrypto.ID_RE.matches(tv)) { Log.w(TAG, "usar código: HTTP ${r.codigo}"); return false }
        if (tv == RelayTv.identidade(ctx)?.id) return false   // o código desta própria TV
        esperando = tv; esperandoAte = System.currentTimeMillis() + VALIDADE_MS; revelar = minha
        RelayTv.ajustar(ctx)
        return true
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
        val o = oferta
        when {
            // B: a apresentação de A chegou; só agora B revela a dele e os dois mostram os mesmos números.
            esperando == p.id && agora < esperandoAte && pendente == null && revelar != null -> {
                val minha = revelar!!
                esperando = null; revelar = null
                val ok = runCatching { RelayTv.pedir(ctx, "POST", "/v1/envelope/$de", minha).codigo == 201 }.getOrDefault(false)
                if (!ok) { Log.w(TAG, "revelar: servidor não guardou"); return true }
                pendente = Pendente(p, RelayHouses.conferenciaV2(dados, minha), devolver = false, novo = true)
                avisar()
                if (aoMudar == null) abrirTela(ctx)
            }
            // A: B revelou a apresentação dele; tem que ser a do compromisso (senão alguém trocou no caminho).
            o != null && o.de == p.id && agora < o.ate && pendente == null -> {
                oferta = null
                if (!RelayHouses.confere(o.compromisso, dados)) { Log.w(TAG, "apresentação de $de não bate com o compromisso: descartada"); return true }
                pendente = Pendente(p, RelayHouses.conferenciaV2(o.minha, dados), devolver = true, novo = true)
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
        val c = RelayHouses.lerCompromisso(dados) ?: return
        if (codigo == null || agora >= codigoAte || pendente != null || oferta != null) { Log.i(TAG, "compromisso de $de fora de hora: ignorado"); return }
        val minha = minha(ctx) ?: return
        codigo = null   // o código é de uso único
        val ok = runCatching { RelayTv.pedir(ctx, "POST", "/v1/envelope/$de", minha).codigo == 201 }.getOrDefault(false)
        if (!ok) { Log.w(TAG, "apresentação daqui: servidor não guardou"); return }
        oferta = Oferta(de, c, minha, agora + VALIDADE_MS)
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
