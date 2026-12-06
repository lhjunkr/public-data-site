package kr.hojun.policymatch.auth;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 스프링 시큐리티 적용 후의 규칙.
 *
 * 다른 통합 테스트의 MockMvc 는 보안 필터 없이 컨트롤러만 부른다. 여기서는 springSecurity() 로 필터를 모두 거친다.
 *  - 비로그인 요청은 세션을 만들지 않는다 = 쿠키가 생기지 않는다(비로그인 쿠키 0개 원칙)
 *  - 쿠키로 사용자를 알아보지 않는 공개 API · 관리용 API 는 CSRF 토큰 없이 그대로 동작한다
 *  - 로그아웃처럼 세션으로 사용자를 알아보는 요청은 CSRF 토큰이 있어야 한다
 * 카카오 키는 build.gradle 의 가짜 값(test-kakao-client)이라 실제 카카오로는 요청이 가지 않는다.
 *
 * 배경: docs/decisions.md D-024 · D-031
 */
@SpringBootTest
class SecurityRulesTest {

    @Autowired WebApplicationContext context;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** 요청 제한(검색 · 의견 · 로그인 시작)이 다른 테스트와 섞이지 않게 테스트마다 다른 IP 를 쓴다. */
    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    /** 세션이 없으면 Set-Cookie(JSESSIONID)도 없다. */
    private static ResultMatcher noSession() {
        return result -> assertNull(result.getRequest().getSession(false), "비로그인 요청이 세션(쿠키)을 만들었다");
    }

    @Test
    void 비로그인_화면과_조회_API는_세션을_만들지_않는다() throws Exception {
        mvc.perform(get("/").with(from("198.51.100.1"))).andExpect(status().isOk()).andExpect(noSession());
        mvc.perform(get("/privacy.html").with(from("198.51.100.1"))).andExpect(status().isOk()).andExpect(noSession());
        mvc.perform(get("/api/v1/categories").with(from("198.51.100.1"))).andExpect(status().isOk()).andExpect(noSession());
    }

