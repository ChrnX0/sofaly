package br.paulo.tvlauncher.settings

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.AppIdentity
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.ModoSeguro
import br.paulo.tvlauncher.PlacarActivity
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.observer.FalhasTv
import br.paulo.tvlauncher.observer.LeakWatch
import br.paulo.tvlauncher.observer.LevezaTv
import br.paulo.tvlauncher.observer.LimpezaMedida
import br.paulo.tvlauncher.observer.MedidasTv
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.VitaisTv
import br.paulo.tvlauncher.observer.beforeFreeze
import br.paulo.tvlauncher.observer.report
import br.paulo.tvlauncher.observer.startTrial
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.player.MatrizAmostrasTv
import br.paulo.tvlauncher.player.OnDemandTv

/**
 * Os comandos de adb de diagnóstico e medida do EXTRAS (antes no `when` do [ComandosExtras.tratar], fase 5 da
 * refatoração G): partes sob demanda, GPU, uso do armazenamento, leveza, Observador, conserto e lições da Sofy, a IA do
 * dono, comunidade, energia, congelar sob demanda, abertura, vazamentos, retrato, vitais, placar, bancada e modo de
 * segurança. Mesmas palavras e respostas de antes; a trava do empréstimo do shell continua no receiver, pelo nome.
 */
