-- D-036: 관리자가 정책을 '숨김'으로 표시할 칸. 검색 · 상세 페이지 · 신청처 이동 · 즐겨찾기 목록 · 주간 메일에서 빠진다.
--
-- active 와 따로 두는 이유:
--  - active 는 정규화가 매번 다시 정한다(원본에서 사라지면 FALSE, 다시 나타나면 TRUE). 숨김을 active = FALSE 로 하면
--    다음 날 새벽 정규화가 TRUE 로 되돌려 숨긴 정책이 다시 보인다.
--  - 정규화의 INSERT … ON DUPLICATE KEY UPDATE 는 고칠 칸을 이름으로 적는다. 여기 새 칸 3개는 그 목록에 없으므로
--    매일 갱신이 지나가도 그대로 남는다(PolicyStore · PolicyNormalizer 를 고치지 않는다).
-- 행 수가 수천 건이라 칸 추가는 배포 중 몇 초 안에 끝난다. 기존 행은 모두 FALSE(보임)로 시작한다.

ALTER TABLE policy
    ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE
        COMMENT 'D-036: 관리자가 숨긴 정책. TRUE 면 사용자 화면 어디에도 나오지 않는다. 정규화가 바꾸지 않는다' AFTER active,
    ADD COLUMN hidden_reason VARCHAR(200) NULL
        COMMENT 'D-036: 숨긴 사유(관리자가 적음). 숨김을 풀면 NULL' AFTER hidden,
    ADD COLUMN hidden_at DATETIME NULL
        COMMENT 'D-036: 숨긴 시각(한국 시간). 숨김을 풀면 NULL' AFTER hidden_reason;
