"""extract_self_style.py 의 테스트. 실행: python3 -m unittest discover -s scripts -p 'test_*.py'"""
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "extract_self_style.py")
sys.path.insert(0, HERE)
import extract_self_style as ess  # noqa: E402

KAKAO_CSV = """Date,User,Message
2026-11-01 10:00:00,"허동운","ㅇㅇ"
2026-11-01 10:00:05,"민수","밥 먹었어?"
2026-11-01 10:00:09,"허동운","아직"
2026-11-01 10:01:00,"허동운","ㅋㅋㅋ 헐"
2026-11-01 10:02:00,"민수","내 번호 010-1234-5678 저장해"
2026-11-01 10:03:00,"허동운","넹 알겠어요"
2026-11-01 10:04:00,"허동운","오늘 회의는 세 시에 시작하는 걸로 하자"
"""

GROUP_CSV = """Date,User,Message
2026-11-02 09:00:00,"허동운","굿"
2026-11-02 09:00:10,"지우","ㅋㅋ"
2026-11-02 09:00:20,"수아","ㅇㅋ"
2026-11-02 09:00:30,"허동운","ㅇㅇ"
"""


def write(dirpath, name, text):
    path = os.path.join(dirpath, name)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    return path


class ParseTest(unittest.TestCase):
    def test_reads_kakao_csv_and_app_line_formats(self):
        rows = ess.parse_messages(KAKAO_CSV)
        self.assertEqual(7, len(rows))
        self.assertEqual(("허동운", "ㅇㅇ"), rows[0])
        self.assertEqual(("민수", "밥 먹었어?"), rows[1])
        lines = ess.parse_messages("2026-04-02 12:00 | 민수 | 첫 메시지\n지우: 두 번째\n잘못된 줄\n")
        self.assertEqual([("민수", "첫 메시지"), ("지우", "두 번째")], lines)


class StatsTest(unittest.TestCase):
    def test_stats_are_numbers_only_and_split_dm_and_group(self):
        with tempfile.TemporaryDirectory() as d:
            a = write(d, "dm.csv", KAKAO_CSV)
            b = write(d, "group.csv", GROUP_CSV)
            out = ess.build_stats([a, b], me="허동운", min_rooms=1, min_count=1)
        self.assertEqual(1, out["schema"])
        self.assertEqual(7, out["buckets"]["all"]["n"])
        self.assertEqual(5, out["buckets"]["dm"]["n"])
        self.assertEqual(2, out["buckets"]["group"]["n"])
        self.assertEqual(2, out["source"]["roomCount"])
        text = json.dumps(out, ensure_ascii=False)
        self.assertNotIn("민수", text)
        self.assertNotIn("010-1234-5678", text)
        self.assertNotIn("오늘 회의는 세 시에", text)
        self.assertNotIn(os.path.basename(a), text)
        self.assertGreater(out["buckets"]["all"]["rate"]["formalEnd"], 0)

    def test_token_lists_respect_k_anonymity(self):
        with tempfile.TemporaryDirectory() as d:
            a = write(d, "dm.csv", KAKAO_CSV)
            b = write(d, "group.csv", GROUP_CSV)
            strict = ess.build_stats([a, b], me="허동운", min_rooms=2, min_count=2)
            loose = ess.build_stats([a, b], me="허동운", min_rooms=1, min_count=1)
        strict_words = [w["t"] for w in strict["buckets"]["all"]["oneWord"]]
        self.assertEqual(["ㅇㅇ"], strict_words)
        loose_words = [w["t"] for w in loose["buckets"]["all"]["oneWord"]]
        self.assertIn("굿", loose_words)
        self.assertTrue(all(t in ess.ONE_WORD_WHITELIST for t in loose_words))


class CheckTest(unittest.TestCase):
    def _pack(self, d, examples, notice="집계로 만든 팩"):
        pack = {"id": "heo-dongun", "displayName": "허동운", "kind": "self", "speechRules": ["짧게"],
                "examples": [{"situation": s, "reply": r} for s, r in examples], "forbidden": [], "notice": notice}
        return write(d, "heo-dongun.json", json.dumps(pack, ensure_ascii=False))

    def test_check_passes_for_newly_written_examples(self):
        with tempfile.TemporaryDirectory() as d:
            csv = write(d, "dm.csv", KAKAO_CSV)
            pack = self._pack(d, [("밥 먹자고 함", "ㅇㅋ 어디"), ("늦는다고 함", "ㅇㅇ 천천히")])
            self.assertEqual([], ess.check_pack(pack, [csv], me="허동운", overlap_chars=6))

    def test_check_flags_copied_text_names_and_numbers(self):
        with tempfile.TemporaryDirectory() as d:
            csv = write(d, "dm.csv", KAKAO_CSV)
            pack = self._pack(d, [
                ("회의 얘기", "오늘 회의는 세 시에 시작"),
                ("친구 얘기", "민수한테 물어봐"),
                ("연락처", "010-9999-8888 로 해"),
            ])
            problems = ess.check_pack(pack, [csv], me="허동운", overlap_chars=6)
        kinds = sorted({p.split(":")[0] for p in problems})
        self.assertEqual(["R2", "R3", "R4"], kinds)

    def test_cli_check_exit_code(self):
        with tempfile.TemporaryDirectory() as d:
            csv = write(d, "dm.csv", KAKAO_CSV)
            pack = self._pack(d, [("회의 얘기", "오늘 회의는 세 시에 시작")])
            bad = subprocess.run([sys.executable, SCRIPT, "--check", pack, "--csv", csv, "--me", "허동운"],
                                 capture_output=True, text=True)
            self.assertEqual(1, bad.returncode)
            out_file = os.path.join(d, "style.json")
            ok = subprocess.run([sys.executable, SCRIPT, "--csv", csv, "--me", "허동운", "--out", out_file,
                                 "--min-rooms", "1", "--min-count", "1"], capture_output=True, text=True)
            self.assertEqual(0, ok.returncode, ok.stderr)
            with open(out_file, encoding="utf-8") as f:
                self.assertEqual(5, json.load(f)["buckets"]["all"]["n"])


if __name__ == "__main__":
    unittest.main()
