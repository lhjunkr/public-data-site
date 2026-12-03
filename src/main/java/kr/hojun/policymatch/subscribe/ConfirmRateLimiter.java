package kr.hojun.policymatch.subscribe;

import java.time.Clock;
import java.time.Duration;
import kr.hojun.policymatch.ratelimit.SlidingWindowRateLimiter;
import org.springframework.stereotype.Component;

/**
 * 같은 IP 에서 1분에 10번까지만 구독 확인을 받는다 (D-032).
 * 토큰이 256비트라 맞혀 보기는 불가능하지만, 확인 요청은 DB 를 읽으므로 새 공개 입구에는 제한을 둔다(D-023 · D-027 과 같은 원칙).
 * 사람은 링크 하나에 버튼 한 번이라 닿지 않는 한도다.
 */
@Component
public class ConfirmRateLimiter extends SlidingWindowRateLimiter {

    static final int MAX_PER_WINDOW = 10;
    static final Duration WINDOW = Duration.ofMinutes(1);

    public ConfirmRateLimiter() {
        this(Clock.systemUTC());
    }

    ConfirmRateLimiter(Clock clock) {
        super(MAX_PER_WINDOW, WINDOW, clock);
    }
}
