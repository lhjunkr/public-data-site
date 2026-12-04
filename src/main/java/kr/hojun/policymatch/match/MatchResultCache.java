package kr.hojun.policymatch.match;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import kr.hojun.policymatch.batch.PolicyDataChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 매칭 결과 캐시.
 *
 * 결과가 같아지는 조건으로 다시 검색하면 DB 를 부르지 않고 메모리의 결과를 돌려준다.
 * 처리량의 한계가 DB 서버 CPU 이므로(실측), DB 작업을 통째로 건너뛰는 것이 가장 효과가 크다.
 *
 * [캐시 키 — 결과를 바꾸는 값만 모은다]
 *  - 나이 · 시도 · 취업 상태: SQL 에 그대로 들어가는 값.
 *  - 소득 → 구간 번호({@link #incomeBucket}): 소득을 그대로 키에 넣으면 값이 제각각이라 거의 적중하지 않는다.
 *    소득은 SQL 에서 "소득 > 정책의 소득 상한" 비교에만 쓰이므로, 두 소득 사이에 걸치는 상한이 없으면 결과가 같다.
 *    그래서 "소득보다 작은 상한의 개수"를 구간 번호로 쓴다(소득 없음은 -1).
 *    예) 상한이 3,000 · 5,000 뿐이면 소득 3,001 ~ 5,000 은 모두 구간 1 → 결과가 같다.
 *  - 오늘 날짜(한국): SQL 이 마감일을 CURDATE() 와 비교하므로 날짜가 바뀌면 결과도 바뀐다.
 *    날짜를 키에 넣었으니 자정이 지나면 자연스럽게 새로 조회한다(DB 시간대 +09:00 이 전제).
 *  - 세대(generation): 정규화가 끝날 때마다({@link PolicyDataChangedEvent}) 1 씩 올린다 = "수집이 끝나면 비운다".
 *
 * 세대를 키에 넣는 이유: 캐시를 비우는 순간 이미 DB 를 읽고 있던 검색이 끝나면서 옛 결과를 다시 넣을 수 있다.
 * 그 결과는 옛 세대 키로 들어가므로 다시는 읽히지 않고, 크기 상한에 밀려 자연히 사라진다.
 *
 * [크기와 동시성]
 * 저장된 결과들의 정책 수 합계로 크기를 제한한다(max-policies). 정책 1건이 메모리에서 약 0.66KB(합성 데이터로 추정)라
 * 기본값 30,000건 ≈ 20MB 다(앱 힙 384MB). 넘으면 가장 오래 안 쓴 것부터 버린다.
 * 같은 키를 여러 요청이 동시에 찾으면 DB 는 한 번만 읽고 나머지는 그 결과를 기다린다(Caffeine 의 get).
 * 대신 읽는 동안(수십 ~ 수백 ms) 내부 해시 칸이 같은 다른 키도 잠깐 기다릴 수 있다. 이 시간이 길어지면 AsyncCache 를 검토한다.
 *
 * [전제]
 * 앱 서버가 한 대라 메모리 캐시로 충분하다. 두 대가 되면 서버마다 따로 비워야 하므로 공용 캐시(Redis 등)를 다시 검토한다.
 * 테스트에서는 build.gradle 에서 끈다(match.cache.enabled=false). 테스트가 DB 에 직접 넣은 정책은 정규화를 거치지 않아
 * 캐시가 비워지지 않기 때문이다. 캐시 자체는 MatchResultCacheTest · MatchResultCacheIntegrationTest 가 켜고 검사한다.
 *
 * 배경: docs/decisions.md D-027
 */
@Component
public class MatchResultCache {

    private static final Logger log = LoggerFactory.getLogger(MatchResultCache.class);
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    static final int NO_INCOME = -1;

    /** 캐시 키. 이 값들이 모두 같으면 매칭 SQL 결과도 같다. */
    record Key(long generation, LocalDate date, int age, String sido, String job, int incomeBucket) {}

    /** 한 세대 동안 쓰는 소득 상한 목록(오름차순). 세대가 바뀌면 DB 에서 다시 읽는다. */
    private record Thresholds(long generation, long[] sorted) {}

    private final boolean enabled;
    private final Supplier<long[]> thresholdLoader;
    private final Clock clock;
    private final Cache<Key, List<MatchedPolicy>> cache;
    private final AtomicLong generation = new AtomicLong();
    private volatile Thresholds thresholds;

    @Autowired
    public MatchResultCache(PolicyMatchRepository repository,
                            @Value("${match.cache.enabled:true}") boolean enabled,
                            @Value("${match.cache.max-policies:30000}") long maxPolicies) {
        this(repository::incomeThresholds, enabled, maxPolicies, Clock.system(SEOUL));
    }

    MatchResultCache(Supplier<long[]> thresholdLoader, boolean enabled, long maxPolicies, Clock clock) {
        this.enabled = enabled;
        this.thresholdLoader = thresholdLoader;
        this.clock = clock;
        this.cache = Caffeine.newBuilder()
                .maximumWeight(maxPolicies)
                .weigher((Key key, List<MatchedPolicy> value) -> Math.max(1, value.size()))
                .recordStats()
                .build();
        log.info("매칭 결과 캐시 {} (정책 {}건까지)", enabled ? "켜짐" : "꺼짐", maxPolicies);
    }

    /** 꺼진 캐시. 스프링 없이 PolicyMatchService 를 만드는 단위 테스트용. */
    static MatchResultCache disabled() {
        return new MatchResultCache(() -> new long[0], false, 1, Clock.system(SEOUL));
    }

    /**
     * 같은 키의 결과가 있으면 그대로 돌려주고, 없으면 loader(DB 조회)로 읽어 저장한 뒤 돌려준다.
     * loader 가 예외를 던지면(없는 시도 코드 → 400 등) 아무것도 저장하지 않고 예외를 그대로 던진다.
     */
    public List<MatchedPolicy> get(int age, String sido, Long income, String job, Supplier<List<MatchedPolicy>> loader) {
        if (!enabled) {
            return loader.get();
        }
        Thresholds t = currentThresholds();
        Key key = new Key(t.generation(), LocalDate.now(clock), age, sido, job, incomeBucket(income, t.sorted()));
        return cache.get(key, k -> List.copyOf(loader.get()));
    }

    /**
     * 소득 구간 번호 = 소득보다 작은 상한의 개수(이진 탐색).
     * SQL 의 ":income > p.earn_max_amt" 가 참이 되는 상한의 개수와 같으므로,
     * 이 값이 같은 두 소득은 모든 정책에서 비교 결과가 같다.
     */
    static int incomeBucket(Long income, long[] sortedThresholds) {
        if (income == null) {
            return NO_INCOME;
        }
        int lo = 0;
        int hi = sortedThresholds.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sortedThresholds[mid] < income) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** 정규화가 끝나면(커밋 이후) 캐시를 비운다. */
    @EventListener
    public void onPolicyDataChanged(PolicyDataChangedEvent event) {
        clear();
        log.info("매칭 결과 캐시 비움 — 정규화 완료({}) · 세대 {}", event.source().code(), generation.get());
    }

    /** 세대를 올리고 저장된 결과를 모두 버린다. 소득 상한 목록도 다음 검색 때 다시 읽는다. */
    public void clear() {
        generation.incrementAndGet();
        thresholds = null;
        cache.invalidateAll();
    }

    /** 관리용 API(GET /api/v1/admin/match-cache)와 테스트가 쓴다. 적중 · 실패 수는 앱 시작 후 누적값이다. */
    public MatchCacheStats stats() {
        var s = cache.stats();
        long policies = cache.asMap().values().stream().mapToLong(List::size).sum();
        return new MatchCacheStats(enabled, generation.get(), cache.estimatedSize(), policies,
                s.hitCount(), s.missCount(), s.hitRate());
    }

    /**
     * 이번 세대의 소득 상한 목록. 세대마다 DB 를 한 번만 읽는다.
     * 두 검색이 동시에 처음 읽으면 두 번 읽을 수도 있지만 결과는 같으므로 문제없다.
     */
    private Thresholds currentThresholds() {
        long gen = generation.get();
        Thresholds t = thresholds;
        if (t != null && t.generation() == gen) {
            return t;
        }
        Thresholds fresh = new Thresholds(gen, thresholdLoader.get());
        if (generation.get() == gen) {
            thresholds = fresh;
        }
        return fresh;
    }
}
