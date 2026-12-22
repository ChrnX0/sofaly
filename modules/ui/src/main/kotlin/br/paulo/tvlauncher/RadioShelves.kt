package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.network.CastToTv
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.AtrasoRadio
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.listen.MenuSom
import br.paulo.tvlauncher.listen.Radios
import br.paulo.tvlauncher.listen.SleepNoise
import br.paulo.tvlauncher.settings.foraDaTela
import br.paulo.tvlauncher.settings.textoNaTv
import android.content.Context.MODE_PRIVATE
import br.paulo.tvlauncher.RadioActivity.Companion.CHAVE_CONTINUAR
import br.paulo.tvlauncher.RadioActivity.Companion.PREFS
import br.paulo.tvlauncher.RadioActivity.Companion.continuarFora
import br.paulo.tvlauncher.RadioActivity.Companion.corDe

// Prateleiras da tela Rádio (fase 5 da refatoração G, saídas de RadioActivity.kt sem mudar comportamento): montar a
// cruz, o cartão do que toca e cada linha de rádio.

internal fun RadioActivity.montar(focar: Pair<String, String?>? = null, focarInicio: Boolean = false) {
    val l = ArrayList<CruzOuvir.Prateleira>()
    val s = OuvirServico.instancia
    val r = tocando
    if (r != null && parecidas?.first != r.id) carregarParecidas(r)
    if (r != null && s != null) {
        val fav = favoritas.any { it.id == r.id }
        l += CruzOuvir.Prateleira("tocando", getString(R.string.ouv_prat_tocando), IconeOuvir.Tipo.TOCANDO, listOf(
            CruzOuvir.Item("pausar", getString(if (s.pausado) R.string.ouv_continuar else R.string.ouv_pausar),
                CruzLogica.linhas(r.nome, s.musica, detalhe(r)), if (s.pausado) IconeOuvir.Tipo.CONTINUAR else IconeOuvir.Tipo.PAUSAR,
                abrir = { OuvirServico.instancia?.alternar() }),
            CruzOuvir.Item("favoritar", getString(if (fav) R.string.ouv_desfavoritar else R.string.ouv_favoritar),
                // Sem "Tecla 2 do controle": dica de tecla saiu de tudo (Paulo, 26/11/2026); as teclas de número seguem funcionando.
                if (fav) "" else getString(R.string.ouv_favoritar_det),
                IconeOuvir.Tipo.FAVORITAS, abrir = { favoritar(r) }),
            // Voltar 30 s / Ao vivo (21/11/2026, [AtrasoRadio]): só quando a gravação paralela está de pé.
            *listOfNotNull(
                CruzOuvir.Item("voltar30", getString(R.string.ra_voltar), if (s.atrasoS > 0) getString(R.string.ra_atras, tempo(s.atrasoS)) else getString(R.string.ra_voltar_det),
                    IconeOuvir.Tipo.VOLTAR, abrir = { OuvirServico.instancia?.voltarRadio() }).takeIf { s.podeVoltar },
                CruzOuvir.Item("aovivo", getString(R.string.ra_ao_vivo), getString(R.string.ra_atras, tempo(s.atrasoS)),
                    IconeOuvir.Tipo.AVANCAR, abrir = { OuvirServico.instancia?.aoVivo() }).takeIf { s.atrasoS > 0 },
            ).toTypedArray(),
            // Som (21/11/2026): voz clara e timer para dormir, como no player de podcast ([MenuSom]).
            CruzOuvir.Item("som", getString(R.string.som_titulo), somDetalhe(s), IconeOuvir.Tipo.OPCOES,
                abrir = { MenuSom.abrir(this) { montar() } }),
            // Transmitir para um Chromecast / TV da casa (03/12/2026): a rádio toca lá e aqui fica em silêncio.
            CruzOuvir.Item("transmitir", if (CastToTv.transmitindo) getString(R.string.cast_parar, CastToTv.destino?.name.orEmpty()) else getString(R.string.cast_menu),
                r.nome, IconeOuvir.Tipo.REDE, abrir = { transmitirRadio(r) }),
            CruzOuvir.Item("parar", getString(R.string.ra_parar),
                getString(if (continuarFora(this)) R.string.ra_parar_det else R.string.ra_parar_det_antigo), IconeOuvir.Tipo.PARAR,
                abrir = { OuvirServico.instancia?.parar() }),
            CruzOuvir.Item("ao_sair", getString(R.string.ouv_ao_sair),
                getString(if (continuarFora(this)) R.string.ouv_ao_sair_continua else R.string.ouv_ao_sair_para), IconeOuvir.Tipo.SAIR,
                abrir = {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(CHAVE_CONTINUAR, !continuarFora(this)).apply()
                    montar()
                }),
        ))
    }
    val rc = s?.ruido
    if (rc != null && s != null) l += prateleiraTocandoRuido(s, rc)
    // Já tocou (21/11/2026): as músicas que esta rádio anunciou desde que começou a tocar, a mais nova primeiro.
    if (r != null && s != null) {
        val jt = s.tocadas(r.id)
        if (jt.isNotEmpty()) {
            val hora = android.text.format.DateFormat.getTimeFormat(this)
            l += CruzOuvir.Prateleira("ja_tocou", getString(R.string.ra_ja_tocou), IconeOuvir.Tipo.RECENTES, jt.mapIndexed { i, t ->
                CruzOuvir.Item("jt:$i:${t.horaMs}", t.texto,
                    CruzLogica.linhas(if (i == 0 && !s.pausado) "● " + getString(R.string.ouv_tocando_agora) else null, hora.format(java.util.Date(t.horaMs))),
                    IconeOuvir.Tipo.RECENTES)
            })
        }
        parecidas?.takeIf { it.first == r.id && it.second.isNotEmpty() }?.let { (_, lista) ->
            l += CruzOuvir.Prateleira("parecidas", getString(R.string.ra_parecidas), IconeOuvir.Tipo.GENEROS, lista.map { itemRadio("par:", it) })
        }
    }
    resultado?.let { (titulo, lista) ->
        l += CruzOuvir.Prateleira("res", titulo, IconeOuvir.Tipo.BUSCAR,
            if (lista.isEmpty()) listOf(aviso("res:carregando", getString(R.string.ra_carregando), "", IconeOuvir.Tipo.BUSCAR))
            else lista.map { itemRadio("res:", it) })
    }
    // Sons para dormir: à noite, logo depois do que toca (a primeira coisa vista); de dia, depois das Recentes.
    // Só para quem já tocou um som (a escolha do timer fica guardada em CHAVE_RUIDO_MIN desde o 1º uso).
    val noite = naNoite()
    val dormir = prateleiraDormir(noite)
    val dormirPrimeiro = SleepNoise.dormirPrimeiro(noite,
        getSharedPreferences(RadioActivity.PREFS, MODE_PRIVATE).contains(RadioActivity.CHAVE_RUIDO_MIN))
    if (dormirPrimeiro) l.add(l.indexOfFirst { it.id == "tocando" } + 1, dormir)
    l += CruzOuvir.Prateleira("fav", getString(R.string.ra_favoritas), IconeOuvir.Tipo.FAVORITAS,
        if (favoritas.isEmpty()) listOf(aviso("fav:vazio", getString(R.string.ouv_sem_favoritas), "", IconeOuvir.Tipo.FAVORITAS))
        else favoritas.mapIndexed { i, x -> itemRadio("fav:", x, numero = if (i < 9) i + 1 else null) })
    l += CruzOuvir.Prateleira("rec", getString(R.string.ouv_recentes), IconeOuvir.Tipo.RECENTES,
        if (recentes.isEmpty()) listOf(aviso("rec:vazio", getString(R.string.ouv_sem_recentes), getString(R.string.ouv_sem_recentes_det), IconeOuvir.Tipo.RECENTES))
        else recentes.map { itemRadio("rec:", it) })
    if (!dormirPrimeiro) l += dormir
    if (carregando) {
        l += CruzOuvir.Prateleira("perto", getString(R.string.ra_perto), IconeOuvir.Tipo.PERTO,
            listOf(aviso("perto:carregando", getString(R.string.ra_carregando), "", IconeOuvir.Tipo.PERTO)))
    } else {
        perto?.takeIf { it.isNotEmpty() }?.let { lista ->
            l += CruzOuvir.Prateleira("perto", getString(R.string.ra_perto), IconeOuvir.Tipo.PERTO, lista.map { itemRadio("perto:", it) })
        }
        val d = doPais.orEmpty()
        val nomePais = if (pais.isEmpty()) "" else CountryNames.nome(pais, CountryNames.locale(this))
        l += CruzOuvir.Prateleira("pais", nomePais.ifEmpty { getString(R.string.ra_mundo) }, IconeOuvir.Tipo.PAIS,
            if (d.isEmpty()) listOf(aviso("pais:nada", getString(R.string.ra_nada), getString(R.string.ra_sem_catalogo), IconeOuvir.Tipo.PAIS))
            else d.map { itemRadio("pais:", it) })
    }
    l += CruzOuvir.Prateleira("generos", getString(R.string.ra_generos), IconeOuvir.Tipo.GENEROS, Radios.GENEROS.map { g ->
        val nome = RadioGeneros.rotulo(this, g) ?: g.replaceFirstChar { it.titlecase(CountryNames.locale(this)) }
        // Ícone do gênero e não as iniciais ("SE", "MP"): letras soltas pareciam fora do padrão (passada da Sala 27/11).
        CruzOuvir.Item("gen:$g", nome, "", icone = IconeOuvir.Tipo.GENEROS,
            abrir = { buscar(nome) { Radios.urlGenero(it, g) } })
    })
    paises?.takeIf { it.isNotEmpty() }?.let { ps ->
        l += CruzOuvir.Prateleira("paises", getString(R.string.ouv_paises), IconeOuvir.Tipo.PAIS, ps.map { (c, n, q) ->
            val nome = CountryNames.nome(c, CountryNames.locale(this)).ifEmpty { n }
            CruzOuvir.Item("pa:$c", nome, getString(R.string.ouv_n_radios, q), cor = corDe(c), monograma = CapaOuvir.bandeira(c).ifEmpty { c },
                abrir = { buscar(nome) { Radios.urlPais(it, c) } })
        })
    }
    l += CruzOuvir.Prateleira("buscar", getString(R.string.ra_procurar), IconeOuvir.Tipo.BUSCAR, listOf(
        CruzOuvir.Item("buscar", getString(R.string.ra_buscar), getString(R.string.ra_buscar_det), IconeOuvir.Tipo.BUSCAR, abrir = { pedirNome() }),
        CruzOuvir.Item("globo", getString(R.string.ra_globo), getString(R.string.ra_globo_det), IconeOuvir.Tipo.PAIS, abrir = { abrirGlobo() }),
        CruzOuvir.Item("endereco", getString(R.string.tvp_radio), "", IconeOuvir.Tipo.REDE, abrir = { radioPorEndereco() })))
    // Abrindo: o que toca (se toca), senão as favoritas (se há), senão as mais ouvidas do país.
    val inicio = when {
        !focarInicio -> null
        r != null || rc != null -> "tocando" to null
        dormirPrimeiro -> "dormir" to null
        favoritas.isNotEmpty() -> "fav" to null
        recentes.isNotEmpty() -> "rec" to null
        else -> "pais" to null
    }
    cruz.definir(l, focar ?: inicio)
    cruz.tocando(cartao())
}

