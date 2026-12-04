package kr.hojun.policymatch.subscribe;

import java.time.Clock;
import java.time.Duration;
import kr.hojun.policymatch.ratelimit.SlidingWindowRateLimiter;
import org.springframework.stereotype.Component;

/**
 * 같은 IP 에서 10분에 3번까지만 구독 신청을 받는다.
 * 신청 1번은 남의 메일함으로 가는 확인 메일 1통일 수 있으므로, 한 곳에서 여러 주소로 메일을 뿌리지 못하게 막는다.
 * 같은 주소로 다시 보내는 것은 따로 막는다(10분에 1통, DB 의 confirm_sent_at).
 *
 * 배경: docs/decisions.md D-032
 */
@Component
public class SubscribeRateLimiter extends SlidingWindowRateLimiter {

    static final int MAX_PER_WINDOW = 3;
    static final Duration WINDOW = Duration.ofMinutes(10);

    public SubscribeRateLimiter() {
        this(Clock.systemUTC());
    }

    SubscribeRateLimiter(Clock clock) {
        super(MAX_PER_WINDOW, WINDOW, clock);
    }
}
