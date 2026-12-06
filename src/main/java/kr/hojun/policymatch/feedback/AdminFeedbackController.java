package kr.hojun.policymatch.feedback;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 받은 의견을 조회하고, 답장을 마친 의견을 처리 완료로 바꾸는 관리용 API.
 * 다른 관리용 API 와 같이 ADMIN 역할이 있어야 한다(SecurityConfig: 관리자 로그인 또는 X-Admin-Token).
 * 이메일이 들어 있으므로 ADMIN 이 아니면 절대 열지 않는다. 인증은 컨트롤러가 아니라 시큐리티 규칙 한 곳에서 한다.
 *
 * 배경: docs/decisions.md D-024
 */
@RestController
@RequestMapping("/api/v1/admin/feedback")
public class AdminFeedbackController {

    private final FeedbackStore store;

    public AdminFeedbackController(FeedbackStore store) {
        this.store = store;
    }

    /** 상태별 최근 100건. 기본값은 아직 처리하지 않은 의견(NEW). */
    @GetMapping
    public List<FeedbackItem> list(@RequestParam(defaultValue = FeedbackStore.NEW) String status) {
        if (!FeedbackStore.NEW.equals(status) && !FeedbackStore.DONE.equals(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status 는 NEW 또는 DONE 입니다.");
        }
        return store.list(status);
    }

    /** 답장 · 처리를 마친 것으로 표시한다. 이메일은 이때 지운다. */
    @PostMapping("/{id}/done")
    public Map<String, Object> done(@PathVariable long id) {
        if (store.markDone(id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 의견입니다: " + id);
        }
        return Map.of("id", id, "status", FeedbackStore.DONE);
    }
}
