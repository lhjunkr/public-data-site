package kr.hojun.policymatch.auth;

import kr.hojun.policymatch.admin.AdminMembers;
import kr.hojun.policymatch.admin.AdminToken;
import kr.hojun.policymatch.admin.AdminTokenFilter;
import kr.hojun.policymatch.member.MemberStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 스프링 시큐리티 규칙. 요청은 아래 순서로 걸러진다.
 *
 * 1. CSRF: 세션 쿠키로 사용자를 알아보는 요청(로그아웃, 즐겨찾기 저장, 관리자 화면의 실행 버튼 등)만 토큰을 요구한다.
 *    CSRF_EXEMPT 에 적은 요청은 쿠키로 사용자를 알아보지 않으므로, 위조돼도 공격자가 직접 보내는 것과 다를 바 없어 검사하지 않는다.
 *    예외 목록을 하나하나 적는 방식이라, 새로 만드는 POST 는 목록에 넣지 않는 한 자동으로 검사를 받는다(빠뜨려도 안전한 쪽).
 *    토큰은 세션 안에 둔다. 쿠키에 두는 방식은 비로그인 사용자에게도 쿠키를 심어 '비로그인 쿠키 0개' 원칙(D-024)이 깨진다.
 *    관리 API 는 X-Admin-Token 헤더를 단 요청만 예외다(ADMIN_TOKEN_REQUEST). 관리자 화면은 세션 쿠키로 들어오므로 토큰을 싣는다.
 * 2. 인가: 로그인이 필요한 API 는 /api/v1/me/** 아래에만 둔다. 비로그인은 로그인 화면으로 보내지 않고 401 을 준다(화면 fetch 가 처리).
 *    관리 API(/api/v1/admin/**)와 관리자 화면(/admin.html)은 ADMIN 역할만 연다. 비로그인은 401, 로그인한 일반 회원은 403.
 *    ADMIN 은 두 길로 얻는다: 카카오 회원번호가 관리자 목록에 있음(KakaoOAuth2UserService) · X-Admin-Token(AdminTokenFilter).
 *    나머지는 모두 공개다. 로그인은 선택 기능이라, 전체를 막고 공개 경로를 나열하면 빠뜨린 경로가 깨진다.
 * 3. 카카오 로그인: 키가 있을 때만 켠다(KakaoLogin). 로그인 시작은 IP 당 1분에 10번까지(LoginRateLimitFilter).
 *
 * 세션은 앱 메모리(톰캣 기본)에만 둔다. 세션 · 쿠키 설정은 application.properties 의 server.servlet.session.* 에 있다.
 *
 * 배경: docs/decisions.md D-031 · D-036
 */
@Configuration
public class SecurityConfig {

    /** CSRF 검사를 하지 않는 요청: 쿠키를 쓰지 않는 공개 API(알림 구독 포함). 관리 API 는 아래 ADMIN_TOKEN_REQUEST 로 따로 정한다. */
    static final String[] CSRF_EXEMPT = {
            "/api/v1/policies/match",            // 검색(공개)
            "/api/v1/feedback",                  // 의견 보내기(공개, IP 요청 제한)
            "/api/v1/usage/tab",                 // 탭 클릭 지표(공개)
            "/api/v1/subscriptions",             // 알림 구독 신청(공개, IP 요청 제한 · 확인 메일)
            "/api/v1/subscriptions/confirm",     // 구독 확인: 쿠키가 아니라 메일 속 토큰이 열쇠다. 위조 요청은 토큰을 모른다
            "/api/v1/subscriptions/unsubscribe"  // 수신거부: 메일 앱 서버가 쿠키 없이 POST 한다(RFC 8058). 열쇠는 쿼리의 토큰
    };

    /** ADMIN 역할만 여는 경로: 관리 API 와 관리자 화면(static/admin.html). */
    static final String ADMIN_API = "/api/v1/admin/**";
    static final String ADMIN_PAGE = "/admin.html";

