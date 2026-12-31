"""TDD 스냅샷: git 없이 테스트 고정 · 변경 확인 · 되돌리기 (언어 · 빌드 도구와 무관)

- 실행 위치: 프로젝트 루트 (AGENTS.md 가 있는 곳)
- 저장 위치: .aidlc-tdd/<unit>/red (테스트 + 구현), .aidlc-tdd/<unit>/green (구현), .aidlc-tdd/<unit>/config.json (경로)

명령
- lock <unit> --tests <경로>... --src <경로>...
                       RED 고정: 테스트 경로와 구현 경로를 red 로 복사하고 경로를 기억 (tdd-red 끝)
                       경로는 프로젝트 루트 기준 폴더 또는 파일 (예: --tests app/src/test --src app/src/main)
                       다시 고정할 때 경로를 생략하면 기억한 경로를 그대로 씀
- check <unit>         테스트가 red 와 같은지 (같으면 종료 코드 0, 다르면 1 + 파일 목록)
- restore <unit>       테스트를 red 로 되돌림 (다른 Unit 이 고정한 테스트 파일은 그대로 둠)
- changed <unit>       red 이후 바뀐 구현 파일 목록
- save <unit>          GREEN 저장: 구현을 green 으로 복사 (tdd-green 끝, 리팩토링 1건 통과 후)
- revert <unit>        구현을 green 으로 되돌림 (리팩토링 실패 시)

check · restore 의 비교 범위 (여러 Unit 이 같은 테스트 폴더를 쓸 때)
- RED 고정본에 있던 파일 = 모두 비교 (수정 · 삭제 = 변경)
- 고정 뒤 새로 생긴 파일 = 다른 Unit 의 RED 고정본에 들어 있으면 판정에서 빼고 "참고" 로만 표시, 아니면 변경
- 구현 경로가 테스트 경로를 포함해도 테스트 파일은 구현으로 세지 않음
"""

import json
import re
import shutil
import sys
from pathlib import Path

ROOT = Path.cwd()
STORE = ROOT / ".aidlc-tdd"
# 빌드 결과 · 캐시 · 도구 폴더는 고정하지 않음
SKIP_DIRS = {"__pycache__", ".gradle", ".git", ".idea", ".kotlin", "build", "node_modules", ".aidlc-tdd"}
SKIP_SUFFIXES = {".pyc", ".class"}
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8")  # Windows 콘솔 기본 cp949 → 한글 깨짐 방지


def norm(path):
    """입력 경로 → 프로젝트 루트 기준 상대 경로 (루트 밖이면 오류)"""
    p = (ROOT / path).resolve()
    try:
        rel = p.relative_to(ROOT.resolve()).as_posix()
    except ValueError:
        raise SystemExit(f"프로젝트 밖 경로는 쓸 수 없습니다: {path}")
    if rel in ("", "."):
        raise SystemExit("프로젝트 루트 전체는 고정할 수 없습니다. 테스트 폴더와 구현 폴더를 따로 지정하세요.")
    return rel


def under(rel, paths):
    return any(rel == p or rel.startswith(p + "/") for p in paths)


def listing(base, paths):
    """base 아래 paths 의 파일 → {루트 기준 상대 경로: 실제 파일}"""
    out = {}
    for rel in paths:
        top = base / rel
        found = [top] if top.is_file() else sorted(top.rglob("*")) if top.is_dir() else []
        for f in found:
            parts = f.relative_to(base).parts
            if f.is_file() and not SKIP_DIRS.intersection(parts) and f.suffix not in SKIP_SUFFIXES:
                out["/".join(parts)] = f
    return out


def content(f):
    """비교용 내용. 줄바꿈 차이 (CRLF · LF) 는 무시"""
    return f.read_bytes().replace(b"\r\n", b"\n")


def source(base, cfg):
    """구현 파일. 테스트 경로 아래에 있는 것은 뺌"""
    return {k: f for k, f in listing(base, cfg["src"]).items() if not under(k, cfg["tests"])}


