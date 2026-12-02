package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

/**
 * CSRF 토큰을 세션에 두되, 세션이 이미 있을 때만 저장한다 (D-031, 12/25 보완).
 *
 * 기본 HttpSessionCsrfTokenRepository 는 토큰이 없을 때 새로 만들어 저장하면서 세션도 새로 만든다.
 * 그러면 비로그인이 CSRF 검사 대상 주소(예: POST /logout, 아무 주소나 POST)로 요청할 때마다 403 과 함께
 * 세션 · 쿠키가 생긴다 — '비로그인 쿠키 0개'(D-024)가 깨지고, 반복 요청으로 메모리에 세션을 쌓을 수 있다.
 * 세션이 없는 요청은 애초에 쿠키로 사람을 알아볼 것이 없으므로 토큰을 저장하지 않아도 된다(검사는 그대로 403).
 * 로그인한 사람은 세션이 있으므로 지금과 똑같이 동작한다.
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
