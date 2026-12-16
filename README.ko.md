# Rider MCP Bridge

[English](README.md)

> 이 프로젝트는 100% AI가 만들었습니다.

> 대상: 사용자용 문서입니다.

이 플러그인은 유용한 MCP 도구를 추가로 등록하는 Rider 플러그인입니다.
그 도구들은 JetBrains Rider의 내장 **MCP Server** 플러그인(`com.intellij.mcpServer`)이 제공하지 않는 것들입니다.
마켓플레이스의 **MCP Server Extension**(`com.github.tropin.rider-mcp`)도 제공하지 않습니다.
다른 컴퓨터의 MCP 클라이언트가 Rider에 닿을 수 있도록 중계 프록시도 더했습니다.
현재 플러그인 버전은 0.3.9입니다.
버전의 원본은 `build.gradle.kts`의 `version`입니다.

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
- 프로젝트는 포트로 구분되지 않으므로, 내장 도구는 `rootFolder`나 헤더로, 이 플러그인 도구는 `projectPath`로 대상을 고릅니다.
- `batch_call`은 세션에 노출된 도구만 순서대로 실행하고, 기본은 첫 실패에서 멈춥니다.
- `MCP Log`는 프로젝트별로 분리되어 단독 호출과 `batch_call` 단계를 그 프로젝트의 tool window에 보여줍니다.
- 도구 실행 권한은 Rider를 실행한 Windows 계정을 따릅니다.

## 도구 층

세 플러그인을 사용하는 것을 전제합니다.

1. 내장 MCP Server (`com.intellij.mcpServer`) — 서버 자체와 기본 도구
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider 전용 `rider_*` 도구
3. rider-mcp-bridge (이 플러그인) — 중계 프록시와 추가 도구

내장 도구가 지원하지 않는 특정 기능은 내부 API를 사용하는 플러그인 형태로 접근해 구현해야 합니다.
2번은 아마도 그런 이유에서 누군가 만든 플러그인입니다.
3번은 1, 2번으로 만족되지 않는 개인적인 필요에 따라 기능을 구현하였습니다.

## 연결

Rider MCP 도구는 Rider 자체가 실행되는 계정의 권한으로 실행됩니다.
이 PC의 연결 구성은 [로컬 연결 기록](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/local-connection-log.ko.md)을 봅니다.

## 기능

