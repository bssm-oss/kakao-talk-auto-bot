#!/usr/bin/env python3
"""카톡 대화 내보내기 CSV 에서 «내 말투» 를 숫자로만 집계하고, 페르소나 팩을 검사한다.

사용법:
  집계:  python3 scripts/extract_self_style.py --csv 방1.kakao.csv --csv 방2.kakao.csv \\
             --me 내이름 [--out out/style.json] [--min-rooms 5] [--min-count 20]
  검사:  python3 scripts/extract_self_style.py --check pack.json --csv 방1.kakao.csv --me 내이름 \\
             [--overlap-chars 6]   (문제가 있으면 줄마다 출력하고 종료 코드 1, 없으면 "ok")

파일 하나 = 방 하나. 결과에는 숫자와 k-익명 규칙을 통과한 흔한 토큰만 담고,
방 이름·파일 이름·발화자 이름·원문은 넣지 않는다. 표준 라이브러리만 쓰며 네트워크를 쓰지 않는다.
"""
import argparse
import csv
import io
import json
import re
import sys

ONE_WORD_WHITELIST = {"아", "오", "헐", "ㅇㅇ", "ㅇㅋ", "넹", "네", "응", "굿", "ㅋㅋ", "ㅋㅋㅋ", "ㅋㅋㅋㅋ",
                      "ㅎㅎ", "ㅠㅠ", "ㄱㄱ", "오케이", "웅"}
ENDING_WHITELIST = {"요", "다", "데", "아", "어", "지", "네", "야", "고", "서", "음", "함"}
_PUNCT = ".!?~,"
_FORMAL = ("요", "니다", "세요", "습니다")


def parse_messages(text):
    """CSV(Date,User,Message) 또는 줄 형식("a | 이름 | 내용", "이름: 내용")을 (발화자, 내용) 목록으로."""
    text = text.lstrip("﻿")
    first = text.split("\n", 1)[0].strip()
    rows = []
    if first == "Date,User,Message":
        reader = csv.reader(io.StringIO(text))
        next(reader, None)
        for r in reader:
            if len(r) >= 3 and r[1].strip():
                rows.append((r[1].strip(), ",".join(r[2:]).strip()))
        return rows
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        parts = line.split("|")
        if len(parts) >= 3:
            name, body = parts[-2].strip(), parts[-1].strip()
            if name:
                rows.append((name, body))
            continue
        idx = line.find(":")
        if 1 <= idx <= 50:
            name = line[:idx].strip()
            if name:
                rows.append((name, line[idx + 1:].strip()))
    return rows


def _read_rooms(paths):
    rooms = []
    for p in paths:
        with open(p, encoding="utf-8") as f:
            rooms.append(parse_messages(f.read()))
    return rooms


def _round(x):
    return round(x, 3)


def _bucket(msgs, min_rooms, min_count):
    """msgs: [(roomIndex, text)]"""
    n = len(msgs)
    if n == 0:
        return {"n": 0, "len": {"median": 0, "mean": 0, "p90": 0, "le5": 0, "ge30": 0},
                "rate": {k: 0 for k in ("formalEnd", "kk", "hh", "cry", "q", "excl", "tilde", "noPunct")},
                "oneWord": [], "endings": []}
    lens = sorted(len(m) for _, m in msgs)
    mid = n // 2
    median = lens[mid] if n % 2 else (lens[mid - 1] + lens[mid]) / 2

    def rate(pred):
        return _round(sum(1 for _, m in msgs if pred(m)) / n)

    def tokens(select):
        counts, rooms = {}, {}
        for r, m in msgs:
            t = select(m)
            if t is None:
                continue
            counts[t] = counts.get(t, 0) + 1
            rooms.setdefault(t, set()).add(r)
        kept = [(t, c) for t, c in counts.items() if len(rooms[t]) >= min_rooms and c >= min_count]
        kept.sort(key=lambda x: (-x[1], x[0]))
        return [{"t": t, "r": _round(c / n)} for t, c in kept[:10]]

    return {
        "n": n,
        "len": {"median": median, "mean": _round(sum(lens) / n), "p90": lens[min(n - 1, int(n * 0.9))],
                "le5": rate(lambda m: len(m) <= 5), "ge30": rate(lambda m: len(m) >= 30)},
        "rate": {
            "formalEnd": rate(lambda m: m.rstrip(_PUNCT + " ").endswith(_FORMAL)),
            "kk": rate(lambda m: "ㅋ" in m), "hh": rate(lambda m: "ㅎ" in m),
            "cry": rate(lambda m: "ㅠ" in m or "ㅜ" in m), "q": rate(lambda m: "?" in m),
            "excl": rate(lambda m: "!" in m), "tilde": rate(lambda m: "~" in m),
            "noPunct": rate(lambda m: not re.search(r"[.,!?~]", m)),
        },
        "oneWord": tokens(lambda m: m if m in ONE_WORD_WHITELIST else None),
        "endings": tokens(lambda m: m[-1] if m and m[-1] in ENDING_WHITELIST else None),
    }


