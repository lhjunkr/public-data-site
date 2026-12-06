package kr.hojun.policymatch.admin;

import java.util.List;
import kr.hojun.policymatch.match.MatchResultCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 정책 숨김 관리 API. 잘못된 정보 · 부적절한 공고를 원본이 고쳐질 때까지 사용자 화면에서 내린다.
 *
 *   GET  /api/v1/admin/policies?q=…          → 번호 · 원본 식별자 · 제목 일부로 찾기(최대 30건)
 *   GET  /api/v1/admin/policies/hidden       → 지금 숨긴 정책
 *   POST /api/v1/admin/policies/{id}/hide    → 숨기기. 본문 {"reason":"…"}(1~200자, 필수)
 *   POST /api/v1/admin/policies/{id}/unhide  → 숨김 풀기
 *
 * 숨기면 검색 · 상세 페이지(404) · 신청처 이동(404) · 즐겨찾기 목록 · 주간 메일에서 모두 빠진다.
 * 숨김 · 해제 직후 매칭 결과 캐시를 비운다. 비우지 않으면 캐시에 남은 검색 결과에 숨긴 정책이 수집 때까지 계속 보인다.
 * UPDATE 는 문장 하나라 바로 커밋되고, 그 뒤에 비우므로 비운 직후의 검색은 바뀐 값을 읽는다.
 *
 * 권한은 다른 관리 API 와 같이 시큐리티 규칙이 확인한다(ADMIN 역할). 사유를 필수로 받는 이유는, 몇 주 뒤 숨긴 목록을 보고
 * 왜 숨겼는지 · 이제 풀어도 되는지 판단하려면 그때의 이유가 남아 있어야 하기 때문이다.
 *
 * 배경: docs/decisions.md D-036
 */
@RestController
@RequestMapping("/api/v1/admin/policies")
public class AdminPolicyController {

    private static final Logger log = LoggerFactory.getLogger(AdminPolicyController.class);

    static final int REASON_MAX = 200;
    static final int QUERY_MAX = 100;

    private final AdminPolicyStore store;
    private final MatchResultCache cache;

    public AdminPolicyController(AdminPolicyStore store, MatchResultCache cache) {
        this.store = store;
        this.cache = cache;
    }

    /** 사유 · 검색어는 사람이 넣는 값이므로 앞뒤 공백을 떼고 길이를 본다. */
    public record HideRequest(String reason) {}

    @GetMapping
    public List<AdminPolicyItem> search(@RequestParam(name = "q", defaultValue = "") String q) {
        String query = q.strip();
        if (query.isEmpty() || query.length() > QUERY_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q 는 1~" + QUERY_MAX + "자로 넣어 주십시오.");
        }
        return store.search(query);
    }

    @GetMapping("/hidden")
    public List<AdminPolicyItem> hidden() {
        return store.hidden();
    }

    @PostMapping("/{id}/hide")
    public AdminPolicyItem hide(@PathVariable long id, @RequestBody(required = false) HideRequest body,
                                Authentication who) {
        String reason = body == null || body.reason() == null ? "" : body.reason().strip();
        if (reason.isEmpty() || reason.length() > REASON_MAX) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "숨기는 사유를 1~" + REASON_MAX + "자로 적어 주십시오.");
        }
        if (store.hide(id, reason) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 정책입니다: " + id);
        }
        cache.clear();
        log.info("정책 숨김 — id {} · 사유: {} · {}", id, reason, by(who));
        return store.find(id).orElseThrow();
    }

    @PostMapping("/{id}/unhide")
    public AdminPolicyItem unhide(@PathVariable long id, Authentication who) {
        if (store.unhide(id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "없는 정책입니다: " + id);
        }
        cache.clear();
        log.info("정책 숨김 해제 — id {} · {}", id, by(who));
        return store.find(id).orElseThrow();
    }

    /** 로그에 남길 '누가'. 카카오 회원번호는 남기지 않고 어느 길로 들어왔는지만 남긴다. */
    private static String by(Authentication who) {
        if (who == null) {
            return "알 수 없음";
        }
        return AdminTokenFilter.PRINCIPAL.equals(who.getName()) ? "관리 토큰" : "관리자 로그인";
    }
}