| 도구                                                                                         | 하는 일                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
|----------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `get_build_diagnostics(projectPath?)`                                                        | 프로젝트별 최신 빌드 결과를 JSON으로 반환.<br>포함 항목은 상태, 종류, 작업, 로그 파일, 이벤트(메시지, 코드, 파일, 줄, 열), 출력.<br>`projectPath`를 생략하면 가장 최근 진단                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `open_at_line(filePath, line, column?, projectPath?)`                                        | 파일을 열고 캐럿을 1부터 시작하는 줄/열 위치로 옮김.<br>`column`을 생략하면 1열                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `bookmark_add(listName, filePath, line, description?, projectPath?)`                         | 이름 있는 북마크 목록에 줄 북마크를 추가하고, 목록이 없으면 만듦.<br>Rider의 Bookmarks tool window에 보임                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `bookmark_remove(listName?, filePath, line, projectPath?)`                                   | 북마크를 제거함. `listName`이 비어 있으면 모든 목록을 검색함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `bookmark_update(listName, filePath, line, description?, newLine?, projectPath?)`            | 북마크의 설명을 바꾸고, 필요하면 `newLine`으로 옮김(생략 또는 0 = 유지).<br>`description`을 생략하면 설명이 비워짐                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `bookmark_list(listName?, projectPath?)`                                                     | 북마크 목록과 그 북마크(파일, 줄, 설명)를 나열함. `listName`이 비어 있으면 전부 나열함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `bookmark_list_remove(listName, projectPath?)`                                               | 북마크를 포함해 북마크 목록 전체를 제거함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `breakpoint_add(filePath, line, projectPath?)`                                               | 그 위치에 놓을 수 있는 브레이크포인트 종류를 골라 줄 브레이크포인트를 추가함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `breakpoint_remove(filePath, line, projectPath?)`                                            | 그 위치의 줄 브레이크포인트를 제거함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `breakpoint_list(projectPath?)`                                                              | 파일, 줄, 활성화 상태, 종류와 함께 브레이크포인트를 나열함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| `breakpoint_set_enabled(filePath, line, enabled, projectPath?)`                              | 제거하지 않고 브레이크포인트를 활성화/비활성화함                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `list_solution_configurations(projectPath?)`                                                 | 솔루션 구성과 타깃 플랫폼 목록, 현재 활성 쌍을 JSON으로 반환.<br>반환 항목은 `project`, `active`(`configuration`, `platform`), `available` 목록                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `set_solution_configuration(configuration, platform?, projectPath?)`                         | 활성 솔루션 구성 드롭다운을 지정한 구성으로 교체하고, 교체 뒤 활성 쌍을 JSON으로 반환.<br>구성과 플랫폼 이름은 대소문자를 가리지 않음.<br>`platform`을 생략하면 해당 구성의 플랫폼이 하나뿐일 때 그 플랫폼을 쓰고, 여럿이면 현재 플랫폼을 유지함.<br>없는 쌍이나 모호한 플랫폼이면 아무것도 바꾸지 않고 사용 가능한 목록을 오류로 반환                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `list_run_configurations(projectPath?)`                                                      | 실행 구성 목록과 현재 선택된 구성을 JSON으로 반환.<br>반환 항목은 `project`, `selected`, `available` 목록이며, 목록 항목은 `name`, `type`, `selected`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `select_run_configuration(name, projectPath?)`                                               | 실행하지 않고 툴바 드롭다운의 선택된 실행 구성을 지정한 이름으로 교체하고, 교체 뒤 선택 상태를 JSON으로 반환.<br>이름은 대소문자를 가리지 않음.<br>없는 이름이나 모호한 이름이면 아무것도 바꾸지 않고 사용 가능한 목록을 오류로 반환                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `batch_call(calls, stopOnError?, timeoutSeconds?, maxTextCharsPerCall?, maxTotalTextChars?)` | 여러 MCP 도구 호출을 순서대로 한 번에 실행하고 결과 묶음을 JSON으로 반환.<br>`calls`는 `[{"tool":"이름","arguments":{...}}]` 형태의 JSON 배열 문자열이며, 이 세션에 노출된 도구(내장·확장·이 플러그인)만 부를 수 있음.<br>도구 이름은 짧은 이름이나 전체 이름(fully qualified name)을 쓸 수 있고, 짧은 이름이 모호하면 오류로 반환함.<br>Exposed Tools에서 꺼진 도구는 세션 목록에 없어 묶음 호출로도 실행할 수 없음.<br>기본은 실패한 단계에서 중단하고 이후 호출을 실행하지 않으며, 계속 실행은 `stopOnError=false`를 명시했을 때만 함.<br>단계마다 `expect` 조건(`contains`, `notContains`, `jsonField`와 선택적인 `equals`)을 붙일 수 있고 불일치는 그 단계의 실패로 취급함.<br>결과에는 `stoppedAt`과 `notExecuted`가 포함됨.<br>`timeoutSeconds`를 주면 단계별이 아닌 묶음 전체에 시간 제한이 걸리고, 초과하면 실행 중인 단계를 취소하고 그 단계에서 새로 생긴 하위 프로세스(터미널 명령 등)를 종료한 뒤 결과를 반환함.<br>취소에 응하지 않는 인프로세스 작업은 `stillRunning=true`로 명시되고, 종료하지 못한 하위 프로세스는 `survivingProcesses`에 표시됨 |
| `proxy_start(port?)` / `proxy_stop()` / `proxy_status()`                                     | 중계 프록시를 시작/중지/보고함.<br>`proxy_start`는 `port=<번호>`를 반환하고, `port`를 생략하면 빈 포트를 자동 할당함.<br>`proxy_status`는 실행 여부와 포트, `instance`, `account`, `pid`, `target`을 반환함.<br>`proxy_stop`은 에이전트 자신의 MCP 연결도 끊음                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |

