-- 12/27 알림 구독 ② (D-032 "12/27 추가"). 주간 요약 메일을 구독자마다 7일 간격으로 보낸다.
--   last_digest_at  마지막으로 주간 요약을 '처리'한 시각 — 메일을 보냈거나, 보낼 정책이 없어 건너뛴 시각.
--                   NULL 이면 아직 한 번도 처리하지 않았다(확인 직후). 다음 처리는 이 시각 + 7일 이후.
--                   '새 정책'은 이 시각 이후 우리 DB 에 처음 들어온 정책이다(policy.created_at).
-- 매일 아침 배치가 '차례가 된' ACTIVE 줄만 골라 보낸다 → 한 요일에 몰리지 않아 하루 발송 한도(Resend 무료 100통)에 맞는다.
ALTER TABLE subscription
    ADD COLUMN last_digest_at DATETIME NULL
        COMMENT '마지막 주간 요약 처리 시각(보냄 또는 보낼 것 없음). NULL = 아직 없음' AFTER confirmed_at,
    ADD KEY idx_subscription_due (status, last_digest_at);
