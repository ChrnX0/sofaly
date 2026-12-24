#!/usr/bin/env bash
# Confere, logo antes de mesclar um PR, que ele ainda compila e passa nos testes JVM em cima da main DE AGORA.
#
# Por quê (02/12/2026): o CI de um PR testa o PR mesclado na main do momento em que rodou. Com merges a cada poucos
# minutos, a main anda antes do merge. O #1109 tirou o "import android.content.Context" do PinNaTela.kt; o #1107, mesclado
# 2 min depois do CI do #1109 rodar, passou a usar Context ali. O git juntou os dois sem conflito, o CI dos dois estava
# verde e a main parou de compilar (:ui:compileReleaseKotlin). Este script fecha esse buraco: se a main andou desde a base
# que o CI testou, compila a junção (PR + main atual) e roda os testes JVM dela antes do merge.
# Testes desde 08/12/2026: o #1566 (CI verde sobre uma main sem o #1565) compilou junto com a main, e a suíte JVM da
# junção ficou vermelha (5 testes); a main quebrou e o build de teste não saiu.
#
# Uso: scripts/merge-gate.sh <número do PR> [--ci | --local]
#   --ci     compila e testa no GitHub Actions (workflow merge-gate.yml) e espera o resultado (~12-16 min). É o padrão quando esta
#            máquina não tem Android SDK (ANDROID_HOME). Precisa só de gh (REST) e git.
#   --local  compila e testa aqui (JDK 21 + Android SDK; ~10-15 min com 4 núcleos).
#   Sai 0 = pode mesclar; 1 = não mescle (não compila, teste falhou, conflito, ou a main mexeu nos mesmos arquivos depois do teste:
#   rode de novo); 2 = erro de uso, rede ou CI.
# Compila código e testes Kotlin de todos os módulos e roda testReleaseUnitTest (sem -Ptelas: as fotos ficam no CI do PR).
set -u
pr=${1:?"uso: scripts/merge-gate.sh <PR> [--ci | --local]"}
modo=${2:-}
case "$pr" in *[!0-9]*) echo "merge-gate: PR inválido: $pr"; exit 2 ;; esac
raiz=$(cd "$(dirname "$0")/.." && pwd)
repo=${GITHUB_REPOSITORY:-ChrnX0/sofaly}
cd "$raiz" || exit 2
if [ -z "$modo" ]; then
  if [ -n "${ANDROID_HOME:-}" ] && [ -d "${ANDROID_HOME:-/nada}" ]; then modo=--local; else modo=--ci; fi
fi

agora_main() { gh api "repos/$repo/commits/main" --jq .sha; }
agora_head() { gh api "repos/$repo/pulls/$pr" --jq .head.sha; }
# Os arquivos do PR (nome novo e, se mudou de lugar, o antigo), página por página: nas sessões em nuvem o --paginate para
# calado na primeira.
arquivos_do_pr() {
  local n=1 pagina
  while :; do
    pagina=$(gh api "repos/$repo/pulls/$pr/files?per_page=100&page=$n" --jq '(length), (.[] | .filename, (.previous_filename // empty))') || return 1
    [ -n "$pagina" ] || return 1
    printf '%s\n' "$pagina" | tail -n +2
    [ "$(printf '%s\n' "$pagina" | head -1)" -lt 100 ] && return 0
    n=$((n + 1))
  done
}

# A main está vermelha? Na main só o build do commit mais novo roda (os outros são cancelados), então uma quebra some
# da vista assim que outro merge entra. Procura o último build da main que chegou ao fim (sucesso ou falha).
ultimo=$(gh api "repos/$repo/actions/workflows/release.yml/runs?branch=main&event=push&status=completed&per_page=20" \
  --jq '[.workflow_runs[] | select(.conclusion=="success" or .conclusion=="failure")][0] | "\(.conclusion) \(.head_sha)"')
case "$ultimo" in
  failure*) echo "merge-gate: ATENÇÃO: o último build completo da main falhou (commit ${ultimo#failure }). Só mescle se este PR é a correção." ;;
esac

