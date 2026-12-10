-- 신청 완주 가이드: 정답 세트 후보 v2 (12/10 1차 결과 반영 → 12/11에 20개를 사람이 직접 작성, AI 채점용). 읽기만 한다.
-- 1차에서 고친 점
--   · 신청 주소가 없는 정책도 넣음 — 온통청년은 약 70%가 신청 주소 없음(참고 주소 · 신청 방법 원문으로 가야 하는 경우도 채점해야 함)
--   · 대출 · 보증은 따로 뽑음 — 1차는 온통청년 15개 중 4개가 대출이었음(금액 순위에서 빠지는 유형)
--   · 제목에 '마감]'이 있는 정책 · 한글이 없는 제목(외국인 대상 영문 공고) 제외
--   · 마이홈은 같은 공고(제목 ' · ' 앞부분)에서 1개만 — 1차는 같은 공고의 단지 2개가 나옴
--   · 채용은 청년 · 신입 · 인턴 · 체험형 공고 우선 — 1차는 약사 · 의사 채용이 나옴
-- 묶음: A 온통청년 현금성 · 서비스(탭마다 5) · B 온통청년 대출 · 보증(3) · C 원문 빈약(5) · D 마이홈(4) · E K-Startup(4) · F 채용(출처마다 4)
-- 제외: 비활성 · 숨김 · 마감 지남 · 민감 후보(규칙 4)
WITH demand AS (
    SELECT CAST(dim AS UNSIGNED) AS policy_id, SUM(cnt) AS go_30d
    FROM usage_daily
    WHERE metric = 'apply' AND stat_date >= CURDATE() - INTERVAL 30 DAY
    GROUP BY dim
),
tab AS (
    SELECT policy_id, MIN(SUBSTRING_INDEX(category_code, '.', 1)) AS tab
    FROM policy_category
    GROUP BY policy_id
),
cand AS (
    SELECT p.id, p.source, COALESCE(t.tab, '-') AS tab, p.title,
           COALESCE(d.go_30d, 0)     AS go_30d,
           COALESCE(p.view_count, 0) AS views,
           (CHAR_LENGTH(TRIM(COALESCE(p.apply_method, ''))) >= 2)
         + (CHAR_LENGTH(TRIM(COALESCE(p.required_documents, ''))) >= 2)
         + (CHAR_LENGTH(TRIM(COALESCE(p.extra_qualification, ''))) >= 2) AS filled,
           CHAR_LENGTH(TRIM(COALESCE(p.support_content, '')))             AS support_len,
           (COALESCE(p.apply_url, '') LIKE 'http%')                        AS has_apply,
           (COALESCE(p.ref_url, '') LIKE 'http%')                          AS has_ref,
           (p.title REGEXP '대출|융자|보증|햇살론|미소금융|이자')             AS loan,
           (p.title REGEXP '청년|신입|인턴|체험형')                         AS youthish,
           SUBSTRING_INDEX(p.title, ' · ', 1)                              AS notice,
           p.apply_end_date
    FROM policy p
    LEFT JOIN demand d ON d.policy_id = p.id
    LEFT JOIN tab t    ON t.policy_id = p.id
    WHERE p.active = TRUE AND p.hidden = FALSE
      AND (p.apply_end_date IS NULL OR p.apply_end_date >= CURDATE())
      AND p.title REGEXP '[가-힣]'
      AND p.title NOT LIKE '%마감]%'
      AND NOT EXISTS (SELECT 1 FROM policy_category c
                      WHERE c.policy_id = p.id AND c.category_code = 'welfare.health')
      AND NOT (p.title REGEXP '심리|마음건강|마음투자|마음돌봄|정신건강|정신질환|우울|중독|자살|치료|의료비|의료급여|진료|건강검진|난임|장애인')
),
myhome_one AS (
    SELECT * FROM (
        SELECT cand.*, ROW_NUMBER() OVER (PARTITION BY notice ORDER BY id) AS k
        FROM cand WHERE source = 'myhome'
    ) x WHERE k = 1
),
pool AS (
    SELECT 'A youth' AS pool, id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (PARTITION BY tab ORDER BY go_30d DESC, views DESC, id) AS rn
    FROM cand WHERE source = 'youth' AND loan = 0
    UNION ALL
    SELECT 'B youth-loan', id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (ORDER BY go_30d DESC, views DESC, id)
    FROM cand WHERE source = 'youth' AND loan = 1
    UNION ALL
    SELECT 'C thin', id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (ORDER BY go_30d DESC, views DESC, id)
    FROM cand WHERE source = 'youth' AND filled = 0 AND support_len < 80
    UNION ALL
    SELECT 'D myhome', id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (ORDER BY go_30d DESC, id DESC)
    FROM myhome_one
    UNION ALL
    SELECT 'E kstartup', id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (ORDER BY go_30d DESC, id DESC)
    FROM cand WHERE source = 'kstartup'
    UNION ALL
    SELECT 'F recruit', id, source, tab, title, go_30d, views, filled, support_len, has_apply, has_ref, apply_end_date,
           ROW_NUMBER() OVER (PARTITION BY source ORDER BY youthish DESC, go_30d DESC, id DESC)
    FROM cand WHERE source IN ('alio', 'cleaneye')
)
SELECT pool, rn, id, source, tab, LEFT(title, 45) AS title, views, filled, support_len AS s_len,
       has_apply AS apply, has_ref AS ref, apply_end_date AS end_date
FROM pool
WHERE (pool = 'A youth' AND rn <= 5)
   OR (pool IN ('B youth-loan', 'D myhome', 'E kstartup', 'F recruit') AND rn <= 4)
   OR (pool = 'C thin' AND rn <= 5)
ORDER BY pool, source, tab, rn;
