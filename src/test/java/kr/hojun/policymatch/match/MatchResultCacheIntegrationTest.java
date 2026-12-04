package kr.hojun.policymatch.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import kr.hojun.policymatch.batch.PolicyDataChangedEvent;
import kr.hojun.policymatch.collect.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 실제 DB · 스프링에서 캐시를 켠 채로 매칭 결과 캐시를 확인한다.
 * 첫 검색 뒤 DB 의 정책을 직접 꺼도 두 번째 검색 결과에 그대로 있으면, 두 번째는 DB 를 읽지 않은 것이다.
 * 정규화 완료 이벤트를 보내면 캐시가 비워져 세 번째 검색은 DB 의 현재 상태를 읽는다.
 *
 * 배경: docs/decisions.md D-027
 */
@SpringBootTest(properties = "match.cache.enabled=true")
@Transactional
class MatchResultCacheIntegrationTest {

    @Autowired PolicyMatchService service;
    @Autowired MatchResultCache cache;
    @Autowired ApplicationEventPublisher events;
    @Autowired JdbcTemplate jdbc;

    private final MatchRequest request = new MatchRequest(25, "99", null, null);

    @BeforeEach
    void setUp() {
        // 테스트마다 데이터가 되돌려지므로(@Transactional) 캐시도 비우고 시작한다
        cache.clear();
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
        jdbc.update("""
                INSERT INTO policy (source, policy_no, title, min_age, max_age, view_count)
                VALUES ('youth', 'T-CACHE', '캐시 시험 정책', 19, 39, 0)
                """);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) SELECT id, '99' FROM policy WHERE policy_no = 'T-CACHE'");
        jdbc.update("""
                INSERT INTO policy_category (policy_id, category_code)
                SELECT id, 'housing.rent' FROM policy WHERE policy_no = 'T-CACHE'
                """);
    }

    @Test
    void 두_번째_검색은_DB_를_읽지_않고_정규화가_끝나면_다시_읽는다() {
        assertTrue(contains(service.match(request)), "첫 검색: DB 에서 읽음");
        MatchCacheStats afterFirst = cache.stats();

        jdbc.update("UPDATE policy SET active = FALSE WHERE policy_no = 'T-CACHE'");
        boolean stillThere = contains(service.match(request));
        MatchCacheStats afterSecond = cache.stats();

        assertTrue(stillThere, "DB 에서는 꺼졌지만 캐시의 결과를 그대로 돌려줬다 = DB 를 읽지 않았다");
        assertEquals(afterFirst.hits() + 1, afterSecond.hits());
        assertEquals(afterFirst.misses(), afterSecond.misses());

        events.publishEvent(new PolicyDataChangedEvent(Source.YOUTH));

        assertFalse(contains(service.match(request)), "정규화 완료 뒤에는 DB 의 지금 상태를 읽는다");
        assertEquals(afterFirst.generation() + 1, cache.stats().generation());
    }

    private static boolean contains(MatchResponse response) {
        return response.policies().stream().anyMatch(p -> "캐시 시험 정책".equals(p.title()));
    }
}
