package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Planos
import android.content.Context
import br.paulo.tvlauncher.family.Mural
import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.family.RecadoImagem
import br.paulo.tvlauncher.mcp.McpServidor
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.screensaver.FotosProtetor
import java.security.MessageDigest
import br.paulo.tvlauncher.FamiliaVistos
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Gatilhos
import br.paulo.tvlauncher.TvNotice

/**
 * Família conectada (degrau 3, 16/11/2026): filhos e netos mandam foto e recado para a TV por um LINK, sem conta e
 * sem app. O link é https://<nome da TV>.ts.net/familia/<token>, servido pelo túnel do Tailscale (o mesmo do MCP:
 * tunel/main.go repassa o :443 para o McpServidor). Nada passa por servidor nosso.
 *  - recado: aparece na tela por 1 minuto (cartão de recado) e fica no mural do protetor, com o nome de quem mandou;
 *  - foto: aparece na tela com o recado e entra nas fotos do protetor (FotosProtetor), com o nome "familia-...".
 * Nada de alerta de ausência nem de "a TV está ligada?": só aproxima (decisão do Paulo, 14/11).
 *
 * Segurança: token de 128 bits; a TV guarda o token (para mostrar o QR de novo) em prefs FORA do backup; comparação
 * em tempo constante; no máximo [MAX_POR_DIA] envios por dia; foto só JPEG/PNG/WEBP até [MAX_FOTO]; texto passa pelas
 * mesmas limpezas do recado. Trocar o link invalida o antigo na hora. Regras puras em [Regras] (FamiliaConectadaTest).
 */
object FamiliaConectada {
    const val MAX_POR_DIA = 40
    const val MAX_FOTO = 3 * 1024 * 1024
    const val MAX_NOME = 30
    private const val PREFS = "familia_link"

    object Regras {
        private val TOKEN = Regex("^[0-9a-f]{32}$")
        /** Ações do link. Degrau 4: "video" (RecadoVideo) e "estado" (a página pergunta se os vídeos estão aceitos). */
        val ACOES = setOf("recado", "foto", "video", "estado")

        fun tokenValido(t: String?) = t != null && TOKEN.matches(t)

        /**
         * Horário de silêncio (revisão de segurança 04/12/2026): de 23h às 7h o recado chega SEM som e SEM acender a tela
         * (quem tiver o link, ou o link vazado, não acorda a casa de madrugada). O texto continua no mural do painel
         * rápido e a foto entra nas do protetor; só o aviso de tela cheia fica de fora.
         */
        const val SILENCIO_DE = 23
        const val SILENCIO_ATE = 7
        fun silencioso(hora: Int) = hora >= SILENCIO_DE || hora < SILENCIO_ATE

        /** Validades que o dono escolhe, em dias (0 = sem limite, o padrão de sempre). */
        val VALIDADES = listOf(0, 7, 30)
        fun proximaValidade(dias: Int): Int = VALIDADES[(VALIDADES.indexOf(dias).coerceAtLeast(0) + 1) % VALIDADES.size]

        /** O link criado em [criadoMs] já passou da validade? Sem validade ou sem data de criação (link antigo), nunca. */
        fun venceu(criadoMs: Long, dias: Int, agora: Long) = dias > 0 && criadoMs > 0 && ClockAge.of(criadoMs, agora) >= dias * 86_400_000L

        /** O token pedido bate com o guardado? Tempo constante; sem link ligado, nunca. */
        fun confere(pedido: String?, guardado: String?): Boolean =
            tokenValido(pedido) && tokenValido(guardado) && MessageDigest.isEqual(pedido!!.toByteArray(), guardado!!.toByteArray())

        /** "/familia/<token>" e "/familia/<token>/recado|foto|video|estado" -> (token, ação); "" = a página. Null = não é nosso. */
        fun rota(caminho: String): Pair<String, String>? {
            val p = caminho.removePrefix("/familia/").takeIf { it != caminho } ?: return null
            val partes = p.trimEnd('/').split('/')
            return when {
                partes.size == 1 -> partes[0] to ""
                partes.size == 2 && partes[1] in ACOES -> partes[0] to partes[1]
                else -> null
            }
        }

        /** Nome de quem manda: letras, números, espaço, . - ', até [MAX_NOME]. Vazio = "Família" (quem chama decide). */
        fun nome(bruto: String?): String = (bruto ?: "").filter { it.isLetterOrDigit() || it in " .-'" }
            .replace(Regex("\\s+"), " ").trim().take(MAX_NOME)

