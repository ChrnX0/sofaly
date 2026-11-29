# Nightly emulator test (`sofaly-emulator`)

Escolha do Paulo (29/11/2026, opção A): todo dia, um Android TV 14 dentro de um container da Cloudflare instala o APK
mais novo da Release (o mesmo arquivo que as TVs baixam), abre cada tela do launcher, tira foto e procura crash. Não
usa a TV da Sala nem o notebook do Paulo.

- `container/` — imagem Ubuntu; `run.sh` baixa o SDK e a imagem Android TV na hora (~75 s), cria o AVD à mão, liga o
  emulador com KVM (a Cloudflare dá `/dev/kvm`, provado em 27/11/2026: boot em ~36 s), instala, abre as telas e manda
  fotos, crashes e `report.json` ao Worker.
- `src/index.js` — Worker + Durable Object `Emulator` (classe `Container`). Guarda as rodadas no R2
  `sofaly-emulator-runs`. Rotas e token no topo do arquivo.
- Custo: instância `standard-4` (~US$0,40/h). Uma rodada leva ~15 min; o container morre sozinho em 40 min.

## Publicar

Dentro de `server/emulator`: `npm install`, `npx wrangler r2 bucket create sofaly-emulator-runs` (uma vez),
`npx wrangler secret put EMULATOR_TOKEN` (uma vez; cópia em `C:\Users\rockx\.sofaly\emulator-token.txt`),
`npx wrangler deploy`. Precisa de Docker na máquina que publica (o wrangler monta a imagem).
Rodada manual: `POST /v1/run` com `Authorization: Bearer <token>`. A diária só liga com `NIGHTLY = "1"`.

## Pegadinhas já encontradas (não redescobrir)

- `yes | sdkmanager --licenses` e o `avdmanager` travam no container: gravar o hash da licença e o `config.ini` à mão.
- Um Durable Object cru deixa o container morrer entre pedidos; a classe `Container` mantém vivo até `sleepAfter`.
- Imagem nova só vale para instância nova (rollout gradual).
