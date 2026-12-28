# javalab 설계서

작성일 2026-12-22 · 상태: 5단계까지 모두 구현됨

## 1. 목적과 범위

JVM, WAS, 네트워크, OS 리소스 장애를 버튼이나 REST 호출로 안전하게 재현하고 DB 연결을 점검해서 APM, Heap/Thread Dump, 로그 수집기, 타임아웃 설정이 제대로 동작하는지 검증하는 도구다.

초기 요구사항에서 DB 장애 재현은 빼고 연결 확인만 남겼고(7-3), 세 가지를 보강했다.

| 보강 | 내용 | 위치 |
|---|---|---|
| 여러 연결 테스트 | DB 여러 개(MongoDB 포함), HTTP, TCP, TLS, DNS, Redis를 등록해 두고 한 번에 점검 | 5장 |
| 호출 주고받기 | 외부로 호출을 보내고, 외부에서 오는 호출을 받아 기록하고 원하는 응답을 돌려줌 | 6장 |
| 환경별 동작 | Spring Boot 2.7/3.5/4.2, Java 8/11/17/21, Maven/Gradle, jar/war, 로컬/컨테이너에서 같은 소스로 동작하고, 안 되는 기능은 이유를 표시 | 3, 4장 |

**사용 형태:** 공용 서버의 WAS에 war로 잠깐 올려 테스트하고 내린다. Spring Boot 버전은 서버의 WAS에 맞춰 고르고, DB는 정하지 않고 실행할 때 고른다. 개인 PC와 컨테이너에서도 같은 소스로 동작한다.

**하지 않는 것:** 부하 테스트 도구(JMeter, k6) 대체, 다른 서버에 장애 주입, 운영 서버 상시 설치.

## 2. 전체 구조

```text
 브라우저 / curl / 외부 시스템
      │                         │
      │ :8080 (WAS 스레드)       │ :9090 (제어 전용 스레드 2개)
      ▼                         ▼
 ┌───────────────────────┐  ┌──────────────────┐
 │ 대시보드, /api/*       │  │ ControlServer     │
 │ /hook/* (호출 수신)    │  │ 상태 조회, 중지    │
 └──────────┬────────────┘  └────────┬─────────┘
            ▼                        │
 ┌───────────────────────┐           │
 │ 안전장치                │           │
 │ 사전점검                │           │
 │ → 상한 → 이력 기록      │           │
 └──────────┬────────────┘           │
            ▼                        ▼
 ┌─────────────────────────────────────────────┐
 │ JobRegistry: 모든 장애는 Job으로 실행, 중지, 만료 │
 └──┬────────┬───────────┬───────────────┬─────┘
   JVM   CPU/스레드   연결(DB 포함)/호출   I/O
```

### 핵심 결정

1. **제어 포트를 분리한다.** 스레드 풀 고갈을 재현하면 8080의 중지 버튼도 함께 먹통이 된다. JDK 내장 `com.sun.net.httpserver`로 별도 포트를 열면 WAS와 무관하게 중지할 수 있고, 외장 Tomcat에서도 똑같이 동작한다. Actuator의 관리 포트 분리는 내장 서버에서만 되므로 쓰지 않는다.
2. **모든 장애는 만료 시간이 있는 Job이다.** 중지를 잊어도 정해진 시간이 지나면 정리된다. 예외는 `synchronized` 데드락과 이미 죽은 JVM이다.
3. **WAS에 의존하는 코드는 최소로 줄인다.** `javax`와 `jakarta` 차이는 필터 등 몇 개 클래스에만 둔다.
4. **주 DB가 죽어 있어도 앱은 뜬다.** 연결을 점검하는 도구가 연결 실패로 못 뜨면 안 된다. Hikari `initialization-fail-timeout: -1`을 쓴다.
5. **실험용 서버에 올리는 것을 기본으로 본다.** 다른 앱과 WAS를 함께 쓸 때만 JVM 전체를 망가뜨리는 테스트를 설정으로 막는다(4-6).

## 3. 빌드 환경 설계

### 3-1. 버전 조합

Spring Boot는 세 세대 중에서 고른다. **서버의 WAS가 선택을 결정한다.** `javax`용 war는 Tomcat 10 이상에서, `jakarta`용 war는 Tomcat 9에서 동작하지 않는다.

| 선택 | Spring Boot | 서블릿 | 외장 WAS | 실행 가능 Java |
|---|---|---|---|---|
| `boot2` | 2.7.18 | javax, 4.0 | Tomcat 9 등 Servlet 3.1 ~ 4.0 WAS | 8 ~ 21 |
| `boot3` (기본) | 3.5.16 | jakarta, 6.0 | Tomcat 10.1 | 17 ~ 25 |
| `boot4` | 4.2.1 | jakarta, 6.1 | Tomcat 11 | 17 ~ 27 |

| | Java 8 | Java 11 | Java 17 | Java 21 |
|---|---|---|---|---|
| `boot2` | O | O | O | O |
| `boot3` | - | - | O | O |
| `boot4` | - | - | O | O |

- Java만 고르면 Boot는 자동으로 정해진다: 8과 11은 `boot2`, 17과 21은 `boot3`. 불가능한 조합은 빌드 시작 시 이유를 알려주고 중단한다.
- 같은 세대 안에서는 버전을 덮어쓸 수 있다(예: `-PspringBootVersion=3.4.13`). 검증 대상은 위 세 버전뿐이다.
- 빌드 도구는 Gradle **8.14**와 Maven **3.6.3 이상**을 wrapper로 고정한다. Boot 2.7.18은 Gradle 8.x까지, Boot 4.2는 8.14부터 지원하므로 8.14가 세 세대를 모두 빌드할 수 있는 버전이다.
- `boot3`와 `boot4`로 빌드할 때는 빌드 도구 자체도 Java 17 이상에서 돌아야 한다.
- **지원 종료 주의:** Boot 2.7과 3.5는 무료 지원이 끝났다(3.5는 2026-06-30). WAS가 Tomcat 11이면 지원 중인 `boot4`를 쓴다.

### 3-2. 소스 구성

모듈을 나누지 않고 초기 요구사항의 단일 프로젝트 구조를 유지한다. 세대별로 갈리는 지점은 서블릿 패키지와 Jackson 버전 두 가지이므로, 공통 소스에 해당 폴더를 조합해서 컴파일한다.

```text
src/main/java             공통 (Java 8 문법, javax/jakarta/Jackson 직접 import 금지)
src/main/java-javax       javax.servlet 필터
src/main/java-jakarta     jakarta.servlet 필터
src/main/java-jackson2    JSON 변환 어댑터 (com.fasterxml.jackson)
src/main/java-jackson3    JSON 변환 어댑터 (tools.jackson)
```

| 선택 | 조합 |
|---|---|
| `boot2` | javax + jackson2 |
| `boot3` | jakarta + jackson2 |
| `boot4` | jakarta + jackson3 |

