package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.ErroMotivo
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.backup.StorageBackup
import br.paulo.tvlauncher.backup.StorageMode
import br.paulo.tvlauncher.backup.StorageModeRules
import br.paulo.tvlauncher.home.AppStorage
import br.paulo.tvlauncher.home.AppStorageRules
import br.paulo.tvlauncher.optText
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Pen drive e armazenamento" no painel web e no celular (proposta C, 20/11/2026; paridade completa com StorageActivity
 * na fase 2 dos vieses, 11/12/2026). A mesma lógica da TV (StorageMode / StorageBackup / AppStorage).
 *
 *   GET  /api/storage                 estado: memória da TV, pens (modo, tamanho, recomendação, adotadoUuid, temComum), apps móveis, tarefa/progresso, destinosBackup
 *   POST /api/storage/app             {pacote, externo, confirmar}  move um app (PIN de novo; app grande só com confirmar=true)
 *   POST /api/storage/formatar        {disco, modo, comum}          APAGA o pen drive (PIN de novo; traz os apps antes)
 *   POST /api/storage/medir           {disco}                       re-mede a velocidade de gravação na parte comum
 *   POST /api/storage/inspecionar     {disco}                       mede arquivos na parte comum antes de formatar (#556)
 *   POST /api/storage/copiar          {disco, contaId}              copia a parte comum para uma pasta de rede SMB (PIN de novo)
 *   POST /api/storage/compartilhado   {uuid}                        move a área compartilhada para o pendrive adotado ou de volta à TV (PIN de novo)
 *
 * Mover, copiar e formatar levam minutos: rodam em segundo plano, uma tarefa por vez; o GET mostra o andamento.
 */
object PainelStorage {
    private fun ok(o: JSONObject = JSONObject()) = 200 to o.put("ok", true)
    private fun erro(codigo: Int, msg: String, motivo: String) = codigo to JSONObject().put("erro", msg).put("motivo", motivo)
    private fun pin() = 403 to JSONObject().put("erro", "confirme o PIN").put("precisaPin", true)

    @Volatile private var tarefa: String? = null        // o que está rodando agora (null = nada)
    @Volatile private var ultimo: JSONObject? = null    // resultado da última tarefa
    @Volatile private var progresso: Pair<Long, Long>? = null   // (feito, total) durante cópia

    private fun rodar(app: Context, ip: String, nome: String, acao: () -> String?): Pair<Int, JSONObject> {
        synchronized(this) {
            if (tarefa != null) return erro(409, "já tem uma tarefa rodando", "OCUPADO")
            tarefa = nome
            progresso = null
        }
        Fundo.rodar("PainelStorage") {
            val motivo = runCatching { acao() }.getOrElse { ErroMotivo.fraseEmPt(it) }
            ultimo = JSONObject().put("tarefa", nome).put("ok", motivo == null).put("motivo", motivo ?: JSONObject.NULL)
            PainelArmazem.registrar(app, ip, "armazenamento: $nome", if (motivo == null) "ok" else "falhou")
            progresso = null
            tarefa = null
        }
        return 202 to JSONObject().put("ok", true).put("tarefa", nome)
    }

    fun estado(app: Context): JSONObject {
        val e = StorageMode.ler(app)
        val prog = progresso
        val o = JSONObject()
            .put("shell", e != null)
            .put("tarefa", tarefa ?: JSONObject.NULL)
            .put("ultimo", ultimo ?: JSONObject.NULL)
            .put("progresso", prog?.let { JSONObject().put("feito", it.first).put("total", it.second) } ?: JSONObject.NULL)
        if (e == null) return o
        o.put("livreTv", e.livreTv).put("totalTv", e.totalTv).put("primarioNoPen", e.primarioNoPen)
        o.put("pens", JSONArray().apply {
            e.pens.forEach { p ->
                // Recomenda pela velocidade real: sem medida ainda, mede agora em segundo plano (o cartão relê sozinho).
                if (p.velocidade == null && p.comum != null && tarefa == null) StorageMode.medirEmFundo(app, p.comum)
                val r = StorageModeRules.recomendar(e.livreTv, p.tamanho, p.velocidade)
                put(JSONObject().put("disco", p.disco).put("modo", p.modo.name).put("tamanho", p.tamanho)
                    .put("adotado", p.adotadoUuid != null)
                    .put("adotadoUuid", p.adotadoUuid ?: JSONObject.NULL)
                    .put("temComum", p.comum != null)
                    .put("velocidade", p.velocidade ?: JSONObject.NULL).put("medindo", p.velocidade == null && p.comum != null)
                    .put("recomendado", r.modo.name).put("recomendadoComum", r.comumPorcento).put("motivo", r.motivo.name))
            }
        })
        o.put("destinosBackup", JSONArray().apply {
            runCatching { StorageBackup.destinos(app) }.getOrDefault(emptyList()).forEach { c ->
                put(JSONObject().put("id", c.id).put("nome", c.nome))
            }
        })
        o.put("apps", JSONArray().apply {
            StorageMode.appsMoveis(app).forEach { a ->
                put(JSONObject().put("pacote", a.pacote).put("nome", a.nome).put("bytes", a.bytes).put("noPen", a.noExterno)
                    .put("grande", a.arriscado))
            }
        })
        return o
    }

    fun rotear(app: Context, metodo: String, rota: String, corpo: JSONObject?, elevada: Boolean, ip: String): Pair<Int, JSONObject>? {
        val get = metodo == "GET"; val post = metodo == "POST"
        return when {
            get && rota == "" -> ok(estado(app))
            post && rota == "/app" -> {
                if (!elevada) return pin()
                val pacote = corpo?.optText("pacote").orEmpty()
                val externo = corpo?.optBoolean("externo") == true
                val pode = AppStorage.destino(app, pacote)
                val esperado = if (externo) AppStorageRules.Destino.EXTERNO else AppStorageRules.Destino.DISPOSITIVO
                if (pode != esperado) return erro(422, "este app não pode ir para lá agora", "INVALIDO")
                // App grande (o que derrubou a Sala em 20/11): só com o aviso lido no painel.
                if (corpo?.optBoolean("confirmar") != true && StorageMode.appMovel(app, pacote)?.arriscado == true)
                    return erro(409, "app grande: confirme o aviso", "GRANDE")
                rodar(app, ip, "mover app") { AppStorage.mover(app, pacote, externo) }
            }
            post && rota == "/formatar" -> {
                if (!elevada) return pin()
                val disco = corpo?.optText("disco").orEmpty()
                val modo = runCatching { StorageModeRules.Modo.valueOf(corpo?.optText("modo").orEmpty()) }.getOrNull()
                    ?: return erro(422, "modo inválido", "INVALIDO")
                val comum = corpo?.optInt("comum", 50) ?: 50
                if (StorageModeRules.comandoParticao(disco, modo, comum) == null) return erro(422, "pedido inválido", "INVALIDO")
                rodar(app, ip, "formatar pen drive") {
                    val e = StorageMode.ler(app) ?: return@rodar "shell"
                    val pen = e.pens.firstOrNull { it.disco == disco } ?: return@rodar "sem pen drive"
                    // Misto/memória da TV: mede antes; pen drive lento não vira memória da TV (StorageModeRules.ADOTAR_MIN_MBS).
                    if (modo != StorageModeRules.Modo.COMUM && pen.comum != null) {
                        val v = StorageMode.medir(app, pen.comum) ?: return@rodar "dd"
                        if (!StorageModeRules.podeFormatar(modo, v, medivel = true)) return@rodar "PEN_LENTO"
                    }
                    val volta = if (pen.adotadoUuid != null) StorageBackup.trazerTudoDeVolta(app, e.primarioNoPen) {} else null
                    volta ?: StorageMode.formatar(app, disco, modo, comum)
                }
            }
            post && rota == "/medir" -> {
                val disco = corpo?.optText("disco").orEmpty()
                if (StorageModeRules.comandoParticao(disco, StorageModeRules.Modo.COMUM, 100) == null) {
                    return erro(422, "disco inválido", "INVALIDO")
                }
                rodar(app, ip, "medir velocidade") {
                    val e = StorageMode.ler(app) ?: return@rodar "shell"
                    val comum = e.pens.firstOrNull { it.disco == disco }?.comum ?: return@rodar "pendrive sem parte comum montada"
                    if (StorageMode.medir(app, comum) != null) null else "dd"
                }
            }
            post && rota == "/inspecionar" -> {
                val disco = corpo?.optText("disco").orEmpty()
                if (StorageModeRules.comandoParticao(disco, StorageModeRules.Modo.COMUM, 100) == null) {
                    return erro(422, "disco inválido", "INVALIDO")
                }
                val e = StorageMode.ler(app) ?: return erro(503, "Precisa do acesso avançado do Sofaly (Configurações › Sistema e avançado).", "SHELL")
                val comum = e.pens.firstOrNull { it.disco == disco }?.comum
                    ?: return ok(JSONObject().put("arquivos", 0).put("bytes", 0L).put("destinos", JSONArray()))
                val acesso = PainelArquivos.garantirAcesso(app)
                if (!acesso) {
                    return 200 to JSONObject().put("ok", false).put("ilegivel", true).put("semAcesso", true)
                        .put("erro", "sem acesso a todos os arquivos na TV")
                }
                val medida = runCatching { StorageBackup.medir(File(comum)) }
                val par = medida.getOrNull() ?: run {
                    val pastas = (medida.exceptionOrNull() as? StorageBackup.PastaIlegivel)?.pastas.orEmpty().take(5)
                    return 200 to JSONObject().put("ok", false).put("ilegivel", true)
                        .put("pastas", JSONArray(pastas))
                }
                val destinos = JSONArray().apply {
                    runCatching { StorageBackup.destinos(app) }.getOrDefault(emptyList()).forEach { c ->
                        put(JSONObject().put("id", c.id).put("nome", c.nome))
                    }
                }
                ok(JSONObject().put("bytes", par.first).put("arquivos", par.second).put("destinos", destinos))
            }
            post && rota == "/copiar" -> {
                if (!elevada) return pin()
                val disco = corpo?.optText("disco").orEmpty()
                val contaId = corpo?.optText("contaId").orEmpty()
                if (StorageModeRules.comandoParticao(disco, StorageModeRules.Modo.COMUM, 100) == null) {
                    return erro(422, "disco inválido", "INVALIDO")
                }
                val conta = runCatching { StorageBackup.destinos(app) }.getOrDefault(emptyList()).firstOrNull { it.id == contaId }
                    ?: return erro(404, "conta de destino não encontrada", "DESTINO")
                rodar(app, ip, "copiar pen drive") {
                    val e = StorageMode.ler(app) ?: return@rodar "shell"
                    val comum = e.pens.firstOrNull { it.disco == disco }?.comum ?: return@rodar "pendrive sem parte comum montada"
                    if (!PainelArquivos.garantirAcesso(app)) return@rodar "sem acesso a todos os arquivos na TV"
                    StorageBackup.copiar(app, File(comum), conta) { feito, total -> progresso = feito to total }
                }
            }
            post && rota == "/compartilhado" -> {
                if (!elevada) return pin()
                val uuid = corpo?.optText("uuid", "").orEmpty().trim().takeIf { it.isNotEmpty() && it != "null" }
                if (uuid != null && !StorageModeRules.uuidSeguro(uuid)) {
                    return erro(422, "volume adotado não encontrado", "INVALIDO")
                }
                rodar(app, ip, "mover área compartilhada") {
                    val e = StorageMode.ler(app) ?: return@rodar "shell"
                    if (uuid != null && e.pens.none { it.adotadoUuid == uuid }) return@rodar "volume adotado não encontrado"
                    StorageMode.moverCompartilhado(app, uuid)
                }
            }
            else -> null
        }
    }
}
