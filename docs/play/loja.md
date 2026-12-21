# Página da loja

> **Atenção (08/12/2026):** este arquivo descreve a Play ENXUTA (decisão de 18/11, trocada em 07/12 pela versão COMPLETA).
> O que vale hoje é `core/.../PlayPolicy.kt` (KEPT_ON_PLAY) e, para a ficha e o Data safety completos, os arquivos
> `play-loja/{ficha-completa-en-pt,data-safety-completo,riscos-play-completo}.md` nos arquivos do projeto.
> Onde este texto disser que IPTV, add-ons de stream, leitura do código de pareamento, virar dono pela TV, Shizuku oficial,
> delegação do Device Owner, TV ao vivo oficial ou congelar como dono NÃO existem na Play, está desatualizado.

Texto do teste fechado, em dia com a ficha de 03/12/2026 (a versão da Play sai sem venda, tudo liberado: nada de planos aqui).
As 16 línguas completas ficam nos arquivos do projeto (`play-loja/ficha-16-idiomas.md`); aqui só en-US e pt-BR, que servem de base.
Limites da Play: nome 30, curta 80, completa 4.000. Traduções além de en-US e pt-BR são sem revisão de falante nativo.

- **Slogan:** "Aconchego na sua TV." ("Cozy time on your TV.", Paulo 27/11/2026)
- **Categoria:** Personalização (launcher). Classificação: Livre. Sem anúncios.
- **Créditos obrigatórios na página:** "Sofaly uses Trakt but is not endorsed or certified by Trakt." ·
  "Subtitles provided by OpenSubtitles.com" · dados de cidades GeoNames (CC BY 4.0).

## Melhorias propostas (comparação com os launchers rivais, 03/12/2026) — ainda NÃO aplicadas

Base: páginas da Play de Projectivy, AT4K, Monet, Capybaba, Sideload Launcher e FLauncher (lidas em 03/12/2026).

- **Título:** `Sofaly: Android TV Launcher` (27) no lugar de `Sofaly: Cozy TV Launcher`: é a frase que se digita na busca.
- **Curta (en-US):** `Ad-free Android TV launcher: big text, weather, family help, photo screensaver.` (79). Todos os rivais fortes
  dizem "ad-free" de cara; nós não dizíamos.
- **Longa:** bloco "Your home, your way" (pacotes de ícones, mover/empilhar/ocultar/renomear apps, fundo próprio em foto,
  GIF ou vídeo, entradas HDMI, abrir um app ao ligar, backup trancado, perfis com PIN, 27 idiomas, tamanho do texto).
  Cada linha foi conferida **no código** de `main` em 03/12/2026 e existe na variante Play; **falta conferir no APK**.
  Ressalva: na Play o pacote de ícones não é "congelado" (continua na lista de apps). Não citar religar botões do
  controle, TV ao vivo, Shizuku, VPN nem instalar APK. Entradas HDMI só aparecem em TV com entrada (não em stick).
- **Capturas:** de 6 para 8-10 (ícones, fundo/tema, perfil de criança com PIN, menu do OK em um app). Rivais têm 10-36.

## en-US

- **Nome:** Sofaly: Cozy TV Launcher
- **Curta:** Cozy Android TV launcher: big text, family help, weather and photo screensaver.

**Completa:**

```
Cozy time on your TV.

Sofaly replaces your Google TV home screen with one that is easy to read, easy to use and nice to come home to. Big letters, few buttons, your apps in the order you choose, and no ads.

✔ A HOME SCREEN THAT IS EASY ON THE EYES
• Big, clear text and a single bar with your apps, in the order you choose
• Themes that apply to the whole system: Glass, Colored glass, Tiles and Cozy
• A smart island at the top that shows what matters now: the next appointment, an alarm, the music playing, a note from the family
• Clock and the weather of your city, with the chance of rain hour by hour

✔ A SCREENSAVER YOU WILL ACTUALLY WATCH
• Your own photos and videos, from the TV or a USB drive, with the time and the weather
• Optional: shows the song that is playing, in the same spirit as the island

✔ HELP FROM FAMILY (OPTIONAL)
• Help request: the person at home agrees on the TV, then can ask the family for help by holding a button
• Nothing is sent unless they press it.
• A phone panel on your home network to set the TV up without the remote

✔ ALARMS, REMINDERS AND NOTES
• Alarms and reminders on the TV itself, with a large notice on the screen
• Leave a note on the TV for the people at home

✔ PRIVATE BY DESIGN
• No ads, no account with us, no tracking of what you watch
• Settings and photos stay on the TV

ACCESSIBILITY SERVICE
Google TV's own launcher has priority over any other, so the HOME button would always go back to it. Sofaly asks, with a clear message on the TV, to use Android's accessibility service only to receive the HOME button, to let long presses open your favourite apps and to let the family's remote help reach the TV. It does not read what other apps show, stores no text and sends nothing out of the TV. It stays off unless you agree and turn it on.

Sofaly uses Trakt but is not endorsed or certified by Trakt. Subtitles provided by OpenSubtitles.com. City data: GeoNames (CC BY 4.0).
```

## pt-BR

- **Nome:** Sofaly: tela inicial da TV
- **Curta:** Launcher aconchegante para TV: letras grandes, ajuda da família, clima e fotos.

**Completa:**

```
Aconchego na sua TV.

A Sofaly troca a tela inicial da sua TV Google por uma mais fácil de ler, fácil de usar e boa de ver quando você chega em casa. Letras grandes, poucos botões, seus apps na ordem que você escolher e sem anúncios.

✔ UMA TELA INICIAL QUE DESCANSA A VISTA
• Texto grande e claro e uma barra única com seus apps, na ordem que você escolher
• Temas que valem no sistema todo: Vidro, Vidro colorido, Azulejos e Aconchego
• Uma ilha inteligente no alto mostra o que importa agora: o próximo compromisso, um despertador, a música que toca, um recado da família
• Relógio e clima da sua cidade, com a chance de chuva hora a hora

✔ UM PROTETOR DE TELA QUE DÁ VONTADE DE OLHAR
• Suas fotos e vídeos, da TV ou de um pendrive, com a hora e o clima
• Opcional: mostra a música que está tocando, no mesmo espírito da ilha

✔ AJUDA DA FAMÍLIA (OPCIONAL)
• Pedido de ajuda: quem mora na casa aceita na TV, e pode chamar a família segurando um botão
• Nada sai sem a pessoa apertar.
• Painel no celular, na rede de casa, para arrumar a TV sem controle remoto

✔ DESPERTADOR, LEMBRETES E RECADOS
• Despertador e lembretes na própria TV, com aviso grande na tela
• Deixe um recado na TV para quem mora na casa

✔ PRIVADA DE FÁBRICA
• Sem anúncios, sem conta nossa e sem rastrear o que você assiste
• Configurações e fotos ficam na TV

SERVIÇO DE ACESSIBILIDADE
O launcher da própria TV Google tem prioridade sobre qualquer outro, então o botão HOME voltaria sempre para ele. A Sofaly pede, com um aviso claro na TV, para usar o serviço de acessibilidade do Android só para receber o botão HOME, para que um toque longo abra seus apps favoritos e para que o controle remoto da família chegue à TV. Ele não lê o que os outros apps mostram, não guarda texto e não envia nada para fora da TV. Fica desligado até você concordar e ligar.

Sofaly uses Trakt but is not endorsed or certified by Trakt. Subtitles provided by OpenSubtitles.com. City data: GeoNames (CC BY 4.0).
```
