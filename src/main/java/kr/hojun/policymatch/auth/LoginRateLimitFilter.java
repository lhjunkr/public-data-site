package kr.hojun.policymatch.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 로그인 시작 요청에 LoginRateLimiter 를 적용한다. 스프링 시큐리티 필터 체인 안에서만 쓴다.
 *
 * 이 클래스를 {@code @Component} 로 만들지 않는 이유: 빈으로 등록된 필터는 스프링 부트가 서블릿 필터로도 등록해
 * 모든 요청에 한 번 더 걸리기 때문이다.
 * 한도를 넘으면 세션을 만들기 전에 429 로 끊는다. 사람이 브라우저로 보는 화면이라 JSON 대신 짧은 안내 페이지를 준다.
 *
 * 배경: docs/decisions.md D-031
 */
public class LoginRateLimitFilter extends OncePerRequestFilter {

    static final String PATH_PREFIX = "/oauth2/authorization/";

    private final LoginRateLimiter limiter;

    public LoginRateLimitFilter(LoginRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 프록시(Caddy) 뒤에서도 getRemoteAddr() 는 사용자 IP 다(forward-headers-strategy=native)
        if (limiter.tryAcquire(request.getRemoteAddr())) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, "60");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("""
                <!DOCTYPE html>
                <html lang="ko">
                <head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <title>잠시 후 다시 시도해 주세요 · 찾아가</title></head>
                <body style="font-family:sans-serif;max-width:420px;margin:15vh auto;padding:0 20px;text-align:center">
                <h1 style="font-size:20px">로그인 요청이 너무 많습니다</h1>
                <p>1분 뒤 다시 시도해 주세요.</p>
                <p><a href="/">처음 화면으로</a></p>
                </body>
                </html>
                """);
    }
}