    @Test
    void 쿠키를_쓰지_않는_공개_API는_CSRF_토큰_없이_컨트롤러까지_간다() throws Exception {
        // 400 은 CSRF 를 통과해 컨트롤러의 입력 검사까지 갔다는 뜻이다(CSRF 에 막히면 403). 일부러 틀린 값을 보내 DB 에 쓰지 않는다
        mvc.perform(post("/api/v1/policies/match").with(from("198.51.100.2"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(noSession());
        mvc.perform(post("/api/v1/feedback").with(from("198.51.100.2"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(noSession());
        mvc.perform(post("/api/v1/usage/tab").param("code", "no-such-tab").with(from("198.51.100.2")))
                .andExpect(status().isBadRequest())
                .andExpect(noSession());
        // 알림 구독: 이 테스트에는 메일 키가 없어(build.gradle) 신청은 503 이다. 403(CSRF)만 아니면 통과한 것이다
        mvc.perform(post("/api/v1/subscriptions").with(from("198.51.100.2"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(noSession());
        mvc.perform(post("/api/v1/subscriptions/confirm").with(from("198.51.100.2"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(noSession());
    }

    @Test
    void 관리용_API는_CSRF가_아니라_관리용_토큰이_막는다() throws Exception {
        // 헤더를 단 요청은 CSRF 검사에서 빠진다. 403(CSRF) 이 아니라 AdminTokenFilter 의
        // 401(틀린 토큰) 또는 503(서버에 토큰 없음)이어야 한다. 로컬 .env 에 토큰이 있으면 401, CI 처럼 없으면 503
        // 역할별 규칙(비로그인 401 · 일반 회원 403 · 관리자 200)은 AdminAccessTest 에서 본다(D-036)
        int status = mvc.perform(post("/api/v1/admin/alert-test").header("X-Admin-Token", "wrong-token")
                        .with(from("198.51.100.3")))
                .andReturn().getResponse().getStatus();
        assertTrue(status == 401 || status == 503, "status=" + status);
    }

    @Test
    void 로그인한_사람도_공개_API는_CSRF_토큰_없이_쓴다() throws Exception {
        mvc.perform(post("/api/v1/feedback").with(oauth2Login()).with(from("198.51.100.4"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 비로그인이_로그인_상태를_물으면_세션_없이_답한다() throws Exception {
        mvc.perform(get("/api/v1/me").with(from("198.51.100.5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loginAvailable").value(true))
                .andExpect(jsonPath("$.loggedIn").value(false))
                .andExpect(jsonPath("$.csrfToken").isEmpty())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(noSession());
    }

    @Test
    void 로그인하면_로그인_상태와_CSRF_토큰을_준다() throws Exception {
        mvc.perform(get("/api/v1/me").with(oauth2Login()).with(from("198.51.100.6")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loggedIn").value(true))
                .andExpect(jsonPath("$.csrfHeader").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.csrfToken").isNotEmpty());
    }

    @Test
    void 로그인이_필요한_API는_비로그인에게_401이고_세션을_만들지_않는다() throws Exception {
        mvc.perform(get("/api/v1/me/favorites").with(from("198.51.100.7")))
                .andExpect(status().isUnauthorized())
                .andExpect(noSession());
    }

    @Test
    void 비로그인이_CSRF_검사_대상에_보내면_403() throws Exception {
        // 이때 세션(쿠키)이 생기지 않는지(SessionOnlyCsrfTokenRepository)는 실제 톰캣을 띄우는 SessionCookieTest 가 확인한다.
        // 여기서 noSession() 을 확인하면 안 된다. 테스트 도구 csrf() 가 한 번 쓰이면 같은 컨텍스트의 토큰 저장소를
        // 테스트용(세션에 저장)으로 바꿔 끼워, 실행 순서에 따라 결과가 달라진다(WithdrawalApiTest 에서 발견).
        mvc.perform(post("/logout").with(from("198.51.100.14")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/me").with(from("198.51.100.14")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/me/favorites/merge").with(from("198.51.100.14"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 로그아웃은_CSRF_토큰이_없으면_403() throws Exception {
        mvc.perform(post("/logout").with(oauth2Login()).with(from("198.51.100.8")))
                .andExpect(status().isForbidden());
    }

    @Test
    void 로그아웃하면_세션과_쿠키를_지우고_204() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/logout").session(session).with(oauth2Login()).with(csrf()).with(from("198.51.100.9")))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("JSESSIONID", 0));
        assertTrue(session.isInvalid());
    }

    @Test
    void 로그인_시작은_카카오로_보내고_동의항목을_요청하지_않는다() throws Exception {
        MvcResult result = mvc.perform(get("/oauth2/authorization/kakao").with(from("198.51.100.10")))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = URLDecoder.decode(result.getResponse().getHeader("Location"), StandardCharsets.UTF_8);
        assertTrue(location.startsWith("https://kauth.kakao.com/oauth/authorize?"), location);
        assertTrue(location.contains("response_type=code"), location);
        assertTrue(location.contains("client_id=test-kakao-client"), location);
        assertTrue(location.contains("redirect_uri=http://localhost/login/oauth2/code/kakao"), location);
        assertTrue(location.contains("state="), location);
        assertFalse(location.contains("scope="), location);
        // 돌아왔을 때 state 를 맞춰 보려고 이때 처음으로 세션이 생긴다
        assertNotNull(result.getRequest().getSession(false));
    }

    @Test
    void 로그인_시작은_같은_IP에서_1분에_10번까지() throws Exception {
        for (int i = 0; i < LoginRateLimiter.MAX_PER_MINUTE; i++) {
            mvc.perform(get("/oauth2/authorization/kakao").with(from("198.51.100.11")))
                    .andExpect(status().is3xxRedirection());
        }
        mvc.perform(get("/oauth2/authorization/kakao").with(from("198.51.100.11")))
                .andExpect(status().isTooManyRequests())
                .andExpect(noSession());
        // 다른 IP 는 영향을 받지 않는다
        mvc.perform(get("/oauth2/authorization/kakao").with(from("198.51.100.12")))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void 카카오에서_취소하고_돌아오면_첫_화면에_안내하고_세션을_만들지_않는다() throws Exception {
        // 기억해 둔 로그인 요청(state)이 없는 콜백은 실패 → /?login=error
        mvc.perform(get("/login/oauth2/code/kakao").param("error", "access_denied").param("state", "unknown")
                        .with(from("198.51.100.13")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?login=error"))
                .andExpect(noSession());
    }
}
