package kr.hojun.policymatch.usage;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 사용 지표를 메모리에서 세다가 모아서 DB 에 더한다 (12/19, D-024).
 *
 *  - 요청마다 DB 에 쓰지 않는다. 12/17 결과 캐시로 같은 조건의 검색은 DB 없이 답하는데, 지표 때문에 검색마다
 *    DB 쓰기가 하나씩 생기면 그 효과가 사라지고 같은 칸(오늘 · search · 11)을 여러 요청이 동시에 고치느라 줄을 선다.
 *    그래서 (날짜, 지표, 세부) 칸마다 AtomicLong 으로 세고, 1분마다 한 번에 더한다(usage.flush-interval-ms).
 *  - 날짜는 센 순간의 한국 날짜다(DB 에 쓰는 순간이 아님). 23:59:59 에 센 것은 1분 뒤 써도 그날 칸에 들어간다.
 *  - 쓰기는 "읽고 0 으로 바꾸기"(getAndSet(0))라, 쓰는 동안 들어온 요청은 빠지지 않고 다음 번에 쓰인다.
 *  - DB 에 못 쓰면 값을 되돌려 다음 번에 다시 쓴다. 지표 때문에 검색 · 이동이 실패하지 않게 예외는 밖으로 내지 않는다.
 *  - 앱이 꺼질 때(배포 · 재시작) 남은 값을 쓴다(destroy). 강제 종료(kill -9 · 서버 고장)면 마지막 1분 안쪽은 잃는다.
 *  - 세부 값은 정해진 것만 온다(검증을 통과한 시도 코드 · 정해진 탭 코드 · 있는 정책 id) → 칸 수가 끝없이 늘지 않는다.
 */
@Component
public class UsageCounter implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(UsageCounter.class);
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    static final int MAX_DIM_LENGTH = 64;

    /** DB 에 더하는 쪽. 운영은 UsageStore::add, 단위 테스트는 목록에 모으는 가짜를 넣는다. */
    @FunctionalInterface
    interface Writer {
        void write(List<UsageCount> rows);
    }

    record Key(LocalDate date, String metric, String dim) {}

    private final Map<Key, AtomicLong> counts = new ConcurrentHashMap<>();
    private final Writer writer;
    private final boolean enabled;
    private final boolean scheduledFlush;
    private final Clock clock;

    @Autowired
    public UsageCounter(UsageStore store,
                        @Value("${usage.enabled:true}") boolean enabled,
                        @Value("${usage.scheduled-flush:true}") boolean scheduledFlush) {
        this(store::add, enabled, scheduledFlush, Clock.system(SEOUL));
    }

    UsageCounter(Writer writer, boolean enabled, boolean scheduledFlush, Clock clock) {
        this.writer = writer;
        this.enabled = enabled;
        this.scheduledFlush = scheduledFlush;
        this.clock = clock;
    }

    /** 한 번 센다. 사람이 아닌 요청은 excluded(세부 = 지표 이름)로 따로 센다. */
    public void record(UsageMetric metric, String dim, String userAgent) {
        if (!enabled) {
            return;
        }
        if (UserAgents.isHuman(userAgent)) {
            increment(metric.code(), dim);
        } else {
            increment(UsageMetric.EXCLUDED.code(), metric.code());
        }
    }

    /** 검색 한 번. 결과가 0건이면 search_empty 에도 1을 더한다. 사람이 아니면 excluded/search 하나만 센다. */
    public void recordSearch(String sido, boolean empty, String userAgent) {
        if (!enabled) {
            return;
        }
        if (!UserAgents.isHuman(userAgent)) {
            increment(UsageMetric.EXCLUDED.code(), UsageMetric.SEARCH.code());
            return;
        }
        increment(UsageMetric.SEARCH.code(), sido);
        if (empty) {
            increment(UsageMetric.SEARCH_EMPTY.code(), sido);
        }
    }

    /** 오늘(한국 날짜). 관리 API 가 "최근 며칠"을 셀 때 같은 시계를 쓴다. */
    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** 메모리에 있는 칸 수 (테스트가 오래된 칸이 치워지는지 본다) */
    int cells() {
        return counts.size();
    }

    /** 아직 DB 에 쓰지 않은 횟수 합계 */
    public long pending() {
        return counts.values().stream().mapToLong(AtomicLong::get).sum();
    }

    /**
     * 메모리의 값을 DB 에 더한다. 예약(1분) · 관리 API · 앱 종료가 함께 부르므로 한 번에 하나만 돈다(synchronized).
     *
     * @return DB 에 더한 칸 수 (실패하면 0)
     */
    public synchronized int flush() {
        List<UsageCount> batch = new ArrayList<>();
        for (Map.Entry<Key, AtomicLong> e : counts.entrySet()) {
            long n = e.getValue().getAndSet(0);
            if (n > 0) {
                Key k = e.getKey();
                batch.add(new UsageCount(k.date(), k.metric(), k.dim(), n));
            }
        }
        // 그제보다 오래된 칸은 더 늘어날 일이 없으므로(그 날짜로 세는 요청이 없다) 메모리에서 치운다
        LocalDate keepFrom = today().minusDays(1);
        counts.entrySet().removeIf(e -> e.getKey().date().isBefore(keepFrom) && e.getValue().get() == 0);
        if (batch.isEmpty()) {
            return 0;
        }
        try {
            writer.write(batch);
            return batch.size();
        } catch (RuntimeException ex) {
            for (UsageCount c : batch) {
                counter(new Key(c.date(), c.metric(), c.dim())).addAndGet(c.count());
            }
            log.warn("사용 지표 저장 실패 — {}칸은 다음 번에 다시 씀: {}", batch.size(), ex.toString());
            return 0;
        }
    }

    @Scheduled(fixedDelayString = "${usage.flush-interval-ms:60000}",
               initialDelayString = "${usage.flush-interval-ms:60000}")
    public void scheduledFlush() {
        if (scheduledFlush) {
            flush();
        }
    }

    /** 앱이 꺼질 때(배포 · 재시작) 남은 값을 쓴다. 웹 서버가 요청을 그만 받은 뒤, DB 연결이 닫히기 전에 불린다. */
    @Override
    public void destroy() {
        int rows = flush();
        log.info("사용 지표 — 종료 전 {}칸 저장", rows);
    }

    private void increment(String metric, String dim) {
        String d = dim == null ? "" : (dim.length() > MAX_DIM_LENGTH ? dim.substring(0, MAX_DIM_LENGTH) : dim);
        counter(new Key(today(), metric, d)).incrementAndGet();
    }

    private AtomicLong counter(Key key) {
        return counts.computeIfAbsent(key, k -> new AtomicLong());
    }
}
