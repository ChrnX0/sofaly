# Formulário "Segurança dos dados" (rascunho para o Paulo conferir antes de enviar)

> **Atenção (08/12/2026):** este arquivo descreve a Play ENXUTA (decisão de 18/11, trocada em 07/12 pela versão COMPLETA).
> O que vale hoje é `core/.../PlayPolicy.kt` (KEPT_ON_PLAY) e, para a ficha e o Data safety completos, os arquivos
> `play-loja/{ficha-completa-en-pt,data-safety-completo,riscos-play-completo}.md` nos arquivos do projeto.
> Onde este texto disser que IPTV, add-ons de stream, leitura do código de pareamento, virar dono pela TV, Shizuku oficial,
> delegação do Device Owner, TV ao vivo oficial ou congelar como dono NÃO existem na Play, está desatualizado.

Base (revisto 24/11/2026): o app **não tem conta nossa nem anúncio**, e a única telemetria nossa é opcional e desligada de fábrica: "Ajudar outras casas" (`SofyFleet.kt` + `SofyCommunityTv.kt`, envio diário a api.sofaly.tv só depois do "Sim" na TV). Ela manda fabricante, modelo, plataforma e ABI da TV, versão do app, casos de conserto em listas fechadas (área, causa, tentativas, resultado), memória e rede em faixas, pacote e versão dos apps que travaram ou ficaram lentos e um código da casa que troca todo dia; nunca nome, rede, o que se assiste, a lista de apps nem texto livre. No formulário isso entra em Registros de falhas, Outros dados de desempenho e Apps instalados (opcionais, análise), e em Diagnóstico e Identificadores do aparelho (já obrigatórios por causa do ML Kit). Uma biblioteca do Google dentro do app (ML Kit, tradução de legenda) manda diagnóstico próprio à Google: ver as linhas "Identificadores do aparelho" e "Diagnóstico / falhas" (achado de 03/12/2026). Quase tudo vai direto da TV ao serviço
que a pessoa escolheu. O nosso servidor (api.sofaly.tv, Cloudflare Worker) só repassa pedidos a fornecedores cuja chave
não pode ir no APK: busca de podcasts (termo buscado → Podcast Index), texto e resumo de podcasts (áudio de podcast
público → Workers AI, sem retenção) e clima do Pro (coordenada arredondada a ~11 km → WeatherAPI). Nada disso fica
guardado com a pessoa identificada; o cache da borda guarda a resposta por lugar/termo, não por TV.
Pela regra da Play, dado que sai do aparelho para terceiro conta como "compartilhado" mesmo sem nós vermos; dado que só
passa pelo aparelho não conta como "coletado". Marquei de forma conservadora.

