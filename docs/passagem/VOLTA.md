# Passagem de volta (Antigravity -> Claude)

> Preenchido em 12/12/2026 (~01:00Z / 11/12 22:00 BRT), antes do retorno do Claude (segunda 14/12, 16h BRT).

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

## Deixado aberto

- **Nenhum PR ou branch meu ficou aberto.**
- Os PRs abertos que permanecem no repositório já existiam antes desta passagem (`#1960`, `#1408`, `#963`, `#512`, `#402`, `#399`, `#386`, `#237`, `#192`, `#168`, `#145`).

## O que foi testado e como

- **Painel web (`#2095`, `#2096`, `#2097`)**:
  - Sintaxe JS com `node --check` nos scripts novos/alterados e nos 26 `app/src/main/assets/painel/i18n-*.js`.
  - `scripts/padrao-visual.mjs --so painel --chrome /usr/bin/google-chrome`: 72 páginas medidas (computador e celular, escuro e claro), "Tudo no padrão".
  - Testes interativos em Chromium (Playwright) a `1280x800` e `390x844` em `pt-BR`, `en-US` e `ar` (RTL), verificando todos os fluxos, zero erro de console, zero estouro horizontal e alvo de toque mínimo `>= 44 px`.
  - Testes JVM no Gradle (`:app:testReleaseUnitTest`) para `PanelConnectedFamilyTest`, `PanelStorageTest`, `PanelAppChoicesTest`, `PainelI18nTest`, `PainelRotasTest`, `DestinoPainelTest`, `PlanosTest`, `StorageModeRulesTest`, `StorageBackupTest`, `AppsEscolhaRotulosTest`, `PapeisPainelTest`.
  - CI completa no GitHub Actions (incluindo job `navegador` nas 27 línguas) + `merge-gate.yml` verde em cada PR.
- **Caça a defeitos (`#2098`, `#2099`)**:
  - Todos os testes novos foram rodados **antes** das correções para comprovar as falhas exatas e **depois** das correções para comprovar passagem:
    - `#2098`: `PlayerArmazemCacaTest` (4/4 falharam antes, 4/4 verdes depois) + `ArmazemSemSobrescreverTest` + `TrocaEnderecoTest`.
    - `#2099`: `SincronizarFilmesTest` + `ServicosFilmesTest` (4/4 novos testes falharam antes, 4/4 verdes depois) + `SyncJsonTest` (>5000 variações) + `ServiceAuthJsonTest`.
  - CI completa + `merge-gate.yml` verde em ambos.

## Achados e decisões que dependem do Paulo

- **Remoção das telas antigas da TV (proposta "Forte")**: Família conectada (`#2095`), Armazenamento (`#2096`) e Apps de escolha (`#2097`) já têm paridade funcional no painel web, mas as Activities da TV foram mantidas intactas aguardando validação real na TV e aprovação do Paulo antes de qualquer remoção.
- **Paridade intencional em `SyncJsonTest` / `ServiceAuthJsonTest`**: ao auditar `SincronizarFilmes.traktLerItens`, notou-se que entradas `type: "season"` ou `"episode"` contendo objeto `show` caem no ramo `else` e são lidas como série, e que a string literal `"null"` em certos campos é mantida igual ao parser antigo. Como `SyncJsonTest` e `ServiceAuthJsonTest` travam essa paridade com `Antigo`, isso **não** foi alterado no `#2099`; se o Paulo/Claude quiserem endurecer `traktLerItens` contra `season`/`episode` com `show`, vale atualizar o contrato em `SyncJsonTest` juntos.
- **Sentry, clima, Cloudflare/Workers, workflows e Chromecast dos pais**: não foram tocados, conforme combinado.
- **Nota operacional de ambiente**: nesta VM remota o wrapper `gh` exige `--allow-escape-sequences` ao ler logs do Actions com códigos ANSI, então o `merge-gate.yml` foi disparado e conferido via `gh api` com a mesma checagem exata de `conclusion == success` e `merge-gate: testado main=<sha> head=<sha>` do `scripts/merge-gate.sh` (sem alterar workflows nem o script).

## Não verificado

- **Tarefa 4 — TV da Sala (instalar build de teste da `main` com `#2089`, reiniciar no mudo e medir segundos até a 1ª fala)**: **não verifiquei** — a VM remota não tem acesso à rede local e o MCP do Sofaly não estava carregado nesta sessão.
- **Testes em TV física**: não verifiquei `#2095` (Tailscale real e vídeos reais), `#2096` (pendrive físico real e cópia SMB real), `#2097` (Device Owner ativo em TV física), `#2098` (processo `:player` real) nem `#2099` (contas reais de Trakt, Simkl e MDBList).
- **Traduções nas 26 línguas**: conferidas por `PainelI18nTest` e pelo `navegador` da CI nas 27 línguas, mas **não verifiquei** com falantes nativos.

## Estado da Sala

- **Não mexi na TV da Sala** em nenhum momento desta passagem (nem instalação, nem reboot, nem volume, nem filmes). O estado dela continua o mesmo deixado antes da passagem (**não verifiquei** a versão instalada agora).
- Paro de mexer na `main` e na Sala a partir da mescla deste PR de passagem.
