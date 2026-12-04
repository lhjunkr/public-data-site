package kr.hojun.policymatch.auth;

import org.springframework.security.web.csrf.CsrfToken;

/**
 * GET /api/v1/me 응답.
 *
 * 배경: docs/decisions.md D-031
 *
 * @param loginAvailable 카카오 키가 설정돼 있어 로그인 버튼을 보여 줄 수 있는지
 * @param loggedIn       지금 로그인한 상태인지
 * @param csrfHeader     로그인했을 때만 있음: CSRF 토큰을 실을 헤더 이름(X-CSRF-TOKEN)
 * @param csrfToken      로그인했을 때만 있음: CSRF 토큰 값. 로그아웃 · 즐겨찾기 저장 요청에 헤더로 싣는다
 */
public record MeResponse(boolean loginAvailable, boolean loggedIn, String csrfHeader, String csrfToken) {

    static MeResponse anonymous(boolean loginAvailable) {
        return new MeResponse(loginAvailable, false, null, null);
    }

    static MeResponse loggedIn(CsrfToken csrf) {
        return new MeResponse(true, true, csrf.getHeaderName(), csrf.getToken());
    }
}
