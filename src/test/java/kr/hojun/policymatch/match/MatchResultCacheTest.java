package kr.hojun.policymatch.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import kr.hojun.policymatch.batch.PolicyDataChangedEvent;
import kr.hojun.policymatch.collect.Source;
import org.junit.jupiter.api.Test;

/**
 * 매칭 결과 캐시의 규칙. DB 와 스프링 없이, DB 를 몇 번 읽었는지(loader 호출 수)로 확인한다.
 *
 * 배경: docs/decisions.md D-027
 */
class MatchResultCacheTest {

    /** 소득 상한 경계값. 정책 상한이 3,000 · 5,000 만원 두 가지라고 가정한다. */
    private static final long[] THRESHOLDS = {3000, 5000};

    private final AtomicInteger thresholdLoads = new AtomicInteger();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-17T03:00:00Z")); // 한국 시간 낮 12시
    private final MatchResultCache cache = new MatchResultCache(() -> {
        thresholdLoads.incrementAndGet();
        return THRESHOLDS;
    }, true, 30_000, clock);

    private final AtomicInteger dbReads = new AtomicInteger();

    private List<MatchedPolicy> search(int age, String sido, Long income, String job) {
        return cache.get(age, sido, income, job, () -> {
            dbReads.incrementAndGet();
            return List.of(policy(dbReads.get()));
        });
    }

    @Test
    void 같은_조건의_두_번째_검색은_DB_를_읽지_않는다() {
        List<MatchedPolicy> first = search(25, "11", null, null);
        List<MatchedPolicy> second = search(25, "11", null, null);

        assertEquals(1, dbReads.get(), "두 번째는 캐시에서");
        assertSame(first, second);
        assertEquals(1, thresholdLoads.get(), "소득 경계값도 세대마다 한 번만 읽는다");
        assertEquals(1, cache.stats().hits());
        assertEquals(1, cache.stats().misses());
    }

    @Test
    void 나이_시도_취업_상태가_다르면_따로_읽는다() {
        search(25, "11", null, null);
        search(26, "11", null, null);
        search(25, "26", null, null);
        search(25, "11", null, "0013003");

        assertEquals(4, dbReads.get());
    }

    @Test
    void 같은_소득_구간이면_소득이_달라도_같은_결과를_쓴다() {
        // 상한 3,000 과 5,000 사이: 3,001 ~ 5,000 은 모든 정책에서 비교 결과가 같다
        search(25, "11", 3001L, null);
        search(25, "11", 4200L, null);
        search(25, "11", 5000L, null);

        assertEquals(1, dbReads.get());
    }

    @Test
    void 상한을_넘는_순간_구간이_바뀐다() {
        // SQL: 소득 > 상한 이면 미충족. 5,000 은 상한 5,000 과 같아 충족, 5,001 은 미충족 → 다른 결과
        search(25, "11", 5000L, null);
        search(25, "11", 5001L, null);

        assertEquals(2, dbReads.get());
    }

    @Test
    void 소득_없음과_소득_0은_다른_키다() {
        // 소득이 없으면 금액비교 정책은 모두 판단불가, 0 이면 상한 이하라 충족 → 결과가 다르다
        search(25, "11", null, null);
        search(25, "11", 0L, null);

        assertEquals(2, dbReads.get());
    }

    @Test
    void 소득_구간_번호는_소득보다_작은_상한의_개수다() {
        assertEquals(MatchResultCache.NO_INCOME, MatchResultCache.incomeBucket(null, THRESHOLDS));
        assertEquals(0, MatchResultCache.incomeBucket(0L, THRESHOLDS));
        assertEquals(0, MatchResultCache.incomeBucket(3000L, THRESHOLDS));
        assertEquals(1, MatchResultCache.incomeBucket(3001L, THRESHOLDS));
        assertEquals(1, MatchResultCache.incomeBucket(5000L, THRESHOLDS));
        assertEquals(2, MatchResultCache.incomeBucket(5001L, THRESHOLDS));
        assertEquals(0, MatchResultCache.incomeBucket(9999L, new long[0]), "경계가 없으면 소득은 결과를 바꾸지 않는다");
    }

