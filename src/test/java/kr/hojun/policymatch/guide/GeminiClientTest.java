package kr.hojun.policymatch.guide;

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
 * Gemini 요청 형식 · 응답 해석. 실제 Gemini 대신 로컬에 가짜 서버를 띄운다(ResendEmailSenderTest 와 같은 방식).
 * Gemini 문서: POST /v1beta/models/{model}:generateContent · 헤더 x-goog-api-key ·
 * generationConfig.responseFormat.text = {"mimeType": "APPLICATION_JSON", "schema": {...}} — mimeType 은 열거형 이름(12/12 실측: "application/json" 은 400)
 */
class GeminiClientTest {

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> apiKey = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String start(int status, String response) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/", exchange -> {
            calls.incrementAndGet();
            path.set(exchange.getRequestURI().getPath());
            apiKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
    }

    private static GeminiRequest request(String thinkingLevel) {
        return new GeminiRequest("gemini-test", "규칙", "[제목]\n청년 월세", "{\"type\":\"object\"}", thinkingLevel, 4096);
    }

    /** 모델이 쓴 JSON 글은 응답 JSON 안에 문자열로 들어온다(따옴표가 \" 로 이스케이프됨). */
    private static final String OK = """
            {"candidates": [{"content": {"role": "model", "parts": [
                {"text": "생각 요약", "thought": true},
                {"text": "{\\"program_name\\": {\\"evidence\\": [\\"청년 월세\\"], \\"value\\": \\"청년 월세\\"}}"}
              ]}, "finishReason": "STOP"}],
             "usageMetadata": {"promptTokenCount": 1234, "candidatesTokenCount": 345, "thoughtsTokenCount": 12, "totalTokenCount": 1591},
             "modelVersion": "gemini-test-001"}
            """;

    @Test
    void 키와_원문과_응답_형식을_Gemini가_정한_모양으로_보낸다() throws IOException {
        String base = start(200, OK);

        new GeminiClient("test-key", base, 10, mapper).generate(request("MINIMAL"));

        assertEquals(1, calls.get());
        assertEquals("/v1beta/models/gemini-test:generateContent", path.get());
        assertEquals("test-key", apiKey.get());
        JsonNode json = mapper.readTree(body.get());
        assertEquals("\"규칙\"", json.path("systemInstruction").path("parts").get(0).path("text").toString());
        assertEquals("\"user\"", json.path("contents").get(0).path("role").toString());
        assertEquals("\"[제목]\\n청년 월세\"", json.path("contents").get(0).path("parts").get(0).path("text").toString());
        JsonNode config = json.path("generationConfig");
        assertEquals("\"APPLICATION_JSON\"", config.path("responseFormat").path("text").path("mimeType").toString());
        assertEquals("{\"type\":\"object\"}", config.path("responseFormat").path("text").path("schema").toString(), "스키마는 글이 아니라 JSON 객체로");
        assertEquals("4096", config.path("maxOutputTokens").toString());
        assertEquals("\"MINIMAL\"", config.path("thinkingConfig").path("thinkingLevel").toString());
    }

    @Test
    void 생각_단계를_비우면_보내지_않는다() throws IOException {
        String base = start(200, OK);

        new GeminiClient("test-key", base, 10, mapper).generate(request(""));

        assertTrue(mapper.readTree(body.get()).path("generationConfig").path("thinkingConfig").isMissingNode());
    }

    @Test
    void 응답에서_결과_글과_토큰_수를_꺼낸다_생각_요약은_뺀다() throws IOException {
        String base = start(200, OK);

        GeminiResult r = new GeminiClient("test-key", base, 10, mapper).generate(request(null));

        assertEquals("{\"program_name\": {\"evidence\": [\"청년 월세\"], \"value\": \"청년 월세\"}}", r.text(),
                "JSON 이스케이프가 한 번 풀린 글이어야 다시 JSON 으로 읽힌다");
        assertEquals("\"청년 월세\"", mapper.readTree(r.text()).path("program_name").path("value").toString());
        assertTrue(r.stopped());
        assertEquals(1234, r.promptTokens());
        assertEquals(345, r.outputTokens());
        assertEquals(12, r.thoughtsTokens());
        assertEquals(357, r.billedOutputTokens());
        assertEquals("gemini-test-001", r.modelVersion());
    }

    @Test
    void 입력이_차단되면_후보_없이_차단_이유를_돌려준다() throws IOException {
        String base = start(200, "{\"promptFeedback\": {\"blockReason\": \"SAFETY\"}, \"usageMetadata\": {\"promptTokenCount\": 10}}");

        GeminiResult r = new GeminiClient("test-key", base, 10, mapper).generate(request(null));

        assertEquals("BLOCKED:SAFETY", r.finishReason());
        assertFalse(r.stopped());
        assertEquals("", r.text());
    }

    @Test
    void 요청_한도_초과는_다시_시도할_수_있는_실패로_알린다() throws IOException {
        String base = start(429, "{\"error\": {\"code\": 429, \"status\": \"RESOURCE_EXHAUSTED\", \"message\": \"Quota exceeded\"}}");

        GeminiException e = assertThrows(GeminiException.class,
                () -> new GeminiClient("test-key", base, 10, mapper).generate(request(null)));

        assertEquals(429, e.status());
        assertTrue(e.retryable());
        assertEquals("RESOURCE_EXHAUSTED: Quota exceeded", e.getMessage());
        assertFalse(e.getMessage().contains("test-key"), "키는 메시지에 남기지 않는다");
    }

    @Test
    void 잘못된_요청은_다시_시도하지_않는다() throws IOException {
        String base = start(400, "{\"error\": {\"code\": 400, \"status\": \"INVALID_ARGUMENT\", \"message\": \"Invalid JSON payload\"}}");

        GeminiException e = assertThrows(GeminiException.class,
                () -> new GeminiClient("test-key", base, 10, mapper).generate(request(null)));

        assertEquals(400, e.status());
        assertFalse(e.retryable());
    }

    @Test
    void 키가_없으면_꺼지고_부르지_않는다() {
        GeminiClient client = new GeminiClient("  ", "http://127.0.0.1:9/v1beta", 10, mapper);

        assertFalse(client.enabled());
        assertThrows(IllegalStateException.class, () -> client.generate(request(null)));
    }
}
