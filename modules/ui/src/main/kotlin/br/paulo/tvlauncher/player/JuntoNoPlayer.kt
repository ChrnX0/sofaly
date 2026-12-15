package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import br.paulo.tvlauncher.settings.PlanosTv
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import br.paulo.tvlauncher.listen.SomNoFone
import br.paulo.tvlauncher.player.JuntoRegras
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.JsonSeguro

/**
 * O lado do player (processo ":player"): uma instância por tela de vídeo. Recebe os eventos da outra TV e manda os
 * daqui. Quem usa: VodActivity (filmes, séries, arquivos) e PlayerActivity (canais: só "mesmo canal" e reações).
 *
 * [aplicar] recebe o evento já com o alvo calculado: (tocando, posição alvo ou null = não pular). Ao aplicar um evento
 * de lá, os eventos daqui ficam calados por [ECO_MS] (senão a pausa voltaria como eco e as TVs brigariam).
 * Saiu do SessaoJunto.kt (no :app) na Refatoração G (02/12/2026): o processo principal (SessaoJunto, ContinuarOutraTv)
 * recebe pelo JuntoReceiver, chamado pelo nome; as ações moram no [JuntoRegras].
 */
class JuntoNoPlayer(private val a: Activity, private val aplicar: (tocando: Boolean, alvoMs: Long?) -> Unit,
                    private val posicao: () -> Long, private val tocandoAgora: () -> Boolean,
                    private val trocarCanal: ((nomeNormalizado: String) -> Unit)? = null) {
    companion object { const val ECO_MS = 1_200L; const val PAUSADO_MS = 60_000L }

    @Volatile var ativa = false; private set
    @Volatile var chaveSessao: String? = null; private set
    @Volatile var par: String? = null; private set
    private var chaveLocal: String? = null
    private var avisadoEpisodio: String? = null
    private var seq = System.currentTimeMillis()   // cresce mesmo entre telas
    private var caladoAte = 0L
    private var ultimoEnvio = 0L
    private val tela = android.os.Handler(android.os.Looper.getMainLooper())

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val antes = ativa
            ativa = i.getBooleanExtra("ativa", false)
            chaveSessao = i.getStringExtra("chave"); par = i.getStringExtra("par")
            val e = JuntoRegras.eventoDeJson(i.getStringExtra("evento")?.let { JsonSeguro.objeto(it) })
            // Canal ao vivo: "mesmo canal". A outra TV trocou (ou acabamos de entrar): troca aqui também.
            val canalLa = (e?.chave ?: chaveSessao?.takeIf { !antes })?.takeIf { JuntoRegras.tipoDaChave(it) == JuntoRegras.Tipo.CANAL }
            if (ativa && canalLa != null && canalLa != chaveLocal && trocarCanal != null) {
                caladoAte = System.currentTimeMillis() + ECO_MS
                trocarCanal.invoke(canalLa.removePrefix("canal:")); return
            }
            if (e == null || !ativa) return
            // Série: a outra TV já está em outro episódio. Avisa uma vez; quando este player chegar lá, voltam a andar juntas.
            if (e.chave != chaveLocal && JuntoRegras.mesmaSerie(e.chave, chaveLocal) && e.chave != avisadoEpisodio) {
                avisadoEpisodio = e.chave
                JuntoRegras.episodio(e.chave)?.let { (t, ep) ->
                    android.widget.Toast.makeText(a, a.getString(R.string.junto_outro_episodio, par ?: "", t, ep), android.widget.Toast.LENGTH_LONG).show()
                }
                return
            }
            if (e.chave != chaveLocal) return
            val alvo = JuntoRegras.alvo(posicao(), e.posMs, e.tocando, e.atrasoMs, 0, e.chave)
            if (alvo == null && e.tocando == tocandoAgora()) return
            caladoAte = System.currentTimeMillis() + ECO_MS
            aplicar(e.tocando, alvo)
        }
    }

    private val pulso = object : Runnable {
        override fun run() {
            // Pausado também pulsa, só que a cada minuto: mantém a sessão viva numa pausa longa (jantar), senão
            // ela passaria de [JuntoRegras.SESSAO_PARADA_MS] sem notícia e acabaria ao dar play de novo.
            if (ativa && (tocandoAgora() || ClockAge.of(ultimoEnvio) >= PAUSADO_MS)) enviar(tocandoAgora(), posicao(), null)
            tela.postDelayed(this, JuntoRegras.PULSO_MS)
        }
    }

    fun ligar() {
        SomNoFone.playerAbriu()
        val f = IntentFilter(JuntoRegras.ACAO_REMOTO)
        if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(receptor, f, Context.RECEIVER_NOT_EXPORTED) else a.registerReceiver(receptor, f)
        local("consultar")
        tela.postDelayed(pulso, JuntoRegras.PULSO_MS)
    }

    fun desligar() {
        SomNoFone.playerFechou()   // som no fone vive enquanto há player (com folga para o próximo episódio)
        tela.removeCallbacks(pulso)
        try { a.unregisterReceiver(receptor) } catch (_: Exception) {}   // limpeza: se já estava fechado/solto, não muda nada
    }

    /** O que está tocando aqui (chave de JuntoRegras.chave). Mudou para o título da sessão: entra. */
    fun tocandoTitulo(chave: String?) { chaveLocal = chave }

    /** Play/pause/pulo daqui. */
    fun mudou(tocando: Boolean, posMs: Long) {
        if (!ativa || System.currentTimeMillis() < caladoAte) return
        enviar(tocando, posMs, null)
    }

    fun reagir(r: String) { if (ativa) enviar(tocandoAgora(), posicao(), r) }

    private fun enviar(tocando: Boolean, posMs: Long, reacao: String?) {
        ultimoEnvio = System.currentTimeMillis()
        val e = JuntoRegras.Evento(++seq, tocando, posMs.coerceAtLeast(0), 0, chaveLocal, reacao)
        local("evento") { putExtra("evento", JuntoRegras.eventoParaJson(e).toString()) }
    }

    fun convidar(host: String, titulo: String) {
        val chave = chaveLocal ?: return
        local("convidar") { putExtra("host", host).putExtra("titulo", titulo).putExtra("chave", chave) }
    }

    fun sair() = local("sair")

    /** "Enviar para outra TV" (ContinuarOutraTv): escolhe a TV e manda título, posição e, se for da rede da casa, o endereço. */
    fun enviarPara(titulo: String, tvs: List<Pair<String, String>>, posMs: Long, url: String?) {
        if (!PlanosTv.pedir(a, Planos.Recurso.CONTINUAR_OUTRA_TV)) return   // plano: Pro
        val chave = chaveLocal ?: run { android.widget.Toast.makeText(a, a.getString(R.string.junto_sem_titulo), android.widget.Toast.LENGTH_LONG).show(); return }
        if (tvs.isEmpty()) { Estilo.lista(a, a.getString(R.string.cont_titulo), listOf(a.getString(R.string.junto_sem_tvs))) {}; return }
        Estilo.lista(a, a.getString(R.string.cont_escolher), tvs.map { it.second }) { i ->
            // O principal (JuntoReceiver -> ContinuarOutraTv.doPlayer) fala com a outra TV.
            a.sendBroadcast(Intent(JuntoRegras.ACAO_ENVIAR).setClassName(a.packageName, AppIdentity.className(JuntoRegras.RECEPTOR))
                .putExtra("host", tvs[i].first).putExtra("titulo", titulo).putExtra("chave", chave).putExtra("pos", posMs).putExtra("url", url))
        }
    }

    private fun local(op: String, extra: Intent.() -> Unit = {}) {
        a.sendBroadcast(Intent(JuntoRegras.ACAO_LOCAL).setClassName(a.packageName, AppIdentity.className(JuntoRegras.RECEPTOR))
            .putExtra("op", op).apply(extra))
    }

    /**
     * O menu "Assistir junto" do player: sem sessão, a lista das TVs da conta (para convidar); com sessão, reações e
     * "Sair". As TVs vêm por [tvs] (o processo do player não tem a lista do túnel: ela vem do principal no broadcast).
     */
    fun menu(titulo: String, tvs: List<Pair<String, String>>) {
        if (chaveLocal == null) { android.widget.Toast.makeText(a, a.getString(R.string.junto_sem_titulo), android.widget.Toast.LENGTH_LONG).show(); return }
        if (ativa) {
            val itens = JuntoRegras.REACOES + a.getString(R.string.junto_sair)
            Estilo.lista(a, a.getString(R.string.junto_com, par ?: ""), itens) { i ->
                if (i < JuntoRegras.REACOES.size) reagir(JuntoRegras.REACOES[i]) else sair()
            }
            return
        }
        // Plano: só quem CONVIDA precisa do Ultra; aceitar um convite (receberConvite) fica livre, para a sessão juntar
        // quem tem plano menor (Paulo, 17/11/2026: Ultra = sessão junto).
        if (!PlanosTv.pedir(a, Planos.Recurso.SESSAO_JUNTO)) return
        if (tvs.isEmpty()) {
            Estilo.lista(a, a.getString(R.string.junto_titulo), listOf(a.getString(R.string.junto_sem_tvs))) {}
            return
        }
        Estilo.lista(a, a.getString(R.string.junto_escolher), tvs.map { it.second }) { i -> convidar(tvs[i].first, titulo) }
    }
}
