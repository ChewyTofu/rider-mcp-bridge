# 문제 해결

[English](rider-mcp-bridge.md)

> 이 프로젝트는 100% AI가 만들었습니다.

> 대상: 에이전트용 문서입니다.

확인된 증상의 원인과 우회 방법만 적습니다.
빌드, 설치, 실행 확인 절차는 [검증 절차](../verification.ko.md)에 있습니다.
Rider 자체의 Markdown 검사 문제는 muse-local-setup-log의 [Rider 문제 해결](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/troubleshooting/rider-troubleshooting.ko.md)을 따릅니다.
창 캡처 문제는 Windows-MCP 저장소의 [문제 해결](https://github.com/ChewyTofu/Windows-MCP/blob/main/.github/GenDocs/troubleshooting/windows-mcp.ko.md)을 따릅니다.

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
