package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.StorageFailure
import br.paulo.tvlauncher.panel.DestinoPainel
import br.paulo.tvlauncher.resources.R
import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.format.Formatter
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.backup.StorageBackup
import br.paulo.tvlauncher.backup.StorageMode
import br.paulo.tvlauncher.backup.StorageModeRules
import br.paulo.tvlauncher.family.PinTv
import br.paulo.tvlauncher.home.AppStorage
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.ContaMidia

/**
 * "Pen drive e armazenamento" (pedido do Paulo, 20/11/2026, proposta C). Abre pela linha das Configurações > Sistema.
 *
 * Porquê: TVs com 4-8 GB enchem. Para quê: escolher, sem jargão, se o pen drive é comum, misto ou memória da TV, e
 * levar para ele os apps pesados e a área compartilhada. Como: StorageMode (shell próprio: `sm`, `pm`), regras puras
 * em StorageModeRules. Liga com: menu do app (AppStorage, segurar OK), "Gravar onde?" dos players (StorageMode.gravaveis)
 * e a unidade de rede (só a parte comum aparece no Windows como drive separado).
 *
 * Referências do desenho: o assistente "Formatar como armazenamento do dispositivo" do Android TV (recomendação, aviso
 * de pen drive lento, mover dados depois) e o molde Estilo.telaLista das telas do Sofaly (BackupNoturnoActivity).
 * Formatar APAGA o pen drive: caixa com o foco no Cancelar + PIN do painel (quando há PIN).
 */
