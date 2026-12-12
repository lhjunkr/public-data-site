#!/usr/bin/env python3
"""AI 입력 글의 기준 구현 (D-039 · D-042 ②, 12/12).

정책 1건의 원문 칸을 Gemini 에 보낼 글 하나로 묶는다. Java GuideInput.build() 가 이 함수와 한 글자도 다르지 않아야 한다.
정규화 · 안내 문구 빼기는 scripts/guide-gold-build.py 의 ai_input() 을 그대로 쓴다(정답 근거 검사와 같은 함수).

사용: python3 scripts/guide-ai-input.py
  → src/test/resources/guide/ai-input-2026-12-11.jsonl  (스냅숏 21건의 기대 결과, GuideTextTest 가 Java 결과와 비교)
"""
import importlib.util
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
RAW = ROOT / "docs/guide-gold/raw-2026-12-11.jsonl"
OUT = ROOT / "src/test/resources/guide/ai-input-2026-12-11.jsonl"

_spec = importlib.util.spec_from_file_location("gold", ROOT / "scripts/guide-gold-build.py")
gold = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(gold)

# Java GuideInput.FIELDS 와 같은 순서 · 같은 이름
FIELDS = [("title", "제목"), ("supervising_org", "주관 기관"), ("apply_period_text", "신청 기간"),
          ("apply_url", "신청 주소"), ("ref_url", "참고 주소"), ("description", "정책 설명"),
          ("support_content", "지원 내용"), ("apply_method", "신청 방법"), ("required_documents", "제출 서류"),
          ("extra_qualification", "추가 자격"), ("etc_matters", "기타"), ("earn_etc_cn", "소득 기타 조건")]


def build(d):
    blocks = []
    for col, name in FIELDS:
        v = gold.ai_input(d.get(col))
        if len(v) < 2:
            continue
        blocks.append(f"[{name}]\n{v}")
    return "\n\n".join(blocks)


def main():
    rows = [json.loads(l) for l in RAW.read_text(encoding="utf-8").splitlines() if l.strip()]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with OUT.open("w", encoding="utf-8") as f:
        for d in rows:
            removed = sum(gold.strip_service_notes(d.get(col))[1] for col, _ in FIELDS)
            f.write(json.dumps({"id": d["id"], "removed_lines": removed, "input": build(d)}, ensure_ascii=False) + "\n")
    print(f"{len(rows)}건 → {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