공통 코드를 미리 컴파일한 jar로 공유하지 않는 이유는 Spring 5와 6 사이에 메서드 시그니처가 달라진 곳이 있어서다(예: `ResponseEntity.status`). 소스는 같아도 세대별로 다시 컴파일해야 안전하다.

공통 소스 규칙:

- `var`, 텍스트 블록, `List.of`, record 금지. `java8` 빌드가 실패하는 것으로 걸러낸다.
- `@RequestParam("sizeMb")`처럼 이름을 항상 명시한다. Spring 6.1부터는 `-parameters` 없이 이름을 추론하지 못한다.
- `@PostConstruct`, `@Valid` 대신 `InitializingBean`과 자체 상한 검사를 쓴다. 둘 다 패키지가 갈린다.
- Boot 자동 설정 클래스를 직접 import하지 않는다. Boot 4에서 패키지가 옮겨졌다. 제외할 때는 `spring.autoconfigure.exclude`에 이름으로 적는다.
- Swagger UI는 springdoc을 쓴다. Boot 세대마다 맞는 버전이 다르므로(2.7은 1.x, 3.x는 2.x, 4.x는 구현할 때 확인) 버전 조합과 함께 선택하고, 외부에 열린 환경에서는 끈다.
- Spring Security는 넣지 않는다. 세대별 설정 방식이 달라서 단순 필터가 유지보수에 유리하다.

### 3-3. 명령

| 목적 | Maven | Gradle |
|---|---|---|
| 기본(boot3, 17, jar) | `./mvnw clean package` | `./gradlew build` |
| Tomcat 9 + Java 8용 war | `./mvnw clean package -Pjava8,war` | `./gradlew build -PjavaVersion=8 -Ppackaging=war` |
| Tomcat 9 + Java 17용 war | `./mvnw clean package -Pjava17,boot2,war` | `./gradlew build -PjavaVersion=17 -Pboot=2 -Ppackaging=war` |
| Tomcat 10.1용 war | `./mvnw clean package -Pwar` | `./gradlew build -Ppackaging=war` |
| Tomcat 11 + Java 21용 war | `./mvnw clean package -Pjava21,boot4,war` | `./gradlew build -PjavaVersion=21 -Pboot=4 -Ppackaging=war` |
| 바로 실행 | `./mvnw spring-boot:run` | `./gradlew bootRun` |

산출물 이름에 조합을 넣는다: `javalab-boot2-java8.war`. 잘못된 WAS에 올리는 실수를 줄이려는 것이다.

### 3-4. 빌드 스크립트에서 걸리기 쉬운 곳

| 문제 | 처리 |
|---|---|
| Maven `<parent>` 버전은 프로필로 못 바꿈 | parent를 쓰지 않고 `spring-boot-dependencies` BOM을 `${spring-boot.version}`으로 import |
| Maven에서 `java17`과 `boot2`가 같은 속성을 설정 | 나중에 선언된 프로필이 이기므로 `boot*`를 `java*` 뒤에 선언 |
| `activeByDefault` 프로필은 `-Pwar`만 줘도 꺼짐 | 기본값은 프로필이 아니라 `<properties>`에 둠 |
| Gradle `plugins {}`의 Boot 버전을 조건으로 못 바꿈 | `settings.gradle`의 `pluginManagement`에서 `boot`와 `javaVersion`을 보고 결정 |
| Maven은 JDK를 자동 선택하지 않음 | `JAVA_HOME` 기준. 필요 버전보다 낮으면 enforcer가 안내 후 중단 |
| war에 내장 Tomcat이 섞임 | Maven `provided`, Gradle `providedRuntime` |
| 두 도구의 의존성이 서로 어긋남 | 버전은 BOM에 맡기고, BOM 밖의 버전은 양쪽을 비교하는 검사를 둠 |

빌드 도구, Boot 세대, 대상 Java, 패키징을 `build-info.properties`에 기록해 대시보드에 표시한다.

## 4. 실행 환경 설계

### 4-1. 환경 감지

시작할 때 아래를 한 번 감지해 `/api/system/info`와 시작 로그에 남긴다.

- Java 버전, 벤더, JVM 옵션, GC, OS, 코어 수. `-D`와 에이전트 옵션은 비밀번호나 다른 앱의 값이 섞일 수 있어 이름만 보여주고 값은 가린다
- 실행 형태: IDE / jar / 외장 Tomcat war
- 컨테이너 여부, cgroup 메모리·CPU·PID 제한, Kubernetes 여부
- 활성 프로필, 빌드 정보

### 4-2. 사전 점검 (Preflight)

장애 시나리오는 실행 전에 환경을 확인하고 `READY`, `LIMITED`, `BLOCKED` 중 하나와 이유를 돌려준다. 대시보드는 `BLOCKED` 버튼을 비활성화하고 이유를 보여준다.

| 시나리오 | 확인 | 결과 |
|---|---|---|
| Metaspace OOM | `MaxMetaspaceSize` 미설정 | LIMITED. OOM 없이 클래스 상한까지만 늘어남(10만 개에 1GB쯤) |
| Direct Memory OOM | 한도가 컨테이너 여유 메모리보다 큼 | LIMITED. Java OOM보다 OOMKill이 먼저 올 수 있음 |
| 강제 GC, Direct 해제 | `DisableExplicitGC` 켜짐 | LIMITED. `System.gc()`가 무시됨 |
| Heap OOM | `ExitOnOutOfMemoryError` 켜짐 | LIMITED. 앱이 종료됨을 경고 |
| 대량 스레드 생성 | 컨테이너가 아니거나 PID 제한 없음 | 상한까지만 허용. 호스트 전체에 영향을 줄 수 있음 |
| 컨테이너 메모리 | 8u372, 11.0.16 미만에서 cgroup v2 | LIMITED. JVM이 컨테이너 한도를 인식하지 못할 수 있음 |
| 디스크 채우기 | 남은 공간이 예약분 미만 | BLOCKED |
| 영향 범위가 JVM인 시나리오 | 외장 WAS이고 `chaos.exclusive-jvm=false` | BLOCKED (4-6) |
| 스레드 고갈 | 제어 포트를 열지 못함 | LIMITED. 시작할 때 비어 있는 포트를 정해야 함. 정하지 않으면 거부 |

### 4-3. 실행 형태별 차이

| 항목 | jar | 외장 Tomcat war | Docker |
|---|---|---|---|
| JVM 옵션 | `java -Xmx...` | `CATALINA_OPTS` (**모든 앱에 적용, 재시작 필요**) | `JAVA_TOOL_OPTIONS` |
| 포트, 워커 수 | `application.yml` | `server.xml` (앱 설정 무시됨) | 환경 변수 |
| 경로 | `/` | `/{war 이름}` | `/` |
| OOM 영향 | 이 앱만 | **같은 Tomcat의 다른 앱까지** | 이 컨테이너만 |

- war 경로가 달라지므로 대시보드는 상대 경로로만 API를 호출한다.
- war를 내릴 때 Job, 풀, 제어 포트, 스레드를 모두 정리한다. 놓치면 재배포할 때 클래스로더가 샌다.
- MySQL 정리 스레드와 등록된 JDBC 드라이버도 war를 내릴 때 직접 정리한다.
- 외장 Tomcat에서 워커 수는 MBean으로 읽고, 못 읽으면 "알 수 없음"으로 표시한다.

