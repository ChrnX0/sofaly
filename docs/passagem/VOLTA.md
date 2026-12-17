# Passagem de volta (Antigravity -> Claude)

> Atualizado em 17/12/2026 (~16:20Z / 13:20 BRT). O Paulo confirmou que o Claude estava parado durante esta sessão.
> Base: `main` em `36fa63c` (#2285). O registro da sessão anterior (12/12) continua abaixo, sem alteração.

## Sessão de 17/12/2026 (triagem; nenhum código alterado)

### Mesclado
- Nenhum PR de código. Só este PR de documentação (`docs/passagem/VOLTA.md`).

### Deixado aberto
- Nenhum outro PR ou branch. Não toquei em workflows, segredos, Cloudflare, `:privilege`/`:lending`/`:adb`, Release nem na Sala.

### Achados (lidos no código da `main` `36fa63c`; **não verifiquei em TV**)
- **#1597 (card Séries repete o ano): já corrigido.** `SeriesPlayback.kt:104` e `FilmesFicha.kt:192` usam `Vod.nomeTela(Idioma.semMarca(..), ano)`. Os `Vod.nomeLimpo` que sobram são de diálogos, avisos e chaves de busca. Pode fechar.
- **#1595 (TV ao vivo 3-5 s em "Carregando os canais"): já tratado.** `PlayerChannelInfo.kt:44` abre com `PlayerCarga.canais(this, aceitarVencida = true)`; `PlayerCarga.lerDoCache` guarda a lista em memória (chave: conta + caminho + data + tamanho) e há cópia binária (`CatalogBin`). Só dá para fechar com medida na Sala (não medi): peça ao Paulo.
- **#2248 (2º relógio 1 min atrasado em `screen:ajuda`): sem defeito de código achado.** A Ajuda não tem relógio próprio; recebe o da moldura (`Moldura.kt`), que usa `RelogioTela` (um `TextClock` padrão). Hipótese: corrida na virada do minuto durante a captura da revisão por IA. A própria issue diz que não foi confirmada em foto. Não escrevi correção sem evidência. Se repetir, pedir foto da TV.
- **#2286 / #1443 (`REPAIR_INCOHERENT` após update): não investiguei.** Está só descrito na issue (regra de pares do autoexame depois de atualização); fica para quem for mexer no observador.
- **#2249 (`ControleShizukuAdbReceiver.onReceive` IllegalStateException): não investiguei** (`:privilege`, área restrita nesta passagem).
- **#1910 e #1598:** o VOLTA de 12/12 já dizia corrigidos na `main`; não reconferi agora.

### Não verifiquei
- Gradle: não rodei `./gradlew` nesta sessão (a VM tem Android SDK até `android-36`; o projeto pede 37). Nenhum teste foi rodado.
- Nada na TV da Sala (versão instalada, #1595, #2248).
- Caça a defeitos nos PRs de 15-16/12 (`/api/today`, celular, Configurações em 7 grupos, navegador): ainda não feita.

### Para o Claude ao voltar
1. Pode fechar #1597; #1595 depois de medir na Sala; #2248 só se não repetir.
2. A `main` não mudou por minha causa: confira `git log` antes de começar.
3. O Paulo escolhe o modelo no Antigravity; esta sessão foi só leitura e documentação.

---

## Registro anterior (12/12/2026)
> Preenchido em 12/12/2026 (~12:00Z / 09:00 BRT), antes do retorno do Claude (segunda 14/12, 16h BRT).

## Mesclado

Todos os PRs abaixo foram mesclados por squash na `main`, um por vez, com CI do PR verde e `merge-gate.yml` verde testado exatamente contra o par `(main, head)` no momento da mescla:

1. **#2091** (`618faf2`) — Relatórios de falhas: textos honestos sobre o que sai da TV (28 línguas + `privacy.html`).
2. **#2090** (`57b1e56`) — Site mais leve no celular: textos por idioma, WebP e cache longo.
3. **#2092** (`693e58c`) — Painel: botão Testar agora no DNS privado.
4. **#2093** (`8c4dad9`) — Painel: tela Rotinas (conflito de linhas adjacentes nos 26 `i18n-*.js` após `#2092` resolvido com `git merge origin/main` regular na branch `painel-rotinas`, sem force push).
5. **#2095** (`c86d630`) — Painel: tela Família conectada (`PanelConnectedFamily.kt` em `/api/family-link*`, `connected-family.js`, `#cartaoFamiliaConectada`, 26 `i18n-*.js`, `PanelConnectedFamilyTest.kt`). Nenhuma tela da TV foi removida.
6. **#2096** (`b848b3e`) — Painel: paridade completa em Pendrive e armazenamento (`PainelStorage.kt` + `storage.js`: proporção 25/50/75% no modo misto, re-medição de velocidade, inspeção + cópia de segurança SMB antes de formatar com bloqueio `#556`, movimentação da área compartilhada, 26 `i18n-*.js`, `PanelStorageTest.kt`). Nenhuma tela da TV foi removida.
7. **#2097** (`8ed9eea`) — Painel: listas de apps da TV (os 5 modos de Apps de escolha) (`PanelAppChoices.kt` em `/api/app-choices*`, `app-choices.js`, `#cartaoAppsEscolha` na aba Apps cobrindo `hidden`, `visit`, `games`, `guest` e `delegate`, 26 `i18n-*.js`, `PanelAppChoicesTest.kt`). Nenhuma tela da TV foi removida.
8. **#2098** (`73ce3ad`) — PlayerArmazem: trava em `capas_home` e contas, temporário único no último canal e corte seguro (`PlayerArmazem.kt` + `PlayerArmazemCacaTest.kt` com 4 testes que falhavam antes da correção).
9. **#2099** (`f36ab7f`) — SincronizarFilmes e ServicosFilmes: `simkl_id`, trim no MDBList e null em JSON local (`SyncSimkl.kt`, `SincronizarFilmes.kt`, `ServicosFilmes.kt` + 4 novos testes em `SincronizarFilmesTest.kt` e `ServicosFilmesTest.kt` que falhavam antes da correção).
10. **#2100** — Passagem de volta inicial (este arquivo).
11. **#2101** (`17dbea9`) — Nome da tela de filmes/séries sem marca de idioma (`Idioma.semMarca` antes de `Vod.nomeTela`; `TituloSemAnoComMarcaTest`).
12. **#2102** (`f256064`) — `SincronizarFilmes.traktLerItens` rejeita `type` explícito que não seja `movie`/`show` (temporada/episódio com `show` não vira série). Contrato do `SyncJsonTest` (`Antigo`) atualizado; teste novo falhava antes e passa depois.
13. **#2103** (`466cdc8`) — `PainelArquivos.receber` (tamanho negativo, leitura além do declarado, diretório criado durante o envio, troca por rename) e `BackupConfig.validar/importar` (tipos errados, números não finitos, limite em bytes UTF-8, escrita atômica). 6 testes novos falhavam antes e passam depois.
14. **#2104** (`89c3df5`) — Traduções que faltavam (`novidades`, `roteiro_titulos`, `roteiro_perguntas`, `browser_tabs*`) nas 26 línguas; tetos de `traducoes-faltando.txt` zerados.
15. **#2105** (`5053111`) — Painel: Despertador (`PanelAlarms.kt`, `/api/alarms*`, `alarms.js`, `PanelAlarmsTest`). A tela da TV foi mantida.
16. **#2106** (`02298a1`) — Painel: Botões do controle na aba Casa (`PanelRemoteKeys.kt`, `/api/remote-keys`, `remote-keys.js`, `PanelRemoteKeysTest`). A tela da TV foi mantida.
17. **#2107** (`b960c8b`) — Passagem de volta: registro de `#2101`–`#2106`.
18. **#2108** (`c17c976`) — Backup completo (`BackupCompleto.kt`, `BackupConfig.kt`, `EnsaioRestauracao.kt`): `conferirTipos` estrito (inclui tipo inteiro em `pin_iteracoes`/`fam_iteracoes`), `IllegalArgumentException` em pref comum malformada, recusa de `segredos.iptv` nulo/corrompido sem apagar contas, Base64 só de `String`, limite em bytes UTF-8, `BackupConfig.salvarAnterior` atômico e `inteiro = false` no `desfazer` se a pasta do túnel não voltar.
19. **#2109** (`dd63022`) — Unidade de rede WebDAV e MTP (`DavLogica.kt`, `PanelDavWrite.kt`, `MtpLoja.kt`): `DavLogica.tokenDoIf` ASCII seguro no LOCK, XML 1.0 saneado e `xmlns` com aspas simples no PROPPATCH, proteção contra corrida de diretório no PUT, COPY `Depth: 0` sem soma recursiva e filtro de links simbólicos no `MtpLoja.listar`.
20. **#2110** (`fe2f68c`) — Legendas, Xtream e MCP (`LegendaExterna.kt`, `PlayerXtream.kt`, `McpAutorizacao.kt`): validação via `URI` em `redirecionamentoSeguro` bloqueando userinfo `@`/`//`/`\`, `status: null` e `allowed_output_formats` com `null` + limite de overflow em `Xtream.lerSituacao`, e proteção de access token + relógio atrasado/expirado (`ClockAge.elapsed`) em `McpAutorizacao.renovar`.

## Deixado aberto

- **Nenhum PR ou branch meu ficou aberto.**
- Os PRs abertos que permanecem no repositório já existiam antes desta passagem (`#1960`, `#1408`, `#963`, `#512`, `#402`, `#399`, `#386`, `#237`, `#192`, `#168`, `#145`).

## O que foi testado e como

- **Painel web (`#2095`, `#2096`, `#2097`, `#2105`, `#2106`)**:
  - Sintaxe JS com `node --check` nos scripts novos/alterados e nos 26 `app/src/main/assets/painel/i18n-*.js`.
  - `scripts/padrao-visual.mjs --so painel --chrome /usr/bin/google-chrome`: 72 páginas medidas (computador e celular, escuro e claro), "Tudo no padrão".
  - Testes interativos em Chromium (Playwright) a `1280x800` e `390x844` em `pt-BR`, `en-US` e `ar` (RTL), verificando todos os fluxos, zero erro de console, zero estouro horizontal e alvo de toque mínimo `>= 44 px`.
  - Testes JVM no Gradle (`:app:testReleaseUnitTest`) para `PanelConnectedFamilyTest`, `PanelStorageTest`, `PanelAppChoicesTest`, `PainelI18nTest`, `PainelRotasTest`, `DestinoPainelTest`, `PlanosTest`, `StorageModeRulesTest`, `StorageBackupTest`, `AppsEscolhaRotulosTest`, `PapeisPainelTest`.
  - CI completa no GitHub Actions (incluindo job `navegador` nas 27 línguas) + `merge-gate.yml` verde em cada PR.
- **Caça a defeitos (`#2101`–`#2103`)**: testes novos rodados antes (falhando) e depois (verdes) com Gradle; traduções conferidas com `aapt2` via `:app:mergeReleaseResources`, `TraducoesFaltandoTest` e `RoteiroArraysTest`. `#2105` e `#2106` também testados com Playwright (pt-BR desktop, en-US e ar no celular).
- **Caça a defeitos (`#2098`, `#2099`)**:
  - Todos os testes novos foram rodados **antes** das correções para comprovar as falhas exatas e **depois** das correções para comprovar passagem:
    - `#2098`: `PlayerArmazemCacaTest` (4/4 falharam antes, 4/4 verdes depois) + `ArmazemSemSobrescreverTest` + `TrocaEnderecoTest`.
    - `#2099`: `SincronizarFilmesTest` + `ServicosFilmesTest` (4/4 novos testes falharam antes, 4/4 verdes depois) + `SyncJsonTest` (>5000 variações) + `ServiceAuthJsonTest`.
  - CI completa + `merge-gate.yml` verde em ambos.
- **Caça a defeitos (`#2108`–`#2110`)**:
  - Todos os 14 testes novos foram rodados **antes** das correções para comprovar as falhas exatas e **depois** das correções para comprovar passagem:
    - `#2108`: 6 testes novos em `BackupCompletoTiposTest`, `BackupViagemTest` e `EnsaioRestauracaoTest` (21 rodados: 6 falharam antes, todos verdes depois junto com `BackupAcessoTest`, `BackupConfigCacaTest`, `AuditoriaTempoTest` e `CofreBackupTest`).
    - `#2109`: 4 testes novos em `DavLogicaTest`, `DavServidorTest` e `MtpIpTest` (70 rodados: 4 falharam antes, todos verdes depois junto com `MtpPermitirFluxoTest`).
    - `#2110`: 4 testes novos em `LegendaExternaTest`, `PlayerBaseTest` e `McpAutorizacaoTest` (54 rodados: 4 falharam antes, todos verdes depois junto com `XtreamExtrasTest`, `ContaIptvTest`, `FormatoAoVivoTest` e `ClockAgeTest`).
  - CI completa + `merge-gate.yml` verde em cada PR.

## Achados e decisões que dependem do Paulo

- **Remoção das telas antigas da TV (proposta "Forte")**: Família conectada (`#2095`), Armazenamento (`#2096`) e Apps de escolha (`#2097`) já têm paridade funcional no painel web, mas as Activities da TV foram mantidas intactas aguardando validação real na TV e aprovação do Paulo antes de qualquer remoção.
- **Já corrigidos na `main` antes desta passagem (só documentando):** #1910 (`BackupNoturno.kt` emite SofyBusTv para `night_backup`, com `BackupNoturnoTest`) e #1598 (`FilmesActivity.kt` usa `contagemConfiavel=false` até `Idioma.indice` terminar).
- **Telas da TV mantidas:** Despertador (`AlarmesActivity`) e Botões do controle (`TeclasActivity`) ficaram intactas, junto com as outras três; remover só com sua aprovação.
- **(Resolvido no #2102) Paridade em `SyncJsonTest` / `ServiceAuthJsonTest`**: ao auditar `SincronizarFilmes.traktLerItens`, notou-se que entradas `type: "season"` ou `"episode"` contendo objeto `show` caem no ramo `else` e são lidas como série, e que a string literal `"null"` em certos campos é mantida igual ao parser antigo. Como `SyncJsonTest` e `ServiceAuthJsonTest` travam essa paridade com `Antigo`, isso **não** foi alterado no `#2099`; se o Paulo/Claude quiserem endurecer `traktLerItens` contra `season`/`episode` com `show`, vale atualizar o contrato em `SyncJsonTest` juntos.
- **Sentry, clima, Cloudflare/Workers, workflows e Chromecast dos pais**: não foram tocados, conforme combinado.
- **Nota operacional de ambiente**: nesta VM remota o wrapper `gh` exige `--allow-escape-sequences` ao ler logs do Actions com códigos ANSI, então o `merge-gate.yml` foi disparado e conferido via `gh api` com a mesma checagem exata de `conclusion == success` e `merge-gate: testado main=<sha> head=<sha>` do `scripts/merge-gate.sh` (sem alterar workflows nem o script).

## Não verificado

- **Tarefa 4 — TV da Sala (instalar build de teste da `main` com `#2089`, reiniciar no mudo e medir segundos até a 1ª fala)**: **não verifiquei** — a VM remota não tem acesso à rede local e o MCP do Sofaly não estava carregado nesta sessão.
- **Testes em TV física**: não verifiquei `#2095` (Tailscale real e vídeos reais), `#2096` (pendrive físico real e cópia SMB real), `#2097` (Device Owner ativo em TV física), `#2098` (processo `:player` real) nem `#2099` (contas reais de Trakt, Simkl e MDBList).
- **Traduções nas 26 línguas**: conferidas por `PainelI18nTest` e pelo `navegador` da CI nas 27 línguas, mas **não verifiquei** com falantes nativos.
- Não verifiquei (`#2105`–`#2106`): despertador tocando de verdade em espera (AlarmManager), gestos dos botões com controle físico (Bluetooth/IR), permissão de armazenamento, MediaScanner e disco cheio reais.
- Não verifiquei (`#2108`–`#2110`): restauração com disco cheio ou Android Keystore real na TV (`#2108`), clientes WebDAV/MTP reais como Windows Explorer, Finder ou `gphoto2` (`#2109`), nem API real do OpenSubtitles, painel Xtream real e túnel OAuth real na TV (`#2110`).

## Estado da Sala

- **Não mexi na TV da Sala** em nenhum momento desta passagem (nem instalação, nem reboot, nem volume, nem filmes). O estado dela continua o mesmo deixado antes da passagem (**não verifiquei** a versão instalada agora).
- Paro de mexer na `main` e na Sala a partir da mescla deste PR de passagem.
