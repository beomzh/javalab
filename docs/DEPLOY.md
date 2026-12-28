# WAS에 올리고 내리기

**war 파일 하나를 Tomcat의 `webapps`에 넣으면 끝입니다.** 설정 파일 없이 모든 기능이 됩니다. Tomcat 9, 10.1, 11에 해당합니다.

> **멈춰도 되는 실험용 Tomcat에만 올리세요.** 메모리나 스레드를 고갈시키면 같은 Tomcat의 다른 앱도 함께 멈춥니다. 로그인이 없어서 주소를 아는 사람은 누구나 장애를 낼 수 있고, 이 서버를 거쳐 다른 서버에 접속을 시도할 수도 있습니다. 인터넷에서 접속되는 서버에는 올리지 마세요.

1. [war 만들기](#1-war-만들기)
2. [올리기](#2-올리기)
3. [첫 테스트](#3-첫-테스트)
4. [war 바꾸기](#4-war-바꾸기)
5. [내리기](#5-내리기)

필요할 때만 보는 내용: [메모리 한도](#메모리-한도-정하기-선택) · [설정 파일](#설정-파일-쓰기-선택) · [IP 제한](#접속할-수-있는-ip-제한하기) · [WAS의 DataSource 점검](#was에-등록된-datasource-점검-선택) · [Tomcat 따로 띄우기](#tomcat을-따로-띄우기-선택)

## 1. war 만들기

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

## 2. 올리기

만든 war를 서버로 옮깁니다. 아래는 Tomcat 10.1용이고, 다른 버전이면 파일 이름을, Maven으로 빌드했다면 `build/libs`를 `target`으로 바꾸세요.

```sh
scp build/libs/javalab-boot3-java17.war <계정>@<서버>:
```

서버에서 **Tomcat을 실행하는 계정으로** `javalab.war`라는 이름으로 넣습니다. 파일 이름이 주소가 됩니다.

```bash
export CATALINA_HOME=/usr/local/tomcat
cp javalab-boot3-java17.war $CATALINA_HOME/webapps/javalab.war
```

30초쯤 뒤 `http://<서버>:8080/javalab/`을 엽니다. Tomcat을 재시작하지 않아도 됩니다. `server.xml`의 `Host`에 `autoDeploy="false"`가 있을 때만 재시작하세요.

**화면이 멈췄을 때 쓰는 제어 포트.** WAS 스레드를 고갈시키면 이 화면도 응답하지 않습니다. 그때는 9090 포트의 제어 화면에서 멈춥니다. 서버 안에서만 열리므로 내 PC에서는 SSH로 연결해 두고 http://localhost:9090 을 엽니다.

```sh
ssh -L 9090:localhost:9090 <계정>@<서버>
```

## 3. 첫 테스트

작은 테스트로 시작과 중지가 되는지 먼저 확인합니다. 화면에서는 이렇게 합니다.

1. "홈"에서 "호출하기"를 눌러 응답과 서버 정보가 나오는지 봅니다.
2. "장애" 화면의 "CPU 부하"에서 스레드 1개, 10초로 "시작"을 누릅니다.
3. "상태" 화면에서 실행 중인지 보고, 서버의 `top`이나 모니터링 도구에서 CPU가 오르는지 확인합니다.
4. 오른쪽 위 **전체 중지**를 누릅니다.

서버에서 명령으로 하려면 다음과 같습니다.

```bash
export BASE=http://localhost:8080/javalab
api() { # 메서드, 경로, JSON 본문(선택)
  curl -sS -X "$1" -H "X-Chaos-Client: curl" \
    ${3:+-H "Content-Type: application/json" -d "$3"} "$BASE/$2"; echo
}
api POST "api/cpu/spike?threads=1&seconds=10"
api GET api/jobs
api POST api/reset
```

여기까지 되면 [사용법](USAGE.md)에서 원하는 테스트를 고르세요. 그 문서의 명령도 위의 `api`를 그대로 씁니다. WAS에서는 한 번에 실행할 수 있는 양이 더 작고, 정확한 값은 "상태" 화면의 "1회 실행 상한"에 나옵니다.

## 4. war 바꾸기

실행 중인 테스트를 멈추고, 내린 다음 새 파일을 넣습니다.

```bash
curl -sS -X POST -H "X-Chaos-Client: deploy" http://localhost:8080/javalab/api/reset; echo
rm $CATALINA_HOME/webapps/javalab.war
while [ -d $CATALINA_HOME/webapps/javalab ]; do sleep 1; done
cp javalab-boot3-java17.war $CATALINA_HOME/webapps/javalab.war
```

왼쪽 위 `javalab` 옆의 버전이 새 버전인지 봅니다. 0.5.0 이전에서 올렸거나 예전 화면이 보이면 브라우저에서 강력 새로고침(Windows는 Ctrl+Shift+R, Mac은 Cmd+Shift+R)을 한 번 하세요.

## 5. 내리기

**쓰고 나면 바로 내리세요.** 먼저 실행 중인 테스트를 멈춥니다. `"restartRequired":true`가 나오면 이 앱만 내려서는 정리되지 않으니 Tomcat을 재시작해야 합니다.

```bash
curl -sS -X POST -H "X-Chaos-Client: deploy" http://localhost:8080/javalab/api/reset; echo
```

war를 지우면 Tomcat이 앱을 내리고 풀린 폴더도 지웁니다. Tomcat이 켜져 있을 때 하세요. 404가 나오면 내려간 것입니다.

```bash
rm $CATALINA_HOME/webapps/javalab.war
sleep 15
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/javalab/
```

이력과 테스트 파일은 `$CATALINA_HOME/temp/javalab`에 남습니다. 필요 없으면 지우세요.

## 메모리 한도 정하기 (선택)

한도가 작을수록 메모리 장애가 빨리 나고 서버에 부담이 적습니다. 정하지 않으면 힙이 서버 메모리의 1/4까지 늘어나고, Metaspace 테스트는 오류 없이 메모리만 늘어납니다. `bin/setenv.sh`를 만들고 Tomcat을 재시작하세요. 이미 있는 파일이라면 덮어쓰지 말고 내용을 이어서 적습니다.

```bash
cat > $CATALINA_HOME/bin/setenv.sh <<'EOF'
CATALINA_OPTS="$CATALINA_OPTS -Xmx512m -XX:MaxMetaspaceSize=256m -XX:MaxDirectMemorySize=128m"
EOF
```

## 설정 파일 쓰기 (선택)

서버 이름을 정하거나, 자주 쓰는 DB를 적어 두거나, 접속할 곳을 제한하고 싶을 때만 합니다. war를 `webapps` 밖에 두고, 위치를 알려주는 컨텍스트 파일을 Tomcat에 넣습니다. **`webapps/javalab.war`를 이미 넣었다면 먼저 [내리세요](#5-내리기).**

```bash
mkdir -p /opt/javalab
cp javalab-boot3-java17.war /opt/javalab/javalab.war
(umask 077 && cat > /opt/javalab/javalab.yml <<'EOF'
chaos:
  # 이력과 테스트 파일을 두는 곳
  home: /opt/javalab/data
  # 화면과 응답 헤더에 나오는 이름. 이중화했다면 서버마다 다르게
  instance-name: WAS1
EOF
)
cat > /opt/javalab/javalab.xml <<'EOF'
<Context docBase="/opt/javalab/javalab.war">
  <Parameter name="spring.config.additional-location" value="file:/opt/javalab/javalab.yml"/>
</Context>
EOF
mkdir -p $CATALINA_HOME/conf/Catalina/localhost
cp /opt/javalab/javalab.xml $CATALINA_HOME/conf/Catalina/localhost/
```

`javalab.yml`의 `chaos:` 아래에 더 적을 수 있는 것입니다. 전체 항목은 [사용법의 설정](USAGE.md#11-설정)에 있습니다.

```yaml
  # 계속 쓸 점검 대상. 화면에서 추가한 것은 재시작하면 사라진다
  targets:
    - { id: order-db, type: JDBC, vendor: oracle, host: 10.0.0.21, port: 1521, database: ORCLPDB1, username: app, password: "비밀번호" }
  # 접속할 곳을 제한하고 싶을 때만. 적으면 여기와 targets에만 접속한다
  outbound:
    allowed-hosts: ["10.0.0.5:8080", "api.example.com"]
  # 다른 앱과 같은 Tomcat을 쓸 때. JVM 전체에 영향을 주는 테스트를 막는다
  exclusive-jvm: false
```

이 방법으로 올렸다면 컨텍스트 파일을 빼면 내려가고 다시 넣으면 올라갑니다. 설정이나 war를 바꿀 때도 내린 다음 바꾸고 다시 넣습니다.

```bash
rm $CATALINA_HOME/conf/Catalina/localhost/javalab.xml
sleep 15
cp /opt/javalab/javalab.xml $CATALINA_HOME/conf/Catalina/localhost/
```

### 접속할 수 있는 IP 제한하기

여러 사람이 쓰는 망이라면 접속할 수 있는 IP를 정해 두는 것이 좋습니다. 위의 `javalab.xml`에서 `<Context>` 안에 한 줄을 넣고 Tomcat에 다시 복사합니다. 이 앱에만 적용되고, 다른 IP에서는 403이 나옵니다.

```xml
<Valve className="org.apache.catalina.valves.RemoteCIDRValve" allow="127.0.0.0/8, ::1, 10.0.0.0/24"/>
```

로드 밸런서 뒤에 있으면 모든 요청이 로드 밸런서의 IP로 보입니다. 이때는 로드 밸런서나 방화벽에서 제한하세요.

### WAS에 등록된 DataSource 점검 (선택)

다른 앱이 쓰는 것과 같은 커넥션 풀에서 연결을 하나 빌려 간단한 쿼리를 하고 바로 돌려줍니다. `server.xml`의 `GlobalNamingResources`에 `jdbc/orders`가 있다면, `javalab.xml`의 `<Context>` 안에 한 줄을 넣고

```xml
<ResourceLink name="jdbc/orders" global="jdbc/orders" type="javax.sql.DataSource"/>
```

`javalab.yml`의 `targets`에 이렇게 적습니다.

```yaml
    - { id: was-ds, type: JDBC, jndi-name: "java:comp/env/jdbc/orders" }
```

## Tomcat을 따로 띄우기 (선택)

같은 서버의 Tomcat에 멈추면 안 되는 앱이 있다면, 테스트용 Tomcat을 하나 더 띄우세요. JVM이 나뉘어 메모리와 스레드 장애가 옮지 않습니다. CPU와 디스크는 서버 전체가 함께 씁니다.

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
cp javalab-boot3-java17.war $CATALINA_BASE/webapps/javalab.war
$CATALINA_HOME/bin/catalina.sh start
```

서버 안에서만 접속되므로 내 PC에서는 SSH로 연결한 뒤 http://localhost:18080/javalab/ 을 엽니다.

```sh
ssh -L 18080:localhost:18080 -L 9090:localhost:9090 <계정>@<서버>
```

위의 다른 명령은 포트를 `18080`으로, `$CATALINA_HOME/webapps`와 `$CATALINA_HOME/conf`를 `$CATALINA_BASE` 쪽으로 바꿔 씁니다. 다 쓰면 인스턴스를 종료합니다. **`CATALINA_BASE`가 테스트용 폴더인지 꼭 확인하세요.** 비어 있으면 쓰고 있는 Tomcat이 종료됩니다.

```bash
echo "종료할 인스턴스: ${CATALINA_BASE:?CATALINA_BASE를 먼저 정하세요}"
$CATALINA_HOME/bin/catalina.sh stop 30
```

## 문제가 생기면

| 증상 | 원인과 해결 |
|---|---|
| 404가 나옴 | 아직 뜨는 중일 수 있으니 30초쯤 기다려 보세요. 주소 끝에 `/javalab/`이 있는지도 확인합니다. |
| 계속 404가 나옴 | war와 Tomcat 버전이 맞지 않는 경우가 가장 많습니다. Tomcat 9에 Boot 3 war를 올리면 오류 없이 404만 나옵니다. |
| 403이 나옴 | IP를 제한했다면 허용한 주소인지 확인하세요. API로 부를 때는 `X-Chaos-Client` 헤더가 있어야 합니다. |
| 화면에 제어 포트 경고가 나옴 | 9090을 다른 프로그램이 쓰고 있습니다. "장애" 화면의 WAS 스레드 고갈에서 "제어 포트"에 비어 있는 번호를 적고 시작하면 그 포트로 열립니다. 늘 다른 포트를 쓰려면 [설정 파일](#설정-파일-쓰기-선택)의 `chaos:` 아래에 `control: { port: 19090 }`을 넣으세요. |
| `TARGET_NOT_ALLOWED` | 설정 파일에 `allowed-hosts`를 적었다면 그 주소를 추가하거나 목록을 지우고 앱을 다시 올리세요. 클라우드 메타데이터 같은 특수 주소는 항상 막습니다. |
| 빌드 결과가 jar로 나옴 | Gradle은 `-Ppackaging=war`, Maven은 `-Pwar`를 빠뜨렸습니다. |
| "다른 앱과 JVM을 함께 쓰도록 설정돼 있어" 막힘 | 설정 파일의 `exclusive-jvm: false`를 지우고 앱을 다시 올리세요. |