### 4-4. 프로필과 DB 선택

| 프로필 | 역할 |
|---|---|
| (없음) | H2. 설치 없이 바로 실행하고 모든 기능을 쓸 수 있음 |
| `mysql`, `mariadb`, `postgres`, `oracle`, `mongo` | 기본 DB 지정 |

**DB는 빌드할 때 정하지 않는다.** 모든 드라이버를 war에 넣고 실행할 때 고른다. 여러 DB를 동시에 등록할 수 있고, 프로필은 그중 기본값만 정한다. DB가 바뀌어도 다시 빌드하거나 배포하지 않는다.

- 드라이버 버전은 Boot 세대를 따른다. 예를 들어 MongoDB 드라이버는 `boot2` 4.6.1, `boot3` 5.5.2, `boot4` 5.13.0이다. 최신 드라이버는 오래된 DB 서버를 지원하지 않을 수 있으므로 드라이버 버전만 따로 덮어쓸 수 있게 한다.
- MongoDB 드라이버가 있으면 Spring Boot가 `localhost:27017` 접속을 자동으로 시도한다. 이 자동 설정을 끄고 등록된 대상에만 접속한다.
- H2는 `application.yml` 기본값으로 둔다. `h2`를 기본 프로필로만 지정하면 다른 프로필을 켜는 순간 H2 설정이 빠지기 때문이다.
- 접속 정보는 외부 설정 파일이나 환경 변수로 받고 저장소에는 넣지 않는다. 공용 WAS에서는 4-6의 방법을 쓴다.

### 4-5. Docker Compose

개발과 검증에 쓴다. 서버에 올리기 전에 위험한 테스트를 자원 제한이 걸린 컨테이너에서 먼저 돌려 본다.

| 서비스 | 용도 |
|---|---|
| `app` | `JAVA_VERSION`, `BOOT` 인자로 버전 선택. 메모리, CPU, `pids_limit` 설정 |
| `peer` | 같은 이미지의 두 번째 인스턴스. 서로 호출하는 테스트용 |
| `mysql`, `mariadb`, `postgres`, `oracle`, `mongo`, `redis` | 연결 대상. compose 프로필로 필요한 것만 실행 |
| `tomcat9`, `tomcat10`, `tomcat11` | war 배포 확인 |

컨테이너에서 호스트의 서비스를 부를 때는 `localhost`가 아니라 `host.docker.internal`을 쓴다. 대상이 `localhost`이고 컨테이너 안이면 화면에서 이 점을 안내한다.

### 4-6. 공용 WAS에서 쓰기

같은 WAS의 앱들은 JVM 하나를 나눠 쓴다. 이 앱에서 낸 Heap OOM은 다른 앱도 죽이고, 스레드 고갈은 다른 앱의 요청까지 막는다. war를 내려도 이미 난 피해는 복구되지 않을 수 있다.

**권장: 같은 서버에 테스트용 WAS 인스턴스를 따로 띄운다.** Tomcat이면 설치본은 그대로 두고 `CATALINA_BASE`만 새로 만들어 포트와 힙을 분리한다. WAS 자체가 검증 대상이 아니면 jar로 실행해도 된다. 그래도 CPU와 디스크는 서버 전체가 공유한다.

시나리오를 영향 범위로 나눈다. 기본은 모두 허용이고, 다른 앱과 WAS를 함께 쓰면 `chaos.exclusive-jvm=false`로 JVM 범위를 막는다. 0.3.0까지는 막는 것이 기본이었다.

| 범위 | 시나리오 | `exclusive-jvm=false` | 기본값 |
|---|---|---|---|
| 앱 | 연결 점검, 호출 보내기와 받기, 응답 지연, 상태 코드, `REENTRANT` 데드락, 유한 재귀 | 허용 | 허용 |
| JVM | Heap/Metaspace/Direct OOM, 스레드 고갈, 대량 스레드, `SYNCHRONIZED` 데드락, 강제 GC | **차단** | 허용 |
| 서버 | CPU 부하, 디스크 채우기, 로그 폭탄 | 낮은 상한 (9-3) | 낮은 상한 (9-3) |

이 값은 설정 파일로만 바꿀 수 있다. 화면에는 버튼을 두지 않는다.

**잠깐 쓰는 용도에 맞춘 장치**

- **실행 전 확인:** 위험도가 높은 테스트는 화면에서 영향과 복구 방법을 보여주고 한 번 더 묻는다. API에서는 묻지 않는다.
- **방치 경고:** 배포 후 24시간이 지나면 화면과 로그에 "내리지 않은 테스트 앱"이라고 알린다. 스스로 내리지는 않는다.
- **정리 확인:** war를 내리기 전에 `/api/reset`으로 남은 파일, 커넥션, 스레드가 없는지 확인한다.

**war 하나만 넣어도 모든 기능이 된다.** 0.4.0까지는 `chaos` 프로필이 있어야 위험한 테스트를 쓸 수 있었다. 설정이 필요할 때는 이 앱에만 적용되게 한다. `CATALINA_OPTS`에 `-Dspring.profiles.active`를 넣으면 같은 WAS의 다른 Spring 앱까지 바뀌고 재시작도 필요하다. Tomcat에서는 이 앱의 컨텍스트 파일을 쓴다.

```xml
<!-- conf/Catalina/localhost/javalab.xml -->
<Context docBase="/opt/javalab/javalab.war">
  <Parameter name="spring.config.additional-location" value="file:/opt/javalab/javalab.yml"/>
</Context>
```

이때 war는 `webapps`가 아닌 `/opt/javalab`에 둔다. 이 XML 파일을 넣으면 배포되고 지우면 내려가므로, 잠깐씩 띄우고 내릴 때 war와 설정 파일은 그대로 남는다.

DB 비밀번호는 `javalab.yml`에 두고 WAS 계정만 읽게 한다. WAS에 같은 이름의 시스템 속성이 이미 있으면 그쪽이 우선하므로, 실제 적용된 프로필을 화면에 표시한다. 다른 WAS는 각자의 앱별 설정 방법을 따른다.

- 파일과 로그는 WAS의 실행 위치가 아니라 `chaos.home` 아래에만 만든다.
- 제어 포트 9090이 이미 쓰이고 있으면 앱은 뜨되 경고하고, WAS 스레드 고갈은 시작할 때 비어 있는 포트를 정해야 한다. 기본값은 `chaos.control.port`로 바꾼다.

## 5. 연결 테스트 (`/api/conn/*`)

### 5-1. 대상 등록

대상은 설정 파일에 미리 적거나 화면에서 추가한다. 화면에서 추가한 것은 메모리에만 있고 재시작하면 사라진다.

