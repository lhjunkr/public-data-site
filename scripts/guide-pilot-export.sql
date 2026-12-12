-- 12/12 Gemini 파일럿 추가 10건 (D-039). 운영 DB 에서 읽기만 한다.
-- 정답 20개(+ 예시 5210)와 겹치지 않게 출처별로 정한 개수만 무작위로 뽑는다.
--   개수: 온통청년 4 · 마이홈 1 · K-Startup 2 · 잡알리오 1 · 클린아이 2 → 정답과 합쳐 출처별 3개 이상(출처별 토큰 · 비용 추정용)
--   씨앗 1212 고정: 데이터가 같으면 다시 돌려도 같은 표본. 결과는 스냅숏 파일로 커밋하므로 12/13 채점은 이 파일 기준
--   12/14 배치 대상과 같은 조건: 활성 · 숨김 아님 · 청소년만 받는 정책 제외(만 18세 미만만, D-041 ①)
-- 결과: 한 줄에 정책 1개(JSON, scripts/guide-gold-export.sql 과 같은 칸) → docs/guide-pilot/raw-extra-2026-12-12.jsonl
-- mysql -B -N -r 로 실행(-r: 줄바꿈 · 역슬래시를 바꾸지 않음)
WITH pool AS (
    SELECT p.id, p.source,
           ROW_NUMBER() OVER (PARTITION BY p.source ORDER BY RAND(1212)) AS rn
    FROM policy p
    WHERE p.active = TRUE AND p.hidden = FALSE
      AND COALESCE(p.max_age, 0) NOT BETWEEN 1 AND 17
      AND p.id NOT IN (5200, 5183, 7578, 296, 240, 223, 700, 340, 29, 305, 5015, 5195,
                         203149, 203148, 203147, 203067, 203069, 203769, 203762, 177026, 5210)
)
SELECT JSON_OBJECT(
    'id', p.id,
    'source', p.source,
    'policy_no', p.policy_no,
    'title', p.title,
    'category_large', p.category_large,
    'category_medium', p.category_medium,
    'chips', (SELECT GROUP_CONCAT(c.category_code ORDER BY c.category_code SEPARATOR ',')
              FROM policy_category c WHERE c.policy_id = p.id),
    'min_age', p.min_age,
    'max_age', p.max_age,
    'earn_cnd_se_cd', p.earn_cnd_se_cd,
    'earn_min_amt', p.earn_min_amt,
    'earn_max_amt', p.earn_max_amt,
    'earn_etc_cn', p.earn_etc_cn,
    'description', p.description,
    'support_content', p.support_content,
    'apply_method', p.apply_method,
    'required_documents', p.required_documents,
    'extra_qualification', p.extra_qualification,
    'etc_matters', p.etc_matters,
    'apply_period_text', p.apply_period_text,
    'apply_start_date', p.apply_start_date,
    'apply_end_date', p.apply_end_date,
    'apply_url', p.apply_url,
    'ref_url', p.ref_url,
    'supervising_org', p.supervising_org,
    'active', p.active,
    'hidden', p.hidden,
    'updated_at', p.updated_at,
    'exported_at', NOW()
)
FROM policy p
JOIN pool ON pool.id = p.id
WHERE (pool.source = 'youth' AND pool.rn <= 4)
   OR (pool.source = 'myhome' AND pool.rn <= 1)
   OR (pool.source = 'kstartup' AND pool.rn <= 2)
   OR (pool.source = 'alio' AND pool.rn <= 1)
   OR (pool.source = 'cleaneye' AND pool.rn <= 2)
ORDER BY p.source, pool.rn;
