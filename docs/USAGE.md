# 사용법

기능마다 **화면에서 하는 법**, **API로 하는 법**, **결과 보는 법**을 적었습니다. Tomcat에 올리는 방법은 [WAS 배포 안내](DEPLOY.md), 장애를 낸 뒤 원인을 찾는 방법은 [분석 가이드](ANALYSIS.md)에 있습니다.

- [1. 시작하기](#1-시작하기)
- [2. 멈추기](#2-멈추기)
- [3. 장애 내기](#3-장애-내기): [메모리](#메모리), [CPU와 스레드](#cpu와-스레드), [디스크와 로그](#디스크와-로그)
- [4. 느린 응답과 오류 응답](#4-느린-응답과-오류-응답)
- [5. 연결 점검](#5-연결-점검)
- [6. 호출 보내기](#6-호출-보내기)
- [7. 호출 받기](#7-호출-받기)
- [8. 고장 난 서버](#8-고장-난-서버)
- [9. WAS 이중화 확인](#9-was-이중화-확인)
- [10. 이력](#10-이력)
- [11. 설정](#11-설정)
- [자주 나오는 오류](#자주-나오는-오류)

## 1. 시작하기

**WAS에 올려 쓴다면** [WAS 배포 안내](DEPLOY.md)대로 올린 뒤 여기로 돌아오세요. 화면 주소는 `http://localhost:18080/javalab/`처럼 끝에 앱 이름이 붙습니다.

**내 PC에서 바로 실행한다면** JDK 17로 빌드하고 실행합니다.

```sh
./gradlew bootJar
```

Maven이면 `./mvnw clean package`로 빌드하고, 아래의 `build/libs`를 `target`으로 바꿉니다.

```bash
java -Xmx256m -XX:MaxMetaspaceSize=128m -jar build/libs/javalab-boot3-java17.jar
```

http://localhost:8080 (WAS는 위의 주소)을 열면 화면이 여섯 개 있습니다.

| 화면 | 하는 일 |
|---|---|
| 홈 | 버튼으로 호출해 보고, 내 세션과 서버 상태 보기 |
| 상태 | 실행 중인 테스트, 이력, 실행 환경 보기 |
| 장애 | 메모리, 스레드, 디스크 장애와 느린 응답 만들기 |
| 연결 | DB, Redis, HTTP 등이 연결되는지 점검 |
| 호출 | 다른 서버로 호출을 보내고, 들어오는 호출을 받기 |
| 이중화 | 서버가 바뀌어도 세션이 유지되는지 확인 |

**처음에 할 일**

1. 홈에서 **호출하기**를 누릅니다. 응답한 서버, 걸린 시간, 받은 응답이 나옵니다.
2. 장애를 낼 거라면 "장애" 화면에서 **내 이름**을 적어 둡니다. 누가 실행했는지 이력에 남습니다. 비워 두어도 됩니다.
3. 위험한 테스트는 시작하기 전에 영향과 복구 방법을 보여주고 한 번 더 묻습니다.

**홈에서 보이는 것**

| 항목 | 뜻 |
|---|---|
| 호출 결과 | 상태 코드, 걸린 시간, 응답한 서버의 이름과 주소, 서버에서 본 내 IP, 받은 응답 전체 |
| 내 세션 | 세션 ID, 저장된 값, 만든 서버, 호출 횟수. 처음 호출할 때 만들어집니다 |
| IP | 이 서버의 주소. 컨테이너라면 컨테이너의 주소입니다 |
| CPU | WAS가 쓰는 양과 서버 전체가 쓰는 양 |
| WAS 메모리, 서버 메모리 | 힙 사용량과 서버 전체의 사용량. 서버 전체는 리눅스에서만 나옵니다 |
| 접속한 세션 | 이 앱에 접속해 쿠키를 받은 브라우저 수 |

- 세션은 **이 앱의 것만** 셉니다. 같은 WAS에 있는 운영 앱의 접속자 수가 아닙니다.
- 브라우저를 닫아도 바로 줄지 않습니다. 마지막 요청 뒤 WAS의 세션 유지 시간(보통 30분)이 지나면 빠집니다.
- WAS가 여러 대면 응답한 서버의 값입니다. 세션 복제를 켰다면 복제된 세션도 함께 셉니다.

```bash
curl -sS -X POST -H "X-Chaos-Client: curl" "${BASE:-http://localhost:8080}/api/web/session/call"; echo
```

**API로 쓰려면** 터미널에 아래를 한 번 넣습니다. 이 문서의 나머지 예는 이 주소와 함수를 씁니다. **WAS라면 먼저** `export BASE=http://localhost:18080/javalab`을 실행해 주소를 정하세요. WAS 배포 안내의 "첫 테스트"를 했다면 이미 정해져 있습니다.

```bash
BASE=${BASE:-http://localhost:8080}
api() { # 메서드, 경로, JSON 본문(선택)
  curl -sS -X "$1" -H "X-Chaos-Client: curl" \
    ${3:+-H "Content-Type: application/json" -d "$3"} "$BASE/$2"; echo
}
api GET api/system/info
```

응답은 `{"success": true, "data": ...}` 또는 `{"success": false, "error": {"code", "message"}}` 형태입니다.

## 2. 멈추기

테스트를 시작하기 전에 멈추는 법부터 알아 두세요.

| 상황 | 방법 |
|---|---|
| 하나만 멈추기 | "장애" 화면에서 시작한 버튼이 "중지"로 바뀝니다. "상태" 화면의 실행 내역에서도 멈춥니다 |
| 모두 멈추기 | 오른쪽 위 빨간 **전체 중지**. 실행 중인 테스트가 있을 때만 눌립니다 |
| 화면이 응답하지 않음 | http://localhost:9090 제어 화면에서 중지. WAS 스레드가 모두 막혀도 열립니다 |
| 잊어버림 | 정한 시간이 지나면 저절로 멈춤 |

```bash
api GET api/jobs
api POST api/reset
curl -sS -X POST -H "X-Chaos-Client: curl" http://localhost:9090/stop-all; echo
```

`"restartRequired": true`가 나오면 멈출 수 없는 테스트(`synchronized` 데드락)가 있는 것이니 앱을 재시작하세요.

## 3. 장애 내기

"장애" 화면에서 값을 정하고 "시작"을 누릅니다. 위험한 테스트는 예상되는 영향과 복구 방법을 먼저 보여줍니다. 버튼이 흐리면 아래에 이유가 나옵니다. 지금 무엇을 할 수 있는지는 API로도 볼 수 있습니다.

```bash
api GET api/system/preflight
```

`유지(분)`은 장애 상태를 그대로 두는 시간입니다. 그동안 덤프를 뜨거나 모니터링 도구가 알아채는지 확인하세요. 같은 테스트는 한 번에 하나만 실행됩니다.

### 메모리

| 테스트 | 이렇게 쓰세요 | 확인할 것 |
|---|---|---|
| **힙 메모리** | 누수: 간격 `100`ms로 천천히. 즉시 고갈: 간격 `0`. 최대(MB)를 `-Xmx`보다 크게 하면 `OutOfMemoryError`까지 감 | 메모리 알림, GC 로그, 자동 힙 덤프 |
| **Direct 메모리** | 최대(MB)를 `-XX:MaxDirectMemorySize`보다 크게 | 힙 밖의 메모리도 감시되는지 |
| **Metaspace** | `-XX:MaxMetaspaceSize`가 없으면 오류 없이 메모리만 늘어남(10만 개에 1GB쯤) | Metaspace 알림 |
| **스택 오버플로** | 깊이 `0`이면 오류가 날 때까지 | 오류 로그 수집 |
| **강제 GC** | 바로 실행 | 실행 전후 힙 사용량 |

힙을 50MB 채워 붙잡아 두었다가 비우는 예입니다. `형태`를 "작은 객체"(`OBJECTS`)로 하면 힙 덤프에서 `LeakedOrder`를 찾는 연습을 할 수 있습니다.

```bash
api POST "api/jvm/heap/leak?maxMb=50&chunkKb=1024&intervalMs=10&shape=OBJECTS&minutes=5"
sleep 3
api POST api/jvm/heap/clear
```

나머지 메모리 테스트입니다.

```bash
api POST "api/jvm/direct?maxMb=32&chunkMb=8&minutes=1"
api POST "api/jvm/metaspace?maxClasses=1000&minutes=1"
api POST "api/jvm/stackoverflow?depth=0"
api POST api/jvm/gc
sleep 2
api GET api/jobs
api POST api/reset
```

결과의 `outcome`이 `OUT_OF_MEMORY`면 고갈까지 간 것이고, `LIMIT_REACHED`면 정한 양까지만 채우고 붙잡고 있는 것입니다. 고갈시킨 뒤에는 앱을 재시작하는 것이 안전합니다.

### CPU와 스레드

| 테스트 | 이렇게 쓰세요 | 확인할 것 |
|---|---|---|
| **CPU 부하** | 스레드 1개가 코어 1개를 100% 씀 | CPU 알림, 오토스케일링 |
| **WAS 스레드 고갈** | 요청 수를 WAS 최대 스레드 수(Tomcat 기본 200)보다 많게 | 헬스 체크, 로드 밸런서가 빼내는지, 앞단 타임아웃 |
| **대량 스레드** | 개수만큼 쉬는 스레드를 만듦 | 스레드 수 알림 |
| **데드락** | "중지할 수 있음" 권장. "재시작해야 풀림"은 `synchronized` 데드락 | APM의 데드락 탐지 |
| **스레드 덤프** | "덤프 뜨기"를 누르면 데드락이 맨 위에 표시됨. 파일로 저장 가능 | 어느 줄에서 멈췄는지 |

WAS 스레드 고갈을 시작하면 **이 화면도 멈춥니다.** 정한 시간이 지나면 풀리고, 더 일찍 멈추려면 제어 화면을 쓰세요. 제어 화면은 "제어 포트" 칸에 적은 포트로 열리고, 처음 값은 9090입니다. 다른 프로그램이 그 포트를 쓰고 있으면 비어 있는 번호로 바꿔 적으세요. 앱을 재시작하면 원래 값으로 돌아갑니다.

```bash
api POST "api/cpu/spike?threads=1&seconds=5"
api POST "api/thread/create?count=50&minutes=1"
api POST "api/thread/deadlock?type=REENTRANT&minutes=1"
sleep 1
api GET api/thread/dump | grep -o '"deadlocked":\[[^]]*\]'
api POST api/reset
```

```bash
api POST "api/thread/starve?count=250&seconds=5"
# 제어 포트를 바꾸려면: api POST "api/thread/starve?count=250&seconds=5&controlPort=19090"
sleep 8
```

### 디스크와 로그

| 테스트 | 이렇게 쓰세요 | 확인할 것 |
|---|---|---|
| **디스크 채우기** | 크기(MB)만큼 파일을 만듦. 여유 공간을 2GB(외장 WAS는 10GB) 남기고 멈춤 | 디스크 알림 |
| **로그 폭탄** | 보낼 곳이 "전용 파일"이면 이 앱의 폴더에만, "앱 로그"면 콘솔이나 `catalina.out`에 씀 | 로그 수집기의 지연과 누락, 스택 추적이 한 건으로 묶이는지 |

디스크 테스트는 멈추면 파일을 지웁니다. 앱이 강제로 죽어 파일이 남았으면 "남은 파일 정리"를 누르세요.

```bash
api POST "api/io/disk/fill?sizeMb=10&minutes=1"
api POST "api/io/log/flood?lines=500&ratePerSecond=500&stackDepth=10&level=ERROR&output=FILE"
sleep 2
api GET api/io/disk/files
api DELETE api/io/disk/files
```

로그 수집기가 빠뜨리지 않았는지 보려면 수집된 `chaos log flood`의 `line` 번호가 끝까지 이어지는지 세어 보세요.

## 4. 느린 응답과 오류 응답

프록시(nginx, L4)나 호출하는 쪽의 타임아웃과 크기 제한을 확인할 때 씁니다. "장애" 화면 맨 아래 "응답"에서 주소를 만들 수 있고, **확인하려는 프록시를 거쳐** 그 주소를 부르면 됩니다.

| 주소 | 쓰는 경우 |
|---|---|
| `GET /api/web/delay?seconds=70` | 프록시 타임아웃이 60초일 때 504가 나는지 |
| `GET /api/web/status/503` | 재시도, 오류 페이지, 알림이 동작하는지 |
| `GET /api/web/payload?sizeMb=10` | 큰 JSON을 받을 때의 메모리와 시간 |
| `GET /api/web/download?sizeMb=50` | 다운로드가 중간에 끊기지 않는지 |
| `POST /api/web/upload` | 업로드 크기 제한(413). 저장하지 않고 크기와 체크섬만 돌려줌 |
| `/api/web/echo` | 프록시가 헤더를 어떻게 바꿨는지. 받은 요청을 그대로 돌려줌 |

`GET`은 브라우저나 다른 프로그램에서 바로 부를 수 있습니다. `POST`에는 `X-Chaos-Client` 헤더가 필요합니다. 헤더를 넣을 수 없는 프로그램이라면 [호출 받기](#7-호출-받기)의 응답 규칙으로 늦은 응답(`delayMs`)이나 오류 응답(`status`)을 만들어 쓰세요.

```bash
api GET "api/web/delay?seconds=1"
api GET "api/web/status/503?message=test"
api GET "api/web/payload?sizeMb=1" | wc -c
api GET "api/web/echo?a=1"
head -c 1000 /dev/zero | curl -sS -X POST -H "X-Chaos-Client: curl" \
  -H "Content-Type: application/octet-stream" --data-binary @- "$BASE/api/web/upload"; echo
```

## 5. 연결 점검

방화벽, 계정, DB 이름이 맞는지 볼 때 씁니다. **어느 단계에서 막혔는지** 알려주는 것이 핵심입니다. DB에는 접속해서 간단한 조회만 하고, 테이블을 만들거나 바꾸지 않습니다.

1. "연결" 화면 아래 "대상 추가"에서 종류를 고르고 값을 넣습니다.
2. 목록에서 "점검"을 누르면 단계별 결과가 나옵니다. "10회"는 응답 시간을 함께 집계합니다.
3. "연결 감시"는 되풀이해서 점검하고 **끊긴 시각과 복구된 시각**만 남깁니다. 방화벽 작업이나 DB 전환 중에 켜 두면 좋습니다.

| 종류 | 넣을 값 | 확인하는 것 |
|---|---|---|
| DB (JDBC) | DB 종류, 호스트, 포트, DB 이름, 계정, 비밀번호. Oracle은 DB 이름 대신 **서비스 이름** | 접속 → 로그인 → 조회 |
| MongoDB | 호스트, 포트, DB 이름, 계정, 비밀번호 | 접속 → 컬렉션 목록 조회 |
| Redis | 호스트, 포트, 비밀번호 | 접속 → 인증 → PING |
| HTTP | URL | 응답 코드와 시간 |
| TCP | 호스트, 포트 | 방화벽이 열렸는지 |
| TLS 인증서 | 호스트, 포트 | 인증서 만료일과 신뢰 여부 |
| DNS | 호스트 | 이름이 어떤 IP로 풀리는지 |

앱이 뜬 PC나 서버에서 접속하므로, 확인하려는 서버에 올려야 의미가 있습니다.

```bash
api POST api/conn/targets '{"id":"my-app","type":"HTTP","url":"'$BASE'/"}'
api POST api/conn/targets '{"id":"my-db","type":"JDBC","vendor":"postgres","host":"localhost","port":5432,"database":"orders","username":"app","password":"change-me"}'
api POST "api/conn/targets/my-app/test?count=3"
api POST api/conn/targets/my-db/test
api POST api/conn/test-all
api POST "api/conn/monitor?intervalSeconds=1&minutes=1"
sleep 3
api GET api/jobs
api POST api/reset
api DELETE api/conn/targets/my-db
```

**결과 읽는 법**

| 화면 | `errorType` | 먼저 볼 것 |
|---|---|---|
| 이름을 찾지 못함 | `DNS_FAILED` | 호스트 이름 오타, DNS 서버, `/etc/hosts` |
| 연결 거부 | `CONNECT_REFUSED` | 서버는 켜져 있음. 포트 번호와 프로세스 확인 |
| 연결 시간 초과 | `CONNECT_TIMEOUT` | 방화벽이 막는 경우가 가장 많음 |
| 인증 실패 | `AUTH_FAILED` | 계정, 비밀번호, DB의 접속 허용 목록 |
| DB 이름이 틀림 (또는 권한 없음) | `DB_NOT_FOUND` | DB 이름, Oracle은 서비스 이름, 그 DB에 대한 권한 |
| TLS 실패 | `TLS_FAILED` | 인증서 만료, 사설 인증서, TLS 포트가 맞는지 |
| 응답 시간 초과 | `READ_TIMEOUT` | 접속은 됨. 상대 서버가 느리거나 멈춤 |
| 허용되지 않은 주소 | `NOT_ALLOWED` | [설정](#11-설정)의 `allowed-hosts`를 적었다면 거기에 추가. 클라우드 메타데이터 주소는 항상 막힘 |

MongoDB는 없는 DB 이름으로도 접속되므로, "컬렉션이 없습니다"가 나오면 이름을 다시 확인하세요.

화면에서 추가한 대상은 재시작하면 사라집니다. 계속 쓸 대상은 [설정 파일](#11-설정)에 적으세요. WAS에 등록된 DataSource(JNDI)는 설정 파일로만 등록할 수 있습니다.

## 6. 호출 보내기

이 서버에서 다른 서버로 호출이 되는지, 타임아웃과 재시도가 어떻게 동작하는지 봅니다. "호출" 화면에서 URL을 적고 "보내기"를 누르면 시도마다 걸린 시간과 오류가 나옵니다.

**무엇을 부를지 모르겠다면** 맨 위 "예시"에서 하나를 고르세요. 메서드, URL, 헤더, 본문이 채워지고, 어떤 결과가 나와야 정상인지 아래에 나옵니다. 예시는 모두 이 앱을 부르므로 다른 서버에 영향이 없습니다.

| 메서드 | 보통 쓰는 때 |
|---|---|
| GET | 조회. 잘 모르겠으면 이것부터 |
| POST | 등록하거나 실행 |
| PUT, PATCH | 수정 |
| DELETE | 삭제 |

다른 시스템을 부를 때의 메서드와 주소는 그쪽 API 문서를 따릅니다. 메서드가 틀리면 보통 405가 나옵니다.

```bash
api PUT api/hook/slow/rule '{"sequence":[{"status":200,"delayMs":3000}]}'
api POST api/call/send '{"method":"GET","url":"'$BASE'/hook/slow","readTimeoutMs":1000,"retry":1}'
```

3초 뒤에 응답하는 주소([호출 받기](#7-호출-받기))를 만들어 놓고 부르는 예입니다. 1초 안에 응답이 없어 두 번 시도하고 `READ_TIMEOUT`으로 끝납니다. 재시도는 연결 오류와 502, 503, 504에만 합니다.

| 항목 | 뜻 |
|---|---|
| 연결 제한 | 접속될 때까지 기다리는 시간. 방화벽 문제를 빨리 알아챔 |
| 읽기 제한 | 접속한 뒤 응답을 기다리는 시간 |
| 연결 재사용 | 끄면 호출마다 새로 접속함. 오래 쉰 연결이 끊기는 문제를 비교할 때 사용 |

**반복 호출**은 같은 호출을 여러 번 보내 성공률과 응답 시간(평균, p95)을 집계합니다. 상대 서버에 실제로 부하가 가므로 **허락받은 서버에만** 쓰세요.

```bash
api POST api/call/burst '{"request":{"url":"'$BASE'/"},"count":50,"concurrency":5}'
sleep 2
api GET api/jobs
api GET api/call/history
```

**연쇄 호출**은 이 앱을 여러 서버에 띄웠을 때 A → B → C로 이어지는 호출을 만들어, APM이 하나의 흐름으로 묶는지 봅니다. API로만 됩니다.

```bash
api POST api/call/relay '{"hops":["'$BASE'"]}'
```

## 7. 호출 받기

웹훅이나 콜백처럼 **다른 시스템이 보내는 호출**을 받아 내용을 확인하고, 원하는 응답을 돌려줍니다.

1. "호출" 화면의 "호출 받기"에서 "시험 호출 보내기"를 누릅니다. 바로 아래 "받은 요청"에 한 줄이 생기면 준비된 것입니다.
2. 화면에 나온 주소(`http://.../hook/default`)를 보낼 쪽에 등록합니다. 뒤에 경로를 더 붙여도 됩니다. SSH 터널로 접속했다면 "다른 서버에서 부를 때"의 주소를 쓰세요.
3. 호출이 오면 목록에 나옵니다. "보기"를 누르면 헤더와 본문이 보입니다. 비밀번호나 인증 값이 들어가는 헤더는 가려집니다.

**돌려줄 응답**에서 "503을 두 번 준 뒤 200"이나 "3초 늦게 200"을 고르면 상대가 재시도하는지, 타임아웃을 처리하는지 볼 수 있습니다. 다른 응답은 "직접 정하기"로 만듭니다. 받는 주소가 여러 개 필요하면 "받는 주소를 여러 개로 나누기"에서 이름을 바꿉니다.

명령으로는 이렇게 합니다. `pay`가 주소의 이름이고, 503을 두 번 돌려준 뒤 200을 줍니다.

```bash
api PUT api/hook/pay/rule '{"sequence":[{"status":503,"times":2},{"status":200,"body":"{\"ok\":true}"}]}'
for i in 1 2 3; do curl -s -o /dev/null -w '%{http_code}\n' -X POST -d '{"order":1}' "$BASE/hook/pay/orders"; done
api GET api/hook/pay/requests
```

`delayMs`를 넣으면 늦게 응답합니다. **콜백**은 응답한 뒤 등록된 HTTP 대상으로 호출을 보내는 기능으로, 결제 승인 통보처럼 나중에 결과를 알려주는 시스템을 흉내 냅니다.

```bash
api PUT api/hook/pay/rule '{"sequence":[{"status":202}],"callback":{"targetId":"my-app","afterMs":500,"method":"GET"}}'
curl -s -o /dev/null -w '%{http_code}\n' -X POST "$BASE/hook/pay"
sleep 2
api GET api/call/history
api DELETE api/hook/pay
```

`/hook`은 외부 시스템이 부르므로 `X-Chaos-Client` 헤더가 필요 없습니다. 처음 보는 이름으로 불러도 받아서 기록합니다. 이름은 50개까지입니다.

## 8. 고장 난 서버

상대 서버가 이상하게 동작할 때 **내 프로그램이 어떻게 되는지** 봅니다. "호출" 화면의 "고장 난 서버"를 시작하면 주소가 나옵니다. 그 주소를 내 프로그램의 접속 주소로 넣거나 "호출 보내기"로 불러 보세요.

| 종류 | `mode` | 내 프로그램에서 확인할 것 |
|---|---|---|
| 응답하지 않음 | `HANG` | 읽기 타임아웃이 설정돼 있는지. 없으면 영원히 멈춤 |
| 연결 강제 종료 | `RESET` | `Connection reset`을 처리하는지 |
| 아주 느린 응답 | `DRIP` | 읽기 타임아웃으로는 안 끊김. 전체 시간 제한이 있는지 |
| 응답 도중 끊김 | `TRUNCATE` | 잘린 데이터를 정상으로 처리하지 않는지 |
| HTTP가 아닌 응답 | `GARBAGE` | 해석 오류를 처리하는지 |

`port`를 정하지 않으면 빈 포트를 고르고, 결과의 `port`로 알려줍니다.

```bash
api POST "api/call/fault-server?mode=RESET&port=18999&minutes=1"
sleep 1
api POST api/call/send '{"url":"http://localhost:18999/"}'
api POST api/reset
```

## 9. WAS 이중화 확인

로드 밸런서(L4, nginx, Apache) 뒤에 WAS가 두 대 이상 있을 때, **어느 서버가 응답했는지**와 **서버가 바뀌어도 세션이 남아 있는지** 봅니다.

**준비**

1. 서버마다 같은 war를 올립니다([WAS 배포 안내](DEPLOY.md)).
2. 서버마다 설정 파일에 **다른 이름**을 적고 앱을 다시 올립니다. 이름을 정하지 않으면 호스트 이름이 나오므로, 한 서버에 두 개를 띄웠다면 꼭 정하세요.

   ```yaml
   chaos:
     instance-name: WAS1   # 두 번째 서버는 WAS2
   ```

3. 한 서버에 두 개를 띄웠다면 `chaos.home`과 제어 포트(`chaos.control.port`)도 서로 다르게 정합니다.

**어느 서버가 응답했는지 보기**

- 화면 왼쪽 위 앱 이름 옆에 서버 이름이 나옵니다. 로드 밸런서 주소로 접속하면 요청이 나뉠 때마다 이름이 바뀝니다. 한 서버로만 보내는 설정(sticky)이면 바뀌지 않습니다.
- `instance-name`을 정했다면 모든 응답에 `X-Chaos-Instance` 헤더가 붙습니다. 호스트 이름은 내부 정보라 헤더에 넣지 않습니다.

`BASE`를 로드 밸런서 주소로 정하고 여러 번 불러 비율을 봅니다.

```bash
for i in $(seq 10); do curl -s -o /dev/null -D - "$BASE/" | grep -i '^X-Chaos-Instance'; done | sort | uniq -c
```

**세션이 유지되는지 보기**

1. 로드 밸런서 주소로 접속해 "이중화" 화면을 엽니다.
2. "세션에 저장"을 누르고 "1초마다 확인"을 켭니다.
3. "저장한 서버"에 나온 WAS를 내립니다.
4. "확인 기록"에서 다른 서버가 응답할 때 세션이 어떻게 됐는지 봅니다.

| 세션 | 뜻 |
|---|---|
| 유지됨, 저장한 서버와 응답한 서버가 다름 | 세션 복제가 동작함 |
| 유지됨, 항상 같은 서버가 응답 | sticky로 보내는 중. 그 서버를 내려 봐야 복제 여부를 알 수 있음 |
| 값을 잃음 | 세션은 복제됐지만 저장한 값이 없음. 비동기 복제에서 가끔 생김 |
| 잃음 | 응답한 서버에 세션이 없음. 복제가 안 됐거나, 재시작했거나, 만료됨. [세션이 유지되지 않을 때](#세션이-유지되지-않을-때) 참고 |
| 잃음과 유지됨이 번갈아 나옴 | 복제도 sticky도 없음. 로그인이 풀렸다 돌아왔다 하는 증상의 원인 |
| 응답 없음, HTTP 502 등 | 전환되는 동안 실패한 요청. 얼마나 이어지는지가 전환 시간 |

"확인 횟수"는 확인할 때마다 세션에 다시 저장하는 값입니다. 서버가 바뀌었을 때 숫자가 줄면 마지막 변경이 복제되기 전에 전환된 것입니다. "잃음"이 나와도 새 세션을 만들지 않으므로 원래 서버가 돌아오면 다시 "유지됨"이 될 수 있습니다.

명령으로 확인하려면 쿠키를 파일에 저장해야 합니다.

```bash
session() { # 메서드, JSON 본문(선택)
  curl -sS -X "$1" -b cookies.txt -c cookies.txt -H "X-Chaos-Client: curl" \
    ${2:+-H "Content-Type: application/json" -d "$2"} "$BASE/api/web/session"; echo
}
session POST '{"value":"cart-3"}'
for i in 1 2 3 4; do session GET | grep -oE '"(instance|state|value|savedBy)":"[^"]*"' | tr '\n' ' '; echo; done
session DELETE
rm cookies.txt
```

### 세션이 유지되지 않을 때

세션을 유지하는 일은 앱이 아니라 WAS 설정이 합니다. "확인 기록"의 **응답한 서버**를 보고 고르세요.

| 확인 기록 | 원인 | 할 일 |
|---|---|---|
| 같은 서버가 응답 없음 뒤에 "잃음" | 재시작하면서 세션이 지워짐 | 한 대면 [재시작해도 세션 남기기](#재시작해도-세션-남기기), 두 대면 [세션 복제 켜기](#세션-복제-켜기) |
| 다른 서버가 응답할 때 "잃음" | 세션이 만든 서버에만 있음 | [세션 복제 켜기](#세션-복제-켜기) |
| 한 서버를 내렸는데 다른 서버가 응답하지 않음 | 그 서버에 직접 접속했거나, 로드 밸런서가 넘기지 않음 | 접속 주소와 로드 밸런서 설정 확인 |

두 방법은 함께 쓰지 말고 하나만 고르세요. 한 PC에서 포트만 다르게 두 개를 띄우고 직접 접속하면 브라우저가 쿠키를 같이 써서 서로의 세션을 덮어씁니다. 하나는 `localhost`, 다른 하나는 `127.0.0.1`로 여세요.

#### 재시작해도 세션 남기기

Tomcat 10.1과 11은 기본으로 재시작할 때 세션을 저장하지 않습니다. `conf/context.xml`에서 아래 줄의 주석을 풀고 재시작합니다. 이 설정을 넣는 재시작까지는 세션이 지워집니다. Tomcat 9는 기본으로 저장합니다.

```xml
<Manager pathname="SESSIONS.ser" />
```

정상 종료할 때만 저장하므로 `kill -9`나 서버 장애 때는 남지 않습니다.

#### 세션 복제 켜기

두 서버의 `conf/server.xml`에서 `<Engine ...>` 바로 아래에 넣고 **한 대씩 차례로** 재시작합니다. `내IP`와 `상대IP`는 서버마다 서로 반대입니다.

```xml
<Cluster className="org.apache.catalina.ha.tcp.SimpleTcpCluster" channelSendOptions="6">
  <Channel className="org.apache.catalina.tribes.group.GroupChannel">
    <Membership className="org.apache.catalina.tribes.membership.StaticMembershipService">
      <LocalMember className="org.apache.catalina.tribes.membership.StaticMember" host="내IP" port="4000"/>
      <Member className="org.apache.catalina.tribes.membership.StaticMember" host="상대IP" port="4000"/>
    </Membership>
    <Receiver className="org.apache.catalina.tribes.transport.nio.NioReceiver" address="내IP" port="4000" autoBind="0"/>
  </Channel>
</Cluster>
```

- `server.xml`의 **주석 안에도 `<Engine>` 예시**가 있습니다. 거기에 넣으면 오류 없이 복제만 되지 않습니다.
- 기존 `<Engine>`의 `jvmRoute`는 그대로 둡니다.
- 두 서버 사이에 4000 포트가 열려 있어야 합니다. 인증이 없는 포트이므로 두 서버끼리만 접속되게 하세요.
- 한 서버에 두 개를 띄웠다면 포트를 4000과 4001로 나눕니다.

Tomcat 9, 10.1, 11 두 대씩으로 확인했고, 한 대를 재시작하거나 강제로 꺼도 세션이 유지됐습니다. 멀티캐스트가 되는 네트워크라면 `<Cluster className="org.apache.catalina.ha.tcp.SimpleTcpCluster" channelSendOptions="6"/>` 한 줄로도 됩니다.

`channelSendOptions`를 빼면 기본값인 비동기 복제라 응답은 빠르지만, 바쁠 때 값이 사라지는 경우가 있습니다. 직접 재 보니 세션 120개 중 1개였고, `6`(상대가 받은 것을 확인)에서는 120개 모두 유지됐습니다.

이 앱의 war에는 복제에 필요한 설정(`distributable`)이 들어 있습니다. 운영 앱의 `web.xml`에도 이 설정이 있어야 하고, 세션에 넣는 객체가 직렬화돼야 하므로 **이 앱에서 유지된다고 운영 앱도 유지된다는 뜻은 아닙니다.**

### 장애와 함께 보기

한 서버에만 [WAS 스레드 고갈](#cpu와-스레드)을 내면 로드 밸런서가 그 서버를 빼는지 볼 수 있습니다. 시작과 중지는 로드 밸런서를 거치지 말고 **그 서버의 주소로 직접** 하세요. 실행 상태는 서버마다 따로입니다.

## 10. 이력

"상태" 화면에서 누가 언제 무엇을 했는지 봅니다. 파일로는 `chaos.home`(기본값은 임시 폴더의 `javalab`) 아래 `logs/audit.log`에 남습니다. API로 쓸 때 이름을 남기려면 `X-Operator` 헤더를 넣습니다. 한글 이름은 URL 인코딩해야 합니다.

```bash
curl -sS -X POST -H "X-Chaos-Client: curl" -H "X-Operator: kim" "$BASE/api/jvm/gc"; echo
api GET api/audit
```

장애를 낸 시각과 모니터링 도구가 알린 시각을 비교할 때 이 이력을 기준으로 삼으세요.

## 11. 설정

**설정 파일은 없어도 됩니다.** 이름이나 자주 쓰는 DB를 정해 두고 싶을 때만 만듭니다. WAS에서는 [설정 파일을 연결](DEPLOY.md#설정-파일-쓰기-선택)합니다. 내 PC에서는 `javalab.yml`을 만들고 `--spring.config.additional-location=file:./javalab.yml`을 붙여 실행합니다. 비밀번호가 들어가므로 저장소에 올리지 마세요. 이 저장소에서는 `.gitignore`에 들어 있습니다.

```yaml
chaos:
  # 이중화한 서버를 구분하는 이름. 영문, 숫자, . _ - 만. 비우면 호스트 이름
  instance-name: WAS1
  # 이력과 테스트 파일을 두는 곳
  home: /opt/javalab/data
  # 자주 쓰는 점검 대상
  targets:
    - { id: order-db, type: JDBC, vendor: postgres, host: db1, port: 5432, database: orders, username: app, password: "${ORDER_DB_PASSWORD}" }
    - { id: erp-db, type: JDBC, vendor: oracle, host: db2, port: 1521, database: ORCLPDB1, username: app, password: "${ERP_DB_PASSWORD}" }
    - { id: was-ds, type: JDBC, jndi-name: "java:comp/env/jdbc/orders" }
    - { id: pay-api, type: HTTP, url: "https://pay.example.com/health", expect-status: 200 }
  outbound:
    # 접속할 곳을 제한하고 싶을 때만 적는다. 적으면 여기와 targets에만 접속한다
    allowed-hosts: ["api.example.com", "10.0.0.5:8080", "*.internal.example.com"]
  limits:
    # 한 번에 채울 수 있는 디스크(MB). 다른 상한은 상태 화면의 "1회 실행 상한"에 있다
    disk-mb: 500
```

- DB 종류(`vendor`)는 `postgres`, `mysql`, `mariadb`, `oracle` 중 하나입니다.
- 상한 이름은 화면의 `diskMb`를 `disk-mb`처럼 바꿔 적습니다.
- 다른 PC에서 접속하게 하려면 `server.address: 0.0.0.0`을 설정합니다. 로그인이 없으므로 접속할 수 있는 누구나 장애를 낼 수 있습니다.
- 전체 항목은 [application.yml](../src/main/resources/application.yml)에 있습니다.

## 자주 나오는 오류

| 코드 | 뜻과 해결 |
|---|---|
| `PREFLIGHT_BLOCKED` | 이 환경에서는 위험해서 막았습니다. 메시지에 이유와 해결 방법이 나옵니다 |
| `CONTROL_PORT_FAILED` | 정한 제어 포트를 열지 못했습니다. 비어 있는 다른 포트를 쓰세요 |
| `ALREADY_RUNNING` | 같은 테스트가 실행 중입니다. 먼저 멈추세요 |
| `LIMIT_EXCEEDED` | 상한을 넘는 값입니다. 메시지에 범위가 나옵니다 |
| `TARGET_NOT_ALLOWED` | 허용하지 않은 주소입니다. 설정에 `allowed-hosts`를 적었다면 거기에 추가하세요. 클라우드 메타데이터 같은 특수 주소는 항상 막습니다 |
| `CLIENT_HEADER_REQUIRED` | 값을 바꾸는 요청에 `X-Chaos-Client` 헤더가 없습니다. 값은 아무거나 됩니다 |
| `HOST_NOT_ALLOWED` | 내 PC에서만 쓰는 설정인데 다른 주소로 접속했습니다. `localhost`로 접속하세요 |
