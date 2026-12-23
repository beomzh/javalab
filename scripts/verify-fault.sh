#!/usr/bin/env bash
# 자원을 제한한 컨테이너에서 실제로 고갈시키고, 멈춘 뒤 앱이 다시 응답하는지 확인한다.
# 사용법: scripts/verify-fault.sh [jar java버전]...  생략하면 verify-matrix.sh가 만든 세 세대를 확인한다.
set -euo pipefail
cd "$(dirname "$0")/.."

verify() {
  local jar=$1 java=$2 token=verify-token-0123456789
  name=chaoslab-fault-$(basename "$jar" .jar)
  trap 'docker rm -f "$name" >/dev/null 2>&1 || true' EXIT
  docker create --name "$name" --memory 768m --cpus 2 --pids-limit 300 --tmpfs /data:size=200m \
    -p 127.0.0.1::8080 -p 127.0.0.1::9090 -e CHAOS_TOKEN=$token "eclipse-temurin:$java-jdk" \
    java -Xmx128m -XX:MaxMetaspaceSize=128m -XX:MaxDirectMemorySize=64m -jar /app.jar \
    --spring.profiles.active=chaos --server.address=0.0.0.0 --chaos.control.address=0.0.0.0 --chaos.home=/data/lab \
    --server.tomcat.threads.max=20 --chaos.limits.disk-min-free-mb=100 >/dev/null
  docker cp -q "$jar" "$name:/app.jar"
  docker start "$name" >/dev/null
  if python3 - "$name" "$token" "$(docker port "$name" 8080 | sed 's/.*://')" "$(docker port "$name" 9090 | sed 's/.*://')" <<'P'
import json, subprocess, sys, time, urllib.error, urllib.request
name, token, web, control = sys.argv[1:]

def call(method, path, port=web, timeout=30):
    request = urllib.request.Request("http://127.0.0.1:%s/%s" % (port, path), method=method,
                                     headers={"X-Chaos-Token": token, "X-Chaos-Client": "verify"})
    try:
        body = urllib.request.urlopen(request, timeout=timeout).read()
    except urllib.error.HTTPError as e:
        body = e.read()
    answer = json.loads(body)
    return answer["data"] if answer["success"] else answer["error"]

def check(label, condition, detail=""):
    print("  %-4s %s %s" % ("OK" if condition else "FAIL", label, detail), flush=True)
    if not condition:
        sys.exit(1)

def wait(job, seconds=60):
    """결과가 정해질 때까지 기다린다."""
    if "id" not in job:
        check("시작", False, job)
    for _ in range(seconds * 5):
        try:
            now = next(j for j in call("GET", "api/jobs", timeout=5) if j["id"] == job["id"])
            if (now["result"] or {}).get("outcome") not in (None, "GROWING", "WRITING"):
                return now["result"]
        except (OSError, KeyError, TypeError, ValueError):
            pass  # 고갈된 순간에는 응답하지 못할 수 있다
        time.sleep(0.2)
    check("결과를 기다림", False, job)

def stop_all(port=web):
    result = call("POST", "stop-all" if port == control else "api/reset", port)
    check("모두 멈춤", result.get("restartRequired") is False, result)

def alive():
    return "runtime" in call("GET", "api/system/info", timeout=5)

def shell(command):
    return subprocess.run(["docker", "exec", name, "sh", "-c", command], capture_output=True, text=True).stdout.strip()

for _ in range(120):
    try:
        if alive(): break
    except (OSError, ValueError):
        time.sleep(0.5)
check("시작", alive())
check("잠긴 상태에서 거부", call("POST", "api/jvm/heap/exhaust?maxMb=10").get("code") == "CHAOS_LOCKED")
call("POST", "api/chaos/unlock")
blocked = [s for s in call("GET", "api/system/preflight") if s["status"] == "BLOCKED"]
check("사전 점검에서 막힌 것 없음", not blocked, blocked)

result = wait(call("POST", "api/jvm/heap/exhaust?maxMb=2000"))
check("힙 고갈", result["outcome"] == "OUT_OF_MEMORY" and alive(), result)
wait(call("POST", "api/jvm/heap/leak?maxMb=50&intervalMs=0&shape=OBJECTS"))
check("힙 덤프에서 찾을 수 있음", "LeakedOrder" in shell("jcmd 1 GC.class_histogram"))
result = call("POST", "api/jvm/heap/clear")
check("힙 비우기", result["beforeMb"] - result["afterMb"] > 30, result)

for _ in range(2):  # 두 번째도 비슷하게 할당되면 첫 번째가 풀린 것이다
    result = wait(call("POST", "api/jvm/direct?maxMb=2000"))
    check("Direct 메모리 고갈", result["outcome"] == "OUT_OF_MEMORY" and result["allocatedMb"] >= 40 and alive(), result)
for _ in range(2):
    result = wait(call("POST", "api/jvm/metaspace?maxClasses=100000"))
    check("Metaspace 고갈", result["outcome"] == "OUT_OF_MEMORY" and result["classes"] > 1000 and alive(), result)
result = wait(call("POST", "api/jvm/stackoverflow"))
check("스택 오버플로", result["outcome"] == "STACK_OVERFLOW", result)
check("강제 GC", call("POST", "api/jvm/gc")["collections"] > 0)

result = wait(call("POST", "api/thread/create?count=2000"))
check("대량 스레드", result["outcome"] == "OUT_OF_MEMORY", result)
stop_all(control)
check("스레드 정리", call("GET", "api/system/info")["threads"] < 100)

call("POST", "api/thread/starve?count=60&seconds=60")
time.sleep(3)
try:
    call("GET", "api/system/info", timeout=3)
    check("WAS 스레드 고갈", False, "서비스 포트가 응답함")
except OSError:
    status = call("GET", "status", control)["running"][0]["result"]
    check("WAS 스레드 고갈", status["occupied"] == 20, status)
stop_all(control)
check("고갈에서 복구", alive())

call("POST", "api/thread/deadlock")
time.sleep(1)
check("데드락 탐지", len(call("GET", "api/thread/dump")["deadlocked"]) == 2)
check("jstack도 같은 데드락을 찾음", "Java-level deadlock" in shell("jstack 1"))
stop_all()
check("데드락 풀림", not call("GET", "api/thread/dump")["deadlocked"])

result = wait(call("POST", "api/io/disk/fill?sizeMb=1000"))
check("디스크 예약분에서 멈춤", result["outcome"] == "RESERVE_REACHED" and 80 <= result["writtenMb"] <= 101, result)
files = call("GET", "api/io/disk/files")
check("파일 목록", len(files) == 1 and files[0]["sizeMb"] == result["writtenMb"], files)
stop_all()
check("파일 정리", call("GET", "api/io/disk/files") == [])
shell("cd /data/lab/disk && touch chaos-left.tmp keep.txt /data/target && ln -s /data/target chaos-link.tmp")
check("남은 파일만 삭제", call("DELETE", "api/io/disk/files")["deleted"] == 1
      and shell("ls /data/lab/disk; ls /data/target").split() == ["chaos-link.tmp", "keep.txt", "/data/target"])

result = wait(call("POST", "api/io/log/flood?lines=100000&ratePerSecond=100000&stackDepth=20"))
size = int(shell("cat /data/lab/logs/flood.log* | wc -c")) / 1048576
check("로그 폭탄", result["writtenMb"] > 40 and size < 32, "%s, 디스크에 남은 %.0fMB" % (result, size))

call("POST", "api/thread/deadlock?type=SYNCHRONIZED")
time.sleep(1)
result = call("POST", "stop-all", control)
check("풀 수 없는 데드락을 알림", result["restartRequired"] is True, result)
check("다른 기능은 계속 동작", alive())
subprocess.run(["docker", "stop", "-t", "20", name], capture_output=True)
code = subprocess.run(["docker", "inspect", "-f", "{{.State.ExitCode}}", name], capture_output=True, text=True).stdout.strip()
check("데드락 상태에서도 정상 종료", code == "143", code)
P
  then echo "OK $(basename "$jar") java$java"
  else echo "FAIL $(basename "$jar") java$java"; docker logs --tail 40 "$name" 2>&1 | sed 's/^/    /' >&2; return 1; fi
}

if [ "${1:-}" = one ]; then verify "$2" "$3"; exit; fi
if [ $# = 0 ]; then
  set -- build/matrix/gradle-jvm-chaos-lab-boot2-java8.jar 8 build/matrix/gradle-jvm-chaos-lab-boot3-java17.jar 17 \
    build/matrix/gradle-jvm-chaos-lab-boot4-java21.jar 21
fi
printf '%s %s\n' "$@" | xargs -P 3 -L 1 "$0" one
