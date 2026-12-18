<!-- h:7adf52 -->
# Rider MCP Bridge

[English](README.md)

> 이 프로젝트는 100% AI가 만들었습니다.

> 대상: 사용자용 문서입니다.

이 플러그인은 유용한 MCP 도구를 추가로 등록하는 Rider 플러그인입니다.
그 도구들은 JetBrains Rider의 내장 **MCP Server** 플러그인(`com.intellij.mcpServer`)이 제공하지 않는 것들입니다.
마켓플레이스의 **MCP Server Extension**(`com.github.tropin.rider-mcp`)도 제공하지 않습니다.
다른 컴퓨터의 MCP 클라이언트가 Rider에 닿을 수 있도록 중계 프록시도 더했습니다.
현재 플러그인 버전은 1.0.4입니다.
2026-12-18 라이브 확인에서 도구 166개가 조회됐고, `batch_call`이 동작했습니다.
버전의 원본은 `build.gradle.kts`의 `version`입니다.

<!-- h:70ccd1 -->
## 전체 그림

아래 그림 하나로 연결과 호출 흐름을 먼저 파악할 수 있습니다.
세부 절차는 아래 도구 층, 연결, 기능, 사용법 절에 있습니다.

```mermaid
flowchart LR
    Agent["MCP 클라이언트<br/>(에이전트)"]
    subgraph Instance["Rider 인스턴스 하나"]
        Relay["rider-mcp-bridge<br/>중계 프록시"]
        Builtin["Rider 내장 MCP Server<br/>기본 도구"]
        Plugin["이 플러그인 도구<br/>빌드 진단·편집·구성"]
        Batch["batch_call<br/>노출된 도구를 순서대로 실행"]
        Log["MCP Log<br/>프로젝트별 tool window"]
    end
    Project["열린 프로젝트"]
    Agent -->|"인스턴스별 중계 포트"| Relay
    Relay --> Builtin
    Relay --> Plugin
    Relay --> Batch
    Batch -->|"단계마다 호출"| Builtin
    Batch -->|"단계마다 호출"| Plugin
    Builtin --> Project
    Plugin --> Project
    Relay -.->|"단독 호출 기록"| Log
    Batch -.->|"단계 호출 기록"| Log
```

한눈 요약은 다음과 같습니다.

- 중계 프록시는 Rider 인스턴스마다 하나이며, 실제 포트는 그 인스턴스의 상태 파일에서 확인합니다.
- 프로젝트는 포트로 구분되지 않으므로, 내장 도구는 `rootFolder`나 헤더로, 이 플러그인 도구는 `targetProjectPath`로 대상을 고릅니다.
- `batch_call`은 세션에 노출된 도구만 순서대로 실행합니다.
- `MCP Log`는 프로젝트별로 분리되어 단독 호출과 `batch_call` 단계를 그 프로젝트의 tool window에 보여줍니다.
- 도구 실행 권한은 Rider를 실행한 Windows 계정을 따릅니다.
- 프로젝트 루트에 `linked-solutions.txt`가 있으면, 그 프로젝트를 열 때 목록에 적힌 다른 솔루션을 각각 별도 창으로 함께 엽니다. 폴더를 붙이는 것이 아니라 솔루션 자체를 여는 것입니다.

<!-- h:e6740f -->
## 도구 층

세 플러그인을 사용하는 것을 전제합니다.

1. 내장 MCP Server (`com.intellij.mcpServer`) — 서버 자체와 기본 도구
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider 전용 `rider_*` 도구
3. rider-mcp-bridge (이 플러그인) — 중계 프록시와 추가 도구

내장 도구가 지원하지 않는 기능은 내부 API를 사용하는 플러그인으로 구현합니다.
이 플러그인은 1, 2번으로 만족되지 않는 개인적인 필요에 따라 기능을 구현하였습니다.

<!-- h:d13662 -->
## 연결

Rider MCP 도구는 Rider 자체가 실행되는 계정의 권한으로 실행됩니다.
이 PC의 연결 구성은 [로컬 연결 기록](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/Agent/local-connection-log.ko.md)을 봅니다.

<!-- h:a2dc9e -->
## 클라이언트

`client/`에는 릴레이를 호출하는 에이전트 클라이언트 `RiderMcpClient`가 있습니다.
`net10.0`이라 플랫폼에 묶이지 않으며, 플러그인과 따로 빌드합니다.
빌드에는 `net10.0`을 대상으로 할 수 있는 .NET SDK(10 이상)가 필요합니다.
클라이언트를 빌드해도 플러그인이 설치되는 것은 아닙니다.