internal object DiagnosticsCommands {
    /** A resposta do comando [o], ou null quando não é um destes (o [ComandosExtras] responde "comando desconhecido"). */
    fun handle(ctx: Context, i: Intent, o: String?): String? = when (o) {
        // Refatoração G: partes sob demanda. "partes" = o que está instalado e o último resultado de cada parte;
        // "partes_pedir --es parte translate|tunnel" = pede como a função pediria; "partes_local --es pasta <pasta>" =
        // instala os part-*.apk de uma pasta (aparelho de teste, sem Release).
        "partes" -> br.paulo.tvlauncher.parts.Parts.probe(ctx).put("ultimo", br.paulo.tvlauncher.parts.PartsInstall.status(ctx))
            .apply { i.getStringExtra("arquivo")?.let { put("arquivo", br.paulo.tvlauncher.parts.Parts.readApk(ctx, it)) } }.toString()
        "partes_pedir" -> i.getStringExtra("parte").orEmpty().let { br.paulo.tvlauncher.parts.PartsInstall.request(ctx, it); "pedido: $it (veja em partes)" }
        "partes_local" -> br.paulo.tvlauncher.parts.PartsInstall.installLocal(ctx, java.io.File(i.getStringExtra("pasta").orEmpty()))
        // Etapa 4b da G: `gpu` = último pedido de soltar GPU; `gpu_soltar --ei nivel 20|40` pede agora (teste).
        "gpu" -> br.paulo.tvlauncher.home.GpuTrim.ultimo
        "gpu_soltar" -> { br.paulo.tvlauncher.home.GpuTrim.soltar(i.getIntExtra("nivel", 20), "adb"); "pedido" }
        // Pen drive (29/11/2026): quanto o Sofaly ocupa em cada pasta (KB), no interno e no pen drive. Só leitura.
        "storage_usage" -> br.paulo.tvlauncher.backup.StorageUsage.json(ctx).toString()
        "leveza" -> LevezaTv.json(ctx).toString()   // degrau 2: memória e tempo da HOME (volte à HOME umas vezes antes)
        // As últimas rodadas de quadros da HOME com as duas contagens, a da régua e a do prazo do Android (#714). Só leitura.
        "rodadas" -> br.paulo.tvlauncher.observer.DesempenhoTv.rodadas(ctx)
        "observer" -> ObserverTv.report(ctx)
        "observer_notes" -> ObserverStore.notesRaw(ctx)   // diagnóstico só de leitura: a fila de recados como está no disco
        // Desfazer dos limites que a Sofy ajusta sozinha (ideia 35, 24/11/2026): voltam todos ao de fábrica.
        "sofy_limits_reset" -> br.paulo.tvlauncher.observer.SofyLearnTv.resetLimits(ctx)
        // Energia na Retrospectiva (Sofy, ideia 30): watts da TV + Chromecast e a tarifa em centavos por kWh (0 = apaga).
        // Ideia 41: "Ajudar outras casas" (fichas comunitárias): --ez on true|false; sem --ez, só o estado.
        // A Sofy conserta sozinha (25/11/2026): `repair` = os casos e o que ela aprendeu; `repair_signal --es type ERROR
        // --es subject data:teste` injeta um sinal (teste); `repair_tick` roda uma batida agora.
        "repair" -> br.paulo.tvlauncher.observer.SofyRepairTv.reportJson(ctx).toString()
        // Lições da caça de defeitos (02/12/2026): o que voltou a acontecer nesta TV e o placar das apostas em sombra.
        "lessons" -> br.paulo.tvlauncher.observer.SofyLessonsTv.report(ctx)
        "repair_tick" -> { br.paulo.tvlauncher.observer.SofyRepairBeat.tick(ctx); "batida pedida" }
        "repair_signal" -> {
            val t = br.paulo.tvlauncher.observer.SofyRepair.Type.entries.firstOrNull { it.name == i.getStringExtra("type") }
            val sub = i.getStringExtra("subject")
            if (t == null || sub.isNullOrBlank()) "use --es type <TIPO> --es subject <assunto>"
            else { br.paulo.tvlauncher.observer.SofyRepairTv.signal(ctx, t, sub, br.paulo.tvlauncher.observer.SofyRepair.TEST_MARK + " " +
                (i.getStringExtra("detail")?.take(150) ?: "pelo adb")); "sinal ${t.name} $sub (teste)" }
        }
        // A IA do dono: `sofy_ai` = o estado (sem a chave); `sofy_ai --es provider claude|openai|perplexity|gemini|groq|
        // openrouter|custom [--es base http://192.168.x.x:11434/v1] [--es model nome] [--es key CHAVE]` grava; `sofy_ai_test` testa.
        "sofy_ai" -> {
            // --es budget_usd 20: teto do mês em dólares (0 = sem teto). O que não for um teto é recusado e nada muda.
            val hasBudget = i.hasExtra("budget_usd")
            val cents = if (hasBudget) br.paulo.tvlauncher.observer.SofyAiRules.centsFromText(i.getStringExtra("budget_usd").orEmpty()) else null
            if (hasBudget && cents == null) "teto recusado: use --es budget_usd com um número de 0 para cima (0 = sem teto); o teto ficou como estava"
            else {
                if (cents != null) br.paulo.tvlauncher.observer.SofyAi.setBudgetCents(ctx, cents)
                // --ez backup true: grava a IA RESERVA; --es model_review nome: modelo da revisão das telas.
                val slot = if (i.getBooleanExtra("backup", false)) br.paulo.tvlauncher.observer.SofyAi.BACKUP else ""
                if (i.hasExtra("provider")) br.paulo.tvlauncher.observer.SofyAi.save(ctx, i.getStringExtra("provider"), i.getStringExtra("base"), i.getStringExtra("model"), i.getStringExtra("key"), slot, i.getStringExtra("model_review"))
                br.paulo.tvlauncher.observer.SofyAi.json(ctx).toString()
            }
        }
        // `screen_review [--es telas previsao,agenda]`: confere agora as telas (revisão da IA + segunda opinião), só com a TV parada.
        "screen_review" -> br.paulo.tvlauncher.observer.SofyScreenCheckTv.agora(ctx,
            i.getStringExtra("telas").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }, i.getBooleanExtra("capture", false))
        // Banco de prova dos modelos (10/12/2026): `sofy_bench --es task repair|review|second|real --es models a,b [--ei reps N] [--es effort low]`;
        // `sofy_bench_status`, `sofy_bench_stop`, `sofy_bench_dump [--ei from N]`, `sofy_bench_clear`. "real" usa as telas lidas por `screen_review --ez capture true`.
        "sofy_bench" -> br.paulo.tvlauncher.observer.SofyBenchTv.start(ctx, i.getStringExtra("task").orEmpty(),
            i.getStringExtra("models").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }, i.getIntExtra("reps", 1),
            i.getStringExtra("effort").orEmpty())
        "sofy_bench_status" -> br.paulo.tvlauncher.observer.SofyBenchTv.status()
        "sofy_bench_stop" -> br.paulo.tvlauncher.observer.SofyBenchTv.stop()
        "sofy_bench_dump" -> br.paulo.tvlauncher.observer.SofyBenchTv.dump(ctx, i.getIntExtra("from", 0))
        "sofy_bench_clear" -> br.paulo.tvlauncher.observer.SofyBenchTv.clear(ctx)
        "sofy_ai_test" -> { val c = ctx.applicationContext; val slot = if (i.getBooleanExtra("backup", false)) br.paulo.tvlauncher.observer.SofyAi.BACKUP else ""
            br.paulo.tvlauncher.Fundo.rodar("sofy-ia-teste") { android.util.Log.i("TvLauncher.SofyAi", "teste${if (slot.isEmpty()) "" else " (reserva)"}: " + br.paulo.tvlauncher.observer.SofyAi.test(c, slot)) }; "testando (veja o logcat TvLauncher.SofyAi)" }
        "community" -> {
            // --ez fleet true = também o consentimento da rede de Sofys (#541), como o "Sim" da tela do sofáTV.
            if (i.hasExtra("on")) br.paulo.tvlauncher.observer.SofyCommunityTv.setSharing(ctx, i.getBooleanExtra("on", false), i.getBooleanExtra("fleet", false))
            "ajudar outras casas=${br.paulo.tvlauncher.observer.SofyCommunityTv.sharing(ctx)} rede de Sofys=${br.paulo.tvlauncher.observer.SofyCommunityTv.fleetConsent(ctx)} perguntar de novo=${br.paulo.tvlauncher.observer.SofyCommunityTv.needsReask(ctx)}"
        }
        "energy" -> {
            val w = i.getIntExtra("watts", -1); val c = i.getIntExtra("centavos", -1)
            if (Extras.energyWattsOk(w)) Extras.definirNumero(ctx, br.paulo.tvlauncher.observer.SofyHouseTv.KEY_WATTS, w)
            if (Extras.energyCentsOk(c)) Extras.definirNumero(ctx, br.paulo.tvlauncher.observer.SofyHouseTv.KEY_CENTS_KWH, c)
            "watts=${Extras.numero(ctx, br.paulo.tvlauncher.observer.SofyHouseTv.KEY_WATTS, 0)} " +
                "centavos/kWh=${Extras.numero(ctx, br.paulo.tvlauncher.observer.SofyHouseTv.KEY_CENTS_KWH, 0)}"
        }
        // Congelar sob demanda (OnDemandTv) e a prova do Observador: estado; marcar/desmarcar um app; congelar com prova (teste da fase 3).
        "ondemand" -> OnDemandTv.report(ctx)
        "ondemand_mark" -> i.getStringExtra("pacote")?.let { OnDemandTv.mark(ctx, it) ?: "ok: $it sob demanda" } ?: "falta --es pacote"
        "ondemand_unmark" -> i.getStringExtra("pacote")?.let { OnDemandTv.unmark(ctx, it) ?: "ok: $it descongelado" } ?: "falta --es pacote"
        "freeze_trial" -> i.getStringExtra("pacote")?.let { p ->
            if (PainelApps.protegido(ctx, p)) "protegido" else {
                val antes = ObserverTv.beforeFreeze(ctx)
                if (TvOwner.hide(ctx, p, true)) { ObserverTv.startTrial(ctx, p, antes); "congelado; prova aberta: $antes" } else "não congelou"
            }
        } ?: "falta --es pacote"   // Observador: sinais, o que está fora do normal, recados e registro
        // Mudo de teste com prazo (TestMute, 11/12/2026): "--ei minutos N" marca (1 a 720; 0 tira), sem "minutos" lê.
        // Só a marca: o mudo em si continua sendo o appops do teste; vencida a marca, a autocura devolve o som.
        "test_mute" -> {
            if (i.hasExtra("minutos")) br.paulo.tvlauncher.privilege.TestMuteMark.set(ctx, i.getIntExtra("minutos", 0))
            br.paulo.tvlauncher.privilege.TestMuteMark.describe(ctx)
        }
        // Medida em andamento com prazo (MeasureRun, 23/12/2026): "--ei minutos N" marca (1 a 60; 0 encerra), sem "minutos" lê.
        // Enquanto vale, a lentidão da HOME que o teste causa não vira alerta; o resto continua contando.
        "measuring" -> {
            if (i.hasExtra("minutos")) br.paulo.tvlauncher.observer.MeasureRunMark.set(ctx, i.getIntExtra("minutos", 0))
            br.paulo.tvlauncher.observer.MeasureRunMark.describe(ctx)
        }
        "acordar" -> br.paulo.tvlauncher.observer.WakeTrace.relatorio()   // o que pesa na thread da tela ao acordar a TV (WakeTrace.kt)
        // --ez ligar true|false: fotos da pilha da thread principal nos próximos acordares (deixa o acordar mais lento)
        "acordar_amostrar" -> java.io.File(ctx.filesDir, br.paulo.tvlauncher.observer.WakeTrace.FLAG_AMOSTRAR).let { f ->
            if (i.getBooleanExtra("ligar", true)) { f.createNewFile(); "ok: amostragem ligada nos próximos acordares" }
            else { f.delete(); "ok: amostragem desligada" }
        }
        "abertura" -> br.paulo.tvlauncher.observer.StartupTrace.relatorio()   // abertura a frio em etapas (StartupTrace.kt)
        // --ez ligar true|false: fotos da pilha da thread principal nas próximas aberturas a frio (deixa a abertura mais lenta)
        "abertura_amostrar" -> java.io.File(ctx.filesDir, br.paulo.tvlauncher.observer.StartupTrace.FLAG_AMOSTRAR).let { f ->
            if (i.getBooleanExtra("ligar", true)) { f.createNewFile(); "ok: amostragem ligada na próxima abertura a frio" }
            else { f.delete(); "ok: amostragem desligada" }
        }
        // A/B da abertura a frio no mesmo APK (ColdOpenDefer): --es desligar adiar|nenhuma (vale na próxima abertura a frio)
        "abertura_ab" -> java.io.File(ctx.filesDir, br.paulo.tvlauncher.observer.ColdOpenDefer.FLAG_AB).let { f ->
            val d = i.getStringExtra("desligar")?.trim().orEmpty()
            when {
                d.isEmpty() -> "desligadas: " + (runCatching { f.readText() }.getOrNull()?.ifBlank { null } ?: "nenhuma")
                d == "nenhuma" -> { f.delete(); "ok: tudo ligado na próxima abertura a frio" }
                else -> { f.writeText(d); "ok: desligadas na próxima abertura a frio: $d" }
            }
        }
        // telas fechadas que continuam na memória (LeakWatch.kt); --es proc player pergunta ao processo de Filmes e Séries
        "vazamentos" -> if (i.getStringExtra("proc") == "player") pedirAoPlayer(ctx, "vazamentos") else LeakWatch.relatorio()
        // Retrato da memória (heap dump comprimido em Android/data/<pacote>/files/diag): quem segura a tela presa. Tem dados
        // privados: um adb pull e depois retrato_apagar. Só com a TV parada (trava o processo alguns segundos).
        // --es proc player: o do :player (heap-player.hprof.gz); a trava do empréstimo vale igual (o comando é "retrato").
        "retrato" -> if (i.getStringExtra("proc") == "player") pedirAoPlayer(ctx, "retrato") else LeakWatch.retrato(ctx)
        "retrato_apagar" -> LeakWatch.apagarRetrato(ctx)
        "vitais" -> VitaisTv.textoAdb(ctx)   // degrau 2: quedas e travadas do launcher por dia (VitaisLocais.kt)
        // Elevação, onda 0: placar dos 7 pilares (JSON + séries cruas); a tela "Como esta TV está indo"; antes e depois da limpeza.
        "placar" -> MedidasTv.textoAdb(ctx)
        "falhas" -> FalhasTv.textoAdb(ctx)   // elevação 2.3: estados de falha de agora (frase + botão)
        "placar_tela" -> ComandosExtras.abrir(ctx, PlacarActivity::class.java)
        "limpeza_medir" -> { Fundo.rodar("limpeza-medir") { LimpezaMedida.medirAgora(ctx) }; "medindo (abre os 3 apps mais usados)" }
        // Bancada da madrugada (elevação 2.2, scripts/bancada.py): só roda em aparelho marcado. NUNCA marcar a Sala.
        "bancada" -> if (MedidasTv.bancada(ctx)) "sim" else "nao"
        // Elevação 6.1: matriz "toca tudo" (scripts/amostras.py). Só na bancada; base = a pasta servida pelo PC.
        "matriz" -> MatrizAmostrasTv.iniciar(ctx, i.getStringExtra("base"))
        "matriz_resultado" -> MatrizAmostrasTv.resultado(ctx)
        "bancada_marcar" -> { MedidasTv.marcarBancada(ctx, true); "marcado como bancada" }
        "bancada_desmarcar" -> { MedidasTv.marcarBancada(ctx, false); "desmarcado" }
        "modo_seguro" -> if (ModoSeguro.ativo(ctx)) "ligado" else "desligado"
        else -> null
    }

    /**
     * O :player (Filmes, Séries, player) é outro processo: o LeakWatch dele só se conta lá dentro (09/12/2026, tela presa
     * no :player depois de fechar Séries). Manda o pedido ao PlayerDiagReceiver (não exportado: só o próprio app chega
     * nele, então a trava do empréstimo feita aqui vale) e a resposta sai no logcat do :player.
     */
    private fun pedirAoPlayer(ctx: Context, o: String): String {
        ctx.sendBroadcast(Intent().setClassName(ctx.packageName, AppIdentity.className("PlayerDiagReceiver")).putExtra("o", o))
        return "pedido ao :player; resposta em: logcat -s ${LeakWatch.TAG}" +
            if (o == "retrato") " (arquivo diag/heap-player.hprof.gz; depois do adb pull: retrato_apagar)" else ""
    }
}