모든 줄 번호는 1부터 시작합니다.
`filePath`는 절대 경로이거나 프로젝트 루트 기준 상대 경로일 수 있습니다.
`projectPath`는 여러 프로젝트가 열려 있을 때 대상 프로젝트를 고릅니다.
이때 내장 MCP 라우팅용 `rootFolder`(또는 `IJ_MCP_SERVER_PROJECT_PATH` 헤더)도 함께 줘야 하며, 하나만 주면 프로젝트를 특정하라는 오류가 돌아옵니다.
맞추는 기준은 슬래시 방향/대소문자/끝 슬래시를 무시한 베이스 경로, 또는 프로젝트 이름입니다.

편집 도구와 솔루션·실행 구성 도구는 `projectPath`를 생략하면 열려 있는 프로젝트가 하나일 때만 그 프로젝트를 씁니다.
여러 프로젝트가 열려 있으면 추측하는 대신 열려 있는 프로젝트 목록을 오류로 반환합니다.
`get_build_diagnostics`는 예외로, 생략하면 프로젝트와 무관하게 가장 최근 진단을 반환합니다.
지정한 프로젝트의 진단이 없으면 `error` 항목이 있는 JSON을 반환합니다.

내장 `build_solution_start`에는 구성 인자가 없습니다.
특정 구성으로 빌드하려면 빌드 전에 `set_solution_configuration`으로 활성 구성을 먼저 교체합니다.
예를 들어 `set_solution_configuration("Debug Editor", "Win64")` 뒤에 빌드를 시작하면 그 구성으로 빌드됩니다.

묶음 호출은 배열 순서대로 하나씩 실행됩니다.
예를 들어 구성 교체와 빌드 시작을 한 번에 보내려면 다음과 같이 씁니다.

```json
[
  {"tool": "set_solution_configuration", "arguments": {"configuration": "Debug Editor", "platform": "Win64"}},
  {"tool": "build_solution_start", "arguments": {}}
]
```

단계의 `arguments`에 `projectPath`가 있으면 그 프로젝트를 그 단계의 프로젝트로 씁니다.
없으면 `batch_call` 요청의 `IJ_MCP_SERVER_PROJECT_PATH` 헤더로 정해진 프로젝트를 이어받습니다.
Exposed Tools에서 꺼진 도구는 세션에 노출된 도구 목록에 없습니다.
그래서 묶음 호출로도 그 도구를 실행할 수 없습니다.
짧은 도구 이름이 여러 도구와 맞으면 모호하다는 오류가 나고, 전체 이름을 써야 합니다.

실패한 단계에서 멈추는 것이 기본입니다.
어느 단계에서 멈췄는지는 결과의 `stoppedAt`, 실행되지 않은 단계는 `notExecuted`에 표시됩니다.
실패해도 계속 실행하려면 `stopOnError=false`를 명시합니다.
없는 구성을 `set_solution_configuration`에 주는 것처럼 도구가 오류를 반환한 단계도 실패로 표시됩니다.
단계별 예상 결과는 `expect`로 지정합니다.
예를 들어 `{"tool": "proxy_status", "arguments": {}, "expect": {"contains": "running"}}`처럼 쓰면, 결과에 `running`이 없을 때 그 단계가 실패한 것으로 취급합니다.
`jsonField`는 `a.b.0.c`처럼 점으로 이은 경로로 결과 JSON의 값을 찾습니다.
`equals`를 함께 주면 그 값과 같은지 비교하고, 생략하면 그 경로가 있는지만 확인합니다.
예를 들어 단계에 다음 `expect`를 붙입니다.

