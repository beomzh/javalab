#!/usr/bin/env bash
# 외장 Tomcat 9, 10.1, 11에 war를 올려 확인한다. 먼저 verify-matrix.sh를 실행해 war를 만들어야 한다.
# 같은 war를 두 번 배포한다. 하나는 war만 넣어 모든 기능이 되는지, 하나는 설정 파일이 그 앱에만 적용되는지 본다.
set -euo pipefail
cd "$(dirname "$0")/.."

verify() {
  # name과 dir은 종료할 때 trap에서 쓰므로 local로 두지 않는다
  local image=$1 war=$2 port body
  name=javalab-verify-$(tr -c 'a-z0-9\n' - <<<"$image")
  dir=$(mktemp -d)
  trap 'docker rm -f "$name" >/dev/null 2>&1 || true; rm -rf "$dir"' EXIT
  fail() { echo "FAIL $image $(basename "$war"): $1"; docker logs --tail 40 "$name" 2>&1 | sed 's/^/    /' >&2; exit 1; }
  [ -f "$war" ] || { echo "FAIL $image: $war 없음"; exit 1; }

  mkdir "$dir/webapps" "$dir/other"
  # javalab: war 파일 하나만 webapps에 넣는다. 설정이 없어도 모든 기능이 돼야 한다
  cp "$war" "$dir/webapps/javalab.war"
  # other: 설정 파일을 쓰고, JVM을 함께 쓴다고 설정한다. 제어 포트가 겹쳐도 떠야 하므로 일부러 바꾸지 않는다
  cp "$war" "$dir/other/other.war"
  printf 'chaos:\n  instance-name: LAB1\n  exclusive-jvm: false\n  outbound:\n    allowed-hosts: ["10.0.0.5"]\n' >"$dir/other/other.yml"
  cat >"$dir/other.xml" <<'X'
<Context docBase="/opt/other/other.war">
  <Parameter name="spring.config.additional-location" value="file:/opt/other/other.yml"/>
</Context>
X
  docker create --name "$name" --memory 1g -p 127.0.0.1::8080 "$image" >/dev/null
  docker cp -q "$dir/webapps/javalab.war" "$name:/usr/local/tomcat/webapps/javalab.war"
  docker cp -q "$dir/other" "$name:/opt/other"
  docker start "$name" >/dev/null
  docker exec "$name" mkdir -p conf/Catalina/localhost
  port=$(docker port "$name" 8080 | sed 's/.*://')

  call() { # 메서드, 경로, JSON 본문(선택)
    curl -s -m 40 -X "$1" -H 'X-Chaos-Client: verify' \
      ${3:+-H 'Content-Type: application/json' -d "$3"} "http://127.0.0.1:$port/$2" || true
  }
  code() { # 경로, 메서드(선택). X-Chaos-Client 헤더 없이 부른다
    curl -s -m 5 -X "${2:-GET}" --path-as-is -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/$1" || true
  }
  info() { call GET "$1/api/system/info"; }
  wait_for() { # 경로, 포함할 문자열
    for _ in $(seq 60); do body=$(info "$1"); [[ $body == *"$2"* ]] && return 0; sleep 1; done; return 1
  }
  wait_for javalab '"deployment":"EXTERNAL_WAS"' || fail "앱이 뜨지 않음"
  [[ $body == *'"profiles":[]'* && $body == *'"sharedJvm":false'* ]] || fail "기본 설정이 다름: $body"
  [[ $body == *'"contextPath":"/javalab"'* ]] || fail "컨텍스트 경로가 다름: $body"
  [[ $body == *'"available":true'* ]] || fail "제어 포트가 열리지 않음: $body"
  docker cp -q "$dir/other.xml" "$name:/usr/local/tomcat/conf/Catalina/localhost/other.xml"
  wait_for other '"deployment":"EXTERNAL_WAS"' || fail "옆 앱이 뜨지 않음"
  [[ $body == *'"instance":"LAB1"'* && $body == *'"sharedJvm":true'* ]] || fail "설정 파일이 적용되지 않음: $body"
  body=$(info javalab); [[ $body != *LAB1* && $body == *'"sharedJvm":false'* ]] || fail "설정이 옆 앱에 샘: $body"
  body=$(info other)
  [[ $body == *'"available":false'* ]] || fail "제어 포트 충돌을 알리지 않음: $body"
  [ "$(code javalab/api/reset POST)" = 403 ] || fail "다른 사이트의 페이지에서 부를 수 있음"
  [[ $(info javalab) =~ \"addresses\":\[\"[0-9.]+\" && $(info javalab) =~ \"memoryUsed\":[0-9]+ && $(info javalab) =~ \"systemCpu\":[0-9] ]] || fail "서버 IP나 사용량이 나오지 않음"
  # grep -q로 바로 받으면 다 받기 전에 끊겨 curl이 실패할 수 있다
  body=$(curl -sf "http://127.0.0.1:$port/javalab/") && [[ $body == *"<title>javalab"* ]] || fail "대시보드가 열리지 않음"

  # 호출 수신 경로만 헤더 없이 열리고, 그 경로를 거쳐 다른 API로 갈 수 없어야 한다
  [ "$(code javalab/hook/pay)" = 200 ] || fail "설정 없이 호출을 받지 못함"
  body=$(curl -sI "http://127.0.0.1:$port/javalab/app.js"); [[ $body == *no-cache* ]] || fail "브라우저에 예전 화면이 남을 수 있음"
  [[ $(call PUT javalab/api/hook/pay/rule '{"sequence":[{"status":202}]}') == *'"success":true'* ]] || fail "규칙이 저장되지 않음"
  [ "$(code javalab/hook/pay/1)" = 202 ] || fail "정한 응답을 돌려주지 않음"
  local path
  for path in hook/pay/../../api/reset 'hook/pay/..;/..;/api/reset' hook/pay/%2e%2e/%2e%2e/api/reset 'hook;x/../api/reset' hook/pay/..%2f..%2fapi/reset; do
    [[ $(code "javalab/$path" POST) =~ ^40[034]$ ]] || fail "헤더 없이 들어감: $path"
  done
  [[ $(call POST javalab/api/call/send '{"url":"http://127.0.0.1:8080/javalab/hook/pay"}') == *'"status":202'* ]] || fail "자기 자신을 호출하지 못함"
  [[ $(call POST javalab/api/call/send '{"url":"http://169.254.169.254/"}') == *TARGET_NOT_ALLOWED* ]] || fail "메타데이터 주소를 호출함"
  # 주소를 적지 않은 앱은 어디든, 적은 앱은 그곳에만 접속한다
  [[ $(call POST javalab/api/call/send '{"url":"http://127.0.0.1:1/"}') == *CONNECT_REFUSED* ]] || fail "설정 없이 다른 주소를 부르지 못함"
  [[ $(call POST other/api/call/send '{"url":"http://127.0.0.1:1/"}') == *TARGET_NOT_ALLOWED* ]] || fail "허용하지 않은 주소를 호출함"
  # 실제 DB는 없지만 Tomcat 포트에 붙여 드라이버를 모두 올린다. 내릴 때 드라이버가 남지 않는지 보려는 것이다
  local vendor
  for vendor in postgres mysql mariadb oracle; do
    body=$(call POST javalab/api/conn/targets "{\"id\":\"$vendor\",\"type\":\"JDBC\",\"vendor\":\"$vendor\",\"host\":\"127.0.0.1\",\"port\":8080,\"database\":\"x\",\"username\":\"x\",\"password\":\"x\"}")
    [[ $body == *'"success":true'* ]] || fail "화면에서 DB를 추가하지 못함: $body"
  done
  [[ $(call POST javalab/api/conn/targets '{"id":"mongo","type":"MONGO","host":"127.0.0.1","port":8080,"database":"x"}') == *'"success":true'* ]] || fail "MongoDB를 추가하지 못함"
  body=$(call POST javalab/api/conn/test-all)
  [[ $body == *'"target":"primary"'*'"target":"mongo"'* && $body != *NoClassDefFound* && $body != *'"errorType":"OTHER"'*ClassNotFound* ]] || fail "연결 점검 실패: $body"
  [[ $(call POST 'javalab/api/call/fault-server?mode=HANG&minutes=5') == *'"state":"RUNNING"'* ]] || fail "고장 서버가 시작되지 않음"
  [[ $(call POST 'javalab/api/conn/monitor?intervalSeconds=30&minutes=5') == *'"state":"RUNNING"'* ]] || fail "감시가 시작되지 않음"

  # JVM을 함께 쓴다고 설정한 옆 앱에서는 JVM 전체에 영향을 주는 테스트가 막혀야 한다
  [[ $(call POST other/api/jvm/gc) == *PREFLIGHT_BLOCKED* ]] || fail "공용 JVM에서 강제 GC가 실행됨"
  [[ $(call POST 'other/api/jvm/heap/exhaust?maxMb=1') == *PREFLIGHT_BLOCKED* ]] || fail "공용 JVM에서 힙 고갈이 실행됨"
  for path in 'jvm/heap/leak?maxMb=20&intervalMs=0' 'jvm/direct?maxMb=16' 'thread/deadlock' 'thread/create?count=20' \
      'jvm/metaspace?maxClasses=100' 'io/disk/fill?sizeMb=1' 'thread/starve?count=5&seconds=50&controlPort=19090'; do
    body=$(call POST "javalab/api/$path")
    [[ $body == *'"state":"RUNNING"'* || $path == *disk* && $body == *PREFLIGHT_BLOCKED* ]] || fail "시작되지 않음: $path $body"
  done
  sleep 1
  [[ $(call GET javalab/api/jobs) == *'"occupied":5'* ]] || fail "컨텍스트 경로가 있을 때 WAS 스레드를 차지하지 못함"

  [[ $(docker exec "$name" curl -s http://127.0.0.1:19090/status) == *thread-starve-* ]] || fail "정한 제어 포트가 열리지 않음"
  ! docker exec "$name" curl -s -o /dev/null http://127.0.0.1:9090/ || fail "바꾸기 전 제어 포트가 남아 있음"

  # 부하를 켜 둔 채로 내려도 스레드와 제어 포트가 남지 않아야 한다
  [[ $(call POST 'javalab/api/cpu/spike?threads=1&seconds=60') == *'"state":"RUNNING"'* ]] || fail "CPU 부하가 시작되지 않음"

  sleep 7 # 감시가 드라이버 연결을 끝내고 쉬는 상태에서 내린다
  # war를 지우면 내려가고, 다시 넣으면 올라온다
  docker exec "$name" rm webapps/javalab.war
  for _ in $(seq 40); do
    # 내려가는 중에 요청을 보내면 그 요청이 남은 것으로 잡히므로, 풀린 폴더가 사라지는지로 본다
    docker exec "$name" test -d webapps/javalab || break; sleep 1
  done
  [[ $(info javalab) != *'"success":true'* ]] || fail "내려가지 않음"
  ! docker exec "$name" curl -s -o /dev/null http://127.0.0.1:19090/ || fail "내린 뒤에도 제어 포트가 남아 있음"
  [[ $(info other) == *'"success":true'* ]] || fail "내린 뒤 옆 앱이 응답하지 않음"
  # 복사하는 도중에 Tomcat이 읽지 않게 이름을 바꿔 넣는다
  docker exec "$name" sh -c 'cp /opt/other/other.war webapps/javalab.tmp && mv webapps/javalab.tmp webapps/javalab.war'
  wait_for javalab '"deployment":"EXTERNAL_WAS"' || fail "다시 배포되지 않음"
  [[ $body == *'"available":true'* ]] || fail "다시 배포한 뒤 제어 포트가 열리지 않음: $body"
  # 컨텍스트 파일로 올린 앱은 그 파일을 지우면 내려가고, war와 설정 파일은 남는다
  docker exec "$name" rm conf/Catalina/localhost/other.xml
  for _ in $(seq 40); do docker exec "$name" test -d webapps/other || break; sleep 1; done
  [[ $(info other) != *'"success":true'* ]] || fail "컨텍스트 파일을 지워도 내려가지 않음"
  docker exec "$name" test -f /opt/other/other.yml || fail "내릴 때 설정 파일이 삭제됨"
  if docker logs "$name" 2>&1 | grep -E -A25 'memory leak|failed to stop it|failed to unregister'; then
    fail "내릴 때 정리되지 않은 자원이 있음"
  fi
  echo "OK $image $(basename "$war")"
}

if [ "${1:-}" = one ]; then verify "$2" "$3"; exit; fi

war() { # 세대에 맞는 war 하나. 없으면 건너뛰지 않고 실패한다
  local found
  found=$(find build/matrix -maxdepth 1 -name "*-boot$1-java*.war" 2>/dev/null | sort | head -1)
  [ -n "$found" ] || { echo "FAIL boot$1 war가 없습니다. scripts/verify-matrix.sh를 먼저 실행하세요" >&2; return 1; }
  echo "$found"
}
boot2=$(war 2); boot3=$(war 3); boot4=$(war 4)
# Tomcat 이미지의 Java가 war의 Java 이상이어야 한다
printf '%s\n' "tomcat:9.0-jdk17 $boot2" "tomcat:10.1-jdk21 $boot3" "tomcat:11.0-jdk21 $boot4" |
  xargs -P 3 -L 1 "$0" one
