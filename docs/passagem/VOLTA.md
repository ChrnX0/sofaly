# Passagem de volta (Antigravity -> Claude)

> Atualizado em 18/12/2026 (~11:50Z / 08:50 BRT). O Paulo confirmou que o Claude estava parado durante esta sessão e pediu para concluir o que já estava iniciado, atualizar esta nota e aguardar novo comando.
> Base inicial: `main` em `36fa63c` (#2285). Estado após mesclas desta sessão: `c53e812` (#2303). O registro da sessão anterior (12/12) continua abaixo, sem alteração.

## Sessão de 17/12/2026

### Mesclado

Todos os PRs abaixo foram mesclados por squash na `main`, um por vez, com CI completa do PR verde e `merge-gate.yml` verde contra o `main` do momento:

1. **#2288** (`3388d0d`) — Hoje na TV: respeita ocultos, Modo Visita e modo infantil (`TodayRules.kt`, `TodayOnTv.kt`, `TodayRulesTest.kt`).
   - `TodayOnTv.apps()` passa a filtrar apps escondidos (`Organizacao.ocultos`), apps reservados no Modo Visita (`ModoVisita.apps` quando `ModoVisita.ativo`) e `Config.PACOTE_CONFIG` (`HomeApps.isOurs`).
   - `TodayOnTv.agenda()` e a ilha em `TodayOnTv.hoje()` respeitam `ModoVisita.ativo()`, protegendo tanto `/api/today` quanto a Busca da TV (`BuscaResults.kt`).
   - `TodayOnTv.lancar()` bloqueia `serie`/`filme` no modo infantil (`PlayerArmazem.parental.infantil`) e apps reservados no Modo Visita.
   - `TodayRules.ordenar()` corrigido com `compareByDescending` para não dar overflow em `Long.MIN_VALUE`.
2. **#2289** (`98ee4bc`) — Celular: campos null em JSON não viram texto `"null"` em Hoje na TV e Tocando agora (`celular/build.gradle.kts`, `TodayOnPhone.kt`, `NowPlayingCard.kt`, `TodayOnPhoneTest.kt`, `NowPlayingCardTest.kt`).
   - `celular/build.gradle.kts` trocou `org.json:json` (Maven) por `project(":android-json")` (AOSP), igual ao `:app`, expondo o comportamento real do Android onde `optString()` devolve `"null"` para `JSONObject.NULL`.
   - `TodayOnPhone.from()` e `NowPlayingCard.from()` passam a checar `isNull` antes de `optString`, e `progress` em `TodayOnPhone` checa `isFinite()`.
3. **#2290** (`ee333ea`) — Navegador: corrige autoridade de URL, parse infantil, título null em abas e detecção de vídeo (`BrowserRules.kt`, `BrowserKids.kt`, `BrowserTabs.kt`, `VideoSniffer.kt` + 4 arquivos de teste em `:core`).
   - `BrowserRules`: `refererOf`, `siteName` e `siteHost` cortam autoridade em `/`, `\`, `?` e `#` e usam último `@` (evita vazamento de `?token`/`#hash` no `Referer` e divergência do Chromium); `toUrl` rejeita qualquer whitespace (`\t`, `\n`).
   - `BrowserKids.parse`: faz `trim()` antes de `removePrefix("www.")`, ignora `null` e valida com `SITE`.
   - `BrowserTabs.fromJson`: trata `"title": null` sem virar `"null"` literal e rejeita `id == Int.MAX_VALUE` (overflow negativo em `nextId`).
   - `VideoSniffer.kindOf`: lê a extensão só no caminho após o host (evita falso positivo em `https://site.mp4`).
4. **#2294** (`7e580eb`) — Navegador: corrige título null, espaços na URL e autoridade/teto no zoom (`BrowserFavorites.kt`, `BrowserHistory.kt`, `BrowserZoom.kt` + 3 arquivos de teste em `:core`).
   - `BrowserFavorites` e `BrowserHistory`: tratam `"t": null` sem virar `"null"` literal no `org.json` do Android e fazem `trim()` da URL em `key()`/`add()` (evita duplicatas com espaços).
   - `BrowserZoom`: `site()` usa último `@` e corta em `\`, `?` e `#` (alinhado com `BrowserRules` e `BrowserKids`); `parse()` respeita o teto `MAX_SITES` (200).
5. **#2296** (`b80682f`) — PodcastFeed: corrige `read()` de DTD, detecção de vídeo, XML 1.0 no OPML e `limpar(max <= 1)` (`PodcastFeed.kt`, `PodcastFeedTest.kt`).
   - `Entrada.read()` (1 byte) agora lança `IOException` assim que detecta `<!ENTITY` (igual a `read(b, off, len)`).
   - `Episodio.video` analisa só o caminho após o host e antes de `?` e `#` (aceita `.mp4#t=10` e rejeita `https://site.mp4`).
   - `paraOpml` remove controles inválidos em XML 1.0 (`\u0000`–`\u001F`); `limpar()` trata `max <= 1` sem devolver `"…"` em limite 0.
6. **#2297** (`70573eb`) — SavedWeather: limpa previsão velha de amanhã quando a busca vem sem amanhã (`SavedWeather.kt`, `SavedWeatherTest.kt`).
   - `SavedWeather.save()` agora remove `amanha_max`, `amanha_min`, `amanha_codigo` e `amanha_chuva` quando `r.amanha == null`, evitando que `SavedWeather.tomorrow()` e `TomorrowLine` mostrem previsão de dias anteriores com o novo timestamp `em`.
7. **#2298** (`a675d86`) — M3U e Recado: corrige caminho VOD sem barra, whitespace/controle em URL e CR solto (`M3uVod.kt`, `PlayerM3u.kt`, `Recado.kt`, `M3uVodTest.kt`, `M3uRecadoCacaTest.kt`).
   - `M3uVod.tipoDe()`: extrai caminho com `substringBefore('?').substringBefore('#')` antes de `substringAfter('/')`, evitando que `http://host?a=/movie/1.mp4` seja classificado como VOD.
   - `M3u.urlAceita()`: passa a rejeitar qualquer whitespace (`\t`, `\n`, `\r`) e caracteres de controle ISO (antes só checava `' ' !in u`).
   - `Recado.limpar()`: normaliza `\r` solto para espaço junto com `\n`, evitando quebra de linha indevida em recados.
8. **#2299** (`c1619e2`) — Jellyfin e Plex: fecha contorno de userinfo no `doRemetente` e rejeita `code: null` (`Jellyfin.kt`, `Plex.kt`, `JellyfinTest.kt`, `PlexCacaTest.kt`).
   - `Jellyfin.doRemetente()`: um pacote UDP local com `http://<ip>:8096@ataque.example` (ou `?`, `#`, `\`) passava na checagem `host == ip` porque `substringBefore(':')` lia o userinfo antes do `@`; agora só aceita autoridade limpa (sem `@`, `?`, `#`, `\`, whitespace/controle), reescrevendo para `http://<ip>:<porta>` caso contrário.
   - `Plex.lerCodigo()`: checa `o.isNull("code")` antes de `optString`, evitando que `{"id":123,"code":null}` vire o código literal `"NULL"`.
9. **#2300** (`96a185a`) — RecadoLink, Discord, Mural e Aniversários: campos `null` em JSON não viram texto `"null"` (`NoiteRegras.kt`, `TurmaDiscord.kt`, `Mural.kt`, `Aniversarios.kt`, `NoiteRegrasTest.kt`, `TurmaDiscordTest.kt`, `MuralAniversariosNullTest.kt`).
   - `RecadoLink.ler()`: checa `isNull` em `title`/`titulo`/`message`/`texto`/`duration` e usa `takeSafe(60)` no título (evita partir par substituto de emoji).
   - `TurmaDiscord.ler()`: checa `isNull` em `name`, `channels[].name`, `username`, `activity.name`/`game.name`, `channel_id` e `avatar_url`.
   - `Mural.deJson()` e `Aniversarios.deJson()`: ignoram `null` nas listas e em `nome`/`ano`.
10. **#2301** (`8990f01`) — CuidarDeLonge e Rádios: campos `null` em JSON não viram texto `"null"` (`CuidarDeLonge.kt`, `Radios.kt`, `CuidarRadiosNullTest.kt`).
    - `CuidarDeLonge.deJson()`, `lembretesDeJson()` e `estadoDeJson()`: checam `isNull` em `nome`, `aparelhos[]`, `avisos[]`, `tecla`, `consentimento`, `texto` de lembrete e `c` de marca (antes `aparelhos: [null]` passava em `idValido("null")`).
    - `Radios.deJson()`: checa `isNull` em `url`, `nome`, `id`, `pais`, `tags`, `codec` e `logo`, usando `ShortText.name(nome, 80)` (portão `ShortTextTest`).
11. **#2302** (`831c626`) — RecommendedAddons e Podcasts: corrige campos `null` em JSON e controle na URL (`RecommendedAddons.kt`, `Podcasts.kt`, `AddonsPodcastsNullTest.kt`).
    - `RecommendedAddons.parse()`: checa `isNull` em `id`, `url`, `kind` (voltando ao padrão `"catalog"`) e `group`, e rejeita whitespace/controles ISO na `url`.
    - `Podcasts`: checa `isNull` em `assinaturasDeJsonOuNull`, `posicoesDeJsonOuNull` e `feedDeJson` (evitando `titulo: "null"` e cabeçalhos `etag`/`modificado: "null"`).
12. **#2303** (`c53e812`) — Unifi e AdGuardDns: campos `null` em JSON não viram texto `"null"` nem `0`/`NaN` (`Unifi.kt`, `AdGuardDns.kt`, `UnifiTest.kt`, `AdGuardDnsTest.kt`).
    - `Unifi`: checa `isNull` na leitura de dispositivos, clientes e estatísticas, evitando strings `"null"` e números inválidos.
    - `AdGuardDns`: checa `isNull` na leitura da resposta JSON do AdGuard Home.

### Deixado aberto

- **#2287** (`passagem-triagem-17-12`) — este PR de documentação (`docs/passagem/VOLTA.md`), pronto para mesclar quando o Paulo encerrar a passagem ou continuar.
- Nenhum outro PR ou branch meu ficou aberto. Não toquei em workflows, segredos, Cloudflare/Workers, `:privilege`/`:lending`/`:adb`, `MainActivity`, Play Store, Release nem na TV da Sala.

### O que foi testado e como

- **#2288**: `TodayRulesTest.continuarComQuandoMinimoFicaPorUltimo` falhou antes da correção (`expected:<[novo, velho]> but was:<[velho, novo]>`) e passou depois junto com os novos testes de `esconderPessoal`, `filtrarApps` e `podeAbrir` em `bash gradlew :app:testReleaseUnitTest --tests br.paulo.tvlauncher.TodayRulesTest`. CI completa (14/14 checks, incluindo `testes`, `build`, `partes`, `telas` e `telas-celular`) + `merge-gate.yml` (run `50113369936`) verdes.
- **#2289**: `TodayOnPhoneTest.campoNullNaoViraTextoLiteral` e `NowPlayingCardTest.campoNullNaoViraTextoLiteral` falharam com `:android-json` antes da correção (`NowPlayingCard(title=null, ...)` e 3 itens em vez de 1) e passaram depois em `bash gradlew :celular:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50115180529`, já contra `main` com `#2288`) verdes.
- **#2290**: 5 novos testes em `BrowserRulesTest`, `BrowserKidsTest`, `BrowserTabsTest` e `VideoSnifferTest` falharam antes das correções e toda a suíte `bash gradlew :core:testReleaseUnitTest` passou depois. CI completa (16/16 checks) + `merge-gate.yml` (run `50129690771`, já contra `main` com `#2288` e `#2289`) verdes.
- **#2294**: 3 novos testes em `BrowserFavoritesTest`, `BrowserHistoryTest` e `BrowserZoomTest` falharam antes das correções e toda a suíte `bash gradlew :core:testReleaseUnitTest` passou depois. CI completa (16/16 checks) + `merge-gate.yml` (run `50166363892`, já contra `main` com `#2288`–`#2290`) verdes.
- **#2296**: 4 novos testes em `PodcastFeedTest` falharam antes das correções e os 24 testes passaram depois em `bash gradlew :app:testReleaseUnitTest --tests br.paulo.tvlauncher.PodcastFeedTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50174876120`, contra `main` em `7e580eb`) verdes.
- **#2297**: compilado localmente (`:app:compileReleaseUnitTestKotlin`) e validado em Robolectric na CI completa (14/14 checks, incluindo `SavedWeatherTest.buscaSemAmanhaLimpaPrevisaoVelhaDeAmanha`) + `merge-gate.yml` (run `50177529043`, já contra `main` com `#2296`) verdes.
- **#2298**: 3 novos testes em `M3uVodTest` e `M3uRecadoCacaTest` falharam antes das correções e passaram depois junto com `PlayerBaseTest` em `bash gradlew :app:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50209206855`, contra `main` em `70573eb`) verdes.
- **#2299**: 2 novos testes em `JellyfinTest` e `PlexCacaTest` falharam antes das correções e passaram depois junto com `PlexMarcaTest` em `bash gradlew :app:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50211529763`, contra `main` em `a675d86`) verdes.
- **#2300**: 4 novos testes em `NoiteRegrasTest`, `TurmaDiscordTest` e `MuralAniversariosNullTest` falharam antes das correções e os 44 testes passaram depois em `bash gradlew :app:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50213510098`, contra `main` em `c1619e2`) verdes.
- **#2301**: 2 novos testes em `CuidarRadiosNullTest` falharam antes das correções e passaram depois junto com `ShortTextTest`, `RadiosTrocaDeArquivoTest` e `RadiosMusicaTest` em `bash gradlew :app:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50214770543`, contra `main` em `96a185a`) verdes.
- **#2302**: 2 novos testes em `AddonsPodcastsNullTest` falharam antes das correções e passaram depois em `bash gradlew :app:testReleaseUnitTest`. CI completa (14/14 checks) + `merge-gate.yml` (run `50216874483`, contra `main` em `8990f01`) verdes.
- **#2303**: novos testes em `UnifiTest` e `AdGuardDnsTest` falharam antes das correções e passaram depois em `bash gradlew :core:testReleaseUnitTest` e `:app:testReleaseUnitTest` (incluindo `ShortTextTest`). CI completa (14/14 checks) + `merge-gate.yml` (run `50218401014`, contra `main` em `831c626`) verdes.
- **Nota operacional da VM**: `gradlew` no git está sem `+x`, então rodei com `bash gradlew`. O SDK instalou `platforms;android-37.0` e `build-tools;36.0.0` localmente, permitindo rodar testes JVM puros de `:app` e `:celular`; testes Robolectric locais dão HTTP 403 em `maven-central.storage-download.googleapis.com` na VM e foram validados integralmente na CI do GitHub Actions e no `merge-gate.yml`.

### Achados de triagem (lidos no código da `main`; **não verifiquei em TV**)

- **#1597 (card Séries repete o ano): já corrigido.** `SeriesPlayback.kt:104` e `FilmesFicha.kt:192` usam `Vod.nomeTela(Idioma.semMarca(...), ano)`. Os `Vod.nomeLimpo` restantes são de diálogos, avisos e chaves de busca. Pode fechar.
- **#1595 (TV ao vivo 3–5 s em "Carregando os canais"): já tratado no código.** `PlayerChannelInfo.kt:44` abre com `PlayerCarga.canais(this, aceitarVencida = true)`; `PlayerCarga.lerDoCache` guarda a lista em memória (chave: conta + caminho + data + tamanho) e há cópia binária (`CatalogBin`). Só fechar depois de medir na Sala (não medi).
- **#2248 (2º relógio 1 min atrasado em `screen:ajuda`): sem defeito de código achado.** A Ajuda não tem relógio próprio; recebe o da moldura (`Moldura.kt`), que usa `RelogioTela` (`TextClock` padrão). Hipótese: corrida na virada do minuto na captura da revisão por IA (a própria issue diz que não foi confirmada em foto). Sem correção sem evidência; se repetir, pedir foto da TV.
- **#2286 / #1443 (`REPAIR_INCOHERENT` / `PAIR_BROKEN` após update): só diagnóstico de leitura.** `SofyNorms.pairs()` exige que `bk` apareça em 100% dos dias passados com `a` (quando `bk` não está em `always`); em dia de atualização/reinício (ex.: `update.check` às 03:29 UTC), `SofyNormsTv.daily()` não marca o dia como incompleto nem aplica carência por update, gerando o `PAIR_BROKEN`. Decisão de design da Sofy deixada para o Paulo/Claude.
- **#2249 (`ControleShizukuAdbReceiver.onReceive` IllegalStateException): não investiguei** (`:privilege`, área restrita nesta passagem).
- **#1910 e #1598:** o VOLTA de 12/12 já registrou como corrigidos na `main`; não reconferi agora.
- **Próximos alvos já auditados em leitura (ainda não editados):**
  - `CasaHA.kt` (`lerEstados`, `atributosMidia`, `estadoDe`, `estadoNome`): `optString` sem `isNull` faz `friendly_name: null`, `state: null`, `unit_of_measurement: null` (vira `"23,5 null"`), `device_class: null`, `titulo: null` e `app: null` virarem `"null"` literal.
  - `ComandosIa.kt` (`conferir`, `umaAcao`): `optString` sem `isNull` faz `resposta: null`, `nome: null` (despertador/timer), `texto: null` (recado/mural), `canal: null` e `titulo: null` virarem `"null"` literal quando a IA devolve `null` em campos opcionais.
- **Achado menor em `GroupsMenu.kt` (linha 224, não alterado):** variável local `val ligados` shadowed logo abaixo dentro de `pintar()`.

### Não verifiquei

- **TV da Sala**: não mexi nem li estado da Sala (versão instalada, `#1595`, `#2248`, Modo Visita e modo infantil em TV real).
- **Celular físico**: não testei `#2289` em aparelho físico nem o fluxo real com `/api/today` e `/api/extras/tocando`.
- **Demais PRs de 15–16/12**: ainda não fiz caça a defeitos em Configurações em 7 grupos (`#2277`/`#2280`/`#2284`) nem no navegador com WebView em segundo plano (`#2266`/`#2267`/`#2278`).

### Para o Claude ao voltar

1. A `main` avançou com 12 PRs: `#2288` (`3388d0d`), `#2289` (`98ee4bc`), `#2290` (`ee333ea`), `#2294` (`7e580eb`), `#2296` (`b80682f`), `#2297` (`70573eb`), `#2298` (`a675d86`), `#2299` (`c1619e2`), `#2300` (`96a185a`), `#2301` (`8990f01`), `#2302` (`831c626`) e `#2303` (`c53e812`).
2. Pode fechar `#1597`; `#1595` depois de medir na Sala; `#2248` só se não repetir.
3. `#2286`/`#1443` têm diagnóstico acima em `SofyNorms.kt` / `SofyNormsTv.kt` caso queiram decidir carência em dia de atualização.
4. `CasaHA.kt` e `ComandosIa.kt` já estão auditados para o próximo lote de `isNull` em JSON (nenhum código editado ainda).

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