```yaml
chaos:
  targets:
    - { id: order-db,  type: JDBC,  vendor: postgres, host: db1, port: 5432, database: orders,
        username: "${ORDER_DB_USER}", password: "${ORDER_DB_PASSWORD}" }
    - { id: log-db,    type: MONGO, host: mongo1, port: 27017, database: logs }
    - { id: was-ds,    type: JDBC,  jndi-name: "java:comp/env/jdbc/orders" }
    - { id: pay-api,   type: HTTP,  url: "https://pay.internal/health", expect-status: 200 }
    - { id: cache,     type: REDIS, host: redis, port: 6379 }
    - { id: legacy-mq, type: TCP,   host: 10.0.0.5, port: 1414 }
```

### 5-2. 종류

앞 단계가 성공해야 다음으로 넘어가고, 단계마다 걸린 시간을 남긴다. "연결 안 됨"이 아니라 **어디서 막혔는지**를 보여주는 것이 목적이다.

| 종류 | 점검 단계 |
|---|---|
| DNS | 이름 해석, 반환된 IP 전체 |
| TCP | DNS → 접속 |
| TLS | DNS → 접속 → 핸드셰이크. 프로토콜, 인증서 만료일, 이름 일치 |
| HTTP | DNS → 접속 → (TLS) → 첫 바이트 → 상태 코드 |
| JDBC | DNS → 접속 → 로그인 → 검증 쿼리. DB 종류와 버전 |
| JDBC (JNDI) | 이름 조회 → 대여 → 검증 쿼리. WAS에 설정된 DataSource 확인 |
| MONGO | DNS → 접속 → 인증 → `ping` 명령. 서버 버전, 단독/레플리카셋 구분 |
| REDIS | DNS → 접속 → `PING` (소켓으로 직접 전송, 라이브러리 불필요) |

WAS의 DataSource는 다른 앱과 같이 쓸 수 있으므로 **점검할 때만 잠깐 빌린다**. JNDI 이름은 설정 파일에서만 등록할 수 있다.

Kafka, MQ, SMTP는 우선 TCP로 확인하고, 필요하면 `conn/Prober`에 종류를 추가한다.

앱이 쓰는 기본 DB는 `primary`라는 이름으로 항상 목록에 있고 대여 → 검증 쿼리로 점검한다. MongoDB는 `ping`이 인증 없이도 성공하므로 컬렉션 목록 조회까지 해서 권한을 확인하고, 없는 DB 이름도 오류 없이 받아 주므로 컬렉션이 없으면 이름이 틀렸을 수 있다고 알려준다. 레플리카셋이 알려주는 다른 주소로는 접속하지 않는다.

