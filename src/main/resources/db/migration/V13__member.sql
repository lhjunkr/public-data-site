-- 12/25 카카오 로그인 ② (D-031 "12/25 추가"). 로그인한 사람의 즐겨찾기를 서버에 둔다.
-- 회원 = 로그인 제공자 + 그 제공자의 회원번호. 이름 · 이메일 · 닉네임은 받지 않는다(D-031: 회원번호만).
--   provider          'kakao'. 나중에 네이버 · 구글을 붙여도 'naver' · 'google' 로 같은 표에 넣는다(표를 고치지 않는다)
--   provider_user_id  카카오 회원번호 (카카오가 앱마다 다르게 주는 번호)
-- 회원 줄은 로그인에 성공할 때 만든다. 탈퇴하면 이 줄 하나를 지우고, 즐겨찾기는 ON DELETE CASCADE 로 함께 지워진다.
CREATE TABLE member (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    provider         VARCHAR(20) NOT NULL COMMENT '로그인 제공자: kakao',
    provider_user_id VARCHAR(64) NOT NULL COMMENT '제공자의 회원번호 (카카오 회원번호)',
    created_at       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '처음 로그인한 시각 (DB 시간대 = 한국 시간)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_member_provider (provider, provider_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 회원의 즐겨찾기. 정책 번호만 둔다 — 제목 · 분류 · 마감일은 읽을 때 policy 에서 최신 값을 가져온다
-- (브라우저 저장본은 저장한 뒤 바뀐 마감일을 모른다, D-035 대가).
-- 정책은 지우지 않고 비활성으로만 바꾸므로(D-014) policy 외래 키가 깨질 일이 없다. 없는 정책 번호는 DB 가 막는다.
CREATE TABLE member_favorite (
    member_id  BIGINT   NOT NULL,
    policy_id  BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '저장한 시각',
    PRIMARY KEY (member_id, policy_id),
    KEY idx_member_favorite_policy (policy_id),
    CONSTRAINT fk_member_favorite_member FOREIGN KEY (member_id) REFERENCES member (id) ON DELETE CASCADE,
    CONSTRAINT fk_member_favorite_policy FOREIGN KEY (policy_id) REFERENCES policy (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