```json
{"jsonField": "active.configuration", "equals": "Debug Editor"}
```
솔루션·실행 구성 도구의 없는 이름 같은 오류는 오류 응답으로 돌아와 그 단계가 실패합니다.
일부 편집 도구와 `get_build_diagnostics`는 오류를 문자열이나 `error` JSON으로 반환합니다.
그런 단계는 `expect`의 `notContains` 등으로 실패를 직접 확인해야 합니다.
`batch_call` 자체는 중첩할 수 없습니다.

실행 과정은 **MCP Bridge** 플러그인의 tool window에서 포트 연결 탭과 분리된 `MCP Log` 탭에 크게 표시됩니다.
형식과 색감은 Windows-MCP 서버 콘솔 로그와 같습니다.
묶음은 magenta 경계선과 `[batch #번호]` 라벨로 감싸고, 단계 줄은 들여쓰며, 시각은 흐리게, 시작 `>>`는 cyan, 완료 `OK`는 green, 실패 `FAIL`은 red, 건너뜀 `WARN`은 yellow로 굵게 표시합니다.
인자는 `key="value"` 형태를 ` | `로 구분해 보여주고, 긴 값은 잘라서 표시합니다.
단독 호출도 같은 탭에 `[tool]` 라벨(cyan)로 남습니다.
릴레이를 거친 `batch_call` 자체도 `[tool]` 줄로 남고, 그 안의 단계는 `[batch #번호]` 줄로 남습니다.
릴레이 프록시가 `tools/call` 요청을 보고 기록하므로 Rider 내장 도구와 이 플러그인 도구가 모두 포함됩니다.
다만 내부 MCP 포트에 직접 접속한 호출은 프록시를 거치지 않아 남지 않습니다.
로그는 프로젝트별로 분리됩니다.
각 프로젝트의 tool window는 자기 프로젝트 호출만 보여줍니다.
프로젝트마다 최근 500줄만 메모리에 남고, 파일에는 쓰지 않습니다.
`Clear` 버튼은 그 프로젝트 로그만 지우고 다른 프로젝트 로그는 남깁니다.
단독 호출의 프로젝트는 인자의 `rootFolder`나 `projectPath`, 그다음 요청 헤더 순서로 정해집니다.
`batch_call` 단계 로그는 부모 호출의 프로젝트에 남습니다.
프로젝트를 정할 수 없는 호출은 모든 프로젝트 tool window에 표시됩니다.
그 호출은 한 프로젝트의 `Clear`로는 지워지지 않습니다.

아래는 실제 `batch_call`이 남긴 MCP Log 탭입니다.
단독 호출은 `[tool]` 줄로, 묶음 단계는 magenta 경계선 안의 `[batch #번호]` 줄로 보입니다.

![MCP Bridge tool window의 MCP Log 탭](GenDocs/images/mcp-log.png)

묶음 전체 시간 제한은 `timeoutSeconds`로 줍니다.
단계마다 따로 재는 제한이 아니라, 묶음이 시작된 뒤 지난 시간으로 판단합니다.
예를 들어 `batch_call(calls, timeoutSeconds=120)`이면 전체가 120초를 넘길 수 없습니다.
값은 유한한 수로 0보다 크고 86400 이하여야 하며, 소수도 쓸 수 있습니다.
생략하면 시간 제한 없이 기존처럼 실행됩니다.

텍스트 결과에는 기본 크기 제한이 없습니다.
`maxTextCharsPerCall`과 `maxTotalTextChars`를 주면 단계별·전체 텍스트를 그만큼으로 제한하고, 잘린 단계에는 `truncated=true`를 표시합니다.
제한에 걸린 `structuredContent`는 `structuredText`로 반환합니다.

