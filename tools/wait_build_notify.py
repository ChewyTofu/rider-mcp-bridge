#!/usr/bin/env python3
"""빌드 알림 파일(.build-notify.json)이 갱신될 때까지 기다렸다가 내용을 출력하고 종료한다.

백그라운드 명령으로 돌리면, 종료되는 순간 런타임이 에이전트를 깨운다.
파일 확인은 이 스크립트 안에서만 일어나므로 토큰을 쓰지 않는다.

사용법:
    python wait_build_notify.py <프로젝트폴더 또는 .build-notify.json 경로> [제한시간초]
"""
import json
import os
import sys
import time


def resolve(path: str) -> str:
    if os.path.isdir(path):
        return os.path.join(path, ".build-notify.json")
    return path


def mtime(path: str) -> float:
    try:
        return os.path.getmtime(path)
    except OSError:
        return 0.0


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: wait_build_notify.py <project-dir|.build-notify.json> [timeout-sec]", file=sys.stderr)
        return 2
    target = resolve(sys.argv[1])
    timeout = float(sys.argv[2]) if len(sys.argv) > 2 else 3600.0
    start_mtime = mtime(target)
    deadline = time.time() + timeout
    while time.time() < deadline:
        if mtime(target) > start_mtime:
            # 원자적 교체라 파일은 완성된 상태로 보인다.
            with open(target, encoding="utf-8") as f:
                data = json.load(f)
            print(json.dumps(data, ensure_ascii=False))
            return 0 if data.get("status") == "success" else 1
        time.sleep(0.25)
    print(json.dumps({"status": "timeout", "file": target}, ensure_ascii=False))
    return 2


if __name__ == "__main__":
    raise SystemExit(main())

