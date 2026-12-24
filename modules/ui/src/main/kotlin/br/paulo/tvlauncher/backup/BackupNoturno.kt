package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ErroClaro
import br.paulo.tvlauncher.ErroMotivo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.backup.folder
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Environment
import android.os.PowerManager
import android.os.storage.StorageManager
import android.util.Log
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupNoturnoRegras
import br.paulo.tvlauncher.backup.CofreBackup
import br.paulo.tvlauncher.backup.DriveBackup
import br.paulo.tvlauncher.backup.EnsaioRestauracao
import br.paulo.tvlauncher.backup.NuvemBackup
import br.paulo.tvlauncher.observer.RegistroErros
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.Smb
import br.paulo.tvlauncher.player.ContaMidia
import br.paulo.tvlauncher.player.MidiaArmazem
import br.paulo.tvlauncher.player.MidiaContas
import br.paulo.tvlauncher.player.PlayerArmazem
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.EnumSet
import java.util.concurrent.Executors
import br.paulo.tvlauncher.BackupNoturnoReceiver
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvScreensaver

/**
 * Backup automático CIFRADO (10/11/2026, melhoria aprovada pelo dono). Toda noite, no horário escolhido (padrão 3:30)
 * e só com a TV ociosa, monta o backup completo (BackupCompleto, o mesmo do "Baixar backup completo" do painel),
 * tranca com a senha do dono (CofreBackup) e guarda:
 *  1. na memória da TV: filesDir/backups-cifrados, as [BackupNoturnoRegras.MANTER] últimas;
 *  2. opcionalmente, uma cópia extra numa pasta SMB do NAS (as contas de "Mídias na rede"), num pendrive ou no Google
 *     Drive (DriveBackup, 13/11/2026), na pasta "Sofaly-backup" (a "OneTV-backup" de antes continua lida no Drive), também com as 7 últimas. A cópia de FORA é a que sobrevive a um reset de fábrica.
 *
 * A senha: o painel pede a senha a cada download e não guarda. Aqui ela precisa ficar guardada (a TV gera o backup
 * sozinha de madrugada), então vai cifrada pelo Android Keystore (a mesma chave das contas de TV, PlayerArmazem).
 * Sem senha definida pelo dono, a opção NÃO liga: nada de senha inventada que ninguém sabe.
 *
 * Diferente do BackupAutomatico.kt (cópia diária em JSON aberto, só das configurações comuns, que continua igual).
 *
 * Agendamento: um alarme do Android (inexato, acorda a TV do standby), reagendado no boot, ao abrir o processo e
 * depois de cada execução. TV em uso na hora: tenta de novo a cada 30 min, até 4 vezes; depois desiste da noite.
 */
object BackupNoturno {
    private const val TAG = "TvLauncher.BackupNoturno"
    private const val PREFS = "backup_noturno"   // fora do BackupCompleto de propósito: guarda a senha do próprio cofre
    const val EXTRA_TENTATIVA = "tentativa"
    private val fila = Executors.newSingleThreadExecutor()   // uma execução por vez (alarme e "Fazer agora" juntos)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun pasta(ctx: Context) = File(ctx.filesDir, "backups-cifrados")

    // ---------------------------------------------------------------- configuração

    /** Ligado de verdade só com senha guardada: se a senha sumir (Keystore apagado), desliga sozinho. */
    fun ligado(ctx: Context): Boolean = prefs(ctx).getBoolean("ligado", false) && temSenha(ctx)

    /** Devolve false (e não liga) se ainda não há senha. */
    fun definirLigado(ctx: Context, sim: Boolean): Boolean {
        if (sim && !temSenha(ctx)) return false
        prefs(ctx).edit().putBoolean("ligado", sim).apply { if (sim) putLong("ligado_desde", System.currentTimeMillis()) }.apply()
        agendar(ctx)
        return true
    }

