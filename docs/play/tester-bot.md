# Bot do grupo de testadores (Telegram)

Feito em 03/12/2026 para o teste fechado da Play (12 testadores por 14 dias seguidos). Código em
`server/api/src/telegram.js`; resumo diário no repo privado `sofaly-trafego` (`data/teste-fechado/`).

## O que ele faz

| Quem | O quê |
|---|---|
| Testador escreve no grupo | A mensagem (12+ letras) vira relato `tester` na fila particular (`/v1/reports`), limpa como os relatos da TV, e o bot marca com 👀. O testador vira um código (`tg-` + hash), sem nome nem @. |
| `/relato <texto>` | Igual, e o bot responde "Recebido, nº N". |
| `/instalar` | Passo a passo: entrar na lista, aceitar o teste na Play, instalar na TV, ficar 14 dias. |
| `/status` | O mesmo health profundo do monitor (`/v1/health?deep=1`), em palavras. |
| Pessoa entra no grupo | Boas-vindas apontando para o `/instalar`. |
| Sexta 18:00 (Brasília) | 3 enquetes anônimas (uso, estabilidade, recomendaria). Só com `TESTER_POLLS = 1`. |
| Versão de teste | Workflow "Avisar testadores" (à mão, depois de subir na Play) posta o que mudou. O "Build e Release" com `canal=teste` também posta, só com a variável `TESTER_NEWS = 1`. |
| Todo dia 06:37 | `sofaly-trafego` grava o resumo de ontem: mensagens, testadores, relatos das TVs, enquete, casas. |

Cota: 30 relatos por testador por dia (`DAILY.tester` em `quota.js`). No grupo o Telegram aceita no máximo 20
mensagens por minuto do bot; por isso mensagem comum ganha reação, não resposta.

## Configurar (só o Paulo; o token nunca vai para chat, git ou issue)

1. **Criar o bot.** No Telegram, conversa com o @BotFather: `/newbot`, um nome (ex.: Sofaly Teste) e um usuário
   terminado em `bot`. Ele mostra o token: guarde só no gerenciador de senhas.
2. **Deixar o bot ler o grupo.** No @BotFather: `/setprivacy`, escolha o bot, `Disable`. Se o bot já estava num grupo,
   tire e ponha de novo (o Telegram só aplica assim). Ser administrador do grupo também resolve.
3. **Comandos no menu** (opcional). No @BotFather: `/setcommands`, escolha o bot e cole:
   ```
   instalar - Como entrar no teste e instalar na TV
   relato - Mandar um relato e receber o número
   status - O servidor do Sofaly está funcionando?
   ```
4. **Segredos no Worker.** No Dell, dentro de `server/api` (nunca fora dela, ver `server/README.md`):
   ```
   npx wrangler secret put TELEGRAM_BOT_TOKEN        (cole o token do passo 1)
   npx wrangler secret put TELEGRAM_WEBHOOK_SECRET   (cole uma senha nova: só letras, números, _ e -)
   npx wrangler secret put TELEGRAM_ANNOUNCE_TOKEN   (outra senha nova)
   ```
   Para gerar cada senha: `node -e "console.log(require('crypto').randomBytes(32).toString('base64url'))"`.
   Se `REPORTS_TOKEN` ainda não existir no Worker, crie do mesmo jeito (é ele que o resumo diário usa).
5. **Publicar a API** (o merge na main já publica pelo Workers Builds; ou `npm run deploy` em `server/api`).
6. **Ligar o webhook** (no PowerShell do Dell, com o token e a senha do passo 4):
   ```powershell
   $token = Read-Host "Token do bot"; $segredo = Read-Host "TELEGRAM_WEBHOOK_SECRET"
   Invoke-RestMethod -Method Post -Uri "https://api.telegram.org/bot$token/setWebhook" -ContentType "application/json" `
     -Body (@{ url = "https://api.sofaly.tv/v1/telegram/webhook"; secret_token = $segredo; allowed_updates = @("message", "poll") } | ConvertTo-Json)
   ```
   Resposta esperada: `ok : True`.
7. **Id do grupo.** Crie o grupo e, ANTES do `/id`, transforme-o em supergrupo (Editar > Histórico do chat para novos
   membros: Visível): grupo novo nasce básico (id `-4...`) e vira supergrupo sozinho quando o bot vira administrador,
   quando liga tópicos ou passa de 200 membros, e aí o id muda. Adicione o bot e mande `/id` no grupo: o bot responde
   `TELEGRAM_GROUP_ID = -100...`. Se o grupo virar supergrupo depois, o bot responde no grupo novo o id novo (mesmo
   formato) e o log do Worker mostra "TELEGRAM_GROUP_ID mudou"; troque a variável, senão ele fica mudo.
   Na Cloudflare: Workers > sofaly-api > Settings > Variables and Secrets > Add, tipo Text, nome `TELEGRAM_GROUP_ID`,
   valor o número (com o sinal de menos). Fica no painel por causa do `keep_vars` (o deploy do merge não apaga).
8. **Opcionais no mesmo lugar** (tipo Text): `TELEGRAM_BOT_NAME` (o usuário do bot, sem @: ignora comandos de outros
   bots), `TESTER_JOIN_URL` (link do Grupo do Google dos testadores, se a lista da Play for por grupo),
   `TESTER_POLLS = 1` (liga as enquetes de sexta).
9. **GitHub.** Em `ChrnX0/sofaly`: secret `TELEGRAM_ANNOUNCE_TOKEN` (mesmo valor do passo 4) e, se quiser o aviso
   automático no Release de teste, variável `TESTER_NEWS = 1`. Em `ChrnX0/sofaly-trafego`: secret `REPORTS_TOKEN`
   (mesmo valor do Worker).

## Testar sem postar no grupo

- Actions > Avisar testadores > Run workflow com "Só mostrar" marcado: imprime o texto no log.
- `/status` e `/instalar` no privado com o bot: respondem sem gravar nada.
