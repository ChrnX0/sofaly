package br.paulo.tvlauncher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import br.paulo.tvlauncher.resources.R

/**
 * Aviso proeminente do "acesso a todos os arquivos" (08/12/2026, só na versão da Play). A permissão MANAGE_EXTERNAL_STORAGE
 * fica declarada na Play (gerenciador de arquivos, backup e restauração); quem concede é a pessoa, na tela do Android, e
 * não o shell (nada de appops para contornar). Antes de abrir essa tela, este aviso diz o que o app faz com o acesso, com
 * ação afirmativa. "Concordo" abre a tela do sistema na linha do nosso app; "Agora não" fecha. O foco começa em "Agora
 * não": ninguém concorda sem querer. Molde: AcessibilidadeAvisoActivity.
 *
 * Verificado na Sala (08/12/2026): o Google TV tem a tela POR APP (com.android.tv.settings/.device.apps.specialaccess.
 * AllFilesAccessActivity, ação MANAGE_APP_ALL_FILES_ACCESS_PERMISSION + package:); a geral (MANAGE_ALL_FILES_ACCESS_PERMISSION) não existe lá.
 */
class ArquivosAvisoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val concordo = Estilo.botao(this, getString(R.string.acc_aviso_sim)).apply {
            setOnClickListener { abrirTelaDoSistema(); finish() }
        }
        val agoraNao = Estilo.botao(this, getString(R.string.acc_aviso_nao)).apply { setOnClickListener { finish() } }
        setContentView(Estilo.dialogo(this, null, getString(R.string.arq_aviso_titulo),
            getString(R.string.arq_aviso_texto) + "\n\n" + getString(R.string.arq_aviso_onde),
            listOf(agoraNao, concordo), larguraDp = 720))
        agoraNao.requestFocus()
    }

    /** A tela do app primeiro; se a TV só tiver a geral, ela; se nenhuma abrir, fecha sem erro (o aviso já disse o caminho). */
    private fun abrirTelaDoSistema() {
        val porApp = Intent(ACAO_POR_APP, Uri.parse("package:$packageName"))
        val geral = Intent(ACAO_GERAL)
        for (i in listOf(porApp, geral)) {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { /* sem app para esse tipo: cai no próximo jeito de abrir */ }
        }
    }

    companion object {
        // Texto das ações (Settings.ACTION_MANAGE_*_ALL_FILES_ACCESS_PERMISSION, API 30): literais, porque o aviso só abre no 11+.
        const val ACAO_POR_APP = "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION"
        const val ACAO_GERAL = "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"
    }
}
