# WAS에 올리고 내리기

공용 서버의 Tomcat에 잠깐 올려 테스트하고 내리는 방법입니다. Tomcat 9, 10.1, 11에 해당합니다.

전체 순서는 이렇습니다. 처음이면 위에서부터 그대로 따라 하세요.

1. [어디에 올릴까](#어디에-올릴까) 정하기
2. [war 준비](#1-war-준비)
3. [설정 파일](#2-설정-파일) 두 개 만들기
4. [테스트용 인스턴스](#3-a-테스트용-인스턴스-띄우기) 또는 [쓰고 있는 Tomcat](#3-b-쓰고-있는-tomcat에-올리기)에 올리기
5. [내 PC에서 접속하기](#4-내-pc에서-접속하기)
6. [첫 테스트](#5-첫-테스트)
7. [내리기](#7-내리기)

만들어지는 파일은 모두 두 폴더 안에 있습니다. 설치된 Tomcat의 `webapps`에는 아무것도 넣지 않습니다.

| 파일 | 하는 일 |
|---|---|
| `/opt/javalab/javalab.war` | 앱 |
| `/opt/javalab/javalab.yml` | 이름, 점검할 DB 등 설정. 비밀번호가 있으므로 다른 계정이 읽지 못하게 함 |
| `/opt/javalab/javalab.xml` | 앱과 설정의 위치를 Tomcat에 알려주는 컨텍스트 파일. Tomcat에 복사하면 올라가고 빼면 내려감 |
| `/opt/javalab/data` | 실행 이력과 테스트 파일. 앱이 만듦 |
| `/opt/javalab-tomcat` | 테스트용 인스턴스의 설정과 로그 (A 방식만) |

## 어디에 올릴까

| | A. 테스트용 인스턴스를 따로 띄움 (권장) | B. 쓰고 있는 Tomcat에 같이 올림 |
|---|---|---|
| 다른 앱에 주는 영향 | CPU와 디스크만 공유 | **JVM 전체를 공유** |
| 할 수 있는 테스트 | 모두 | JVM 전체에 영향을 주는 것은 막힘: 힙, Direct, Metaspace, 강제 GC, WAS 스레드 고갈, 대량 스레드, 재시작해야 풀리는 데드락 |
| 이럴 때 | 장애를 내 볼 때 | 연결 점검과 호출만 할 때, WAS에 등록된 DataSource를 점검할 때 |
| JVM 옵션 | 자유롭게 정함 | 바꾸려면 다른 앱도 재시작 |
| 준비 | 포트 두 개 | 없음 |

같은 서버를 쓰는 사람에게 미리 알리세요. CPU 부하와 디스크 채우기는 어느 쪽이든 서버 전체에 영향을 줍니다.

## 1. war 준비

**서버의 버전 확인.** 서버에서 실행합니다. 경로는 서버의 Tomcat 설치 경로로 바꾸세요.

```bash
export CATALINA_HOME=/usr/local/tomcat
$CATALINA_HOME/bin/version.sh | grep -E 'Server version|JVM Version'
```

**빌드.** 내 PC의 소스 폴더에서 서버 버전에 맞는 명령을 **하나만** 실행합니다. Gradle과 Maven 중 편한 쪽을 쓰면 됩니다. `-Ppackaging=war`(Maven은 `-Pwar`)를 빼면 jar가 나옵니다.

| Server version | JVM Version | Gradle | Maven | 결과 파일 |
|---|---|---|---|---|
| Tomcat/9.0.x | 1.8 이상 | `./gradlew build -PjavaVersion=8 -Ppackaging=war` | `./mvnw clean package -Pjava8,war` | `javalab-boot2-java8.war` |
| Tomcat/10.1.x | 17 이상 | `./gradlew build -Ppackaging=war` | `./mvnw clean package -Pwar` | `javalab-boot3-java17.war` |
| Tomcat/11.0.x | 17 이상 | `./gradlew build -Pboot=4 -Ppackaging=war` | `./mvnw clean package -Pboot4,war` | `javalab-boot4-java17.war` |

결과는 Gradle이면 `build/libs`, Maven이면 `target`에 생깁니다. 빌드하는 PC에는 JDK 17이 필요하고, Tomcat 9용을 Gradle로 만들 때는 JDK 8도 설치돼 있어야 합니다. Tomcat 8.5와 10.0은 지원하지 않습니다. 버전이 맞지 않으면 배포는 되어도 앱이 열리지 않습니다. 다른 Java 버전은 [버전 표](../README.md#어떤-버전으로-빌드하나)를 보세요.

**서버로 옮기기.** 이 문서의 나머지는 Tomcat 10.1을 예로 듭니다. 다른 버전이면 파일 이름을, Maven으로 빌드했다면 `build/libs`를 `target`으로 바꾸세요.

```sh
scp build/libs/javalab-boot3-java17.war <계정>@<서버>:
```

이후 명령은 서버에서, **Tomcat을 실행하는 계정으로** 실행합니다. `/opt`에 쓸 수 없으면 다른 폴더로 바꾸고, 뒤에 나오는 경로도 모두 맞추세요.

```bash
mkdir -p /opt/javalab
cp javalab-boot3-java17.war /opt/javalab/javalab.war
```

## 2. 설정 파일

DB 비밀번호를 적을 수 있는 파일이므로 `umask 077`로 다른 계정이 읽지 못하게 만듭니다.

```bash
(umask 077 && cat > /opt/javalab/javalab.yml <<'EOF'
chaos:
  home: /opt/javalab/data
  # 화면과 응답 헤더에 나오는 이름. 이중화했다면 서버마다 다르게
  instance-name: WAS1
  # 이 앱만 쓰는 Tomcat일 때만 true. B 방식이면 false로 둔다
  exclusive-jvm: true
EOF
)
```

다른 서버나 DB를 점검하려면 같은 파일에 주소를 적습니다. WAS에서는 **여기에 적은 곳에만** 접속합니다. 처음에는 건너뛰어도 되고, 나중에 고쳤다면 앱을 [다시 올려야](#6-war나-설정-바꾸기) 적용됩니다.

```yaml
chaos:
  # 위에서 만든 home, instance-name, exclusive-jvm은 그대로 두고 아래를 이어서 적는다
  targets:
    - { id: order-db, type: JDBC, vendor: oracle, host: 10.0.0.21, port: 1521, database: ORCLPDB1, username: app, password: "비밀번호" }
    - { id: pay-api, type: HTTP, url: "https://pay.example.com/health" }
  outbound:
    # 화면에서 직접 입력해 점검하거나 호출할 곳
    allowed-hosts: ["10.0.0.5:8080", "api.example.com"]
```

이 앱에만 적용되는 컨텍스트 파일을 만듭니다. `CATALINA_OPTS`에 Spring 프로필을 넣으면 같은 Tomcat의 다른 Spring 앱까지 바뀌므로 쓰지 않습니다.

```bash
cat > /opt/javalab/javalab.xml <<'EOF'
<Context docBase="/opt/javalab/javalab.war">
  <Parameter name="spring.profiles.active" value="chaos"/>
  <Parameter name="spring.config.additional-location" value="file:/opt/javalab/javalab.yml"/>
</Context>
EOF
```

이 파일을 Tomcat에 넣으면 올라가고 빼면 내려갑니다. 파일 이름이 주소가 되므로 `/javalab`으로 접속합니다.

## 3-A. 테스트용 인스턴스 띄우기

설치된 Tomcat은 그대로 두고 설정과 로그 폴더만 새로 만듭니다. `CATALINA_HOME`은 서버의 설치 경로로 바꾸세요.

```bash
export CATALINA_HOME=/usr/local/tomcat
export CATALINA_BASE=/opt/javalab-tomcat
mkdir -p $CATALINA_BASE/{bin,conf/Catalina/localhost,logs,temp,webapps,work}
cp $CATALINA_HOME/conf/*.* $CATALINA_BASE/conf/
```

포트를 겹치지 않게 바꾸고, 서버 밖에서 바로 접속할 수 없게 합니다.

```bash
sed -i.bak -e 's/port="8005"/port="18005"/' \
  -e 's/<Connector port="8080"/<Connector address="127.0.0.1" port="18080"/' $CATALINA_BASE/conf/server.xml
grep -nE '<(Server|Connector|Context|Host) ' $CATALINA_BASE/conf/server.xml
```

출력에서 포트가 `18005`, `18080`인지 확인하세요. `8443`과 `AJP`는 기본 파일에서 주석이라 그대로 두면 됩니다. 주석이 아닌 다른 `Connector`나 `Context`가 있다면 이 파일에서 지워야 합니다. 그대로 두면 포트가 겹치거나 다른 앱이 한 번 더 뜹니다.

메모리 한도를 정합니다. 한도가 작을수록 장애가 빨리 나고 서버에 부담이 적습니다.

```bash
cat > $CATALINA_BASE/bin/setenv.sh <<'EOF'
CATALINA_OPTS="-Xmx512m -XX:MaxMetaspaceSize=256m -XX:MaxDirectMemorySize=128m"
CATALINA_OPTS="$CATALINA_OPTS -XX:NativeMemoryTracking=summary"
CATALINA_OPTS="$CATALINA_OPTS -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=$CATALINA_BASE/logs"
EOF
```

앱을 넣고 시작합니다.

```bash
cp /opt/javalab/javalab.xml $CATALINA_BASE/conf/Catalina/localhost/
$CATALINA_HOME/bin/catalina.sh start
sleep 15
```

잘 떴는지 봅니다. `"sharedJvm":false`와 `"mode":"LOCKED"`가 나오면 됩니다.

```bash
curl -sS http://localhost:18080/javalab/api/system/info | grep -oE '"(sharedJvm|mode|available)":[^,}]*'
```

## 3-B. 쓰고 있는 Tomcat에 올리기

3-A를 했다면 건너뜁니다. 먼저 `exclusive-jvm`을 끕니다. 켜 두면 다른 앱을 죽일 수 있는 테스트가 열립니다.

```bash
sed -i 's/exclusive-jvm: true/exclusive-jvm: false/' /opt/javalab/javalab.yml
```

컨텍스트 파일을 넣으면 재시작 없이 올라갑니다. `server.xml`의 `Host`에 `autoDeploy="false"`가 있으면 재시작해야 합니다.

```bash
export CATALINA_HOME=/usr/local/tomcat
mkdir -p $CATALINA_HOME/conf/Catalina/localhost
cp /opt/javalab/javalab.xml $CATALINA_HOME/conf/Catalina/localhost/
sleep 25
curl -sS http://localhost:8080/javalab/api/system/info | grep -oE '"(sharedJvm|mode|available)":[^,}]*'
```

`"sharedJvm":true`가 나와야 합니다.

**WAS에 등록된 DataSource 점검.** 운영 앱이 쓰는 것과 같은 커넥션 풀에서 연결을 하나 빌려 간단한 쿼리를 하고 바로 돌려줍니다. `server.xml`의 `GlobalNamingResources`에 `jdbc/orders`가 있다면, 컨텍스트 파일의 `<Context>` 안에 한 줄을 넣고

```xml
<ResourceLink name="jdbc/orders" global="jdbc/orders" type="javax.sql.DataSource"/>
```

설정 파일의 `targets`에 이렇게 적습니다.

```yaml
    - { id: was-ds, type: JDBC, jndi-name: "java:comp/env/jdbc/orders" }
```

**밖에서 보이는지 꼭 확인하세요.** 이 앱에는 로그인이 없습니다. Tomcat의 주소가 밖에 열려 있으면 **주소를 아는 누구나** 서버 정보를 보고 장애를 낼 수 있습니다. 인터넷에서 접속되는 Tomcat에는 올리지 마세요.

### 접속할 수 있는 IP 제한하기

여러 사람이 쓰는 망이라면 접속할 수 있는 IP를 정해 두는 것이 좋습니다. `/opt/javalab/javalab.xml`의 `<Context>` 안에 한 줄을 넣고 Tomcat에 다시 복사합니다. 이 앱에만 적용되고, 다른 IP에서는 403이 나옵니다.

```xml
<Valve className="org.apache.catalina.valves.RemoteCIDRValve" allow="127.0.0.0/8, ::1, 10.0.0.0/24"/>
```

로드 밸런서 뒤에 있으면 모든 요청이 로드 밸런서의 IP로 보입니다. 이때는 로드 밸런서나 방화벽에서 제한하세요.

## 4. 내 PC에서 접속하기

A 방식은 서버 안에서만 접속되므로 SSH로 연결합니다. 뒤의 9090은 화면이 멈췄을 때 쓰는 제어 포트입니다.

```sh
ssh -L 18080:localhost:18080 -L 9090:localhost:9090 <계정>@<서버>
```

연결한 채로 http://localhost:18080/javalab/ 을 열고, 위험한 테스트를 하려면 "잠금 해제"를 누릅니다. WAS가 멈춰 화면이 응답하지 않으면 http://localhost:9090 에서 멈춥니다.

## 5. 첫 테스트

작은 테스트로 시작과 중지가 되는지 먼저 확인합니다. 화면에서는 이렇게 합니다.

1. "홈"에서 "호출하기"를 눌러 응답과 서버 정보가 나오는지 봅니다.
2. "잠금 해제"를 누릅니다. 30분 뒤 자동으로 다시 잠깁니다.
3. "장애" 화면의 "CPU 부하"에서 스레드 1개, 10초로 "시작"을 누릅니다.
4. "상태" 화면에서 실행 중인지 보고, 서버의 `top`이나 모니터링 도구에서 CPU가 오르는지 확인합니다.
5. 오른쪽 위 **전체 중지**를 누릅니다.

서버에서 명령으로 하려면 다음과 같습니다. B 방식이면 `18080`을 `8080`으로 바꾸세요.

```bash
export BASE=http://localhost:18080/javalab
api() { # 메서드, 경로, JSON 본문(선택)
  curl -sS -X "$1" -H "X-Chaos-Client: curl" \
    ${3:+-H "Content-Type: application/json" -d "$3"} "$BASE/$2"; echo
}
api POST api/chaos/unlock
api POST "api/cpu/spike?threads=1&seconds=10"
api GET api/jobs
api POST api/reset
```

여기까지 되면 [사용법](USAGE.md)에서 원하는 테스트를 고르세요. 그 문서의 명령도 위의 `api`를 그대로 씁니다. WAS에서는 한 번에 실행할 수 있는 양이 더 작고, 정확한 값은 "상태" 화면의 "1회 실행 상한"에 나옵니다.

## 6. war나 설정 바꾸기

앱을 내리고, 파일을 바꾸고, 다시 올립니다. 올라가 있는 war를 바로 덮어쓰지 마세요. 아래는 A 방식이고, B 방식이면 `$CATALINA_BASE`를 `$CATALINA_HOME`으로 바꿉니다.

```bash
rm $CATALINA_BASE/conf/Catalina/localhost/javalab.xml
sleep 15
cp javalab-boot3-java17.war /opt/javalab/javalab.war
cp /opt/javalab/javalab.xml $CATALINA_BASE/conf/Catalina/localhost/
sleep 25
api GET api/system/info | grep -oE '"mode":[^,}]*'
```

설정만 바꿨다면 war를 복사하는 줄은 빼도 됩니다. 원본 컨텍스트 파일은 `/opt/javalab/javalab.xml`에 그대로 있습니다.

## 7. 내리기

**쓰고 나면 바로 내리세요.** 먼저 실행 중인 테스트를 멈춥니다. `"restartRequired":true`가 나오면 이 앱만 내려서는 정리되지 않으니 Tomcat을 재시작해야 합니다. B 방식이면 포트를 `8080`으로 바꾸세요.

```bash
curl -sS -X POST -H "X-Chaos-Client: deploy" http://localhost:18080/javalab/api/reset; echo
```

A 방식은 인스턴스를 종료합니다. 다음에 `catalina.sh start`로 다시 쓸 수 있습니다. **`CATALINA_BASE`가 테스트용 폴더인지 꼭 확인하세요.** 비어 있으면 쓰고 있는 Tomcat이 종료됩니다.

```bash
echo "종료할 인스턴스: ${CATALINA_BASE:?CATALINA_BASE를 먼저 정하세요}"
$CATALINA_HOME/bin/catalina.sh stop 30
```

B 방식은 컨텍스트 파일을 빼면 그 앱만 내려갑니다. 잠시 뒤 404가 나오면 내려간 것입니다.

```bash
rm $CATALINA_HOME/conf/Catalina/localhost/javalab.xml
sleep 15
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/javalab/
```

더 쓰지 않을 거라면 `/opt/javalab`(DB 비밀번호와 이력이 있음)과 `/opt/javalab-tomcat`(힙 덤프가 있을 수 있음)을 내용을 확인한 뒤 지웁니다.

## 문제가 생기면

| 증상 | 원인과 해결 |
|---|---|
| 404가 나옴 | 아직 뜨는 중일 수 있으니 30초쯤 기다려 보세요. 주소 끝에 `/javalab/`이 있는지도 확인합니다. |
| 계속 404가 나옴 | war와 Tomcat 버전이 맞지 않는 경우가 가장 많습니다. Tomcat 9에 Boot 3 war를 올리면 오류 없이 404만 나옵니다. |
| 403이 나옴 | IP를 제한했다면 허용한 주소인지 확인하세요. API로 부를 때는 `X-Chaos-Client` 헤더가 있어야 합니다. |
| 화면에 제어 포트 경고가 나옴 | 9090을 다른 프로그램이 쓰고 있습니다. 설정 파일의 `chaos:` 아래에 `control: { port: 19090 }`을 넣으세요. |
| `TARGET_NOT_ALLOWED` | 허용하지 않은 주소입니다. 설정 파일의 `allowed-hosts`에 추가하고 앱을 다시 올리세요. |
| 빌드 결과가 jar로 나옴 | Gradle은 `-Ppackaging=war`, Maven은 `-Pwar`를 빠뜨렸습니다. |
| "다른 앱과 JVM을 공유하는 환경" 이라며 막힘 | B 방식이라 막은 것입니다. A 방식으로 띄우세요. |
| "안전 모드입니다" | 컨텍스트 파일의 `chaos` 프로필이 적용되지 않았습니다. 같은 이름의 시스템 속성이 있으면 그쪽이 우선합니다. |