def copy(files, dest):
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True)
    for rel, f in files.items():
        (dest / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(f, dest / rel)


def put_back(now, snap, removable):
    """작업 폴더를 고정본과 같게: 고정본 파일을 덮어쓰고, 고정본에 없는 파일 가운데 removable 인 것만 지움"""
    for rel, f in now.items():
        if rel not in snap and removable(rel):
            f.unlink()
    for rel, f in snap.items():
        (ROOT / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(f, ROOT / rel)


def differ(now, snap):
    return [k for k in sorted(now.keys() | snap.keys())
            if k not in now or k not in snap or content(now[k]) != content(snap[k])]


def label(k, now, snap):
    return f"{'추가' if k not in snap else '삭제' if k not in now else '수정'}  {k}"


def other_units(unit):
    """다른 Unit 의 RED 고정본에 든 테스트 파일 → Unit 이름"""
    owned = {}
    for d in sorted(STORE.iterdir()) if STORE.is_dir() else []:
        cfg = d / "config.json"
        if d.is_dir() and d.name != unit and cfg.is_file():
            for k in listing(d / "red" / "tests", json.loads(cfg.read_text(encoding="utf-8"))["tests"]):
                owned.setdefault(k, d.name)
    return owned


def parse_lock(args):
    paths, key = {"tests": [], "src": []}, None
    for a in args:
        if a in ("--tests", "--src"):
            key = a[2:]
        elif key is None:
            raise SystemExit(__doc__)
        else:
            paths[key].append(norm(a))
    return paths


def main():
    args = sys.argv[1:]
    if len(args) < 2 or args[0] not in ("lock", "check", "restore", "changed", "save", "revert") or args[0] != "lock" and len(args) != 2:
        print(__doc__)
        return 2
    cmd, unit = args[0], args[1].lower()
    if not re.fullmatch(r"[a-z0-9][a-z0-9._-]*", unit):
        print(f"Unit 이름은 영문 소문자 · 숫자 · - _ . 만 씁니다: {unit}")
        return 2
    home = STORE / unit
    red, green, cfg_file = home / "red", home / "green", home / "config.json"
    if cmd == "lock":
        cfg = parse_lock(args[2:])
        if not cfg["tests"] and not cfg["src"] and cfg_file.is_file():
            cfg = json.loads(cfg_file.read_text(encoding="utf-8"))
        if not cfg["tests"] or not cfg["src"]:
            print("처음 고정할 때는 --tests <테스트 경로>... --src <구현 경로>... 가 모두 필요합니다.")
            return 2
        missing = [p for p in cfg["tests"] + cfg["src"] if not (ROOT / p).exists()]
        if missing:
            print("없는 경로입니다: " + ", ".join(missing))
            return 2
        tests = listing(ROOT, cfg["tests"])
        if not tests:
            print("테스트 경로에 파일이 없습니다: " + ", ".join(cfg["tests"]))
            return 2
        home.mkdir(parents=True, exist_ok=True)
        (STORE / ".gitignore").write_text("*\n", encoding="utf-8")  # 스냅샷은 저장소에 올리지 않음
        copy(tests, red / "tests")
        copy(source(ROOT, cfg), red / "src")
        if green.exists():
            shutil.rmtree(green)  # 테스트가 바뀌었으니 예전 GREEN 저장본은 기준이 못 됨
        cfg_file.write_text(json.dumps(cfg, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"RED 고정 완료: .aidlc-tdd/{unit}/red (테스트 파일 {len(tests)}개, 테스트 {' '.join(cfg['tests'])}, 구현 {' '.join(cfg['src'])})")
        return 0
    if not cfg_file.is_file() or not red.is_dir():
        print(f"RED 스냅샷 없음 ({unit}) → tdd-red 를 먼저 끝내세요.")
        return 2
    cfg = json.loads(cfg_file.read_text(encoding="utf-8"))
    if cmd in ("check", "restore"):
        now, snap, owned = listing(ROOT, cfg["tests"]), listing(red / "tests", cfg["tests"]), other_units(unit)
        if cmd == "restore":
            put_back(now, snap, lambda k: k not in owned)
            print("테스트를 RED 고정본으로 되돌림 (다른 Unit 이 고정한 테스트 파일은 그대로)")
            return 0
        changed = []
        for k in differ(now, snap):
            if k not in snap and k in owned:
                print(f"참고  {k} (다른 Unit {owned[k]} 의 테스트 파일, 판정 제외)")
            else:
                changed.append(label(k, now, snap))
        for line in changed:
            print(line)
        print(f"테스트 변경 {len(changed)}건 (RED 고정본과 다름)" if changed else "테스트 변경 없음 (RED 고정본과 동일)")
        return 1 if changed else 0
    now = source(ROOT, cfg)
    if cmd == "changed":
        snap = listing(red / "src", cfg["src"])
        lines = [label(k, now, snap) for k in differ(now, snap)]
        print("\n".join(lines) if lines else "구현 변경 없음")
        return 0
    if cmd == "save":
        copy(now, green / "src")
        print(f"GREEN 저장 완료: .aidlc-tdd/{unit}/green (구현 파일 {len(now)}개)")
        return 0
    if not green.is_dir():
        print(f"GREEN 스냅샷 없음 ({unit}) → tdd-green 완료 확인의 save 를 먼저 실행하세요.")
        return 2
    put_back(now, listing(green / "src", cfg["src"]), lambda k: True)
    print("구현을 GREEN 저장본으로 되돌림")
    return 0


if __name__ == "__main__":
    sys.exit(main())