def build_stats(paths, me, min_rooms=5, min_count=20):
    rooms = _read_rooms(paths)
    groups = {"all": [], "dm": [], "group": []}
    for i, rows in enumerate(rooms):
        kind = "dm" if len({s for s, _ in rows}) <= 2 else "group"
        for sender, body in rows:
            if sender == me and body:
                groups["all"].append((i, body))
                groups[kind].append((i, body))
    total = len(groups["all"])
    label = "낮음" if total < 200 else "보통" if total < 2000 else "높음"
    return {"schema": 1,
            "source": {"kind": "kakao-csv", "sampleCount": total, "roomCount": len(rooms)},
            "buckets": {k: _bucket(v, min_rooms, min_count) for k, v in groups.items()},
            "confidence": {"label": label}}


def _targets(pack):
    out = []
    for key in ("speechRules", "forbidden"):
        for i, v in enumerate(pack.get(key) or []):
            if isinstance(v, str):
                out.append((f"{key}[{i + 1}]", v))
    for i, ex in enumerate(pack.get("examples") or []):
        for key in ("situation", "reply"):
            if isinstance(ex, dict) and isinstance(ex.get(key), str):
                out.append((f"examples[{i + 1}].{key}", ex[key]))
    for key in ("personality", "oneLiner"):
        if isinstance(pack.get(key), str):
            out.append((key, pack[key]))
    return out


def check_pack(pack_path, csv_paths, me, overlap_chars=6):
    with open(pack_path, encoding="utf-8") as f:
        pack = json.load(f)
    rows = [r for room in _read_rooms(csv_paths) for r in room]
    haystack = "\n".join(re.sub(r"\s+", "", m) for _, m in rows)
    names = {s for s, _ in rows if s != me and len(s) >= 2}
    problems = []
    for where, sentence in _targets(pack):
        flat = re.sub(r"\s+", "", sentence)
        if len(flat) >= overlap_chars and any(
                flat[i:i + overlap_chars] in haystack for i in range(len(flat) - overlap_chars + 1)):
            problems.append(f"R2: {where} 이(가) 대화 원문과 {overlap_chars}글자 이상 겹침")
        if any(n in sentence for n in names):
            problems.append(f"R3: {where} 에 다른 발화자 이름이 들어 있음")
        if (re.search(r"01[016789][-\s]?\d{3,4}[-\s]?\d{4}", sentence)
                or re.search(r"[\w.+-]+@[\w-]+\.[\w.-]+", sentence)
                or re.search(r"\d(?:[-\s]?\d){9,}", sentence)):
            problems.append(f"R4: {where} 에 전화번호/이메일/긴 숫자가 들어 있음")
    return problems


def main(argv=None):
    ap = argparse.ArgumentParser(description="카톡 CSV 말투 집계 / 팩 검사")
    ap.add_argument("--csv", action="append", default=[])
    ap.add_argument("--me", required=True)
    ap.add_argument("--out")
    ap.add_argument("--min-rooms", type=int, default=5)
    ap.add_argument("--min-count", type=int, default=20)
    ap.add_argument("--check")
    ap.add_argument("--overlap-chars", type=int, default=6)
    a = ap.parse_args(argv)
    if a.check:
        problems = check_pack(a.check, a.csv, a.me, a.overlap_chars)
        if problems:
            print("\n".join(problems))
            return 1
        print("ok")
        return 0
    text = json.dumps(build_stats(a.csv, a.me, a.min_rooms, a.min_count), ensure_ascii=False, indent=2)
    if a.out:
        with open(a.out, "w", encoding="utf-8") as f:
            f.write(text + "\n")
    else:
        print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