```cmd
dotnet build client\RiderMcpClient.csproj -c Release
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <상태 파일> --host <호스트> --project <프로젝트 경로> list-tools
```

- 상태 파일(`rider-mcp-bridge-<instance>.txt`)에서 릴레이 포트와 열린 프로젝트 목록, 인증 토큰을 읽습니다.
  토큰은 `Authorization: Bearer <token>` 헤더로 보내며, 화면이나 로그에 출력하지 않습니다.
  `--project`가 상태 파일의 `project=` 줄에 없으면 호출 전에 오류로 멈춥니다.
  포트를 하드코딩하지 않고 상태 파일의 실제 값을 씁니다.
  `port=stopped`이면 중계가 꺼진 상태이므로 연결을 시도하지 않습니다.
- 호스트는 `--host`나 환경 변수 `RIDER_MCP_HOST`로 줍니다.
  같은 PC에서는 `127.0.0.1`, 다른 기기에서는 Rider가 있는 기기의 실제 호스트 이름입니다.
  상태 파일 대신 `--port <n>`이나 `--endpoint <url>`로 릴레이를 직접 지정할 수도 있습니다.
  그 경우 토큰은 환경 변수 `RIDER_MCP_TOKEN`에서 읽습니다.
  명령줄 인자로는 토큰을 받지 않습니다.
  명령줄은 로그와 셸 기록에 남기 때문입니다.
- 제한 시간은 요청마다 기본 300초이며 `--timeout-seconds <초>`로 바꿉니다.
- 릴레이는 토큰 인증을 요구합니다.
  토큰은 릴레이를 시작할 때마다 새로 만들어 상태 파일의 `token=` 줄에 적고, 중지하면 그 줄을 뺍니다.
  헤더가 없거나 토큰이 다르면 릴레이는 `401`로 거부하고 내부로 전달하지 않습니다.
  그래서 클라이언트는 실행할 때마다 상태 파일을 다시 읽어야 합니다.
  그래도 포트 자체는 신뢰할 수 있는 네트워크 안에서만 닿게 합니다.

```cmd
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <상태 파일> --host <호스트> --project <프로젝트 경로> call-tool --name <도구> --arguments-file <인자.json>
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <상태 파일> --host <호스트> --project <프로젝트 경로> batch-call --calls-file <호출.json>
```

`batch-call`은 `batch_call` 도구를 호출합니다.
호출 파일은 호출 배열이거나 `batch_call` 인자 객체입니다.
`--project` 값은 인자에 `targetProjectPath`가 없을 때 그 값으로 채워집니다.
프로젝트가 여러 개 열려 있으면 내장 도구는 인자의 `rootFolder`도 함께 요구할 수 있습니다.
도구별 인자의 원본은 `list-tools`가 주는 도구 설명과 `inputSchema`입니다.

새 클론 빌드는 2026-12-18에 로컬 저장소를 임시 폴더로 새로 클론해 확인했습니다.
클론 직후에는 `bin`, `obj`, 실행 파일이 없었고,
위 클라이언트 빌드가 성공해 실행 파일이 문서에 적힌 경로에 생겼습니다.
그 실행 파일의 `list-tools`는 상태 파일과 같은 PC 호스트로 도구 166개를 반환했고,
빌드 뒤 클론의 git 작업 트리는 깨끗했습니다.
이 확인은 플러그인 설치나 새 버전 반영의 증거가 아닙니다.

<!-- h:680688 -->
## 기능

도구 사용법, 호출 예시, 인자 설명의 원본은 MCP `tools/list`가 주는 도구 설명과 `inputSchema`입니다.
이 문서에는 도구 이름과 목적만 적습니다.

