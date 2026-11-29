-- 12/19 사용 지표 (D-024 "12/19 추가"). 쿠키 · 접속 주소 없이 서버가 센 하루 합계만 남긴다.
-- 한 칸 = (한국 날짜, 지표, 세부) 의 횟수. 요청 하나하나는 남기지 않는다 → 누가 · 언제 무엇을 했는지 알 수 없다.
--   search       세부 = 시도 코드 (예: 11)        검색 성공 횟수
--   search_empty 세부 = 시도 코드                 결과가 0건이었던 검색
--   tab          세부 = 탭 · 칩 코드 (예: housing, housing.rent, all)
--   apply · ref  세부 = 정책 id                    "신청하기" · "참고 링크" 로 나간 횟수 (/go/{id})
--   excluded     세부 = 위 지표 이름               사람이 아닌 요청(봇 · curl · 부하 측정 k6)이라 빼 둔 횟수
-- 앱이 메모리에서 세다가 1분마다(그리고 앱이 꺼질 때) 더한다: INSERT ... ON DUPLICATE KEY UPDATE cnt = cnt + 새 값.

CREATE TABLE usage_daily (
    stat_date DATE        NOT NULL COMMENT '한국 날짜',
    metric    VARCHAR(20) NOT NULL COMMENT 'search · search_empty · tab · apply · ref · excluded',
    dim       VARCHAR(64) NOT NULL COMMENT '세부: 시도 코드 · 탭/칩 코드 · 정책 id · 뺀 지표 이름',
    cnt       BIGINT      NOT NULL DEFAULT 0 COMMENT '그날 횟수 합계',
    PRIMARY KEY (stat_date, metric, dim)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