    /**
     * Horário do backup. Escolhido à mão: vale o escolhido. Senão, a noite da Sofy (SofyNight, 24/11/2026): 45 min
     * depois da hora quieta aprendida, logo após a manutenção. Sem nada aprendido a hora quieta é 4h (4h45).
     */
    fun minutoDoDia(ctx: Context): Int {
        val p = prefs(ctx)
        if (p.contains("minuto_do_dia")) return p.getInt("minuto_do_dia", BackupNoturnoRegras.PADRAO_MINUTO_DO_DIA)
        return runCatching { br.paulo.tvlauncher.observer.SofyNight.backupMinute(br.paulo.tvlauncher.observer.ObserverStore.quietStart(ctx), null) }
            .getOrDefault(BackupNoturnoRegras.PADRAO_MINUTO_DO_DIA)
    }
    fun horarioEscolhido(ctx: Context): Int? = prefs(ctx).takeIf { it.contains("minuto_do_dia") }?.getInt("minuto_do_dia", 0)
    fun definirMinutoDoDia(ctx: Context, m: Int) {
        prefs(ctx).edit().putInt("minuto_do_dia", Math.floorMod(m, 24 * 60)).apply()
        agendar(ctx)
    }

    /** "" = só na TV; "pendrive"; "drive"; "smb:<id>". Ver BackupNoturnoRegras. */
    fun destino(ctx: Context): String = prefs(ctx).getString("destino", BackupNoturnoRegras.SO_TV) ?: BackupNoturnoRegras.SO_TV
    /** [nome] = nome da pasta do NAS, guardado só para mostrar (ler as contas decifra pelo Keystore: fora da tela). */
    fun definirDestino(ctx: Context, d: String, nome: String = "") {
        prefs(ctx).edit().putString("destino", d).putString("destino_nome", nome).apply()
    }

    /** OneDrive, Dropbox e Box de "Na rede" (ideia 98): recebem a cópia na pasta Sofaly-backup. Fora da tela (Keystore). */
    fun contasNuvem(ctx: Context): List<ContaMidia> = contasNuvem(MidiaArmazem.contas(ctx))
    fun contasNuvem(todas: List<ContaMidia>): List<ContaMidia> = todas.filter { it.tipo in NuvemBackup.TIPOS }

    /** O nome que aparece para a conta da nuvem: "OneDrive · Ana". */
    fun nomeNuvem(c: ContaMidia) = "${c.servidor} · ${c.usuario}"

    /** As pastas SMB cadastradas em "Mídias na rede" (Jellyfin não serve: não recebe arquivo). */
    fun contasSmb(ctx: Context): List<ContaMidia> = contasSmb(MidiaArmazem.contas(ctx))
    fun contasSmb(todas: List<ContaMidia>): List<ContaMidia> = todas.filter { it.tipo == ContaMidia.SMB }

    fun temSenha(ctx: Context): Boolean = prefs(ctx).contains("senha_dados")

    /** Guarda a senha cifrada pelo Keystore. False se a senha é fraca (CofreBackup.senhaValida) ou o Keystore falhou. */
    fun definirSenha(ctx: Context, senha: String): Boolean {
        if (!CofreBackup.senhaValida(senha)) return false
        return try {
            val (dados, iv) = PlayerArmazem.cifrar(senha)
            prefs(ctx).edit().putString("senha_dados", dados).putString("senha_iv", iv).commit()
        } catch (e: Exception) { Log.w(TAG, "não consegui cifrar a senha: ${e.javaClass.simpleName}"); false }
    }

    /** A senha em claro, só para trancar o backup. Null sem senha ou se o Keystore perdeu a chave. Nunca vai para o log. */
    /** Só para a troca de pacote (PackageMigration): a senha aberta vai ao app novo, que tranca com o Keystore dele. */
    internal fun senhaParaMigracao(ctx: Context): String? = senha(ctx)

    private fun senha(ctx: Context): String? = lerSenha(ctx).first

    /** A senha aberta e, se não abriu, o erro do Keystore (null nos dois = não há senha guardada inteira). */
    private fun lerSenha(ctx: Context): Pair<String?, Throwable?> {
        val p = prefs(ctx)
        val dados = p.getString("senha_dados", null) ?: return null to null
        val iv = p.getString("senha_iv", null) ?: return null to null
        return try { PlayerArmazem.decifrar(dados, iv) to null } catch (e: Exception) { null to e }
    }

    /** Última execução, para a tela: "10/11 03:30 · ok: TV + NAS" ou o erro. Vazio = nunca rodou. */
    fun ultimo(ctx: Context): String = prefs(ctx).getString("ultimo_texto", "") ?: ""
    private fun ultimoOk(ctx: Context): Long = prefs(ctx).getLong("ultimo_ok_em", 0L)
    /** Elevação 2.3: para o "backup não roda há 2 dias". */
    fun ultimoOkEm(ctx: Context): Long = ultimoOk(ctx)
    fun ligadoDesde(ctx: Context): Long = prefs(ctx).getLong("ligado_desde", 0L)

