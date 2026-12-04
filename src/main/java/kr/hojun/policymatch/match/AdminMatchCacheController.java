package kr.hojun.policymatch.match;

import kr.hojun.policymatch.admin.AdminToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 매칭 결과 캐시 상태를 보여 주는 관리용 API.
 * 부하 측정 때 적중률을 보거나, 운영 중 캐시가 제때 비워지는지 확인할 때 쓴다.
 * 다른 관리용 API 와 같이 X-Admin-Token 헤더가 있어야 한다.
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