### 5-3. API

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/conn/targets` | 목록과 마지막 결과 (비밀번호 제외) |
| POST | `/api/conn/targets` | 추가 |
| DELETE | `/api/conn/targets/{id}` | 삭제. 점검할 때마다 새로 접속하므로 닫을 풀은 없음 |
| POST | `/api/conn/targets/{id}/test` | 하나 점검. `count`, `intervalMs`로 반복 |
| POST | `/api/conn/test-all` | 전체 병렬 점검 |
| POST | `/api/conn/monitor` | 주기 점검 Job. 끊기고 복구된 시각을 기록 |

```json
{
  "target": "order-db", "ok": false, "failedStage": "LOGIN",
  "stages": [
    {"name": "DNS",   "ok": true,  "ms": 3, "detail": "10.0.0.12"},
    {"name": "TCP",   "ok": true,  "ms": 1},
    {"name": "LOGIN", "ok": false, "ms": 42, "errorType": "AUTH_FAILED", "sqlState": "28P01"}
  ],
  "hint": "네트워크는 정상입니다. 계정과 비밀번호를 확인하세요."
}
```

반복 점검은 성공률, 최소, 평균, p95, 최대를 함께 반환한다. `test-all`은 전용 스레드 풀을 쓰고 전체 제한 시간을 둬서 한 대상이 멈춰도 나머지 결과는 나온다.

### 5-4. 오류 분류 (연결, 호출 공통)

| errorType | 의미 | 흔한 원인 |
|---|---|---|
| `DNS_FAILED` | 이름 해석 실패 | 오타, DNS 설정 |
| `CONNECT_REFUSED` | 즉시 거절 | 프로세스 미기동, 포트 오류 |
| `CONNECT_TIMEOUT` | 응답 없음 | 방화벽 drop, 라우팅 |
| `READ_TIMEOUT` | 연결 후 응답 없음 | 상대 처리 지연 |
| `TOTAL_TIMEOUT` | 조금씩 응답이 오지만 전체 제한 시간 초과 | 느린 전송. Read Timeout으로는 못 잡음 |
| `RESET` | 상대가 연결을 끊음 | 유휴 타임아웃, L4, 프로세스 종료 |
| `INCOMPLETE_RESPONSE` | 응답 도중 끊김 | 상대 프로세스 종료, 프록시 제한 |
| `PROTOCOL_ERROR` | 예상한 프로토콜이 아님 | 포트 오류 |
| `UNREACHABLE` | 상대까지 가는 경로 없음 | 라우팅, 네트워크 단절 |
| `TLS_FAILED` | 핸드셰이크 실패 | 인증서 만료, 프로토콜 불일치 |
| `AUTH_FAILED` | 인증 거절 | 계정 정보 |
| `DB_NOT_FOUND` | DB 이름이 틀리거나 그 DB에 권한이 없음 | 이름 오타, Oracle 서비스 이름, 권한 누락 |
| `POOL_TIMEOUT` | 풀에서 대여 실패 | 커넥션 누수, 풀 크기 부족 |
| `UNEXPECTED_STATUS` | 기대한 상태 코드가 아님 | 상대 앱 오류, 인증 필요 |
| `NOT_ALLOWED` | 허용 목록을 적었는데 거기 없는 주소, 또는 메타데이터 주소 | `chaos.outbound.allowed-hosts` 설정 |
| `NOT_FOUND` | JNDI 이름이나 DataSource가 없음 | WAS 리소스 설정 |

## 6. 호출 주고받기

### 6-1. 보내기 (`/api/call/*`)

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/call/send` | 한 번 호출하고 결과 반환 |
| POST | `/api/call/burst` | 횟수와 동시성을 지정한 반복 호출 Job |
| POST | `/api/call/relay` | 다음 인스턴스로 연쇄 호출 (분산 추적 확인용) |
| GET | `/api/call/history` | 최근 호출 200건 |

```json
{
  "method": "POST", "url": "http://peer:8080/hook/order",
  "headers": {"Content-Type": "application/json"}, "body": "{\"id\":1}",
  "connectTimeoutMs": 1000, "readTimeoutMs": 3000,
  "retry": 0, "keepAlive": true, "followRedirects": false
}
```

- 결과에는 상태, 헤더, 본문 앞부분, 단계별 시간, `errorType`, 시도 횟수를 담는다.
- 클라이언트는 Apache HttpClient 5를 세 세대 공통으로 쓴다. JDK `HttpURLConnection`은 PATCH를 지원하지 않고 실패한 POST를 몰래 재시도할 수 있어서 장애 테스트에 맞지 않는다.
- HttpClient 풀을 작게 잡아 **외부 API 지연 때문에 호출 풀이 고갈되는 상황**도 재현한다.
- `X-Request-Id`와 `traceparent`는 받은 값을 그대로 전달하고, 없으면 `X-Request-Id`만 만든다. `relay`는 홉 수를 헤더로 세어 5번에서 끊는다.
- 호출 하나는 재시도와 리다이렉트를 포함해 60초를 넘지 않는다. 재시도는 연결 오류와 502, 503, 504에만 한다. 이력의 URL에서 쿼리는 지운다.

### 6-2. 받기 (`/hook/{channel}/**`)

모든 메서드를 받아 기록하고, 채널마다 정해 둔 응답을 돌려준다. 외부 시스템의 웹훅, 콜백, 재시도 동작을 확인하는 용도다.

| 메서드 | 경로 | 설명 |
|---|---|---|
| ANY | `/hook/{channel}/**` | 수신. 설정이 없으면 200과 수신 ID 반환 |
| GET | `/api/hook/{channel}/requests` | 받은 요청 목록 (시각, 메서드, 경로, 헤더, 본문, IP) |
| PUT | `/api/hook/{channel}/rule` | 응답 규칙 설정 |
| POST | `/api/hook/{channel}/replay/{id}` | 받은 요청을 등록된 대상으로 다시 전송 |
| DELETE | `/api/hook/{channel}` | 기록과 규칙 삭제 |
| ANY | `/api/web/echo` | 보낸 내용을 그대로 반환. 프록시가 헤더를 바꾸는지 확인 |
| GET, POST, DELETE | `/api/web/session` | 세션 유지 확인. 세션을 잃어도 GET은 새로 만들지 않음. `count=false`면 확인 횟수도 올리지 않음 |
| POST | `/api/web/session/call` | 홈의 호출 버튼. 세션이 없으면 만들고, 응답한 서버와 호출 전 세션 상태를 돌려줌 |

```json
{
  "sequence": [
    {"status": 503, "times": 2},
    {"status": 200, "delayMs": 500, "body": "{\"result\":\"ok\"}"}
  ],
  "callback": {"targetId": "partner-api", "afterMs": 2000}
}
```

위 규칙은 두 번 503을 준 뒤 성공시켜 상대의 **재시도 로직**을 검증하고, 응답 2초 뒤에 **비동기 콜백**을 보낸다. 마지막 항목은 계속 반복된다.

채널당 최근 100건, 본문은 64KB까지 메모리에 보관한다. `Authorization`, `Cookie`와 이름에 `token`, `secret`, `password`가 들어간 헤더는 가려서 저장한다. 가린 헤더는 `replay` 때도 전송되지 않는다. 콜백은 400 미만으로 응답한 요청에만 보낸다. 콜백으로 온 호출에는 다시 콜백하지 않아 서로 끝없이 부르는 일을 막는다.

### 6-3. 고장 난 서버 흉내 (`/api/call/fault-server`)

HTTP 수준에서는 만들 수 없는 장애를 위해 소켓 서버를 잠시 띄운다. 외부 네트워크 없이도 같은 결과를 반복해서 얻을 수 있다.

| 모드 | 동작 | 호출한 쪽에서 보이는 것 |
|---|---|---|
| `HANG` | 접속만 받고 침묵 | Read Timeout |
| `RESET` | 접속 후 RST 전송 | Connection reset |
| `DRIP` | 1바이트씩 천천히 전송 | Read Timeout이 안 걸리는 느린 응답 |
| `TRUNCATE` | `Content-Length`보다 적게 보내고 종료 | 본문 중간 끊김 |
| `GARBAGE` | HTTP가 아닌 데이터 전송 | 프로토콜 오류 |

Connection Timeout은 문서용 예약 IP `192.0.2.1`로 재현한다. 네트워크 장비에 따라 타임아웃 대신 즉시 거절될 수 있으므로 실제로 나온 `errorType`을 그대로 표시한다.

### 6-4. 두 인스턴스 시나리오

```text
[app] --POST /hook/order--> [peer]   peer 규칙: 503 두 번, 이후 200
[app] <--callback 2초 후---- [peer]
```

앱이 하나뿐이면 자기 자신을 대상으로 할 수 있다. 다만 워커 스레드를 요청과 응답 양쪽에서 쓰므로 `burst` 동시성을 워커 수의 절반 이하로 제한한다.

## 7. 장애 시나리오 상세

위험도가 **높음**이면 화면에서 실행하기 전에 한 번 더 묻는다.

### 7-1. JVM (`/api/jvm/*`)

| 경로 | 파라미터 | 위험 | 구현 메모 |
|---|---|---|---|
| `POST /heap/leak` | `maxMb, chunkKb, intervalMs, shape, minutes` | 높음 | `BYTES`: 큰 배열. `OBJECTS`: 작은 객체 그래프, 덤프 분석 연습용 |
| `POST /heap/exhaust` | `maxMb, minutes` | 높음 | 즉시 고갈 |
| `POST /heap/clear` | | 낮음 | 비운 뒤 GC 전후 사용량 반환 |
| `POST /metaspace` | `maxClasses, minutes` | 높음 | 새 ClassLoader로 템플릿 클래스를 반복 정의. CGLIB/Javassist와 달리 Java 17의 접근 제한에 걸리지 않음 |
| `POST /stackoverflow` | `depth` (0은 무한) | 중간 | 전용 스레드에서 실행하고 도달 깊이 반환 |
| `POST /direct` | `maxMb, chunkMb, minutes` | 높음 | 해제는 참조 제거 후 GC에 의존 |
| `POST /gc` | | 낮음 | 전후 사용량과 GC 횟수 비교 |

OOM이 나면 Job 스레드에서 잡아 기록하고 붙잡은 메모리를 바로 놓는다. 상한에 먼저 닿으면 중지하거나 `minutes`가 지날 때까지 붙잡아 덤프를 뜰 수 있게 한다. OOM이 난 순간에는 다른 스레드도 할당에 실패할 수 있으므로, 실행 전 확인 창에서 끝난 뒤 재시작을 권한다.

### 7-2. CPU, 스레드 (`/api/cpu/*`, `/api/thread/*`)

| 경로 | 파라미터 | 위험 | 구현 메모 |
|---|---|---|---|
| `POST /cpu/spike` | `threads, seconds` | 중간 | 중지 신호를 주기적으로 확인 |
| `POST /thread/starve` | `count, seconds, controlPort(선택)` | 높음 | 자기 자신에게 `count`번 요청을 보내 워커를 실제로 점유 |
| `POST /thread/deadlock` | `type, minutes` | 높음 | 아래 참고 |
| `POST /thread/create` | `count, minutes` | 높음 | 대기 상태의 데몬 스레드 생성, 일괄 종료 가능 |
| `GET /thread/dump` | | 낮음 | 스레드 덤프와 데드락 탐지 결과 |

`starve`가 보낸 요청은 `GET /thread/hold`에서 기다린다. 실행할 때마다 바뀌는 키가 있어야 하므로 밖에서 이 경로로 WAS 스레드를 막을 수 없다. 제어 포트의 스레드는 시작할 때 미리 만든다. 스레드를 더 만들 수 없을 때도 중지해야 하기 때문이다.

데드락은 두 방식을 제공한다. `SYNCHRONIZED`는 jstack 분석에 맞지만 **재시작 외에는 풀 방법이 없다**. `REENTRANT`는 `lockInterruptibly`를 써서 중지 버튼으로 풀린다. 기본값은 `REENTRANT`다.

### 7-3. DB

DB에는 장애를 일으키지 않는다. 경로, 계정, DB 이름이 맞는지와 간단한 쿼리가 되는지만 5장의 연결 테스트로 확인한다. 커넥션 누수, 슬로우 쿼리, 데드락, 대량 배치는 만들지 않는다. 공용 서버에서 잠깐 쓰는 용도에 비해 다른 사람이 쓰는 DB에 줄 부담이 크기 때문이다. 테이블을 만들거나 데이터를 바꾸는 일도 없다.

### 7-4. 웹 (`/api/web/*`)

| 경로 | 파라미터 | 설명 |
|---|---|---|
| `GET /delay` | `seconds` | 지정 시간 후 응답 |
| `GET /status/{code}` | `message` | 200 ~ 599. 204와 304는 본문 없이 반환 |
| `GET /payload` | `sizeMb` | JSON을 스트리밍으로 생성해 힙을 쓰지 않음 |
| `GET /download`, `POST /upload` | `sizeMb` / 파일 | 업로드는 크기와 체크섬만 계산하고 버림 |

### 7-5. I/O (`/api/io/*`)

| 경로 | 파라미터 | 위험 | 설명 |
|---|---|---|---|
| `POST /log/flood` | `lines, ratePerSecond, stackDepth, level, output` | 중간 | `FILE`: 전용 파일, 10MB씩 최대 3개. `LOGGER`: 앱 로그(외장 WAS는 보통 `catalina.out`). 롤링을 앱이 정할 수 없어 총량만 제한 |
| `POST /disk/fill` | `sizeMb, minutes` | 높음 | 실제 데이터를 써서 공간을 점유. 중지하거나 만료되면 삭제 |
| `GET /disk/files`, `DELETE /disk/files` | | 낮음 | 전용 폴더 안의 `chaos-*.tmp`만 대상 |

## 8. 공통 규약

### 8-1. Job

상태는 `RUNNING → COMPLETED | STOPPED | EXPIRED | FAILED`다.

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/jobs` | 실행 중이거나 최근에 끝난 Job |
| POST | `/api/jobs/{id}/stop` | 하나 중지 |
| POST | `/api/reset` | 전체 초기화. 항목별 성공 여부 반환 |
| GET | `/api/audit` | 최근 실행 이력 |
| GET | `/api/system/preflight` | 시나리오별 실행 가능 여부 |

`:9090`에서는 `GET /status`, `POST /stop-all`과 최소 화면만 제공한다. 초기화로 풀지 못한 항목(예: `SYNCHRONIZED` 데드락)은 성공으로 보고하지 않고 `restartRequired: true`로 알린다.

### 8-2. 응답 형식

```json
{"success": true,  "data": {}, "jobId": "cpu-7f3a", "requestId": "..."}
{"success": false, "error": {"code": "LIMIT_EXCEEDED", "message": "seconds는 최대 300입니다"}, "requestId": "..."}
```

오류 코드: `HOST_NOT_ALLOWED`(403), `CLIENT_HEADER_REQUIRED`(403), `AUDIT_FAILED`(500), `LIMIT_EXCEEDED`(400), `PREFLIGHT_BLOCKED`(409), `ALREADY_RUNNING`(409), `CONTROL_PORT_FAILED`(409), `TARGET_NOT_ALLOWED`(403). `/api/web/status`, `/hook`은 이 형식을 따르지 않고 지정한 응답을 그대로 준다.

## 9. 안전장치

### 9-1. 접근 제어

- jar 실행은 8080과 9090 모두 기본으로 `127.0.0.1`에만 연다.
- **인증은 두지 않는다.** 내부망의 테스트 서버에 잠깐 띄우는 용도라, 0.2.0까지 있던 토큰을 없앴다. 주소를 아는 사람은 누구나 조회하고 장애를 낼 수 있으므로, 접속 범위는 Tomcat의 IP 제한이나 방화벽으로 정한다.
- 주소를 `127.0.0.1` 밖으로 열거나 외장 WAS에 배포하면 외부에 열린 환경으로 보고, `Host` 확인을 하지 않는다.
- 이 PC에서만 쓰는 로컬에서는 `Host`가 localhost일 때만 받는다. 외부 도메인을 127.0.0.1로 돌려 브라우저의 출처 검사를 피하는 공격(DNS rebinding)을 막는다.
- 공용 WAS에서도 제어 포트는 `127.0.0.1`에만 열고 SSH 터널로 접속한다.
- 잠깐 쓰는 용도라 사용자별 계정은 두지 않는다. IP와 `X-Operator`로 기록을 남긴다.
- 컨테이너에서는 `0.0.0.0`으로 열되 호스트 쪽 포트 매핑을 `127.0.0.1`로 제한한다.
- 상태를 바꾸는 요청은 `X-Chaos-Client` 헤더를 요구한다. 다른 웹사이트가 사용자의 브라우저로 localhost를 호출하는 것을 막는다.
- `/hook`은 외부 시스템이 부르므로 `X-Chaos-Client` 없이 연다. 채널은 처음 부를 때 만들고, 채널 수와 크기, 보관 건수로 제한한다.

### 9-2. 외부 호출 제한

이 앱은 서버에서 임의 주소를 호출할 수 있어, 접속할 수 있는 사람에게는 내부망으로 가는 통로가 된다. 설정 없이 쓰는 편의를 택해 기본은 제한하지 않는다(0.4.0까지는 제한했다). 여러 사람이 접속하는 망이면 아래 목록을 적거나 접속할 IP를 제한한다.

- `chaos.outbound.allowed-hosts`를 적으면 자기 자신, 설정에 등록된 대상, 목록에 있는 주소만 호출한다.
- 목록을 적었어도 `127.0.0.1`에만 연 환경에서는 localhost의 다른 포트도 허용한다. 쓰는 사람이 이미 직접 접속할 수 있는 곳이다. 외부에 연 환경과 외장 WAS에서는 자기 포트만 허용한다.
- 화면에서 대상을 추가할 때도 같은 허용 목록을 적용한다.
- 클라우드 메타데이터 주소(`169.254.169.254` 등 링크 로컬)는 항상 막는다.
- DNS 해석 후의 IP로 검사하고 그 IP로 접속한다. 리다이렉트를 따라갈 때도 매번 다시 검사한다.
- 화면에서 DB를 추가할 때 JDBC URL을 통째로 받지 않고 종류, 호스트, 포트, DB 이름만 받는다. 드라이버 옵션으로 코드 실행이나 파일 읽기가 가능한 경우가 있기 때문이다.

### 9-3. 상한 (기본값, 설정으로 조정)

| 항목 | jar, 컨테이너 | war |
|---|---|---|
| 힙, Direct 할당 | 1회 2,048MB | 2,048MB |
| Metaspace 클래스 | 100,000개 | 100,000개 |
| 스레드 생성 | 2,000개 | 500개 |
| CPU 부하 | 코어 수 x 2 스레드, 300초 | 코어 수의 절반, 60초 |
| 디스크 | 1회 1,024MB, 최소 2GB는 남김 | 1회 256MB, 최소 10GB는 남김 |
| WAS 스레드 고갈 요청 | 1,000개 | 500개 |
| 로그 | 100,000줄, 200MB | 10,000줄, 50MB |
| 응답 지연 | 300초 | 60초 |
| 동시 응답 지연 | 100개 | 10개 |
| 페이로드, 업로드 | 100MB | 50MB |
| 호출 반복 | 1,000회, 동시 50 | 1,000회, 동시 10 |
| Job 만료 | 기본 10분, 최대 60분 | 기본 5분, 최대 30분 |

상한을 넘으면 값을 몰래 줄이지 않고 오류를 반환한다.

### 9-4. 실행 이력

`{chaos.home}/logs/audit.log`에 JSON 한 줄씩 남긴다: 시각, 실행자(`X-Operator` 헤더 또는 IP), 시나리오, 파라미터, 결과, Job ID. 실행 **전**에 먼저 기록해야 JVM이 죽어도 원인이 남는다. 비밀번호는 기록하지 않는다. `X-Operator`는 본인이 적는 값이므로 참고용이다.

로그 폭탄이 이력을 밀어내지 않도록 파일을 분리한다. 10MB를 넘으면 `audit.log.1`로 넘긴다. 이력을 쓸 수 없으면 새 테스트는 거부하고, 중지는 그대로 진행한다.

## 10. 대시보드

HTML과 순수 JS만 쓰고 외부 CDN은 쓰지 않는다. 폐쇄망에서도 동작해야 한다.

| 영역 | 내용 |
|---|---|
| 상단 고정 | 공용 WAS 여부, Java, Boot, 패키징, 프로필, **전체 중지** |
| 상태 | 힙, Non-Heap, 스레드, DB 풀, 실행 중인 Job (2초 간격 조회) |
| 연결 | 대상 목록, 전체 점검, 단계별 결과 |
| 호출 | 보내기 양식, 받은 요청 목록, 응답 규칙 편집 |
| 장애 | JVM, CPU/스레드, 웹, I/O. 위험 표시와 사전 점검 결과 |
| 이력 | 실행 이력 |

위험도가 높은 버튼은 예상 영향과 복구 방법을 보여주고 확인을 받는다. 상태 조회가 연속으로 실패하면 `:9090` 제어 화면 주소를 띄운다. 전체 중지는 실행 중인 테스트가 있거나 상태를 알 수 없을 때만 눌린다. 화면 파일은 `Cache-Control: no-cache`로 보내고, 화면을 열어 둔 채 앱이 바뀌면 새로 고치라고 알린다.

## 11. 디렉토리 구조

```text
javalab/
├── pom.xml, mvnw
├── build.gradle, settings.gradle, gradle.properties, gradlew
├── Dockerfile, compose.yml
├── scripts/               verify-matrix.sh, verify-lane.sh, verify-tomcat.sh, verify-fault.sh, verify-db.sh
├── docs/                  USAGE.md, ANALYSIS.md, DEPLOY.md, DESIGN.md
└── src/
    ├── main/
    │   ├── java/com/example/javalab/
    │   │   ├── JavaLabApplication.java
    │   │   ├── config/        설정 바인딩, DataSource, Swagger
    │   │   ├── controller/    System, Jvm, Cpu, Thread, Web, Io, Conn, Call, Hook, Job
    │   │   ├── service/       시나리오 구현
    │   │   ├── conn/          Target, Prober(단계별 점검), 오류 분류
    │   │   ├── call/          발신, 수신 기록, 응답 규칙, FaultServer
    │   │   ├── job/           Job, JobRegistry, ControlServer
    │   │   ├── guard/         모드, 상한, 사전 점검, 허용 목록, 이력
    │   │   ├── env/           환경 감지
    │   │   └── util/          메모리 홀더, 스레드 관리
    │   ├── java-javax/, java-jakarta/       서블릿 필터
    │   ├── java-jackson2/, java-jackson3/   JSON 어댑터
    │   └── resources/
    │       ├── application.yml
    │       ├── application-{h2,mysql,mariadb,postgres,oracle,mongo,chaos}.yml
    │       ├── logback-spring.xml
    │       └── static/
    └── test/
```

## 12. 검증 계획

| 단계 | 대상 | 확인 |
|---|---|---|
| 단위 | 상한, 허용 목록, 오류 분류, 응답 규칙 | 세 세대 모두 |
| 통합 | H2, FaultServer, 자기 호출 | 외부 의존 없이 실행 |
| DB | MySQL, MariaDB, PostgreSQL, Oracle, MongoDB | `verify-db.sh`로 정상 접속, 틀린 계정, 틀린 DB 이름 구분 |
| 조합 | Boot와 Java 8조합 x Maven/Gradle x jar/war = 32개. 평소에는 세대별 대표 조합만, 릴리스 전에 전체 | 빌드 → 기동 → `/api/system/info` 값 대조 → 연결 점검 → 종료 |
| WAS | Tomcat 9, 10.1, 11에 다른 앱과 함께 배포 | 배포와 내리기 반복, 옆 앱의 응답과 설정에 영향 없음 |
| 파괴 | OOM, 스레드 고갈 | 메모리 제한 컨테이너에서만, 별도 프로세스로 |

반드시 통과해야 할 항목:

- 워커 스레드가 모두 점유된 상태에서 `:9090`으로 중지된다.
- 외장 Tomcat에 war만 넣어도 모든 시나리오가 실행된다.
- 주 DB가 꺼져 있어도 앱이 뜨고 연결 점검이 실패 단계를 알려준다.
- 메타데이터 주소는 항상, 목록을 적었을 때는 목록에 없는 주소도 호출이 거부된다.
- war를 재배포해도 이전 스레드와 9090 포트가 남지 않는다.
- `chaos.exclusive-jvm=false`인 외장 WAS에서는 JVM 범위 시나리오가 모두 차단된다.
- 컨텍스트 파일의 프로필과 설정이 이 앱에만 적용된다.

설계 단계에서 미리 확인한 것: `--release 8`로 컴파일한 작은 시험 코드를 macOS의 Java 8, 11, 17, 24에서 실행해 제어 포트용 내장 HTTP 서버가 뜨고, ClassLoader 방식으로 Metaspace OOM(한도 48MB)이 발생하는 것을 확인했다. 세 Boot 버전의 배포 파일을 받아 드라이버 버전도 확인했고, war 진입점 `SpringBootServletInitializer`는 2.7.18, 3.5.16, 4.2.1에서 패키지가 모두 같았다. 나머지는 구현하면서 검증한다.

**0단계 결과 (2026-12-22):** 32개 조합이 모두 Docker(Linux arm64)에서 빌드, 테스트, 실행됐다. 같은 war를 Tomcat 9, 10.1, 11에 두 이름으로 배포해, 컨텍스트 파일의 설정이 한쪽에만 적용되고 내렸다가 다시 올려도 옆 앱이 계속 응답하는 것을 확인했다. 실제 DB 접속과 Tomcat이 아닌 WAS는 아직 확인하지 않았다.

**2단계 결과 (2026-12-22):** PostgreSQL 16, MySQL 8.4, MariaDB 11, Oracle Free 23, MongoDB 7(단독), Redis 7 컨테이너에 Boot 2, 3, 4 빌드로 각각 접속해 정상 접속, 잘못된 비밀번호, 연결 거부를 구분하는 것을 확인했다. 감시 중에 DB를 껐다 켜서 끊김과 복구가 기록되는 것도 확인했다. Boot 2와 Boot 4 빌드를 함께 띄워 503 두 번 뒤 성공, 콜백, 연쇄 호출이 동작했다. Tomcat 3종에서 드라이버를 모두 쓴 뒤 내렸을 때 남는 스레드가 없었다. 이 과정에서 MongoDB 드라이버의 전역 정리 스레드가 남는 문제를 찾아 고쳤다. MongoDB 레플리카셋, WAS의 JNDI DataSource, Tomcat이 아닌 WAS는 아직 확인하지 않았다.

**3단계 결과 (2026-12-23):** 같은 DB 컨테이너에서 틀린 DB 이름이 계정 오류와 구분되는 것을 Boot 2, 3, 4 빌드로 확인했다. MySQL은 권한이 없는 계정에 DB가 없다는 사실을 알려주지 않으므로 두 경우를 한 분류로 묶었다.

**4단계 결과 (2026-12-23):** 메모리 768MB, 프로세스 300개, 디스크 200MB로 제한한 컨테이너에서 Java 8, 17, 21로 힙, Direct, Metaspace, 스택, 스레드, WAS 스레드, 데드락, 디스크, 로그를 실제로 고갈시키고 복구되는 것을 확인했다. 이 과정에서 스레드가 바닥나면 제어 포트도 응답하지 못하는 문제를 찾아 고쳤다. `synchronized` 데드락은 설계대로 풀지 못했다고 알리고, 그 상태에서도 앱은 정상 종료됐다.

**5단계 결과 (2026-12-23):** [분석 가이드](ANALYSIS.md)의 명령을 Java 8, 17, 21 컨테이너에서, [배포 안내](DEPLOY.md)의 명령을 Tomcat 10.1에서 두 방식 모두 순서대로 실행해 확인했다. SSH 터널과 Eclipse MAT 화면은 실행해 보지 않았다.

| 명령 | 용도 | 걸린 시간 |
|---|---|---|
| `scripts/verify-matrix.sh` | 세대별 대표 4개 조합 | 약 1~2분 |
| `scripts/verify-matrix.sh full` | 전체 32개 조합 | 약 9분 (첫 실행, 동시 3개) |
| `scripts/verify-tomcat.sh` | Tomcat 3종 배포. 먼저 위 명령으로 war를 만들어야 함 | 약 1분 |
| `scripts/verify-fault.sh` | 제한된 컨테이너 3개에서 실제 고갈과 복구. 먼저 `verify-matrix.sh full`로 jar를 만들어야 함 | 약 30초 |
| `scripts/verify-db.sh <jar>` | 실제 DB 6종 연결 점검 | 약 1분 (이미지를 받은 뒤) |

Gradle은 선택한 Java 버전의 JDK를 설치된 것 중에서 찾고, Maven은 `JAVA_HOME`을 쓴다. 해당 버전이 없으면 위 스크립트처럼 Docker로 확인한다.

## 13. 구현 순서

| 단계 | 내용 | 완료 기준 |
|---|---|---|
| 0 | 빌드 뼈대, 세대별 소스 폴더, 환경 감지 | 32개 조합이 뜨고, Tomcat 3종에서 앱별 설정이 적용됨 |
| 1 | Job, 제어 포트, 안전장치, 잠금, 공용 WAS 차단, 이력, 대시보드 틀 | CPU 부하를 양쪽 포트에서 중지 |
| 2 | 연결 테스트, 호출 보내기와 받기, FaultServer | 두 인스턴스 시나리오 동작 |
| 3 | DB 이름 오류 구분. DB 장애 재현은 제외 | MySQL, MariaDB, PostgreSQL, Oracle, MongoDB에서 확인 |
| 4 | JVM, 스레드, 웹, I/O 시나리오 | 컨테이너에서 파괴 테스트 통과 |
| 5 | README, 분석 가이드(jstack, 힙 덤프), 공용 WAS 배포 안내 | 문서의 명령이 그대로 동작 |

빌드 조합을 먼저 끝내는 이유는 나중에 맞추려면 모든 코드를 다시 손봐야 하기 때문이다. 위험한 기능은 중지 수단이 생긴 뒤에 넣는다.

## 14. 결정 사항

| 항목 | 결정 |
|---|---|
| Spring Boot | 2.7, 3.5, 4.2 중 선택. WAS에 맞춰 고름 |
| 실행 위치 | 공용 서버의 WAS에 필요할 때만 배포 |
| DB | 미정. 드라이버를 모두 넣고 실행할 때 선택 |

**확인이 필요한 것**

| 질문 | 필요한 이유 | 답이 없을 때 |
|---|---|---|
| 서버의 WAS 종류와 버전, Java 버전 | 올릴 war가 정해짐. Tomcat이 아니면(JEUS, WebLogic 등) 앱별 설정 방법과 검증 대상도 추가해야 함 | Tomcat 9, 10.1, 11 기준 |
| 테스트용 WAS 인스턴스를 따로 띄울 수 있는지 | 없으면 OOM과 스레드 고갈은 그 서버에서 할 수 없음 | 공용으로 보고 차단 |

## 참고

- [Spring Boot 2.7.18 요구 사항](https://docs.spring.io/spring-boot/docs/2.7.18/reference/html/getting-started.html)
- [Spring Boot 3.5 요구 사항](https://docs.spring.io/spring-boot/3.5/system-requirements.html)
- [Spring Boot 4.2 요구 사항](https://docs.spring.io/spring-boot/system-requirements.html)
- [MongoDB Java 드라이버 호환성](https://docs.mongodb.com/drivers/java/sync/current/compatibility/)
- [Spring Boot 지원 버전](https://github.com/spring-projects/spring-boot/wiki/Supported-Versions), [지원 종료일](https://endoflife.date/spring-boot)
- [Gradle 호환성 표](https://docs.gradle.org/current/userguide/compatibility.html), [Gradle 9 변경점](https://docs.gradle.org/userguide/upgrading_major_version_9.html)