    /** As cópias guardadas na TV, da mais nova para a mais velha. */
    fun listar(ctx: Context): List<File> =
        pasta(ctx).listFiles { f -> BackupNoturnoRegras.nomeValido(f.name) }?.sortedByDescending { it.name } ?: emptyList()

    /**
     * Uma cópia guardada na TV pelo nome ("sofaly-backup-20261201.json"), para baixar ou restaurar (tela da TV e painel).
     * Só um nome nosso, dentro da pasta, e que existe: o nome vem do painel, então nada de "../" nem outro arquivo.
     */
    fun localCopy(ctx: Context, nome: String): File? = localCopy(pasta(ctx), nome)
    fun localCopy(dir: File, nome: String): File? =
        File(dir, nome).takeIf { BackupNoturnoRegras.nomeValido(nome) && it.isFile }

    // ---------------------------------------------------------------- agendar

    private fun pendente(ctx: Context, tentativa: Int) = PendingIntent.getBroadcast(
        ctx, 7, Intent(ctx, BackupNoturnoReceiver::class.java).putExtra(EXTRA_TENTATIVA, tentativa),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * Agenda a próxima noite (ou cancela, se desligado). Barato: pode chamar no boot e ao abrir o processo.
     * Um adiamento ainda no futuro (TV em uso, guardado nas prefs) é respeitado: o alarme é um só (mesmo PendingIntent)
     * e, sem isso, um processo novo de madrugada (atualização, REINICIAR) trocava o adiamento pela noite seguinte.
     */
    fun agendar(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val p = prefs(app)
        if (!ligado(app)) { am.cancel(pendente(app, 0)); limparAdiamento(app); return }
        val agora = System.currentTimeMillis()
        val pendenteEm = p.getLong("adiado_para", 0L)
        if (BackupNoturnoRegras.adiamentoValido(pendenteEm, agora)) {
            armar(am, app, pendenteEm, p.getInt("adiado_tentativa", 1)); return
        }
        // Alarme armado que passou e não rodou (ver alarmePerdido): roda daqui a pouco, pela mesma regra do ócio.
        if (BackupNoturnoRegras.alarmePerdido(p.getLong("armado_para", 0L), p.getLong("ultimo_alarme_em", 0L),
                p.getLong("ligado_desde", 0L), agora)) {
            // Não regrava "armado_para": se o app reiniciar de novo antes, continua contando como perdido.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, agora + 5 * 60_000L, pendente(app, 0))
            val perdido = p.getLong("armado_para", 0L)
            if (p.getLong("perdido_anotado", 0L) != perdido) {   // uma linha por horário perdido, não uma por abertura
                p.edit().putLong("perdido_anotado", perdido).apply()
                val quando = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(perdido))
                Log.i(TAG, "o backup de $quando não rodou: remarcado")
                br.paulo.tvlauncher.observer.ObserverStore.logShadow(app, "backup_rescheduled", "o backup de $quando não rodou: remarcado para daqui a pouco")
            }
            return
        }
        val quando = BackupNoturnoRegras.quandoAgendar(agora, minutoDoDia(app), ultimoOk(app), p.getLong("ligado_desde", 0L),
            ultimoAlarme = p.getLong("ultimo_alarme_em", 0L))
        armar(am, app, quando, 0)
    }

    private fun limparAdiamento(ctx: Context) =
        prefs(ctx).edit().remove("adiado_para").remove("adiado_tentativa").remove("armado_para").apply()

    private fun armar(am: AlarmManager, ctx: Context, quando: Long, tentativa: Int) {
        // Inexato de propósito (não precisa ser às 3:30 em ponto) e "AllowWhileIdle": acorda a TV do standby.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pendente(ctx, tentativa))
        prefs(ctx).edit().putLong("armado_para", quando).apply()
        Log.i(TAG, "próximo backup noturno em ${(quando - System.currentTimeMillis()) / 60_000} min (tentativa $tentativa)")
    }

    // ---------------------------------------------------------------- rodar

