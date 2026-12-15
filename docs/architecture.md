# Arquitetura do Sofaly (mapa do app inteiro)

Mapa feito em 03/12/2026 sobre a `main` (commit `15517ac`), pela regra da inteligência global do projeto: cada parte
tem um **porquê** (o problema da casa que ela resolve), um **para quê** (o que entrega e a quem), um **como** (os
arquivos que fazem) e as **ligações** (de quem depende e quem usa os dados dela). Quando for mexer numa área, comece
pela linha dela aqui; quando criar uma área nova, acrescente a linha no mesmo PR.

Os números (arquivos, linhas, ligações) saíram de varredura do código, não de leitura linha a linha. "Ligações" conta
quantos arquivos de uma área citam nomes de outra (import ou nome de classe único). É uma medida aproximada: serve para
ver o tamanho de cada dependência, não para provar que um chamador existe. Para isso, `git grep`.

## 1. As partes que a pessoa vê

```mermaid
flowchart LR
  subgraph Casa
    TV["App da TV<br/>tv.sofaly.launcher"]
    Painel["Painel web<br/>(no navegador, servido pela TV)"]
    Cel["App do celular<br/>tv.sofaly.phone"]
    Plug["Plugins de terceiros<br/>(Extras, exemplos em publico/)"]
  end
  subgraph Nuvem
    Api["api.sofaly.tv<br/>(Cloudflare Worker)"]
    Site["sofaly.tv<br/>(site estático)"]
    Fontes["Fontes de fora<br/>(MET Norway, TMDB, Podcast Index...)"]
  end
  Claude["Claude e outras IAs<br/>(MCP)"]
  Painel -- "HTTP 8080 / HTTPS 8444" --> TV
  Cel -- "API do painel + relay" --> TV
  Cel -- "caixa postal cifrada" --> Api
  TV -- "clima, comunidade da Sofy, relatos, partes" --> Api
  TV --> Fontes
  Claude -- "túnel Tailscale (Funnel :443) → 127.0.0.1:8091" --> TV
  Plug -- "ContentProvider (cartões, fundos, botões)" --> TV
  Site -. "links do app (planos, ajuda)" .- TV
```

| Superfície | Porquê / para quê | Onde mora | Fala com |
|---|---|---|---|
| **Tela inicial (HOME)** | Abrir o que se quer em 1-2 cliques, com a casa à vista (hora, clima, continuar, recados). | `app/` (`MainActivity` e `Home*.kt`), `modules/ui/.../home/`, `modules/system/.../home/` | Quase tudo: player, clima, perfis, ilha, descanso, Sofy |
| **Telas do app** (Filmes, Séries, TV ao vivo, Ouvir, Jogos, Clima, Configurações, Navegador...) | Cada função da TV com a mesma cara e o mesmo controle remoto. | `modules/ui/` (raiz e subpacotes) | As áreas da seção 4 |
| **Descanso** (home que adormece) | Quando ninguém mexe, a TV vira um quadro calmo (foto, hora, clima, "Tocando agora") até desligar, sem gastar a tela. | `modules/ui/.../screensaver/` (`SleepingHome`, `SleepingClock`, `SleepingIslandLayout`), `app/.../home/HomeDimmer.kt` + `HomeDimScene.kt`, `core/.../home/HomeDimRule.kt` | Clima salvo, ilha, fotos, vídeos, música tocando |
| **Painel web** | Mexer na TV pelo celular ou PC sem instalar nada (apps, arquivos, controle, backup, família). | Servidor: `modules/ui/.../panel/` (`PainelWeb`, `PanelRoutes`) e `modules/system/.../panel/` (HTTP, segurança, MTP, WebDAV). Página: `app/src/main/assets/painel/` (JS puro, 26 línguas) | Quase todas as áreas, pelas rotas |
| **App do celular** | Controle, teclado, "Compartilhar para a TV", câmera/microfone do celular na TV, painel dentro do app. | `celular/` (20 arquivos, sem depender dos módulos da TV) | Painel da TV (8080/8444) e `api.sofaly.tv` (relay) |
| **MCP** (Claude na TV) | Uma IA de fora vê e opera a TV por um catálogo fechado de ações, com login. | `modules/ui/.../mcp/` (servidor, ferramentas), `modules/system/.../mcp/` (protocolo, OAuth, catálogo `ComandosIa`), `tunel/main.go` | Painel, rede, player, família, alarmes |
| **Servidor** `api.sofaly.tv` | O que a TV não faz sozinha: clima de consenso, caixa postal entre casas, comunidade da Sofy, relatos, bot dos testadores. | `server/api/` (Cloudflare Worker + Durable Objects) | App da TV, celular, Telegram |
| **Site** `sofaly.tv` | Apresentar o produto, planos, ajuda; é para onde o app manda a pessoa. | Fonte `website/` (gerador `build.py`), saída `site/` | Nenhuma chamada do app; só links |
| **Plugins** | Outros apps põem cartões, fundos, botões e widgets na HOME, sem nós termos de escrever cada um. | Contratos em `core/.../screensaver/` (`PluginCartao`, `WallpaperPluginContract`, `PluginTile`, `PluginWidget`); app `extras/`; exemplos em `publico/` | HOME, descanso, painel rápido |

