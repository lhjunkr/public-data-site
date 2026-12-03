package kr.hojun.policymatch.mail;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Resend 발송 요청 모양 (D-032, 12/26). 진짜 Resend 대신 이 컴퓨터에 가짜 서버를 띄워 받은 요청을 본다.
 * Resend 문서: POST /emails · Authorization: Bearer {API 키} · {"from", "to": [...], "subject", "text", "html"}
 */
class ResendEmailSenderTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> contentType = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> idempotencyKey = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String start(int status, String response) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/emails", exchange -> {
            calls.incrementAndGet();
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            idempotencyKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/emails";
    }

    private static OutgoingEmail mail() {
        return new OutgoingEmail("me@example.com", "[찾아가] 제목", "글 본문", "<p>HTML 본문</p>");
    }

    @Test
    void 키와_메일을_Resend가_정한_모양으로_보낸다() throws IOException {
        String url = start(200, "{\"id\":\"49a3999c-0ce1-4ea6-ab68-afcd6dc2e794\"}");

        new ResendEmailSender("re_test_key", url, "찾아가 <noreply@mail.chajaga.com>", mapper).send(mail());

        assertEquals(1, calls.get());
        assertEquals("Bearer re_test_key", authorization.get());
        assertTrue(contentType.get().startsWith("application/json"), contentType.get());
        JsonNode json = mapper.readTree(body.get());
        assertEquals("\"찾아가 <noreply@mail.chajaga.com>\"", json.get("from").toString());
        assertTrue(json.get("to").isArray(), "to 는 배열");
        assertEquals(1, json.get("to").size(), "받는 사람은 한 명");
        assertEquals("\"me@example.com\"", json.get("to").get(0).toString());
        assertEquals("\"[찾아가] 제목\"", json.get("subject").toString());
        assertEquals("\"글 본문\"", json.get("text").toString());
        assertEquals("\"<p>HTML 본문</p>\"", json.get("html").toString());
    }

    @Test
    void 머리글이_없으면_headers와_Idempotency_Key를_보내지_않는다() throws IOException {
        String url = start(200, "{\"id\":\"x\"}");

        new ResendEmailSender("re_test_key", url, "noreply@mail.chajaga.com", mapper).send(mail());

        assertTrue(mapper.readTree(body.get()).get("headers") == null, body.get());
        assertEquals(null, idempotencyKey.get());
    }

    @Test
    void 수신거부_머리글과_중복_방지_열쇠를_함께_보낸다() throws IOException {
        String url = start(200, "{\"id\":\"x\"}");
        OutgoingEmail digest = new OutgoingEmail("me@example.com", "주간", "글", "<p>글</p>",
                java.util.Map.of("List-Unsubscribe", "<https://chajaga.com/api/v1/subscriptions/unsubscribe?t=abc>",
                        "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"),
                "digest-1-2026-12-27T08:05");

        new ResendEmailSender("re_test_key", url, "noreply@mail.chajaga.com", mapper).send(digest);

        JsonNode headers = mapper.readTree(body.get()).get("headers");
        assertEquals("\"<https://chajaga.com/api/v1/subscriptions/unsubscribe?t=abc>\"", headers.get("List-Unsubscribe").toString());
        assertEquals("\"List-Unsubscribe=One-Click\"", headers.get("List-Unsubscribe-Post").toString());
        assertEquals("digest-1-2026-12-27T08:05", idempotencyKey.get());
    }

    @Test
    void Resend가_거절하면_상태와_오류_종류만_담은_예외() throws IOException {
        String url = start(429, "{\"statusCode\":429,\"name\":\"daily_quota_exceeded\",\"message\":\"me@example.com quota\"}");

        EmailSendException e = assertThrows(EmailSendException.class,
                () -> new ResendEmailSender("re_test_key", url, "noreply@mail.chajaga.com", mapper).send(mail()));

        assertEquals(429, e.status());
        assertEquals("HTTP 429 daily_quota_exceeded", e.getMessage());
        assertFalse(e.getMessage().contains("me@example.com"), "로그 · 알림으로 가는 메시지에 받는 주소가 없다");
    }

    @Test
    void 연결이_안_되면_상태_0인_예외() {
        // 127.0.0.1 의 1번 포트에는 아무것도 없어 연결이 바로 거부된다 (Resend 장애 흉내)
        EmailSendException e = assertThrows(EmailSendException.class,
                () -> new ResendEmailSender("re_test_key", "http://127.0.0.1:1/emails", "noreply@mail.chajaga.com", mapper)
                        .send(mail()));
        assertEquals(0, e.status());
    }

    @Test
    void 키나_보내는_주소가_없으면_꺼져_있고_부르지_않는다() throws IOException {
        String url = start(200, "{}");

        assertFalse(new ResendEmailSender("  ", url, "noreply@mail.chajaga.com", mapper).enabled());
        assertFalse(new ResendEmailSender("re_test_key", url, "", mapper).enabled());
        assertThrows(IllegalStateException.class,
                () -> new ResendEmailSender("", url, "noreply@mail.chajaga.com", mapper).send(mail()));
        assertEquals(0, calls.get());
    }
}
