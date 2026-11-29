package kr.hojun.policymatch.usage;

import kr.hojun.policymatch.admin.AdminToken;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 사용 지표 보기 (12/19). 다른 관리용 API 처럼 X-Admin-Token 이 있어야 한다(AdminToken).
 * 읽기 전에 메모리에 있던 값을 먼저 DB 에 쓴다 → 방금 누른 것까지 보인다(1분을 기다리지 않음).
 */
@RestController
@RequestMapping("/api/v1/admin/usage")
public class AdminUsageController {

    static final int MAX_DAYS = 90;

    private final UsageCounter counter;
    private final UsageStore store;
    private final AdminToken adminToken;

    public AdminUsageController(UsageCounter counter, UsageStore store, AdminToken adminToken) {
        this.counter = counter;
        this.store = store;
        this.adminToken = adminToken;
    }

    /** 오늘을 포함한 최근 days 일 (기본 7, 최대 90) */
    @GetMapping
    public UsageReport report(@RequestParam(value = "days", defaultValue = "7") int days,
                              @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        adminToken.check(token);
        if (days < 1 || days > MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days 는 1~" + MAX_DAYS + " 사이여야 합니다.");
        }
        int flushed = counter.flush();
        return UsageReport.of(store.since(counter.today().minusDays(days - 1L)), flushed);
    }
}
