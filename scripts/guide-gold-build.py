#!/usr/bin/env python3
"""정답 세트 검사 · 문서 만들기 (D-039 · 12/11 작성, 12/13 채점).

입력: docs/guide-gold/raw-2026-12-11.jsonl  원문 스냅숏 (scripts/guide-gold-export.sh 결과를 복사한 것)
      docs/guide-gold/gold-2026-12-11.json  정답 (원본 — 고칠 때는 이 파일을 고친다)
출력: docs/guide-gold/{id}.md · example-5210.md  사람이 읽는 원문 + 정답 (매번 다시 만듦)
      build/guide-gold-check.txt                검사 결과

검사 (12/13 AI 자동 검증기와 같은 기준 — 정답도 같은 잣대를 통과해야 채점 기준이 될 수 있다)
  1. 근거 일치: 모든 근거가 원문에 실제로 있는가 (정규화 · 정규화기 안내 문구 제거(D-042 ②) · 공백 제거 후 포함 검사)
  2. 숫자 일치: 값에 나온 숫자가 그 근거 안에 모두 있는가 ('2027년 3월 31일' ↔ '2027.03.31' 같은 표기 차이는 허용)
  3. 허용 값: 신청 방식 · 혜택 형태 · 질문의 통과 답
  4. 1년 금액: 금액을 쓰는 형태에만 있고, 근거의 금액 그대로이거나 월 금액 × 12
  5. 문체(경고만): 문장 칸은 해요체로 끝나는가 · 질문은 '?'로 끝나는가 · 한 줄 70자 이하
사용: python3 scripts/guide-gold-build.py   (문제가 있으면 끝에 목록 · 종료 코드 1)
"""
import html
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
DIR = ROOT / "docs/guide-gold"
RAW = DIR / "raw-2026-12-11.jsonl"
GOLD = DIR / "gold-2026-12-11.json"
REPORT = ROOT / "build/guide-gold-check.txt"

SOURCE_NAME = {"youth": "온통청년", "myhome": "마이홈", "kstartup": "K-Startup", "alio": "잡알리오", "cleaneye": "클린아이(지방공공기관)"}
RAW_FIELDS = [("description", "정책 설명"), ("support_content", "지원 내용 (공고형은 본문)"), ("apply_method", "신청 방법"),
              ("required_documents", "제출 서류"), ("extra_qualification", "추가 자격"), ("etc_matters", "기타"), ("earn_etc_cn", "소득 기타 조건")]
HAYSTACK = ["title", "supervising_org", "apply_period_text", "apply_url", "ref_url"] + [c for c, _ in RAW_FIELDS]

APPLY_MODES = {"ONLINE": "온라인", "OFFLINE": "방문 · 우편 · 이메일", "WAIT_NOTICE": "공고 대기", "USE_ONLY": "신청 없이 이용", "NONE": "할 일 없음"}
TYPES = {"CASH": "현금", "DISCOUNT": "감면 · 환급", "SAVINGS": "적립", "LOAN": "대출 · 보증", "SERVICE": "서비스", "HOUSING": "주택", "JOB": "채용"}
AMOUNT_TYPES = {"CASH", "DISCOUNT", "SAVINGS"}
LIST_FIELDS = [("contact", "연락처 · 방문처"), ("exclusion", "지원 제외 조건"), ("check_question", "확인 질문 (예/아니오)"),
               ("documents", "제출 서류"), ("form_tip", "입력칸 설명"), ("attach_caution", "첨부 주의"),
               ("pre_submit", "제출 전 확인"), ("result_announce", "결과 발표"), ("conflict_hint", "중복 불가 · 차감")]
SENTENCE_FIELDS = {"exclusion", "attach_caution", "pre_submit", "result_announce", "conflict_hint"}
DOTS = str.maketrans({"‧": "·", "ㆍ": "·", "･": "·", "∙": "·", "・": "·"})

