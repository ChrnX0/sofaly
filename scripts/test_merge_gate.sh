#!/usr/bin/env bash
# Testa o fim do scripts/merge-gate.sh (a conferência depois do teste no CI) com um "gh" de mentira: o gate só pode dizer
# "pode mesclar" quando CONSEGUIU conferir. Uso: bash scripts/test_merge_gate.sh   (sai 1 se algo falhou; ~2 s)
set -u
gate=${1:-"$(cd "$(dirname "$0")" && pwd)/merge-gate.sh"}
dir=$(mktemp -d); trap 'rm -rf "$dir"' EXIT
A=$(printf 'a%.0s' {1..40}); B=$(printf 'b%.0s' {1..40}); C=$(printf 'c%.0s' {1..40})   # A: main testada; B: main nova; C: PR
# O gh de mentira: responde pelo caminho pedido. CASO muda o que acontece DEPOIS do teste. A primeira leitura do PR é a de
# antes do disparo; a da main só acontece depois.
cat > "$dir/gh" <<GH
#!/usr/bin/env bash
u="\$*"
case "\$u" in
  *release.yml/runs*) echo "success $A" ;;
  *dispatches*) exit 0 ;;
  *merge-gate.yml/runs*) echo 77 ;;
  *runs/77/jobs*) echo 88 ;;
  *runs/77*) echo success ;;
  *jobs/88/logs*) echo "merge-gate: testado main=$A head=$C" ;;
  *commits/main*) [ "\$CASO" = main_fora ] && exit 1; [ "\$CASO" = parada ] && echo $A || echo $B ;;
  *compare/*) case "\$CASO" in compare_fora) exit 1 ;; cheia) echo 300; echo x.kt ;; mesmo) echo 1; echo pagina2.kt ;; *) echo 1; echo outro.kt ;; esac ;;
  *'files?per_page=100&page=2'*) echo 1; echo pagina2.kt ;;
  *'files?per_page=100&page='*) echo 100; for i in \$(seq 1 100); do echo "f\$i.kt"; done ;;
  *pulls/9/files*) for i in \$(seq 1 100); do echo "f\$i.kt"; done ;;
  *pulls/9*) echo $C ;;
  *) echo "gh de mentira: não conheço: \$u" >&2; exit 1 ;;
esac
GH
printf '#!/bin/sh\nexit 0\n' > "$dir/sleep"
chmod +x "$dir/gh" "$dir/sleep"
ruim=0
caso() {   # nome, saída esperada, o que o texto tem de dizer
  local saida rc
  saida=$(CASO=$1 PATH="$dir:$PATH" bash "$gate" 9 --ci 2>&1); rc=$?
  if [ "$rc" = "$2" ] && printf '%s' "$saida" | grep -q "$3"; then echo "ok: $1 (sai $rc)"
  else ruim=1; echo "FALHOU: $1: saiu $rc, esperado $2 com \"$3\""; printf '%s\n' "$saida" | tail -3; fi
}
caso parada 0 'pode mesclar'
caso outros 0 'em outros arquivos'
caso mesmo 1 'mexeu em arquivos deste PR'      # o arquivo em comum está na 2ª página do PR
caso cheia 1 '300 arquivos'
caso main_fora 2 'rede'
caso compare_fora 2 'rede'
exit $ruim
