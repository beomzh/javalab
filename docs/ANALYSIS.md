# 장애 분석 가이드

장애를 일부러 낸 뒤 JDK에 들어 있는 도구로 원인을 찾아보는 연습서입니다. 실제 장애에서도 같은 순서로 보면 됩니다. 예시 출력은 Java 17에서 얻었고 일부를 줄였습니다.

| 증상 | 먼저 볼 것 | 절 |
|---|---|---|
| 점점 느려지다가 `Java heap space` | GC 횟수, 클래스별 메모리 | [1. 힙 메모리](#1-힙-메모리) |
| 요청이 모두 멈췄는데 CPU는 한가함 | WAS 스레드가 멈춘 위치 | [2. WAS 스레드 고갈](#2-was-스레드-고갈) |
| 일부 기능만 영원히 멈춤 | 데드락 | [3. 데드락](#3-데드락) |
| CPU가 100% | CPU를 쓰는 스레드 | [4. CPU 부하](#4-cpu-부하) |
| `OutOfMemoryError: Metaspace` | 클래스로더 수 | [5. Metaspace](#5-metaspace) |
| 힙은 멀쩡한데 프로세스 메모리가 큼 | 네이티브 메모리 | [6. Direct 메모리](#6-direct-메모리) |
| `unable to create native thread` | 스레드 수와 이름 | [7. 대량 스레드](#7-대량-스레드) |
| `No space left on device` | 큰 파일 | [8. 디스크](#8-디스크) |

## 준비

**운영 서버가 아닌 곳에서 하세요.** 아래 옵션으로 앱을 실행합니다. 메모리 한도를 작게 잡아야 장애가 빨리 나고 PC에 부담이 없습니다.

```bash
java -Xmx256m -XX:MaxMetaspaceSize=128m -XX:MaxDirectMemorySize=64m \
  -XX:NativeMemoryTracking=summary -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=. \
  -jar build/libs/jvm-chaos-lab-boot3-java17.jar \
  --spring.profiles.active=chaos --server.tomcat.threads.max=20
```

다른 터미널에서 아래를 한 번 실행합니다. 이후 명령은 모두 이 터미널에서 이어서 실행합니다. 토큰을 쓰는 환경이면 먼저 `CHAOS_TOKEN`에 값을 넣으세요.

```bash
API=http://localhost:8080/api
chaos() { curl -sS -X POST -H "X-Chaos-Client: guide" -H "X-Chaos-Token: ${CHAOS_TOKEN:-}" "$API/$1"; echo; }
PID=$(jcmd -l | grep jvm-chaos-lab | cut -d' ' -f1)
chaos chaos/unlock
```

- 외장 Tomcat이면 `jcmd -l | grep Bootstrap`으로 PID를 찾습니다.
- 도구는 앱을 실행한 계정으로, 앱과 같은 버전의 JDK에 있는 것을 씁니다. JRE에는 없습니다.
- 장애는 화면의 "장애" 메뉴에서 내도 됩니다. 멈출 때는 `chaos reset`이나 "전체 중지"를 씁니다.

## 1. 힙 메모리

**장애 내기.** 작은 객체 150MB를 만들어 붙잡아 둡니다.

```bash
chaos "jvm/heap/leak?maxMb=150&intervalMs=0&shape=OBJECTS"
sleep 3
```

**확인 1: 정말 메모리가 부족한가.** `O`(Old 영역 사용률)가 높고 `FGC`(Full GC 횟수)가 계속 늘면 부족한 것입니다.

```bash
jstat -gcutil $PID 1000 3
```

```text
  S0     S1     E      O      M     CCS    YGC     YGCT     FGC    FGCT     CGC    CGCT       GCT
  0.00   0.00  23.79  87.69  98.62  95.22     55     0.351     5     0.315     -         -     0.666
```

한 번의 값으로 판단하지 마세요. GC 직후에도 `O`가 내려가지 않는지가 중요합니다.

**확인 2: 무엇이 차지하는가.**

```bash
jcmd $PID GC.class_histogram | head -9
```

```text
 num     #instances         #bytes  class name (module)
   1:        701502      140171040  [B (java.base@17.0.21.1)
   2:        314550       10065600  com.example.chaoslab.service.MemoryScenarios$LeakedOrder
   3:        380558        9133392  java.lang.String (java.base@17.0.21.1)
```

`[B`(byte 배열)와 `String`은 거의 항상 위에 있으므로 원인이 아닙니다. **위쪽에 나온 우리 패키지의 클래스**를 찾으세요. 여기서는 `LeakedOrder`가 31만 개입니다. 이 명령은 Full GC를 일으켜 앱이 잠깐 멈춥니다.

**확인 3: 누가 붙잡고 있는가.** 힙 덤프를 떠서 참조를 따라갑니다. 뜨는 동안 앱이 멈추고, 힙 크기만큼 디스크가 필요하며, 덤프에는 비밀번호 같은 데이터가 그대로 들어가므로 다루는 데 주의하세요.

```bash
jcmd $PID GC.heap_dump "$PWD/leak.hprof"
```

[Eclipse MAT](https://eclipse.dev/mat/)로 열어 Leak Suspects 보고서를 보거나, `LeakedOrder`를 골라 Path to GC Roots를 봅니다. `chaos-heap-...` 스레드의 `ArrayList`가 붙잡고 있는 것을 볼 수 있습니다.

**복구와 비교.**

```bash
chaos jvm/heap/clear
```

`beforeMb`와 `afterMb`의 차이가 새던 양입니다.

**끝까지 고갈시키기.** 이번에는 `OutOfMemoryError`를 내고, 준비에서 넣은 옵션이 덤프를 자동으로 남기는지 봅니다.

```bash
chaos "jvm/heap/exhaust?maxMb=1000"
sleep 5
ls -lh java_pid*.hprof
```

운영에서는 이 옵션을 켜 두는 것이 좋습니다. 이미 재시작한 뒤에는 원인을 찾기 어렵기 때문입니다. 이 덤프는 JVM이 살아 있는 동안 처음 한 번만 만들어집니다.

## 2. WAS 스레드 고갈

**장애 내기.** WAS 스레드 20개를 20초 동안 모두 차지합니다.

```bash
chaos "thread/starve?count=60&seconds=20"
sleep 2
```

**확인 1: 응답이 없는데 CPU는 한가한가.** 아래 요청은 3초 뒤 시간 초과로 끝납니다.

```bash
curl -s -m 3 "$API/system/info" || echo "응답 없음"
```

**확인 2: WAS 스레드가 무엇을 하는가.** 앱이 응답하지 않아도 `jstack`은 됩니다.

```bash
jstack $PID > threads.txt
grep -A1 'exec-' threads.txt | grep State | sort | uniq -c
grep -A12 'exec-1"' threads.txt
```

```text
     20    java.lang.Thread.State: TIMED_WAITING (parking)

"http-nio-127.0.0.1-8080-exec-1" #25 daemon prio=5 ... waiting on condition
   java.lang.Thread.State: TIMED_WAITING (parking)
	...
	at com.example.chaoslab.service.ThreadScenarios.hold(ThreadScenarios.java:111)
```

WAS 스레드 **전부가 같은 줄에서** 멈춰 있으면 그 줄이 원인입니다. 실제로는 타임아웃 없는 외부 호출(`SocketInputStream.read`)이나 커넥션 풀 대기(`HikariPool.getConnection`)가 흔합니다. 쉬는 WAS 스레드는 `TaskQueue.take`나 `TaskQueue.poll`에 있으므로 이것과 구분하세요.

덤프는 5초 간격으로 세 번쯤 뜨는 것이 좋습니다. 계속 같은 자리에 있어야 멈춘 것입니다.

**복구.** 서비스 포트가 막혔으므로 제어 포트로 멈춥니다.

```bash
curl -sS -X POST -H "X-Chaos-Client: guide" -H "X-Chaos-Token: ${CHAOS_TOKEN:-}" http://localhost:9090/stop-all; echo
```

## 3. 데드락

**장애 내기.**

```bash
chaos thread/deadlock
sleep 1
```

**확인.** `jstack`이 덤프 끝에 데드락을 직접 알려줍니다.

```bash
jstack $PID | sed -n '/Java-level deadlock/,/Java stack information/p'
```

```text
Found one Java-level deadlock:
=============================
"chaos-deadlock-62d088f8-1":
  waiting for ownable synchronizer 0x00000000f6313ca0, (a java.util.concurrent.locks.ReentrantLock$NonfairSync),
  which is held by "chaos-deadlock-62d088f8-2"

"chaos-deadlock-62d088f8-2":
  waiting for ownable synchronizer 0x00000000f6313c70, (a java.util.concurrent.locks.ReentrantLock$NonfairSync),
  which is held by "chaos-deadlock-62d088f8-1"
```

서로 상대가 가진 락을 기다립니다. 바로 아래의 스택에서 각 스레드가 락을 잡는 줄을 찾아, **모든 코드가 같은 순서로 락을 잡게** 고치면 됩니다.

**복구.**

```bash
chaos reset
```

`type=SYNCHRONIZED`로 내면 `waiting to lock monitor`로 표시되고, 앱을 재시작해야만 풀립니다. DB 안에서 생긴 데드락은 `jstack`에 나오지 않습니다.

## 4. CPU 부하

**장애 내기.**

```bash
chaos "cpu/spike?threads=1&seconds=30"
sleep 2
```

**확인 1: 어느 스레드인가** (Linux). `-H`는 스레드별로 보여줍니다.

```bash
top -H -b -n 1 -p $PID | head -10
```

```text
    PID USER      PR  NI    VIRT    RES    SHR S  %CPU  %MEM     TIME+ COMMAND
    250 root      20   0 4043508 490000  20524 R  99.9   6.1   0:02.20 chaos-c+
```

**확인 2: 그 스레드가 무엇을 하는가.** 맨 위 스레드의 번호를 덤프의 `nid`에서 찾습니다. Java 8~17은 16진수(`250` → `nid=0xfa`), Java 21은 10진수(`nid=250`)로 표시합니다.

```bash
TID=$(top -H -b -n 1 -p $PID | awk 'found { print $1; exit } $1 == "PID" { found = 1 }')
jstack $PID | grep -A5 -E "nid=($(printf '0x%x' $TID)|$TID) "
```

```text
"chaos-cpu-spike-6ca66759-0" #56 daemon prio=5 os_prio=0 cpu=2512.45ms elapsed=2.53s tid=0x0000ffff0000bb90 nid=0xfa runnable
   java.lang.Thread.State: RUNNABLE
	at com.example.chaoslab.service.CpuSpikeScenario.spin(CpuSpikeScenario.java:66)
```

여러 번 떠도 같은 메서드면 그곳이 원인입니다. 맨 위가 `GC Thread`나 `VM Thread`면 코드가 아니라 메모리 문제이니 [1절](#1-힙-메모리)로 가세요.

**복구.**

```bash
chaos reset
```

## 5. Metaspace

클래스 정보가 쌓이는 곳입니다. WAS에 여러 번 재배포하거나 프록시 클래스를 계속 만들 때 부족해집니다.

**장애 내기.** 클래스로더 5,000개를 만들어 붙잡아 둡니다.

```bash
chaos "jvm/metaspace?maxClasses=5000"
sleep 5
```

**확인 1: 클래스가 계속 늘기만 하는가.** `Loaded`가 늘고 `Unloaded`가 거의 그대로면 샙니다.

```bash
jstat -class $PID
```

```text
Loaded  Bytes  Unloaded  Bytes     Time
 13414 21557.4      117   134.8       3.73
```

**확인 2: 어떤 클래스로더인가.**

```bash
jcmd $PID VM.classloader_stats | awk '{ print $NF }' | sort | uniq -c | sort -rn | head -5
```

`TemplateLoader`가 5,000개 나옵니다. 재배포가 원인이면 `ParallelWebappClassLoader`가 배포한 앱 수보다 많습니다.

**복구.**

```bash
chaos reset
```

`-XX:MaxMetaspaceSize`가 없으면 `OutOfMemoryError` 대신 서버 메모리를 계속 씁니다. 그래서 이 앱은 옵션이 없으면 이 테스트를 막습니다.

## 6. Direct 메모리

네트워크 라이브러리가 힙 밖에 잡는 버퍼입니다. 힙 덤프에는 크기가 드러나지 않습니다.

**장애 내기.**

```bash
chaos "jvm/direct?maxMb=40"
sleep 2
```

**확인.** 힙은 그대로인데 `Other`가 커집니다. Java 8에서는 `Internal`에 잡힙니다.

```bash
jcmd $PID VM.native_memory summary | grep -E '^Total|Java Heap|Other|Internal'
```

```text
-                     Other (reserved=41198KB, committed=41198KB)
```

`-XX:NativeMemoryTracking=summary`로 실행했을 때만 볼 수 있고, 켜 두면 약간 느려집니다. 컨테이너가 `OOMKilled`로 죽는데 Java 오류가 없다면 이 값과 힙, Metaspace, 스레드의 합을 컨테이너 한도와 비교하세요.

**복구.**

```bash
chaos reset
```

## 7. 대량 스레드

**장애 내기.**

```bash
chaos "thread/create?count=100"
sleep 1
```

**확인.** 이름에서 번호를 떼고 세면 어떤 스레드가 많은지 나옵니다.

```bash
jstack $PID | grep '^"' | cut -d'"' -f2 | sed 's/[0-9][0-9]*$//' | sort | uniq -c | sort -rn | head -5
```

`pool-숫자-thread-` 꼴이 많다면 요청마다 `Executors`로 풀을 새로 만들고 닫지 않는 경우가 흔합니다. 메모리가 남는데도 `unable to create native thread`가 나면 프로세스 수 제한(`ulimit -u`, 컨테이너의 `pids.max`)을 확인하세요.

**복구.**

```bash
chaos reset
```

## 8. 디스크

**장애 내기.** 여유 공간이 2GB 이하면 실행을 거부합니다.

```bash
chaos "io/disk/fill?sizeMb=100"
sleep 3
```

**확인.** 어느 디스크가 찼는지 보고, 큰 파일을 찾습니다. 파일은 `chaos.home`(기본값은 임시 폴더의 `chaos-lab`) 아래에 있습니다.

```bash
df -h /tmp
du -ah /tmp/chaos-lab | sort -rh | head -4
```

파일을 지웠는데도 공간이 늘지 않으면 프로세스가 아직 열어 두고 있는 것입니다. `lsof +L1`로 찾습니다.

**복구.** 만든 파일도 지워집니다.

```bash
chaos reset
```

## 끝난 뒤

- `leak.hprof`, `java_pid*.hprof`, `threads.txt`를 지웁니다. 힙 덤프는 크고 민감한 데이터가 들어 있습니다.
- `OutOfMemoryError`를 냈다면 앱을 재시작합니다. 다른 스레드도 그 순간 실패했을 수 있습니다.
- 누가 무엇을 실행했는지는 `chaos.home`의 `logs/audit.log`에 있습니다. APM과 로그 수집기가 같은 시각에 장애를 알렸는지 대조해 보세요.