# D-042 ②: 찾아가 정규화기가 원문에 덧붙인 안내 문구 — 원문이 아니므로 AI 입력 · 근거 검사에서 줄 단위로 뺀다(화면 표시는 그대로).
# 출처: MyhomeNormalizer.QUALIFICATION_NOTICE · AMOUNT_NOTICE, AlioNormalizer · CleaneyeNormalizer 의 line(...) 호출.
# 12/12 Java 구현은 이 문자열을 따로 적지 말고 정규화기 상수를 그대로 참조할 것(한쪽만 바뀌는 것 방지).
SERVICE_NOTES = (
    "입주 자격(나이 · 소득 · 자산 · 무주택 여부 등)은 모집공고문에서 확인해야 합니다.",
    "안내: 입주 자격(나이 · 소득 · 자산 · 무주택 여부 등)은 모집공고문에서 확인해야 합니다.",
    "금액 안내: 금액은 마이홈이 제공하는 값이며, 주택형(면적)에 따라 다를 수 있으니 모집공고문에서 확인하십시오.",
    "전형 절차 · 문의: 잡알리오 공고 원문에서 확인",
    "접수 방법 · 문의: 클린아이 공고 원문에서 확인",
)


def normalize(text):
    """원문 정규화 — 12/13 근거 일치 검사도 같은 규칙.
    글자 그대로 저장된 \\n \\r \\t \\" (역슬래시 + 글자) → 줄바꿈 · 없앰 · 공백 · 따옴표, HTML 기호 → 글자, 가운뎃점 변형 → '·'."""
    if text is None:
        return ""
    t = str(text).replace('\\"', '"').replace("\\r", "").replace("\\n", "\n").replace("\\t", " ").replace("\r", "")
    return html.unescape(html.unescape(t)).translate(DOTS).strip()


def strip_service_notes(text):
    """정규화한 원문에서 SERVICE_NOTES와 똑같은 줄을 뺀다(앞뒤 공백 무시). 뺀 줄 수도 돌려준다."""
    kept, removed = [], 0
    for line in normalize(text).split("\n"):
        if line.strip() in SERVICE_NOTES:
            removed += 1
        else:
            kept.append(line)
    return "\n".join(kept).strip(), removed


def ai_input(text):
    """AI가 받는 원문 칸 = 정규화 + 정규화기 안내 문구 제거."""
    return strip_service_notes(text)[0]


def squeeze(text):
    return re.sub(r"\s+", "", normalize(text))


def numbers(text):
    t = re.sub(r"(?<=\d),(?=\d{3})", "", normalize(text))
    return {str(int(n)) for n in re.findall(r"\d+", t)}


def money(text):
    """근거 속 금액(원): '10만원' → 100000, '39,840원' → 39840."""
    t = re.sub(r"(?<=\d),(?=\d{3})", "", normalize(text))
    out = set()
    for num, unit in re.findall(r"(\d+(?:\.\d+)?)\s*(만\s*원|원)", t):
        out.add(round(float(num) * (10000 if "만" in unit else 1)))
    return out


def as_list(ev):
    return [ev] if isinstance(ev, str) else list(ev or [])