    /** Chamado pelo alarme: confere o ócio, roda e agenda a próxima. [fim] roda no final (libera o goAsync). */
    fun peloAlarme(ctx: Context, tentativa: Int, fim: () -> Unit) {
        val app = ctx.applicationContext
        fila.execute {
            try {
                // Este alarme já disparou: o adiamento guardado (se era ele) acabou; e marca a hora, para o "atrasado"
                // não adiantar de novo hoje (BackupNoturnoRegras.quandoAgendar).
                prefs(app).edit().remove("adiado_para").remove("adiado_tentativa")
                    .putLong("ultimo_alarme_em", System.currentTimeMillis()).apply()
                if (!ligado(app)) return@execute
                // Juiz de conflitos (Sofy, ideia 4): o despertador tocando ou perto conta como "TV em uso" (espera 30 min).
                val juiz = runCatching { br.paulo.tvlauncher.observer.SofyJudgeTv.mayRun(app, br.paulo.tvlauncher.observer.SofyJudge.Task.BACKUP).go }.getOrDefault(true)
                if (!tvOciosa(app) || !juiz) {
                    val de = BackupNoturnoRegras.proximaTentativa(System.currentTimeMillis(), tentativa)
                    if (de != null) {
                        prefs(app).edit().putLong("adiado_para", de).putInt("adiado_tentativa", tentativa + 1).commit()
                        app.getSystemService(AlarmManager::class.java)?.let { armar(it, app, de, tentativa + 1) }
                        Log.i(TAG, "TV em uso: backup adiado 30 min")
                    } else {
                        registrar(app, false, app.getString(R.string.bn_em_uso), BackupNoturnoRegras.motivoBus("em_uso"))
                        agendar(app)
                    }
                    return@execute
                }
                executar(app)
                agendar(app)
            } catch (e: Throwable) {
                Log.w(TAG, "backup noturno falhou: ${e.safeSummary()}")
                runCatching { agendar(app) }
            } finally { fim() }
        }
    }

    /** Linha "Fazer agora" da tela: roda já, sem esperar o ócio (quem apertou está ali). [fim] recebe o resultado. */
    fun fazerAgora(ctx: Context, fim: (String) -> Unit) {
        val app = ctx.applicationContext
        fila.execute {
            val r = try { executar(app) } catch (e: Throwable) { app.getString(R.string.bn_montar, ErroClaro.texto(app, e)) }
            limparAdiamento(app)   // já fez agora: um adiamento desta noite não precisa rodar de novo
            runCatching { agendar(app) }
            fim(r)
        }
    }

