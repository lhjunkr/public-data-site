-- 12/11 정답 세트: 20개(docs/guide-pipeline.md §6) + 작성 예시 1개(예비 5210)의 원문 칸을 그대로 내보낸다. 읽기만 한다.
-- 정답은 '이 원문만 보고 AI가 뽑아야 할 값'이므로, 원문을 이 시점 그대로 떠 둔다(스냅숏).
-- 결과: 한 줄에 정책 1개(JSON) → build/guide-gold-raw.jsonl → scripts/guide-gold-template.py 가 docs/guide-gold/{id}.md 를 만든다.
-- mysql -B -N -r 로 실행: -r 은 줄바꿈 · 역슬래시를 바꾸지 않고 그대로 출력(JSON 안의 \n 이 \\n 으로 두 번 바뀌는 것 방지)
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
WHERE p.id IN (5200, 5183, 7578, 296, 240, 223, 700, 340, 29, 305, 5015, 5195,
               203149, 203148, 203147, 203067, 203069, 203769, 203762, 177026,
               5210)
ORDER BY FIELD(p.id, 5200, 5183, 7578, 296, 240, 223, 700, 340, 29, 305, 5015, 5195,
               203149, 203148, 203147, 203067, 203069, 203769, 203762, 177026,
               5210);
