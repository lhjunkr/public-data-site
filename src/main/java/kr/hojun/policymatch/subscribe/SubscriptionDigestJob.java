package kr.hojun.policymatch.subscribe;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import kr.hojun.policymatch.alert.AlertSender;
import kr.hojun.policymatch.mail.EmailSendException;
import kr.hojun.policymatch.mail.EmailSender;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.match.PolicyMatchService;
import kr.hojun.policymatch.subscribe.SubscriptionStore.DueSubscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 주간 요약 메일 배치.
 *
 *  1. 매일 아침 한 번(subscribe.digest-cron) 실행되고, 차례가 된 구독(마지막 처리 후 7일이 지난 ACTIVE)에만 보낸다.
 *     구독자마다 7일 간격이라 발송이 한 요일에 몰리지 않는다(Resend 무료 한도 하루 100통). 한 번에 최대 max-per-run 통.
 *  2. 내용은 매칭 엔진을 그대로 쓴다(PolicyMatchService: 검색과 같은 규칙 · 결과 캐시).
 *     '새 정책' = since 이후 DB 에 처음 들어온 정책(policy.created_at),
 *     '마감 임박' = 오늘 ~ 7일 안 마감(새 정책과 겹치면 뺀다).
 *  3. 둘 다 0건이면 보내지 않고 처리 표시만 한다. 빈 메일은 수신거부를 부르기 때문이다.
 *  4. 실패한 구독은 처리 표시를 하지 않는다 → 내일 다시 차례가 된다(별도 재시도 큐가 필요 없다).
 *     Resend 가 429(하루 한도 · 초당 한도)를 주면 그 자리에서 멈추고 나머지는 내일 보낸다.
 *  5. 중복 발송 방지: 처리 표시는 보낸 뒤에 한다. 보낸 직후 앱이 죽어 표시를 못 해도, 다음 실행은 같은 키
 *     (Idempotency-Key = 구독 번호 + since)를 쓰므로 Resend 가 24시간 안에는 한 번만 보낸다.
 *  6. 예약 실행과 관리용 '지금 보내기'가 겹치지 않게 잠금 하나를 둔다(앱 서버가 한 대라 충분하다).
 *  로그 · 알림에는 이메일 주소를 쓰지 않는다(건수 · 오류 종류만).
 *
 * 배경: docs/decisions.md D-020 · D-032
 */
@Component
public class SubscriptionDigestJob {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionDigestJob.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final SubscriptionStore store;
    private final PolicyMatchService matchService;
    private final EmailSender sender;
    private final DigestEmail digestEmail;
    private final AlertSender alert;
    private final int maxPerRun;
    private final long pauseMs;
    private final ReentrantLock lock = new ReentrantLock();

    public SubscriptionDigestJob(SubscriptionStore store, PolicyMatchService matchService, EmailSender sender,
                                 DigestEmail digestEmail, AlertSender alert,
                                 @Value("${subscribe.digest-max-per-run:40}") int maxPerRun,
                                 @Value("${subscribe.digest-pause-ms:500}") long pauseMs) {
        this.store = store;
        this.matchService = matchService;
        this.sender = sender;
        this.digestEmail = digestEmail;
        this.alert = alert;
        this.maxPerRun = maxPerRun;
        this.pauseMs = pauseMs;
    }

    @Scheduled(cron = "${subscribe.digest-cron:-}", zone = "Asia/Seoul")
    public void scheduled() {
        run(false);
    }

    /**
     * 주간 요약을 한 번 실행한다.
     *
     * @param force true 면 7일 조건 없이 모든 ACTIVE 구독을 처리한다(관리용 시험)
     */
    public DigestResult run(boolean force) {
        if (!sender.enabled()) {
            return DigestResult.skipped("메일 발송 설정(RESEND_API_KEY)이 없어 건너뜀");
        }
        if (!lock.tryLock()) {
            return DigestResult.skipped("이미 실행 중");
        }
        try {
            LocalDate today = LocalDate.now(SEOUL);
            List<DueSubscription> due = store.findDue(maxPerRun, force);
            int sent = 0;
            int empty = 0;
            int failed = 0;
            String lastError = "";
            for (DueSubscription sub : due) {
                try {
                    List<MatchedPolicy> all = matchService
                            .match(new MatchRequest(sub.age(), sub.sido(), sub.income(), sub.job())).policies();
                    List<MatchedPolicy> fresh = fresh(all, store.policiesCreatedSince(sub.since()));
                    List<MatchedPolicy> closing = closing(all, fresh, today);
                    if (fresh.isEmpty() && closing.isEmpty()) {
                        store.markDigested(sub.id());
                        empty++;
                        continue;
                    }
                    if (sent > 0 && pauseMs > 0) {
                        Thread.sleep(pauseMs);   // Resend 초당 요청 한도를 넘지 않게 쉰다
                    }
                    sender.send(digestEmail.build(sub, fresh, closing, today));
                    store.markDigested(sub.id());
                    sent++;
                } catch (EmailSendException e) {
                    failed++;
                    lastError = e.getMessage();
                    if (e.status() == 429) {
                        log.warn("주간 요약 — Resend 한도(429)로 멈춤. 남은 구독은 다음 실행 때 보냄");
                        break;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    lastError = "InterruptedException";
                    break;
                } catch (RuntimeException e) {
                    failed++;
                    lastError = e.getClass().getSimpleName();
                    log.warn("주간 요약 한 건 실패 — {}", e.getClass().getSimpleName());
                }
            }
            log.info("주간 요약 — 차례 {} · 보냄 {} · 보낼 것 없음 {} · 실패 {}", due.size(), sent, empty, failed);
            if (failed > 0) {
                alert.send("[chajaga] 주간 요약 메일 실패 " + failed + "건 — " + lastError + " (실패한 구독은 다음 실행 때 다시 보냄)");
            }
            return new DigestResult(due.size(), sent, empty, failed, "");
        } finally {
            lock.unlock();
        }
    }

    /** 새 정책: 매칭 결과 중 since 이후 처음 들어온 것. 매칭 결과의 순서(인기순)를 유지한다. */
    static List<MatchedPolicy> fresh(List<MatchedPolicy> all, Set<Long> createdSince) {
        return all.stream().filter(p -> createdSince.contains(p.id())).toList();
    }

    /** 마감 임박: 오늘 ~ 7일 안에 마감하는 정책(새 정책과 겹치면 뺀다). 마감이 가까운 순. */
    static List<MatchedPolicy> closing(List<MatchedPolicy> all, List<MatchedPolicy> fresh, LocalDate today) {
        Set<Long> freshIds = fresh.stream().map(MatchedPolicy::id).collect(Collectors.toSet());
        LocalDate until = today.plusDays(DigestEmail.CLOSING_DAYS);
        return all.stream()
                .filter(p -> !freshIds.contains(p.id()))
                .filter(p -> p.applyEndDate() != null && !p.applyEndDate().isBefore(today) && !p.applyEndDate().isAfter(until))
                .sorted(Comparator.comparing(MatchedPolicy::applyEndDate))
                .toList();
    }
}
