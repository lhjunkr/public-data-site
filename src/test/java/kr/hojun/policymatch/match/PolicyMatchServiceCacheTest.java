package kr.hojun.policymatch.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

/**
 * 검색 → 캐시 → DB 의 연결을 확인한다. 기준: 같은 조건의 두 번째 요청은 DB 조회 없이 응답한다.
 * 저장소(DB 입구)를 부른 횟수를 메서드마다 센다. 0 이면 그 요청은 DB 를 쓰지 않은 것이다.
 *
 * 배경: docs/decisions.md D-027
 */
class PolicyMatchServiceCacheTest {

    /** DB 대신 쓰는 저장소. 부른 횟수를 센다. 시도 코드는 "11" 만 있다. */
    static class CountingRepository extends PolicyMatchRepository {
        final AtomicInteger sidoChecks = new AtomicInteger();
        final AtomicInteger matches = new AtomicInteger();
        final AtomicInteger thresholdReads = new AtomicInteger();

        CountingRepository() { super(null, null); }

        @Override
        public boolean sidoExists(String sido) {
            sidoChecks.incrementAndGet();
            return "11".equals(sido);
        }

        @Override
        public List<MatchedPolicy> match(int age, String sido, Long income, String job) {
            matches.incrementAndGet();
            return List.of(new MatchedPolicy(1, "정책", "주거", "전월세", null, null, null,
                    IncomeStatus.UNKNOWN, null, false, List.of("housing.rent"), "youth", null, null, false, false));
        }

        @Override
        public long[] incomeThresholds() {
            thresholdReads.incrementAndGet();
            return new long[] {3000, 5000};
        }

        int total() {
            return sidoChecks.get() + matches.get() + thresholdReads.get();
        }
    }

    private final CountingRepository repository = new CountingRepository();
    private final PolicyMatchService service = new PolicyMatchService(repository,
            new MatchResultCache(repository::incomeThresholds, true, 30_000, Clock.system(MatchResultCache.SEOUL)));

    @Test
    void 같은_조건의_두_번째_요청은_DB_조회_없이_응답한다() {
        MatchResponse first = service.match(new MatchRequest(25, "11", null, null));
        int afterFirst = repository.total();

        MatchResponse second = service.match(new MatchRequest(25, "11", null, null));

        assertEquals(3, afterFirst, "첫 요청: 소득 경계값 · 시도 확인 · 매칭 SQL");
        assertEquals(afterFirst, repository.total(), "두 번째 요청은 저장소를 한 번도 부르지 않았다");
        assertEquals(first, second);
    }

    @Test
    void 결과가_같은_소득이면_두_번째도_DB_없이() {
        service.match(new MatchRequest(25, "11", 3500L, "0013003"));
        int afterFirst = repository.total();

        service.match(new MatchRequest(25, "11", 4800L, "0013003"));

        assertEquals(afterFirst, repository.total());
    }

    @Test
    void 형식이_틀린_요청은_캐시를_보기_전에_400() {
        assertThrows(ResponseStatusException.class, () -> service.match(new MatchRequest(25, "서울", null, null)));

        assertEquals(0, repository.total(), "DB 를 전혀 부르지 않는다");
    }

    @Test
    void 없는_시도_코드는_캐시에_남지_않고_매번_400() {
        assertThrows(ResponseStatusException.class, () -> service.match(new MatchRequest(25, "46", null, null)));
        assertThrows(ResponseStatusException.class, () -> service.match(new MatchRequest(25, "46", null, null)));

        assertEquals(2, repository.sidoChecks.get());
        assertEquals(0, repository.matches.get());
    }
}
