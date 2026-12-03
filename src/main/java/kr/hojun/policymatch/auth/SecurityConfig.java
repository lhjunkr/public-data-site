package kr.hojun.policymatch.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import kr.hojun.policymatch.member.MemberStore;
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
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

/**
 * 스프링 시큐리티 규칙 (D-031, 12/24). 요청은 아래 순서로 걸러진다.
 *
 * 1. CSRF — 세션 쿠키로 사람을 알아보는 요청(로그아웃, 12/25 즐겨찾기 저장)만 토큰을 요구한다.
 *    아래 CSRF_EXEMPT 는 쿠키로 사람을 알아보지 않는 요청이라 위조돼도 공격자가 직접 보내는 것과 같다 → 검사하지 않는다.
 *    목록에 이름을 하나하나 적는다: 앞으로 만드는 POST 는 적지 않는 한 자동으로 CSRF 검사를 받는다(빠뜨려도 안전한 쪽).
 *    토큰은 세션 안에 둔다(기본 HttpSessionCsrfTokenRepository). 쿠키에 두는 방식은 비로그인에게도 쿠키를 심어
 *    '쿠키 없음'(D-024)이 깨진다.
 * 2. 인가 — 로그인이 필요한 API 는 /api/v1/me/** 아래에만 둔다. 비로그인은 로그인 화면으로 보내지 않고 401(화면 fetch 가 처리).
 *    나머지는 지금처럼 모두 공개다. 로그인은 선택 기능이라 사이트 전체를 막고 공개 경로를 나열하면, 빠뜨린 경로가 깨진다.
 *    관리용 API(/api/v1/admin/**)는 지금처럼 컨트롤러가 X-Admin-Token 으로 막는다(AdminToken). 12/28 ADMIN 역할로 옮긴다.
 * 3. 카카오 로그인 — 키가 있을 때만 켠다(KakaoLogin). 로그인 시작은 IP 당 1분 10번(LoginRateLimitFilter).
 *
 * 세션은 앱 메모리(톰캣 기본)에만 둔다. 세션 · 쿠키 설정은 application.properties 의 server.servlet.session.* 에 있다.
 */
@Configuration
public class SecurityConfig {

    /** CSRF 검사를 하지 않는 요청 — 쿠키를 쓰지 않는 공개 API(12/26 · 12/27 알림 구독 3개 추가)와 헤더 토큰을 쓰는 관리용 API */
    static final String[] CSRF_EXEMPT = {
            "/api/v1/policies/match",   // 검색 (공개)
            "/api/v1/feedback",         // 의견 보내기 (공개, IP 요청 제한)
            "/api/v1/usage/tab",        // 탭 누름 지표 (공개)
            "/api/v1/subscriptions",          // 알림 구독 신청 (공개, IP 요청 제한 · 확인 메일, D-032 12/26)
            "/api/v1/subscriptions/confirm",  // 구독 확인 — 쿠키가 아니라 메일 속 토큰이 열쇠다. 위조 요청은 토큰을 모른다
            "/api/v1/subscriptions/unsubscribe", // 수신거부 (12/27) — 메일 앱 서버가 쿠키 없이 POST 한다(RFC 8058). 열쇠는 주소의 토큰
            "/api/v1/admin/**"          // 관리용 — X-Admin-Token 헤더. 다른 사이트는 이 헤더를 실어 보낼 수 없다
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, KakaoLogin kakao, LoginRateLimiter loginLimiter,
                                            MemberStore members) throws Exception {
        http
                // 토큰은 세션이 이미 있을 때만 저장한다(12/25): 비로그인 POST 가 403 을 받으면서 세션까지 만들지 않게
                .csrf(csrf -> csrf
                        .csrfTokenRepository(new SessionOnlyCsrfTokenRepository())
                        .ignoringRequestMatchers(CSRF_EXEMPT))
                .authorizeHttpRequests(auth -> auth
                        // "/api/v1/me/**" 는 "/api/v1/me" 자신도 포함하므로 로그인 상태 조회(GET)를 먼저 연다.
                        // 같은 주소의 DELETE(회원 탈퇴, 12/25)는 아래 줄에 걸려 로그인이 필요하다
                        .requestMatchers(HttpMethod.GET, "/api/v1/me").permitAll()
                        .requestMatchers("/api/v1/me/**").authenticated()
                        .anyRequest().permitAll())
                // 로그인이 필요한데 안 했으면 302(로그인 화면) 대신 401. 화면은 fetch 결과로 "로그인이 필요합니다"를 띄운다
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // 로그인 전에 가려던 요청을 세션에 저장하는 기능을 끈다. 켜 두면 401 이 날 때마다 비로그인에게 세션(쿠키)이 생긴다
                .requestCache(RequestCacheConfigurer::disable)
                // 스프링 시큐리티는 모든 응답에 "Cache-Control: no-cache, no-store" 를 붙인다. 공개 화면 · 정적 파일의
                // 지금 캐시 동작을 바꾸지 않으려고 끄고, 사람마다 다른 응답(/api/v1/me)에만 컨트롤러가 no-store 를 붙인다.
                // 나머지 보안 헤더(nosniff · X-Frame-Options 등)는 Caddy 와 같은 값이라 그대로 둔다(Caddy 가 덮어씀, 12/2).
                .headers(h -> h.cacheControl(HeadersConfigurer.CacheControlConfig::disable))
                // POST /logout + CSRF 토큰 → 세션 삭제 · 쿠키 삭제 → 204. 화면은 새로고침 없이 버튼만 바꾼다.
                // 카카오 계정 자체에서 로그아웃시키지는 않는다(우리 서비스에서만 로그아웃).
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
                        .deleteCookies("JSESSIONID"));

        if (kakao.enabled()) {
            // 로그인 실패(카카오에서 취소 · state 불일치 등) → 첫 화면에 안내. 실패 사유를 세션에 적지 않게 해 세션을 새로 만들지 않는다
            SimpleUrlAuthenticationFailureHandler failure = new SimpleUrlAuthenticationFailureHandler("/?login=error");
            failure.setAllowSessionCreation(false);

            http
                    .addFilterBefore(new LoginRateLimitFilter(loginLimiter), OAuth2AuthorizationRequestRedirectFilter.class)
                    .oauth2Login(oauth -> oauth
                            // 스프링이 만드는 기본 로그인 화면(/login)을 쓰지 않는다. 로그인 버튼은 첫 화면에 있다
                            .loginPage("/")
                            .clientRegistrationRepository(new InMemoryClientRegistrationRepository(kakao.registration()))
                            .authorizedClientRepository(new DiscardingAuthorizedClientRepository())
                            .userInfoEndpoint(user -> user.userService(new KakaoOAuth2UserService()))
                            .successHandler(new LoginSuccessHandler(kakao.sessionIdleSeconds(), members))
                            .failureHandler(failure));
        }
        return http.build();
    }

    /**
     * 아이디 · 비밀번호 사용자는 없다(비밀번호를 저장하지 않는다, 12월 계획).
     * 이 빈이 없으면 스프링 부트가 임시 비밀번호를 가진 사용자 "user" 를 만들고 로그에 비밀번호를 찍는다.
     */
    @Bean
    UserDetailsService noPasswordUsers() {
        return new InMemoryUserDetailsManager();
    }
}
