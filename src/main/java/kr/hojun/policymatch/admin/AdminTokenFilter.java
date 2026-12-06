package kr.hojun.policymatch.admin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * X-Admin-Token 헤더로 들어온 관리 요청에 ADMIN 역할을 준다. 그 요청 한 번에만 주고 세션에는 저장하지 않는다.
 *
 * 관리 요청이 들어오는 길은 두 가지이고, 끝은 같은 규칙 하나다("/api/v1/admin/** 는 ADMIN 만", SecurityConfig).
 *  1. 관리자 화면(admin.html): 카카오 로그인 + 회원번호가 관리자 목록에 있음 → 세션에 ROLE_ADMIN (KakaoOAuth2UserService)
 *  2. 스크립트 · curl: X-Admin-Token 헤더 → 이 필터가 ROLE_ADMIN
 * 그래서 컨트롤러는 누가 불렀는지 확인하지 않는다. 확인하는 곳이 한 곳이라 새 관리 API 를 만들 때 검사를 빠뜨릴 수 없다.
 *
 *  - 헤더가 없으면 아무것도 하지 않는다 → 세션 로그인(관리자 화면) 또는 비로그인(401)으로 판단된다.
 *  - 헤더가 있는데 틀리면 401 로 바로 끝낸다. 세션 로그인으로 넘어가지 않는다. 틀린 토큰은 실수거나 공격이다.
 *  - 서버에 토큰 설정이 없으면 503(설정 문제라는 뜻, 전과 같다).
 *  - 맞으면 이 요청에만 인증 정보를 둔다. 세션을 만들지 않으므로 쿠키도 생기지 않는다.
 * 헤더를 단 요청은 CSRF 검사에서 빠진다(SecurityConfig). 다른 사이트의 화면은 이 헤더를 실어 보낼 수 없기 때문이다.
 *
 * 관리 경로(API · 화면)의 응답에는 Cache-Control: no-store 를 붙인다. 의견 이메일 같은 값이 브라우저 디스크에 남지 않게 한다.
 * 스프링 시큐리티의 캐시 헤더 기능은 공개 화면 때문에 꺼 두었으므로(SecurityConfig) 여기서 관리 경로에만 붙인다.
 *
 * 스프링 빈으로 만들지 않는다. 빈이면 스프링 부트가 서블릿 필터로도 등록해 두 번 걸린다(LoginRateLimitFilter 와 같은 방식).
 *
 * 배경: docs/decisions.md D-020 · D-036
 */
public class AdminTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Admin-Token";

    /** 토큰으로 인증된 요청의 사용자 이름. 로그 · 숨김 기록에서 '토큰으로 했다'를 구별하는 데 쓴다. */
    public static final String PRINCIPAL = "admin-token";

    private final AdminToken token;
    private final RequestMatcher adminRequests;
    private final RequestMatcher tokenRequests;
    private final SecurityContextHolderStrategy contexts = SecurityContextHolder.getContextHolderStrategy();

    /**
     * @param adminRequests 관리 경로 전체(관리 API · 관리자 화면). no-store 를 붙일 곳
     * @param tokenRequests 관리 API 중 X-Admin-Token 헤더가 있는 요청. 토큰을 확인할 곳
     */
    public AdminTokenFilter(AdminToken token, RequestMatcher adminRequests, RequestMatcher tokenRequests) {
        this.token = token;
        this.adminRequests = adminRequests;
        this.tokenRequests = tokenRequests;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (adminRequests.matches(request)) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        }
        if (!tokenRequests.matches(request)) {
            chain.doFilter(request, response);
            return;
        }
        if (!token.configured()) {
            reject(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "ADMIN_TOKEN_NOT_SET",
                    "admin.token 이 설정되지 않아 실행할 수 없습니다.");
            return;
        }
        if (!token.matches(request.getHeader(HEADER))) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "ADMIN_TOKEN_INVALID",
                    "X-Admin-Token 이 올바르지 않습니다.");
            return;
        }
        SecurityContext context = contexts.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                PRINCIPAL, null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
        contexts.setContext(context);
        chain.doFilter(request, response);
    }

    /** 관리 API 의 다른 오류와 같은 모양({error, message})으로 답한다. 값에 따옴표가 없는 고정 문구라 그대로 이어 붙인다. */
    private static void reject(HttpServletResponse response, int status, String error, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"" + error + "\",\"message\":\"" + message + "\"}");
    }
}
