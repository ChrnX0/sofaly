# Perfil de compilação do uso real (04/12/2026)

`app/src/main/baseline-prof.txt` diz ao Android quais métodos compilar antes de usar (AOT, `speed-profile`).
Até 04/12 ele tinha 4 linhas com curinga (`br/paulo/tvlauncher/**` e `kotlin/**`): o app inteiro era compilado,
e o código mapeado pesava no PSS da HOME. Agora ele traz o que a Sala de fato usou, mais o descanso e o player inteiros.

## Medido na Sala (v485908, processo novo, mesma hora)

| | perfil antigo (curinga) | perfil do uso real |
|---|---|---|
| Code (PSS) | 31,8 MB | 17,8 MB |
| .dex mmap | 18,1 MB | 4,9 MB |
| TOTAL PSS | 103,2 MB | 90,6 MB |
| abertura a frio (processo → 1º desenho) | 0,84 s / 0,83 s | 1,02 s / 0,77 s |
| HOME 10 voltas p50 / p90 / p99 | 16-18 / 22-25 / 38-46 ms (5 rodadas) | 18 / 21 / 28 ms (1 rodada) |
| quadros com atraso (gfxinfo) | 51-76 % | 76 % |

A fluidez ficou dentro do ruído do perfil antigo. Depois que o build com o perfil novo entrar na Sala, medir de novo
(3 rodadas). Se alguma medida piorar fora do ruído, volta o arquivo antigo.

## Como regenerar

1. Na TV, com a tela livre: `pm art clear-app-profiles tv.sofaly.launcher`, `cmd package compile -m verify -f tv.sofaly.launcher`
   e `am broadcast -n tv.sofaly.launcher/br.paulo.tvlauncher.ControleShizukuAdbReceiver -a br.paulo.tvlauncher.REINICIAR`.
   O processo novo roda sem código compilado, e o ART anota o que é usado.
2. Usar a HOME (setas) e abrir as telas principais (`EXTRAS --es o tela --es classe <Activity>`), voltando à HOME.
3. Esperar ~1 min e rodar `pm dump-profiles --dump-classes-and-methods tv.sofaly.launcher`. O texto fica em
   `/data/misc/profman/tv.sofaly.launcher-primary.prof.txt`.
4. Compilar localmente o MESMO commit da versão instalada, com as mesmas flags do Release (a Sala usa as partes:
   `-Psplits`), e conferir que os nomes do dex batem com o APK publicado (`dexdump` dos dois, só descritores e nomes).
5. `python3 -I scripts/profile-deobfuscate.py app/build/outputs/mapping/release/mapping.txt <perfil da TV> app/src/main/baseline-prof.txt`.
   Métodos que o R8 mudou sem deixar rastro no mapa viram a classe inteira.
   Depois, pôr de volta no topo as 10 linhas de curinga da HOME (`HomeProfileRulesTest.REGRAS`, classe `L...;` e
   métodos `HSPL...;->**(**)**`): o teste falha sem elas.
6. Restaurar a TV: `pm art clear-app-profiles`, `am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n tv.sofaly.launcher/androidx.profileinstaller.ProfileInstallReceiver`,
   `cmd package compile -m speed-profile -f tv.sofaly.launcher` e o REINICIAR.

## HOME inteira compilada (08/12/2026)

A fase 5 da refatoração G tirou o corpo da HOME da MainActivity para arquivos novos (HomeCreate, HomeResumePause,
HomeCrossRefresh...). O perfil de 04/12 nomeia métodos pela classe antiga, então esse código ficou fora do AOT.
Abertura a frio na Sala 612 ms (v492210, perfil curinga antigo) contra 715 ms (v492235), 8 aberturas de
cada, ambas compiladas (a ligação entre as duas coisas se confirma medindo este build). Agora o topo do arquivo compila com curinga MainActivity, `Home*` do pacote raiz, o pacote `home`,
`LauncherApp` e `observer`, sem depender do arquivo onde o código mora (`HomeProfileRulesTest`).
