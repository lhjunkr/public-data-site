package kr.hojun.policymatch.member;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import kr.hojun.policymatch.match.ApiErrorResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * 로그인한 사람의 즐겨찾기 API. 모두 /api/v1/me/** 아래라 로그인이 필요하고(SecurityConfig),
 * CSRF 예외 목록에 없으므로 변경 요청(PUT · DELETE · POST)에는 X-CSRF-TOKEN 헤더가 있어야 한다.
 *
 *  - GET    /api/v1/me/favorites                목록(현재 제목 · 마감일)
 *  - PUT    /api/v1/me/favorites/{policyId}     저장(이미 있으면 그대로) → 204
 *  - DELETE /api/v1/me/favorites/{policyId}     해제(없어도 204)
 *  - POST   /api/v1/me/favorites/merge          로그인 직후 한 번: 브라우저 목록을 합치고 전체 목록을 돌려준다
 *
 * 화면은 로그인한 동안 서버 목록을 기준으로 브라우저 사본을 덮어쓴다(favorites.js).
 * 사람마다 응답이 다르므로 no-store 를 붙인다.
 *
 * 배경: docs/decisions.md D-031
 */
@RestController
@RequestMapping("/api/v1/me/favorites")
public class MeFavoritesController {

    /** 합칠 때 한 번에 받는 번호 수 상한. 브라우저 상한(200)보다 넉넉하게 잡아 터무니없는 요청만 막는다. */
    static final int MERGE_LIMIT = 1000;

    public record ListResponse(List<FavoriteItem> items, int max, Integer added) {}

    public record MergeRequest(List<Long> policyIds) {}

    private final CurrentMember current;
    private final FavoriteStore store;

    public MeFavoritesController(CurrentMember current, FavoriteStore store) {
        this.current = current;
        this.store = store;
    }

    @GetMapping
    public ResponseEntity<ListResponse> list(HttpServletRequest request) {
        long memberId = current.require(request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ListResponse(store.list(memberId), store.max(), null));
    }

    @PutMapping("/{policyId}")
    public ResponseEntity<Void> add(@PathVariable long policyId, HttpServletRequest request) {
        long memberId = current.require(request);
        switch (store.add(memberId, policyId)) {
            case NO_POLICY -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 정책입니다.");
            case FULL -> throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "즐겨찾기는 " + store.max() + "개까지 저장할 수 있습니다.");
            default -> { }
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @DeleteMapping("/{policyId}")
    public ResponseEntity<Void> remove(@PathVariable long policyId, HttpServletRequest request) {
        long memberId = current.require(request);
        store.remove(memberId, policyId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/merge")
    public ResponseEntity<ListResponse> merge(@RequestBody(required = false) MergeRequest body,
                                              HttpServletRequest request) {
        long memberId = current.require(request);
        List<Long> ids = body == null || body.policyIds() == null ? List.of() : body.policyIds();
        if (ids.size() > MERGE_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "한 번에 합칠 수 있는 정책 수를 넘었습니다.");
        }
        int added = store.merge(memberId, ids);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ListResponse(store.list(memberId), store.max(), added));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleStatus(ResponseStatusException e) {
        return body(e.getStatusCode(), e.getReason());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        return body(HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다. policyIds 는 숫자 배열이어야 합니다.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return body(HttpStatus.BAD_REQUEST, "정책 번호는 숫자여야 합니다.");
    }

    private static ResponseEntity<ApiErrorResponse> body(HttpStatusCode code, String message) {
        HttpStatus status = HttpStatus.valueOf(code.value());
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiErrorResponse(status.value(), status.getReasonPhrase(), message));
    }
}
