#!/usr/bin/env bash
# 실제 DB 컨테이너로 연결 점검을 확인한다. Docker, Java 17 이상, python3이 필요하다.
#   scripts/verify-db.sh <실행할 jar>
# KEEP=1이면 끝난 뒤 DB 컨테이너를 남겨 두고, 다음 실행에서 다시 쓴다.
set -euo pipefail

jar=${1:?실행할 jar 경로가 필요합니다}
password=lab-test-pw   # 이 스크립트가 띄우는 임시 DB에서만 쓴다
port=${PORT:-18099}
work=$(mktemp -d)
started=()
app=

cleanup() {
  [ -z "$app" ] || kill "$app" 2>/dev/null || true
  if [ -z "${KEEP:-}" ]; then
    for name in ${started[@]+"${started[@]}"}; do docker rm -f "$name" >/dev/null 2>&1 || true; done
  fi
  rm -rf "$work"
}
trap cleanup EXIT

db() {
  local name=chaoslab-db-$1; shift
  if [ -z "$(docker ps -q -f "name=^$name\$")" ]; then
    started+=("$name")
    docker run -d --rm --name "$name" "$@" >/dev/null
  fi
}
db postgres -p 127.0.0.1:25432:5432 -e POSTGRES_PASSWORD=$password -e POSTGRES_DB=lab postgres:16-alpine
db mysql -p 127.0.0.1:23306:3306 -e MYSQL_ROOT_PASSWORD=$password -e MYSQL_DATABASE=lab -e MYSQL_USER=app -e MYSQL_PASSWORD=$password mysql:8.4
db mariadb -p 127.0.0.1:23307:3306 -e MARIADB_ROOT_PASSWORD=$password -e MARIADB_DATABASE=lab mariadb:11
db mongo -p 127.0.0.1:27018:27017 -e MONGO_INITDB_ROOT_USERNAME=root -e MONGO_INITDB_ROOT_PASSWORD=$password mongo:7
db redis -p 127.0.0.1:26379:6379 redis:7-alpine redis-server --requirepass $password
db oracle -p 127.0.0.1:21521:1521 -e ORACLE_PASSWORD=$password gvenzl/oracle-free:23-slim-faststart

cat > "$work/application.yml" <<YML
chaos:
  home: $work/home
  control: { port: 0 }
  targets:
    - { id: postgres, type: JDBC, vendor: postgres, host: localhost, port: 25432, database: lab, username: postgres, password: $password }
    - { id: mysql, type: JDBC, vendor: mysql, host: localhost, port: 23306, database: lab, username: root, password: $password }
    - { id: mariadb, type: JDBC, vendor: mariadb, host: localhost, port: 23307, database: lab, username: root, password: $password }
    - { id: oracle, type: JDBC, vendor: oracle, host: localhost, port: 21521, database: FREEPDB1, username: system, password: $password }
    - { id: mongo, type: MONGO, host: localhost, port: 27018, database: admin, username: root, password: $password }
    - { id: redis, type: REDIS, host: localhost, port: 26379, password: $password }
    - { id: postgres-auth, type: JDBC, vendor: postgres, host: localhost, port: 25432, database: lab, username: postgres, password: wrong }
    - { id: mysql-auth, type: JDBC, vendor: mysql, host: localhost, port: 23306, database: lab, username: root, password: wrong }
    - { id: mariadb-auth, type: JDBC, vendor: mariadb, host: localhost, port: 23307, database: lab, username: root, password: wrong }
    - { id: oracle-auth, type: JDBC, vendor: oracle, host: localhost, port: 21521, database: FREEPDB1, username: system, password: wrong }
    - { id: mongo-auth, type: MONGO, host: localhost, port: 27018, database: lab, username: root, password: wrong }
    - { id: mongo-noauth, type: MONGO, host: localhost, port: 27018, database: lab }
    - { id: redis-auth, type: REDIS, host: localhost, port: 26379, password: wrong }
    - { id: redis-noauth, type: REDIS, host: localhost, port: 26379 }
    - { id: postgres-db, type: JDBC, vendor: postgres, host: localhost, port: 25432, database: nope, username: postgres, password: $password }
    - { id: mysql-db, type: JDBC, vendor: mysql, host: localhost, port: 23306, database: nope, username: root, password: $password }
    - { id: mysql-db-app, type: JDBC, vendor: mysql, host: localhost, port: 23306, database: nope, username: app, password: $password }
    - { id: mariadb-db, type: JDBC, vendor: mariadb, host: localhost, port: 23307, database: nope, username: root, password: $password }
    - { id: oracle-db, type: JDBC, vendor: oracle, host: localhost, port: 21521, database: NOPE, username: system, password: $password }
    - { id: mongo-db, type: MONGO, host: localhost, port: 27018, database: nope, username: root, password: $password }
    - { id: refused, type: TCP, host: localhost, port: 1 }
    - { id: not-tls, type: TLS, host: localhost, port: 23306 }
YML

"${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$jar" --server.port="$port" \
  --spring.config.additional-location="$work/application.yml" > "$work/app.log" 2>&1 &
app=$!

if ! python3 - "$port" <<'PY'
import json, sys, time, urllib.request

def test(name):
    request = urllib.request.Request(
        "http://127.0.0.1:%s/api/conn/targets/%s/test" % (sys.argv[1], name),
        method="POST", headers={"X-Chaos-Client": "verify"})
    return json.load(urllib.request.urlopen(request, timeout=40))["data"]

deadline = time.time() + 150
def wait(name):
    while True:
        try:
            result = test(name)
        except OSError as e:
            result = {"ok": False, "errorType": repr(e), "stages": []}
        if result["ok"] or time.time() > deadline:
            return result
        time.sleep(1)

failed = 0
def report(name, ok, result):
    global failed
    failed += not ok
    last = result["stages"][-1] if result["stages"] else {}
    print("%-4s %-14s %-22s %s" % ("OK" if ok else "FAIL", name, result["errorType"] or
          "%.0fms" % result["ms"], last.get("detail") or last.get("message") or ""))

for name in "postgres mysql mariadb oracle mongo redis".split():
    result = wait(name)
    report(name, result["ok"], result)
expected = {"refused": "CONNECT_REFUSED", "not-tls": "TLS_FAILED"}
for name in "postgres-auth mysql-auth mariadb-auth oracle-auth mongo-auth mongo-noauth redis-auth redis-noauth refused not-tls".split():
    result = test(name)
    report(name, result["errorType"] == expected.get(name, "AUTH_FAILED"), result)
for name in "postgres-db mysql-db mysql-db-app mariadb-db oracle-db".split():
    result = test(name)
    report(name, result["errorType"] == "DB_NOT_FOUND", result)
# MongoDB는 없는 DB 이름도 받아 주므로 컬렉션이 없다는 안내로 확인한다
notice = "컬렉션이 없습니다"
result = test("mongo-db")
report("mongo-db", result["ok"] and notice in result["stages"][-1]["detail"], result)
result = test("mongo")
report("mongo", result["ok"] and notice not in result["stages"][-1]["detail"], result)
sys.exit(bool(failed))
PY
then
  echo "--- 앱 로그"; tail -n 40 "$work/app.log"
  exit 1
fi
echo "실제 DB 연결 점검 통과"
