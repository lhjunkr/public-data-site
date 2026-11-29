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
 * 매칭 결과 캐시 (D-027 "12/17 추가").
 *
 * 같은 결과가 나오는 조건의 두 번째 검색부터는 DB 를 부르지 않고 메모리에 있는 결과를 돌려준다.
 * 처리량의 한계가 DB 서버 CPU 라서(D-027 실측) DB 일을 통째로 건너뛰는 것이 가장 큰 효과다.
 *
 * 키 = "결과를 바꾸는 것"만 모은 것 (조건을 정규화한 키):
 *  - 나이 · 시도 · 취업 상태: SQL 에 그대로 들어가는 값.
 *  - 소득 → 구간 번호(incomeBucket): 소득은 아무 숫자나 들어오므로 그대로 키에 넣으면 거의 매번 빗나간다.
 *    소득은 SQL 에서 "소득 > 정책의 소득 상한" 비교에만 쓰인다. 그래서 두 소득 사이에 어떤 정책의 상한도 없으면 결과가 같다.
 *    상한 값들을 정렬해 두고 "소득보다 작은 상한의 개수"를 구간 번호로 쓴다(소득 없음은 -1).
 *    예: 상한이 3,000 · 5,000 뿐이면 소득 3,001 ~ 5,000 은 모두 구간 1 → 같은 결과.
 *  - 오늘 날짜(한국): SQL 이 마감일을 CURDATE() 와 비교하므로 날짜가 바뀌면 결과가 바뀐다.
 *    날짜를 키에 넣어 자정이 지나면 자연히 새로 읽는다(DB 시간대 +09:00 = 한국 날짜, D-019 12/16 과 같은 전제).
 *  - 세대(generation): 정규화가 끝날 때마다(PolicyDataChangedEvent) 1 씩 올린다 = "수집 완료 시 비움".
 *
 * 세대를 키에 넣는 이유: 비우는 순간에 이미 DB 를 읽고 있던 검색이 끝나면서 옛 결과를 다시 넣을 수 있다.
 * 그 결과는 옛 세대의 키로 들어가 다시는 읽히지 않고, 크기 상한에 밀려 사라진다.
 *
 * 크기: 결과 목록의 정책 수 합계로 제한한다(max-policies). 정책 1건이 메모리에서 약 0.66KB(11/29 추정, 합성 데이터)라
 * 기본 30,000건 ≈ 약 20MB 다(앱 힙 384MB). 넘으면 오래 안 쓴 것부터 버린다.
 * 같은 키를 여러 요청이 동시에 찾으면 DB 는 한 번만 읽고 나머지는 그 결과를 기다린다(Caffeine get).
 * 대가: 읽는 동안(수십 ~ 수백 ms) 내부 표의 같은 칸에 걸린 다른 키도 잠깐 기다릴 수 있다. 더 길어지면 AsyncCache 를 본다.
 *
 * 앱이 한 대라 메모리 캐시로 충분하다. 두 대가 되면 서버마다 따로 비워야 하므로 공용 캐시(Redis 등)나 알림 전달을 다시 본다.
 * 테스트는 build.gradle 에서 끈다(match.cache.enabled=false). 테스트가 DB 에 직접 넣은 정책은 정규화를 거치지 않아
 * 캐시가 비워지지 않기 때문이다. 캐시 자체는 MatchResultCacheTest · MatchResultCacheIntegrationTest 가 켜서 본다.
 */
@Component
public class MatchResultCache {

    private static final Logger log = LoggerFactory.getLogger(MatchResultCache.class);
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    static final int NO_INCOME = -1;

    /** 캐시 키. 이 값들이 같으면 매칭 SQL 의 결과가 같다. */
    record Key(long generation, LocalDate date, int age, String sido, String job, int incomeBucket) {}

    /** 한 세대 동안 쓰는 소득 상한 목록(오름차순). 세대가 바뀌면 다시 읽는다. */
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

    /** 캐시를 쓰지 않는 것. 스프링 없이 PolicyMatchService 를 만드는 단위 테스트가 쓴다. */
    static MatchResultCache disabled() {
        return new MatchResultCache(() -> new long[0], false, 1, Clock.system(SEOUL));
    }

    /**
     * 같은 키의 결과가 있으면 그것을, 없으면 loader(DB)로 읽어 넣은 뒤 돌려준다.
     * loader 가 예외를 던지면(잘못된 시도 코드 400 등) 아무것도 넣지 않고 그대로 던진다.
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
     * 소득보다 작은 상한의 개수. SQL 의 ":income > p.earn_max_amt" 가 참이 되는 상한의 개수와 같다.
     * 이 개수가 같은 두 소득은 모든 정책에서 비교 결과가 같다(상한이 정렬돼 있으므로 "작은 것들"이 같은 묶음).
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

    /** 정규화가 끝나면(커밋 뒤) 비운다 = 수집 완료 시 비움. */
    @EventListener
    public void onPolicyDataChanged(PolicyDataChangedEvent event) {
        clear();
        log.info("매칭 결과 캐시 비움 — 정규화 완료({}) · 세대 {}", event.source().code(), generation.get());
    }

    /** 세대를 올리고 지금 들어 있는 것을 모두 버린다. 소득 상한 목록도 다음 검색 때 다시 읽는다. */
    public void clear() {
        generation.incrementAndGet();
        thresholds = null;
        cache.invalidateAll();
    }

    /** 관리용 확인(GET /api/v1/admin/match-cache)과 테스트가 쓴다. 적중 · 빗나감 수는 앱이 뜬 뒤 누적이다. */
    public MatchCacheStats stats() {
        var s = cache.stats();
        long policies = cache.asMap().values().stream().mapToLong(List::size).sum();
        return new MatchCacheStats(enabled, generation.get(), cache.estimatedSize(), policies,
                s.hitCount(), s.missCount(), s.hitRate());
    }

    /** 이번 세대의 소득 상한 목록. 세대마다 DB 를 한 번 읽는다. 두 검색이 동시에 처음 읽으면 두 번 읽을 수 있다(결과는 같다). */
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
