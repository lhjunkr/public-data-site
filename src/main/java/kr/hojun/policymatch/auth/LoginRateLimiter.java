package kr.hojun.policymatch.auth;

import java.time.Clock;
import java.time.Duration;
import kr.hojun.policymatch.ratelimit.SlidingWindowRateLimiter;
import org.springframework.stereotype.Component;

/**
 * 로그인 시작(/oauth2/authorization/kakao)을 같은 IP 에서 1분에 10번까지만 받는다 (D-031).
 *
 * 로그인 시작 요청은 비로그인 요청 가운데 유일하게 서버 메모리에 세션을 만든다(로그인 상태값 state 를 기억, 10분 유지).
 * 한 곳에서 끝없이 부르면 세션이 앱 힙(384MB)을 채울 수 있어, 사람이 로그인 버튼을 누르는 속도로는 닿지 않는 한도를 둔다.
 */
@Component
public class LoginRateLimiter extends SlidingWindowRateLimiter {

    static final Duration WINDOW = Duration.ofMinutes(1);
    static final int MAX_PER_MINUTE = 10;

    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    LoginRateLimiter(Clock clock) {
        super(MAX_PER_MINUTE, WINDOW, clock);
    }
}
