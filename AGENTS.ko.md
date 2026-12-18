<!-- h:a9c986 -->
# AGENTS.ko.md

[English](AGENTS.md)

> 이 프로젝트는 100% AI가 만들었습니다.

> 대상: 에이전트용 문서입니다.

<!-- h:a0844d -->
## 이 문서만으로 시작하기

이 저장소는 JetBrains Rider 플러그인 `rider-mcp-bridge`입니다.
Rider 내장 **MCP Server** 플러그인 (`com.intellij.mcpServer`)이 제공하지 않는 MCP 도구를 추가합니다.
다른 컴퓨터의 MCP 클라이언트가 Rider에 닿을 수 있도록 중계 프록시도 제공합니다.
사용자용 설명과 도구 목록은 [README.ko.md](README.ko.md)에 있습니다.
이 문서는 에이전트가 이전 대화나 메모리를 몰라도 작업을 이어갈 수 있게 구조와 검증 절차를 적습니다.

전제하는 도구 층은 세 가지입니다.

1. 내장 MCP Server (`com.intellij.mcpServer`) — 서버 자체와 기본 도구
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider 전용 `rider_*` 도구
3. rider-mcp-bridge (이 플러그인) — 중계 프록시와 추가 도구

이 PC에서의 로컬 루트 위치는 [muse-local-setup-log AGENTS.ko.md의 저장소 위치 표](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.ko.md#저장소-위치)의 날짜 있는 확인 값을 따릅니다.
루트 절대 경로를 이 문서에 복사하지 않습니다.
GitHub 저장소는 [ChewyTofu/rider-mcp-bridge](https://github.com/ChewyTofu/rider-mcp-bridge)입니다.
다른 PC에서는 로컬 경로를 실제 위치로 다시 확인합니다.
경로를 코드나 설정에 하드코딩하지 않습니다.

공통 규칙의 진입점은 [muse-local-setup-log AGENTS.ko.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.ko.md)입니다.
그 문서의 읽기 순서대로 작업 규칙과 이 문서를 읽습니다.
규칙 권한 위계와 공통 문서 규칙, 공통 git 규칙은 그 진입점 문서가 정합니다.
아래에는 이 저장소 고유 규칙, 구조, 작업 경계만 적습니다.
공통 규칙을 이 문서에 복사하지 않습니다.

<!-- h:6dc938 -->
## 구조

| 경로                                                                         | 역할                                                   |
|------------------------------------------------------------------------------|--------------------------------------------------------|
| `README.ko.md` / `README.md`                                                 | 사용자용 설명, 도구 목록, 연결 절차. 한국어가 원본     |
| `AGENTS.ko.md` / `AGENTS.md`                                                 | 에이전트용 구조와 작업 경계. 한국어가 원본             |
| `GenDocs/Agent/verification.ko.md` / `GenDocs/Agent/verification.md`                     | 검증 절차와 결과 해석                                  |
| `GenDocs/Agent/verification-checklist.ko.md` / `GenDocs/Agent/verification-checklist.md` | 커밋 전 확인 항목만                                    |
| `GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md` / `.md`                     | 확인된 증상의 원인과 우회 방법                         |
| `GenDocs/images/mcp-log.png`                                                 | README에 넣은 MCP Log 탭 캡처                          |
| `rider-mcp-bridge-Docs.slnx`                                                 | 문서 검사용 빈 솔루션. Markdown 파일을 명시적으로 등록 |
| `build.gradle.kts`                                                           | 플러그인 버전, Kotlin/IntelliJ Platform 빌드 설정      |
| `gradle.properties`                                                          | 대상 Rider 버전, 빌드 번호 범위, `riderHome`           |
| `settings.gradle.kts`                                                        | 루트 프로젝트 이름                                     |
| `src/main/resources/META-INF/plugin.xml`                                     | 플러그인 ID, 의존성, 확장 등록                         |
| `src/main/kotlin/local/mcpbridge/`                                           | 플러그인 소스 전체                                     |
| `tools/wait_build_notify.py`                                                 | 옛 빌드 알림 파일 대기 스크립트. 아래 주의 참조        |

소스 파일별 역할은 다음과 같습니다.

| 파일                              | 역할                                                                                                                                                                                                                                                                                                                           |
|-----------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `McpCallLog.kt`                   | MCP 호출 로그 버스. 프로젝트별로 분리해 최근 500줄만 메모리에 보관하고 파일에는 쓰지 않음. 비밀값처럼 보이는 인자 키와 Bearer 토큰은 가리고 긴 값은 잘라 표시. 단독 호출은 `McpProxy`가 남겨 내장 도구 포함, 내부 포트 직접 접속은 제외                                                                                        |
| `BatchToolset.kt`                 | `batch_call` 도구. 세션에 노출된 도구만 실행하므로 Exposed Tools에서 꺼진 도구는 우회할 수 없음. 세션 도구 목록 같은 내부 객체는 구현 클래스가 비공개일 수 있어(예: `StateFlowImpl`) 공개 인터페이스/상위 타입에 선언된 메서드로 반사 호출해야 하며, 구현 클래스의 public 메서드를 직접 부르면 `IllegalAccessException`이 난다 |
| `BridgeInstance.kt`               | 인스턴스 식별자. Windows 계정 이름과 Rider 프로필 경로 해시 8자                                                                                                                                                                                                                                                                |
| `BridgeSettings.kt`               | 앱 수준 설정. 신호 폴더 `signalDir` 하나만 저장                                                                                                                                                                                                                                                                                |
| `BuildDiagnosticsStore.kt`        | 프로젝트별 최신 빌드 진단 JSON 보관                                                                                                                                                                                                                                                                                            |
| `BuildDiagnosticsToolset.kt`      | `get_build_diagnostics`, `proxy_start`, `proxy_stop`, `proxy_status` 도구                                                                                                                                                                                                                                                      |
| `BuildNotifyListener.kt`          | Rider 빌드 세션을 구독해 진단 이벤트를 수집                                                                                                                                                                                                                                                                                    |
| `BuildNotifyStartup.kt`           | 프로젝트가 열릴 때 신호 감시자를 시작                                                                                                                                                                                                                                                                                          |
| `LinkedSolutionsStartup.kt`         | 프로젝트 루트 `linked-solutions.txt` 목록의 다른 솔루션을 별도 창으로 함께 연다. 목록이 없으면 아무것도 하지 않는다                                                                                                                                                                                                          |
| `BuildNotifyToolWindow.kt`        | **MCP Bridge** tool window. Relay port와 Signal folder 입력, 분리된 큰 `MCP Log` 탭(단독 호출과 `batch_call` 단계, 그 프로젝트만 지우는 Clear)                                                                                                                                                                                 |
| `EditorToolset.kt`                | `open_at_line`, 북마크, 브레이크포인트 도구                                                                                                                                                                                                                                                                                    |
| `McpProxy.kt`                     | 중계 프록시. 토큰 인증(`ProxyAuth`)을 먼저 검사해 없거나 틀리면 `401`로 거부하고, Rider에서 내부 MCP 엔드포인트를 읽어 요청을 전달하며, `tools/call` 단독 호출(내장 도구 포함)의 시작/완료/실패를 `McpCallLog`에 기록                                                                                    |
| `ProxyAuth.kt`                    | 중계 토큰 인증 순수 로직. 시작마다 256비트 토큰을 새로 만들고(회전), 중지하면 버리며, `Authorization: Bearer` 헤더를 상수 시간으로 비교. IntelliJ API에 의존하지 않아 `src/test` 단위 테스트로 케이스를 고정                                                                                        |
| `NotifyWriter.kt`                 | 진단 JSON을 만들어 `BuildDiagnosticsStore`에 넣음                                                                                                                                                                                                                                                                              |
| `ProxySignalWatcher.kt`           | 1초마다 신호 파일을 감시하고 인스턴스 상태 파일을 기록                                                                                                                                                                                                                                                                         |
| `RunConfigurationToolset.kt`      | `list_run_configurations`, `select_run_configuration` 도구. `RunManager`로 선택된 실행 구성 조회·전환(실행은 하지 않음)                                                                                                                                                                                                        |
| `SolutionConfigurationToolset.kt` | `list_solution_configurations`, `set_solution_configuration` 도구. Rider 내부 `SolutionConfigurationManager`로 활성 구성/플랫폼 조회·전환                                                                                                                                                                                      |

`client/`는 릴레이를 호출하는 에이전트 클라이언트 `RiderMcpClient`입니다.
플러그인 소스가 아니며 `net10.0` 플랫폼 무관 프로젝트로 따로 빌드합니다.
상태 파일에서 릴레이 포트와 열린 프로젝트, 인증 토큰을 읽고, 호스트와 제한 시간은 인자로 받습니다.
토큰은 `Authorization: Bearer` 헤더로만 보내고 출력하지 않으며, 상태 파일이 없을 때는 환경 변수 `RIDER_MCP_TOKEN`에서 읽습니다.
실행 예시의 원본은 [README 클라이언트 절](README.ko.md#클라이언트)입니다.

<!-- h:1d384a -->
## 구분해야 할 개념

- Windows 계정과 에이전트는 다릅니다.
  Rider MCP 도구는 Rider를 실행한 Windows 계정의 권한으로 실행됩니다.
- Rider 인스턴스와 그 안의 프로젝트는 다릅니다.
  프록시는 인스턴스마다 하나입니다.
  상태 파일은 논리적으로 인스턴스당 하나입니다.
  신호 폴더가 `auto`이면 같은 파일명·같은 내용의 사본이 열린 프로젝트 폴더마다 놓이고, 폴더를 지정하면 그 폴더에만 놓입니다.
  프로젝트별 상태가 아니며, 전체 프로젝트 목록은 `project=` 줄에 들어갑니다.
  빌드 진단과 편집 도구는 프로젝트마다 구분합니다.
- 신호 파일과 상태 파일은 다릅니다.
  신호 파일은 시작·중지 명령이고, 상태 파일은 발견 정보와 현재 포트입니다.
- 헤더와 도구 인자는 다릅니다.
  내장 도구는 `rootFolder` 인자나 `IJ_MCP_SERVER_PROJECT_PATH` 헤더로 프로젝트를 고릅니다.
  이 플러그인의 도구는 `targetProjectPath` 인자로 프로젝트를 고릅니다.
  프로젝트가 여러 개 열려 있으면 플러그인 도구도 라우팅용 `rootFolder`(또는 헤더)와 선택용 `targetProjectPath`를 둘 다 줘야 합니다.
  하나만 주면 프로젝트를 특정하라는 오류가 돌아옵니다.
- 클라이언트 설정이 헤더를 자동으로 첨부해도 프로젝트가 기본값이 되는 것은 아닙니다.
  그렇게 쓰지 않습니다.
- 빌드됨, 설치됨, 실행 중, 검증됨은 서로 다릅니다.
  빌드 성공만으로 새 버전이 설치됐다고 말하지 않습니다.
  한 인스턴스나 한 프로젝트에서 확인한 결과를 다른 쪽까지 넓혀 말하지 않습니다.

<!-- h:7a7d30 -->
## 동작 요약

프로젝트가 열리면 `BuildNotifyStartup`이 신호 감시자를 시작합니다.
프로젝트 루트에 `linked-solutions.txt`가 있으면 `LinkedSolutionsStartup`이 목록의 다른 솔루션을 각각 별도 창으로 함께 엽니다.
Rider는 솔루션 안에 다른 솔루션을 넣을 수 없으므로 폴더를 붙이지 않고 솔루션 자체를 엽니다.
목록 경로는 그 프로젝트 루트 기준 상대 경로이며 코드에 하드코딩하지 않습니다.
감시자는 1초마다 신호 폴더를 확인합니다.
신호 폴더가 비어 있거나 `auto`이면 열려 있는 프로젝트 폴더 전부를 봅니다.
경로가 지정되면 그 폴더 하나만 봅니다.
입력은 tool window에서 즉시 적용되고, Save 버튼은 없습니다.

인스턴스 식별자는 `<windows-account>-<profile hash>` 형식입니다.
프로필 해시는 Rider 설정 폴더 경로의 SHA-256 앞 8자입니다.
파일 이름은 다음과 같습니다.

- `rider-mcp-bridge-<instance>-start.signal` — 이 인스턴스의 프록시 시작 신호
- `rider-mcp-bridge-<instance>-stop.signal` — 이 인스턴스의 프록시 중지 신호
- `rider-mcp-bridge-<instance>.txt` — 이 인스턴스의 상태 파일

상태 파일에는 `port=`, `instance=`, `account=`, `pid=`, `target=`, `config=`, `startSignal=`, `stopSignal=`, `project=` 줄이 들어갑니다.
프록시가 켜져 있으면 인증 토큰 `token=` 줄도 들어갑니다.
프록시가 꺼져 있으면 `port=stopped`로 남고 `token=` 줄은 빠집니다.
Rider가 정상 종료하면 자기 상태 파일을 삭제합니다.
강제 종료로 남은 파일은 `pid=`가 살아 있는지 확인해 거릅니다.

식별자 없는 옛 신호 이름 `rider-mcp-bridge-start.signal`과 `rider-mcp-bridge-stop.signal`도 아직 소비합니다.
신호 파일 내용에 `instance=<id>` 줄이 있으면 그 인스턴스만 가져갑니다.
새 작업에서는 식별자 있는 이름을 씁니다.

중계 프록시는 토큰 인증을 요구합니다.
시작할 때마다 새 토큰을 만들어 상태 파일 `token=` 줄에 적고, 중지하면 토큰을 버려 그 줄을 뺍니다.
클라이언트는 `Authorization: Bearer <token>` 헤더로 보내며, 헤더가 없거나 값이 다르면 프록시는 본문을 읽기 전에 `401`로 거부하고 내부로 전달하지 않습니다.
`Authorization` 헤더는 내부 MCP Server로 넘기지 않고, 토큰 값은 로그와 도구 응답에 남기지 않습니다.
중계 프록시는 요청이 올 때마다 Rider MCP Server 플러그인에 현재 내부 엔드포인트를 묻습니다.
내부 엔드포인트를 읽을 수 없으면 다른 인스턴스의 것일 수 있는 포트를 추측하지 않고 `502`를 반환합니다.
Rider가 localhost가 아닌 값을 거부하므로 Host는 전달하지 않고, Origin과 Referer는 대상 엔드포인트 기준으로 다시 씁니다.
연결 단위 헤더인 Expect와 Upgrade도 전달하지 않습니다.
본문을 이미 읽은 뒤에 Expect를 전달하면 내부 서버가 `502`로 끊습니다.
Relay 포트는 비어 있으면 자동으로 할당됩니다.
내부 MCP 포트를 넣는 입력칸은 없습니다.

빌드 진단은 프로젝트별로 보관합니다.
솔루션 구성 도구는 Rider 내부 `SolutionConfigurationManager`로 활성 구성/플랫폼 쌍을 조회·전환합니다.
내장 `build_solution_start`에는 구성 인자가 없으므로 빌드 전에 활성 구성을 교체합니다.
실행 구성 도구는 `RunManager`로 선택된 실행 구성을 조회·전환하며, 실행은 하지 않습니다.
이 두 도구군의 오류는 `McpExpectedError`로 던져 오류 응답이 됩니다.
그래서 직접 호출과 `batch_call` 단계 실패 판정이 모두 맞습니다.

`batch_call`은 현재 세션에 노출된 도구만 실행합니다.
Exposed Tools에서 꺼진 도구는 세션 목록에 없어 묶음 호출로 우회할 수 없습니다.

`MCP Log`의 프로젝트는 호출마다 정해집니다.
단독 호출은 인자의 `targetProjectPath`, `rootFolder`, `projectPath`를 먼저 보고, 없으면 `IJ_MCP_SERVER_PROJECT_PATH` 헤더를 봅니다.
`batch_call` 단계 로그는 부모 호출의 프로젝트에 남습니다.
프로젝트를 정할 수 없는 호출은 모든 프로젝트 tool window에 표시됩니다.
그 호출은 한 프로젝트의 `Clear`로 지워지지 않습니다.

<!-- h:fab11e -->
## 작업 경계

- 안전 경계는 제한된 Windows 계정입니다.
  실제 사용에서는 Rider와 MCP 서버를 모두 제한 계정으로 실행합니다.
  사람 계정으로 실행한 Rider에서는 제한 계정의 ACL이 파일 수정을 막지 못합니다.
- Rider 설정과 플러그인은 Windows 계정마다 따로입니다.
  계정을 바꾸면 플러그인 설치와 MCP Server 활성화를 그 프로필에서 다시 해야 합니다.
- **brave mode**는 꺼 두는 것을 권장합니다.
  그래야 터미널 명령과 실행 구성이 실행되기 전에 확인 대화상자가 나타납니다.
- 중계 프록시는 모든 네트워크 인터페이스에서 열리지만 토큰 인증을 요구합니다.
  토큰은 시작마다 회전하고 상태 파일로만 전달되므로, 상태 파일을 읽을 수 있는 쪽만 Rider 계정 권한으로 MCP 도구를 호출할 수 있습니다.
  토큰 값을 로그, 문서, 채팅에 남기지 않습니다.
  그래도 신뢰할 수 있는 네트워크 안에서만 열고 방화벽으로 닿는 범위를 제한합니다.
- Relay 포트와 내부 MCP 엔드포인트를 하드코딩하지 않습니다.
  실제 값은 인스턴스 상태 파일과 Rider에서 가져옵니다.
- 내부 API는 Rider 버전이 바뀌면 깨질 수 있습니다.
  특히 `McpServerConnectionAddressProvider` 리플렉션, `LineBookmarkProvider` 리플렉션, `loadBuildEvent`와 `prepareSerializers`, 빌드 이벤트 저장소의 `events.bin` 형식을 확인합니다.
  `SolutionConfigurationManager`와 `batch_call`이 세션 도구 목록을 읽는 `McpCallInfo`·세션 핸들러 리플렉션도 함께 확인합니다.
- 도구 사용법, 호출 예시, 인자 설명의 원본은 MCP `tools/list`가 주는 도구 설명과 `inputSchema`입니다.
  동작을 바꾸면 코드 안의 `@McpDescription`을 고칩니다.
  README에는 도구 이름과 목적만 적고, 이름이나 목적이 바뀔 때만 함께 고칩니다.
  도구 사용법을 문서에 복사하지 않습니다.
- 빌드할 때마다 플러그인 버전을 올립니다.
  버전은 `build.gradle.kts`의 `version`을 바꿉니다.
  README ko/en에 적힌 현재 버전도 같은 변경에서 함께 맞춥니다.
  소스의 `plugin.xml`에 적힌 버전은 빌드 결과물에서 Gradle 버전으로 덮어써집니다.
  그래서 소스 `plugin.xml` 버전만 보고 설치 버전을 판단하지 않습니다.
- 재귀 삭제 전에는 대상 경로를 먼저 목록으로 확인합니다.
  작업은 git으로 추적되는 상태에서 합니다.

<!-- h:83a0c9 -->
## 빌드와 설치

빌드·설치·실행 확인 절차의 원본은 [검증 절차](GenDocs/Agent/verification.ko.md)입니다.
여기에 절차를 복사하지 않습니다.

클라이언트는 `dotnet build client\RiderMcpClient.csproj -c Release`로 빌드합니다.
라이브 확인은 상태 파일과 호스트를 준 `list-tools`로 하며, 제한 시간은 요청마다
기본 300초이고 `--timeout-seconds`로 바꿉니다.
클라이언트 빌드와 `list-tools` 성공은 플러그인 설치나 새 버전 반영의 증거가 아닙니다.

<!-- h:a191ce -->
## 검증 체크리스트

자세한 항목은 [검증 체크리스트](GenDocs/Agent/verification-checklist.ko.md)를 따릅니다.
빌드·설치·실행 절차는 [GenDocs/Agent/verification.ko.md](GenDocs/Agent/verification.ko.md)를 따릅니다.
문제 해결은 [GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md](GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md)를 따릅니다.

<!-- h:5cd2a0 -->
## 알려진 낡은 것과 주의

- `rootFolder`는 내장 도구가 프로젝트를 고르는 인자입니다.
  값은 상태 파일의 `project=` 줄 중 하나와 맞아야 합니다.
  이 플러그인의 도구는 같은 목적으로 `targetProjectPath`를 씁니다.
- `tools/wait_build_notify.py`는 `.build-notify.json` 파일이 갱신되기를 기다립니다.
  그러나 현재 `NotifyWriter`는 그 파일을 쓰지 않고 진단 저장소에만 넣습니다.
  파일을 쓰는 옛 코드는 호출되지 않는 상태로 남아 있습니다.
  그래서 이 스크립트만으로 빌드 완료를 기다리면 안 됩니다.
  빌드 진단은 `get_build_diagnostics` 도구로 확인합니다.
- `get_build_diagnostics`에서 프로젝트 인자를 생략하면 가장 최근 빌드 기록이 옵니다.
  플러그인 시작은 진단 기록을 남기지 않으므로, 빌드 전에는 빈 객체가 옵니다.
  지정한 프로젝트의 기록이 없거나 이름이 모호하면 오류 응답이 옵니다.
- 이 플러그인 도구의 실패는 모두 오류 응답입니다.
  편집 도구, `get_build_diagnostics`, `batch_call` 자체의 검증 실패가 여기에 해당합니다.
  그래서 `batch_call` 단계 실패 판정이 그대로 맞습니다.
- `McpProxy.kt`의 `StartMcpProxyAction`과 `StopMcpProxyAction`은 `plugin.xml`에 등록되어 있지 않습니다.
  `plugin.xml`에는 `<actions>` 항목 자체가 없어 메뉴에서 실행할 수 없습니다.
  실제 시작과 정지는 MCP Bridge tool window의 버튼, `proxy_start`와 `proxy_stop` 도구, 시작·정지 신호 파일로 합니다.
  두 액션 클래스는 현재 호출되지 않는 코드입니다.
- 소스의 `plugin.xml` 버전은 `build.gradle.kts` 버전과 다를 수 있습니다.
  설치 버전 판단은 빌드 결과물 안의 `plugin.xml`로 합니다.
- `proxy_stop()`은 에이전트 자신의 MCP 연결을 끊습니다.
  다시 시작하려면 시작 신호 파일을 씁니다.
- `projectPath`라는 이름은 MCP 프레임워크가 라우팅용으로 예약한 이름입니다.
  프로젝트를 이미 아는 세션에서는 프레임워크가 그 이름을 서빙되는 도구 스키마에서 지웁니다.
  그래서 이 플러그인의 프로젝트 선택 인자는 스키마에 보이는 `targetProjectPath`이고, 옛 `projectPath`는 별칭으로만 받습니다.
- 릴레이를 거친 `batch_call` 자체도 단독 호출 `[tool]` 줄로 남습니다.
  그 줄의 프로젝트는 첫 단계 인자로 추정될 수 있고, `[batch]` 단계 줄은 부모 호출 프로젝트에 남습니다.
  두 프로젝트가 다르면 같은 묶음의 로그가 갈라져 보일 수 있습니다.
- Rider UI 용어는 한국어 문서에서도 tool window처럼 영어로 씁니다.

<!-- h:067edc -->
## 미결

- 옛 태그 `v0.1.9`와 `v0.2.10` 및 옛 릴리스 정리는 사용자가 아직 결정하지 않았습니다.
  두 태그는 히스토리 스쿼시 전의 옛 커밋을 가리키고, 원격에는 `v0.2.10`이 있습니다.
  결정 전에는 태그나 릴리스를 지우지 않습니다.
- `StartMcpProxyAction`과 `StopMcpProxyAction` 삭제 여부는 사용자가 아직 결정하지 않았습니다.
