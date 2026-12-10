-- 신청 완주 가이드: 출처별 원문 칸 채움률 · 민감 후보 (12/10, D-039 · D-041). 읽기만 한다.
-- 대상: 활성 · 숨김 아님. '채움' = 앞뒤 공백을 뺀 길이가 2글자 이상.
-- 채움률이 낮은 칸은 AI도 근거 문장을 찾지 못해 '원문 그대로'로 나간다(근거 일치 검사).

-- 1. 출처별 원문 칸 채움률(%)과 평균 글자 수
SELECT p.source,
       COUNT(*) AS n,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.support_content, ''))) >= 2), 1)     AS support_pct,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.apply_method, ''))) >= 2), 1)        AS method_pct,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.required_documents, ''))) >= 2), 1)  AS docs_pct,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.extra_qualification, ''))) >= 2), 1) AS extra_pct,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.etc_matters, ''))) >= 2), 1)         AS etc_pct,
       ROUND(100 * AVG(COALESCE(p.apply_url, '') LIKE 'http%'), 1)                       AS url_pct,
       ROUND(AVG(NULLIF(CHAR_LENGTH(TRIM(COALESCE(p.support_content, ''))), 0)))         AS support_len,
       ROUND(AVG(NULLIF(CHAR_LENGTH(TRIM(COALESCE(p.required_documents, ''))), 0)))      AS docs_len
FROM policy p
WHERE p.active = TRUE AND p.hidden = FALSE
GROUP BY p.source
ORDER BY n DESC;

-- 2. 규칙 4(D-041) 민감 후보: '건강' 칩(welfare.health) 또는 제목 키워드
--    → 여정 · 즐겨찾기를 서버에 저장하지 않을 대상. 넓게 잡는 쪽이 안전(걸려도 브라우저 저장으로는 동작)
WITH sens AS (
    SELECT p.source,
           EXISTS (SELECT 1 FROM policy_category c
                   WHERE c.policy_id = p.id AND c.category_code = 'welfare.health') AS by_chip,
           p.title REGEXP '심리|마음건강|마음투자|마음돌봄|정신건강|정신질환|우울|중독|자살|치료|의료비|의료급여|진료|건강검진|난임|장애인' AS by_word
    FROM policy p
    WHERE p.active = TRUE AND p.hidden = FALSE
)
SELECT source, SUM(by_chip) AS by_chip, SUM(by_word) AS by_word, SUM(by_chip OR by_word) AS total
FROM sens
GROUP BY source
ORDER BY total DESC;

-- 3. 키워드로만 걸린 제목 30개 (잘못 걸린 것 확인용)
SELECT p.id, p.source, LEFT(p.title, 60) AS title
FROM policy p
WHERE p.active = TRUE AND p.hidden = FALSE
  AND p.title REGEXP '심리|마음건강|마음투자|마음돌봄|정신건강|정신질환|우울|중독|자살|치료|의료비|의료급여|진료|건강검진|난임|장애인'
  AND NOT EXISTS (SELECT 1 FROM policy_category c
                  WHERE c.policy_id = p.id AND c.category_code = 'welfare.health')
ORDER BY p.view_count DESC
LIMIT 30;

-- 5. 규칙 1(D-041) 영향: 만 18세 미만 나이로 저장된 알림 구독 수(상태별). 0이면 그대로, 1 이상이면 처리 방법을 정한다
--    (12/10 첫 측정은 19세 미만 기준 0건, 같은 날 기준을 18세로 조정)
SELECT status, COUNT(*) AS under_19
FROM subscription
WHERE age < 18
GROUP BY status;
SELECT COUNT(*) AS under_18_total FROM subscription WHERE age < 18;

-- 6. 5단계(신청하러 가기) 링크: 신청 주소 · 참고 주소 유무 조합(출처별)과 그때 신청 방법 칸이 있는 비율
SELECT p.source,
       (COALESCE(p.apply_url, '') LIKE 'http%') AS has_apply,
       (COALESCE(p.ref_url, '') LIKE 'http%')   AS has_ref,
       COUNT(*) AS n,
       ROUND(100 * AVG(CHAR_LENGTH(TRIM(COALESCE(p.apply_method, ''))) >= 2), 1) AS method_pct
FROM policy p
WHERE p.active = TRUE AND p.hidden = FALSE
GROUP BY p.source, has_apply, has_ref
ORDER BY p.source, has_apply DESC, has_ref DESC;

-- 7. 실제로 열게 될 링크(신청 주소, 없으면 참고 주소)의 도메인 상위 30 → 12/14 신청 사이트 템플릿 후보
SELECT REGEXP_REPLACE(LOWER(SUBSTRING_INDEX(SUBSTRING_INDEX(SUBSTRING_INDEX(x.link, '://', -1), '/', 1), ':', 1)), '^www\\.', '') AS host,
       COUNT(*) AS n,
       GROUP_CONCAT(DISTINCT x.source ORDER BY x.source) AS sources
FROM (
    SELECT p.source,
           CASE WHEN p.apply_url LIKE 'http%' THEN p.apply_url
                WHEN p.ref_url LIKE 'http%' THEN p.ref_url END AS link
    FROM policy p
    WHERE p.active = TRUE AND p.hidden = FALSE
) x
WHERE x.link IS NOT NULL
GROUP BY host
ORDER BY n DESC
LIMIT 30;

-- 8. 민감 키워드별 건수(출처별) — 오탐이 몰린 키워드를 찾아 12/14 V17 계산 규칙을 정한다
SELECT p.source,
       SUM(LOCATE('심리', p.title) > 0) AS `심리`,
       SUM(LOCATE('마음건강', p.title) > 0) AS `마음건강`,
       SUM(LOCATE('마음투자', p.title) > 0) AS `마음투자`,
       SUM(LOCATE('마음돌봄', p.title) > 0) AS `마음돌봄`,
       SUM(LOCATE('정신건강', p.title) > 0) AS `정신건강`,
       SUM(LOCATE('정신질환', p.title) > 0) AS `정신질환`,
       SUM(LOCATE('우울', p.title) > 0) AS `우울`,
       SUM(LOCATE('중독', p.title) > 0) AS `중독`,
       SUM(LOCATE('자살', p.title) > 0) AS `자살`,
       SUM(LOCATE('치료', p.title) > 0) AS `치료`,
       SUM(LOCATE('의료비', p.title) > 0) AS `의료비`,
       SUM(LOCATE('의료급여', p.title) > 0) AS `의료급여`,
       SUM(LOCATE('진료', p.title) > 0) AS `진료`,
       SUM(LOCATE('건강검진', p.title) > 0) AS `건강검진`,
       SUM(LOCATE('난임', p.title) > 0) AS `난임`,
       SUM(LOCATE('장애인', p.title) > 0) AS `장애인`
FROM policy p
WHERE p.active = TRUE AND p.hidden = FALSE
GROUP BY p.source
ORDER BY p.source;

-- 9. 나이 하한 분포 — 규칙 1(D-041) 기준 나이를 정하는 근거. 0 또는 NULL 은 그쪽 경계 없음(D-015)
SELECT source, COUNT(*) AS n,
       SUM(min_age = 18) AS from_18,
       SUM(min_age BETWEEN 1 AND 17) AS from_under18,
       SUM(max_age BETWEEN 1 AND 18) AS only_under19
FROM policy
WHERE active = TRUE AND hidden = FALSE
GROUP BY source;