/** Uma rádio pelo endereço dela (21/12/2026; antes só no painel): nome, endereço, e ela entra nas favoritas. */
private fun RadioActivity.radioPorEndereco() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_radio)
    textoNaTv(titulo, getString(R.string.tvp_radio_nome)) { nome ->
        textoNaTv(titulo, getString(R.string.tvp_endereco), max = 400, endereco = true) { url ->
            // Pode abrir a playlist na rede para achar o endereço do som: fora da tela.
            foraDaTela({ Radios.colar(app, nome, url).getOrNull() }) { f ->
                if (f == null) { AvisoTv.rapido(this, titulo, getString(R.string.tvp_radio_invalida)); return@foraDaTela }
                favoritas = f
                montar()
                AvisoTv.rapido(this, nome, getString(R.string.ra_favoritada), 3)
            }
        }
    }
}

internal fun RadioActivity.cartao(): CruzOuvir.Tocando? {
    val s = OuvirServico.instancia ?: return null
    s.ruido?.let { c ->
        return CruzOuvir.Tocando(nomeRuido(c), CruzLogica.linhas(faltaRuido(s), getString(R.string.sn_shelf)), "", corRuido(c), "",
            cobrir = false, progresso = null, tempo = null, pausado = s.pausado, chave = "sn:" + c.name)
    }
    val r = s.radio ?: return null
    return CruzOuvir.Tocando(r.nome, CruzLogica.linhas(s.musica, detalhe(r)), r.logo, corDe(r.id), CapaOuvir.iniciais(r.nome),
        cobrir = false, progresso = null, tempo = null, pausado = s.pausado,
        aoVivo = if (s.pausado) null else if (s.atrasoS > 0) "−" + tempo(s.atrasoS) else getString(R.string.ouv_ao_vivo), chave = r.id)
}

