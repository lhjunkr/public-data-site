#!/usr/bin/env python3
"""12/11 서류 사전 초안 측정 (D-039 4단계 · V17 document_master).

입력: build/guide-docs-raw.tsv (scripts/guide-docs-export.sql 결과, 서류 칸 원문 1,683건)
      docs/guide-dictionary/documents.tsv (서류 사전 초안 — 사람이 관리)
출력: 화면 + build/guide-docs-freq.txt
  1. 사전 항목별 언급 정책 수(출처별)
  2. 사전 연결률 = 서류 이름처럼 보이는 조각 중 사전에 연결된 비율 (12/13 '사전 연결' 검사의 예상 상한)
  3. 연결 안 된 조각 상위 40개 → 사전에 더할 후보

연결 방법: 원문을 정규화(글자 그대로의 \\n · \\r, HTML 기호)하고 공백을 지운 뒤, 항목의 pattern(정규식)으로 찾는다.
겹치면 긴 것 우선, 길이가 같으면 표에서 위에 있는 항목 우선(예: '사업계획서'는 '계획서'보다 먼저).
사용: python3 scripts/guide-docs-freq.py
"""
import collections
import csv
import html
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parent.parent
RAW = ROOT / "build/guide-docs-raw.tsv"
DICT = ROOT / "docs/guide-dictionary/documents.tsv"
OUT = ROOT / "build/guide-docs-freq.txt"

SPLIT = re.compile(r"[\n,，;]|(?<![가-힣])[0-9]{1,2}[.)]|[①-⑳]|[□■○●◦ㅇ▪▶◎◇◆►]|(?:^|\s)[-*※•]\s?")
DOC_WORDS = re.compile(r"증명|확인서|등본|초본|사본|계약서|신청서|동의서|서약서|영수증|통장|신분증|이력서|소개서|지원서|원서|"
                       r"계획서|기술서|명부|내역|등록증|위임장|성적표|자격증|면허증|체크리스트|포트폴리오|신고서|보증서|진단서|소견서|번호증")
NOT_DOC = re.compile(r"참조|참고|문의|해당없음|공고|홈페이지|첨부파일|확인바람|별도")


DOTS = str.maketrans({"‧": "·", "ㆍ": "·", "･": "·", "∙": "·", "・": "·"})


def normalize(text):
    """scripts/guide-gold-build.py normalize()와 같은 규칙: 글자 그대로의 \\n \\r \\t \\" → 줄바꿈 · 없앰 · 공백 · 따옴표, HTML 기호 → 글자, 가운뎃점 변형 → '·'."""
    t = text.replace("\\\\", "\\")  # mysql -B 가 두 번 감싼 역슬래시를 하나로 (TSV 내보내기 전용)
    t = t.replace('\\"', '"').replace("\\r", "").replace("\\n", "\n").replace("\\t", " ").replace("\r", "")
    return html.unescape(html.unescape(t)).translate(DOTS)


def squeeze(text):
    return re.sub(r"[ \t 　]+", "", text)


def load_dict():
    with DICT.open(encoding="utf-8") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    for order, r in enumerate(rows):
        r["order"] = order
        r["re"] = re.compile(r["pattern"])
    return rows


INNER_PAREN = re.compile(r"\([^()]{1,8}\)")


def find(text, entries):
    """원문 그대로 + 이름 중간 괄호를 뺀 것('재학(휴학)증명서' → '재학증명서') 둘 다 찾아 항목 code 집합."""
    t = squeeze(text)
    return {e["code"] for _, _, e in matches(t, entries)} | {e["code"] for _, _, e in matches(INNER_PAREN.sub("", t), entries)}


