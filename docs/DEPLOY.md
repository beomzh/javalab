# WAS에 올리고 내리기

공용 서버의 Tomcat에 잠깐 올려 테스트하고 내리는 방법입니다. Tomcat 9, 10.1, 11에 해당합니다.

## 어디에 올릴까

| | A. 테스트용 인스턴스를 따로 띄움 (권장) | B. 쓰고 있는 Tomcat에 같이 올림 |
|---|---|---|
| 다른 앱에 주는 영향 | CPU와 디스크만 공유 | **JVM 전체를 공유** |
| 할 수 있는 테스트 | 모두 | 힙, Metaspace, 스레드 고갈처럼 JVM 전체에 영향을 주는 것은 막힘 |
| JVM 옵션 | 자유롭게 정함 | 바꾸려면 다른 앱도 재시작 |
| 준비 | 포트 두 개 | 없음 |

같은 서버를 쓰는 사람에게 미리 알리세요. CPU 부하와 디스크 채우기는 어느 쪽이든 서버 전체에 영향을 줍니다.

## 1. war 준비

Tomcat 버전에 맞는 war를 만듭니다([버전 표](../README.md#어떤-버전으로-빌드하나)). 버전이 맞지 않으면 배포는 되어도 앱이 열리지 않습니다. Tomcat 10.1이면 다음과 같습니다.

```sh
./gradlew build -Ppackaging=war
```

`build/libs/jvm-chaos-lab-boot3-java17.war`를 서버로 옮깁니다. 이후 명령은 서버에서, **Tomcat을 실행하는 계정으로** 실행합니다. `/opt`에 쓸 수 없으면 다른 폴더로 바꾸세요.

```bash
mkdir -p /opt/chaos-lab
cp jvm-chaos-lab-boot3-java17.war /opt/chaos-lab/chaos-lab.war
```

## 2. 설정 파일

토큰을 만들어 설정 파일에 넣습니다. 외장 Tomcat에서는 토큰이 없으면 모든 요청을 거부합니다. `umask 077`은 다른 계정이 토큰을 읽지 못하게 합니다.

```bash
TOKEN=$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')
(umask 077 && cat > /opt/chaos-lab/chaos-lab.yml <<EOF
chaos:
  token: $TOKEN
  home: /opt/chaos-lab/data
  # 이 앱만 쓰는 Tomcat일 때만 true. B 방식이면 false로 둔다
  exclusive-jvm: true
EOF
)
```

이 앱에만 적용되는 컨텍스트 파일을 만듭니다. `CATALINA_OPTS`에 Spring 프로필을 넣으면 같은 Tomcat의 다른 Spring 앱까지 바뀌므로 쓰지 않습니다.

```bash
cat > /opt/chaos-lab/chaos-lab.xml <<'EOF'
<Context docBase="/opt/chaos-lab/chaos-lab.war">
  <Parameter name="spring.profiles.active" value="chaos"/>
  <Parameter name="spring.config.additional-location" value="file:/opt/chaos-lab/chaos-lab.yml"/>
</Context>
EOF
```

이 파일을 Tomcat에 넣으면 올라가고 빼면 내려갑니다. 파일 이름이 주소가 되므로 `/chaos-lab`으로 접속합니다.

## 3-A. 테스트용 인스턴스 띄우기

설치된 Tomcat은 그대로 두고 설정과 로그 폴더만 새로 만듭니다. `CATALINA_HOME`은 서버의 설치 경로로 바꾸세요.

```bash
export CATALINA_HOME=/usr/local/tomcat
export CATALINA_BASE=/opt/chaos-tomcat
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
cp /opt/chaos-lab/chaos-lab.xml $CATALINA_BASE/conf/Catalina/localhost/
$CATALINA_HOME/bin/catalina.sh start
sleep 15
```

잘 떴는지 봅니다. `"sharedJvm":false`와 `"mode":"LOCKED"`가 나오면 됩니다.

```bash
curl -sS -H "X-Chaos-Token: $TOKEN" http://localhost:18080/chaos-lab/api/system/info | grep -oE '"(sharedJvm|mode|available)":[^,}]*'
```

## 3-B. 쓰고 있는 Tomcat에 올리기

3-A를 했다면 건너뜁니다. 먼저 `exclusive-jvm`을 끕니다. 켜 두면 다른 앱을 죽일 수 있는 테스트가 열립니다.

```bash
sed -i 's/exclusive-jvm: true/exclusive-jvm: false/' /opt/chaos-lab/chaos-lab.yml
```

컨텍스트 파일을 넣으면 재시작 없이 올라갑니다. `server.xml`의 `Host`에 `autoDeploy="false"`가 있으면 재시작해야 합니다.

```bash
export CATALINA_HOME=/usr/local/tomcat
mkdir -p $CATALINA_HOME/conf/Catalina/localhost
cp /opt/chaos-lab/chaos-lab.xml $CATALINA_HOME/conf/Catalina/localhost/
sleep 25
curl -sS -H "X-Chaos-Token: $TOKEN" http://localhost:8080/chaos-lab/api/system/info | grep -oE '"(sharedJvm|mode|available)":[^,}]*'
```

`"sharedJvm":true`가 나와야 합니다. 이때 Tomcat의 주소가 밖에 열려 있으면 이 앱도 밖에서 보입니다. 화면은 누구나 열 수 있지만, 토큰이 없으면 아무것도 실행하거나 조회할 수 없습니다. `/hook`으로 시작하는 주소만 토큰 없이 요청을 받으며, 응답 규칙을 저장한 채널만 해당합니다.

## 4. 내 PC에서 접속하기

A 방식은 서버 안에서만 접속되므로 SSH로 연결합니다. 뒤의 9090은 화면이 멈췄을 때 쓰는 제어 포트입니다.

```sh
ssh -L 18080:localhost:18080 -L 9090:localhost:9090 <계정>@<서버>
```

연결한 채로 http://localhost:18080/chaos-lab/ 을 열어 위의 토큰을 넣고, 위험한 테스트를 하려면 "잠금 해제"를 누릅니다. WAS가 멈춰 화면이 응답하지 않으면 http://localhost:9090 에서 멈춥니다.

토큰을 잊었다면 서버에서 확인합니다.

```bash
grep token /opt/chaos-lab/chaos-lab.yml
```

## 5. 내리기

**쓰고 나면 바로 내리세요.** 먼저 실행 중인 테스트를 멈춥니다. `"restartRequired":true`가 나오면 이 앱만 내려서는 정리되지 않으니 Tomcat을 재시작해야 합니다. B 방식이면 포트를 `8080`으로 바꾸세요.

```bash
curl -sS -X POST -H "X-Chaos-Client: deploy" -H "X-Chaos-Token: $TOKEN" http://localhost:18080/chaos-lab/api/reset; echo
```

A 방식은 인스턴스를 종료합니다. 다음에 `catalina.sh start`로 다시 쓸 수 있습니다. **`CATALINA_BASE`가 테스트용 폴더인지 꼭 확인하세요.** 비어 있으면 쓰고 있는 Tomcat이 종료됩니다.

```bash
echo "종료할 인스턴스: ${CATALINA_BASE:?CATALINA_BASE를 먼저 정하세요}"
$CATALINA_HOME/bin/catalina.sh stop 30
```

B 방식은 컨텍스트 파일을 빼면 그 앱만 내려갑니다. 잠시 뒤 404가 나오면 내려간 것입니다.

```bash
mv $CATALINA_HOME/conf/Catalina/localhost/chaos-lab.xml /opt/chaos-lab/
sleep 15
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/chaos-lab/
```

더 쓰지 않을 거라면 `/opt/chaos-lab`(토큰과 이력이 있음)과 `/opt/chaos-tomcat`(힙 덤프가 있을 수 있음)을 내용을 확인한 뒤 지웁니다.

## 문제가 생기면

| 증상 | 원인과 해결 |
|---|---|
| 404가 나옴 | war와 Tomcat 버전이 맞지 않는 경우가 가장 많습니다. Tomcat 9에 Boot 3 war를 올리면 오류 없이 404만 나옵니다. |
| 401이 나옴 | 토큰이 없거나 틀렸습니다. 16자보다 짧아도 거부합니다. |
| 화면에 제어 포트 경고가 나옴 | 9090을 다른 프로그램이 쓰고 있습니다. 설정 파일에 `chaos.control.port`를 넣으세요. |
| "다른 앱과 JVM을 공유하는 환경" 이라며 막힘 | B 방식이라 막은 것입니다. A 방식으로 띄우세요. |
| "안전 모드입니다" | 컨텍스트 파일의 `chaos` 프로필이 적용되지 않았습니다. 같은 이름의 시스템 속성이 있으면 그쪽이 우선합니다. |
