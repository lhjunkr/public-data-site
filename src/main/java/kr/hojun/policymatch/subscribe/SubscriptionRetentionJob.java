package kr.hojun.policymatch.subscribe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 확인하지 않은 구독 신청을 매일 새벽 지운다 (D-032 "12/27 추가").
 * 확인 링크는 24시간만 쓸 수 있다 — 그 뒤의 PENDING 은 쓸모가 없는 이메일 주소다.
 * 시각은 subscribe.purge-cron (기본 끔, 운영은 04:35 — 매일 갱신 뒤, DB 백업 04:40 전이라 백업에 남지 않게).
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
