# Modelo de ameaças (elevação 2.5, 17/11/2026)

Para quem mexe no código: o que defender, de quem, por onde entram, o que já protege e o que o fuzz cobre.
Atualizar quando surgir uma porta, um leitor de formato ou um poder novo.

## O que vale proteger

| Bem | Por que importa |
|---|---|
| Device Owner (`PrivilegioDO`) | Esconde apps, dá permissões, reinicia, apaga dados de outro app. Perder o controle dele = TV dominada. |
| Shell próprio (uid 2000, `GuardiaoShizuku`) | `pm`, `cmd`, `settings`: quase tudo na TV. |
| PIN do painel e cookie de sessão | Abrem o painel inteiro (e o WebDAV usa o mesmo PIN). |
| Tokens (Drive, Home Assistant, Trakt, Tailscale) | Contas da pessoa fora da TV. |
| Fotos, recados, diário, uso da TV | Privacidade da família. |
| Atualização (Releases do GitHub) | Uma APK falsa com a nossa assinatura chega em todas as TVs. |

## Quem ataca

1. **Aparelho da mesma rede** (visita no Wi-Fi, celular ou IoT comprometido): fala com as portas 8080, 8444, 15740,
   SSDP/mDNS. É o atacante mais provável.
2. **Site aberto no navegador de alguém da casa**: tenta CSRF/DNS rebinding contra o painel.
3. **Internet pelo túnel** (Tailscale Funnel, só quando ligado): MCP com OAuth, link da família, recado por link.
4. **Conteúdo de terceiros**: lista M3U, guia XMLTV, addon, feed, legenda, arquivo de vídeo, nome de arquivo do PC.
   Chega mesmo sem ninguém mal-intencionado na casa.
5. **App instalado na TV**: tenta usar os providers (Dhizuku, plugins), broadcasts ou o shell emprestado.
6. **Quem rouba a conta do GitHub**: tenta publicar uma versão.

## Portas e defesas que já existem

| Entrada | Defesa | Onde |
|---|---|---|
| Painel HTTP 8080 / HTTPS 8444 | Só LAN; Host/Origin; `X-Painel: 1` no POST; cookie HttpOnly SameSite=Strict; PIN PBKDF2 com bloqueio crescente; PIN de novo no que não volta; limites de cabeçalho (8 KB), corpo e tempo (10 s/30 s) | `PainelWeb`, `PainelHttp`, `PainelSeguranca` |
| WebDAV `/dav/` | Mesmo PIN e bloqueio; caminho relativo conferido (sem `..`); chunked com limite | `PainelDav`, `DavLogica` |
| MTP 15740 | Só LAN; "Permitir?" na TV por computador; pacote de controle até 1 MB | `MtpIp`, `MtpNaRede` |
| MCP 127.0.0.1:8091 | Só local; fora, só pelo túnel; OAuth 2.1 com PKCE; catálogo fechado de ações | `McpServidor`, `McpAutorizacao` |
| Providers Dhizuku/plugins | PIN na TV por app; `FiltroDpm`/`RegrasDono` (nunca wipe, nunca o nosso pacote); plugin preso ao certificado | `DonoEmprestado`, `PluginsTv` |
| Broadcasts adb | Protegidos por `android.permission.DUMP` | `ControleShizukuAdbReceiver` |
| Guia XMLTV | DOCTYPE desligado (sem XXE); teto de tamanho; erro no meio fica com o que leu | `Xmltv` |
| Atualização | Assinatura própria; Release só à mão na `main`, chave no Environment com aprovação; tag `v<versionCode>` | `release.yml`, `Atualizador` |
| Diário/desfazer | Segredos (PIN, senha, token) nunca entram no diário nem nos passos de desfazer | `DesfazerRegras` |

## Fuzz (o que roda em todo PR)

`FuzzLeitoresTest` (JVM, entra na suíte que roda em todo PR desde a elevação 21.1) estraga entradas boas de cada leitor
escrito à mão e exige: **ou lê, ou recusa com IOException** (no XMLTV, também XmlPullParserException), **nunca outra
exceção** e **nunca mais de 2 s**.

| Leitor | Alvo no código |
|---|---|
| HTTP do painel (cabeçalhos, Content-Length, chunked) | `PainelHttp.lerCabecalhos`, `Requisicao.lerCorpo` |
| WebDAV (PROPPATCH, LOCK, Destination, Basic, datas, chunked) | `DavLogica.*`, `DavLogica.LeitorChunked` |
| MTP / PTP-IP (ObjectInfo, lista de propriedades, pacotes) | `Mtp.lerInfoObjeto`, `Mtp.lerListaProps`, `PtpIp.ler` |
| Lista M3U | `M3u.ler`, `M3u.guiaDaLista` |
| Guia XMLTV e guia extra | `Xmltv.lerEmFluxo`, `Xmltv.lerExtraEmFluxo` |
| Feeds de podcast | entram quando o #189 (Ouvir) for mesclado |

