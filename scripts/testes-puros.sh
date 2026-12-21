#!/usr/bin/env bash
# Roda os testes JVM que NÃO dependem do Android, sem SDK e sem Gradle (ex.: na nuvem, sem o PC de build). 09/11/2026.
# Baixa uma vez o compilador Kotlin (mesma versão do projeto) e os jars de teste para $CACHE e compila cada teste
# só com os arquivos de que ele precisa (compilar todos os "puros" juntos falha: alguns usam o Config, que é Android).
# Uso: bash scripts/testes-puros.sh [NomeDoTeste]   (da raiz do repo; sem nome, roda todos)
set -euo pipefail
RAIZ="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="${CACHE:-$HOME/.cache/tv-launcher-testes}"
KOTLIN=2.2.20
MAVEN=https://maven-central.storage-download.googleapis.com/maven2   # espelho: o Maven Central às vezes dá 429
M="$RAIZ/app/src/main/kotlin/br/paulo/tvlauncher"
MC="$RAIZ/core/src/main/kotlin/br/paulo/tvlauncher"   # módulo :core (refatoração G, 27/11/2026): lógica pura
MM=("$RAIZ"/modules/*/src/main/kotlin/br/paulo/tvlauncher)   # módulos de área (:weather, :media, :listen, :system, :ui)
T="$RAIZ/app/src/test/kotlin/br/paulo/tvlauncher"

mkdir -p "$CACHE"
if [ ! -x "$CACHE/kotlinc/bin/kotlinc" ]; then
  curl -sSfL -o "$CACHE/kc.zip" "https://github.com/JetBrains/kotlin/releases/download/v$KOTLIN/kotlin-compiler-$KOTLIN.zip"
  (cd "$CACHE" && unzip -qo kc.zip && rm kc.zip)
fi
for j in junit/junit/4.13.2/junit-4.13.2.jar org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar org/json/json/20240303/json-20240303.jar; do
  [ -f "$CACHE/$(basename $j)" ] || curl -sSfL -o "$CACHE/$(basename $j)" "$MAVEN/$j"
done
CP="$CACHE/junit-4.13.2.jar:$CACHE/hamcrest-core-1.3.jar:$CACHE/json-20240303.jar"

# teste -> arquivos de produção que ele usa (acrescente aqui quando um teste novo for puro)
declare -A FONTES=(
  [RetroLibraryTest]="RetroLibrary"
  [ControleLatenciaTest]="ControleLatencia"
  [FimDoVideoTest]="FimDoVideo"
  [DocumentIdsTest]="DocumentIds"
  [DicasClimaTest]="DicasClima"
  [AppStorageTest]="AppStorageRules MenuApp AppIdentity"
  [MenuAppTest]="MenuApp AppIdentity"
  [BarraIlhaTest]="BarraIlha CruzLogica"
  [PainelHttpTest]="PainelHttp PainelSeguranca PanelSessions JsonSeguro"
  [PainelSegurancaTest]="PainelSeguranca PanelSessions PainelHttp JsonSeguro"
  [PrimeiraConfigTest]="PainelSeguranca PanelSessions PainelHttp JsonSeguro"
  [McpAutorizacaoTest]="McpAutorizacao"
  [McpProtocoloTest]="McpProtocolo"
  [PainelHtmlTest]=""
  [StringWhitespaceTest]=""
  [ConfirmacoesTest]="Confirmacoes"
  [CertificadoX509Test]="CertificadoX509"
  [PaginaCertificadoTest]="PaginaCertificado PainelHttp PainelSeguranca PanelSessions JsonSeguro"
  [DriveRegrasTest]="DriveRegras BackupNoturnoRegras"
  [CanalAtualizacaoTest]="CanalAtualizacao"
  [TeclaFalsaTest]="TeclaFalsa"
  [RoteiroConferenciaTest]="RoteiroConferencia"
  [LgNetcastTest]="LgNetcast"
  [AcordarComLgTest]="LgNetcast"
  [FrasesAppsTest]="FrasesApps"
  [BuscaOutrosAppsTest]="BuscaOutrosApps"
  [GuiaExtraTest]="GuiaExtra"
  [MeuTimeAdianteTest]="MeuTimeAdiante"
  [EnsaioRestauracaoTest]="EnsaioRestauracao CofreBackup"
  [TextoNaTvTest]="TextoNaTv"
  [WifiVisitaQrTest]="WifiVisitaQr"
  [UsoLocalRegrasTest]="UsoLocalRegras"
  [TendenciaDiscoTest]="TendenciaDisco"
  [HistoricoAvisosTest]="HistoricoAvisos"
  [AberturaSerieTest]="AberturaSerie"
  [CompartilharTest]="Compartilhar McpPoderRegras Recado"
  [PacoteDivididoTest]="PacoteDividido"
  [DiarioRegrasTest]="DiarioRegras"
  [CaixaComandoTest]="CaixaComando"
  [ProximoJogoTest]="ProximoJogo MeuTimeAdiante"
  [TurmaDiscordTest]="TurmaDiscord"
  [AtalhosVozTest]="AtalhosVoz"
  [PausaAoVivoTest]="PausaAoVivo"
  [PerfilDadosTest]="PerfilDados EnsaioRestauracao CofreBackup"
  [PerfilCriancaTest]="PerfilCrianca"
  [AutoDesligarRegraTest]="AutoDesligarRegra"
  [ObserverCoreTest]="ObserverCore ObserverBaseline"
  [ObserverBaselineTest]="ObserverCore ObserverBaseline"
  [ObserverHabitTest]="ObserverHabit ManutencaoNoturna"
  [ObserverPicoTest]="ObserverPico ObserverCore ObserverBaseline"
  [ObserverMorningTest]="ObserverMorning ObserverCore ObserverBaseline"
  [ObserverPackagesTest]="ObserverPackages FichasComunidade"
  [ObserverTrialTest]="ObserverTrial"
  [AppProfileTest]="AppProfile"
  [SofyBusTest]="SofyBus"
  [SofyRulesTest]="SofyRules"
  [SofyAiChainTest]="SofyAi SofyRepair SofyBus"
  [SofyFleetTest]="SofyFleet SofyRepair SofyBus"
  [SofyRecipesTest]="SofyRecipes SofyFleet SofyRepair SofyBus"
  [SofySelfCheckTest]="SofySelfCheck"
  [DropCauseTest]="DropCause"
  [ControllerBatteryTest]="ControllerBattery"
  [SofyNightTest]="SofyNight"
  [SofyPolicyTest]="SofyPolicy ObserverCore ObserverBaseline NaoPerturbe"
  [SofyMotionTest]="SofyMotion SofyPolicy ObserverCore ObserverBaseline NaoPerturbe"
  [SofyStringsTest]="SofyMotion SofyPolicy ObserverCore ObserverBaseline NaoPerturbe"
  [TraducoesFaltandoTest]=""
  [OnDemandTest]="OnDemand"
  [GoogleHomeTrimTest]="GoogleHomeTrim"
  [StorageModeRulesTest]="StorageModeRules"
  [AcmeClientTest]="AcmeClient CertificadoX509"
  [PublicCertRulesTest]="PublicCertRules AcmeClient CertificadoX509"
)

falhou=0
cd "$RAIZ/app"   # o PainelHtmlTest lê src/main/assets com caminho relativo, como no Gradle
for teste in "${!FONTES[@]}"; do
  [ -n "${1:-}" ] && [ "$teste" != "$1" ] && continue   # "bash scripts/testes-puros.sh AcmeClientTest" roda só um
  saida="$CACHE/out-$teste"; rm -rf "$saida"
  # Desde a refatoração de 21/11/2026 os fontes moram em subpacotes (observer/, home/...): acha cada um pelo nome.
  arquivos=("$T/$teste.kt" "$RAIZ/core/src/shared/kotlin/br/paulo/tvlauncher/JsonText.kt"); for f in ${FONTES[$teste]}; do arquivos+=("$(find "$M" "$MC" "${MM[@]}" -name "$f.kt" | head -1)"); done
  "$CACHE/kotlinc/bin/kotlinc" "${arquivos[@]}" -cp "$CP" -d "$saida" -nowarn 2>&1 | grep -v JAVA_TOOL_OPTIONS || true
  if java -cp "$saida:$CP:$CACHE/kotlinc/lib/kotlin-stdlib.jar" org.junit.runner.JUnitCore "br.paulo.tvlauncher.$teste" > "$saida.log" 2>&1; then
    echo "ok     $teste: $(grep -E '^OK' "$saida.log")"
  else
    echo "FALHOU $teste (detalhes em $saida.log)"; falhou=1
  fi
done
exit $falhou
