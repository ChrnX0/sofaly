package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.BoasVindasActivity
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.VindoDoProjectivyActivity
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.network.AcordarComLg
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.privilege.GuardiaoShizuku
import br.paulo.tvlauncher.privilege.Privilegio
import br.paulo.tvlauncher.privilege.PrivilegioDO
import br.paulo.tvlauncher.privilege.ShellProprio

/*
 * Os serviços que a HOME liga ao ser criada (refatoração G, 08/12/2026): saíram do fim do onCreate da MainActivity, mesma
 * ordem, mesmo ponto (depois da tela montada e do fundo da janela, antes da última marca do StartupTrace).
 */

/** Acessibilidade, depuração sem fio, Device Owner, painel, relay, vigias, shell próprio e os assistentes de 1ª abertura. */
internal fun MainActivity.servicosAoAbrir() {
    Privilegio.religarAcessibilidade(this)   // religa o serviço de teclas do controle se o Android o desligou
    Privilegio.vigiarDepuracaoSemFio(this)   // religa a Depuração sem fio sempre que o Android a desligar
    PrivilegioDO.aplicar(this)   // Device Owner: fixa o nosso protetor e oculta apps substituidos (ver PrivilegioDO.kt)
    PainelWeb.ajustar(this)   // painel no navegador: só abre a porta se estiver ligado e com PIN (ver PainelWeb.kt)
    br.paulo.tvlauncher.relay.RelayTv.ajustar(this)   // relay: escuta os comandos de fora de casa (só com celular pareado)
    HistoricoRede.iniciar(this)   // histórico de rede (ver HistoricoRede.kt); idempotente
    AutoDesligar.iniciar(this)   // desligar sozinha depois de X min sem controle (ver AutoDesligar.kt)
    AcordarComLg.iniciar(this)   // LG ligou pelo controle dela na entrada do Chromecast: acorda o Chromecast
    if (Config.SHELL_PROPRIO_DIAG) ShellProprio.diagnosticar(this)   // MARCO 1 do shell proprio: loga chave + porta adb (ver ShellProprio.kt)
    // Shell próprio: liga o vigia (Wi-Fi, 10 min) e roda a autocura se faltar alguma permissão (GuardiaoShizuku).
    GuardiaoShizuku.vigiar(this)
    GuardiaoShizuku.garantir(this, "launcher abriu")
    BoasVindasActivity.talvezMostrar(this)   // 1ª abertura sem Device Owner: assistente (nunca na TV com DO)
    VindoDoProjectivyActivity.talvezMostrar(this)   // Projectivy no aparelho: migração guiada, uma vez
}
