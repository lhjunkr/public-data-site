package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

/**
 * CSRF 토큰을 세션에 두되, 세션이 이미 있을 때만 저장한다.
 *
 * 기본 HttpSessionCsrfTokenRepository 는 토큰이 없으면 새로 만들어 저장하면서 세션도 새로 만든다.
 * 그러면 비로그인 사용자가 CSRF 검사 대상 주소(POST /logout 등 아무 POST)로 요청할 때마다 403 과 함께 세션 · 쿠키가 생긴다.
 * '비로그인 쿠키 0개' 원칙(D-024)이 깨지고, 반복 요청으로 메모리에 세션을 쌓을 수도 있다.
 * 세션이 없는 요청은 쿠키로 사용자를 알아볼 것이 없으므로 토큰을 저장할 필요가 없다(검사는 그대로 403).
 * 로그인한 사용자는 세션이 있으므로 기존과 똑같이 동작한다.
 *
 * 배경: docs/decisions.md D-031
 */
public class SessionOnlyCsrfTokenRepository implements CsrfTokenRepository {

    private final HttpSessionCsrfTokenRepository delegate = new HttpSessionCsrfTokenRepository();

    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        return delegate.generateToken(request);
    }

    @Override
    public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        if (token == null || request.getSession(false) != null) {
            delegate.saveToken(token, request, response);
        }
    }

    @Override
    public CsrfToken loadToken(HttpServletRequest request) {
        return delegate.loadToken(request);
    }
}