# Depois de compilar: a main andou de novo enquanto isso? Se os commits novos mexem em arquivos do PR, a junção testada
# já não é a que vai entrar: rode de novo. Se não mexem, o risco que sobra é o de sempre (o CI da main confere).
conferir_depois() {
  local testada=$1 cabeca=$2 main_ag head_ag
  # Resposta que não veio não é "nada mudou" (24/12/2026): com a API fora do ar o compare voltava vazio e o gate dizia
  # "a main andou, mas em outros arquivos" sem ter conferido nada. Agora é erro de rede (sai 2): rode de novo.
  main_ag=$(agora_main) && head_ag=$(agora_head) && [ -n "$main_ag" ] && [ -n "$head_ag" ] \
    || { echo "merge-gate: não consegui ler a main ou o PR depois do teste (rede). Rode de novo."; exit 2; }
  if [ "$head_ag" != "$cabeca" ]; then
    echo "merge-gate: o PR #$pr recebeu commits novos durante a conferência ($cabeca -> $head_ag). Rode de novo."; return 1
  fi
  [ "$main_ag" = "$testada" ] && return 0
  local comuns da_main do_pr
  da_main=$(gh api "repos/$repo/compare/$testada...$main_ag" --jq '(.files | length), (.files[] | .filename, (.previous_filename // empty))') \
    && [ -n "$da_main" ] && do_pr=$(arquivos_do_pr) && [ -n "$do_pr" ] \
    || { echo "merge-gate: não consegui ler o que mudou na main durante o teste (rede). Rode de novo."; exit 2; }
  # O compare lista no máximo 300 arquivos: na lista cheia o que ficou de fora não foi conferido.
  if [ "$(printf '%s\n' "$da_main" | head -1)" -ge 300 ]; then
    echo "merge-gate: a main mudou 300 arquivos ou mais durante a conferência; não dá para comparar. Rode de novo."; return 1
  fi
  da_main=$(printf '%s\n' "$da_main" | tail -n +2)
  comuns=$(comm -12 <(printf '%s\n' "$da_main" | grep . | sort -u) <(printf '%s\n' "$do_pr" | grep . | sort -u))
  if [ -n "$comuns" ]; then
    echo "merge-gate: a main andou durante a conferência e mexeu em arquivos deste PR:"; echo "$comuns" | head -20
    echo "merge-gate: rode de novo."; return 1
  fi
  echo "merge-gate: a main andou durante a conferência, mas em outros arquivos."
}

if [ "$modo" = --ci ]; then
  head=$(agora_head) || exit 2
  desde=$(date -u -d '-2 min' +%Y-%m-%dT%H:%M:%SZ)
  gh api -X POST "repos/$repo/actions/workflows/merge-gate.yml/dispatches" -f ref=main -f "inputs[pr]=$pr" \
    || { echo "merge-gate: não consegui disparar o workflow merge-gate.yml"; exit 2; }
  run=""
  for _ in $(seq 1 30); do
    sleep 10
    run=$(gh api "repos/$repo/actions/workflows/merge-gate.yml/runs?event=workflow_dispatch&created=%3E%3D$desde&per_page=30" \
      --jq "[.workflow_runs[] | select(.display_title==\"merge-gate #$pr\")] | sort_by(.created_at) | last | .id // empty")
    [ -n "$run" ] && break
  done
  [ -z "$run" ] && { echo "merge-gate: o workflow não apareceu em 5 min"; exit 2; }
  echo "merge-gate: compilando no CI: https://github.com/$repo/actions/runs/$run"
  fim=""
  for _ in $(seq 1 180); do   # até 45 min
    fim=$(gh api "repos/$repo/actions/runs/$run" --jq 'select(.status=="completed") | .conclusion')
    [ -n "$fim" ] && break
    sleep 15
  done
  [ -z "$fim" ] && { echo "merge-gate: o CI não terminou em 45 min"; exit 2; }
  job=$(gh api "repos/$repo/actions/runs/$run/jobs" --jq '.jobs[0].id')
  # O log do job nem sempre está pronto no segundo em que o run termina (o GitHub dá 502): tenta de novo, até ~2 min.
  log_do_job() {
    local t
    for _ in $(seq 1 8); do
      t=$(gh api "repos/$repo/actions/jobs/$1/logs" 2>/dev/null) && [ -n "$t" ] && { printf '%s\n' "$t"; return 0; }
      sleep 15
    done
    return 1
  }
  linha=$(log_do_job "$job" | grep -oE "merge-gate: testado main=[0-9a-f]{40} head=[0-9a-f]{40}" | head -1)
  testada=$(printf '%s' "$linha" | sed -E 's/.*main=([0-9a-f]+).*/\1/'); cabeca=$(printf '%s' "$linha" | sed -E 's/.*head=([0-9a-f]+)/\1/')
  if [ "$fim" != success ]; then
    # Qual passo falhou: "Juntar" (conflito), "Compilar" (não compila) e "Testar" (teste falhou) são do PR; o resto é do gate.
    passo=$(gh api "repos/$repo/actions/jobs/$job" --jq '[.steps[] | select(.conclusion=="failure")][0].name // ""')
    erros=$(log_do_job "$job" | grep -v '36;1m' | grep -v '##\[group\]' \
      | grep -E ' e: |##\[error\]|What went wrong| FAILED$' -A2 | cut -c30- | head -30)
    echo "$erros"
    # Compilar sem erro do compilador nem do Gradle no log (ex.: exit 126 do ./gradlew) = falha do gate, não do PR.
    case "$passo" in Compilar*) printf '%s' "$erros" | grep -qE "^e: |What went wrong" || passo="$passo (sem erro de compilação)" ;; esac
    # Testar sem nenhum teste FAILED no log (ex.: o runner morreu) = falha do gate, não do PR.
    case "$passo" in Testar*) printf '%s' "$erros" | grep -q " FAILED" || passo="$passo (sem teste falhado)" ;; esac
    case "$passo" in
      *"sem erro de compilação"*|*"sem teste falhado"*) echo "merge-gate: o próprio gate falhou ($passo), não o PR. Detalhes: https://github.com/$repo/actions/runs/$run"; exit 2 ;;
      Juntar*) echo "merge-gate: o PR #$pr tem conflito com a main atual. Detalhes: https://github.com/$repo/actions/runs/$run"; exit 1 ;;
      Compilar*) echo "merge-gate: a junção do PR #$pr com a main NÃO compila. Detalhes: https://github.com/$repo/actions/runs/$run"; exit 1 ;;
      Testar*) echo "merge-gate: a junção do PR #$pr com a main compila, mas os testes JVM FALHAM. Detalhes: https://github.com/$repo/actions/runs/$run"; exit 1 ;;
      *) echo "merge-gate: o próprio gate falhou (passo: ${passo:-?}, $fim), não o PR. Detalhes: https://github.com/$repo/actions/runs/$run"; exit 2 ;;
    esac
  fi
  [ -z "$testada" ] && { echo "merge-gate: verde, mas não achei no log o que foi testado"; exit 2; }
  conferir_depois "$testada" "$cabeca" || exit 1
  echo "merge-gate: a junção do PR #$pr com a main $testada compila e passa nos testes JVM; pode mesclar."
  exit 0