def check_policy(g, raw, errors, warnings):
    pid = g["id"]
    hay = "".join(squeeze(ai_input(raw.get(k))) for k in HAYSTACK)

    def ev_ok(field, evs, value=None):
        evs = as_list(evs)
        if value is not None and not evs:
            errors.append(f"{pid} {field}: 근거 없음 — '{value}'")
        for e in evs:
            if squeeze(e) not in hay:
                errors.append(f"{pid} {field}: 근거가 원문에 없음 — '{e}'")
        if value:
            missing = numbers(value) - set().union(*[numbers(e) for e in evs]) if evs else numbers(value)
            if missing:
                errors.append(f"{pid} {field}: 값의 숫자 {sorted(missing)}가 근거에 없음 — '{value}'")
            if len(value) > 70:
                warnings.append(f"{pid} {field}: 70자 초과({len(value)}자) — '{value}'")

    ev_ok("program_name", g["program_name"]["evidence"], g["program_name"]["value"])
    am = g["apply_mode"]
    for v in am["values"]:
        if v not in APPLY_MODES:
            errors.append(f"{pid} apply_mode: 허용 값 아님 — {v}")
    if am["values"] and not am["evidence"]:
        errors.append(f"{pid} apply_mode: 근거 없음")
    ev_ok("apply_mode", am["evidence"])
    b = g["benefit"]
    for t in b["types"]:
        if t not in TYPES:
            errors.append(f"{pid} benefit: 허용 형태 아님 — {t}")
    ev_ok("benefit", b["evidence"], b["summary"])
    if b["annual_krw"] is not None:
        if not set(b["types"]) & AMOUNT_TYPES:
            errors.append(f"{pid} benefit: 금액을 쓰지 않는 형태({b['types']})에 1년 금액이 있음")
        amounts = set().union(*[money(e) for e in as_list(b["evidence"])])
        a = b["annual_krw"]
        if a not in amounts and (a % 12 or a // 12 not in amounts):
            errors.append(f"{pid} benefit: 1년 금액 {a}이 근거 금액 그대로도, 월 금액 × 12도 아님 (근거 금액 {sorted(amounts)})")
    for key, _ in LIST_FIELDS:
        for item in g[key]:
            ev_ok(key, item["evidence"], item["value"])
            if key == "check_question":
                if item.get("pass") not in ("예", "아니오"):
                    errors.append(f"{pid} check_question: 통과 답은 예/아니오 — {item.get('pass')}")
                if not item["value"].rstrip(")").rstrip().endswith("?") and "?" not in item["value"]:
                    warnings.append(f"{pid} check_question: '?'로 끝나지 않음 — '{item['value']}'")
            if key in SENTENCE_FIELDS and not re.search(r"요(\([^)]*\))?$", item["value"]):
                warnings.append(f"{pid} {key}: 해요체로 끝나지 않음 — '{item['value']}'")
    for f in g["unsure"]:
        if f not in {"program_name", "apply_mode", "benefit"} | {k for k, _ in LIST_FIELDS}:
            errors.append(f"{pid} unsure: 없는 칸 이름 — {f}")


def link_type(d):
    a, r = bool(d.get("apply_url")), bool(d.get("ref_url"))
    return {(True, True): "신청 주소 + 참고 주소", (True, False): "신청 주소만", (False, True): "참고 주소만", (False, False): "링크 없음"}[(a, r)]


def fmt_ev(evs):
    evs = as_list(evs)
    return " / ".join(f"`{normalize(e)}`" for e in evs) if evs else "—"


def render(g, d):
    pid, example = g["id"], g["set"] == "example"
    unsure = set(g["unsure"])
    mark = lambda k: " ⚠ 확인 필요" if k in unsure else ""
    title = normalize(d["title"])
    L = [f"# {'작성 예시' if example else '정답'} · {pid} {title}", "",
         "> 자동 생성 파일 — 고칠 때는 `gold-2026-12-11.json`을 고치고 `python3 scripts/guide-gold-build.py`를 다시 실행합니다.", "",
         f"- 출처: {SOURCE_NAME.get(d['source'], d['source'])} (`{d['source']}`) · 칩: `{d.get('chips') or '-'}` · 링크: {link_type(d)}",
         f"- 주관 기관: {d.get('supervising_org') or '없음'} · 나이 칸: {d.get('min_age')} ~ {d.get('max_age')}",
         f"- 신청 기간: {d.get('apply_period_text') or '없음'}",
         f"- 신청 주소: {d.get('apply_url') or '없음'}",
         f"- 참고 주소: {d.get('ref_url') or '없음'}",
         f"- 원문 시점: 운영 DB {d['exported_at'][:16]} (정책 갱신 {d['updated_at'][:16]}) · 스냅숏 `raw-2026-12-11.jsonl`",
         "- 작성: Claude (2026-12-11) · 사람 검수: 표본(README '작성 경위')", "",
         "# 원문 (AI가 받는 것과 같은 칸)", ""]
    empty, notes = [], 0
    for col, name in RAW_FIELDS:
        v, removed = strip_service_notes(d.get(col))
        notes += removed
        if len(v) < 2:
            empty.append(name)
            continue
        L += [f"## {name} `{col}` ({len(v)}자)", "", "```text", v, "```", ""]
    L.append(f"비어 있는 칸: {', '.join(empty) if empty else '없음'}")
    if notes:
        L.append(f"AI 입력에서 뺀 정규화기 안내 문구: {notes}줄 (D-042 ②, 화면에는 그대로 보임)")
    L += ["", "---", "", "# 정답", ""]
    pn = g["program_name"]
    L += [f"## 사업명(검색어) `program_name`{mark('program_name')}", f"- **{pn['value']}**", f"  - 근거: {fmt_ev(pn['evidence'])}", ""]
    am = g["apply_mode"]
    vals = " · ".join(f"{v}({APPLY_MODES[v]})" for v in am["values"]) or "없음(방법 미상)"
    L += [f"## 신청 방식 `apply_mode`{mark('apply_mode')}", f"- **{vals}**", f"  - 근거: {fmt_ev(am['evidence'])}", ""]
    b = g["benefit"]
    L += [f"## 혜택 · 1년 금액 `benefit`{mark('benefit')}",
          f"- 형태: **{' · '.join(f'{t}({TYPES[t]})' for t in b['types'])}**",
          f"- 화면 한 줄: **{b['summary']}**",
          f"- 1년 금액(원): **{b['annual_krw'] if b['annual_krw'] is not None else '없음'}** — {b['calc']}",
          f"  - 근거: {fmt_ev(b['evidence'])}", ""]
    for key, name in LIST_FIELDS:
        L.append(f"## {name} `{key}`{mark(key)}")
        if not g[key]:
            L += ["- 없음", ""]
            continue
        for i, item in enumerate(g[key], 1):
            extra = []
            if key == "check_question":
                extra.append(f"통과: {item['pass']}")
            if key == "documents":
                if item.get("options"):
                    extra.append(f"옵션: {item['options']}")
                if item.get("condition"):
                    extra.append(f"조건: {item['condition']}")
            L.append(f"{i}. **{item['value']}**" + (f" ({' · '.join(extra)})" if extra else ""))
            L.append(f"   - 근거: {fmt_ev(item['evidence'])}")
        L.append("")
    L += ["## 메모 (채점 때 참고)"] + [f"- {m}" for m in g["memo"]] + [""]
    return "\n".join(L)


def main():
    raws = {json.loads(l)["id"]: json.loads(l) for l in RAW.read_text(encoding="utf-8").splitlines() if l.strip()}
    gold = json.loads(GOLD.read_text(encoding="utf-8"))
    errors, warnings = [], []
    stats = {k: 0 for k in ["program_name", "apply_mode", "benefit_amount"] + [k for k, _ in LIST_FIELDS]}
    items = unsure = 0
    for g in gold["policies"]:
        d = raws[g["id"]]
        check_policy(g, d, errors, warnings)
        name = "example-5210.md" if g["set"] == "example" else f"{g['id']}.md"
        (DIR / name).write_text(render(g, d), encoding="utf-8")
        if g["set"] != "gold":
            continue
        stats["program_name"] += 1
        stats["apply_mode"] += bool(g["apply_mode"]["values"])
        stats["benefit_amount"] += g["benefit"]["annual_krw"] is not None
        for k, _ in LIST_FIELDS:
            stats[k] += bool(g[k])
            items += len(g[k])
        unsure += len(g["unsure"])
    n = sum(1 for g in gold["policies"] if g["set"] == "gold")
    lines = [f"정답 세트 {n}개 + 예시 {len(gold['policies']) - n}개 · 목록 항목 {items}개 · 확인 필요 칸 {unsure}개",
             "칸별 '값 있음' 정책 수(나머지는 정답이 '없음' → AI가 값을 내면 '지어냄'):",
             "  " + " · ".join(f"{k} {v}/{n}" for k, v in stats.items()),
             f"오류 {len(errors)}개 · 경고 {len(warnings)}개"] + [f"[오류] {e}" for e in errors] + [f"[경고] {w}" for w in warnings]
    REPORT.parent.mkdir(exist_ok=True)
    REPORT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