| 도구                                          | 하는 일                                                |
|-----------------------------------------------|--------------------------------------------------------|
| `get_build_diagnostics`                       | 프로젝트별 최신 빌드 진단을 반환합니다.                |
| `open_at_line`                                | 파일을 열고 지정한 위치로 캐럿을 옮깁니다.             |
| `bookmark_add`                                | 이름 있는 목록에 줄 북마크를 추가합니다.               |
| `bookmark_remove`                             | 북마크를 제거합니다.                                   |
| `bookmark_update`                             | 북마크의 설명이나 위치를 바꿉니다.                     |
| `bookmark_list`                               | 북마크 목록과 그 북마크를 나열합니다.                  |
| `bookmark_list_remove`                        | 북마크 목록 전체를 제거합니다.                         |
| `breakpoint_add`                              | 줄 브레이크포인트를 추가합니다.                        |
| `breakpoint_remove`                           | 줄 브레이크포인트를 제거합니다.                        |
| `breakpoint_list`                             | 브레이크포인트를 나열합니다.                           |
| `breakpoint_set_enabled`                      | 브레이크포인트를 활성화하거나 비활성화합니다.          |
| `list_solution_configurations`                | 솔루션 구성과 현재 활성 쌍을 나열합니다.               |
| `set_solution_configuration`                  | 활성 솔루션 구성을 교체합니다.                         |
| `list_run_configurations`                     | 실행 구성과 현재 선택을 나열합니다.                    |
| `select_run_configuration`                    | 실행하지 않고 선택된 실행 구성을 교체합니다.           |
| `batch_call`                                  | 여러 MCP 도구 호출을 순서대로 한 번에 실행합니다.      |
| `proxy_start` / `proxy_stop` / `proxy_status` | 중계 프록시를 시작하거나 중지하거나 상태를 보고합니다. |

내장 `build_solution_start`에는 구성 인자가 없습니다.
특정 구성으로 빌드하려면 빌드 전에 활성 구성을 먼저 교체해야 하며, 그래서 솔루션 구성 도구를 만들었습니다.
이 플러그인 도구의 실패는 오류 응답으로 반환됩니다.
그래서 `batch_call` 단계 실패 판정도 그대로 맞습니다.

실행 과정은 **MCP Bridge** 플러그인의 tool window에서 분리된 `MCP Log` 탭에 표시됩니다.
단독 호출과 `batch_call` 단계가 프로젝트별로 분리되어 보입니다.
릴레이를 거치지 않고 내부 MCP 포트에 직접 접속한 호출은 남지 않습니다.

아래는 실제 `batch_call`이 남긴 MCP Log 탭입니다.

![MCP Bridge tool window의 MCP Log 탭](GenDocs/images/mcp-log.png)

<!-- h:d46381 -->
## 사용법

1. 플러그인을 빌드합니다: `gradle buildPlugin`.
   이 저장소에는 Gradle wrapper가 없으므로 `gradle` 명령이 PATH에 있어야 합니다.
   빌드에는 JDK 25가 필요합니다.
   2026-12-18 확인에서 이 PC는 Gradle 9.2.1과 Temurin JDK 25.0.5를 썼습니다.
   `gradle.properties`의 `riderHome`이 비어 있으면 `platformVersion`의 Rider를 내려받아 빌드합니다.
   내부 API 클래스를 찾지 못할 때만 로컬 Rider 설치 폴더를 `riderHome`에 설정합니다.
2. Rider MCP 도구가 그 계정의 ACL 경계 안에 머물도록, 제한된 Windows 계정으로 Rider를 시작합니다.
3. Rider에서 *Settings | Plugins | Install Plugin from Disk*로 `build/distributions/rider-mcp-bridge-<version>.zip`을 설치합니다.
   그 뒤 Rider를 재시작합니다.
4. *Settings | AI | MCP Server*에서 Rider의 MCP Server를 활성화합니다.
   **brave mode**는 꺼 두는 것을 권장합니다.
   그래야 터미널 명령과 실행 구성이 실행되기 전에 확인 대화상자가 나타납니다.
5. 프로젝트를 엽니다.
   플러그인은 프로젝트가 열려야만 활성화됩니다.
6. 중계를 수동으로 시작하려면 Rider 아래쪽의 **MCP Bridge** tool window를 엽니다.
   숨겨져 있으면 *View | Tool Windows | MCP Bridge*에서 엽니다.

**Signal folder**는 플러그인이 1초마다 신호 파일을 감시하는 폴더입니다.
입력하면 즉시 적용됩니다.
비어 있거나 `auto`이면 열려 있는 프로젝트 폴더를 쓰고, 경로를 넣으면 그 폴더를 사용합니다.
쓰기 권한이 있는 폴더를 설정하십시오.

**Relay port** 필드는 비어 있으면 자동으로 할당됩니다.
Rider 내부 MCP 포트를 넣는 칸은 없습니다.
Start 버튼을 누르면 상태 파일의 `port=`에 할당된 포트가 적힙니다.
Stop 버튼을 누르면 포트가 닫히고 상태 파일은 `port=stopped`로 남습니다.
상태 파일은 Rider가 종료되면 삭제됩니다.