def matches(text, entries):
    """겹치지 않게 고른 (시작, 끝, 항목) 목록. 긴 것 우선, 같은 길이면 표 순서."""
    found = [(m.start(), m.end(), e) for e in entries for m in e["re"].finditer(text) if m.end() > m.start()]
    found.sort(key=lambda x: (-(x[1] - x[0]), x[2]["order"]))
    taken, used = [], [False] * (len(text) + 1)
    for s, e, ent in found:
        if any(used[s:e]):
            continue
        for i in range(s, e):
            used[i] = True
        taken.append((s, e, ent))
    return taken


def main():
    entries = load_dict()
    with RAW.open(encoding="utf-8") as f:
        raw = list(csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE))[1:]
    by_source = collections.Counter(r[1] for r in raw)
    hit_rows = collections.defaultdict(collections.Counter)
    seg_total = seg_hit = 0
    unmatched = collections.Counter()
    rows_with_hit = rows_with_doc = 0
    seg_codes = []  # 서류 이름 조각마다 연결된 code 집합 → 상위 N개만 둘 때의 연결률
    for pid, source, text in raw:
        t = normalize(text)
        row_hit = set()
        row_doc = False
        for seg in SPLIT.split(t):
            if not seg:
                continue
            s = squeeze(re.sub(r"\([^)]*\)|\[[^\]]*\]|【[^】]*】|「|」|『|』", "", seg)).strip(".:-·*※'\"‘’“”")
            s = re.sub(r"(?:각)?\d+부$|원본$|사본1부$", "", s)
            if not (2 <= len(s) <= 40) or not DOC_WORDS.search(s) or (NOT_DOC.search(s) and len(s) > 12):
                continue
            seg_total += 1
            row_doc = True
            m = find(seg, entries)
            seg_codes.append(m)
            if m:
                seg_hit += 1
                row_hit.update(m)
            else:
                unmatched[s] += 1
        # 조각으로 못 나눈 긴 문장 속 서류도 정책 단위로는 센다
        row_hit.update(find(t, entries))
        for code in row_hit:
            hit_rows[code][source] += 1
        rows_with_hit += bool(row_hit)
        rows_with_doc += row_doc or bool(row_hit)

    lines = [f"서류 칸 원문 {len(raw)}건 ({', '.join(f'{k} {v}' for k, v in by_source.items())}) · 사전 {len(entries)}개",
             f"사전 연결률(서류 이름 조각): {seg_hit}/{seg_total} = {seg_hit / seg_total:.1%}",
             f"사전 항목이 1개 이상 나온 정책: {rows_with_hit}/{len(raw)} = {rows_with_hit / len(raw):.1%}"
             f" (서류 이름이 하나라도 있는 정책 {rows_with_doc}건 기준 {rows_with_hit / rows_with_doc:.1%},"
             " 나머지는 '공고문 참조' · '별도 문의' · '해당 없음' 같은 문장뿐)"]
    ranked = sorted(entries, key=lambda e: -sum(hit_rows[e["code"]].values()))
    curve = []
    for n in (10, 20, 30, 40, 50, len(ranked)):
        top = {e["code"] for e in ranked[:n]}
        covered = sum(bool(c & top) for c in seg_codes)
        curve.append(f"상위 {n}개 {covered / seg_total:.1%}")
    lines += ["사전 크기별 연결률: " + " · ".join(curve),
              "", "== 1. 항목별 언급 정책 수 (많은 순)", "순위\t정책 수\tyouth\tcleaneye\t분류\tcode\t이름"]
    for i, e in enumerate(ranked, 1):
        c = hit_rows[e["code"]]
        lines.append(f"{i}\t{sum(c.values())}\t{c['youth']}\t{c['cleaneye']}\t{e['doc_class']}\t{e['code']}\t{e['canonical_name']}")
    lines += ["", "== 2. 연결 안 된 서류 이름 조각 상위 40 (사전 추가 후보)"]
    lines += [f"{v}\t{k}" for k, v in unmatched.most_common(40)]
    text = "\n".join(lines)
    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text(text + "\n", encoding="utf-8")
    print(text)


if __name__ == "__main__":
    main()
