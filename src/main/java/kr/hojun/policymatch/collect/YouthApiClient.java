package kr.hojun.policymatch.collect;

import java.net.URI;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 온통청년 청년정책 API 호출을 맡는다.
 *
 * 다음 두 가지를 반드시 처리한다.
 *  1. 타임아웃: 상대 서버가 응답하지 않을 때 스레드가 무한정 묶이지 않게 한다.
 *  2. HTML 응답 감지: 인증키가 틀리면 이 API 는 JSON 대신 로그인 HTML 을 HTTP 200 으로 돌려준다.
 *     그대로 파싱하면 엉뚱한 곳에서 터지므로, 본문 첫 글자가 '<' 이면 바로 예외로 바꾼다.
 */
@Component
public class YouthApiClient {

    private static final Logger log = LoggerFactory.getLogger(YouthApiClient.class);
    private static final int MAX_ATTEMPTS = 3;

    /** 4xx 이지만 이 API 가 일시적인 오류에도 내는 코드. 나머지 4xx 는 바로 포기한다. */
    private static final Set<Integer> RETRYABLE_4XX = Set.of(400, 403, 429);
    private static final long RETRY_BASE_DELAY_MS = 1000;

    private final YouthApiProperties props;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public YouthApiClient(YouthApiProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.getConnectTimeout());
        factory.setReadTimeout(props.getReadTimeout());

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("Accept", "application/json")
                .defaultHeader("User-Agent", "policy-match/1.0")
                .build();
    }

    /** 한 페이지를 가져와 JSON 트리로 돌려준다. */
    public JsonNode fetchPage(int pageNum) {
        if (props.getKey() == null || props.getKey().isBlank()) {
            throw new YouthApiException(
                    "youth.api.key 가 비어 있습니다. .env 에 YOUTH_API_KEY 를 설정하십시오.");
        }

        URI uri = UriComponentsBuilder.fromUriString(props.getBaseUrl())
                .queryParam("apiKeyNm", props.getKey())
                .queryParam("pageNum", pageNum)
                .queryParam("pageSize", props.getPageSize())
                .queryParam("rtnType", "json")
                .encode()
                .build()
                .toUri();

        String body = getWithRetry(uri, pageNum);

        if (body == null || body.isBlank()) {
            throw new YouthApiException("응답 본문이 비어 있습니다 (page=" + pageNum + ")");
        }

        String trimmed = body.stripLeading();
        if (trimmed.startsWith("<")) {
            String head = trimmed.substring(0, Math.min(120, trimmed.length()));
            throw new YouthApiException(
                    "JSON 이 아니라 HTML 이 돌아왔습니다. 인증키 오류일 가능성이 큽니다. 앞부분: " + head);
        }

        try {
            JsonNode root = objectMapper.readTree(body);
            log.debug("page={} resultCode={}", pageNum, JsonNodes.text(root.path("resultCode")));
            return root;
        } catch (RuntimeException e) {
            throw new YouthApiException("JSON 파싱 실패 (page=" + pageNum + ")", e);
        }
    }

    /**
     * 실패하면 같은 페이지를 짧은 간격으로 다시 요청한다.
     *
     * 공공 API 는 간헐적으로 5xx 나 연결 끊김을 낸다. 한 번 실패했다고 38페이지짜리 수집을
     * 통째로 버리는 것은 낭비라서 재시도한다. 다만 4xx 는 대개 몇 번을 보내도 결과가 같으므로 바로 포기한다.
     * 예외는 400 · 403 · 429 다. 이 API 는 일시적인 오류에도 400 과 403 을 준다(실제 사례).
     *  - 9페이지가 400(e002 invalid param data)으로 실패했는데, 같은 요청을 다시 보내자 200 이 왔다.
     *  - 31페이지가 403(e001 invalid api key)으로 실패했다. 같은 키로 1~30페이지는 직전 48초 동안 성공했고,
     *    다음 날에는 39페이지 모두 성공했다.
     * 인증키가 정말 틀린 경우에도 3번(대기 약 3초) 만에 포기하므로 손해가 작다.
     *
     * 배경: docs/decisions.md D-017 · D-022
     */
    private String getWithRetry(URI uri, int pageNum) {
        RuntimeException last = null;

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return restClient.get().uri(uri).retrieve().body(String.class);

            } catch (HttpClientErrorException e) {
                // 4xx: 대개 재시도해도 소용없다. 단 이 API 가 일시 오류에 쓰는 400 · 403 과 429(요청 과다)는 다시 시도한다
                int code = e.getStatusCode().value();
                if (!RETRYABLE_4XX.contains(code)) {
                    throw new YouthApiException(describe(pageNum, attempt, e), e);
                }
                last = e;

            } catch (ResourceAccessException | HttpServerErrorException e) {
                // 타임아웃 · 연결 끊김 · 5xx: 잠시 뒤 다시 시도한다
                last = e;

            } catch (RestClientException e) {
                throw new YouthApiException(describe(pageNum, attempt, e), e);
            }

            if (attempt < MAX_ATTEMPTS) {
                long waitMs = RETRY_BASE_DELAY_MS * attempt;
                log.warn("page={} {}회차 실패, {}ms 뒤 재시도 — {}", pageNum, attempt, waitMs,
                        last == null ? "?" : last.getMessage());
                sleepQuietly(waitMs);
            }
        }

        throw new YouthApiException(describe(pageNum, MAX_ATTEMPTS, last), last);
    }

    /** 실패 설명 문자열. 원인을 숨기지 않고 예외 종류와 원문 메시지를 그대로 남겨, 로그 없이도 원인을 알 수 있게 한다. */
    private String describe(int pageNum, int attempt, Throwable cause) {
        String type = cause == null ? "알 수 없음" : cause.getClass().getSimpleName();
        String msg = cause == null ? "" : String.valueOf(cause.getMessage());
        return "API 호출 실패 (page=" + pageNum + ", 시도=" + attempt + ") " + type + ": " + msg;
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new YouthApiException("호출이 중단되었습니다.", e);
        }
    }
}
