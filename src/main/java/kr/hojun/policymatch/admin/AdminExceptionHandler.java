package kr.hojun.policymatch.admin;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * admin 패키지의 관리 API(정책 숨김 · 수집 현황) 오류를 {error, message} 로 답한다. 관리자 화면이 message 를 그대로 보여 준다.
 *
 * 이게 없으면 스프링 부트 기본 오류 응답이 나가는데, 기본 설정은 사유(message)를 빼고 보내
 * "숨기는 사유를 적어 주십시오" 같은 안내가 화면에 닿지 않는다. 다른 관리 API(AdminBatchController)와 같은 모양으로 맞춘다.
 *
 * 배경: docs/decisions.md D-036
 */
@RestControllerAdvice(basePackageClasses = AdminExceptionHandler.class)
public class AdminExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException e) {
        HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
        String message = e.getReason() == null ? status.getReasonPhrase() : e.getReason();
        return ResponseEntity.status(status).body(Map.of("error", status.name(), "message", message));
    }

    /** 본문 JSON 을 읽을 수 없음(예: reason 에 객체) */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "BAD_REQUEST", "message", "요청 JSON 형식이 올바르지 않습니다. 예: {\"reason\":\"…\"}"));
    }

    /** 경로의 id 가 숫자가 아님(예: /api/v1/admin/policies/abc/hide) */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "BAD_REQUEST", "message", "정책 id 는 숫자여야 합니다."));
    }
}
