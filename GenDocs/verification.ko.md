# 검증 절차와 문제 해결

[English](verification.md)

> 이 프로젝트는 100% AI가 만들었습니다.

이 문서는 rider-mcp-bridge를 빌드하고 설치하고 실행으로 확인하는 절차입니다.
구조와 작업 경계는 [AGENTS.ko.md](../AGENTS.ko.md)에 있습니다.
사용자용 설명은 [README.ko.md](../README.ko.md)에 있습니다.

## 먼저 특정할 것

검증을 시작하기 전에 다음을 이름으로 적습니다.

- 대상 Windows 계정
- 대상 Rider 인스턴스의 식별자
- 대상 프로젝트의 베이스 경로
- 설치할 플러그인 버전

Rider 인스턴스와 프로젝트를 섞지 않습니다.
프록시와 신호·상태 파일은 인스턴스마다 하나입니다.
빌드 진단과 편집 도구는 프로젝트마다 구분합니다.
빌드됨, 설치됨, 실행 중, 검증됨을 따로 보고합니다.

## 빌드

이 저장소에는 Gradle wrapper가 없습니다.
`gradle` 명령이 PATH에 있는지 먼저 확인합니다.
이 PC에서는 `C:\Tools\gradle\bin\gradle.bat`를 직접 실행합니다.
JDK는 `C:\Tools\jdk`에 있습니다.
다른 PC에서는 실제 위치를 확인합니다.

빌드 전에 다음을 확인합니다.

1. `build.gradle.kts`의 `version`을 올렸습니다.
2. `gradle.properties`의 `platformVersion`이 설치된 Rider 버전과 맞습니다.
3. `pluginSinceBuild`와 `pluginUntilBuild`가 그 Rider의 빌드 번호 범위와 맞습니다.
4. `riderHome`이 비어 있거나, 채워져 있으면 실제 Rider 설치 폴더를 가리킵니다.

빌드합니다.

```text
gradle buildPlugin
```

결과물은 `build/distributions/rider-mcp-bridge-<version>.zip`입니다.
zip 안 jar의 `META-INF/plugin.xml`을 열어 `<version>`이 새 버전인지 확인합니다.
소스의 `plugin.xml` 버전은 빌드 결과물에서 Gradle 버전으로 덮어써집니다.
소스 버전만 보고 판단하지 않습니다.

## 설치

Rider 설정과 플러그인은 Windows 계정마다 따로입니다.
대상 계정의 Rider에서 설치합니다.

1. 대상 계정으로 Rider를 시작합니다.
2. *Settings | Plugins | Install Plugin from Disk*에서 새 zip을 설치합니다.
3. Rider를 재시작합니다.
4. *Settings | AI | MCP Server*에서 MCP Server를 활성화합니다.
5. **brave mode**가 꺼져 있는지 확인합니다.
6. 프로젝트를 엽니다.
7. 아래쪽 **MCP Bridge** tool window를 엽니다.
   숨겨져 있으면 *View | Tool Windows | MCP Bridge*에서 엽니다.
8. tool window의 인스턴스 식별자와 계정, pid를 기록합니다.

## 신호 파일로 연결

신호 폴더가 비어 있거나 `auto`이면 상태 파일은 열려 있는 프로젝트 폴더에 생깁니다.
경로가 지정되어 있으면 그 폴더에 생깁니다.

1. 신호 폴더에서 `rider-mcp-bridge-*.txt` 목록을 봅니다.
2. `account=`, `pid=`, `project=`가 대상 인스턴스와 맞는 파일을 고릅니다.
3. `pid=`가 살아 있는지 확인합니다.
   죽은 pid의 파일은 강제 종료로 남은 낡은 파일입니다.
4. `startSignal=` 줄에 적힌 이름으로 시작 신호 파일을 만듭니다.
5. 약 2초 기다립니다.
   감시자는 1초마다 폴링합니다.
6. 같은 상태 파일을 다시 읽어 `port=`가 숫자가 됐는지 확인합니다.
   `instance=`, `account=`, `pid=`가 그대로인지도 확인합니다.
