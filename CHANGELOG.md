# Changelog

이 프로젝트의 버전별 변경 내역입니다. 각 버전이 이전 버전과 무엇이 달라졌는지 적습니다.

## [Unreleased]

> 이전 버전 [0.5.1] 대비: 문서만 바뀌었습니다. 앱 동작 변경 없음. 영향도: optional

### Changed

- **세션이 유지되지 않을 때의 안내 추가**: 확인 기록으로 원인을 구분하는 표와, 재시작해도 세션을 남기는 설정, 멀티캐스트 없이 두 서버의 IP로 복제하는 설정을 넣었습니다. — 관련 파일: `docs/USAGE.md`

## [0.5.1] - 2026-12-28

> 이전 버전 [0.5.0] 대비: "호출 받기"를 버튼 하나로 써 볼 수 있고, war를 바꾼 뒤 예전 화면이 남지 않습니다. 영향도: recommended

### Changed

- **호출 받기를 바로 쓸 수 있게 변경**: 이전에는 이름을 정해 "열기"를 누르고 응답 규칙까지 저장해야 WAS에서 호출을 받았습니다. 이제 화면에 나온 주소가 바로 호출을 받고, "시험 호출 보내기"로 확인할 수 있습니다. 응답은 "503을 두 번 준 뒤 200"처럼 목록에서 고릅니다. 설정하지 않은 `/hook` 주소도 404 대신 200을 돌려줍니다. — 관련 파일: `call/HookService.java`, `static/net.js`
- **시작한 자리에서 중지**: "장애" 화면에서 테스트를 시작하면 그 버튼이 "중지"로 바뀝니다. 이전에는 "상태" 화면으로 가야 했습니다. — 관련 파일: `static/fault.js`
- **화면에 버전 표시**: 왼쪽 위 이름 옆에서 지금 떠 있는 버전을 볼 수 있습니다. — 관련 파일: `static/app.js`

### Fixed

- **war를 바꿔도 예전 화면이 남을 수 있던 문제**: 브라우저가 예전 화면을 저장해 두고 쓸 수 있어, 없앤 잠금 버튼이 보이거나 버튼이 동작하지 않을 수 있었습니다. 이제 화면을 열 때마다 바뀌었는지 확인하고, 열어 둔 화면에는 새로 고치라고 알립니다. — 관련 파일: `application.yml`, `static/index.html`
- **실행 중인 테스트가 없어도 "전체 중지"가 눌리던 문제**: 이제 실행 중일 때만 눌립니다. 서버가 응답하지 않아 알 수 없을 때는 눌립니다. 제어 화면도 같습니다. — 관련 파일: `static/app.js`, `control.html`
- **다른 Boot 세대로 이어서 빌드하면 버전 정보가 빠지던 문제**: Boot 4로 빌드한 뒤 `clean` 없이 Boot 3으로 빌드하면 화면과 API에 버전과 빌드 시각이 나오지 않았습니다. — 관련 파일: `build.gradle`
- **눌러도 결과가 보이지 않던 버튼**: "남은 파일 정리"와 "비우고 GC"의 결과가 버튼 아래에 남습니다. — 관련 파일: `static/fault.js`

## [0.5.0] - 2026-12-24

> 이전 버전 [0.4.0] 대비: war 파일 하나만 Tomcat에 넣어도 모든 기능이 됩니다. **로그인이 없으므로, 접속할 수 있는 누구나 장애를 내고 이 서버를 거쳐 다른 서버에 접속을 시도할 수 있습니다.** 영향도: optional

### Breaking

- **안전 모드 제거**: 이전에는 `chaos` 프로필로 실행해야 위험한 테스트를 쓸 수 있었고, 이제는 언제나 쓸 수 있습니다. 프로필을 적어 두었다면 그대로 두어도 문제없습니다. `/api/system/info`의 `chaos`, 제어 포트 `/status`의 `mode`, 오류 코드 `CHAOS_DISABLED`는 없어졌습니다. — 관련 파일: `guard/ChaosGate.java`
- **접속 제한이 기본으로 꺼짐**: 이전에는 연결 점검과 호출 보내기가 `chaos.outbound.allowed-hosts`와 `targets`에 적은 곳에만 됐습니다. 이제 `allowed-hosts`를 비워 두면 어디든 접속하고, 적으면 이전처럼 제한합니다. 클라우드 메타데이터 주소는 항상 막습니다. — 관련 파일: `guard/OutboundGuard.java`

