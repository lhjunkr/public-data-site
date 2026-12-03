-- 12/26 알림 구독 ① (D-032). 비회원도 이메일만으로 '조건 구독 주간 요약'을 받는다(로그인과 무관).
-- 한 줄 = 한 이메일의 한 상태. 상태는 두 가지뿐이다.
--   PENDING  신청을 받고 확인 메일을 보냈다. 링크를 누르기 전이라 메일을 보내지 않는다(이중 확인)
--   ACTIVE   확인 링크를 눌렀다. 12/27 주간 메일 배치의 대상
-- 해지(12/27)하면 줄을 지운다(상태로 남기지 않는다). 확인하지 않은 PENDING 은 24시간 뒤 지운다(12/27 배치).
-- UNIQUE(email, status): 한 주소에 PENDING 1줄 + ACTIVE 1줄까지만 있다.
--   이미 구독 중인 사람이 조건을 바꾸면 새 조건은 PENDING 으로 들어가고, 링크를 누를 때 ACTIVE 를 바꾼다.
--   확인 전까지는 기존 구독이 그대로다 → 남이 내 주소로 신청해도 내 구독이 바뀌지 않는다.
-- 검색 조건(나이 · 시도 · 소득 · 취업 상태)은 매칭 API(MatchRequest)와 같은 모양이다. 12/27 배치가 그대로 매칭에 넣는다.
CREATE TABLE subscription (
    id                 BIGINT           NOT NULL AUTO_INCREMENT,
    email              VARCHAR(254)     NOT NULL COMMENT '받는 주소. 앞뒤 공백을 빼고 소문자로 맞춰 저장',
    status             VARCHAR(10)      NOT NULL COMMENT 'PENDING: 확인 메일 보냄(링크 누르기 전) / ACTIVE: 확인 끝, 주간 메일 대상',
    age                TINYINT UNSIGNED NOT NULL COMMENT '나이 (14~120). 신청할 때 입력한 값',
    sido               CHAR(2)          NOT NULL COMMENT '시도 코드 2자리',
    income             BIGINT           NULL     COMMENT '연소득 (만원, 선택)',
    job                CHAR(7)          NULL     COMMENT '취업 상태 코드 (선택)',
    confirm_token_hash CHAR(64)         NULL     COMMENT '확인 링크 토큰의 SHA-256(16진수). 원문은 메일에만 있다. 확인하면 NULL',
    confirm_expires_at DATETIME         NULL     COMMENT '확인 링크 만료 (보낸 시각 + 24시간). 확인하면 NULL',
    confirm_sent_at    DATETIME         NOT NULL COMMENT '마지막으로 확인 메일을 보낸 시각. 같은 주소 10분 1통 · 하루 상한 계산',
    unsubscribe_token  CHAR(43)         NULL     COMMENT '수신거부 링크 토큰 (확인할 때 만듦, 12/27 사용). 매주 링크를 다시 만들어야 해서 원문 보관',
    created_at         DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '이 줄을 처음 만든 시각 (DB 시간대 = 한국 시간)',
    confirmed_at       DATETIME         NULL     COMMENT '확인 링크를 누른 시각 = 동의를 확인한 시각',
    PRIMARY KEY (id),
    UNIQUE KEY uk_subscription_email_status (email, status),
    UNIQUE KEY uk_subscription_confirm_token (confirm_token_hash),
    UNIQUE KEY uk_subscription_unsubscribe_token (unsubscribe_token),
    KEY idx_subscription_sent (confirm_sent_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
