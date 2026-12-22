# Changelog

이 프로젝트의 버전별 변경 내역입니다. 각 버전이 이전 버전과 무엇이 달라졌는지 적습니다.

## [Unreleased]

> 첫 공개입니다. CPU 부하 테스트와 안전장치까지 있고, 다른 장애 재현 기능은 아직 없습니다. 영향도: optional

### Added

- **CPU 부하 테스트**: 스레드 수와 시간을 정해 부하를 줍니다. 상한을 넘는 값은 줄이지 않고 거부하며, 외장 WAS에서는 상한이 낮아집니다. — 관련 파일: `service/CpuSpikeScenario.java`
- **전체 중지와 제어 포트**: 화면이나 `POST /api/reset`으로 모두 멈춥니다. WAS 스레드가 모두 막혀도 9090 포트의 제어 화면에서 멈출 수 있습니다. — 관련 파일: `job/`
- **토큰 인증**: 외장 WAS에 올리거나 주소를 외부로 열면 `chaos.token` 없이는 모든 요청을 거부합니다. 이전에는 `/api/system/info`를 인증 없이 볼 수 있었습니다. — 관련 파일: `guard/AccessPolicy.java`
- **자동 잠금**: 위험한 테스트는 `chaos` 프로필에서 잠금을 풀어야 실행되고, 30분 뒤 다시 잠기며 실행 중인 테스트도 멈춥니다. — 관련 파일: `guard/ChaosGate.java`
- **실행 이력**: 실행 전에 파일에 기록합니다. 기록할 수 없으면 실행하지 않습니다. — 관련 파일: `guard/AuditLog.java`

- **WAS에 맞춰 고르는 빌드**: 같은 소스를 Spring Boot 2.7.18, 3.5.16, 4.2.1과 Java 8, 11, 17, 21, jar와 war로 빌드합니다. 지원하지 않는 조합은 이유를 알려주고 중단합니다. — 관련 파일: `pom.xml`, `build.gradle`, `settings.gradle`
- **실행 환경 조회**: Java, GC, OS, 컨테이너 제한, 실행 형태, 커넥션 풀 상태를 화면과 `/api/system/info`로 보여줍니다. `-D`와 에이전트 옵션의 값은 가립니다. — 관련 파일: `src/main/java/com/example/chaoslab/env`
- **공용 WAS 감지**: 외장 WAS에 배포되면 다른 앱과 JVM을 공유하는 환경으로 표시합니다. 전용이면 `chaos.exclusive-jvm: true`로 바꿉니다.
- **DB 없이도 기동**: 설정한 DB에 접속할 수 없어도 앱이 뜹니다.
- **검증 스크립트**: Docker로 32개 빌드 조합과 Tomcat 9, 10.1, 11 배포를 확인합니다. — 관련 파일: `scripts/`
- **설계서**: 앞으로 구현할 기능과 안전장치를 정리했습니다. — 관련 파일: `docs/DESIGN.md`
- **MIT 라이선스**: 누구나 무료로 쓰고 고치고 배포할 수 있습니다. — 관련 파일: `LICENSE`

[Unreleased]: https://github.com/beomzh/javalab/commits/main