### Added

- **WAS 스레드 고갈에서 제어 포트 지정**: 이전에는 9090을 다른 프로그램이 쓰고 있으면 이 테스트가 막혔고, 바꾸려면 설정 파일이 필요했습니다. 이제 화면이나 `controlPort`로 포트를 정하면 그 포트로 제어 화면이 열립니다. — 관련 파일: `job/ControlServer.java`, `service/ThreadScenarios.java`

### Changed

- **Metaspace 테스트를 한도 없이도 실행**: 이전에는 `MaxMetaspaceSize`가 없으면 막았습니다. 이제 주의만 보여주고 정한 클래스 수까지 늘립니다. Tomcat 10.1, Java 21에서 10만 개에 1GB쯤 늘었습니다. — 관련 파일: `guard/Preflight.java`
- **배포 안내를 짧게 정리**: `webapps`에 war를 넣는 방법을 기본으로 하고, 설정 파일과 별도 Tomcat은 선택으로 옮겼습니다. — 관련 파일: `docs/DEPLOY.md`

### Fixed

- **앱을 내릴 때 드물게 남던 스레드 경고**: 백그라운드 스레드가 완전히 끝나기를 기다리지 않아 Tomcat 로그에 메모리 누수 경고가 나올 수 있었습니다. 이제 끝난 뒤에 내려갑니다. — 관련 파일: `util/WorkerThreads.java`

### 업그레이드 시 확인

- `targets`만 적고 `allowed-hosts`는 비워 두었다면 이제 다른 곳에도 접속됩니다. 계속 제한하려면 `allowed-hosts`에 주소를 하나 이상 적으세요.

## [0.4.0] - 2026-12-24

> 이전 버전 [0.3.0] 대비: 잠금 해제 없이 바로 장애를 낼 수 있고, 예시를 골라 호출해 볼 수 있습니다. **외장 WAS에서 JVM 전체를 멈출 수 있는 테스트도 이제 기본으로 열립니다.** 영향도: optional

### Breaking

- **잠금 제거**: `chaos` 프로필로 실행하면 바로 위험한 테스트를 쓸 수 있습니다. 화면에서는 시작하기 전에 영향을 보여주고 한 번 더 묻지만, API는 묻지 않습니다. `/api/chaos/unlock`과 `/api/chaos/lock`은 없어졌고, `chaos.unlock-minutes`는 무시합니다. `/api/system/info`의 `mode`는 `SAFE`와 `ENABLED` 둘 중 하나입니다. — 관련 파일: `guard/ChaosGate.java`
- **공용 WAS 차단이 기본으로 꺼짐**: `chaos.exclusive-jvm`의 기본값이 `false`에서 `true`로 바뀌었습니다. 이전에는 외장 WAS에서 힙, 스레드 고갈 등을 막았고, 이제는 `false`로 적었을 때만 막습니다. — 관련 파일: `env/RuntimeEnvironment.java`

### Added

- **호출 보내기의 예시 목록**: 조회, 등록, 수정, 삭제, 오류, 느린 응답, 타임아웃 등을 고르면 메서드, URL, 헤더, 본문이 채워지고 정상 결과가 무엇인지 알려줍니다. — 관련 파일: `static/net.js`, `static/index.html`

### 업그레이드 시 확인

- 멈추면 안 되는 앱과 같은 WAS에 올렸다면 설정 파일에 `exclusive-jvm: false`를 적으세요.
- `api/chaos/unlock`을 부르던 스크립트에서 그 줄을 지우세요.

## [0.3.0] - 2026-12-23

