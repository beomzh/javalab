# javalab

**JVM, WAS, 네트워크 장애를 버튼이나 REST 호출로 재현하고 DB 연결을 점검하는 테스트 도구입니다.** APM, 힙 덤프, 스레드 덤프, 로그 수집기, 타임아웃 설정이 실제 장애에서 제대로 동작하는지 확인하려고 만듭니다.

같은 소스를 Spring Boot 2.7 / 3.5 / 4.2, Java 8 ~ 21, jar / war로 빌드할 수 있어 서버에 있는 WAS에 맞춰 올릴 수 있습니다.

> 장애 재현, 연결 점검, 호출 보내기와 받기와 안전장치까지 구현돼 있습니다.

[사용법](docs/USAGE.md) · [분석 가이드](docs/ANALYSIS.md) · [WAS 배포 안내](docs/DEPLOY.md) · [설계서](docs/DESIGN.md) · [변경 내역](CHANGELOG.md) · [MIT 라이선스](LICENSE)

## 어떻게 쓰나

| | WAS에 올려 쓰기 (war) | 바로 실행하기 (jar) |
|---|---|---|
| 쓰는 경우 | 서버의 Tomcat 환경 그대로 확인하고 싶을 때 | 내 PC에서 기능을 먼저 익힐 때 |
| Gradle 빌드 | `./gradlew build -Ppackaging=war` | `./gradlew build` |
| Maven 빌드 | `./mvnw clean package -Pwar` | `./mvnw clean package` |
| 결과 위치 | Gradle `build/libs`, Maven `target` | 같음 |
| 실행 | Tomcat에 배포 | `java -jar` |
| 접속할 수 있는 사람 | 그 Tomcat의 주소를 아는 누구나 | 이 PC에서만 |

**옵션 없이 빌드하면 jar가 나옵니다.** WAS에 올릴 때는 Gradle은 `-Ppackaging=war`, Maven은 `-Pwar`를 꼭 붙이세요. **둘 중 편한 도구 하나만 쓰면 되고**, 같은 앱이 만들어집니다.

빌드하는 PC에는 JDK 17이 필요합니다. Gradle로 Java 8용을 만들 때만 JDK 8도 있어야 합니다. Gradle과 Maven은 따로 설치하지 않아도 됩니다. Maven은 `JAVA_HOME`의 JDK를 쓰므로 `./mvnw -version`에 17이 나오는지 먼저 확인하세요.

### WAS에 올려 쓰기

1. **서버의 Tomcat과 Java 버전을 확인합니다.** 서버에서 실행하고 `Server version`과 `JVM Version`을 봅니다.

   ```sh
   $CATALINA_HOME/bin/version.sh
   ```

