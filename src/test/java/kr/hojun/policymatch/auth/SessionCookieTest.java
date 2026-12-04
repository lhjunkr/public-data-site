package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 실제 톰캣을 띄워 Set-Cookie 헤더를 직접 확인한다.
 * MockMvc 는 세션을 만들어도 Set-Cookie 를 쓰지 않으므로, 쿠키가 정말 없는지 · 쿠키 속성(HttpOnly · SameSite · Secure)은
 * 여기서만 확인할 수 있다. X-Forwarded-For · X-Forwarded-Proto 헤더로 Caddy 뒤의 요청을 흉내 낸다.
 *
 * 배경: docs/decisions.md D-025 · D-031
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionCookieTest {

    @Value("${local.server.port}")
    int port;

    /** 리다이렉트를 따라가지 않는다(HttpClient 기본값). 302 응답의 헤더를 그대로 확인한다. */
    private final HttpClient client = HttpClient.newHttpClient();

    private HttpRequest.Builder request(String path, String userIp) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("X-Forwarded-For", userIp);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void 비로그인_요청에는_쿠키가_하나도_없다() throws Exception {
        for (String path : List.of("/", "/privacy.html", "/api/v1/me", "/api/v1/categories")) {
            HttpResponse<String> r = send(request(path, "203.0.113.31").GET());
            assertEquals(200, r.statusCode(), path);
            assertTrue(r.headers().allValues("Set-Cookie").isEmpty(), path + " → " + r.headers().allValues("Set-Cookie"));
        }
        // 검색 POST 도 CSRF 토큰 없이 컨트롤러까지 가고(403 이 아니라 입력 검사의 400) 쿠키를 만들지 않는다.
        // 일부러 나이를 빼고 보낸다. 올바른 조건으로 보내면 결과가 DB 의 시도 데이터에 따라 달라지기 때문이다
        // (CI 의 빈 DB 에서는 시도 '11' 이 없어 200 이 아니었다. 로컬 DB 에는 수집한 데이터가 있어 통과했었다).
        HttpResponse<String> match = send(request("/api/v1/policies/match", "203.0.113.31")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"sido\":\"11\"}")));
        assertEquals(400, match.statusCode(), match.body());
        assertTrue(match.body().contains("age"), match.body());
        assertTrue(match.headers().allValues("Set-Cookie").isEmpty(), match.headers().allValues("Set-Cookie").toString());

        // CSRF 검사 대상에 토큰 없이 보내도 403 만 받고 쿠키는 생기지 않는다(SessionOnlyCsrfTokenRepository).
        // 기본 저장소였다면 토큰을 저장하려고 세션을 만들어 Set-Cookie 가 붙는다. 이 검사는 MockMvc 가 아니라 여기서만 한다
        // (테스트 도구 csrf() 가 MockMvc 컨텍스트의 토큰 저장소를 바꿔 끼우기 때문이다. SecurityRulesTest 주석 참고).
        List<HttpRequest.Builder> unsafe = List.of(
                request("/logout", "203.0.113.31").POST(HttpRequest.BodyPublishers.noBody()),
                request("/api/v1/me", "203.0.113.31").DELETE(),
                request("/api/v1/me/favorites/merge", "203.0.113.31")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}")));
        for (HttpRequest.Builder builder : unsafe) {
            HttpResponse<String> r = send(builder);
            assertEquals(403, r.statusCode(), r.uri().toString());
            assertTrue(r.headers().allValues("Set-Cookie").isEmpty(), r.uri() + " → " + r.headers().allValues("Set-Cookie"));
        }
    }

    @Test
    void 로그인을_시작하면_세션_쿠키_1개가_HttpOnly_SameSite_Lax로_생긴다() throws Exception {
        HttpResponse<String> r = send(request("/oauth2/authorization/kakao", "203.0.113.32").GET());

        assertEquals(302, r.statusCode());
        List<String> cookies = r.headers().allValues("Set-Cookie");
        assertEquals(1, cookies.size(), cookies.toString());
        String cookie = cookies.get(0);
        assertTrue(cookie.startsWith("JSESSIONID="), cookie);
        assertTrue(cookie.contains("HttpOnly"), cookie);
        assertTrue(cookie.contains("SameSite=Lax"), cookie);
        assertFalse(cookie.contains("Secure"), "http 요청에는 Secure 를 붙이지 않는다(로컬 확인용): " + cookie);
    }

    @Test
    void https_프록시_뒤에서는_Secure_쿠키와_https_콜백_주소를_쓴다() throws Exception {
        HttpResponse<String> r = send(request("/oauth2/authorization/kakao", "203.0.113.33")
                .header("X-Forwarded-Proto", "https").GET());

        assertEquals(302, r.statusCode());
        String cookie = r.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("Secure"), cookie);
        String location = URLDecoder.decode(r.headers().firstValue("Location").orElseThrow(), StandardCharsets.UTF_8);
        assertTrue(location.contains("redirect_uri=https://"), location);
        assertTrue(location.contains("/login/oauth2/code/kakao"), location);
    }
}
