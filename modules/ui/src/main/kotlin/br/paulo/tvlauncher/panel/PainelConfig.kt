package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.family.Classificacao
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.PinFamilia
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.Idioma
import br.paulo.tvlauncher.player.IdiomaPlayer
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.TaxaQuadros
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.home.HomeLooks
import br.paulo.tvlauncher.settings.AltoContraste
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.settings.SettingsGoals
import br.paulo.tvlauncher.settings.SettingsIntents
import br.paulo.tvlauncher.settings.TamanhoTexto
import br.paulo.tvlauncher.settings.Tema
import br.paulo.tvlauncher.weather.AvisoChuva
import br.paulo.tvlauncher.weather.AvisoOficial
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.LayoutHome
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.player.PlayerIsland
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.player.PlayerAcessivel
import br.paulo.tvlauncher.weather.AvisoTemperatura
import org.json.JSONObject

/**
 * Aba "Configurações" do painel web (14/11/2026, pedido do dono: "o painel web e as configurações do launcher têm que
 * se conversar"). As mesmas opções das Configurações da TV que antes só existiam lá, gravadas pelos MESMOS objetos que a
 * tela da TV usa (Tema, TamanhoTexto, ControleParental, ConfirmacoesTv...): mudar de um lado aparece do outro.
 *
 * O PIN segue a regra da TV: o que lá pede o PIN (controle parental, modo infantil, PIN das crianças, liberar mais nas
 * Confirmações) aqui pede o PIN de novo (sessão elevada). Trocar o PIN do painel também. Nenhum PIN vai para o registro.
 */
object PainelConfig {
    /** Tempos do protetor de tela, os mesmos da linha da TV (Int.MAX_VALUE = nunca). */
    val TEMPOS_PROTETOR = listOf(60_000, 5 * 60_000, 10 * 60_000, 15 * 60_000, 30 * 60_000, Int.MAX_VALUE)

    sealed class Resultado {
        class Ok(val estado: JSONObject) : Resultado()
        object PrecisaPin : Resultado()
        class Erro(val mensagem: String) : Resultado()
    }

    /** Como estava a cara da HOME antes do 1º visual pronto escolhido pelo painel ("Como estava" volta a ela). */
    @Volatile private var fotoVisual: Map<String, Int?>? = null
    /** O último pedido em frase feito pelo painel e como desfazê-lo (some quando é desfeito). */
    @Volatile private var pedidoFeito: br.paulo.tvlauncher.settings.SettingsIntents.Action? = null
    @Volatile private var desfazerPedido: (() -> Unit)? = null

