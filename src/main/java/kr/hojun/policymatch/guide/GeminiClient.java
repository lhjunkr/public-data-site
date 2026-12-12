package kr.hojun.policymatch.guide;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Gemini API 로 가이드 칸을 추출한다 (D-039 · D-041 ②). 구조는 mail.ResendEmailSender 와 같다.
 * 요청: POST {base-url}/models/{model}:generateContent · 헤더 x-goog-api-key: {API 키}
 * 본문: {"systemInstruction": {...}, "contents": [...], "generationConfig": {"responseFormat": {"text": {"mimeType": "APPLICATION_JSON", "schema": {...}}}, ...}}
 * 응답: candidates[0].content.parts[].text (JSON 글) · candidates[0].finishReason · usageMetadata(토큰 수)
 *
 *  1. SDK 대신 HTTPS API 를 기존 RestClient 로 부른다. 새 라이브러리가 필요 없고, 요청 모양이 코드에 그대로 보인다.
 *  2. 키가 없으면 꺼진다. guide.gemini.api-key 가 비면 enabled() = false (카카오 · Resend 키와 같은 방식).
 *     테스트는 build.gradle 이 빈 값을 넣어 실제 Gemini 로 보내지 않는다.
 *  3. 응답 형식을 JSON 스키마로 고정한다(responseFormat). 형식이 어긋난 글이 와도 12/13 검증기가 한 번 더 막는다.
 *  4. 타임아웃: 연결 5초, 읽기 120초(설정). 사용자가 기다리는 요청이 아니라 배치이고, 긴 공고는 생성에 수십 초가 걸린다.
 *  5. 실패는 예외로 알린다. 상태 코드 · Gemini 오류 종류(status) · 메시지 앞부분만 담는다. API 키는 어디에도 남기지 않는다.
 *     재시도할지는 부르는 쪽이 정한다(GeminiException.retryable — 429 · 5xx · 연결 실패).
 *  6. 공개 원문만 보낸다. 사용자 입력은 이 클래스로 들어올 길이 없다(GuideInput 이 policy 칼럼만 묶음, D-041 ②).
 */
@Component
public class GeminiClient {

    private static final int MAX_ERROR_MESSAGE = 300;

    private final String apiKey;
    private final String baseUrl;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GeminiClient(@Value("${guide.gemini.api-key:}") String apiKey,
                        @Value("${guide.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl,
                        @Value("${guide.gemini.read-timeout-seconds:120}") int readTimeoutSeconds,
                        ObjectMapper objectMapper) {
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public boolean enabled() {
        return !apiKey.isEmpty();
    }

    public GeminiResult generate(GeminiRequest request) {
        if (!enabled()) {
            throw new IllegalStateException("Gemini 설정(guide.gemini.api-key)이 없습니다.");
        }
        byte[] body = objectMapper.writeValueAsString(requestBody(request)).getBytes(StandardCharsets.UTF_8);
        long started = System.nanoTime();
        String response;
        try {
            response = restClient.post()
                    .uri(baseUrl + "/models/" + request.model() + ":generateContent")
                    .header("x-goog-api-key", apiKey)
                    .header(HttpHeaders.USER_AGENT, "chajaga/1.0")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new GeminiException(e.getStatusCode().value(), errorSummary(e.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            throw new GeminiException(0, e.getClass().getSimpleName());
        }
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        return parse(response, elapsedMs);
    }

    /** 요청 본문. 키 이름은 Gemini REST 문서 그대로(카멜 표기). */
    Map<String, Object> requestBody(GeminiRequest request) {
        Map<String, Object> textFormat = new LinkedHashMap<>();
        // 열거형(TextResponseFormat.MimeType) 이름으로 보낸다. "application/json" 은 400 INVALID_ARGUMENT (12/12 실측)
        textFormat.put("mimeType", "APPLICATION_JSON");
        textFormat.put("schema", objectMapper.readTree(request.responseSchemaJson()));

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("responseFormat", Map.of("text", textFormat));
        config.put("maxOutputTokens", request.maxOutputTokens());
        if (request.thinkingLevel() != null && !request.thinkingLevel().isBlank()) {
            // 비우면 모델 기본값(Flash-Lite 는 MINIMAL). 생각 토큰도 출력 요금이라 필요할 때만 올린다
            config.put("thinkingConfig", Map.of("thinkingLevel", request.thinkingLevel()));
        }

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("systemInstruction", Map.of("parts", List.of(Map.of("text", request.systemInstruction()))));
        json.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", request.userText())))));
        json.put("generationConfig", config);
        return json;
    }

    GeminiResult parse(String response, long elapsedMs) {
        JsonNode root = objectMapper.readTree(response);
        JsonNode usage = root.path("usageMetadata");
        int prompt = intOf(usage.path("promptTokenCount"));
        int output = intOf(usage.path("candidatesTokenCount"));
        int thoughts = intOf(usage.path("thoughtsTokenCount"));
        int total = intOf(usage.path("totalTokenCount"));
        String modelVersion = stringOf(root.path("modelVersion"));

        JsonNode candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.size() == 0) {
            // 입력이 차단되면 후보 없이 promptFeedback.blockReason 만 온다
            String block = stringOf(root.path("promptFeedback").path("blockReason"));
            return new GeminiResult("", "BLOCKED" + (block.isEmpty() ? "" : ":" + block),
                    prompt, output, thoughts, total, modelVersion, elapsedMs);
        }
        JsonNode first = candidates.get(0);
        StringBuilder text = new StringBuilder();
        JsonNode parts = first.path("content").path("parts");
        if (parts.isArray()) {
            for (int i = 0; i < parts.size(); i++) {
                JsonNode part = parts.get(i);
                if ("true".equals(part.path("thought").toString())) {
                    continue;   // 생각 요약은 결과가 아니다
                }
                text.append(stringOf(part.path("text")));
            }
        }
        return new GeminiResult(text.toString(), stringOf(first.path("finishReason")),
                prompt, output, thoughts, total, modelVersion, elapsedMs);
    }

    /** 오류 응답 {"error": {"code": 429, "status": "RESOURCE_EXHAUSTED", "message": "..."}} → "RESOURCE_EXHAUSTED: 메시지 앞부분". */
    private String errorSummary(String responseBody) {
        try {
            JsonNode error = objectMapper.readTree(responseBody).path("error");
            String status = stringOf(error.path("status"));
            String message = stringOf(error.path("message")).replace('\n', ' ');
            if (message.length() > MAX_ERROR_MESSAGE) {
                message = message.substring(0, MAX_ERROR_MESSAGE) + "…";
            }
            if (!status.isEmpty() || !message.isEmpty()) {
                return (status.isEmpty() ? "ERROR" : status) + (message.isEmpty() ? "" : ": " + message);
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON 이 아니면(프록시 HTML 등) 오류 종류를 알 수 없다
        }
        return "unknown";
    }

    /** 문자열 노드 → 자바 문자열. toString() 은 JSON 표기(따옴표 · \n 이스케이프 포함)라 readValue 로 한 번 풀어야 원래 글이 된다. */
    private String stringOf(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        String raw = node.toString();
        return raw.startsWith("\"") ? objectMapper.readValue(raw, String.class) : raw;
    }

    private static int intOf(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return 0;
        }
        try {
            return Integer.parseInt(node.toString().replace("\"", "").strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