<!-- h:022370 -->
### 신호 파일

Rider MCP Server는 localhost에서만 접근할 수 있습니다.
중계 프록시는 외부 MCP 요청을 Rider의 로컬 엔드포인트로 전달합니다.
중계 프록시는 모든 네트워크 인터페이스에서 열리지만 토큰 인증을 요구합니다.
시작할 때마다 새 토큰을 만들어 상태 파일의 `token=` 줄에 적습니다.
클라이언트는 그 값을 `Authorization: Bearer <token>` 헤더로 보냅니다.
헤더가 없거나 토큰이 다르면 `401`로 거부하고 내부 MCP Server로 전달하지 않습니다.
토큰은 상태 파일로만 전달하고 로그에 남기지 않으므로, 상태 파일을 읽을 수 있는 쪽만 접속할 수 있습니다.
상태 파일은 Rider를 실행한 계정의 폴더에 놓입니다.
그래도 신뢰할 수 있는 네트워크 안에서만 열고 방화벽으로 닿는 범위를 제한하십시오.
Rider가 localhost가 아닌 값을 거부하므로 요청의 Host는 전달하지 않습니다.
Origin과 Referer는 대상 엔드포인트 기준으로 다시 씁니다.
연결 단위 헤더인 Expect와 Upgrade는 전달하지 않습니다.

Rider의 내장 MCP 엔드포인트 주소는 복사한 설정에서 확인할 수 있습니다.
그 설정은 Rider의 *Settings | AI | MCP Server*의 **Copy HTTP Stream Config** 버튼으로 복사합니다.

중계 프록시는 자신의 포트로 들어온 요청마다 Rider의 MCP Server 플러그인에 현재 엔드포인트를 묻습니다.
그 뒤 요청을 전달합니다.

에이전트는 파일 쓰기 수단(이 PC 구성에서는 WindowsMcpCs가 제공하는 Windows-MCP 서버)으로 신호 파일을 만들고, 상태 파일에서 포트를 확인해 연결할 수 있습니다.

`<instance> = <windows-account>-<profile hash>` (프로필 해시는 8자)

- `rider-mcp-bridge-<instance>-start.signal`
  이 신호 파일이 나타나면 해당하는 인스턴스는 자동 빈 포트에서 프록시를 시작합니다.
  상태 파일에 포트를 적고, 신호 파일을 지웁니다.

- `rider-mcp-bridge-<instance>-stop.signal`
  이 신호 파일이 나타나면 해당하는 인스턴스는 신호 파일을 지우고 프록시를 중단합니다.
  상태 파일은 `port=stopped`로 남습니다.

- `rider-mcp-bridge-<instance>.txt`
  상태 파일입니다.
  Rider 종료 시 삭제됩니다.

   ```
   port=<number, or stopped>
   token=<auth token, only while running>
   instance=<instance identifier>
   account=<windows account Rider runs under>
   pid=<Rider process ID>
   target=<relay target endpoint, or unknown>
   config=<Rider profile folder>
   startSignal=<start signal file name>
   stopSignal=<stop signal file name>
   project=<base path of an open project>
   project=<another open project>
   ```

에이전트는 이것으로 어떤 인스턴스가 존재하는지, 프록시가 몇 번 포트에서 도는지 알아냅니다.
`pid=`가 살아 있지 않다면 Rider 강제 종료로 유효하지 않은 파일이 남은 것입니다.

<!-- h:fcbee5 -->
### 에이전트

엔드포인트 하나가 열려 있는 모든 프로젝트를 담당하며 프로젝트는 포트로 구분되지 않습니다.
내장 도구는 `rootFolder` 인자나 `IJ_MCP_SERVER_PROJECT_PATH` 헤더로 프로젝트를 고릅니다.
이 플러그인의 도구는 `targetProjectPath` 인자로 프로젝트를 고릅니다.
프로젝트가 여러 개 열려 있으면 라우팅용 `rootFolder`(또는 헤더)와 선택용 `targetProjectPath`를 둘 다 줘야 합니다.
옛 `projectPath` 인자도 별칭으로 받지만, 그 이름은 MCP 프레임워크가 라우팅용으로 예약해 프로젝트를 이미 아는 세션에서는 도구 스키마에서 지워질 수 있습니다.
그래서 스키마에 보이는 `targetProjectPath`를 씁니다.

에이전트 절차