    /** 관리 경로 전체. AdminTokenFilter 가 이 응답들에 Cache-Control: no-store 를 붙인다. */
    static final RequestMatcher ADMIN_REQUESTS = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_API),
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_PAGE));

    /**
     * X-Admin-Token 헤더를 단 관리 API 요청. 쿠키가 아니라 헤더로 인증하므로 CSRF 검사에서 뺀다.
     * 다른 사이트의 화면(폼 · fetch)은 이 헤더를 실어 보낼 수 없다(직접 정한 헤더는 CORS 사전 확인이 필요한데 우리는 허용하지 않는다).
     * 헤더 값이 틀리면 AdminTokenFilter 가 401 로 끝내므로, '아무 값이나 넣어 CSRF 를 피하는' 길도 없다.
     * 헤더 없이 세션 쿠키로 오는 관리 요청(관리자 화면)은 일반 요청처럼 CSRF 토큰을 검사한다.
     */
    static final RequestMatcher ADMIN_TOKEN_REQUEST = new AndRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher(ADMIN_API),
            new RequestHeaderRequestMatcher(AdminTokenFilter.HEADER));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, KakaoLogin kakao, LoginRateLimiter loginLimiter,
                                            MemberStore members, AdminToken adminToken, AdminMembers adminMembers)
            throws Exception {
        http
                // 토큰은 세션이 이미 있을 때만 저장한다. 비로그인 POST 가 403 을 받으면서 세션까지 만들지 않게 하려는 것이다
                .csrf(csrf -> csrf
                        .csrfTokenRepository(new SessionOnlyCsrfTokenRepository())
                        .ignoringRequestMatchers(CSRF_EXEMPT)
                        .ignoringRequestMatchers(ADMIN_TOKEN_REQUEST))
                .authorizeHttpRequests(auth -> auth
                        // "/api/v1/me/**" 는 "/api/v1/me" 자신도 포함하므로 로그인 상태 조회(GET)를 먼저 연다.
                        // 같은 주소의 DELETE(회원 탈퇴)는 아래 줄에 걸려 로그인이 필요하다
                        .requestMatchers(HttpMethod.GET, "/api/v1/me").permitAll()
                        .requestMatchers("/api/v1/me/**").authenticated()
                        // 관리: 비로그인은 401(아래 entryPoint), 로그인했지만 ADMIN 이 아니면 403
                        .requestMatchers(ADMIN_API, ADMIN_PAGE).hasRole("ADMIN")
                        .anyRequest().permitAll())
                // X-Admin-Token 을 확인해 그 요청에만 ADMIN 을 준다. 익명 사용자로 정해지기 전에 끼운다
                .addFilterBefore(new AdminTokenFilter(adminToken, ADMIN_REQUESTS, ADMIN_TOKEN_REQUEST),
                        AnonymousAuthenticationFilter.class)
                // 로그인이 필요한데 안 했으면 302(로그인 화면 이동) 대신 401. 화면은 fetch 결과를 보고 "로그인이 필요합니다"를 띄운다
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // 로그인 전에 가려던 요청을 세션에 저장하는 기능을 끈다. 켜 두면 401 이 날 때마다 비로그인 사용자에게 세션(쿠키)이 생긴다
                .requestCache(RequestCacheConfigurer::disable)
                // 스프링 시큐리티는 모든 응답에 "Cache-Control: no-cache, no-store" 를 붙인다. 공개 화면 · 정적 파일의
                // 캐시 동작을 바꾸지 않으려고 이 기능을 끄고, 사람마다 다른 응답(/api/v1/me)에만 컨트롤러가 no-store 를 붙인다.
                // 관리 경로(API · 관리자 화면)는 AdminTokenFilter 가 no-store 를 붙인다.
                // 나머지 보안 헤더(nosniff · X-Frame-Options 등)는 Caddy 가 같은 값으로 덮어쓰므로 그대로 둔다.
                .headers(h -> h.cacheControl(HeadersConfigurer.CacheControlConfig::disable))
                // POST /logout + CSRF 토큰 → 세션 · 쿠키 삭제 → 204. 화면은 새로고침 없이 버튼만 바꾼다.
                // 카카오 계정에서까지 로그아웃시키지는 않는다(이 서비스에서만 로그아웃).
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        .deleteCookies("JSESSIONID"));

        if (kakao.enabled()) {
            // 로그인 실패(카카오에서 취소 · state 불일치 등) → 첫 화면에서 안내. 실패 사유를 세션에 적지 않아 세션을 새로 만들지 않는다
            SimpleUrlAuthenticationFailureHandler failure = new SimpleUrlAuthenticationFailureHandler("/?login=error");
            failure.setAllowSessionCreation(false);

            http
                    .addFilterBefore(new LoginRateLimitFilter(loginLimiter), OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(oauth -> oauth
                            // 스프링 기본 로그인 화면(/login)은 쓰지 않는다. 로그인 버튼은 첫 화면에 있다
                            .loginPage("/")
                            .clientRegistrationRepository(new InMemoryClientRegistrationRepository(kakao.registration()))
                            .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                            .userInfoEndpoint(user -> user.userService(new KakaoOAuth2UserService(adminMembers)))
                            .successHandler(new LoginSuccessHandler(kakao.sessionIdleSeconds(), members))
                            .failureHandler(failure));
        }
        return http.build();
    }

    /**
     * 아이디 · 비밀번호로 로그인하는 사용자는 없다(비밀번호를 저장하지 않는다).
     * 이 빈이 없으면 스프링 부트가 임시 비밀번호를 가진 사용자 "user" 를 만들고 로그에 비밀번호를 찍는다.
     */
    @Bean
    UserDetailsService noPasswordUsers() {
        return new InMemoryUserDetailsManager();
    }
}
