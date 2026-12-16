# Rider MCP Bridge

[English](README.md)

> 이 프로젝트는 100% AI가 만들었습니다.

이 플러그인은 유용한 MCP 도구를 추가로 등록하는 Rider 플러그인입니다.
그 도구들은 JetBrains Rider의 내장 **MCP Server** 플러그인(`com.intellij.mcpServer`)이 제공하지 않는 것들입니다.
마켓플레이스의 **MCP Server Extension**(`com.github.tropin.rider-mcp`)도 제공하지 않습니다.
다른 컴퓨터의 MCP 클라이언트가 Rider에 닿을 수 있도록 중계 프록시도 더했습니다.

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
참고: [local-connection-log.ko.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/local-connection-log.ko.md)

## 기능
| 도구 | 하는 일 |
|---|---|
| `get_build_diagnostics(projectPath?)` | 프로젝트별 최신 빌드 결과를 JSON으로 반환.<br>포함 항목은 상태, 종류, 작업, 로그 파일, 이벤트(메시지, 코드, 파일, 줄, 열), 출력.<br>`projectPath`를 생략하면 가장 최근 진단 |
| `open_at_line(filePath, line, column?, projectPath?)` | 파일을 열고 캐럿을 1부터 시작하는 줄/열 위치로 옮김 |
| `bookmark_add(listName, filePath, line, description?, projectPath?)` | 이름 있는 북마크 목록에 줄 북마크를 추가하고, 목록이 없으면 만듦.<br>Rider의 Bookmarks tool window에 보임 |
| `bookmark_remove(listName?, filePath, line, projectPath?)` | 북마크를 제거함. `listName`이 비어 있으면 모든 목록을 검색함 |
| `bookmark_update(listName, filePath, line, description?, newLine?, projectPath?)` | 북마크의 설명을 바꾸고, 필요하면 `newLine`으로 옮김(0 = 유지) |
| `bookmark_list(listName?, projectPath?)` | 북마크 목록과 그 북마크(파일, 줄, 설명)를 나열함. `listName`이 비어 있으면 전부 나열함 |
| `bookmark_list_remove(listName, projectPath?)` | 북마크를 포함해 북마크 목록 전체를 제거함 |
| `breakpoint_add(filePath, line, projectPath?)` | 그 위치에 놓을 수 있는 브레이크포인트 종류를 골라 줄 브레이크포인트를 추가함 |
| `breakpoint_remove(filePath, line, projectPath?)` | 그 위치의 줄 브레이크포인트를 제거함 |
| `breakpoint_list(projectPath?)` | 파일, 줄, 활성화 상태, 종류와 함께 브레이크포인트를 나열함 |
| `breakpoint_set_enabled(filePath, line, enabled, projectPath?)` | 제거하지 않고 브레이크포인트를 활성화/비활성화함 |
| `proxy_start(port?)` / `proxy_stop()` / `proxy_status()` | 중계 프록시를 시작/중지/보고함 |


모든 줄 번호는 1부터 시작합니다. `filePath`는 절대 경로이거나 프로젝트 루트 기준 상대 경로일 수 있습니다.
`projectPath`는 여러 프로젝트가 열려 있을 때 대상 프로젝트를 고릅니다.
맞추는 기준은 슬래시 방향/대소문자/끝 슬래시를 무시한 베이스 경로, 또는 프로젝트 이름입니다.

생략했는데 여러 프로젝트가 열려 있으면, 도구는 추측하는 대신 열려 있는 프로젝트 목록을 오류로 반환합니다.

## 사용법

1. 플러그인을 빌드합니다: `gradle buildPlugin`.
   이 저장소에는 Gradle wrapper가 없으므로 `gradle` 명령이 PATH에 있어야 합니다.
   로컬 Rider 설치가 필요하며, `riderHome`을 `gradle.properties`에 설정합니다.
2. Rider MCP 도구가 그 계정의 ACL 경계 안에 머물도록, 제한된 Windows 계정으로 Rider를 시작합니다.
3. Rider에서 *Settings | Plugins | Install Plugin from Disk*로 `build/distributions/rider-mcp-bridge-<version>.zip`을 설치합니다.
   그 뒤 Rider를 재시작합니다.
4. *Settings | AI | MCP Server*에서 Rider의 MCP Server를 활성화합니다. **brave mode**는 꺼 두는 것을 권장합니다.
   그래야 터미널 명령과 실행 구성이 실행되기 전에 확인 대화상자가 나타납니다.
5. 프로젝트를 엽니다. 플러그인은 프로젝트가 열려야만 활성화됩니다.

6. 중계를 수동으로 시작하려면 Rider 아래쪽의 **MCP Bridge** tool window를 엽니다.
   숨겨져 있으면 *View | Tool Windows | MCP Bridge*에서 엽니다.

**Signal folder**는 플러그인이 1초마다 신호 파일을 감시하는 폴더입니다. 입력하면 즉시 적용됩니다.
비어 있거나 `auto`이면 열려 있는 프로젝트 폴더를 쓰고, 경로를 넣으면 그 폴더를 사용합니다.
쓰기 권한이 있는 폴더를 설정하십시오.

**Relay port** 필드는 비어 있으면 자동으로 할당됩니다. Rider 내부 MCP 포트를 넣는 칸은 없습니다.
Start 버튼을 누르면 상태 파일의 `port=`에 할당된 포트가 적힙니다.
Stop 버튼을 누르면 포트가 닫히고 상태 파일은 `port=stopped`로 남습니다. 상태 파일은 Rider가 종료되면 삭제됩니다.

#### 신호 파일
Rider MCP Server는 localhost에서만 접근할 수 있습니다.
중계 프록시는 외부 MCP 요청을 Rider의 로컬 엔드포인트로 전달합니다.
Rider가 localhost가 아닌 값을 거부하므로 요청의 Origin/Referer는 대상 엔드포인트 기준으로 다시 씁니다.

