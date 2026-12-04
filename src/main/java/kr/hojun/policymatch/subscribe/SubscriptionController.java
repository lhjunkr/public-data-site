package kr.hojun.policymatch.subscribe;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import kr.hojun.policymatch.match.ApiErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 알림 구독 API. 오류 응답 형식은 매칭 · 의견 API 와 같은 {status, error, message} 이다.
 *
 *   GET  /api/v1/subscriptions/available          → 200 {available}   화면이 '알림 받기' 버튼을 보일지 정한다
 *   POST /api/v1/subscriptions                    → 202 {message}     신청 · 확인 메일 발송(아직 구독 아님)
 *   POST /api/v1/subscriptions/confirm            → 200 · 404 · 410   확인 페이지의 버튼
 *   POST /api/v1/subscriptions/unsubscribe?t=토큰 → 200               수신거부(메일 앱 '구독 취소' · 수신거부 페이지)
 *
 * 쿠키로 사용자를 알아보지 않으므로(신청은 공개, 확인은 메일 속 토큰이 열쇠) CSRF 검사에서 뺀다(SecurityConfig).
 *
 * 배경: docs/decisions.md D-032
 */
@RestController
@RequestMapping("/api/v1/subscriptions")
public class SubscriptionController {

    static final String ACCEPTED_MESSAGE = "확인 메일을 보냈습니다. " + SubscriptionStore.CONFIRM_HOURS
            + "시간 안에 메일의 링크를 열어 '구독 확인'을 눌러야 구독이 시작됩니다. "
            + "메일이 보이지 않으면 스팸함을 확인하고, " + SubscriptionStore.RESEND_MINUTES + "분 뒤 다시 신청해 주세요.";

    private final SubscriptionService service;

    public SubscriptionController(SubscriptionService service) {
        this.service = service;
    }

    @GetMapping("/available")
    public Map<String, Boolean> available() {
        return Map.of("available", service.available());
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> subscribe(@RequestBody SubscribeRequest request, HttpServletRequest http) {
        service.subscribe(request, http.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("message", ACCEPTED_MESSAGE));
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(@RequestBody ConfirmRequest request, HttpServletRequest http) {
        String token = request == null ? null : request.token();
        return switch (service.confirm(token, http.getRemoteAddr())) {
            case CONFIRMED -> ResponseEntity.ok(Map.of("message",
                    "구독이 시작되었습니다. 이 조건에 맞는 새 정책과 마감이 가까운 정책을 주 1회 이메일로 보내 드립니다."));
            case NOT_FOUND -> body(HttpStatus.NOT_FOUND,
                    "이미 확인했거나 더 이상 쓸 수 없는 링크입니다. 가장 최근에 받은 확인 메일의 링크를 열어 주세요.");
            case EXPIRED -> body(HttpStatus.GONE,
                    "확인 기한(" + SubscriptionStore.CONFIRM_HOURS + "시간)이 지났습니다. 사이트에서 다시 신청해 주세요.");
        };
    }

    /**
     * 수신거부(RFC 8058 1클릭). 메일 앱의 '구독 취소' 버튼은 메일 헤더 List-Unsubscribe 의 주소로
     * 본문 "List-Unsubscribe=One-Click"(application/x-www-form-urlencoded)을 담아 POST 한다. 수신거부 페이지도 같은 주소를 부른다.
     * 토큰은 쿼리 ?t= 로 받고 본문은 보지 않는다. 이미 해지된 토큰도 200 이다(같은 요청을 여러 번 보내도 결과가 같다).
     */
    @PostMapping("/unsubscribe")
    public Map<String, String> unsubscribe(@RequestParam(name = "t", required = false) String token) {
        boolean removed = service.unsubscribe(token);
        return Map.of("message", removed
                ? "수신거부되었습니다. 이메일 주소와 조건을 지웠고, 더 이상 알림 메일을 보내지 않습니다."
                : "이미 수신거부된 상태입니다. 더 이상 알림 메일이 가지 않습니다.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleStatus(ResponseStatusException e) {
        return body(e.getStatusCode(), e.getReason());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return body(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다. age · income 은 숫자여야 합니다.");
    }

    private static ResponseEntity<ApiErrorResponse> body(HttpStatusCode code, String message) {
        HttpStatus status = HttpStatus.valueOf(code.value());
        return ResponseEntity.status(status).body(new ApiErrorResponse(status.value(), status.getReasonPhrase(), message));
    }
}
