#!/usr/bin/env bash
# 빌드 조합을 Docker에서 빌드, 테스트, 실행해 확인한다.
#   scripts/verify-matrix.sh          세대별 대표 조합 (빠름)
#   scripts/verify-matrix.sh full     전체 32개 조합
#   JOBS=2 scripts/verify-matrix.sh full    동시 실행 수 조정 (기본 4)
# 산출물은 build/matrix, 로그는 build/matrix/logs에 남는다.
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-quick}" in
  # 묶음 = Java:도구:Boot 세대:패키징. 한 묶음은 컨테이너 하나에서 차례로 실행한다.
  quick) lanes="8:gradle:2:war 17:maven:3:jar,war 21:gradle:4:war" ;;
  full)  lanes=""
         for tool in gradle maven; do
           lanes="$lanes 17:$tool:2,3,4:jar,war 21:$tool:2,3,4:jar,war 8:$tool:2:jar,war 11:$tool:2:jar,war"
         done ;;
  *) echo "사용법: $0 [quick|full]" >&2; exit 2 ;;
esac

out="$PWD/build/matrix"
rm -rf "$out"
mkdir -p "$out/logs"
export SRC="$PWD" OUT="$out"

run_lane() {
  IFS=: read -r java tool boots packagings <<<"$1"
  local log="$OUT/logs/java$java-$tool.log"
  # 캐시를 묶음마다 나눠 동시 쓰기 충돌을 피한다
  if ! docker run --rm --memory 2g -v "$SRC:/src:ro" -v "$OUT:/out" \
      -v "chaoslab-cache-$tool-$java:/cache" "eclipse-temurin:$java-jdk" \
      bash /src/scripts/verify-lane.sh "$java" "$tool" "$boots" "$packagings" >"$log" 2>&1; then
    echo "FAIL java$java $tool: 묶음이 중단됨. $log" >>"$log"
  fi
  grep -E '^(OK|FAIL) ' "$log"
}
export -f run_lane

printf '%s\n' $lanes | xargs -P "${JOBS:-4}" -I{} bash -c 'run_lane {}' | tee "$out/result.txt"

ok=$(grep -c '^OK ' "$out/result.txt" || true)
fail=$(grep -c '^FAIL ' "$out/result.txt" || true)
echo "통과 $ok, 실패 $fail"
[ "$fail" -eq 0 ]