    @Test
    void 정규화가_끝나면_비우고_다시_읽는다() {
        search(25, "11", null, null);

        cache.onPolicyDataChanged(new PolicyDataChangedEvent(Source.ALIO));
        search(25, "11", null, null);

        assertEquals(2, dbReads.get(), "수집 완료 뒤 첫 검색은 새 데이터를 읽는다");
        assertEquals(2, thresholdLoads.get(), "소득 경계값도 다시 읽는다");
        assertEquals(1, cache.stats().generation());
    }

    @Test
    void 날짜가_바뀌면_다시_읽는다() {
        // 마감일을 오늘과 비교하므로, 자정이 지나면 어제 마감인 정책이 빠져야 한다
        search(25, "11", null, null);

        clock.set(Instant.parse("2026-12-17T15:00:00Z")); // 한국 시간 다음 날 0시
        search(25, "11", null, null);

        assertEquals(2, dbReads.get());
    }

    @Test
    void 읽는_도중에_비워지면_그_결과는_다음_검색에_쓰지_않는다() throws Exception {
        // 한 검색이 DB 를 읽는 동안 다른 스레드에서 정규화가 끝나 캐시를 비운 경우. 그 검색이 가져온 것은 옛 데이터일 수 있다
        Thread normalizeDone = new Thread(cache::clear);
        cache.get(25, "11", null, null, () -> {
            dbReads.incrementAndGet();
            normalizeDone.start();
            waitUntil(() -> cache.stats().generation() == 1); // 비우기가 세대를 올린 뒤에 옛 결과를 돌려준다
            return List.of(policy(0));
        });
        normalizeDone.join(5_000);

        search(25, "11", null, null);

        assertEquals(2, dbReads.get(), "옛 결과는 옛 세대 키로 들어가 다시 읽히지 않는다 → 새로 읽는다");
    }

    @Test
    void 실패한_검색은_넣지_않는다() {
        Supplier<List<MatchedPolicy>> failing = () -> {
            dbReads.incrementAndGet();
            throw new IllegalStateException("DB 연결 실패");
        };
        assertThrows(IllegalStateException.class, () -> cache.get(25, "11", null, null, failing));

        search(25, "11", null, null);

        assertEquals(2, dbReads.get(), "실패는 저장되지 않아 다음 검색이 다시 읽는다");
    }

    @Test
    void 결과가_0건이어도_캐시한다() {
        cache.get(80, "11", null, null, () -> { dbReads.incrementAndGet(); return List.of(); });
        cache.get(80, "11", null, null, () -> { dbReads.incrementAndGet(); return List.of(); });

        assertEquals(1, dbReads.get());
    }

    @Test
    void 꺼져_있으면_매번_읽는다() {
        MatchResultCache off = new MatchResultCache(() -> THRESHOLDS, false, 30_000, clock);
        AtomicInteger reads = new AtomicInteger();
        off.get(25, "11", null, null, () -> { reads.incrementAndGet(); return List.of(); });
        off.get(25, "11", null, null, () -> { reads.incrementAndGet(); return List.of(); });

        assertEquals(2, reads.get());
        assertFalse(off.stats().enabled());
    }

    @Test
    void 상태에_담긴_정책_수를_센다() {
        cache.get(25, "11", null, null, () -> List.of(policy(1), policy(2), policy(3)));
        cache.get(26, "11", null, null, () -> List.of(policy(4)));

        MatchCacheStats stats = cache.stats();
        assertEquals(2, stats.entries());
        assertEquals(4, stats.policies());
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 5_000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < deadline, "5초 안에 조건이 참이 되지 않았다");
            Thread.onSpinWait();
        }
    }

    private static MatchedPolicy policy(long id) {
        return new MatchedPolicy(id, "정책 " + id, "주거", "전월세", null, null, null,
                IncomeStatus.UNKNOWN, null, false, List.of("housing.rent"), "youth", null, null, false, false);
    }

    /** 시각을 바꿀 수 있는 시계. 운영과 같은 한국 시간대. */
    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return MatchResultCache.SEOUL;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