fi

# --local
# Dois fetch separados: com dois refs no mesmo fetch, FETCH_HEAD aponta para o primeiro (a main), não para o PR.
git fetch -q origin main || { echo "merge-gate: fetch da main falhou"; exit 2; }
main=$(git rev-parse origin/main)
git fetch -q origin "refs/pull/$pr/head" || { echo "merge-gate: fetch do PR falhou"; exit 2; }
head=$(git rev-parse FETCH_HEAD)

# A base que o CI do PR testou: o passo de checkout do job "build" escreve "Merge <head> into <base>".
testada=""
run=$(gh api "repos/$repo/actions/workflows/release.yml/runs?event=pull_request&head_sha=$head&per_page=1" --jq '.workflow_runs[0] | select(.conclusion=="success") | .id')
# Só o CI que terminou VERDE serve de atalho (24/12/2026): antes bastava ter rodado sobre a main atual, mesmo vermelho.
if [ -n "$run" ]; then
  job=$(gh api "repos/$repo/actions/runs/$run/jobs" --jq '.jobs[] | select(.name=="build") | .id' | head -1)
  [ -n "$job" ] && testada=$(gh api "repos/$repo/actions/jobs/$job/logs" 2>/dev/null \
    | grep -oE "Merge $head into [0-9a-f]{40}" | head -1 | awk '{print $4}')
fi
if [ "$testada" = "$main" ]; then
  echo "merge-gate: o CI testou o PR #$pr sobre a main atual ($main); pode mesclar."
  exit 0
fi
echo "merge-gate: o CI testou sobre ${testada:-?}, a main agora é $main. Compilando e testando a junção aqui..."

dir=$(mktemp -d)
trap 'cd "$raiz"; git worktree remove --force "$dir" >/dev/null 2>&1; rm -rf "$dir"' EXIT
git worktree add -q --detach "$dir" "$main" || exit 2
[ -f local.properties ] && cp local.properties "$dir/"
cd "$dir" || exit 2
if ! git -c user.name=merge-gate -c user.email=merge-gate@localhost merge -q --no-edit "$head" >/dev/null; then
  echo "merge-gate: o PR #$pr tem conflito com a main atual."
  exit 1
fi
if bash ./gradlew compileReleaseKotlin compileReleaseUnitTestKotlin testReleaseUnitTest --no-daemon -q --max-workers=2 \
     -Dorg.gradle.jvmargs=-Xmx3g > "$dir.log" 2>&1; then
  rm -f "$dir.log"
  conferir_depois "$main" "$head" || exit 1
  echo "merge-gate: a junção do PR #$pr com a main $main compila e passa nos testes JVM; pode mesclar."
  exit 0
fi
grep -E "^e: |error:|What went wrong| FAILED$" -A2 "$dir.log" | head -40
echo "merge-gate: a junção do PR #$pr com a main atual NÃO compila ou NÃO passa nos testes JVM (log: $dir.log)."
exit 1