    /** Monta, tranca e guarda. Devolve o texto do resultado (o mesmo que vai para o registro do painel). */
    private fun executar(app: Context): String {
        val lida = lerSenha(app)
        val senha = lida.first ?: run {
            if (temSenha(app)) {
                val erro = lida.second
                // Chave perdida de fato: apaga e desliga, em vez de falhar toda noite com "ligado" na tela; o dono define a
                // senha de novo. Falha passageira do Keystore: só pula esta noite (a senha e o "ligado" ficam) e registra.
                if (BackupNoturnoRegras.apagarSenhaGuardada(erro)) {
                    prefs(app).edit().remove("senha_dados").remove("senha_iv").putBoolean("ligado", false).commit()
                    return registrar(app, false, app.getString(R.string.bn_keystore), BackupNoturnoRegras.motivoBus("keystore"))
                }
                val e = erro ?: IllegalStateException("keystore")
                Log.w(TAG, "o Keystore não abriu a senha agora (${e.javaClass.simpleName}); backup desta noite pulado, senha mantida")
                RegistroErros.gravar(app, "backup-noturno", e)
                return registrar(app, false, app.getString(R.string.bn_montar, ErroClaro.texto(app, e)), BackupNoturnoRegras.motivoBus("keystore_passageiro", erro = e))
            }
            return registrar(app, false, app.getString(R.string.bn_sem_senha), BackupNoturnoRegras.motivoBus("sem_senha"))
        }
        val agora = System.currentTimeMillis()
        val nome = BackupNoturnoRegras.nomeDoDia(agora)
        val bytes = try {
            BackupCompleto.exportar(app, senha).toByteArray(Charsets.UTF_8)
        } catch (e: Exception) {
            RegistroErros.gravar(app, "backup-noturno", e)   // aparece no Diagnóstico
            return registrar(app, false, app.getString(R.string.bn_montar, ErroClaro.texto(app, e)), BackupNoturnoRegras.motivoBus("montar", erro = e))
        }
        // 1. Na TV (sempre). Temporário + renomear: queda de energia no meio não deixa arquivo pela metade com nome válido.
        try {
            gravarLocal(pasta(app), nome, bytes)
        } catch (e: Exception) {
            RegistroErros.gravar(app, "backup-noturno", e)
            return registrar(app, false, app.getString(R.string.bn_gravar, ErroClaro.texto(app, e)), BackupNoturnoRegras.motivoBus("gravar", erro = e))
        }
        // 1b. Ensaio da restauração (ideia 64): relê o arquivo DO DISCO, abre com a senha e confere se a restauração o
        // aceitaria, sem aplicar nada. Cópia que não abre não vai para fora (seria só mais uma cópia estragada).
        val ensaio = try {
            EnsaioRestauracao.ensaiar(File(pasta(app), nome).readText(Charsets.UTF_8), senha, app.packageName,
                BackupCompleto.LIMITE_BYTES, BackupCompleto::caminhoPermitido)
        } catch (e: Exception) { EnsaioRestauracao.Resultado(false, br.paulo.tvlauncher.ErroClaro.texto(app, e)) }
        if (!ensaio.ok) {
            RegistroErros.gravar(app, "backup-noturno", IllegalStateException("ensaio: ${ensaio.motivo}"))
            return registrar(app, false, app.getString(R.string.l51_ensaio_falhou, ensaio.motivo), BackupNoturnoRegras.motivoBus("ensaio", motivo = ensaio.motivo))
        }
        // 2. A cópia extra, se escolhida. Falhar aqui não apaga a da TV: o resultado diz "parcial".
        val destino = destino(app)
        val extra: String? = try {
            when {
                destino == BackupNoturnoRegras.PENDRIVE -> enviarPendrive(app, nome, bytes)
                destino == BackupNoturnoRegras.DRIVE -> { DriveBackup.enviar(app, nome, bytes); "Google Drive" }
                BackupNoturnoRegras.idSmb(destino) != null -> {
                    val conta = contasSmb(app).firstOrNull { it.id == BackupNoturnoRegras.idSmb(destino) }
                        ?: throw ErroMotivo.SemDestino("a pasta do NAS foi apagada")
                    enviarSmb(conta, nome, bytes); "NAS (${conta.nome})"
                }
                BackupNoturnoRegras.idNuvem(destino) != null -> {
                    val conta = contasNuvem(app).firstOrNull { it.id == BackupNoturnoRegras.idNuvem(destino) }
                        ?: throw ErroMotivo.SemDestino("a conta da nuvem foi apagada")
                    NuvemBackup.enviar(conta, nome, bytes); nomeNuvem(conta)
                }
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "cópia extra falhou: ${e.javaClass.simpleName}")
            prefs(app).edit().putLong("ultimo_ok_em", agora).apply()   // a da TV valeu: não conta como "atrasado"
            return registrar(app, false, app.getString(R.string.bn_parcial, rotuloDestino(app, destino), ErroClaro.texto(app, e)), BackupNoturnoRegras.motivoBus("parcial", destino, e))
        }
        return registrar(app, true, "ok: TV" + (extra?.let { " + $it" } ?: "") + " (${bytes.size / 1024} KB, " +
            app.getString(R.string.l51_ensaio_ok) + ")")
    }