제한을 넘기면 실행 중인 단계에 취소를 요청합니다.
터미널 명령처럼 하위 프로세스로 도는 작업은, 그 단계에서 새로 생긴 Rider 하위 프로세스를 실제로 종료한 뒤 결과를 반환합니다.
종료 확인까지 기다리므로 결과는 제한보다 몇 초 늦게 돌아올 수 있습니다.
죽인 프로세스는 그 단계 결과의 `killedProcesses`에 pid와 실행 파일 경로로 표시됩니다.
종료하지 못하고 살아남은 하위 프로세스는 `survivingProcesses`에 같은 형식으로 표시됩니다.
이후 단계는 `stopOnError=false`여도 실행되지 않고 `notExecuted`에 들어갑니다.
결과 전체에는 `timedOut=true`와 멈춘 단계 `stoppedAt`, 실제 경과 시간 `elapsedSeconds`가 표시됩니다.

취소에 응하지 않는 인프로세스 작업은 강제 종료할 수 없습니다.
그 경우 그 단계에 `cancelled=false`, `stillRunning=true`를 표시하고 결과를 반환하며, 작업은 뒤에서 계속 돌 수 있습니다.
하위 프로세스를 확인할 수 없었던 경우도 `stillRunningPossible=true`로 표시합니다.
Rider 프로세스 트리에서 스스로 분리한 프로세스는 찾을 수 없어 종료 대상에서 빠질 수 있습니다.
반대로 단계와 무관하게 그 사이 Rider가 새로 띄운 도우미 프로세스가 종료 후보에 들어갈 수도 있어, 죽인 목록을 결과에 그대로 남깁니다.

## 사용법

1. 플러그인을 빌드합니다: `gradle buildPlugin`.
   이 저장소에는 Gradle wrapper가 없으므로 `gradle` 명령이 PATH에 있어야 합니다.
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

### 신호 파일

Rider MCP Server는 localhost에서만 접근할 수 있습니다.
중계 프록시는 외부 MCP 요청을 Rider의 로컬 엔드포인트로 전달합니다.
Rider가 localhost가 아닌 값을 거부하므로 요청의 Host는 전달하지 않습니다.
Origin과 Referer는 대상 엔드포인트 기준으로 다시 씁니다.

Rider의 내장 MCP 엔드포인트 주소는 복사한 설정에서 확인할 수 있습니다.
그 설정은 Rider의 *Settings | AI | MCP Server*의 **Copy HTTP Stream Config** 버튼으로 복사합니다.

중계 프록시는 자신의 포트로 들어온 요청마다 Rider의 MCP Server 플러그인에 현재 엔드포인트를 묻습니다.
그 뒤 요청을 전달합니다.

에이전트는 Windows-MCP를 통해 신호 파일을 만들고, 상태 파일에서 포트를 확인해 연결할 수 있습니다.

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

### 에이전트

엔드포인트 하나가 열려 있는 모든 프로젝트를 담당하며 프로젝트는 포트로 구분되지 않습니다.
내장 도구는 요청마다 `IJ_MCP_SERVER_PROJECT_PATH` 헤더로 프로젝트를 고릅니다.
이 플러그인의 편집 도구는 `projectPath` 인자로 프로젝트를 고릅니다.

에이전트 절차

1. 프로젝트의 루트 폴더(또는 설정된 신호 폴더)의 `rider-mcp-bridge-*.txt` 목록에서 원하는 인스턴스를 고릅니다.
   신호 폴더가 `auto`이면 상태 파일은 열려 있는 각 프로젝트 폴더에 생깁니다.
   파일에 적힌 `account=`, `pid=`, `project=` 정보를 고려합니다.

2. 그 인스턴스의 시작 신호 파일을 만듭니다(이름은 상태 파일의 `startSignal=` 줄에 있습니다).
   Windows-MCP를 통해 만듭니다.
   Windows-MCP가 실행되는 계정에 해당 폴더 쓰기 권한이 필요합니다.

3. 약 2초 기다립니다(감시자는 1초마다 폴링합니다).
   같은 상태 파일을 다시 읽어 `port=`가 숫자가 됐는지 확인합니다.
   `instance=`/`account=`/`pid=` 줄이 지정한 인스턴스와 맞는지도 확인합니다.
   아직 `stopped`면 기다렸다가 다시 시도합니다.
