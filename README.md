# jvm-chaos-lab

**JVM, WAS, DB, 네트워크 장애를 버튼이나 REST 호출로 재현하는 테스트 도구입니다.** APM, 힙 덤프, 스레드 덤프, 로그 수집기, 타임아웃 설정이 실제 장애에서 제대로 동작하는지 확인하려고 만듭니다.

같은 소스를 Spring Boot 2.7 / 3.5 / 4.2, Java 8 ~ 21, jar / war로 빌드할 수 있어 서버에 있는 WAS에 맞춰 올릴 수 있습니다.

> **개발 중입니다.** 지금은 빌드 구성과 실행 환경 조회만 구현돼 있습니다. 장애 재현 기능과 토큰 인증은 아직 없으니 다른 사람이 접근할 수 있는 서버에는 올리지 마세요.

[설계서](docs/DESIGN.md) · [변경 내역](CHANGELOG.md) · [MIT 라이선스](LICENSE)

## 빠른 시작

JDK 17이 필요합니다. Maven과 Gradle은 설치하지 않아도 됩니다.

```bash
./gradlew bootRun
```

또는

```bash
./mvnw spring-boot:run
```

http://localhost:8080 에서 실행 환경을 볼 수 있고, 같은 내용을 API로도 받을 수 있습니다.

```bash
curl http://localhost:8080/api/system/info
```

## 어떤 버전으로 빌드하나

WAS에 맞춰 고릅니다. 버전이 맞지 않는 war는 동작하지 않습니다.

| WAS | Spring Boot | Java | Gradle | Maven |
|---|---|---|---|---|
| Tomcat 9 | 2.7 | 8, 11, 17, 21 | `./gradlew build -PjavaVersion=8 -Ppackaging=war` | `./mvnw package -Pjava8,war` |
| Tomcat 10.1 | 3.5 (기본) | 17, 21 | `./gradlew build -Ppackaging=war` | `./mvnw package -Pwar` |
| Tomcat 11 | 4.2 | 17, 21 | `./gradlew build -Pboot=4 -Ppackaging=war` | `./mvnw package -Pboot4,war` |

- 결과물은 Gradle이면 `build/libs`, Maven이면 `target`에 `jvm-chaos-lab-boot2-java8.war` 같은 이름으로 생깁니다.
- `war` 옵션을 빼면 내장 Tomcat이 들어 있는 jar가 됩니다.
- Gradle은 선택한 버전의 JDK를 설치된 것 중에서 찾고, Maven은 `JAVA_HOME`을 씁니다.
- 외장 Tomcat에서 이 앱에만 설정을 적용하는 방법은 [설계서 4-6](docs/DESIGN.md)에 있습니다.

H2, MySQL, MariaDB, PostgreSQL, Oracle, MongoDB 드라이버가 모두 들어 있습니다. DB를 화면에서 고르는 기능은 아직 없습니다.

## 진행 상황

- [x] 0단계: 빌드 조합, 실행 환경 감지
- [ ] 1단계: 전체 중지, 별도 제어 포트, 토큰과 자동 잠금, 실행 이력
- [ ] 2단계: 연결 테스트, 호출 보내기와 받기
- [ ] 3단계: DB 장애
- [ ] 4단계: JVM, 스레드, 웹, I/O 장애
- [ ] 5단계: 분석 가이드

## 검증

Docker가 필요합니다. 조합마다 빌드, 테스트, 실행까지 확인합니다.

```bash
scripts/verify-matrix.sh
```

전체 32개 조합은 `scripts/verify-matrix.sh full`, 외장 Tomcat 배포는 그다음에 `scripts/verify-tomcat.sh`로 확인합니다.

## 라이선스

소스는 [MIT](LICENSE)입니다. 빌드한 jar와 war에는 DB 드라이버 등 외부 라이브러리가 들어가므로, 파일을 배포할 때는 각 라이브러리의 라이선스를 따로 확인하세요.