    /** Guarda o resultado para a tela e põe no registro do painel (aba Registro), como as ações de lá. */
    private fun registrar(app: Context, ok: Boolean, texto: String, motivo: String = ""): String {
        val agora = System.currentTimeMillis()
        val quando = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date(agora))
        prefs(app).edit().putString("ultimo_texto", "$quando · $texto").apply { if (ok) putLong("ultimo_ok_em", agora) }.apply()
        runCatching { PainelArmazem.registrar(app, "TV", "backup noturno", texto) }
        // O texto pode ter o nome da pasta do NAS (dado da casa): no barramento vai só o código de [motivo] (#1910).
        br.paulo.tvlauncher.observer.SofyBusTv.emit(app, br.paulo.tvlauncher.observer.SofyBus.Source.BACKUP, "night_backup", ok, motivo)
        if (ok) Log.i(TAG, texto) else Log.w(TAG, texto)
        return texto
    }

    /**
     * Escreve e só volta com os bytes no disco (fsync). Sem isto a troca do .tmp pelo definitivo pode chegar ao disco
     * antes do conteúdo: a luz cai logo depois e sobra um arquivo de 0 byte com o nome certo (já visto no backup diário,
     * ver BackupAutomatico).
     */
    fun escreverNoDisco(f: File, bytes: ByteArray) = java.io.FileOutputStream(f).use { it.write(bytes); it.fd.sync() }

    /**
     * Grava a cópia [nome] em [dir] e deixa só as 7 mais novas.
     * Porquê: disco cheio, pendrive tirado no meio ou luz que cai deixavam um "<nome>.tmp" que nada limpava (nem a
     * rotação, nem a manutenção), e com 7 cópias velhas e o disco cheio nenhuma cópia nova entrava nunca mais.
     * Como: apaga restos ".tmp" de queda anterior; escreve no .tmp; se a escrita falha, apaga o .tmp (a cópia do dia
     * que já existia fica) e, no erro de disco, libera a cópia mais velha (sempre sobrando outra) e tenta mais uma vez;
     * troca pelo destino com renameTo direto e só apaga o antigo se o sistema não substituir.
     * [escrever] só existe para o teste simular disco cheio.
     */
    fun gravarLocal(dir: File, nome: String, bytes: ByteArray, escrever: (File, ByteArray) -> Unit = ::escreverNoDisco) {
        if (!dir.isDirectory && !dir.mkdirs()) throw ErroMotivo.SemDestino("não criei a pasta ${dir.name}")
        dir.list()?.filter { it.endsWith(".tmp") && BackupNoturnoRegras.nomeValido(it.removeSuffix(".tmp")) }
            ?.forEach { File(dir, it).delete() }
        val tmp = File(dir, "$nome.tmp")
        try {
            try { escrever(tmp, bytes) } catch (e: java.io.IOException) {
                tmp.delete()
                // Sem espaço: a mais velha sai, mas nunca a última outra cópia (sem ela não há como voltar atrás).
                val outras = (dir.list()?.toList() ?: emptyList()).filter { BackupNoturnoRegras.nomeValido(it) && it != nome }.sorted()
                if (outras.size < 2) throw e
                File(dir, outras.first()).delete()
                escrever(tmp, bytes)
            }
            val destino = File(dir, nome)
            if (!tmp.renameTo(destino)) {
                // Alguns sistemas de arquivos não substituem: só então tira o do mesmo dia ("Fazer agora" 2ª vez).
                if (destino.exists()) destino.delete()
                if (!tmp.renameTo(destino)) throw java.io.IOException("não renomeei $nome")
            }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        for (velho in BackupNoturnoRegras.quaisApagar(dir.list()?.toList() ?: emptyList())) File(dir, velho).delete()
    }

    // ---------------------------------------------------------------- destinos de fora

    /**
     * Pendrive: o 1º volume removível montado.
     * Porquê: na Play o app não declara MANAGE_EXTERNAL_STORAGE (o Android 11+ não deixa gravar na raiz do pendrive sem ele).
     * Para quê: a cópia no pendrive funcionar nas duas versões, sem tirar a função da Play.
     * Como: com o acesso a todos os arquivos (versão do site, concedido pelo shell próprio, ver PainelArquivos) grava em
     * <pendrive>/Sofaly-backup; sem ele grava na pasta do próprio app no pendrive (Android/data/<pacote>/files/Sofaly-backup),
     * onde o Android deixa gravar sem permissão nenhuma. Devolve o rótulo para o registro ("pendrive" ou "pendrive (pasta do app)").
     */
    private fun enviarPendrive(app: Context, nome: String, bytes: ByteArray): String {
        val raiz = pastaPendrive(app) ?: throw ErroMotivo.SemDestino("nenhum pendrive conectado")   // < Android 11 = null
        val acessoTotal = android.os.Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
        if (acessoTotal) {
            gravarLocal(File(raiz, BackupNoturnoRegras.PASTA_EXTERNA), nome, bytes)
            return "pendrive"
        }
        val dono = pastaDoAppNoPendrive(app, raiz) ?: throw ErroMotivo.SemDestino("o Android não abriu a pasta do app no pendrive")
        gravarLocal(File(dono, BackupNoturnoRegras.PASTA_EXTERNA), nome, bytes)
        return "pendrive (pasta do app)"
    }

    /** A pasta do próprio app dentro do volume [raiz] (Android/data/<pacote>/files); null se o Android não a criou. */
    fun pastaDoAppNoPendrive(app: Context, raiz: File): File? {
        val prefixo = raiz.path.trimEnd('/') + "/"
        return app.getExternalFilesDirs(null).filterNotNull().firstOrNull { it.path.startsWith(prefixo) }
    }

    fun pastaPendrive(app: Context): File? {
        val sm = app.getSystemService(StorageManager::class.java) ?: return null
        // folder (StorageVolumeCompat): também no Android 10, onde directory não existe.
        return sm.storageVolumes.firstOrNull { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }?.folder
    }

    /** NAS: grava em <pasta da conta>/Sofaly-backup com nome temporário, renomeia e apaga as cópias além das 7. */
    private fun enviarSmb(conta: ContaMidia, nome: String, bytes: ByteArray) {
        Smb.abrir(conta).use { a ->
            val base = MidiaContas.juntar(Smb.inicio(conta), BackupNoturnoRegras.PASTA_EXTERNA)
            // Cria cada nível que faltar (a subpasta da conta pode ser "Backups/TV").
            var caminho = ""
            for (parte in base.split('/')) {
                caminho = MidiaContas.juntar(caminho, parte)
                val win = caminho.replace('/', '\\')
                if (!a.pasta.folderExists(win)) a.pasta.mkdir(win)
            }
            val dir = base.replace('/', '\\')
            a.pasta.openFile("$dir\\$nome.tmp", EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null,
                SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { f ->
                f.write(bytes, 0L)
                f.rename("$dir\\$nome", true)   // true = substitui a do mesmo dia
            }
            val nomes = a.pasta.list(dir).map { it.fileName }
            for (velho in BackupNoturnoRegras.quaisApagar(nomes)) runCatching { a.pasta.rm("$dir\\$velho") }
        }
    }

    // ---------------------------------------------------------------- ócio e textos

    /**
     * Tela apagada, protetor na frente, ou (tela acesa) nada tocando e ninguém mexeu no controle há 30 min. O "nada
     * tocando" é o AudioManager.isMusicActive: filme ou série tocando não aperta tecla, e não pode virar "ociosa".
     */
    private fun tvOciosa(app: Context): Boolean {
        val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive == true
        val tocando = runCatching { app.getSystemService(AudioManager::class.java)?.isMusicActive == true }.getOrDefault(true)
        return BackupNoturnoRegras.tvOciosa(acesa, protetorNaTela(app), Rotinas.minutosSemTecla(),
            TvAccessibility.on, tocando)
    }

    /** O nosso protetor (um DreamService) roda no nosso processo enquanto aparece (mesma conta de Rotinas). */
    @Suppress("DEPRECATION")
    private fun protetorNaTela(app: Context): Boolean = try {
        app.getSystemService(android.app.ActivityManager::class.java)?.getRunningServices(50)
            ?.any { it.service.className == TvScreensaver.CLASS_NAME } == true
    } catch (e: Exception) { false }

    fun rotuloDestino(ctx: Context, d: String): String = when {
        d == BackupNoturnoRegras.PENDRIVE -> ctx.getString(R.string.bkn_destino_pendrive)
        d == BackupNoturnoRegras.DRIVE -> ctx.getString(R.string.drv_destino)
        BackupNoturnoRegras.idNuvem(d) != null -> prefs(ctx).getString("destino_nome", null)?.ifEmpty { null } ?: "?"
        BackupNoturnoRegras.idSmb(d) != null ->
            ctx.getString(R.string.bkn_destino_nas, prefs(ctx).getString("destino_nome", null)?.ifEmpty { null } ?: "?")
        else -> ctx.getString(R.string.bkn_destino_tv)
    }

    /** Resumo da linha nas Configurações: "desligado" ou "ligado · 03:30 · NAS (Casa)". */
    fun resumo(ctx: Context): String =
        if (!ligado(ctx)) ctx.getString(if (temSenha(ctx)) R.string.bkn_desligado else R.string.bkn_sem_senha)
        else ctx.getString(R.string.bkn_ligado) + " · " + TimeText.minuteOfDay(minutoDoDia(ctx)) + " · " + rotuloDestino(ctx, destino(ctx))
}
