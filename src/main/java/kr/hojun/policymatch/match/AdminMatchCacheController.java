package kr.hojun.policymatch.match;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 매칭 결과 캐시 상태를 보여 주는 관리용 API.
 * 부하 측정 때 적중률을 보거나, 운영 중 캐시가 제때 비워지는지 확인할 때 쓴다.
 * 다른 관리용 API 와 같이 ADMIN 역할이 있어야 한다(SecurityConfig: 관리자 로그인 또는 X-Admin-Token).
 */
@RestController
@RequestMapping("/api/v1/admin/match-cache")
public class AdminMatchCacheController {

    private final MatchResultCache cache;

    public AdminMatchCacheController(MatchResultCache cache) {
        this.cache = cache;
    }

    @GetMapping
    public MatchCacheStats stats() {
        return cache.stats();
    }
}
