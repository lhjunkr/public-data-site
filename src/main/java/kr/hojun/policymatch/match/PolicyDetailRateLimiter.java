package kr.hojun.policymatch.match;

import java.time.Clock;
import java.time.Duration;
import kr.hojun.policymatch.ratelimit.SlidingWindowRateLimiter;
import org.springframework.stereotype.Component;

/**
 * 같은 IP 에서 1분에 30번까지만 정책 상세를 내준다.
 * 상세 조회는 정책을 하나씩 내주는 입구라, 제한이 없으면 id 를 1 부터 차례로 불러 전체 데이터를 긁어 갈 수 있다.
 * 한도는 사람이 "자세히"를 누르는 속도로는 닿지 않게 잡았다.
 *
 * 배경: docs/decisions.md D-023 · D-027
 */
@Component
public class PolicyDetailRateLimiter extends SlidingWindowRateLimiter {

    /** 상세 페이지 /p/{id} 도 같은 한도 · 같은 카운터를 쓴다. 429 안내 문구에도 이 값을 적는다. */
    public static final int MAX_PER_WINDOW = 30;
    static final Duration WINDOW = Duration.ofMinutes(1);

    public PolicyDetailRateLimiter() {
        this(Clock.systemUTC());
    }

    PolicyDetailRateLimiter(Clock clock) {
        super(MAX_PER_WINDOW, WINDOW, clock);
    }
}