class StorageActivity : Activity() {
    private lateinit var coluna: LinearLayout
    private var estado: StorageMode.Estado? = null
    private var velocidade = mutableMapOf<String, Double>()
    private val medindo = mutableSetOf<String>()
    private val autoMedidos = mutableSetOf<String>()
    private var misto = 50
    private var ocupado = false
    private var pinOk = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (VigiaAtualizacao.fechada(this)) return
        val (raiz, col) = Estilo.telaLista(this, getString(R.string.st_titulo), getString(R.string.st_explica))
        coluna = col
        setContentView(raiz)
        // Na hora, o que se sabe sem o shell (memória da TV e o pen da última leitura); o "Carregando" fica com o foco
        // enquanto o shell lê o resto: na TV não existe tela sem foco, senão o controle "não anda" (#518). Antes a tela
        // ficava ~3 s só com "Carregando…" (Sala, 15/12/2026).
        linha(getString(R.string.pp_carregando)) {}.requestFocus()
        recarregar(rapido = true)
    }

    private fun tam(b: Long) = Formatter.formatShortFileSize(this, b)

    private fun recarregar(rapido: Boolean = false) {
        val app = applicationContext
        Fundo.rodar("Storage") {
            // statfs + volumes do sistema (binder): fora da thread da tela, mas chega em milissegundos, bem antes do shell.
            if (rapido) runCatching { StorageMode.rapido(app) }.getOrNull()?.let { r ->
                runOnUiThread { if (!isDestroyed && estado == null) mostrarRapido(r) }
            }
            val e = runCatching { StorageMode.ler(app) }.getOrNull()
            runOnUiThread { if (!isDestroyed) { estado = e; montar() } }
        }
    }

    /** Acima do "Carregando" (que segue com o foco): a memória da TV e o pen como estavam na última leitura. */
    private fun mostrarRapido(r: StorageMode.Rapido) {
        var i = 0
        coluna.addView(Estilo.linhaTexto(this, getString(R.string.st_tv_livre, tam(r.livreTv), tam(r.totalTv))).apply { isFocusable = false },
            i++, Estilo.lpLinha(this))
        for ((tamanho, modo) in r.pens) coluna.addView(Estilo.secao(this, getString(R.string.st_pen, tam(tamanho), nomeModo(modo))), i++)
    }

    private fun linha(texto: String, ao: (() -> Unit)?): TextView {
        val t = Estilo.linhaTexto(this, texto).apply {
            if (ao != null) setOnClickListener { if (!ocupado) ao() } else isFocusable = false
        }
        coluna.addView(t, Estilo.lpLinha(this))
        return t
    }

    private fun secao(texto: String) = coluna.addView(Estilo.secao(this, texto))

    private fun nomeModo(m: StorageModeRules.Modo) = getString(when (m) {
        StorageModeRules.Modo.COMUM -> R.string.st_modo_comum
        StorageModeRules.Modo.MISTO -> R.string.st_modo_misto
        StorageModeRules.Modo.MEMORIA_TV -> R.string.st_modo_tv
        StorageModeRules.Modo.DESCONHECIDO -> R.string.st_modo_desconhecido
    })

    private fun nomeMotivo(m: StorageModeRules.Motivo) = getString(when (m) {
        StorageModeRules.Motivo.PEN_LENTO -> R.string.st_motivo_lento
        StorageModeRules.Motivo.PEN_PEQUENO -> R.string.st_motivo_pequeno
        StorageModeRules.Motivo.TV_FOLGADA -> R.string.st_motivo_folgada
        StorageModeRules.Motivo.PEN_GRANDE -> R.string.st_motivo_grande
        StorageModeRules.Motivo.TV_APERTADA -> R.string.st_motivo_apertada
    })

    private fun montar() {
        // A medida do pen termina segundos depois de a tela abrir e refaz a lista: quem já desceu continua na mesma linha
        // (24/12/2026: o foco pulava para a 1ª, e o OK dado em "Usar..." media de novo). Outra lista: vale a 1ª.
        val antes = if (estado == null) -1 else coluna.indexOfChild(coluna.focusedChild)
        val quantas = coluna.childCount
        montarConteudo()
        // Também pelo celular (TV primeiro, celular dentro; Paulo 15/12/2026).
        coluna.addView(AjustarNoCelular.linha(this, DestinoPainel.STORAGE, getString(R.string.st_titulo)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        if (antes >= 0 && coluna.childCount == quantas) coluna.getChildAt(antes)?.requestFocus()
    }

    private fun montarConteudo() {
        coluna.removeAllViews()
        val e = estado
        if (e == null) {
            linha(getString(R.string.st_sem_shell)) { recarregar() }.requestFocus()
            return
        }
        // Na Play o acesso a todos os arquivos se pede pela tela do sistema (com explicação antes): linha de entrada fixa aqui.
        if (br.paulo.tvlauncher.panel.PainelArquivos.faltaPedirNaPlay()) {
            linha(getString(R.string.arq_aviso_titulo)) {
                startActivity(TvScreens.intent(this, TvScreens.FILES_ACCESS_DISCLOSURE))
            }
        }
        linha(getString(R.string.st_tv_livre, tam(e.livreTv), tam(e.totalTv)), null)
        if (e.pens.isEmpty()) {
            linha(getString(R.string.st_sem_pen)) { recarregar() }.requestFocus()
            return
        }
        var primeira: TextView? = null
        for (pen in e.pens) {
            secao(getString(R.string.st_pen, tam(pen.tamanho), nomeModo(pen.modo)))
            pen.velocidade?.let { velocidade.putIfAbsent(pen.disco, it) }
            // Detecta sozinho: sem medida guardada, mede uma vez ao abrir (32 MB, alguns segundos) e recomenda por ela.
            val comum = pen.comum   // local: o Pen mora no :system e a classe de outro módulo não deixa smart cast
            if (velocidade[pen.disco] == null && comum != null && autoMedidos.add(pen.disco)) {
                medir(pen.disco, comum)   // o aviso de que mede e para quê vai na própria linha (abaixo)
            }
            val rec = StorageModeRules.recomendar(e.livreTv, pen.tamanho, velocidade[pen.disco])
            val textoRec = getString(R.string.st_recomendado, nomeModo(rec.modo), nomeMotivo(rec.motivo)) +
                (velocidade[pen.disco]?.let { "  ·  " + getString(R.string.st_medido, "%.1f".format(it)) }
                    // Medindo agora: a linha diz isso e para quê (antes dizia "OK mede" durante a medição, e um aviso
                    // solto cobria o topo da tela; teste de 21/11/2026).
                    ?: (if (pen.disco in medindo) "  ·  " + getString(R.string.st_medindo) else null)
                    ?: "")
            // Medir só faz sentido com a parte comum montada (antes de formatar).
            val l = linha(textoRec, pen.comum?.let { c -> { medir(pen.disco, c) } })
            if (primeira == null) primeira = l
            if (pen.modo != StorageModeRules.Modo.COMUM)
                linha(getString(if (pen.adotadoUuid != null) R.string.st_voltar_comum else R.string.st_usar_comum)) { confirmarFormatar(pen, StorageModeRules.Modo.COMUM) }
            // Misto: OK abre a lista das 3 divisões (25/50/75% comum), com a atual marcada. Antes a divisão só mudava
            // com ◀▶ na própria linha, sem nada na tela dizendo isso (regra: sem dicas de teclas), então ninguém achava.
            linha(getString(R.string.st_usar_misto, misto)) {
                val partes = listOf(25, 50, 75)
                Estilo.lista(this, nomeModo(StorageModeRules.Modo.MISTO), partes.map { getString(R.string.st_usar_misto, it) },
                    marcadas = listOf(partes.indexOf(misto).coerceAtLeast(0))) { i ->
                    misto = partes[i]
                    confirmarFormatar(pen, StorageModeRules.Modo.MISTO)
                }
            }
            if (pen.modo != StorageModeRules.Modo.MEMORIA_TV)
                linha(getString(R.string.st_usar_tv)) { confirmarFormatar(pen, StorageModeRules.Modo.MEMORIA_TV) }
            pen.adotadoUuid?.let { uuid ->
                secao(getString(R.string.st_apps))
                linha(getString(R.string.st_apps_det)) { escolherApps() }
                val onde = getString(if (e.primarioNoPen) R.string.st_no_pen else R.string.st_na_tv)
                linha(getString(R.string.st_compartilhado, onde)) { confirmarCompartilhado(if (e.primarioNoPen) null else uuid) }
            }
        }
        primeira?.requestFocus()
    }

    private fun mostrar(t: String) = AvisoTv.rapido(this, getString(R.string.st_titulo), t)

    private fun textoDoMotivo(cru: String): String = textoDoMotivo(this, cru)

    private fun trabalhar(aviso: String, tarefa: () -> String?, aoTerminar: ((String?) -> Unit)? = null) {
        ocupado = true
        mostrar(aviso)
        Fundo.rodar("Storage") {
            // exceção já vira texto claro (ErroClaro); motivo devolvido pelo backend é cru e passa por StorageFailure
            var excecao: String? = null
            val motivo = runCatching { tarefa() }.getOrElse { excecao = ErroClaro.texto(this, it); "excecao" }
            runOnUiThread {
                ocupado = false
                if (isDestroyed) return@runOnUiThread
                val legivel = excecao ?: if (motivo == null) "" else textoDoMotivo(motivo)
                mostrar(if (motivo == null) getString(R.string.st_pronto) else getString(R.string.st_falhou, legivel))
                aoTerminar?.invoke(motivo)
                recarregar()
            }
        }
    }

    private fun medir(disco: String, comum: String, depois: (() -> Unit)? = null) {
        val app = applicationContext
        ocupado = true
        medindo += disco
        Fundo.rodar("Storage") {
            val v = runCatching { StorageMode.medir(app, comum) }.getOrNull()
            runOnUiThread {
                ocupado = false
                medindo -= disco
                if (isDestroyed) return@runOnUiThread
                if (v != null) velocidade[disco] = v else mostrar(getString(R.string.st_falhou, textoDoMotivo(StorageFailure.MEDIR)))
                montar()
                if (v != null) depois?.invoke()
            }
        }
    }

    private fun comPin(acao: () -> Unit) {
        if (pinOk || !PainelArmazem.temPin(this)) { acao(); return }
        PinTv.pedir(this, getString(R.string.st_pin)) { certo ->
            if (certo) { pinOk = true; acao() } else mostrar(getString(R.string.trava_home_errado))
        }
    }

    /**
     * Formatar, em 3 passos: (1) com arquivos na parte comum, oferece copiar antes (pasta do Na rede ou pelo PC);
     * (2) caixa "Apagar o pen drive?" com o foco no Cancelar + PIN; (3) se o pen drive já era memória da TV, traz os
     * apps e a área compartilhada de volta ANTES (senão eles sumiriam junto) e só então formata.
     */
    private fun confirmarFormatar(pen: StorageMode.Pen, modo: StorageModeRules.Modo) {
        // Passo 0 (Sala, 20/11/2026): pen drive lento não vira memória da TV. Sem medida ainda, mede e volta aqui.
        val parteComum = pen.comum   // local: o Pen mora no :system e a classe de outro módulo não deixa smart cast
        if (modo != StorageModeRules.Modo.COMUM && parteComum != null) {
            val v = velocidade[pen.disco]
            if (v == null) { mostrar(getString(R.string.st_medindo)); medir(pen.disco, parteComum) { confirmarFormatar(pen, modo) }; return }
            if (!StorageModeRules.podeFormatar(modo, v, medivel = true)) {
                CaixaTv(this).setTitle(getString(R.string.st_lento_titulo))
                    .setMessage(getString(R.string.st_lento_bloqueado, "%.1f".format(v), StorageModeRules.ADOTAR_MIN_MBS.toInt()))
                    .setPositiveButton("OK", null).show()
                return
            }
        }
        val comum = pen.comum?.let { java.io.File(it) }
        if (comum == null) { avisoApagar(pen, modo); return }
        // Na Play ninguém se concede por shell: sem o acesso, o aviso explica e leva à tela do Android; depois a pessoa repete.
        if (br.paulo.tvlauncher.panel.PainelArquivos.faltaPedirNaPlay()) { startActivity(TvScreens.intent(this, TvScreens.FILES_ACCESS_DISCLOSURE)); return }
        val app = applicationContext
        ocupado = true
        Fundo.rodar("Storage") {
            // #556: sem "acesso a todos os arquivos" o Android esconde os arquivos que não são mídia, e a cópia sairia
            // pela metade. O launcher se concede pelo próprio shell (como o painel e o backup noturno).
            val acesso = br.paulo.tvlauncher.panel.PainelArquivos.garantirAcesso(app)
            // Medida que falha NÃO é "vazio": é "não deu para ler tudo", e aí não se formata por aqui.
            val medida = if (acesso) runCatching { StorageBackup.medir(comum) } else null
            val contas = runCatching { StorageBackup.destinos(app) }.getOrDefault(emptyList())
            runOnUiThread {
                ocupado = false
                if (isDestroyed) return@runOnUiThread
                val (bytes, n) = medida?.getOrNull() ?: run {
                    val pastas = (medida?.exceptionOrNull() as? StorageBackup.PastaIlegivel)?.pastas
                    naoDaParaLer(pastas?.take(5)?.joinToString("\n"))
                    return@runOnUiThread
                }
                if (n == 0) { avisoApagar(pen, modo); return@runOnUiThread }
                val itens = contas.map { getString(R.string.st_copiar_para, it.nome) } +
                    getString(R.string.st_copiar_pc) + getString(R.string.st_nao_copiar)
                Estilo.lista(this, getString(R.string.st_copiar_titulo, tam(bytes)), itens, separarUltimo = true) { i ->
                    when {
                        i < contas.size -> copiarEDepois(comum, contas[i], pen, modo)
                        i == contas.size -> CaixaTv(this).setTitle(getString(R.string.st_copiar_pc))
                            .setMessage(getString(R.string.st_copiar_pc_texto)).setPositiveButton("OK", null).show()
                        else -> avisoApagar(pen, modo)
                    }
                }
            }
        }
    }

    /**
     * #556: não deu para ler tudo do pen drive (sem acesso a arquivos, ou pastas que não abrem). Formatar apagaria o
     * que ficou de fora sem cópia, então a formatação para aqui; o caminho é copiar pelo PC antes.
     */
    private fun naoDaParaLer(pastas: String?) {
        val texto = getString(R.string.st_ilegivel) + (pastas?.let { "\n\n$it" } ?: "")
        CaixaTv(this).setTitle(getString(R.string.st_ilegivel_titulo)).setMessage(texto)
            .setPositiveButton("OK", null).show()
    }

    private fun copiarEDepois(raiz: java.io.File, conta: ContaMidia, pen: StorageMode.Pen, modo: StorageModeRules.Modo) {
        val app = applicationContext
        var ultimo = 0L
        trabalhar(getString(R.string.st_copiando_inicio), {
            StorageBackup.copiar(app, raiz, conta) { feito, total ->
                val agora = System.currentTimeMillis()
                if (ClockAge.of(ultimo, agora) > 10_000) {   // um aviso a cada 10 s, não a cada bloco
                    ultimo = agora
                    runOnUiThread { if (!isDestroyed) mostrar(getString(R.string.st_copiando, tam(feito), tam(total))) }
                }
            }
        }) { motivo -> if (motivo == null) avisoApagar(pen, modo) }
    }

    private fun avisoApagar(pen: StorageMode.Pen, modo: StorageModeRules.Modo) {
        val pct = misto
        val primarioNoPen = estado?.primarioNoPen == true && pen.adotadoUuid != null
        val d = CaixaTv(this)
            .setTitle(getString(R.string.st_aviso_titulo))
            .setMessage(getString(R.string.st_aviso, nomeModo(modo)) +
                (if (modo != StorageModeRules.Modo.COMUM) "\n\n" + getString(R.string.st_aviso_boot) else ""))
            .setNegativeButton(R.string.home_cancelar, null)
            .setPositiveButton(R.string.st_apagar) { _, _ ->
                comPin {
                    val app = applicationContext
                    trabalhar(getString(R.string.st_formatando), {
                        val volta = if (pen.adotadoUuid != null) StorageBackup.trazerTudoDeVolta(app, primarioNoPen) { nome ->
                            runOnUiThread { if (!isDestroyed) mostrar(getString(R.string.st_trazendo, nome)) }
                        } else null
                        volta ?: StorageMode.formatar(app, pen.disco, modo, pct)
                    }) { motivo ->
                        // Virou memória da TV ou misto: o próximo passo natural é escolher os apps.
                        if (motivo == null && modo != StorageModeRules.Modo.COMUM) mostrar(getString(R.string.st_depois))
                    }
                }
            }
            .show()
        d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    }

    private fun confirmarCompartilhado(uuid: String?) {
        val d = CaixaTv(this)
            .setTitle(getString(R.string.st_compartilhado, getString(if (uuid == null) R.string.st_na_tv else R.string.st_no_pen)))
            .setMessage(getString(R.string.st_compartilhado_aviso))
            .setNegativeButton(R.string.home_cancelar, null)
            .setPositiveButton(R.string.st_mover) { _, _ ->
                comPin {
                    val app = applicationContext
                    trabalhar(getString(R.string.st_movendo), { StorageMode.moverCompartilhado(app, uuid) })
                }
            }
            .show()
        d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
    }

    /** Lista dos apps que podem mudar de lugar, do maior para o menor; OK move (ou traz de volta) o escolhido. */
    private fun escolherApps() {
        val app = applicationContext
        ocupado = true
        Fundo.rodar("Storage") {
            val apps = runCatching { StorageMode.appsMoveis(app) }.getOrDefault(emptyList())
            runOnUiThread {
                ocupado = false
                if (isDestroyed) return@runOnUiThread
                if (apps.isEmpty()) { mostrar(getString(R.string.st_apps_nenhum)); return@runOnUiThread }
                val rotulos = apps.map { a -> "${a.nome}  ·  ${tam(a.bytes)}" }
                val marcadas = apps.indices.filter { apps[it].noExterno }
                Estilo.lista(this, getString(R.string.st_apps), rotulos, marcadas = marcadas,
                    rodape = getString(R.string.st_apps_rodape)) { i ->
                    val a = apps[i]
                    val vai = !a.noExterno
                    val mover = { trabalhar(getString(R.string.home_instalando_lugar, a.nome), { AppStorage.mover(app, a.pacote, vai) }) }
                    if (a.arriscado) avisoGrande(this, a.nome, tam(a.bytes), mover) else mover()
                }
            }
        }
    }

    companion object {
        /** Motivo cru do backend -> frase clara. O cru só vai para o log (nunca para a tela). A HOME usa a mesma. */
        fun textoDoMotivo(ctx: Context, cru: String): String {
            val tipo = StorageFailure.classificar(cru)
            if (tipo == StorageFailure.Tipo.GENERICO) android.util.Log.w("Storage", "motivo sem categoria: $cru")
            return ctx.getString(when (tipo) {
                StorageFailure.Tipo.SEM_SHELL -> R.string.st_sem_shell
                StorageFailure.Tipo.SEM_PENDRIVE -> R.string.home_instalar_lugar_sem_pendrive
                StorageFailure.Tipo.SEM_ESPACO -> R.string.st_f_sem_espaco
                StorageFailure.Tipo.ILEGIVEL -> R.string.st_f_ilegivel
                StorageFailure.Tipo.MEDIR -> R.string.st_f_medir
                StorageFailure.Tipo.GENERICO -> R.string.st_f_generico
            })
        }

        /** Aviso antes de mover um app grande (AppStorageRules.arriscado); o foco fica no Cancelar. Também no menu da home. */
        fun avisoGrande(a: android.app.Activity, nome: String, tamanho: String, continuar: () -> Unit) {
            val d = CaixaTv(a)
                .setTitle(a.getString(R.string.home_grande_titulo, nome))
                .setMessage(a.getString(R.string.home_grande_aviso, nome, tamanho))
                .setNegativeButton(R.string.home_cancelar, null)
                .setPositiveButton(R.string.st_mover) { _, _ -> continuar() }
                .show()
            d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
        }
    }
}