## 2. Processos, portas e serviços em pé

| O quê | Onde | Porquê |
|---|---|---|
| Processo principal | HOME, painel, MCP, Sofy, serviços | Tudo o que precisa estar sempre vivo |
| `:player` (15 componentes) | Player de TV, filmes, séries, gravação | Um vídeo que trava não derruba a HOME; prefs entre processos por `CrossProcessPrefs` |
| `:browser` | Navegador (WebView) | Memória da WebView longe da HOME (#895) |
| `:migration`, `:dhizuku_usuario` | Troca de pacote; empréstimo do Device Owner | Isolar o que mexe com privilégio |
| `shizuku_server` (uid 2000) | Servidor do Shizuku embutido | Shell emprestado a outros apps (desligado por padrão) |
| 8080 HTTP / 8444 HTTPS | Painel web (`Config.PAINEL_PORTA`, `PainelSeguranca.PORTA_HTTPS_CASA`) | Portas < 1024 são proibidas a apps; 8443 é do Chromecast |
| 127.0.0.1:8091 | MCP (`Config.MCP_PORTA`) | Só o túnel chega nele |
| 15740 + SSDP 1900 | Unidade de rede MTP para o Windows (`Mtp.PORTA`, `Ssdp`) | A TV aparece em "Este Computador" |
| 8095 | Volta do login do Box/Drive (`RetornoNuvem`) | OAuth com redirecionamento local |
| 8097 | Som no fone (`SomNoFoneRegras.PORTA`) | O celular recebe o som da TV |
| Porta livre | Arquivo para o Chromecast (`CastFileServer`) | O Cast busca a foto/vídeo que mora na TV |

## 3. Módulos do Gradle

Cada módulo só enxerga os que estão abaixo dele. A regra: lógica pura e contas em `core` (teste JVM sem Android),
partes com Android em `system`/`media`/`weather`/`listen`, telas em `ui`, e o que junta tudo em `app`.

```mermaid
flowchart BT
  core --> weather --> media --> listen --> system --> ui
  core --> adb
  adb & system & ui --> lending
  lending & ui --> privilege
  privilege & ui --> app
  relay["relay-core (código, não módulo)"] -. sourceSet .-> system
  relay -. sourceSet .-> celular
```

| Módulo | Pasta | Arquivos `.kt` | Linhas | Depende de |
|---|---|---|---|---|
| `:app` | `app/` | 25 | ~6,4 mil | todos |
| `:core` | `core/` | 274 | ~24 mil | (nada do app) |
| `:weather` | `modules/weather` | 26 | ~3 mil | core, resources |
| `:media` | `modules/media` | 61 | ~11,6 mil | core, weather |
| `:listen` | `modules/listen` | 13 | ~1,9 mil | core, media, weather |
| `:system` | `modules/system` | 263 | ~35,5 mil | core, listen, media, weather (+ relay-core) |
| `:ui` | `modules/ui` | 397 | ~81,7 mil | core, listen, media, system, weather |
| `:adb` | `modules/adb` | 3 | ~400 | core |
| `:lending` | `modules/lending` | 9 | ~900 | adb, system, ui (+ Shizuku/Dhizuku) |
| `:privilege` | `modules/privilege` | 11 | ~3,1 mil | adb, lending, system, ui... |
| `:celular` | `celular/` | 20 | ~2,9 mil | só relay-core |
| `:extras` | `extras/` | 4 | ~150 | nada (fala por ContentProvider) |
| `:translate`, `:tunnel` | `features/` | partes sob demanda (ML Kit, `libtsnet.so`) | | |
| `:resources` | `app/src/main/res` | textos, ícones, línguas | | |

Os pacotes (`home`, `player`, `panel`...) atravessam os módulos: o mesmo pacote `player` tem regras em `core`, o
motor em `media`, o lado Android em `system` e as telas em `ui`. O pacote raiz (`br.paulo.tvlauncher`) guarda os
componentes do manifesto (nome de classe gravado nas TVs e no Device Owner), o núcleo (`Fundo`, `Prefs`, `Http`,
`TvShell`...) e, em `:ui`, 113 arquivos na raiz (telas do manifesto e o kit de tela) e o resto nos pacotes das áreas.

## 4. As áreas (pacotes)

Formato de cada área: **porquê / para quê**, **como** (arquivos-chave), **dados** (o que guarda), **depende de** e
**usado por** (as ligações mais fortes, em número de arquivos).

### Tela inicial: `home` (104 arquivos, ~16,8 mil linhas)
- **Porquê / para quê:** a TV abre aqui; a pessoa escolhe por mundos (TV, filmes, apps, ouvir, jogos) numa barra
  única, com a ilha no topo e o fundo vivo que segue o foco.
- **Como:** `MainActivity` + `HomeScreenBuild`/`HomeCrossBuild`/`HomeCovers` (`app/`) + `HomeAlertPills`/`HomeTopPills` (pílulas de aviso, clima e Tocando agora no topo, `app/home`) + `HomeContinueLoad` (carga do Continuar, `app/home`); `HomeCruz`, `StripLayer`,
  `StripBackground`, `IconesCruz`, `Fundos`, `Moldura` (`ui/home`); `HomeIsland` (ilha) + `HomeIslandDrawer` (gaveta da ilha) + `HomeIslandDrawerChips` (chips da gaveta: recolher, restaurar, os de pé) + `HomeIslandWings` (asas da ilha) + `HomeIslandWingParts` (peças pequenas das asas: fala, texto do foco, glifo do câmbio) + `HomeIslandUpdate` (o que a ilha mostra a cada leitura) + `HomeIslandGrow` (a ilha que cresce com o que chegou e o anúncio ao leitor de tela) + `HomeIslandSignals` (o que a ilha lê fora da tela e o trilho de indicadores), `HomeAllApps` + `HomeCrossApps` (menu, abertura e contagem dos apps da cruz) + `HomeAppFreeze` (congelar e descongelar pela tela) + `HomeAppFolders` (pastas e ordem) + `HomeAppShelves` (prateleiras) + `HomeAllAppsHost` (host, ficha e menu de cada card),
  `HomeResumePause` (corpo do onResume e do onPause: `voltarAFrente`/`sairDaFrente`), `HomeStopDestroy` (corpo do onStop e do onDestroy: `sairDeVista`/`desmontar`), `HomeCreate` (corpo do onCreate depois do modo seguro: `montarHome`), `HomeRecreate` (`recriar` com as travas e `assinaturaDoLayout`), `HomeConstants` (constantes e estado de processo da HOME, o antigo companion da MainActivity), `HomeMotion` + `HomeCrossRefresh` (montagem da cruz: `atualizarCruz`, `MontagemCruz`, cartões de plugin) + `HomeCrossWorlds` (os quatro mundos: Assistir, Ouvir, Jogar, Aplicativos) + `HomeItemInfo` (pacote, vitrine, Continuar e linhas da TV de um item) + `HomeCrossTools` (Ferramentas e menu de segurar OK), `HomeDimmer` + `HomeDimScene` (o que o esmaecer muda na tela: véu, elementos escondidos, relógio ou ilha) (`app/home`); `CruzLogica`, `Home` (manter a nossa HOME com o launcher do Google ativo),
  `HomeCards`, `MidiaRecente`, `StartupApp` (`system/home`).
- **Dados:** prefs `launcher` (ordem, mundos, opções), `cruz`, `cruz_apps`, `custom_icons`, `movimento`, `app_storage`.
- **Depende de:** settings (39), image (20), family (16), screensaver (13), observer (13), player (12), listen, games.
- **Usado por:** settings (23), panel (13), observer (8), player (7).

### Player, filmes, séries, TV ao vivo: `player` (135 arquivos, ~21,9 mil linhas, a maior área)
- **Porquê / para quê:** um só player para TV ao vivo (listas IPTV, catálogo oficial), filmes e séries (Xtream, Plex,
  Jellyfin, nuvem, addons), com legenda, áudio dublado/original, gravação e "TV de volta".
- **Como:** regras puras em `core/player` (`FimDoVideo`, `PlaybackFailure`, `GravacaoRegras`, `FfCodecs`); motor e
  dados em `media/player` (`PlayerCarga`, `PlayerGuia`, `SincronizarFilmes`, `InfoExterna`, `Idioma`, addons); lado
  Android em `system/player` (`CanalBusca`, `AddonsTv`, `JuntoRegras`, `VodBusca`); telas em `ui/player`
  (`CatalogActivity`, `PlayerListaTela`, `ColunaCategorias`, `ServicosSync`; as extensões do `PlayerActivity`:
  `PlayerQuality`, `PlayerShortGuide`, `PlayerListActions`, `PlayerZapping`, `PlayerOptions`) e na raiz de `ui` (`PlayerActivity`,
  `FilmesActivity`, `SeriesActivity`, `VodActivity`, `VodPlayback`, `SeriesDetail`, `LiveTvActivity`).
- **Dados:** prefs `player` (14 arquivos leem/gravam: listas, ordem, último canal, progresso), `gravacao`.
- **Depende de:** weather (15: a faixa de clima do player), settings (13), panel (12), family (12: PIN e infantil).
- **Usado por:** panel (17), listen (14), home (12: Continuar), family (12), observer (10), backup (8), mcp (7).

### Painel web: `panel` (71 arquivos, ~13,5 mil linhas)
- **Porquê / para quê:** controlar a TV de qualquer navegador da casa, com PIN, sem nuvem.
- **Como:** servidor `PainelWeb` + rotas `PanelRoutes`, `PainelExtras`, `PanelLive`, `PanelBackup`, `PainelControle`
  (`ui/panel`); HTTP e defesas `PainelHttp`, `PainelSeguranca` (Host/Origin, cookie, PBKDF2, bloqueio crescente);
  unidade de rede `Mtp*`, `PainelDav`, `DavLogica`, `Ssdp` (`system/panel`); certificado `CertificadoX509`,
  `AcmeClient`, `WebPush` (`core/panel`). Página em `assets/painel/` (`app.js`, `controle.js`, `arquivos.js`,
  `i18n-*.js`...).
- **Dados:** `painel_tls`, `painel_papeis`, `painel_atalhos`, `mtp_permitidos`, aparelhos pareados.
- **Depende de:** player (17), network (14), home (13), settings (11), family (10), privilege (9), observer (9), mcp (8).
- **Usado por:** player (12), mcp (10), settings (9), home (9), family (9).

### Sofy (observador e autorreparo): `observer` (95 arquivos, ~12,8 mil linhas)
- **Porquê / para quê:** a TV percebe sozinha o que deu errado (app que trava, Wi-Fi que cai, tela lenta) e conserta,
  aprende os hábitos da casa e troca receitas com outras TVs.
- **Como:** regras em `core/observer` (`ObserverCore`, `SofyRepair`, `SofyLessons`, `SofyRules`, `AppProfile`);
  lado Android em `system/observer` (`AppProfileTv`, `SofyAiTv`, `SofyHabitsTv`, `Diagnostico`, `ObserverStore`,
  `SofyFleetTv`/`SofyCommunityTv`/`SofyRecipesTv` falam com o servidor); telas e batida em `ui/observer`
  (`ObserverTv`, `SofyScreenCheckTv`, `SofyRepairBeat`, `DesempenhoTv`, `SofyDrawable`).
- **Dados:** prefs `observer` (28 acessos por `ObserverStore.PREFS`), `sofy`, `sofy_repair`, `sofy_learning`.
- **Depende de:** network (19), family (14), privilege (13: o shell para consertar), player (10), alarm (10).
- **Usado por:** home (13), panel (9), alarm (7), player (6).

### Configurações: `settings` (52 arquivos, ~6,7 mil linhas)
- **Porquê / para quê:** todas as escolhas da pessoa num lugar só (seis portas: Aparência, Conta, Controle parental,
  Sistema...), e o tema que vale no sistema inteiro.
- **Como:** `ConfigLauncherActivity` + `ConfigKeys`/`ConfigDialogs`/`ConfigSections`, `ConfigDoors`, abas
  `Config*Tab` (`ui/settings`); `Extras` (chaves liga/desliga), `SystemLook`, `FocusStyle`, `IconPalette`,
  `AppLanguage` (`core/settings`); `Planos`, `Receitas`, `BuscaAjustes` (`system/settings`); `ComandosExtras`
  (`privilege/settings`, comandos de adb).
- **Dados:** escreve em `launcher` e `extras`; `visual`, `cobranca`.
- **Usado por:** home (39), family (14), player (13), panel (11), observer (9), alarm (9), screensaver (8).

### Rede e casa: `network` (50 arquivos, ~6,6 mil linhas)
- **Porquê / para quê:** explicar a internet em uma frase, histórico de quedas, DNS (AdGuard), roteador UniFi, Home
  Assistant, LG pela rede, acordar o PC, Wi-Fi de visita.
- **Como:** `InternetEmUmaFrase`, `HistoricoRede`, `Unifi`/`UnifiCliente`, `AdGuardTv`, `VolumeLg` (`system/network`);
  `AdGuardDns`, `LgNetcast`, `Descoberta`, `AcordarPc` (`core/network`); `CasaHA`, `HomeAssistantFinder`,
  `AcordarComLg`, `CastToTv`, `EntreTvs` (`ui/network`).
- **Dados:** `reparo_wifi` (lido também pela Sofy), `modo_visita`.
- **Usado por:** observer (19), panel (14), mcp (10), player (8).

### Família e perfis: `family` (37 arquivos, ~4,8 mil linhas)
- **Porquê / para quê:** cada pessoa com o seu perfil (com ou sem conta Google), modo infantil com pausa, PIN, tempo de
  tela, hora de dormir, modo hóspede, cuidar de longe.
- **Como:** `LocalProfiles`, `KidsBreak`, `TentativasPin`, `HospedeRegras` (`core/family`); `Perfil`, `FotoPerfil`,
  `CuidarDeLonge`, `TempoTelaTv`, `TravaRelogio` (`system/family`); `KidsBreakTv`, `LocalProfileMenu`, `TravaHome`,
  `PinNaTela` (`ui/family`); `ControleParental`, `Classificacao` (`media/family`).
- **Usado por:** home (16), observer (14), settings (13), player (12), panel (10).

### Privilégio: `privilege` (34 arquivos, ~4,8 mil linhas) e módulos `:adb`, `:lending`, `:privilege`
- **Porquê / para quê:** fazer o que um app comum não pode (esconder apps, HOME fixa, shell próprio), sem PC.
- **Como:** Device Owner em processo `PrivilegioDO`; shell próprio `AdbConnectionManager` + `GuardiaoShizuku` (fila
  única), `PareamentoNaTv`, `AutoPairing`; empréstimo `ShizukuEmbutido`, `DonoEmprestado`, `FiltroDpm`,
  `RegrasDono`, `RegrasEmprestimo`; adb da casa `ControleShizukuReceiver`; troca de pacote `PackageMigration`.
  Detalhes em `CLAUDE.md` ("Privilege architecture").
- **Usado por:** observer (13: consertos), panel (9), home (9), mcp (7).

### Ouvir (rádio, podcasts, som): `listen` (28 arquivos, ~4,8 mil linhas)
- **Porquê / para quê:** som que continua fora da tela (rádio, podcasts, ruído para dormir, som no fone do celular).
- **Como:** `Radios`, `Podcasts`, `PodcastFeed`, `Transcricao*` (`:listen`); `OuvirServico` (serviço de áudio),
  `CruzOuvir`, `AtrasoRadio`, `SomNoFone` (`ui`); `SleepNoise`, `Capitulos` (`core/listen`).
- **Dados:** `ouvir`. **Usado por:** home (10: o que está tocando), panel, companion.

### Clima: `weather` (39 arquivos, ~4,6 mil linhas)
- **Porquê / para quê:** o tempo da casa em toda tela que tem barra de cima, no descanso, nos avisos e na voz.
- **Como:** fontes `ClimaFontes`, `ClimaMet` (MET Norway), `OpenModelsSource` (consenso no servidor),
  `WeatherApiSource` (Pro); `SavedWeather` (o único jeito de ler o clima salvo), `Forecast`, `CeuNoturno`
  (`:weather`); `OfficialAlerts`, `Sgp4` (estação espacial), `CidadesOffline` (`core/weather`); avisos
  `AvisoChuva`, `AvisoTemperatura`, `AvisoOficial`, `CeuDeVerdade` (`ui/weather`); tela `PrevisaoActivity`.
- **Dados:** prefs `clima` (só a HOME grava, por `SavedWeather.save`; o resto lê).
- **Usado por:** player (15), screensaver (6), home (6), listen (3), panel (3).

### MCP (IA de fora): `mcp` (23 arquivos, ~4,3 mil linhas)
- **Porquê / para quê:** o Claude da pessoa vê e opera a TV com segurança (login OAuth, catálogo fechado, confirmação).
- **Como:** `McpServidor`, `McpFerramentas`, `McpPoder`/`McpPoder2`, `TunelTailscale` (`ui/mcp`); `McpProtocolo`,
  `McpAutorizacao`, `ComandosIa`, `PedidoIa`, `PonteTunel`, `CaixaComando` (`system/mcp`); `McpPoderRegras`,
  `ChaveAcesso` (`core/mcp`). Túnel em Go: `tunel/main.go` → `libtsnet.so`.
- **Dados:** `mcp_seguro` (com `LoginGoogle`). **Usado por:** panel (8), player (5).

### Descanso e plugins: `screensaver` (19 arquivos, ~3,5 mil linhas)
- **Porquê / para quê:** a TV parada vira quadro (foto, relógio, clima, ilha) e depois desliga; plugins de fundo e
  cartões de outros apps.
- **Como:** `SleepingHome`, `SleepingClock`, `SleepingIslandLayout`, `WallpaperPluginView`, `WallpaperPlugins`,
  `PluginCatalog` (`ui/screensaver`); `FotosProtetor`, `VideosProtetor`, `NightSkyMotion`, `ExtensionHealth`
  (`system/screensaver`); contratos em `core/screensaver`.
- **Depende de:** settings (8), weather (6), home (5), image (4). **Usado por:** home (13), panel (7).

### Backup e armazenamento: `backup` (20 arquivos, ~3,3 mil linhas)
- **Porquê / para quê:** nunca perder a configuração (backup cifrado, noturno, Drive, mudar de TV) e usar o pen drive.
- **Como:** `BackupCompleto`, `MudarDeTv` (`ui/backup`); `CofreBackup`, `BackupConfig`, `DriveBackup`, `Nuvem`,
  `StorageMode`, `ChaveRecuperacao` (`system/backup`); regras em `core/backup`; `BackupNoturno` (`ui/backup`).
- **Dados:** `backup_noturno`, `nuvem`, `app_storage`. **Usado por:** panel (8), player (5), network (5).

### Alarmes, rotinas, agenda: `alarm` (31 arquivos, ~3 mil linhas)
- **Porquê / para quê:** a TV como despertador e relógio da casa (alarme à prova de falha, hora de dormir, lembretes
  da grade, aniversários, agenda), e rotinas por horário.
- **Como:** `Despertador`, `AlarmeGarantia`, `NoiteRegras`, `Agenda`, `HoraDormirTv` (`system/alarm`); `AutoDesligar`,
  `SonoSuave` (`ui/alarm`; a película de tela cheia dele e do Filtro noturno é a `ScreenFilm`, raiz de `ui`); `Lembretes` (`media/alarm`); `Rotinas`, `Gatilhos`, `LembretesTv` (raiz de `system`).
- **Dados:** `despertador`, `timer`. **Usado por:** observer (10), home (10), weather (8), panel (8), mcp (8).

### Áreas menores
| Área | Porquê / para quê | Como | Liga com |
|---|---|---|---|
| `input` (18 arq.) | Controle remoto melhor: botões de app, teclas remapeadas, voz, efeitos de som | `BotoesControle`, `RemapTeclas`, `VozFoco`, `TeclaFalsa` | player, privilege |
| `cast` (12) | Mandar vídeo/foto para outro Chromecast sem o SDK do Google | `CastConnection`, `CastSession`, `CastWire`, `CastFileServer` (`core`) | network (`CastToTv`) |
| `relay` (7) | TV com TV e celular com TV de casas diferentes, cifrado ponta a ponta | `relay-core/` + `RelayTv`, `RelayCasas` | panel, observer (assinatura dos envios), celular |
| `web` + `browser` (19) | Navegador com player | regras em `core/web`, cursor em `ui/browser`, tela `BrowserActivity` (raiz de `ui`) | family (modo infantil) |
| `companion` (7) | O celular como câmera, microfone, calibrador de imagem e som | `CompanionTv`, `AudioSyncTv`, `PhoneMicTv`, `FindRemote` | panel, celular |
| `games` (6) | Card Jogos, "Meu time", biblioteca retrô, turma do Discord | `Jogos`, `JogosTv`, `TurmaDiscord` | home (10) |
| `image` (8) | A única porta para criar e guardar bitmaps (memória medida, disco, livro das imagens) | `Images`, `ImageCache`, `ImageLedger`, `ImageMemory` | home (20), player (7) |
| `search` (6) | Busca única da HOME, "Hoje na TV", busca nos outros apps | `BuscaUnica`, `BuscaFaz`, `BuscaOutrosApps` | mcp, player |
| `parts` (3) | Partes baixadas sob demanda (tradução, túnel) para o APK ficar pequeno | `PartsPlan`, `Parts`, `PartsInstall` | settings, mcp |

## 5. Dados compartilhados (prefs)

São cerca de 150 arquivos de prefs; a maioria é de uma área só. Os que ligam áreas:

| Prefs | Quem grava | Quem lê | Nota |
|---|---|---|---|
| `launcher` | Configurações, HOME | 22 arquivos em 9 áreas (home, family, input, network, privilege, screensaver, settings, alarm) | O "ajuste geral". Nome em `Prefs.LAUNCHER` |
| `player` | Player, Filmes/Séries | 14 arquivos (player, parts, raiz) | Atravessa processos: `CrossProcessPrefs` |
| `clima` | Só a HOME (`SavedWeather.save`) | descanso, avisos, painel rápido, MCP, previsão, céu da noite | Ler sempre por `SavedWeather` |
| `observer` | Sofy | Sofy (por `ObserverStore`) | |
| `extras` | Configurações, painel | home, settings, panel, raiz | Liga/desliga das ideias (`Extras.kt`) |
| `relay` | `RelayTv`, celular | backup (vai junto na troca de pacote) | Identidade cifrada pelo Keystore |
| `reparo_wifi` | `HistoricoRede` | `ObserverTv` | Rede ↔ Sofy |
| `modo_visita` | Wi-Fi de visita | family, network | |

O backup completo (`BackupCompleto`) e a troca de pacote (`PackageMigration`) copiam as prefs; uma prefs nova que a
pessoa não pode perder precisa entrar nas duas listas.

## 6. Servidor `api.sofaly.tv` e quem chama cada rota

| Rota | Arquivo no servidor | Quem chama no app |
|---|---|---|
| `GET /v1/health` | `health.js` | `ServicoSofaly`, `HomeAllApps`, painel (`app.js`) |
| `GET /v1/updates/hold` | `updates.js` | `VersoesSeguradas` (segura uma versão ruim) |
| `GET /v1/addons/recommended`, `/v1/pd/...` | `addons.js`, `publicdomain.js` | `RecommendedAddons`, `AddonsTv` |
| `GET /v1/plugins/recommended` | `plugins.js` | `PluginCatalog` |
| `/v1/community/lessons`, `cases`, `recipes` | `community.js`, `fleet.js`, `recipes.js` | `SofyCommunityTv`, `SofyFleetTv`, `SofyRecipesTv` |
| `GET /v1/weather/open`, `/v1/weather` | `weatherOpen.js`, `weather.js` | `OpenModelsSource`, `WeatherApiSource` |
| `POST /v1/report`, `GET /v1/reports` | `reports.js` | `RelatarProblema` |
| `/v1/inbox*` (WebSocket), `/v1/pairing` | `mailbox.js`, `pairing.js` | `RelayTv`, `relay-core`, celular |
| `PUT/DELETE /v1/dns/txt` | `index.js` | `AcmeClient`, `PublicCertificate` (certificado público, em preparo) |
| podcasts, transcrição | `podcasts.js`, `transcribe.js` | `Podcasts`, `TranscricaoNuvem` |
| `/v1/telegram/*` | `telegram.js` | Telegram (bot dos testadores), não o app |

Cota por aparelho e por casa: `quota.js`. Publicar: só `npm run deploy` dentro de `server/api` (`server/README.md`).

## 7. Fora do app

- `website/` → `site/`: site estático em 26+ línguas; `features.json` também alimenta o README e as notas da Release
  (`scripts/readme.py`).
- `nativo/`: FFmpeg + libass (decodificar o que o chip da TV não decodifica).
- `shizuku/`, `dhizuku/`: servidores de terceiros embutidos (licenças em `NOTICE.md`).
- `chromecast-painel/`: painel antigo em Node para PC (porta 9000), anterior ao painel da TV; opcional.
- `tunel/`: túnel Tailscale em Go (MCP de fora de casa).

## 8. Isolado, duplicado ou morto (03/12/2026)

Varredura por nomes sobre a `main` (`15517ac`), conferida com `git grep` item por item. Nenhum arquivo `.kt` do app
ficou sem chamador. O que sobrou:

**Morto (nenhum chamador, nem em teste):** `TimeText.clock24`, `FfNativo.ERRO_DADOS`, `CastProtocol.getStatus`,
`CatalogoOficialConfig.escolherPaises`, `FilmesActivity.etiquetaLista`, `CrossRhythm.nomeNoMeio` e `alfaCategoria`,
`DesignTokens.FONT_TITLE`/`FONT_TEXT` (TV e celular), `Mtp.FORMATO_PROP_INVALIDO`.

**Só os testes chamam (embrulho sem uso; a regra real já é usada direto):** `CastWire.readFrame` (a conexão usa
`FrameReader`), `RegrasEmprestimo.extraPermitido` (o receptor usa `extraSoDoDono`).

**Dado gravado que nada lia (resolvido em 03/12/2026):** `amanha_*` agora aparece na ilha à noite (#1196, `TomorrowLine`);
`ensaio_ok`/`ensaio_motivo`, `last_display` e `ajuda_foto` saíram (#1193).

**Lógica pronta e testada que nenhuma tela usa (ligação que falta):**
- Ligadas em 03/12/2026: `AddonsProtocolo.lerLegendas` (o player pede legenda aos add-ons, `AddonsTv.legendaPara`) e
  `SofyContentCheck.botaoMudo` (conferência noturna na Previsão, Agenda e Ajuda), #1206. `VideoSniffer.fromHtml` saiu
  (#1193): o navegador já lê os `<video>` pelo DOM.
- `VisualCodigo.proximoPronto`/`prontoAtual` saíram (03/12/2026): o `HomeLooks` já troca o visual pronto na TV; os
  `PRONTOS` ficam para a galeria do site (`site/visual.html`). Saíram também 6 textos sem uso nas 28 línguas (tamanho e
  brilho da cruz, "ligado"/"desligado" dos Extras).

**Estrutura:** a raiz de `:ui` tinha 142 arquivos, 41 fora do manifesto; 29 foram para o pacote da área em 03/12/2026
(player, family, network, alarm, backup, observer, panel, privilege, listen, settings, home). Ficam na raiz o kit de
tela (`Estilo`, `DesignTokens`, `CaixaTv`, `CampoTv`, `AvisoTv`, `FixedFocusScrollView`, `CardsScreen`,
`ColumnsScreen`, `ListWithSheet`), `Atualizador` e as extensões do painel rápido (`QuickPanelNotices`/`Speech`); o navegador está em três lugares (`core/web`, `ui/browser`, `BrowserActivity` na raiz); as áreas
grandes dependem umas das outras nos dois sentidos (home ↔ settings, player ↔ panel, observer ↔ privilege).

## Como manter este mapa

- Área nova ou arquivo-chave novo: uma linha na seção 4 no mesmo PR.
- Rota nova no servidor: uma linha na seção 6.
- Prefs nova lida por mais de uma área: uma linha na seção 5 e, se a pessoa não pode perder, nas listas do backup e
  da troca de pacote.