        /** Contador do dia: (dia, quantos). Novo dia zera. True = ainda pode mandar (e já conta este). */
        fun contar(dia: String, ultimoDia: String?, quantos: Int): Pair<Boolean, Int> {
            val n = if (dia == ultimoDia) quantos else 0
            return if (n >= MAX_POR_DIA) false to n else true to n + 1
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    /** O token do link, ou null se não há link ou ele passou da validade que o dono escolheu (aí vale como desligado). */
    fun token(ctx: Context): String? {
        val p = prefs(ctx)
        val t = p.getString("token", null)?.takeIf { Regras.tokenValido(it) } ?: return null
        return t.takeUnless { Regras.venceu(p.getLong("criado", 0L), p.getInt("validade_dias", 0), System.currentTimeMillis()) }
    }
    fun validadeDias(ctx: Context): Int = prefs(ctx).getInt("validade_dias", 0)
    /** Escolhe a validade. Link antigo, feito antes desta opção, começa a contar a partir de agora. */
    fun definirValidade(ctx: Context, dias: Int) {
        val e = prefs(ctx).edit().putInt("validade_dias", dias)
        if (dias > 0 && prefs(ctx).getLong("criado", 0L) == 0L) e.putLong("criado", System.currentTimeMillis())
        e.apply()
    }
    fun ligado(ctx: Context) = token(ctx) != null

    /**
     * Liga (ou troca) o link: um token novo; o antigo deixa de valer na hora (o apply muda a memória já, e é dela que o
     * servidor lê; o disco vem logo depois, fora da thread da tela: caça 03/12/2026).
     */
    fun novoLink(ctx: Context): String = Cenas.gerarToken().also {
        prefs(ctx).edit().putString("token", it).putLong("criado", System.currentTimeMillis()).apply(); ajustarServidor(ctx)
    }
    fun desligar(ctx: Context) { prefs(ctx).edit().remove("token").apply(); ajustarServidor(ctx) }

    /** O servidor e o túnel sobem também só pelo link (McpServidor.precisaServidor), sem ligar o acesso do Claude. */
    private fun ajustarServidor(ctx: Context) = Fundo.rodar("familia-tunel") { McpServidor.ajustar(ctx); TunelTailscale.ajustar(ctx) }

    /** O endereço para o QR, ou null se o acesso de fora (túnel) ainda não tem nome. */
    fun link(ctx: Context): String? {
        val t = token(ctx) ?: return null
        val nome = TunelTailscale.nome(ctx) ?: return null
        return "https://$nome/familia/$t"
    }

    @Synchronized fun podeMandar(ctx: Context): Boolean {
        val dia = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val p = prefs(ctx)
        val (ok, n) = Regras.contar(dia, p.getString("dia", null), p.getInt("quantos", 0))
        p.edit().putString("dia", dia).putInt("quantos", n).apply()
        return ok
    }

    /** Recado (e foto opcional) que chegou. Devolve null se deu certo, ou o código do erro para a página. */
    fun receber(ctx: Context, nomeBruto: String?, texto: String?, foto: ByteArray?, rid: String? = null): String? {
        val app = ctx.applicationContext
        if (!Planos.permite(app, Planos.Recurso.FAMILIA_LINK)) return "desligado"   // plano: Pro (link de fora de casa)
        val quem = Regras.nome(nomeBruto).ifEmpty { app.getString(R.string.famc_alguem) }
        val t = texto?.let { Recado.limpar(it) }
        if (foto == null && t == null) return "vazio"
        if (foto != null && (foto.size > MAX_FOTO || RecadoImagem.tipo(foto) == null)) return "foto"
        // Abre a foto antes de contar: a que não abre gastava a cota do dia e deixava um "visto" sem recado (24/12/2026).
        val bmp = foto?.let { RecadoImagem.decodificar(it) ?: return "foto" }
        if (!podeMandar(app)) return "limite"
        val titulo = app.getString(R.string.famc_de, quem)
        val calado = Regras.silencioso(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
        val vistoId = FamiliaVistos.registrar(app, rid, quem, t, foto != null)   // "❤ Vi": OK no aviso avisa quem mandou
        if (foto != null) {
            // Também nas fotos do protetor (a pasta tem limite: cheia, só não guarda; o cartão aparece mesmo assim).
            val nome = "familia-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) +
                when (RecadoImagem.tipo(foto)) { RecadoImagem.Tipo.PNG -> ".png"; RecadoImagem.Tipo.WEBP -> ".webp"; else -> ".jpg" }
            FotosProtetor.receber(app, nome, foto.size.toLong(), foto.inputStream())
            TvNotice.show(app, titulo, t ?: "📷", 60, sound = !calado, keepIfScreenOff = !calado, image = bmp, seenId = vistoId)
        } else {
            TvNotice.show(app, titulo, t!!, 60, sound = !calado, keepIfScreenOff = !calado, seenId = vistoId)
        }
        Gatilhos.disparar(app, Gatilhos.Evento.RECADO_CHEGOU)   // elevação 10.6
        if (t != null) Mural.editar(app) { Mural.adicionar(it, Mural.Lista.RECADOS, "$quem: $t") }
        return null
    }
}
