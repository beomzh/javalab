# Changelog

이 프로젝트의 버전별 변경 내역입니다. 각 버전이 이전 버전과 무엇이 달라졌는지 적습니다.

## [Unreleased]

> 첫 공개입니다. 빌드 구성과 실행 환경 조회만 있고 장애 재현 기능은 아직 없습니다. 영향도: optional

### Added

- **WAS에 맞춰 고르는 빌드**: 같은 소스를 Spring Boot 2.7.18, 3.5.16, 4.2.1과 Java 8, 11, 17, 21, jar와 war로 빌드합니다. 지원하지 않는 조합은 이유를 알려주고 중단합니다. — 관련 파일: `pom.xml`, `build.gradle`, `settings.gradle`
- **실행 환경 조회**: Java, GC, OS, 컨테이너 제한, 실행 형태, 커넥션 풀 상태를 화면과 `/api/system/info`로 보여줍니다. `-D`와 에이전트 옵션의 값은 가립니다. — 관련 파일: `src/main/java/com/example/chaoslab/env`
- **공용 WAS 감지**: 외장 WAS에 배포되면 다른 앱과 JVM을 공유하는 환경으로 표시합니다. 전용이면 `chaos.exclusive-jvm: true`로 바꿉니다.
- **DB 없이도 기동**: 설정한 DB에 접속할 수 없어도 앱이 뜹니다.
- **검증 스크립트**: Docker로 32개 빌드 조합과 Tomcat 9, 10.1, 11 배포를 확인합니다. — 관련 파일: `scripts/`
- **설계서**: 앞으로 구현할 기능과 안전장치를 정리했습니다. — 관련 파일: `docs/DESIGN.md`
- **MIT 라이선스**: 누구나 무료로 쓰고 고치고 배포할 수 있습니다. — 관련 파일: `LICENSE`

[Unreleased]: https://github.com/beomzh/javalab/commits/main