7. MCP 클라이언트를 `http://<host>:<port>/stream`에 연결합니다.
   `/stream`이며 `/mcp`가 아닙니다.
8. 헤더는 `IJ_MCP_SERVER_PROJECT_PATH: <project base path>` 형식입니다.
   값은 상태 파일의 `project=` 줄에서 가져옵니다.
9. 도구 목록에 이 플러그인의 도구 19개가 전부 보이는지 확인합니다.
   `get_build_diagnostics`, `open_at_line`, `bookmark_add`, `bookmark_remove`, `bookmark_update`, `bookmark_list`, `bookmark_list_remove`, `breakpoint_add`, `breakpoint_remove`, `breakpoint_list`, `breakpoint_set_enabled`, `list_solution_configurations`, `set_solution_configuration`, `list_run_configurations`, `select_run_configuration`, `batch_call`, `proxy_start`, `proxy_stop`, `proxy_status`입니다.
10. `proxy_status()` 결과의 인스턴스, 계정, pid가 대상과 맞는지 확인합니다.

중지할 때는 `stopSignal=` 이름으로 중지 신호 파일을 만듭니다.
약 2초 뒤 상태 파일이 `port=stopped`인지 확인합니다.
`proxy_stop()` 도구로 멈추면 에이전트 자신의 MCP 연결이 끊깁니다.
다시 시작하려면 시작 신호 파일을 씁니다.

## 기능 확인

프로젝트가 두 개 열려 있으면 다음을 따로 확인합니다.

1. 각 프로젝트를 빌드합니다.
2. `get_build_diagnostics(projectPath)`를 프로젝트마다 호출합니다.
3. 각 결과가 자기 프로젝트의 상태와 이벤트를 담는지 확인합니다.
4. `projectPath`를 생략하면 가장 최근 진단이 오는지 확인합니다.
5. 진단이 없는 프로젝트를 지정하면 `error` JSON이 오는지 확인합니다.

편집 도구는 다음을 확인합니다.

1. `open_at_line`으로 파일을 열고 캐럿 위치를 확인합니다.
   `column`을 생략하면 1열입니다.
2. 시험용 북마크 목록을 만들고 북마크를 추가, 조회, 수정, 제거합니다.
3. 시험이 끝나면 북마크 목록 전체를 제거합니다.
4. 시험용 브레이크포인트를 추가, 조회, 비활성화, 제거합니다.
5. `projectPath`를 생략하고 프로젝트가 여러 개일 때 프로젝트 목록 오류가 오는지 확인합니다.

Rider 인스턴스가 두 개 이상 실행 중이면 다음을 확인합니다.

1. 인스턴스마다 상태 파일이 따로 생기는지 확인합니다.
2. 한쪽 시작 신호가 다른 쪽 프록시를 켜지 않는지 확인합니다.
3. 각 프록시가 자기 Rider의 도구 목록을 반환하는지 확인합니다.
4. 한쪽을 중지해도 다른 쪽 상태 파일의 `port=`가 그대로인지 확인합니다.
5. 식별자 없는 옛 신호 파일은 한 인스턴스만 가져가는지 확인합니다.
6. 옛 신호 파일 내용에 `instance=<id>` 줄이 있으면 그 인스턴스만 가져가는지 확인합니다.

구성 교체와 묶음 호출은 다음을 확인합니다.

1. `list_solution_configurations`로 활성 쌍과 사용 가능한 쌍을 확인합니다.
2. 다른 구성으로 교체한 뒤 목록을 다시 조회하고, 원래 구성으로 복원합니다.
3. 구성과 플랫폼 이름을 다른 대소문자로 줘도 맞는지 확인합니다.
4. `platform`을 생략했을 때 유일한 플랫폼 또는 현재 플랫폼이 쓰이는지 확인합니다.
5. 없는 구성을 주면 오류가 오고 활성 쌍이 바뀌지 않는지 확인합니다.
6. `list_run_configurations`로 선택된 구성과 사용 가능한 목록을 확인합니다.
7. 다른 실행 구성을 선택한 뒤 목록을 다시 조회하고, 원래 선택으로 복원합니다.
8. 선택만으로 실행 구성이 실행되지 않는지 확인합니다.
9. 없는 이름이나 모호한 이름을 주면 오류가 오고 선택이 바뀌지 않는지 확인합니다.
10. `batch_call`로 도구 두 개 이상이 순서대로 한 응답에 오는지 확인합니다.
    텍스트 결과에 기본 크기 제한이 없는지, `maxTextCharsPerCall`·`maxTotalTextChars`를 주면 잘리고 `truncated=true`가 표시되는지도 확인합니다.
