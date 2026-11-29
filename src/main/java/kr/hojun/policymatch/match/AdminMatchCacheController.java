package kr.hojun.policymatch.match;

import kr.hojun.policymatch.admin.AdminToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 매칭 결과 캐시 상태 확인 (12/17). 부하 측정 때 적중률을 보고, 운영에서 캐시가 비워지는지 확인한다.
 * 다른 관리용 API 처럼 X-Admin-Token 이 있어야 한다(AdminToken).
 */
@RestController
@RequestMapping("/api/v1/admin/match-cache")
public class AdminMatchCacheController {

    private final MatchResultCache cache;
    private final AdminToken adminToken;

    public AdminMatchCacheController(MatchResultCache cache, AdminToken adminToken) {
        this.cache = cache;
        this.adminToken = adminToken;
    }

    @GetMapping
    public MatchCacheStats stats(@RequestHeader(value = "X-Admin-Token", required = false) String token) {
        adminToken.check(token);
        return cache.stats();
    }
}