    fun estado(app: Context): JSONObject {
        val par = PlayerArmazem.parental(app)
        val conf = ConfirmacoesTv.regras(app)
        return JSONObject()
            .put("tema", Tema.atual(app).name.lowercase())
            .put("temas", org.json.JSONArray().apply { for (t in Tema.values()) put(JSONObject().put("valor", t.name.lowercase()).put("nome", t.nome)) })
            .put("tamanhoTexto", TamanhoTexto.atual(app))
            .put("animacaoMundo", br.paulo.tvlauncher.home.StripHome.options(app).worldAnim.name.lowercase())   // Ajuste fino › Animação do mundo
            // Os mesmos padrões da TV (25/11/2026, onda B/D/E no painel): visuais prontos, objetivos e o pedido em frase.
            .put("barraUnica", true)
            .put("visualPronto", br.paulo.tvlauncher.home.HomeLooks.atual(app)?.name?.lowercase() ?: JSONObject.NULL)
            .put("visualVoltar", fotoVisual != null)
            .put("objetivo", br.paulo.tvlauncher.settings.SettingsGoals.ativo(app)?.name?.lowercase() ?: JSONObject.NULL)
            .put("pedidoFrases", app.getString(br.paulo.tvlauncher.resources.R.string.si_frases))
            .put("pedidoFeito", pedidoFeito?.name?.lowercase() ?: JSONObject.NULL)
            // Letra já no maior (ou menor) tamanho: a busca do painel não oferece o pedido, como a da TV.
            .put("pedidosSemEfeito", org.json.JSONArray(br.paulo.tvlauncher.settings.SettingsIntents.Action.entries
                .filterNot { br.paulo.tvlauncher.settings.SettingsIntents.muda(app, it) }.map { it.name.lowercase() }))
            .put("altoContraste", AltoContraste.ligado(app))
            .put("avisoChuva", AvisoChuva.ligado(app))
            .put("taxaQuadros", TaxaQuadros.ligada(app))
            // Paridade TV × painel (11/12/2026): as mesmas chaves das Configurações da TV.
            .put("avisoOficial", AvisoOficial.ligado(app))
            .put("sonsCruz", SonsCruz.ligado(app))
            // Rodada 2 (Aparência): os mesmos ajustes da cruz que a TV tem em Configurações > Aparência.
            .put("arteFoco", LayoutHome.arteCruz(app))
            .put("ilhaPlayer", PlayerIsland.ligado(app))
            .put("cruzQuem", CruzOnda3.ligado(app, CruzOnda3.CHAVE_QUEM))
            .put("cruzParaVer", CruzOnda3.ligado(app, CruzOnda3.CHAVE_PARAVER))
            .put("cruzOutros", CruzOnda3.ligado(app, CruzOnda3.CHAVE_OUTROS))
            .put("voltar2", CruzOnda3.voltar2(app))
            // Rodada 3 (Descanso e sono): as mesmas chaves de Configurações > Tela e energia da TV.
            // Rodada 4 (Família e abertura): as mesmas chaves de Configurações > Família e Sistema da TV.
            .put("logoAoLigar", br.paulo.tvlauncher.home.SplashOverlay.enabled(app))
            .put("hospedeTotal", br.paulo.tvlauncher.family.ModoHospede.total(app))
            .put("hospedeRegras", br.paulo.tvlauncher.family.ModoHospede.regras(app))
            .put("rodarFaixa", br.paulo.tvlauncher.screensaver.SleepingHome.rotateSeconds(app))
            .put("somDormir", br.paulo.tvlauncher.alarm.SonsDeDormir.escolha(app))
            .put("energiaWatts", br.paulo.tvlauncher.settings.Extras.numero(app, br.paulo.tvlauncher.settings.Extras.KEY_ENERGY_WATTS, 0))
            .put("energiaCentavos", br.paulo.tvlauncher.settings.Extras.numero(app, br.paulo.tvlauncher.settings.Extras.KEY_ENERGY_CENTS_KWH, 0))
            .put("legendaFundo", EfeitosSom.ligado(app, PlayerAcessivel.LEGENDA_FUNDO))
            .put("legendaAmarela", EfeitosSom.ligado(app, PlayerAcessivel.LEGENDA_AMARELA))
            .put("volumeIgual", EfeitosSom.ligado(app, PlayerAcessivel.VOLUME_IGUAL))
            .put("vozClara", EfeitosSom.ligado(app, PlayerAcessivel.VOZ_CLARA))
            .put("avisoTemperatura", AvisoTemperatura.ligado(app))
            .put("audio", if (IdiomaPlayer.prefs(app).padrao == Idioma.Pref.ORIGINAL) "original" else "dublado")
            .put("protetorMs", TvOwner.screenTimeout(app).toLong())
            .put("vidroDescanso", br.paulo.tvlauncher.screensaver.SleepingHome.glass(app))
            // Jeito dos widgets do descanso (a mesma chave das Configurações › Tela e energia).
            .put("horaDescanso", br.paulo.tvlauncher.screensaver.SleepingLook.clock(app).name.lowercase())
            .put("cartaoDescanso", br.paulo.tvlauncher.screensaver.SleepingLook.card(app).name.lowercase())
            .put("ilhaDescanso", br.paulo.tvlauncher.screensaver.SleepingLook.island(app).name.lowercase())   // descanso igual à Ilha (03/12/2026)
            // Bloco "Descanso de tela" igual ao da TV (03/12/2026): o modo, o 1º tempo (índice de CruzOnda3.AMBIENTE_MINUTOS)
            // e as 3 linhas da ilha útil (SleepingHome.KEY_ISLAND_*).
            .put("modoDescanso", if (br.paulo.tvlauncher.settings.SettingsHost.homeDims(app)) "dim" else "saver")
            .put("comecarDescanso", br.paulo.tvlauncher.settings.Extras.numero(app, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_AMBIENTE_MIN, 1))
            .put("ilhaClima", br.paulo.tvlauncher.screensaver.SleepingHome.islandOption(app, br.paulo.tvlauncher.screensaver.SleepingHome.KEY_ISLAND_WEATHER))
            .put("ilhaContagem", br.paulo.tvlauncher.screensaver.SleepingHome.islandOption(app, br.paulo.tvlauncher.screensaver.SleepingHome.KEY_ISLAND_COUNTDOWN))
            .put("ilhaAmanha", br.paulo.tvlauncher.screensaver.SleepingHome.islandOption(app, br.paulo.tvlauncher.screensaver.SleepingHome.KEY_ISLAND_TOMORROW))
            .put("lugarDescanso", br.paulo.tvlauncher.screensaver.SleepingLook.place(app).name.lowercase())   // o protetor é a home que adormece (21/11/2026)
            .put("parental", par.ligado)
            .put("parentalCanais", par.canais.size + par.grupos.size)
            .put("infantil", par.infantil)
            .put("infantis", par.infantis.size)
            .put("idadeInfantil", par.idadeMax)
            .put("pinFamilia", PainelArmazem.temPinFamilia(app))
            .put("visita", ModoVisita.ativo(app))
            .put("atalhos", org.json.JSONArray(PanelShortcuts.read(app)))
            .put("unidadeRede", PainelArmazem.unidadeRede(app))
            .put("unidadeRedeEndereco", PainelWeb.enderecoUnidade(app) ?: org.json.JSONObject.NULL)
            .put("mtpPermitidos", org.json.JSONArray(MtpNaRede.permitidos(app)))
            .put("confirmacoes", JSONObject().put("liberarTudo", conf.liberarTudo).put("acoes", org.json.JSONArray().apply {
                for (a in Confirmacoes.Acao.entries) put(JSONObject().put("chave", a.chave).put("titulo", a.titulo)
                    .put("explicacao", a.explicacao).put("modo", Confirmacoes.modo(conf.copy(liberarTudo = false), a).chave)
                    .put("modos", org.json.JSONArray().apply { for (m in a.modos) put(JSONObject().put("valor", m.chave).put("nome", m.rotulo)) }))
            }))
    }