2. **버전에 맞는 war를 만듭니다.** 아래는 Tomcat 10.1용입니다. 다른 버전은 [버전 표](#어떤-버전으로-빌드하나)에서 고릅니다.

   Gradle:

   ```bash
   ./gradlew build -Ppackaging=war
   ```

   Maven:

   ```bash
   ./mvnw clean package -Pwar
   ```

3. **서버로 옮겨 배포합니다.** 설정 파일과 컨텍스트 파일을 함께 만듭니다. war만 `webapps`에 넣어도 첫 화면과 세션 확인은 되지만, 위험한 테스트는 안전 모드라 쓸 수 없습니다. [WAS 배포 안내](docs/DEPLOY.md)를 순서대로 따라 하세요.

운영 중인 Tomcat에 바로 올리지 말고, 안내에 있는 대로 **테스트용 인스턴스를 따로 띄우는 것**을 권합니다.

### 내 PC에서 바로 실행하기

메모리 한도를 작게 두어야 PC에 부담이 없습니다.

Gradle:

```bash
./gradlew bootJar
```

```bash
java -Xmx256m -XX:MaxMetaspaceSize=128m -jar build/libs/javalab-boot3-java17.jar --spring.profiles.active=chaos
```

Maven:

```bash
./mvnw clean package
```

```bash
java -Xmx256m -XX:MaxMetaspaceSize=128m -jar target/javalab-boot3-java17.jar --spring.profiles.active=chaos
```

http://localhost:8080 을 엽니다. 화면이 응답하지 않으면 별도 포트로 열리는 제어 화면(http://localhost:9090)에서 멈춥니다.

### 그다음에 볼 문서

| 문서 | 내용 |
|---|---|
| [WAS 배포 안내](docs/DEPLOY.md) | Tomcat에 올리기, 접속, 첫 테스트, war 교체, 내리기 |
| [사용법](docs/USAGE.md) | 기능마다 화면과 API로 쓰는 법, 설정 |
| [분석 가이드](docs/ANALYSIS.md) | 장애를 낸 뒤 `jstack`, `jcmd` 등으로 원인 찾기 |

## 할 수 있는 일

| 하고 싶은 일 | 기능 | 사용법 |
|---|---|---|
| 버튼 하나로 서버 확인 | 호출 결과, 내 세션, 서버 IP와 CPU, 메모리, 접속한 세션 수 | [첫 화면](docs/USAGE.md#1-시작하기) |
| 메모리 부족을 재현 | 힙, Direct, Metaspace 고갈, 스택 오버플로, 강제 GC | [메모리](docs/USAGE.md#메모리) |
| 앱이 멈추는 상황을 재현 | CPU 부하, WAS 스레드 고갈, 데드락, 대량 스레드, 스레드 덤프 | [CPU와 스레드](docs/USAGE.md#cpu와-스레드) |
| 디스크와 로그 수집 확인 | 디스크 채우기, 로그 폭탄 | [디스크와 로그](docs/USAGE.md#디스크와-로그) |
| 프록시 타임아웃과 크기 제한 확인 | 응답 지연, 상태 코드, 큰 응답, 업로드 | [느린 응답과 오류 응답](docs/USAGE.md#4-느린-응답과-오류-응답) |
| DB나 서버가 연결되는지 확인 | DB 5종, Redis, HTTP, TCP, TLS, DNS를 단계별로 점검하고 끊긴 시각을 감시 | [연결 점검](docs/USAGE.md#5-연결-점검) |
| 다른 서버로 호출 | 타임아웃, 재시도, 반복 호출의 응답 시간 집계 | [호출 보내기](docs/USAGE.md#6-호출-보내기) |
| 웹훅이나 콜백 받기 | 받은 요청 기록, 정한 응답(예: 503 두 번 뒤 200), 콜백 | [호출 받기](docs/USAGE.md#7-호출-받기) |
| WAS 이중화 확인 | 응답한 서버 이름 표시, 서버가 바뀌어도 세션이 유지되는지 확인 | [WAS 이중화 확인](docs/USAGE.md#9-was-이중화-확인) |
| 상대 서버가 고장 났을 때 확인 | 응답 없음, 연결 끊김, 느린 응답, 깨진 응답 | [고장 난 서버](docs/USAGE.md#8-고장-난-서버) |

실행한 내용은 모두 이력에 남고, 언제든 한 번에 멈출 수 있습니다([멈추기](docs/USAGE.md#2-멈추기)).

연결 대상은 화면에서 추가하거나 설정 파일에 적습니다. 화면에서 추가한 것은 재시작하면 사라집니다.

```yaml
chaos:
  targets:
    - { id: order-db, type: JDBC, vendor: postgres, host: db1, port: 5432, database: orders, username: app, password: "${ORDER_DB_PASSWORD}" }
  outbound:
    allowed-hosts: ["api.example.com", "10.0.0.5:8080"]
```

## 안전장치

> **로그인이나 비밀번호가 없습니다.** 주소를 아는 사람은 누구나 조회하고 장애도 낼 수 있으니, 외부에서 접속되지 않는 테스트 서버에만 올리고 쓰고 나면 내리세요. [접속할 IP를 제한](docs/DEPLOY.md#접속할-수-있는-ip-제한하기)할 수도 있습니다.

- **접속 범위:** 내 PC에서 jar로 실행하면 그 PC에서만 접속됩니다.
- **안전 모드:** 위험한 테스트는 `chaos` 프로필로 실행했을 때만 쓸 수 있고, 화면에서는 시작하기 전에 어떤 영향이 있는지 한 번 더 묻습니다.
- **공용 WAS 보호 (기본은 꺼짐):** 다른 앱과 같은 WAS에 올린다면 `chaos.exclusive-jvm: false`로 JVM 전체에 영향을 주는 테스트를 막으세요. 켜지 않으면 다른 앱도 함께 멈출 수 있습니다. 외장 WAS에서는 이 설정과 관계없이 상한이 낮습니다.
- **호출 제한:** 설정에 적은 주소에만 접속합니다. 이 PC에서만 쓸 때는 localhost의 다른 포트도 됩니다. 클라우드 메타데이터 주소는 항상 막습니다.
- **받는 주소:** `/hook`은 외부 시스템이 부르므로 `X-Chaos-Client` 헤더가 없어도 됩니다. 외부에 연 환경에서는 응답 규칙을 저장한 채널만 받습니다.
- **이력:** 누가 언제 무엇을 실행했는지 실행 전에 `{chaos.home}/logs/audit.log`에 남깁니다.

API를 직접 부르는 예입니다. 상태를 바꾸는 요청에는 `X-Chaos-Client` 헤더가 필요합니다.

```bash
curl -X POST -H "X-Chaos-Client: curl" "http://localhost:8080/api/cpu/spike?threads=2&seconds=30"
```

설정 방법은 [사용법의 설정](docs/USAGE.md#11-설정)에 있습니다.

## 어떤 버전으로 빌드하나

**서버의 Tomcat 버전**으로 줄을 고릅니다. 버전이 맞지 않는 war는 동작하지 않습니다.

| WAS | Spring Boot | Java | Gradle | Maven |
|---|---|---|---|---|
| Tomcat 9 | 2.7 | 8, 11, 17, 21 | `./gradlew build -PjavaVersion=8 -Ppackaging=war` | `./mvnw clean package -Pjava8,war` |
| Tomcat 10.1 | 3.5 (기본) | 17, 21 | `./gradlew build -Ppackaging=war` | `./mvnw clean package -Pwar` |
| Tomcat 11 | 4.2 | 17, 21 | `./gradlew build -Pboot=4 -Ppackaging=war` | `./mvnw clean package -Pboot4,war` |

- 결과물은 Gradle이면 `build/libs`, Maven이면 `target`에 `javalab-boot2-java8.war` 같은 이름으로 생깁니다.
- `war` 옵션을 빼면 내장 Tomcat이 들어 있는 jar가 됩니다.
- Java는 **서버의 Java와 같거나 낮은 버전**을 고릅니다. 예를 들어 Tomcat 9를 Java 11로 실행하는 서버라면 8이나 11로 빌드합니다. Gradle은 `-PjavaVersion=11`, Maven은 `-Pjava11`처럼 바꾸면 됩니다.
- JEUS, WebLogic 등 Tomcat이 아닌 WAS에서는 확인하지 않았습니다.
- Gradle은 선택한 버전의 JDK를 설치된 것 중에서 찾습니다. Maven은 `JAVA_HOME`의 JDK 하나로 빌드하며, JDK 17로 Java 8용도 만들 수 있습니다. 21용은 JDK 21이 필요합니다.
- Tomcat에 올리고 내리는 순서는 [WAS 배포 안내](docs/DEPLOY.md)에 있습니다.

H2, MySQL, MariaDB, PostgreSQL, Oracle, MongoDB 드라이버가 모두 들어 있습니다. DB는 경로, 계정, DB 이름이 맞는지와 간단한 쿼리가 되는지만 확인합니다. 테이블을 만들거나 장애를 일으키지 않습니다.

## 진행 상황

- [x] 0단계: 빌드 조합, 실행 환경 감지
- [x] 1단계: 전체 중지, 별도 제어 포트, 실행 이력
- [x] 2단계: 연결 테스트, 호출 보내기와 받기
- [x] 3단계: DB 연동 확인 (경로, 계정, DB 이름, 간단한 쿼리)
- [x] 4단계: JVM, 스레드, 웹, I/O 장애
- [x] 5단계: 분석 가이드, WAS 배포 안내

## 검증

Docker가 필요합니다. 조합마다 빌드, 테스트, 실행까지 확인합니다.

```bash
scripts/verify-matrix.sh
```

전체 32개 조합은 `scripts/verify-matrix.sh full`, 외장 Tomcat 배포와 실제 고갈은 그다음에 `scripts/verify-tomcat.sh`와 `scripts/verify-fault.sh`로 확인합니다. nginx와 Tomcat 두 대의 세션 유지는 `scripts/verify-ha.sh`로 확인합니다. 실제 DB 6종의 연결 점검은 `scripts/verify-db.sh <jar>`로 확인하며 python3도 필요합니다.

## 라이선스

소스는 [MIT](LICENSE)입니다. 빌드한 jar와 war에는 DB 드라이버 등 외부 라이브러리가 들어가므로, 파일을 배포할 때는 각 라이브러리의 라이선스를 따로 확인하세요.