| Pergunta | Resposta | Por quê |
|---|---|---|
| Coleta ou compartilha dados? | **Sim** | login Google opcional, avisos à família por push, legendas com login do OpenSubtitles |
| Dados criptografados em trânsito? | **Sim** | só HTTPS/TLS (rede.xml proíbe texto puro fora da LAN) |
| A pessoa pode pedir para apagar? | **Sim** | apagar dados do app / desinstalar; contas são removidas nas Configurações |
| Localização aproximada | Compartilhada com o serviço de clima (coordenada da cidade) — funcionalidade do app, opcional? **Não** (sem ela não há clima) | MET Norway/Open-Meteo recebem a coordenada |
| Localização precisa | **Não** coletada (a TV usa a do Android só no aparelho; o clima recebe a da cidade) | no build da Play a coordenada sai arredondada para 2 casas (~1 km), `Localizacao.atual` |
| Informações pessoais: nome, e-mail | Coletados, opcional, funcionalidade do app (login Google) | ficam na TV |
| Fotos e vídeos | Não | a foto da tela do pedido de ajuda vai ao celular da família pelo painel da própria casa, não a terceiros |
| Atividade no app / histórico | Não | sem análise de uso; o "Uso da TV" fica na TV |
| Apps instalados / falhas / desempenho ("Ajudar outras casas") | **Coletados, opcionais** (desligado de fábrica), não compartilhados, finalidade: análise | pacote e versão só dos apps que travaram, casos de conserto em listas fechadas, memória e rede em faixas; ver o parágrafo de base |
| Registro de falhas ("Enviar relatórios de falhas", Sentry) | **Coletado, opcional** (desligado de fábrica, switch próprio, só com DSN no build) | só tipo da exceção, linhas de código, versão do app, modelo e Android; nunca a mensagem, nome, endereço, lista de apps ou o que a pessoa digita; sem conta nem id de usuário; máx. 10 por dia. **Ao preencher o formulário da Play: Falhas (Crash logs) e Diagnóstico = coletados, opcionais, não vendidos, processados pelo Sentry. Não publicado na Play; o Paulo preenche.** |
| Atividade no app: pesquisas no app (busca de podcasts) | **Coletado, processado de forma efêmera**, não compartilhado (Podcast Index age como prestador) | o termo vai ao api.sofaly.tv e dele ao Podcast Index; não é guardado |
| Localização aproximada (clima do Pro) | **Coletado, efêmero**, funcionalidade do app | coordenada arredondada a 0,1° (~11 km) vai ao api.sofaly.tv → WeatherAPI; cache de 30 min por lugar |
| Identificadores do aparelho | **Coletado** (ID por instalação, "não destinado a identificar pessoa ou aparelho"), **não compartilhado** com terceiros, finalidade: análise e diagnóstico; a pessoa não consegue desligar | ML Kit (`com.google.mlkit:translate`). Li em developers.google.com/ml-kit/android-data-disclosure (03/12/2026): a Google diz que cifra em HTTPS e não repassa a terceiros. Visto também no log da Sala: pedido a firebaselogging.googleapis.com numa instalação nova |
| Diagnóstico / falhas | **Coletado** pela biblioteca do Google, **não compartilhado**, finalidade: análise e diagnóstico; sem opção de desligar (não achei nenhuma na documentação) | ML Kit manda desempenho (latência), tipo de evento, códigos de erro, modelo e versão do Android, pacote e versão do app, e as línguas de tradução configuradas. O registro de erros do Sofaly continua só na TV; "Relatar problema" só se a pessoa enviar |
| IA da Sofy com a chave do dono (desligada sem chave) | **Compartilhado, opcional**, sem chave nada sai; finalidade: funcionalidade do app (conserto e conferência das telas) | a ficha do defeito e, uma vez por noite com a TV parada, o texto na tela da tela inicial e de até 3 telas nossas (até 80 linhas cada) vão direto da TV ao provedor que o dono escolheu, com a chave dele, MASCARADO antes de sair (títulos da agenda, nomes de pessoas e de contatos, títulos de filmes e séries viram ▢; só textos do app, números, horas e datas vão; `SofyPrivacy`); nunca passam pelo nosso servidor. Política: seção "Sofy's AI helper" (04/12/2026) |
| Certificado do painel (`*.<id>.lan.sofaly.tv`, Let's Encrypt) | Coletado de forma efêmera; o id aleatório da TV aparece nos registros públicos de certificados | enquanto o painel web está ligado; o endereço da rede de casa vai no nome da consulta de DNS do celular, nosso DNS não guarda registro (`server/dns` só loga a partida). Política: bullet "Panel padlock" |
| Navegador embutido, TV ao vivo oficial, cotações, alertas oficiais | Compartilhado com cada serviço (DuckDuckGo para a busca, player embutido do YouTube, Frankfurter, INMET no Brasil, NWS nos EUA com a coordenada a 2 casas) | o pedido da TV leva o IP; nada disso passa por nós. Política: lista "Online services the app contacts" |
| Mensagens (push à família) | Compartilhado, opcional | texto curto do aviso vai pelo serviço de push do navegador do celular |
| Compras | Coletado pela Google Play (não por nós) | o app só lê o plano |
| Vídeos (recado em vídeo, degrau 4) | Não (fica na TV) | opt-in de quem mora; vídeo de até 30 s mandado pela família pelo link da casa, guardado só na TV e apagado em 30 dias |
| Áudio (som no fone, degrau 4) | Não | o som do nosso player vai do aparelho para celulares da MESMA rede de casa, só enquanto a pessoa pede; não passa por servidor |
| App do celular: câmera e microfone (painel da TV dentro do app: "Câmera na TV", "Falar na TV", "Medir o som", "Calibrar a imagem", ler QR) | Não | pedidos só ao tocar no botão; imagem, voz ou só os números da medição vão do celular para a TV da própria casa (ou pela rede Tailscale da própria pessoa), nada passa por servidor nosso |
| Atividade (sessão junto / continuar em outra TV, degrau 4) | Não | opt-in "TVs da família": título, posição e pausa vão direto de uma TV da casa para outra da mesma conta Tailscale |

Política de privacidade: [privacidade-sofaly.md](privacidade-sofaly.md) publicada no site antes de enviar.