4. MCP 클라이언트를 `http://<host>:<port>/stream`에 연결합니다(주의: `/stream`이며 `/mcp`가 아닙니다).
   헤더는 `IJ_MCP_SERVER_PROJECT_PATH: <project base path>` 형식이며, 값은 `project=` 줄에서 가져옵니다.

5. 중지하려면 그 인스턴스의 중지 신호 파일을 만들고, 약 2초 기다린 뒤, 상태 파일이 `port=stopped`가 됐는지 확인합니다.

### Rider 인스턴스

각 인스턴스는 자기 인스턴스 이름이 붙은 신호를 소비합니다.
식별자 없는 옛 신호 이름도 호환을 위해 소비합니다.
옛 신호는 내용에 `instance=<id>` 줄이 있으면 그 인스턴스만 가져가고, 없으면 먼저 가져간 인스턴스가 소비합니다.
새 작업에서는 식별자 있는 신호 이름을 씁니다.
각 인스턴스는 자기 상태 파일 하나만 쓰므로, 서로의 상태 파일을 덮어쓰지 않습니다.
각 인스턴스의 중계는 요청 시점에 그 Rider에서 읽은 자기 Rider의 MCP 엔드포인트로 전달합니다.
그 엔드포인트를 읽을 수 없으면 중계는 다른 인스턴스의 것일 수 있는 포트를 추측하는 대신 `502`를 반환합니다.

**MCP Bridge** 플러그인의 tool window에서 그 인스턴스의 식별자, 계정, pid를 확인할 수 있습니다.
신호·상태 파일 이름과 감시 폴더, 중계 대상도 그곳에 표시됩니다.

### 도구 호출

- 내장 Rider 도구는 프로젝트를 고르는 데 `rootFolder` 인자나 `IJ_MCP_SERVER_PROJECT_PATH` 헤더를 씁니다.
  `rootFolder` 값은 열려 있는 프로젝트 경로와 맞아야 합니다.
  이 플러그인의 편집 도구와 솔루션·실행 구성 도구는 같은 목적으로 `projectPath`를 씁니다.
  생략하면 열려 있는 프로젝트가 하나일 때만 그 프로젝트를 쓰고, 여러 개이면 열려 있는 프로젝트 목록을 오류로 반환합니다.

- `get_build_diagnostics(projectPath?)`는 프로젝트별 진단을 반환하고, 생략하면 가장 최근 진단을 반환합니다.
  `proxy_start` / `proxy_stop` / `proxy_status`에는 프로젝트 인자가 없습니다.
  프록시는 Rider 인스턴스마다 하나입니다.
  `batch_call` 호출 자체의 프로젝트는 `rootFolder` 인자나 요청 헤더로 정합니다.
  단계마다 `arguments`의 `projectPath`가 있으면 그 프로젝트를 쓰고, 없으면 부모 호출의 프로젝트를 이어받습니다.
- 빌드를 시작(`build_solution_start`)한 뒤에는 실제 컴파일러 오류를 얻기 위해 `get_build_diagnostics(projectPath)`를 호출합니다.

- `proxy_start(port)` / `proxy_stop()` / `proxy_status()`는 이미 연결돼 있을 때만(즉 프록시가 실행 중일 때만) 동작합니다.
  재시작/상태 확인용이지 처음 연결용이 아닙니다.
  `proxy_stop()`은 에이전트 자신의 MCP 연결을 끊습니다.
  시작 신호 파일로 다시 시작합니다.

## 문서

- 에이전트용 구조와 작업 경계: [AGENTS.ko.md](AGENTS.ko.md)
- 에이전트용 빌드·설치·실행 검증 절차: [GenDocs/verification.ko.md](GenDocs/verification.ko.md)
- 에이전트용 검증 체크리스트: [GenDocs/verification-checklist.ko.md](GenDocs/verification-checklist.ko.md)
- 에이전트용 문제 해결: [GenDocs/troubleshooting/rider-mcp-bridge.ko.md](GenDocs/troubleshooting/rider-mcp-bridge.ko.md)