11. 실패 단계에서 `stoppedAt`과 `notExecuted`가 맞는지, `stopOnError=false`에서는 이후 단계가 실행되는지 확인합니다.
12. `expect`의 `contains`, `notContains`, `jsonField` 불일치가 단계 실패로 중단되는지 확인합니다.
13. 단계 `arguments`의 `projectPath`가 그 단계의 프로젝트를 정하는지 확인합니다.
14. `timeoutSeconds`를 넘기면 `timedOut=true`가 되고 이후 단계가 실행되지 않으며, 취소 여부와 `stillRunning` 표시가 실제 상태와 맞는지 확인합니다.
15. 시간 초과 때 죽인 프로세스가 `killedProcesses`에, 살아남은 프로세스가 `survivingProcesses`에 표시되는지 확인합니다.
16. 유한하지 않거나 0 이하이거나 86400을 넘는 `timeoutSeconds`가 거부되는지 확인합니다.
17. `batch_call` 중첩과 없는 도구, Exposed Tools에서 꺼진 도구가 묶음 호출로 실행되지 않는지 확인합니다.
18. 짧은 이름이 모호한 도구는 전체 이름으로만 실행되는지 확인합니다.
19. **MCP Bridge** tool window의 별도 `MCP Log` 탭에 크게 Windows-MCP 콘솔과 같은 형식·색감으로 묶음 경계선, 시작, 단계별 실행, 완료와 실패가 표시되고, 단계 인자가 `key="value"`를 ` | `로 구분해 보이는지 확인합니다.
    실패 단계와 실행되지 않은 단계(`WARN`)도 확인합니다.
    프로젝트 두 개를 열고 한쪽 호출이 다른 쪽 `MCP Log`에 보이지 않는지, 한쪽 `Clear`가 다른 쪽 로그를 지우지 않는지도 확인합니다.
20. 릴레이를 거친 단독 호출이 내장 도구까지 `[tool]` 라벨로 시작/완료/실패가 남는지 확인합니다.
    내부 포트 직접 접속은 남지 않는 것도 확인합니다.
21. 프로젝트를 정할 수 없는 호출이 모든 프로젝트 `MCP Log`에 보이고, 한 프로젝트의 `Clear`로 지워지지 않는지 확인합니다.
    릴레이를 거친 `batch_call` 자체의 `[tool]` 줄과 `[batch]` 단계 줄도 확인합니다.

## 문서 확인

커밋 전 항목은 [검증 체크리스트](verification-checklist.ko.md)에만 적습니다.
여기에는 Rider Problems 검사 절차만 적습니다.

1. 제한 계정 `Muse`의 Rider에서 `rider-mcp-bridge-Docs.slnx` 프로젝트를 엽니다.
2. 관리 문서 8개를 하나씩 엽니다.
   `AGENTS.ko.md`, `AGENTS.md`, `README.ko.md`, `README.md`, `GenDocs/verification.ko.md`, `GenDocs/verification.md`, `GenDocs/verification-checklist.ko.md`, `GenDocs/verification-checklist.md`입니다.
3. 파일을 열 때마다 Problems 창의 File 탭이 그 파일을 가리키는지 확인합니다.
   분석이 끝날 때까지 기다린 뒤 경고 목록을 읽습니다.
