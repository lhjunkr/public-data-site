package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

/**
 * 카카오 연결 끊기 요청 모양 (12/25). 진짜 카카오 대신 이 컴퓨터에 가짜 서버를 띄워 받은 요청을 본다.
 * 카카오 문서: POST /v1/user/unlink · Authorization: KakaoAK {어드민 키} · target_id_type=user_id · target_id={회원번호}
 */
class KakaoUnlinkClientTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> contentType = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String start(int status, String response) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/user/unlink", exchange -> {
            calls.incrementAndGet();
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/user/unlink";
    }

    @Test
    void 어드민_키와_회원번호를_카카오가_정한_모양으로_보낸다() throws IOException {
        String url = start(200, "{\"id\":4321098765}");

        assertTrue(new KakaoUnlinkClient("test-admin-key", url).unlink("4321098765"));

        assertEquals(1, calls.get());
        assertEquals("KakaoAK test-admin-key", authorization.get());
        assertTrue(contentType.get().startsWith("application/x-www-form-urlencoded"), contentType.get());
        assertTrue(body.get().contains("target_id_type=user_id"), body.get());
        assertTrue(body.get().contains("target_id=4321098765"), body.get());
    }

    @Test
    void 카카오가_거절하면_예외로_알린다() throws IOException {
        String url = start(401, "{\"msg\":\"wrong appKey\",\"code\":-401}");
        assertThrows(RestClientException.class, () -> new KakaoUnlinkClient("wrong-key", url).unlink("1"));
    }

    @Test
    void 어드민_키가_없으면_부르지_않는다() throws IOException {
        String url = start(200, "{}");
        assertFalse(new KakaoUnlinkClient("  ", url).unlink("1"));
        assertEquals(0, calls.get());
    }
}
