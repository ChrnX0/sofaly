package br.paulo.tvlauncher

import android.os.Handler
import android.os.Looper
import android.os.Process
import br.paulo.tvlauncher.backup.BackupAutomatico
import br.paulo.tvlauncher.backup.BackupCompleto
import br.paulo.tvlauncher.backup.BackupConfig
import br.paulo.tvlauncher.backup.BackupNoturnoRegras
import br.paulo.tvlauncher.backup.CofreBackup
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.QrCodigo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.FilePickOnTv
import br.paulo.tvlauncher.settings.OpcaoTv
import br.paulo.tvlauncher.settings.REGISTRO_TV
import br.paulo.tvlauncher.settings.arquivosNaTv
import br.paulo.tvlauncher.settings.confirmarNaTv
import br.paulo.tvlauncher.settings.dataEHora
import br.paulo.tvlauncher.settings.foraDaTela
import br.paulo.tvlauncher.settings.gravarNaTv
import br.paulo.tvlauncher.settings.ladoDoQr
import br.paulo.tvlauncher.settings.fazendoNaTv
import br.paulo.tvlauncher.settings.listaNaTv
import br.paulo.tvlauncher.settings.mostrarQrNaTv
import br.paulo.tvlauncher.settings.pastaParaGravarNaTv
import br.paulo.tvlauncher.settings.textoNaTv

/*
 * O que do backup só existia no painel, na tela do backup (21/12/2026): chave de recuperação, cópias automáticas do dia,
 * backup completo num arquivo (pen drive ou rede) e levar tudo para uma TV nova. Porquê: quem perde o celular é quem mais
 * precisa restaurar. Como: as mesmas funções do painel. Quem chama já passou pelo PIN desta tela.
 */

/** Cria (mostra UMA vez, com QR) ou apaga a chave que abre o backup quando a senha se perde. */
internal fun BackupNoturnoActivity.chaveDeRecuperacao() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_recuperacao)
    foraDaTela({ (RecuperacaoTv.digital(app) ?: "") to RecuperacaoTv.criadaEm(app) }) { r ->
        val (digital, quando) = r ?: return@foraDaTela
        val criar = OpcaoTv(getString(if (digital.isEmpty()) R.string.tvp_recuperacao_criar else R.string.tvp_recuperacao_nova)) {
            foraDaTela({
                val codigo = RecuperacaoTv.criar(app)
                PainelArmazem.registrar(app, REGISTRO_TV, "chave de recuperação", "criada (${RecuperacaoTv.digital(app)})")   // o código nunca vai para o Registro
                codigo to QrCodigo.bitmap(codigo, ladoDoQr())
            }) { feito ->
                if (feito == null) mostrar(getString(R.string.tvp_nao_gravou))
                else mostrarQrNaTv(titulo, feito.second, feito.first + "\n\n" + getString(R.string.tvp_recuperacao_guarde))
            }
        }
        listaNaTv(titulo, listOf(criar) + if (digital.isEmpty()) emptyList() else listOf(OpcaoTv(getString(R.string.cl_apagar)) {
            confirmarNaTv(titulo, "$digital · ${dataEHora(quando)}", getString(R.string.cl_apagar)) {
                gravarNaTv(titulo) { c ->
                    RecuperacaoTv.apagar(c)
                    PainelArmazem.registrar(c, REGISTRO_TV, "chave de recuperação", "apagada")
                    null
                }
            }
        }), mensagem = if (digital.isEmpty()) null else "$digital · ${dataEHora(quando)}")
    }
}

/** As cópias que a TV faz sozinha a cada dia, sem senha e só das configurações. OK restaura e reinicia. */
internal fun BackupNoturnoActivity.copiasAutomaticas() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_copias)
    foraDaTela({ BackupAutomatico.listar(app).map { it.name to it.lastModified() } }) { lidas ->
        val copias = lidas.orEmpty()
        if (copias.isEmpty()) { mostrar(getString(R.string.tvp_copias_nenhuma)); return@foraDaTela }
        Estilo.lista(this, titulo, copias.map { (nome, quando) -> Estilo.comInfo(BackupNoturnoRegras.diaDoNome(nome), dataEHora(quando)) }) { i ->
            val nome = copias[i].first
            confirmarNaTv(titulo, dataEHora(copias[i].second), getString(R.string.tvp_restaurar), { copiasAutomaticas() }) {
                foraDaTela({
                    val texto = (BackupAutomatico.arquivo(app, nome) ?: throw java.io.FileNotFoundException(nome)).readText()
                    val n = BackupConfig.importar(app, texto)
                    PainelArmazem.registrar(app, REGISTRO_TV, "restaurar cópia automática $nome", "ok, $n chaves")
                    runOnUiThread { reiniciarDepoisDeRestaurar() }   // aqui, e não na resposta: ela não vem com a tela fechada
                    n
                }) { n -> if (n == null) mostrar(getString(R.string.tvp_nao_gravou)) }
            }
        }
    }
}

