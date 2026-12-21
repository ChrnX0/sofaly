package br.paulo.tvlauncher

import android.content.Context
import java.io.File

/**
 * Preferências lidas do disco antes de alguma tela precisar delas (09/12/2026, rodada da Depuração).
 *
 * Porquê: a 1ª leitura de cada arquivo de SharedPreferences no processo para a thread da tela até o Android terminar
 * de ler o XML numa thread própria (awaitLoadedLocked). O vigia dos testes de tela (VigiaDisco.cargaPrefs) achou 62
 * arquivos assim, espalhados pela HOME, Configurações, Alarmes, Painel rápido, player e navegador: cada um é uma
 * leitura de disco escondida no meio da abertura de uma tela, pior numa TV com memória flash lenta.
 * Para quê: a tela abre sem esperar o disco; o resto do app lê o mesmo objeto já carregado.
 * Como: depois do 1º quadro da HOME (LauncherApp.ligarDepoisDaHome, para não disputar o processador com ela), uma
 * tarefa de fundo lista `shared_prefs/` e pede cada arquivo, UM de cada vez (cada pedido do Android abre sua própria
 * thread; em fila fica uma por vez). Só o processo principal: :player e :browser leem os seus por conta própria.
 * Arquivo maior que [TETO_BYTES] fica de fora: carregado ficaria inteiro na memória mesmo que ninguém o abra hoje.
 */
object PrefsWarmup {
    const val TETO_BYTES = 256L * 1024

    /** Os nomes (sem .xml) que valem a pena, menores primeiro: os pequenos são a maioria e liberam mais telas cedo. */
    fun nomes(pasta: File?, teto: Long = TETO_BYTES): List<String> =
        pasta?.listFiles { f -> f.isFile && f.name.endsWith(".xml") && f.length() in 1..teto }.orEmpty()
            .sortedBy { it.length() }.map { it.name.removeSuffix(".xml") }

    /** Bloqueia até ler todos: chamar só fora da thread da tela (ver [aquecerNoFundo]). Devolve quantos leu. */
    fun aquecer(c: Context): Int {
        var n = 0
        for (nome in nomes(File(c.applicationInfo.dataDir, "shared_prefs"))) {
            // contains() espera a carga terminar e não copia o mapa (getAll copiaria).
            runCatching { c.getSharedPreferences(nome, Context.MODE_PRIVATE).contains("") }.onSuccess { n++ }
        }
        return n
    }

    fun aquecerNoFundo(c: Context) {
        val app = c.applicationContext
        Fundo.rodar("prefs-aquecer") { aquecer(app) }
    }
}
