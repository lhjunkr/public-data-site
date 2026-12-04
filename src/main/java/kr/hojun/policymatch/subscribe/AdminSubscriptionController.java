package kr.hojun.policymatch.subscribe;

import java.util.Map;
import kr.hojun.policymatch.admin.AdminToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 알림 구독 관리용 API. 다른 관리용 API 와 같이 X-Admin-Token 이 있어야 한다.
 *
 *   GET  /api/v1/admin/subscriptions                    → 상태별 행 수 {active, pending}(주소는 보여 주지 않는다)
 *   POST /api/v1/admin/subscriptions/digest             → 주간 요약을 지금 한 번 실행한다(예약 실행과 같은 규칙)
 *   POST /api/v1/admin/subscriptions/digest?force=true  → 7일 조건 없이 모든 구독을 처리한다. 시험용이지만 받는 사람에게 실제로 간다
 *
 * 배경: docs/decisions.md D-032
 */
@RestController
@RequestMapping("/api/v1/admin/subscriptions")
public class AdminSubscriptionController {

    private final SubscriptionStore store;
    private final SubscriptionDigestJob digestJob;
    private final AdminToken adminToken;

    public AdminSubscriptionController(SubscriptionStore store, SubscriptionDigestJob digestJob, AdminToken adminToken) {
        this.store = store;
        this.digestJob = digestJob;
        this.adminToken = adminToken;
    }

    @GetMapping
    public Map<String, Integer> counts(@RequestHeader(value = "X-Admin-Token", required = false) String token) {
        adminToken.check(token);
        return store.countByStatus();
    }

    @PostMapping("/digest")
    public DigestResult digest(@RequestHeader(value = "X-Admin-Token", required = false) String token,
                               @RequestParam(name = "force", defaultValue = "false") boolean force) {
        adminToken.check(token);
        return digestJob.run(force);
    }
}
