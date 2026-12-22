#!/usr/bin/env bash
# 외장 Tomcat 9, 10.1, 11에 war를 올려 확인한다. 먼저 verify-matrix.sh를 실행해 war를 만들어야 한다.
# 같은 war를 두 번 배포해, 컨텍스트 파일의 설정이 한쪽에만 적용되는지 본다.
set -euo pipefail
cd "$(dirname "$0")/.."

verify() {
  # name과 dir은 종료할 때 trap에서 쓰므로 local로 두지 않는다
  local image=$1 war=$2 port body
  name=chaoslab-verify-$(tr -c 'a-z0-9\n' - <<<"$image")
  dir=$(mktemp -d)
  trap 'docker rm -f "$name" >/dev/null 2>&1 || true; rm -rf "$dir"' EXIT
  fail() { echo "FAIL $image $(basename "$war"): $1"; docker logs --tail 40 "$name" 2>&1 | sed 's/^/    /' >&2; exit 1; }
  [ -f "$war" ] || { echo "FAIL $image: $war 없음"; exit 1; }

  mkdir "$dir/app" "$dir/context"
  cp "$war" "$dir/app/chaos-lab.war"
  printf 'chaos:\n  exclusive-jvm: true\n' >"$dir/app/chaos-lab.yml"
  cat >"$dir/context/chaos-lab.xml" <<'X'
<Context docBase="/opt/chaos-lab/chaos-lab.war">
  <Parameter name="spring.profiles.active" value="chaos"/>
  <Parameter name="spring.config.additional-location" value="file:/opt/chaos-lab/chaos-lab.yml"/>
</Context>
X
  docker create --name "$name" --memory 1g -p 127.0.0.1::8080 "$image" >/dev/null
  docker cp -q "$dir/app" "$name:/opt/chaos-lab"
  docker cp -q "$dir/app/chaos-lab.war" "$name:/usr/local/tomcat/webapps/other.war"
  docker start "$name" >/dev/null
  docker exec "$name" mkdir -p conf/Catalina/localhost
  docker cp -q "$dir/context/chaos-lab.xml" "$name:/usr/local/tomcat/conf/Catalina/localhost/chaos-lab.xml"
  port=$(docker port "$name" 8080 | sed 's/.*://')

  info() { curl -s -m 5 "http://127.0.0.1:$port/$1/api/system/info" || true; }
  wait_for() { # 경로, 포함할 문자열
    for _ in $(seq 60); do body=$(info "$1"); [[ $body == *"$2"* ]] && return 0; sleep 1; done; return 1
  }
  wait_for chaos-lab '"deployment":"EXTERNAL_WAS"' || fail "앱이 뜨지 않음"
  [[ $body == *'"profiles":["chaos"]'* ]] || fail "컨텍스트 파일의 프로필이 적용되지 않음: $body"
  [[ $body == *'"sharedJvm":false'* ]] || fail "추가 설정 파일이 적용되지 않음: $body"
  [[ $body == *'"contextPath":"/chaos-lab"'* ]] || fail "컨텍스트 경로가 다름: $body"
  wait_for other '"deployment":"EXTERNAL_WAS"' || fail "옆 앱이 뜨지 않음"
  [[ $body == *'"profiles":[]'* && $body == *'"sharedJvm":true'* ]] || fail "설정이 옆 앱에 샘: $body"
  curl -sf "http://127.0.0.1:$port/chaos-lab/" | grep -q jvm-chaos-lab || fail "대시보드가 열리지 않음"

  # 컨텍스트 파일을 지우면 내려가고, 다시 넣으면 올라온다
  docker exec "$name" rm conf/Catalina/localhost/chaos-lab.xml
  for _ in $(seq 40); do
    [ "$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/chaos-lab/api/system/info")" = 404 ] && break; sleep 1
  done
  [[ $(info chaos-lab) != *'"success":true'* ]] || fail "내려가지 않음"
  [[ $(info other) == *'"success":true'* ]] || fail "내린 뒤 옆 앱이 응답하지 않음"
  docker exec "$name" test -f /opt/chaos-lab/chaos-lab.yml || fail "내릴 때 설정 파일이 삭제됨"
  docker cp -q "$dir/context/chaos-lab.xml" "$name:/usr/local/tomcat/conf/Catalina/localhost/chaos-lab.xml"
  wait_for chaos-lab '"profiles":["chaos"]' || fail "다시 배포되지 않음"
  if docker logs "$name" 2>&1 | grep -E 'memory leak|failed to stop it|failed to unregister'; then
    fail "내릴 때 정리되지 않은 자원이 있음"
  fi
  echo "OK $image $(basename "$war")"
}

m=build/matrix
if [ "${1:-}" = one ]; then verify "$2" "$3"; exit; fi
printf '%s\n' \
  "tomcat:9.0-jdk17 $(ls $m/*-boot2-java8.war | head -1)" \
  "tomcat:10.1-jdk21 $(ls $m/*-boot3-java*.war | head -1)" \
  "tomcat:11.0-jdk21 $(ls $m/*-boot4-java21.war | head -1)" |
  xargs -P 3 -L 1 "$0" one
