#!/usr/bin/env bash
# nginx 뒤에 Tomcat 두 대를 두고 인스턴스 이름과 세션 확인이 맞는지 본다. 먼저 verify-matrix.sh를 실행해 war를 만들어야 한다.
# 세션 복제를 껐을 때는 "잃음", 켰을 때는 한 대를 강제로 내려도 "유지됨"이 나와야 한다.
set -euo pipefail
cd "$(dirname "$0")/.."

verify() {
  # name과 dir은 종료할 때 trap에서 쓰므로 local로 두지 않는다
  local image=$1 war=$2 n body port saver
  name=javalab-ha-$(tr -c 'a-z0-9\n' - <<<"$image")
  dir=$(mktemp -d)
  trap 'docker rm -f "$name-lb" "$name-1" "$name-2" >/dev/null 2>&1 || true; docker network rm "$name" >/dev/null 2>&1 || true; rm -rf "$dir"' EXIT
  fail() { echo "FAIL $image $(basename "$war"): $1"; docker logs --tail 30 "$name-1" 2>&1 | sed 's/^/    /' >&2; exit 1; }
  [ -f "$war" ] || { echo "FAIL $image: $war 없음"; exit 1; }

  docker network create "$name" >/dev/null
  cat >"$dir/javalab.xml" <<'X'
<Context docBase="/opt/javalab/javalab.war">
  <Parameter name="spring.config.additional-location" value="file:/opt/javalab/javalab.yml"/>
</Context>
X
  cat >"$dir/default.conf" <<'X'
upstream was {
  zone was 64k;
  server was1:8080 max_fails=1 fail_timeout=30s;
  server was2:8080 max_fails=1 fail_timeout=30s;
}
server {
  listen 80;
  location / {
    proxy_pass http://was;
    proxy_connect_timeout 1s;
    proxy_set_header Host $http_host;
  }
}
X
  for n in 1 2; do
    mkdir "$dir/app$n"
    cp "$war" "$dir/app$n/javalab.war"
    printf 'chaos:\n  instance-name: WAS%s\n' "$n" >"$dir/app$n/javalab.yml"
    docker create --name "$name-$n" --network "$name" --network-alias "was$n" --memory 768m "$image" >/dev/null
    docker cp -q "$dir/app$n" "$name-$n:/opt/javalab"
    docker start "$name-$n" >/dev/null
    docker exec "$name-$n" mkdir -p conf/Catalina/localhost
    docker cp -q "$dir/javalab.xml" "$name-$n:/usr/local/tomcat/conf/Catalina/localhost/javalab.xml"
  done
  docker create --name "$name-lb" --network "$name" -p 127.0.0.1::80 nginx:alpine >/dev/null
  docker cp -q "$dir/default.conf" "$name-lb:/etc/nginx/conf.d/default.conf"
  docker start "$name-lb" >/dev/null
  port=$(docker port "$name-lb" 80 | sed 's/.*://')

  call() { # 메서드, 경로, JSON 본문(선택)
    curl -s -m 10 -X "$1" -b "$dir/cookies" -c "$dir/cookies" -H 'X-Chaos-Client: verify' \
      ${3:+-H 'Content-Type: application/json' -d "$3"} "http://127.0.0.1:$port/javalab/$2" || true
  }
  field() { grep -oE "\"$1\":\"[^\"]*\"" <<<"$2" | cut -d'"' -f4; }
  # 두 서버가 모두 응답할 때까지 기다린다. nginx가 잠시 뺀 서버도 돌아와야 한다
  both_up() {
    for _ in $(seq 90); do
      body=$(for _ in 1 2 3 4; do call GET api/system/info | grep -oE '"instance":"WAS[12]"' || true; done | sort -u | wc -l)
      [ "$body" -eq 2 ] && return 0; sleep 1
    done; return 1
  }
  checks() { for _ in $(seq "$1"); do body=$(call GET api/web/session); echo "$(field instance "$body") $(field state "$body") $(field value "$body")"; done | sort -u; }

  both_up || fail "두 서버가 번갈아 응답하지 않음"
  body=$(curl -s -o /dev/null -D - "http://127.0.0.1:$port/javalab/")
  grep -qiE '^X-Chaos-Instance: WAS[12]' <<<"$body" || fail "응답 헤더에 이름이 없음"
  for n in home.js ha.js; do
    curl -sf -o /dev/null "http://127.0.0.1:$port/javalab/$n" || fail "화면 파일이 열리지 않음: $n"
  done
  saver=$(field savedBy "$(call POST api/web/session '{"value":"cart-3"}')")
  body=$(checks 6)
  [ "$body" = "$(printf '%s\n' "$saver KEPT cart-3" "WAS$((3 - ${saver#WAS})) LOST " | sort)" ] || fail "복제가 없을 때의 결과가 다름: $body"

  # 기본값(비동기)은 값 변경이 세션 생성보다 먼저 도착해 값이 사라질 때가 있어, 받은 것을 확인하는 6으로 한다
  for n in 1 2; do
    docker exec "$name-$n" sed -i 's#\(<Engine [^>]*>\)#\1<Cluster className="org.apache.catalina.ha.tcp.SimpleTcpCluster" channelSendOptions="6"/>#' conf/server.xml
  done
  # 두 대를 동시에 시작하면 세션 목록을 주고받는 순서가 엇갈려 복제가 안 될 때가 있다. 운영처럼 한 대씩 시작한다
  docker stop -t 5 "$name-1" "$name-2" >/dev/null
  for n in 1 2; do
    docker start "$name-$n" >/dev/null
    for _ in $(seq 90); do
      docker exec "$name-$n" bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080' 2>/dev/null && break; sleep 1
    done
  done
  both_up || fail "세션 복제를 켠 뒤 두 서버가 응답하지 않음"
  rm -f "$dir/cookies"
  saver=$(field savedBy "$(call POST api/web/session '{"value":"cart-4"}')")
  sleep 1
  body=$(checks 6)
  [ "$body" = "$(printf 'WAS1 KEPT cart-4\nWAS2 KEPT cart-4')" ] || fail "복제를 켰는데 유지되지 않음: $body"
  # 호출 버튼은 어느 서버가 받든 같은 세션을 쓰고, 복제된 세션은 두 서버 모두에서 한 개로 세야 한다
  body=$(for _ in 1 2 3 4; do call POST api/web/session/call | grep -oE '"state":"[A-Z_]+"'; done | sort -u)
  [ "$body" = '"state":"KEPT"' ] || fail "호출 버튼이 세션을 이어받지 않음: $body"
  body=$(for _ in 1 2 3 4; do call GET api/system/info | grep -oE '"active":[0-9]+'; done | sort -u)
  [ "$body" = '"active":1' ] || fail "세션 수가 다름: $body"
  docker kill "$name-${saver#WAS}" >/dev/null
  body=$(checks 6)
  [ "$body" = "WAS$((3 - ${saver#WAS})) KEPT cart-4" ] || fail "저장한 서버를 내린 뒤 유지되지 않음: $body"
  echo "OK $image $(basename "$war")"
}

if [ $# -eq 0 ]; then
  set -- tomcat:9.0-jdk17 build/matrix/gradle-javalab-boot2-java11.war \
    tomcat:10.1-jdk21 build/matrix/gradle-javalab-boot3-java17.war \
    tomcat:11.0-jdk21 build/matrix/gradle-javalab-boot4-java17.war
fi
pids=()
while [ $# -gt 0 ]; do (verify "$1" "$2") & pids+=($!); shift 2; done
status=0
for pid in "${pids[@]}"; do wait "$pid" || status=1; done
exit $status
