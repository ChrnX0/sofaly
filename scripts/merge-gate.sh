#!/usr/bin/env bash
# Confere, logo antes de mesclar um PR, que ele ainda compila em cima da main DE AGORA.
#
# Por quê (02/12/2026): o CI de um PR testa o PR mesclado na main do momento em que rodou. Com merges a cada poucos
# minutos, a main anda antes do merge. O #1109 tirou o "import android.content.Context" do PinNaTela.kt; o #1107, mesclado
# 2 min depois do CI do #1109 rodar, passou a usar Context ali. O git juntou os dois sem conflito, o CI dos dois estava
# verde e a main parou de compilar (:ui:compileReleaseKotlin). Este script fecha esse buraco sem gastar minuto do Actions:
# se a main andou desde a base que o CI testou, compila aqui a junção (PR + main atual) antes do merge.
#
# Uso: scripts/merge-gate.sh <número do PR> [base testada]
#   sai 0 = pode mesclar; 1 = a junção não compila (atualize o branch com a main e espere o CI); 2 = erro de uso/rede.
# Precisa de gh (REST), git, JDK e Android SDK (ANDROID_HOME). Leva alguns minutos (compilação Kotlin de todos os módulos,
# código e testes); não roda os testes.
set -u
pr=${1:?"uso: scripts/merge-gate.sh <PR> [base testada]"}
raiz=$(cd "$(dirname "$0")/.." && pwd)
repo=${GITHUB_REPOSITORY:-ChrnX0/sofaly}
cd "$raiz" || exit 2

git fetch -q origin main "refs/pull/$pr/head" || { echo "merge-gate: fetch falhou"; exit 2; }
main=$(git rev-parse origin/main)
head=$(git rev-parse FETCH_HEAD)

# A main está vermelha? Na main só o build do commit mais novo roda (os outros são cancelados), então uma quebra some
# da vista assim que outro merge entra. Procura o último build da main que chegou ao fim (sucesso ou falha).
ultimo=$(gh api "repos/$repo/actions/workflows/release.yml/runs?branch=main&event=push&status=completed&per_page=20" \
  --jq '[.workflow_runs[] | select(.conclusion=="success" or .conclusion=="failure")][0] | "\(.conclusion) \(.head_sha)"')
case "$ultimo" in
  failure*) echo "merge-gate: ATENÇÃO: o último build completo da main falhou (commit ${ultimo#failure }). Só mescle se este PR é a correção." ;;
esac

# A base que o CI testou: o passo de checkout do job "build" escreve "Merge <head> into <base>".
testada=${2:-}
if [ -z "$testada" ]; then
  run=$(gh api "repos/$repo/actions/workflows/release.yml/runs?event=pull_request&head_sha=$head&per_page=1" --jq '.workflow_runs[0].id // empty')
  if [ -n "$run" ]; then
    job=$(gh api "repos/$repo/actions/runs/$run/jobs" --jq '.jobs[] | select(.name=="build") | .id' | head -1)
    [ -n "$job" ] && testada=$(gh api "repos/$repo/actions/jobs/$job/logs" 2>/dev/null \
      | grep -oE "Merge $head into [0-9a-f]{40}" | head -1 | awk '{print $4}')
  fi
fi
if [ "$testada" = "$main" ]; then
  echo "merge-gate: o CI testou o PR #$pr sobre a main atual ($main); pode mesclar."
  exit 0
fi
echo "merge-gate: o CI testou sobre ${testada:-?}, a main agora é $main. Compilando a junção..."

dir=$(mktemp -d)
trap 'cd "$raiz"; git worktree remove --force "$dir" >/dev/null 2>&1; rm -rf "$dir"' EXIT
git worktree add -q --detach "$dir" "$main" || exit 2
[ -f local.properties ] && cp local.properties "$dir/"
cd "$dir" || exit 2
if ! git -c user.name=merge-gate -c user.email=merge-gate@localhost merge -q --no-edit "$head" >/dev/null; then
  echo "merge-gate: o PR #$pr tem conflito com a main atual."
  exit 1
fi
if bash ./gradlew compileReleaseKotlin compileReleaseUnitTestKotlin --no-daemon -q --max-workers=2 \
     -Dorg.gradle.jvmargs=-Xmx3g > "$dir.log" 2>&1; then
  echo "merge-gate: a junção do PR #$pr com a main atual compila; pode mesclar."
  rm -f "$dir.log"; exit 0
fi
grep -E "^e: |error:|What went wrong" -A2 "$dir.log" | head -40
echo "merge-gate: a junção do PR #$pr com a main atual NÃO compila (log: $dir.log)."
exit 1
