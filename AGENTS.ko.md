# AGENTS.md

[English](AGENTS.md)

> 이 프로젝트는 100% AI가 만들었습니다.

## 공통 규칙

- 공통 문서 규칙은 [muse-local-setup-log AGENTS.ko.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.ko.md)를 따릅니다.
- 로컬에서는 `../../muse-local-setup-log/AGENTS.ko.md`에서 같은 문서를 확인할 수 있습니다.
- 공통 규칙을 이 문서에 복사하지 않습니다.

## 이 프로젝트의 구조

- `README.ko.md`가 원본이고 `README.md`가 영어판이며, 둘 다 저장소 루트에 둡니다.
- 생성 문서는 `GenDocs/`에 두고, 문제 해결 문서는 `GenDocs/troubleshooting/`에 둡니다.
- Rider UI 용어는 한국어 문서에서도 tool window처럼 영어로 씁니다.
- 호출 방법은 예시로 적습니다.
- 자동으로 첨부되는 헤더를 프로젝트가 기본값이 된다고 쓰지 않습니다.
- 문서 검사용 빈 솔루션은 `rider-mcp-bridge-Docs.slnx`입니다.
- 새 Markdown 문서는 README 링크와 `rider-mcp-bridge-Docs.slnx`의 Solution Items에 함께 등록합니다.

## 작업 경계

- 빌드할 때마다 플러그인 버전을 올립니다.
- Relay 포트와 내부 MCP 엔드포인트를 하드코딩하지 않습니다.
- 실제 값은 인스턴스 상태 파일과 Rider에서 가져옵니다.
- Rider 인스턴스와 그 안의 프로젝트를 구분해 확인합니다.
