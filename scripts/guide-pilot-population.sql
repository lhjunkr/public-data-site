-- 12/12 Gemini 파일럿 — 전체 비용 추정용 모집단 (D-039). 운영 DB 에서 읽기만 한다.
-- 출처별 정책 수와 'AI 에 보내는 칸'(guide.GuideInput.FIELDS 12칸)의 원문 글자 수 평균 · 최대.
-- 12/14 배치 대상과 같은 조건: 활성 · 숨김 아님 · 청소년만 받는 정책 제외.
-- GuidePilot 이 '입력 토큰 = 고정분 + 1자당 토큰 × 원문 글자'를 표본으로 맞춘 뒤 여기에 곱한다.
-- 결과: docs/guide-pilot/population-2026-12-12.tsv (mysql -B, 첫 줄은 칼럼 이름)
SELECT t.source, COUNT(*) AS n, ROUND(AVG(t.raw_chars), 1) AS avg_raw_chars, MAX(t.raw_chars) AS max_raw_chars
FROM (
    SELECT p.source,
           CHAR_LENGTH(COALESCE(p.title, ''))
             + CHAR_LENGTH(COALESCE(p.supervising_org, ''))
             + CHAR_LENGTH(COALESCE(p.apply_period_text, ''))
             + CHAR_LENGTH(COALESCE(p.apply_url, ''))
             + CHAR_LENGTH(COALESCE(p.ref_url, ''))
             + CHAR_LENGTH(COALESCE(p.description, ''))
             + CHAR_LENGTH(COALESCE(p.support_content, ''))
             + CHAR_LENGTH(COALESCE(p.apply_method, ''))
             + CHAR_LENGTH(COALESCE(p.required_documents, ''))
             + CHAR_LENGTH(COALESCE(p.extra_qualification, ''))
             + CHAR_LENGTH(COALESCE(p.etc_matters, ''))
             + CHAR_LENGTH(COALESCE(p.earn_etc_cn, '')) AS raw_chars
    FROM policy p
    WHERE p.active = TRUE AND p.hidden = FALSE
      AND COALESCE(p.max_age, 0) NOT BETWEEN 1 AND 17
) t
GROUP BY t.source
ORDER BY t.source;
