package kr.hojun.policymatch.subscribe;

import java.time.Clock;
import java.time.Duration;
import kr.hojun.policymatch.ratelimit.SlidingWindowRateLimiter;
import org.springframework.stereotype.Component;

/**
 * 같은 IP 에서 1분에 10번까지만 구독 확인을 받는다.
 * 토큰이 256비트라 추측은 불가능하지만, 확인 요청은 DB 를 읽으므로 공개 API 에는 제한을 둔다는 원칙을 따른다.
 * 사람은 링크 하나에 버튼 한 번이라 닿지 않는 한도다.
 *
 * 배경: docs/decisions.md D-023 · D-027 · D-032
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
