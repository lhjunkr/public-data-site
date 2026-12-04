package kr.hojun.policymatch.subscribe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 확인하지 않은 구독 신청을 매일 새벽 지운다.
 * 확인 링크는 24시간만 유효하므로, 그 뒤의 PENDING 은 쓸모없는 이메일 주소일 뿐이다.
 * 실행 시각은 subscribe.purge-cron(기본값은 꺼짐). 운영은 04:35 로, 매일 갱신 뒤이자 DB 백업(04:40) 전이라 백업에 남지 않는다.
 *
 * 배경: docs/decisions.md D-032
 */
@Component
public class SubscriptionRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionRetentionJob.class);

    private final SubscriptionStore store;

    public SubscriptionRetentionJob(SubscriptionStore store) {
        this.store = store;
    }

    @Scheduled(cron = "${subscribe.purge-cron:-}", zone = "Asia/Seoul")
    public void purge() {
        try {
            int n = store.purgeExpiredPending();
            log.info("확인 안 된 구독 신청 정리 — {}건 삭제", n);
        } catch (RuntimeException e) {
            log.error("확인 안 된 구독 신청 정리 실패 — 내일 다시 시도합니다", e);
        }
    }
}