> 이전 버전 [0.2.0] 대비: 토큰을 없애고, 첫 화면을 호출 버튼과 서버 상태 중심으로 바꿨습니다. 0.2.0을 WAS에 올렸을 때 "이중화" 화면이 동작하지 않던 문제도 고쳤습니다. **WAS에 올리면 주소를 아는 누구나 장애까지 낼 수 있으니 올릴 곳을 먼저 확인하세요.** 영향도: recommended

### Breaking

- **토큰 제거**: `chaos.token`과 `X-Chaos-Token` 헤더를 더 이상 쓰지 않습니다. 이전에는 WAS에 올리면 토큰이 있어야 했고, 이제는 접속할 수 있는 누구나 조회하고 실행합니다. 잠금 해제, 공용 WAS 보호, 호출 허용 목록은 그대로입니다. — 관련 파일: `guard/AccessPolicy.java`
- **연쇄 호출의 `forwardToken` 제거**: 넣어도 무시합니다. — 관련 파일: `call/CallService.java`

### Added

- **홈 화면**: "호출하기"를 누르면 요청을 보내고 받은 응답, 응답한 서버, 내 세션을 보여줍니다. 서버의 IP, CPU, 메모리, 접속한 세션 수도 함께 나옵니다. — 관련 파일: `static/home.js`, `env/ServerUsage.java`, `service/SessionCounter.java`

### Changed

- **화면 순서와 이름 칸**: 첫 화면이 "상태"에서 "홈"으로 바뀌었습니다. 이력에 남길 이름은 "장애" 화면에서 적고, 적는 대로 적용됩니다. — 관련 파일: `static/index.html`, `static/app.js`

### Fixed

- **WAS에서 동작하지 않던 "이중화" 화면**: 0.2.0을 외장 WAS에 올리면 이 화면의 파일(`ha.js`)이 401로 막혀 버튼이 동작하지 않았습니다. — 관련 파일: `guard/WebAccess.java`

### 업그레이드 시 확인

- 토큰으로 접근을 막고 있었다면, 올리기 전에 Tomcat의 IP 제한이나 방화벽을 먼저 준비하세요. 방법은 `docs/DEPLOY.md`에 있습니다.
- 설정 파일에 남은 `chaos.token`은 무시하며, 시작할 때 로그로 알립니다. 지워도 됩니다.

## [0.2.0] - 2026-12-23

> 이전 버전 [0.1.1] 대비: WAS 이중화를 확인하는 기능이 추가되고, WAS에 올려 쓰는 설명을 다시 썼습니다. 기존 API와 설정은 바뀌지 않았습니다. 영향도: optional

### Added

- **인스턴스 이름 지정**: `chaos.instance-name`으로 서버마다 이름을 정할 수 있습니다. 비우면 호스트 이름을 씁니다. — 관련 파일: `env/InstanceName.java`
- **응답한 서버 이름 표시**: 화면 위쪽과 `/api/system/info`에 이름이 나오고, 이름을 정했다면 모든 응답에 `X-Chaos-Instance` 헤더가 붙습니다. — 관련 파일: `platform/AccessFilter.java`, `static/app.js`
- **세션 유지 확인**: "이중화" 화면과 `/api/web/session`에서 세션에 값을 저장하고, 다른 서버가 응답해도 남아 있는지 확인합니다. 세션이 없는 경우와, 세션은 복제됐지만 값이 사라진 경우를 구분합니다. — 관련 파일: `controller/SessionController.java`, `static/ha.js`

### Changed

- **war에 세션 복제 설정 추가**: war에 `distributable`을 넣은 `web.xml`이 들어갑니다. Tomcat에 클러스터를 설정했을 때만 세션이 복제되고, 그 밖의 동작은 같습니다. — 관련 파일: `src/main/webapp/WEB-INF/web.xml`
- **WAS 배포 설명 보강**: 서버 버전 확인, 버전별 war 빌드, 서버로 옮기기, 첫 테스트, war와 설정 바꾸기, WAS에 등록된 DataSource 점검을 추가하고, 모든 빌드 설명에 Gradle과 Maven 명령을 나란히 적었습니다. — 관련 파일: `README.md`, `docs/DEPLOY.md`
- **WAS에서도 그대로 쓰는 사용법 예시**: 주소와 토큰을 한 번 정하면 모든 명령이 내 PC와 WAS에서 똑같이 동작합니다. 이전에는 토큰을 쓰는 환경에서 호출 보내기와 연쇄 호출 예시가 401로 끝났습니다. — 관련 파일: `docs/USAGE.md`