/**
 * Várias telas leem as preferências só ao abrir: o processo reinicia e o Android o sobe de novo, como no painel. Vale também
 * com a tela já fechada: os dados novos estão no disco, e o app aberto com os antigos na memória gravaria por cima deles.
 */
internal fun BackupNoturnoActivity.reiniciarDepoisDeRestaurar() {
    if (!isDestroyed) mostrar(getString(R.string.drv_restaurado))
    Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 2500)
}

/** Backup completo, trancado com uma senha digitada duas vezes, num arquivo da memória, do pen drive ou da rede. */
internal fun BackupNoturnoActivity.backupCompletoEmArquivo() {
    val titulo = getString(R.string.tvp_completo)
    caixaSenha(getString(R.string.bkn_senha_nova)) { senha ->
        if (!CofreBackup.senhaNovaValida(senha)) { mostrar(getString(R.string.bkn_senha_curta)); return@caixaSenha }
        caixaSenha(getString(R.string.bkn_senha_repetir)) { outra ->
            if (outra != senha) { mostrar(getString(R.string.bkn_senha_diferente)); return@caixaSenha }
            pastaParaGravarNaTv(titulo) { pasta ->
                val app = applicationContext
                fazendoNaTv(titulo, {
                    FilePickOnTv.gravar(app, pasta, "launcher-backup-completo.json", BackupCompleto.exportar(app, senha))
                        .also { PainelArmazem.registrar(app, REGISTRO_TV, "baixar backup completo", "ok") }
                }) { nome -> mostrar(if (nome == null) getString(R.string.tvp_nao_gravou) else getString(R.string.tvc_salvo) + "\n" + nome) }
            }
        }
    }
}

/** Restaura um backup completo guardado num arquivo (senha ou chave de recuperação, como no painel). */
internal fun BackupNoturnoActivity.restaurarDeArquivo() {
    val app = applicationContext
    arquivosNaTv(getString(R.string.tvp_completo_restaurar), setOf("json")) { itens ->
        val item = itens.firstOrNull() ?: return@arquivosNaTv
        pedirSenhaRestaurar("restaurar backup completo ${item.nome}") {
            FilePickOnTv.ler(app, item.id) { tamanho, s ->
                if (tamanho > LIMITE_ARQUIVO) throw IllegalArgumentException("arquivo grande demais")
                String(s.readBytes(), Charsets.UTF_8)
            }
        }
    }
}

/** Nenhum backup nosso chega perto disto: um filme com nome .json não pode encher a memória da TV. */
private const val LIMITE_ARQUIVO = 32L * 1024 * 1024

/** Leva tudo para a TV nova: digita-se aqui o endereço e o código que ela mostra em "Trazer de outra TV". */
fun BackupNoturnoActivity.levarParaTvNova() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_levar)
    textoNaTv(titulo, getString(R.string.tvp_levar_codigo), max = 300, endereco = true) { codigo ->
        confirmarNaTv(titulo, getString(R.string.tvp_levar_p), getString(android.R.string.ok)) {
            // O motivo volta como código da frase: a mensagem de MudarDeTv é a chave, em português, do painel.
            fazendoNaTv(titulo, {
                try {
                    MudarDeTv.enviar(app, codigo)
                    PainelArmazem.registrar(app, REGISTRO_TV, "levar para TV nova", "ok")
                    R.string.tvp_levar_ok
                } catch (e: IllegalArgumentException) {
                    PainelArmazem.registrar(app, REGISTRO_TV, "levar para TV nova", "recusado: ${e.message}")
                    motivoDaMudanca(e.message.orEmpty())
                }
            }) { frase -> mostrar(getString(frase ?: R.string.tvp_nao_gravou)) }
        }
    }
}

/** A frase da TV para cada recusa de [MudarDeTv.enviar] (dele ou da TV nova, PanelRoutes). Pura. */
internal fun motivoDaMudanca(motivo: String): Int = when {
    motivo.startsWith("código inválido") || motivo.startsWith("código errado") -> R.string.tvp_codigo_invalido
    motivo.startsWith("a TV nova não respondeu") -> R.string.tvp_levar_rede
    motivo.startsWith("a chave da TV nova") -> R.string.tvp_levar_chave
    "não está esperando" in motivo -> R.string.tvp_levar_espera
    motivo.startsWith("o código venceu") -> R.string.tvp_levar_venceu
    else -> R.string.tvp_nao_gravou   // a TV nova recebeu e recusou: o motivo inteiro fica no Registro
}
