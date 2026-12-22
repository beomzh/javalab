#!/usr/bin/env bash
# verify-matrix.sh가 컨테이너 안에서 실행한다. 직접 실행하지 않는다.
set -uo pipefail
java=$1 tool=$2 boots=${3//,/ } packagings=${4//,/ }

mkdir -p /work && cd /work
(cd /src && tar cf - .mvn gradle gradlew mvnw pom.xml build.gradle settings.gradle gradle.properties src) | tar xf -
export GRADLE_USER_HOME=/cache/gradle MAVEN_USER_HOME=/cache/maven

get() { # 이미지에 curl이 없을 수 있어 bash로 요청한다
  exec 3<>/dev/tcp/127.0.0.1/8080 || return 1
  printf 'GET %s HTTP/1.0\r\nHost: localhost\r\n\r\n' "$1" >&3
  cat <&3; exec 3>&-
} 2>/dev/null

check() {
  local boot=$1 packaging=$2 archive body pid expected
  archive=jvm-chaos-lab-boot$boot-java$java.$packaging
  if [ "$tool" = gradle ]; then
    ./gradlew --console=plain clean build -PjavaVersion="$java" -Pboot="$boot" -Ppackaging="$packaging" || return 1
    archive=build/libs/$archive
  else
    local profiles=java$java,boot$boot
    [ "$packaging" = war ] && profiles=$profiles,war
    ./mvnw -B -ntp -Dmaven.repo.local=/cache/m2 clean package -P"$profiles" || return 1
    archive=target/$archive
  fi

  java -Xmx256m -jar "$archive" & pid=$!
  body=""
  for _ in $(seq 60); do
    body=$(get /api/system/info) && [ -n "$body" ] && break
    kill -0 "$pid" 2>/dev/null || break
    sleep 0.5
  done
  kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null

  local deployment=JAR prefix="\"version\":\"$java."
  [ "$packaging" = war ] && deployment=EXECUTABLE_WAR
  [ "$java" = 8 ] && prefix='"version":"1.8.'
  for expected in "$prefix" "\"springBoot\":\"$boot." "\"deployment\":\"$deployment\"" "\"bootGeneration\":\"$boot\"" \
      "\"javaTarget\":\"$java\"" "\"packaging\":\"$packaging\"" "\"tool\":\"$(tr a-z A-Z <<<"${tool:0:1}")${tool:1} " \
      '"container":true'; do
    if [[ $body != *"$expected"* ]]; then
      echo "기대한 값이 없음: $expected"; echo "$body"; return 1
    fi
  done
  cp "$archive" "/out/$tool-$(basename "$archive")"
}

for boot in $boots; do
  for packaging in $packagings; do
    if check "$boot" "$packaging"; then
      echo "OK java$java boot$boot $tool $packaging"
    else
      echo "FAIL java$java boot$boot $tool $packaging"
    fi
  done
done
exit 0