Rider의 내장 MCP 엔드포인트 주소는 복사한 설정에서 확인할 수 있습니다.
그 설정은 Rider의 *Settings | AI | MCP Server*의 **Copy HTTP Stream Config** 버튼으로 복사합니다.

중계 프록시는 자신의 포트로 들어온 요청마다 Rider의 MCP Server 플러그인에 현재 엔드포인트를 묻습니다.
그 뒤 요청을 전달합니다.

에이전트는 Windows MCP를 통해 신호 파일을 만들고, 상태 파일에서 포트를 확인해 연결할 수 있습니다.

`<instance> = <windows-account>-<profile hash>` (프로필 해시는 8자)

- `rider-mcp-bridge-<instance>-start.signal` 이 신호 파일이 나타나면 해당하는 인스턴스는 자동 빈 포트에서 프록시를 시작합니다.
  상태 파일에 포트를 적고, 신호 파일을 지웁니다.

- `rider-mcp-bridge-<instance>-stop.signal` 이 신호 파일이 나타나면 해당하는 인스턴스는 신호 파일을 지우고 프록시를 중단합니다.
  상태 파일은 `port=stopped`로 남습니다.

- `rider-mcp-bridge-<instance>.txt` 상태 파일입니다. Rider 종료 시 삭제됩니다.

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

#### 에이전트
엔드포인트 하나가 열려 있는 모든 프로젝트를 담당하며 프로젝트는 포트로 구분되지 않습니다.
내장 도구는 요청마다 `IJ_MCP_SERVER_PROJECT_PATH` 헤더로 프로젝트를 고릅니다.
이 플러그인의 편집 도구는 `projectPath` 인자로 프로젝트를 고릅니다.

에이전트 절차

1. 프로젝트의 루트 폴더(또는 설정된 신호 폴더)의 `rider-mcp-bridge-*.txt` 목록에서 원하는 인스턴스를 고릅니다.
   파일에 적힌 `account=`, `pid=`, `project=` 정보를 고려합니다.

2. 그 인스턴스의 시작 신호 파일을 만듭니다(이름은 상태 파일의 `startSignal=` 줄에 있습니다).
   Windows MCP를 통해 만듭니다. Windows MCP가 실행되는 계정에 해당 폴더 쓰기 권한이 필요합니다.

3. 약 2초 기다립니다(감시자는 1초마다 폴링합니다).
   같은 상태 파일을 다시 읽어 `port=`가 숫자가 됐는지 확인합니다.
   `instance=`/`account=`/`pid=` 줄이 지정한 인스턴스와 맞는지도 확인합니다.
   아직 `stopped`면 기다렸다가 다시 시도합니다.
4. MCP 클라이언트를 `http://<host>:<port>/stream`에 연결합니다(주의: `/stream`이며 `/mcp`가 아닙니다).
   헤더는 `IJ_MCP_SERVER_PROJECT_PATH: <project base path>` 형식이며, 값은 `project=` 줄에서 가져옵니다.

5. 중지하려면 그 인스턴스의 중지 신호 파일을 만들고, 약 2초 기다린 뒤, 상태 파일이 `port=stopped`가 됐는지 확인합니다.

### Rider 인스턴스

각 인스턴스는 자기 인스턴스 이름이 붙은 신호만 소비합니다.
자기 상태 파일 하나만 쓰므로, 신호를 가로채거나 서로의 파일을 덮어쓰지 않습니다.
각 인스턴스의 중계는 요청 시점에 그 Rider에서 읽은 자기 Rider의 MCP 엔드포인트로 전달합니다.
그 엔드포인트를 읽을 수 없으면 중계는 다른 인스턴스의 것일 수 있는 포트를 추측하는 대신 `502`를 반환합니다.

**MCP Bridge** 플러그인의 tool window에서 그 인스턴스의 식별자와 파일 이름을 확인할 수 있습니다.

### 도구 호출

- 내장 Rider 도구는 프로젝트를 고르는 데 `IJ_MCP_SERVER_PROJECT_PATH` 헤더를 씁니다.
  옛 인자 이름 `rootFolder`는 현재 내장 도구에서 확인되지 않았으므로,
  도구 목록에서 실제로 보일 때만 씁니다.
  이 플러그인의 에디터/북마크/브레이크포인트 도구는 같은 목적으로 `projectPath`를 씁니다.
  없으면 이 플러그인의 도구는 열려 있는 프로젝트 목록을 오류로 반환합니다.

- `get_build_diagnostics(projectPath?)`는 프로젝트별 진단을 반환하고, 생략하면 가장 최근 진단을 반환합니다.
  `proxy_start` / `proxy_stop` / `proxy_status`에는 프로젝트 인자가 없습니다. 프록시는 Rider 인스턴스마다 하나입니다.
- 빌드를 시작(`build_solution_start`)한 뒤에는 실제 컴파일러 오류를 얻기 위해 `get_build_diagnostics(projectPath)`를 호출합니다.

- `proxy_start(port)` / `proxy_stop()` / `proxy_status()`는 이미 연결돼 있을 때만(즉 프록시가 실행 중일 때만) 동작합니다.
  재시작/상태 확인용이지 처음 연결용이 아닙니다. `proxy_stop()`은 에이전트 자신의 MCP 연결을 끊습니다.
  시작 신호 파일로 다시 시작합니다.

## 문서

- 에이전트용 구조와 검증 체크리스트: [AGENTS.ko.md](AGENTS.ko.md)
- 빌드·설치·실행 검증 절차와 문제 해결: [GenDocs/verification.ko.md](GenDocs/verification.ko.md)
