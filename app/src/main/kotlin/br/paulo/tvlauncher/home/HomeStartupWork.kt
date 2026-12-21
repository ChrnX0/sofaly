package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.BoasVindasActivity
import br.paulo.tvlauncher.Config
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.LauncherApp
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.VindoDoProjectivyActivity
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.network.AcordarComLg
import br.paulo.tvlauncher.network.HistoricoRede
import br.paulo.tvlauncher.observer.AfterFirstFrame
import br.paulo.tvlauncher.observer.ColdOpenDefer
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
    // Rede e vigias não desenham nada: sobem depois do 1º quadro da HOME (teto ADIAR_MS), para as threads deles (porta 8080,
    // certificado, UPnP, relay) não disputarem CPU com o desenho da abertura (09/12/2026). Contexto da aplicação: o bloco
    // pode rodar depois de um recreate, e todos são idempotentes (a HOME nova chama de novo e nada muda).
    val app = applicationContext
    AfterFirstFrame.run(LauncherApp.ADIAR_MS) {
        // E fora da thread da tela (11/12/2026): cada um é uma chamada ao sistema (porta, receiver, aviso de rede/som), e
        // no reboot da v496019 elas somadas seguraram a tela logo depois do 1º quadro, na hora da 1ª fala da leitura do
        // foco. Todos são @Synchronized ou idempotentes por conta própria.
        Fundo.rodar("home-servicos") {
            PainelWeb.ajustar(app)   // painel no navegador: só abre a porta se estiver ligado e com PIN (ver PainelWeb.kt)
            br.paulo.tvlauncher.relay.RelayTv.ajustar(app)   // relay: escuta os comandos de fora de casa (só com celular pareado)
            HistoricoRede.iniciar(app)   // histórico de rede (ver HistoricoRede.kt); idempotente
            AutoDesligar.iniciar(app)   // desligar sozinha depois de X min sem controle (ver AutoDesligar.kt)
            AcordarComLg.iniciar(app)   // LG ligou pelo controle dela na entrada do Chromecast: acorda o Chromecast
        }
    }
    // Shell próprio: liga o vigia (Wi-Fi, 10 min) e roda a autocura se faltar alguma permissão (GuardiaoShizuku). Espera o
    // 1º quadro da HOME na abertura a frio (ColdOpenDefer): a autocura conecta ao adb (TLS) e disputava a CPU com o desenho.
    ColdOpenDefer.later(LauncherApp.ADIAR_MS) {
        if (Config.SHELL_PROPRIO_DIAG) ShellProprio.diagnosticar(app)   // MARCO 1 do shell proprio: loga chave + porta adb (ver ShellProprio.kt)
        GuardiaoShizuku.vigiar(app)
        GuardiaoShizuku.garantir(app, "launcher abriu")
    }
    BoasVindasActivity.talvezMostrar(this)   // 1ª abertura sem Device Owner: assistente (nunca na TV com DO)
    VindoDoProjectivyActivity.talvezMostrar(this)   // Projectivy no aparelho: migração guiada, uma vez
}