### Fixed

- **앱을 내릴 때 남을 수 있던 요청**: WAS 스레드 고갈을 실행한 채 앱을 내리면, 붙잡혀 있던 요청이 응답을 마치기 전에 앱이 내려갈 수 있었습니다. 이제 응답이 끝날 때까지 최대 2초 기다립니다. — 관련 파일: `service/ThreadScenarios.java`

## [0.1.1] - 2026-12-23

> 이전 버전 [0.1.0] 대비: 이름을 `javalab`으로 통일하고 기능별 사용법을 추가했습니다. 기능과 API, `chaos.*` 설정은 바뀌지 않았습니다. 영향도: optional

### Added

- **사용법 문서**: 기능마다 화면과 API로 쓰는 법, 결과 보는 법을 정리했습니다. — 관련 파일: `docs/USAGE.md`

### Changed

- **이름을 `javalab`으로 통일**: 이전에는 저장소 이름만 `javalab`이고 앱과 파일 이름은 `jvm-chaos-lab`이었습니다. 이제 화면 제목, jar와 war 파일 이름, Java 패키지(`com.example.javalab`)가 모두 같습니다.

### 업그레이드 시 확인

- jar와 war 파일 이름이 `javalab-boot3-java17.jar`처럼 바뀌었습니다. 이 이름을 쓰는 스크립트를 고치세요.
- `chaos.home`을 정하지 않았다면 이력 폴더가 임시 폴더의 `chaos-lab`에서 `javalab`으로 바뀝니다. 예전 이력은 옮겨지지 않습니다.
- 이미 Tomcat에 올린 앱의 주소는 컨텍스트 파일 이름을 따르므로 그대로입니다. 배포 안내의 예시 경로만 `/opt/javalab`으로 바뀌었습니다.

## [0.1.0] - 2026-12-23

> 첫 공개입니다. JVM, 스레드, 웹, 디스크 장애 재현과 연결 점검, 호출 보내기와 받기, 안전장치가 있습니다. DB는 연결만 확인하고 장애를 일으키지 않습니다. 영향도: optional

### Added