4. 표 서식 경고는 셀 너비를 맞춰 파이프를 수동으로 정렬해 고칩니다.
5. `lint_files`, `get_file_problems`, `get_project_problems`의 빈 결과만으로 검사가 끝났다고 판단하지 않습니다.
6. 파일별 경고 수와 내용을 보고에 적습니다.
   고치지 않은 경고와 검사하지 못한 파일은 숨기지 않고 남은 항목으로 적습니다.

확인된 Rider 문제의 원인과 우회는 muse-local-setup-log의 [Rider 문제 해결](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/troubleshooting/rider-troubleshooting.ko.md)을 따릅니다.

## 문제 해결

| 증상                                                         | 먼저 확인할 것                                                                                                                                     |
|--------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------|
| `gradle` 명령을 찾을 수 없음                                 | 이 저장소에는 wrapper가 없습니다. Gradle 실행 파일 경로와 PATH를 확인합니다                                                                        |
| 내부 API 클래스를 찾지 못함                                  | `gradle.properties`의 `riderHome`과 Rider 버전, 빌드 번호 범위를 확인합니다                                                                        |
| 설치했는데 tool window가 없음                                | 설치한 계정과 실행 중인 Rider의 계정이 같은지, 프로젝트를 열었는지 확인합니다                                                                      |
| 상태 파일이 생기지 않음                                      | 프로젝트가 열려 있는지, 신호 폴더에 쓰기 권한이 있는지 확인합니다                                                                                  |
| 시작 신호를 만들어도 `port=stopped` 그대로임                 | 신호 파일 이름의 인스턴스 식별자, 신호 폴더, Rider 실행 여부를 확인합니다                                                                          |
| 연결하면 `502`가 옴                                          | *Settings \| AI \| MCP Server*에서 MCP Server가 켜져 있는지 확인합니다. 내부 엔드포인트를 읽을 수 없으면 프록시는 추측하지 않고 `502`를 반환합니다 |
| 도구가 엉뚱한 프로젝트를 건드림                              | 헤더 값과 `projectPath` 인자가 대상 프로젝트의 베이스 경로인지 확인합니다                                                                          |
| 빌드 진단이 비어 있음                                        | 그 프로젝트를 이 Rider에서 빌드했는지, `projectPath`가 맞는지 확인합니다                                                                           |
| 옛 상태 파일이 남아 있음                                     | `pid=`가 살아 있는지 확인합니다. 죽은 pid면 강제 종료로 남은 파일입니다                                                                            |
| `proxy_stop()` 뒤 연결이 끊김                                | 정상입니다. 시작 신호 파일로 다시 시작합니다                                                                                                       |
| 솔루션 구성을 찾을 수 없음                                   | 솔루션이 아직 로딩 중인지, 대상 프로젝트가 솔루션 프로젝트인지 확인합니다                                                                          |
| 실행 구성 이름이 모호함                                      | `list_run_configurations`의 `type`까지 보고 이름을 구분합니다. 같은 이름이 여럿이면 선택되지 않습니다                                              |
| `batch_call`에서 도구를 찾을 수 없음                         | 그 도구가 이 세션에 노출됐는지 확인합니다. Exposed Tools에서 꺼진 도구는 묶음 호출로도 실행되지 않습니다                                           |
| `batch_call` 단계가 성공으로 표시됐는데 결과가 오류 문자열임 | 일부 편집 도구와 진단은 오류를 정상 반환합니다. `expect`의 `notContains` 등으로 직접 확인합니다                                                    |
| 시간 초과 뒤에도 작업이 계속 돎                              | 단계의 `stillRunning`, `stillRunningPossible`, `survivingProcesses`를 확인합니다. 인프로세스 작업은 강제 종료할 수 없습니다                        |

## 보고 형식

검증 결과는 다음을 나눠 적습니다.

- 빌드한 버전과 결과 zip 경로
- 설치한 Windows 계정과 Rider 인스턴스
- 확인한 프로젝트
- 실제로 실행해 확인한 항목
- 실패한 항목과 건너뛴 항목
- 확인하지 않은 항목
- 문서 검사를 했다면 파일별 Problems 결과

한 인스턴스나 한 프로젝트에서 확인한 결과를 다른 쪽까지 넓혀 말하지 않습니다.