1. 프로젝트의 루트 폴더(또는 설정된 신호 폴더)의 `rider-mcp-bridge-*.txt` 목록에서 원하는 인스턴스를 고릅니다.
   신호 폴더가 `auto`이면 상태 파일은 열려 있는 각 프로젝트 폴더에 생깁니다.
   파일에 적힌 `account=`, `pid=`, `project=` 정보를 고려합니다.

2. 그 인스턴스의 시작 신호 파일을 만듭니다(이름은 상태 파일의 `startSignal=` 줄에 있습니다).
   파일 쓰기 수단(이 PC 구성에서는 WindowsMcpCs 서버)으로 만듭니다.
   그 서버가 실행되는 계정에 해당 폴더 쓰기 권한이 필요합니다.

3. 약 2초 기다립니다(감시자는 1초마다 폴링합니다).
   같은 상태 파일을 다시 읽어 `port=`가 숫자가 됐는지 확인합니다.
   `instance=`/`account=`/`pid=` 줄이 지정한 인스턴스와 맞는지도 확인합니다.
   아직 `stopped`면 기다렸다가 다시 시도합니다.
4. MCP 클라이언트를 `http://<host>:<port>/stream`에 연결합니다(주의: `/stream`이며 `/mcp`가 아닙니다).
   인증 헤더는 `Authorization: Bearer <token>` 형식이며, 값은 상태 파일의 `token=` 줄에서 가져옵니다.
   프로젝트 헤더는 `IJ_MCP_SERVER_PROJECT_PATH: <project base path>` 형식이며, 값은 `project=` 줄에서 가져옵니다.

5. 중지하려면 그 인스턴스의 중지 신호 파일을 만들고, 약 2초 기다린 뒤, 상태 파일이 `port=stopped`가 됐는지 확인합니다.

<!-- h:6cea36 -->
### Rider 인스턴스

각 인스턴스는 자기 인스턴스 이름이 붙은 신호를 소비합니다.
식별자 없는 옛 신호 이름도 호환을 위해 소비합니다.
옛 신호는 내용에 `instance=<id>` 줄이 있으면 그 인스턴스만 가져가고, 없으면 먼저 가져간 인스턴스가 소비합니다.
새 작업에서는 식별자 있는 신호 이름을 씁니다.
상태 파일은 논리적으로 인스턴스당 하나입니다.
신호 폴더가 `auto`이면 같은 파일명·같은 내용의 사본이 열린 프로젝트 폴더마다 놓이고, 폴더를 지정하면 그 폴더에만 놓입니다.
프로젝트별 상태가 아니며, 전체 프로젝트 목록은 `project=` 줄에 들어갑니다.
인스턴스끼리는 서로의 상태 파일을 덮어쓰지 않습니다.
각 인스턴스의 중계는 요청 시점에 그 Rider에서 읽은 자기 Rider의 MCP 엔드포인트로 전달합니다.
그 엔드포인트를 읽을 수 없으면 중계는 다른 인스턴스의 것일 수 있는 포트를 추측하는 대신 `502`를 반환합니다.

**MCP Bridge** 플러그인의 tool window에서 그 인스턴스의 식별자, 계정, pid를 확인할 수 있습니다.
신호·상태 파일 이름과 감시 폴더, 중계 대상도 그곳에 표시됩니다.

<!-- h:800891 -->
### 도구 호출 주의

도구 사용법, 호출 예시, 인자 설명은 MCP `tools/list`의 도구 설명과 `inputSchema`를 봅니다.
빌드를 시작한 뒤에는 실제 컴파일러 오류를 얻기 위해 빌드 진단을 확인합니다.
`proxy_start`, `proxy_stop`, `proxy_status`는 이미 연결돼 있을 때만 동작합니다.
처음 연결용이 아니라 재시작과 상태 확인용입니다.
`proxy_stop`은 에이전트 자신의 MCP 연결을 끊습니다.
다시 시작하려면 시작 신호 파일을 씁니다.

<!-- h:741a1b -->
## 문서

- 에이전트용 구조와 작업 경계: [AGENTS.ko.md](AGENTS.ko.md)
- 에이전트용 빌드·설치·실행 검증 절차: [GenDocs/Agent/verification.ko.md](GenDocs/Agent/verification.ko.md)
- 에이전트용 검증 체크리스트: [GenDocs/Agent/verification-checklist.ko.md](GenDocs/Agent/verification-checklist.ko.md)
- 에이전트용 문제 해결: [GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md](GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md)