    /**
     * Muda UM campo por pedido (o painel grava cada controle na hora). [elevada] = PIN conferido há pouco.
     * [registrar] recebe o que mudou, para o registro de acessos (nunca o PIN).
     */
    fun mudar(app: Context, o: JSONObject, elevada: Boolean, registrar: (String) -> Unit): Resultado {
        val campo = o.optText("campo")
        val v = o.opt("valor")
        when (campo) {
            "tema" -> {
                val t = Tema.values().firstOrNull { it.name.equals(v as? String, ignoreCase = true) } ?: return Resultado.Erro("tema desconhecido")
                Tema.definir(app, t); registrar("tema: ${t.name.lowercase()}")
            }
            // Animação do ícone grande do mundo: a mesma chave do Ajuste fino da TV (25/11/2026).
            "animacaoMundo" -> {
                val a = br.paulo.tvlauncher.home.StripHome.WorldAnim.entries.firstOrNull { it.name.equals(v as? String, ignoreCase = true) }
                    ?: return Resultado.Erro("animação desconhecida")
                br.paulo.tvlauncher.settings.Extras.definirNumero(app, br.paulo.tvlauncher.home.StripHome.KEY_WORLD_ANIM, a.ordinal)
                registrar("animação do mundo: ${a.name.lowercase()}")
            }
            "visualPronto" -> {
                if (v == "voltar") {
                    val f = fotoVisual ?: return Resultado.Erro("nada para voltar")
                    HomeLooks.voltar(app, f); fotoVisual = null; registrar("visual: como estava")
                } else {
                    val l = HomeLooks.Look.entries.firstOrNull { it.name.equals(v as? String, ignoreCase = true) } ?: return Resultado.Erro("visual desconhecido")
                    fotoVisual = HomeLooks.fotoAntesDe(app, fotoVisual)   // perfil trocado no meio: o foco dele entra na foto
                    HomeLooks.aplicar(app, l); registrar("visual pronto: ${l.name.lowercase()}")
                }
            }
            // Objetivo (o mesmo botão da TV): o ativo desfaz; "Proteger crianças" fica na TV (pede o PIN da receita).
            "objetivo" -> {
                val g = SettingsGoals.Goal.entries.firstOrNull { it.name.equals(v as? String, ignoreCase = true) && it != SettingsGoals.Goal.KIDS }
                    ?: return Resultado.Erro("objetivo desconhecido")
                // "ligado" = como a pessoa quer que fique: só alternar fazia o contrário do toque com a página velha.
                val ativo = SettingsGoals.ativo(app) == g
                val ligar = o.opt("ligado") as? Boolean ?: !ativo
                if (ativo && !ligar) { SettingsGoals.desfazer(app); registrar("objetivo desfeito: ${g.name.lowercase()}") }
                else if (!ativo && ligar) { SettingsGoals.aplicar(app, g); registrar("objetivo: ${g.name.lowercase()}") }
            }
            // Pedido em frase ("deixa a letra maior"), entendido com as frases do idioma da TV; "desfazer" volta o último.
            "pedido" -> {
                if (v == "desfazer") {
                    (desfazerPedido ?: return Resultado.Erro("nada para desfazer")).invoke()
                    registrar("pedido desfeito: ${pedidoFeito?.name?.lowercase()}"); desfazerPedido = null; pedidoFeito = null
                } else {
                    val frase = (v as? String)?.take(200) ?: return Resultado.Erro("valor inválido")
                    // O painel já entende a frase sozinho (pedidoFrases) e manda o nome da ação; uma frase também serve.
                    val a = SettingsIntents.Action.entries.firstOrNull { it.name.equals(frase, ignoreCase = true) }
                        ?: SettingsIntents.entender(frase, SettingsIntents.modelos(app.getString(br.paulo.tvlauncher.resources.R.string.si_frases)))
                        ?: return Resultado.Erro("não entendi o pedido")
                    // Sem nada a mudar, o Desfazer do pedido anterior continua valendo e o diário não conta o que não houve.
                    if (SettingsIntents.muda(app, a)) { desfazerPedido = SettingsIntents.fazer(app, a); pedidoFeito = a; registrar("pedido: ${a.name.lowercase()}") }
                }
            }
            "tamanhoTexto" -> {
                val n = (v as? Number)?.toInt()?.takeIf { it in TamanhoTexto.OPCOES } ?: return Resultado.Erro("tamanho inválido")
                TamanhoTexto.definir(app, n); registrar("tamanho do texto: $n%")
            }
            // Estudo global 20/11/2026 (ideia 3): uma chave só de alto contraste; o painel e o celular seguem a da TV.
            "altoContraste" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); AltoContraste.definir(app, b); registrar("alto contraste: $b") }
            "avisoChuva" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); AvisoChuva.definirLigado(app, b); registrar("aviso de chuva: $b") }
            "avisoOficial" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); AvisoOficial.definirLigado(app, b); registrar("alertas oficiais de tempo: $b") }
            "sonsCruz" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); SonsCruz.definir(app, b); registrar("sons ao navegar: $b") }
            "arteFoco" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); LayoutHome.definirArteCruz(app, b); registrar("arte do item em foco: $b") }
            "ilhaPlayer" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); if (PlayerIsland.ligado(app) != b) PlayerIsland.alternar(app); registrar("ilha nos vídeos e no rádio: $b") }
            "cruzQuem" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); if (CruzOnda3.ligado(app, CruzOnda3.CHAVE_QUEM) != b) CruzOnda3.alternar(app, CruzOnda3.CHAVE_QUEM); registrar("quem está vendo: $b") }
            "cruzParaVer" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); if (CruzOnda3.ligado(app, CruzOnda3.CHAVE_PARAVER) != b) CruzOnda3.alternar(app, CruzOnda3.CHAVE_PARAVER); registrar("cartão Para ver: $b") }
            "cruzOutros" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); if (CruzOnda3.ligado(app, CruzOnda3.CHAVE_OUTROS) != b) CruzOnda3.alternar(app, CruzOnda3.CHAVE_OUTROS); registrar("continuar de outros apps: $b") }
            "voltar2" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); Extras.definirNumero(app, CruzOnda3.CHAVE_VOLTAR2, if (b) 1 else 0); registrar("voltar 2 vezes abre o protetor: $b") }
            "logoAoLigar" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, b); registrar("logo ao ligar a TV: $b") }
            "hospedeTotal" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); br.paulo.tvlauncher.family.ModoHospede.definirTotal(app, b); registrar("hóspede, limpeza total: $b") }
            "hospedeRegras" -> { val t = v as? String ?: return Resultado.Erro("valor inválido"); br.paulo.tvlauncher.family.ModoHospede.definirRegras(app, t.trim()); registrar("hóspede, regras da casa gravadas") }
            "rodarFaixa" -> {
                val n = (v as? Number)?.toInt()?.takeIf { it in br.paulo.tvlauncher.screensaver.SleepingHome.ROTATE_OPTIONS } ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.screensaver.SleepingHome.setRotate(app, n); registrar("descanso, faixa de baixo roda a cada $n s")
            }
            "somDormir" -> {
                val n = (v as? Number)?.toInt()?.takeIf { it in 0..3 } ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.alarm.SonsDeDormir.definir(app, n); registrar("som para dormir: $n")
            }
            "energiaWatts" -> {
                val n = (v as? Number)?.toInt()?.takeIf { br.paulo.tvlauncher.settings.Extras.energyWattsOk(it) } ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.settings.Extras.definirNumero(app, br.paulo.tvlauncher.settings.Extras.KEY_ENERGY_WATTS, n); registrar("consumo da TV: $n W")
            }
            "energiaCentavos" -> {
                val n = (v as? Number)?.toInt()?.takeIf { br.paulo.tvlauncher.settings.Extras.energyCentsOk(it) } ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.settings.Extras.definirNumero(app, br.paulo.tvlauncher.settings.Extras.KEY_ENERGY_CENTS_KWH, n); registrar("preço da energia: $n centavos/kWh")
            }
            "legendaFundo" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_FUNDO, b); registrar("legenda com fundo preto: $b") }
            "legendaAmarela" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_AMARELA, b); registrar("legenda amarela: $b") }
            "volumeIgual" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); EfeitosSom.definir(app, PlayerAcessivel.VOLUME_IGUAL, b); registrar("volume parecido entre canais: $b") }
            "vozClara" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); EfeitosSom.definir(app, PlayerAcessivel.VOZ_CLARA, b); registrar("voz mais clara: $b") }
            "taxaQuadros" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); TaxaQuadros.definir(app, b); registrar("taxa de quadros do filme: $b") }
            "avisoTemperatura" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); AvisoTemperatura.definirLigado(app, b); registrar("aviso de calor/frio: $b") }
            "audio" -> {
                val p = when (v) { "original" -> Idioma.Pref.ORIGINAL; "dublado" -> Idioma.Pref.DUBLADO; else -> return Resultado.Erro("valor inválido") }
                IdiomaPlayer.definirPadrao(app, p); registrar("áudio preferido: $v")
            }
            "protetorMs" -> {
                val ms = (v as? Number)?.toLong()?.takeIf { l -> TEMPOS_PROTETOR.any { it.toLong() == l } }?.toInt() ?: return Resultado.Erro("tempo inválido")
                if (!TvOwner.setScreenTimeout(app, ms)) return Resultado.Erro("não consegui gravar (Device Owner inativo?)")
                registrar("protetor de tela: " + if (ms == Int.MAX_VALUE) "nunca" else "${ms / 60_000} min")
            }
            // Vidro atrás da faixa de baixo do descanso (a mesma chave das Configurações › Tela e energia). O antigo
            // "barraProtetor" (widgets do protetor de antes de 21/11/2026) não mudava mais nada na tela.
            "horaDescanso", "cartaoDescanso", "lugarDescanso", "ilhaDescanso" -> {
                val L = br.paulo.tvlauncher.screensaver.SleepingLook
                val nomes = when (campo) {
                    "horaDescanso" -> br.paulo.tvlauncher.screensaver.SleepingLook.Clock.entries.map { it.name }
                    "cartaoDescanso" -> br.paulo.tvlauncher.screensaver.SleepingLook.Card.entries.map { it.name }
                    "ilhaDescanso" -> br.paulo.tvlauncher.screensaver.SleepingLook.Island.entries.map { it.name }
                    else -> br.paulo.tvlauncher.screensaver.SleepingLook.Place.entries.map { it.name }
                }
                val n = nomes.firstOrNull { it.equals(v as? String, ignoreCase = true) } ?: return Resultado.Erro("valor inválido")
                L.set(app, when (campo) { "horaDescanso" -> L.KEY_CLOCK; "cartaoDescanso" -> L.KEY_CARD; "ilhaDescanso" -> L.KEY_ISLAND; else -> L.KEY_PLACE }, n)
                registrar("descanso, $campo: ${n.lowercase()}")
            }
            "modoDescanso" -> {
                val dim = when (v) { "dim" -> true; "saver" -> false; else -> return Resultado.Erro("valor inválido") }
                br.paulo.tvlauncher.settings.SettingsHost.setHomeDims(app, dim); registrar("descanso: " + if (dim) "a home escurece" else "descanso de tela")
            }
            "comecarDescanso" -> {
                val i = (v as? Number)?.toInt()?.takeIf { it in br.paulo.tvlauncher.home.CruzOnda3.AMBIENTE_MINUTOS.indices } ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.settings.Extras.definirNumero(app, br.paulo.tvlauncher.home.CruzOnda3.CHAVE_AMBIENTE_MIN, i)
                registrar("descanso começa depois de ${br.paulo.tvlauncher.home.CruzOnda3.AMBIENTE_MINUTOS[i]} min")
            }
            "ilhaClima", "ilhaContagem", "ilhaAmanha" -> {
                val b = v as? Boolean ?: return Resultado.Erro("valor inválido")
                val H = br.paulo.tvlauncher.screensaver.SleepingHome
                H.setIslandOption(app, when (campo) { "ilhaClima" -> H.KEY_ISLAND_WEATHER; "ilhaContagem" -> H.KEY_ISLAND_COUNTDOWN; else -> H.KEY_ISLAND_TOMORROW }, b)
                registrar("descanso, $campo: $b")
            }
            "vidroDescanso" -> {
                val b = v as? Boolean ?: return Resultado.Erro("valor inválido")
                br.paulo.tvlauncher.screensaver.SleepingHome.setGlass(app, b); registrar("vidro atrás da faixa do descanso: $b")
            }
            // A TV como unidade de rede (PainelDav): mesma senha (o PIN) e mesmas pastas da aba Arquivos. Ligar abre os
            // arquivos da TV para a rede: pede o PIN de novo (15/11/2026), como o MCP; desligar não pede.
            "unidadeRede" -> {
                val b = v as? Boolean ?: return Resultado.Erro("valor inválido")
                if (b && !elevada) return Resultado.PrecisaPin
                PainelArmazem.definirUnidadeRede(app, b); PainelWeb.unidadeRedeMudou(app); registrar("unidade de rede: $b")
            }
            // Esquecer os computadores aceitos na TV para o MTP pela rede: tirar acesso nunca pede PIN.
            "mtpEsquecer" -> { MtpNaRede.esquecerTodos(app); registrar("computadores permitidos: esquecidos") }
            "atalhos" -> {
                val l = PanelShortcuts.normalize(v) ?: return Resultado.Erro("valor inválido")
                PanelShortcuts.write(app, l); registrar("atalhos do painel: ${l.size}")
            }
            "visita" -> { val b = v as? Boolean ?: return Resultado.Erro("valor inválido"); ModoVisita.definir(app, b); registrar("modo visita: $b") }
            // Controle parental e modo infantil: na TV, ligar e desligar pedem o PIN; aqui também.
            "parental", "infantil" -> {
                val b = v as? Boolean ?: return Resultado.Erro("valor inválido")
                if (!elevada) return Resultado.PrecisaPin
                val atual = PlayerArmazem.parental(app)
                val nova = if (campo == "parental") atual.copy(ligado = b) else atual.copy(infantil = b)
                if (!PlayerArmazem.definirParental(app, nova)) return Resultado.Erro("não consegui gravar; tente de novo")
                registrar((if (campo == "parental") "controle parental: " else "modo infantil: ") + b)
            }
            // Ideia 91: idade máxima no modo infantil (Classificacao.OPCOES; -1 = só as categorias infantis). Pede o PIN.
            "idadeInfantil" -> {
                val n = (v as? Number)?.toInt()?.takeIf { it in Classificacao.OPCOES } ?: return Resultado.Erro("valor inválido")
                if (!elevada) return Resultado.PrecisaPin
                if (!PlayerArmazem.definirParental(app, PlayerArmazem.parental(app).copy(idadeMax = n))) return Resultado.Erro("não consegui gravar; tente de novo")
                registrar("idade máxima no modo infantil: $n")
            }
            // PIN das crianças: "" apaga. Igual ao do painel não vale (PinFamilia.conferirNovo).
            "pinFamilia" -> {
                val pin = v as? String ?: return Resultado.Erro("valor inválido")
                if (!elevada) return Resultado.PrecisaPin
                if (pin.isEmpty()) { PainelArmazem.apagarPinFamilia(app); registrar("PIN das crianças: apagado") }
                else when (PinFamilia.conferirNovo(pin, PinSeguro.valido(pin) && PainelArmazem.conferirPin(app, pin))) {
                    PinFamilia.Novo.INVALIDO -> return Resultado.Erro("o PIN precisa ter de ${PinSeguro.MIN_DIGITOS} a ${PinSeguro.MAX_DIGITOS} números")
                    PinFamilia.Novo.IGUAL_AO_PAINEL -> return Resultado.Erro("o PIN das crianças precisa ser diferente do PIN do painel")
                    PinFamilia.Novo.OK -> { PainelArmazem.definirPinFamilia(app, pin); registrar("PIN das crianças: trocado") }
                }
            }
            // PIN do painel (o mesmo das Configurações da TV). Igual ao das crianças não vale: elas ganhariam o do painel.
            "pinPainel" -> {
                val pin = v as? String ?: return Resultado.Erro("valor inválido")
                if (!elevada) return Resultado.PrecisaPin
                if (!PinSeguro.valido(pin)) return Resultado.Erro("o PIN precisa ter de ${PinSeguro.MIN_DIGITOS} a ${PinSeguro.MAX_DIGITOS} números")
                if (PainelArmazem.temPinFamilia(app) && PainelArmazem.conferirPinFamilia(app, pin))
                    return Resultado.Erro("o PIN do painel precisa ser diferente do PIN das crianças")
                PainelArmazem.definirPin(app, pin); registrar("PIN do painel: trocado")
            }
            // Confirmações: liberar mais pede o PIN; ficar mais seguro, não (Confirmacoes.pedePin, a mesma regra da TV).
            "liberarTudo", "confirmacao" -> {
                val antes = ConfirmacoesTv.regras(app)
                val novas = if (campo == "liberarTudo") antes.copy(liberarTudo = v as? Boolean ?: return Resultado.Erro("valor inválido"))
                else {
                    val acao = Confirmacoes.Acao.entries.firstOrNull { it.chave == o.optText("acao") } ?: return Resultado.Erro("ação desconhecida")
                    val modo = acao.modos.firstOrNull { it.chave == v } ?: return Resultado.Erro("modo inválido")
                    antes.copy(modos = antes.modos + (acao to modo))
                }
                if (Confirmacoes.pedePin(antes, novas) && !elevada) return Resultado.PrecisaPin
                ConfirmacoesTv.definir(app, novas)
                registrar(if (campo == "liberarTudo") "confirmações: liberar tudo ${novas.liberarTudo}" else "confirmação ${o.optText("acao")}: $v")
            }
            else -> return Resultado.Erro("opção desconhecida")
        }
        return Resultado.Ok(estado(app))
    }
}