- **분석 가이드**: 장애를 낸 뒤 `jstat`, `jcmd`, `jstack`으로 원인을 찾는 과정을 장애별로 설명합니다. — 관련 파일: `docs/ANALYSIS.md`
- **WAS 배포 안내**: 테스트용 Tomcat을 따로 띄우거나 쓰던 Tomcat에 올리고, 설정하고, 내리는 순서를 정리했습니다. — 관련 파일: `docs/DEPLOY.md`
- **메모리 고갈**: 힙, Direct 메모리, Metaspace, 스택을 고갈시킵니다. OutOfMemoryError가 나면 붙잡은 메모리를 바로 놓아 앱이 다시 응답하게 합니다. — 관련 파일: `service/MemoryScenarios.java`
- **스레드 장애와 덤프**: WAS 스레드 고갈, 데드락, 대량 스레드를 재현하고 스레드 덤프와 데드락 탐지 결과를 화면에서 봅니다. — 관련 파일: `service/ThreadScenarios.java`, `service/ThreadDump.java`
- **디스크와 로그**: 정한 만큼 디스크를 채우고 로그를 쏟아냅니다. 디스크는 일정 공간을 남기며, 중지하면 파일을 지웁니다. — 관련 파일: `service/StorageScenarios.java`
- **응답 만들기**: 지연, 원하는 상태 코드, 큰 JSON, 다운로드, 업로드로 프록시와 클라이언트의 제한을 확인합니다. — 관련 파일: `controller/WebController.java`
- **사전 점검**: 컨테이너 메모리, JVM 옵션, 디스크 여유, 제어 포트를 확인해 더 큰 피해가 나거나 멈출 수 없는 테스트는 이유를 알리고 막습니다. — 관련 파일: `guard/Preflight.java`
- **장애 화면**: 위험한 테스트는 예상 영향과 복구 방법을 보여준 뒤 실행합니다. CPU 부하도 이 화면으로 옮겼습니다. — 관련 파일: `static/fault.js`
- **실제 고갈 검증 스크립트**: `scripts/verify-fault.sh`가 자원을 제한한 컨테이너에서 장애와 복구를 확인합니다.
- **DB 이름 오류 구분**: DB 이름이나 Oracle 서비스 이름이 틀리면 이전에는 "기타 오류"로 나왔고, 이제는 계정 오류와 구분해 알려줍니다. MongoDB는 없는 이름도 받아 주므로 컬렉션이 없으면 이름을 확인하라고 안내합니다. — 관련 파일: `conn/ErrorType.java`, `conn/Prober.java`
- **연결 점검**: DB 5종, Redis, HTTP, TCP, TLS, DNS를 단계별로 점검해 어느 단계에서 왜 실패했는지 알려줍니다. 반복 점검, 전체 점검, 끊김과 복구를 기록하는 감시도 됩니다. — 관련 파일: `conn/`
- **호출 보내기**: 타임아웃, 재시도, 리다이렉트를 정해 호출하고 시도별 결과를 봅니다. 반복 호출은 응답 시간과 커넥션 풀 상태를 집계합니다. — 관련 파일: `call/CallClient.java`, `call/CallService.java`
- **호출 받기**: `/hook/{채널}`로 온 요청을 기록하고, 정해 둔 순서대로 응답하거나 콜백을 보냅니다. 비밀 값이 들어가는 헤더는 가립니다. — 관련 파일: `call/HookService.java`
- **고장 난 서버**: 응답 없음, 연결 강제 종료, 느린 응답, 도중 끊김, HTTP가 아닌 응답을 재현합니다. — 관련 파일: `call/FaultServer.java`
- **외부 호출 제한**: `chaos.targets`와 `chaos.outbound.allowed-hosts`에 적은 주소에만 접속합니다. 클라우드 메타데이터 주소는 항상 막습니다. — 관련 파일: `guard/OutboundGuard.java`
- **WAS에서 내릴 때 DB 드라이버 정리**: JDBC 드라이버 등록과 MySQL, MongoDB 드라이버의 스레드가 WAS에 남지 않습니다. — 관련 파일: `conn/DriverCleanup.java`
- **실제 DB 검증 스크립트**: `scripts/verify-db.sh`가 DB 6종 컨테이너로 연결 점검을 확인합니다.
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

### Fixed

- **스레드가 바닥나면 응답하지 않던 제어 포트**: 제어용 스레드를 요청이 올 때 만들어서, 스레드를 더 만들 수 없으면 중지할 수 없었습니다. 이제 시작할 때 미리 만듭니다. — 관련 파일: `job/ControlServer.java`
- **Java 8에서 빠지던 종료 이력**: 테스트를 중지하면 끝난 기록이 이력 파일에 남지 않던 문제를 고쳤습니다. 이제 모든 Java 버전에서 남습니다. — 관련 파일: `guard/AuditLog.java`
- **중지 직후 남던 스레드**: 중지가 끝났다고 알릴 때 스레드가 아주 잠깐 남아 있을 수 있었습니다. 이제 스레드가 사라질 때까지 기다린 뒤 알립니다. — 관련 파일: `job/Job.java`

[Unreleased]: https://github.com/beomzh/javalab/compare/v0.5.1...HEAD
[0.5.1]: https://github.com/beomzh/javalab/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/beomzh/javalab/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/beomzh/javalab/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/beomzh/javalab/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/beomzh/javalab/compare/v0.1.1...v0.2.0
[0.1.1]: https://github.com/beomzh/javalab/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/beomzh/javalab/releases/tag/v0.1.0