1.500 entradas por leitor no CI (menos de 1 s). Rodada longa: `FUZZ_ITERACOES=200000 FUZZ_SEMENTE=7`.
**Achado na primeira rodada:** `&#EXTM3U;` num título do guia fazia o kxml lançar NumberFormatException, que escapava
do leitor e jogava fora o guia inteiro. Corrigido no mesmo commit (vale como arquivo com defeito).

## O que ainda não está coberto

- Parser de vídeo/legenda: é do ExoPlayer/Media3 (fuzz deles). Nosso código só escolhe a faixa.
- JSON de addons, Jellyfin, Plex, Xtream: `org.json` recusa com JSONException; falta conferir que todo ponto de
  leitura trata isso (próxima rodada do fuzz).
- Teste de invasão feito por gente de fora: ver abaixo.

## Riscos aceitos

- **Hora da TV depois de reiniciar, sem Device Owner (revisão de 02/12/2026).** A cota do tempo de tela
  (`TempoTela.refAoSubir`, em `Familia.kt`) e o esquecimento dos erros de PIN (`TentativasPin.normalizar`) contam o
  tempo com a TV desligada pela hora do sistema, até 16 h por reinício (hora para trás não conta). Sem o dono o relógio
  não fica travado (`TravaRelogio` só com Device Owner; o aviso `tela_relogio_sem_dono` nos Extras das Configurações diz isso, ao lado de hora de dormir e tempo de tela):
  uma criança que religa a TV e adianta a hora manual ganha até 16 h por reinício na cota (pode virar o dia dela). Nos
  erros de PIN o crédito da hora tem teto por sequência de erros, não por reinício: somando todos os reinícios desde o
  último erro, a hora da TV dá no máximo 16 h (`TentativasPin.Estado.credito`, zera ao errar de novo, esquecer ou
  acertar). Esquecer os erros pede então pelo menos 8 h de `elapsedRealtime` depois do último erro, com quantos
  reinícios forem (`creditoDaHoraDaTvTemTetoPorSequenciaDeErros`). Antes o teto era por reinício e só valia com espera
  ativa: com 4 erros, ou logo depois de cumprir a espera, dois reinícios com a data 16 h à frente esqueciam os erros e
  dava para chutar o PIN sem fim (umas 1700 vezes por dia, simulado). A espera ativa nunca encurta nem some por causa
  da hora: recomeça do boot com o que faltava (`reiniciosSeguidosComDataAdiantadaNaoZeramAEspera`), e enquanto ela
  corre nenhum PIN vale, nem numa caixa aberta antes de ela começar (`PinCounter.checked` devolve null sem contar).
  O que sobra: adiantar a data esquece os erros depois de 8 h de TV ligada em vez de 24 h, e cada rodada dá 5
  tentativas livres de novo. Simulado (`ataqueComReiniciosTemTeto`, 7 dias, rajadas de 1 a 20 chutes e reinícios com a
  data 16 h à frente): no máximo umas 30 tentativas por dia, contra umas 25 só esperando o bloqueio de 1 h. Custo para
  quem é honesto: o tempo ligada num boot anterior depois da última caixa de PIN aberta conta só dentro das mesmas 16 h,
  então depois de duas noites seguidas com pouco uso os erros podem ser esquecidos algumas horas mais tarde.
  Não corrigido: o player ("player_pin") e as Configurações/caixas de PIN da TV ("config_pin") têm contadores
  separados, mas conferem o mesmo PIN dos pais; somando os dois, a criança tem o dobro das tentativas (umas 60 por dia
  no pior caso). Juntar os dois mexe no rastro da Sofy e nas preferências de TVs instaladas: fica para outra revisão.
  Voltar para uma versão anterior e errar lá não estraga o contador: só esta versão grava a cópia "ultimo_v2", e
  quando ela não bate com "ultimo" o estado é lido como antigo (conservador, a espera recomeça inteira). Estado gravado
  por uma versão anterior (só a hora da TV) com o último erro mais de um dia antes é esquecido na conversão (a criança
  não cria esse formato).
  Sem essa janela, uma TV desligada da tomada toda noite atrasava a cota em horas e nunca esquecia os erros de PIN,
  com o bloqueio chegando a 1 h até para quem só errou o PIN da família. Com o dono, a hora automática travada fecha
  isso.

## Teste de invasão profissional (decisão do Paulo)

Escopo sugerido: APK (Android TV) + painel web (8080/8444) + WebDAV + MTP + MCP/túnel + providers Dhizuku/plugins,
caixa cinza (com código), 5 a 8 dias de trabalho.

Faixa de preço publicada em 2026 (não pedi orçamento):
- app móvel de uma plataforma: US$ 5.000 a 9.000 (li em bluefire-redteam.com/mobile-application-penetration-testing-pricing-cost-instant-quote/);
- app móvel em geral: US$ 7.000 a 35.000 (li em stingrai.io/blog/mobile-app-penetration-testing-cost-2026);
- app web ou API sozinho: US$ 3.000 a 18.000 (li em blog.ostorlab.co/application-penetration-test-cost-2026.html).

Com app + painel + protocolos, a faixa realista é **US$ 8.000 a 20.000** (estimativa minha a partir dessas faixas).
Alternativa mais barata e aberta: programa de recompensa por falha depois da venda (paga só o que acharem).
