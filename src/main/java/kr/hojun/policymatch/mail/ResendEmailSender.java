package kr.hojun.policymatch.mail;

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
 * Resend 로 메일을 보낸다.
 * 요청: POST https://api.resend.com/emails · Authorization: Bearer {API 키}
 * 본문: {"from": "...", "to": ["..."], "subject": "...", "text": "...", "html": "...", "headers": {...}} → 200 {"id": "..."}
 * 헤더(headers)와 Idempotency-Key 도 함께 보낼 수 있다(주간 요약 메일의 수신거부 · 중복 방지용).
 *
 *  1. SMTP 대신 HTTPS API 를 쓴다. 기존 RestClient 를 그대로 쓰므로 새 라이브러리가 필요 없고,
 *     오라클 클라우드 서버의 25번 포트 차단과도 관계없다.
 *  2. 키가 없으면 꺼진다. mail.resend.api-key 가 비면 enabled() = false 이고 구독 기능 전체가 꺼진다(카카오 키와 같은 방식).
 *     테스트는 build.gradle 이 빈 값을 넣어 실제 Resend 로 보내지 않는다.
 *  3. 타임아웃: 연결 3초, 읽기 5초. 사용자가 신청 버튼을 누르고 기다리는 요청이기 때문이다.
 *  4. 실패는 예외로 알린다. 상태 코드와 Resend 오류 종류(name)만 담고, 응답 본문 전체 · 받는 주소는 로그에 남기지 않는다.
 *
 * 배경: docs/decisions.md D-032
 */
@Component
public class ResendEmailSender implements EmailSender {

    private final String apiKey;
    private final String url;
    private final String from;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public ResendEmailSender(@Value("${mail.resend.api-key:}") String apiKey,
                             @Value("${mail.resend.url:https://api.resend.com/emails}") String url,
                             @Value("${mail.from:}") String from,
                             ObjectMapper objectMapper) {
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.url = url;
        this.from = from == null ? "" : from.strip();
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public boolean enabled() {
        return !apiKey.isEmpty() && !from.isEmpty();
    }

    @Override
    public void send(OutgoingEmail email) {
        if (!enabled()) {
            throw new IllegalStateException("메일 발송 설정(mail.resend.api-key · mail.from)이 없습니다.");
        }
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("from", from);
        json.put("to", List.of(email.to()));
        json.put("subject", email.subject());
        json.put("text", email.text());
        json.put("html", email.html());
        if (!email.headers().isEmpty()) {
            json.put("headers", email.headers());   // 수신거부 헤더(RFC 8058) 등
        }
        byte[] body = objectMapper.writeValueAsString(json).getBytes(StandardCharsets.UTF_8);
        try {
            restClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .header(HttpHeaders.USER_AGENT, "chajaga/1.0")
                    .headers(h -> {
                        // 배치가 같은 메일을 다시 보내려 해도(재시도 · 중복 실행) Resend 는 24시간 안의 같은 키를 한 번만 보낸다
                        if (email.idempotencyKey() != null) {
                            h.set("Idempotency-Key", email.idempotencyKey());
                        }
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            throw new EmailSendException(e.getStatusCode().value(),
                    "HTTP " + e.getStatusCode().value() + " " + errorName(e.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            throw new EmailSendException(0, e.getClass().getSimpleName());
        }
    }

    /** Resend 오류 응답 {"name": "daily_quota_exceeded", "message": "..."} 에서 name 만 꺼낸다. message 는 주소가 들어 있을 수 있어 버린다. */
    private String errorName(String responseBody) {
        try {
            JsonNode node = objectMapper.readTree(responseBody);
            JsonNode name = node.get("name");
            // 값 추출 메서드 이름이 Jackson 2 → 3 에서 바뀌었으므로(JsonNodes 참고) toString() 결과에서 따옴표만 벗긴다
            String raw = name == null ? "" : name.toString().replace("\"", "");
            if (raw.matches("[a-z_]{1,50}")) {
                return raw;
            }
        } catch (RuntimeException ignored) {
            // 본문이 JSON 이 아니면 오류 종류를 알 수 없다
        }
        return "unknown";
    }
}