internal fun RadioActivity.aviso(id: String, nome: String, sub: String, icone: IconeOuvir.Tipo) = CruzOuvir.Item(id, nome, sub, icone)

/** 90 → "1:30". */
internal fun RadioActivity.tempo(s: Int) = "%d:%02d".format(s / 60, s % 60)

/** "Brasil": só o país (o "128 kbps" saiu: jargão que não ajuda a escolher a rádio; crítica de design 19/11/2026). */
internal fun RadioActivity.detalhe(r: Radios.Radio): String =
    CountryNames.nome(r.pais, CountryNames.locale(this))

internal fun RadioActivity.itemRadio(prefixo: String, r: Radios.Radio, numero: Int? = null): CruzOuvir.Item {
    val tocandoEsta = tocando?.id == r.id
    val s = OuvirServico.instancia
    val estado = when {
        tocandoEsta && s?.pausado == true -> getString(R.string.ouv_pausado)
        tocandoEsta -> "● " + getString(R.string.ouv_tocando_agora)
        numero != null -> null   // já está na fileira das Favoritas (era "Tecla 2 do controle": sem dica de tecla)
        favoritas.any { it.id == r.id } -> "★ " + getString(R.string.ra_favoritas)
        else -> null
    }
    return CruzOuvir.Item(prefixo + r.id, r.nome,
        CruzLogica.linhas(estado, if (tocandoEsta) s?.musica else null, RadioGeneros.linha(this, r), detalhe(r)),
        capa = r.logo, cor = corDe(r.id), monograma = CapaOuvir.iniciais(r.nome),
        abrir = { tocar(r) }, opcoes = { favoritar(r) })
}
