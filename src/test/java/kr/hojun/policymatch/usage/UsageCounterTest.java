package kr.hojun.policymatch.usage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * 메모리에서 세고 모아서 DB 에 쓰는 규칙. DB 없이 가짜 Writer 로 확인한다.
 */
class UsageCounterTest {

    static final String BROWSER = "Mozilla/5.0 (Macintosh) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";
    static final LocalDate DAY = LocalDate.of(2026, 11, 29);

    /** 테스트가 시각을 옮길 수 있는 시계(한국 시간). */
    static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return UsageCounter.SEOUL;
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

    /** 받은 칸(집계 단위)을 모아 두고, fail 이 켜져 있으면 실패한다. */
    static final class FakeWriter implements UsageCounter.Writer {
        final List<UsageCount> written = Collections.synchronizedList(new ArrayList<>());
        volatile boolean fail;

        @Override
        public void write(List<UsageCount> rows) {
            if (fail) {
                throw new IllegalStateException("DB 연결 끊김 (시험)");
            }
            written.addAll(rows);
        }

        long sum(String metric, String dim) {
            synchronized (written) {
                return written.stream()
                        .filter(c -> c.metric().equals(metric) && c.dim().equals(dim))
                        .mapToLong(UsageCount::count).sum();
            }
        }
    }

    final MutableClock clock = new MutableClock(DAY.atTime(15, 0).atZone(UsageCounter.SEOUL).toInstant());
    final FakeWriter writer = new FakeWriter();
    final UsageCounter counter = new UsageCounter(writer, true, true, clock);

    @Test
    void 검색은_시도별로_세고_0건이면_search_empty_에도_더한다() {
        counter.recordSearch("11", false, BROWSER);
        counter.recordSearch("11", true, BROWSER);
        counter.recordSearch("26", false, BROWSER);

        assertEquals(3, counter.flush(), "칸 3개: search/11 · search/26 · search_empty/11");
        assertEquals(2, writer.sum("search", "11"));
        assertEquals(1, writer.sum("search", "26"));
        assertEquals(1, writer.sum("search_empty", "11"));
        assertTrue(writer.written.stream().allMatch(c -> c.date().equals(DAY)));
    }

    @Test
    void 사람이_아닌_요청은_excluded_로만_센다() {
        counter.recordSearch("11", true, "Grafana k6/1.0.0");
        counter.record(UsageMetric.APPLY, "123", "curl/8.7.1");
        counter.record(UsageMetric.TAB, "housing", null);

        counter.flush();
        assertEquals(0, writer.sum("search", "11"));
        assertEquals(0, writer.sum("search_empty", "11"));
        assertEquals(1, writer.sum("excluded", "search"));
        assertEquals(1, writer.sum("excluded", "apply"));
        assertEquals(1, writer.sum("excluded", "tab"));
    }

    @Test
    void 쓴_값은_다시_쓰지_않고_그_뒤에_센_것만_다음에_쓴다() {
        counter.record(UsageMetric.TAB, "housing", BROWSER);
        assertEquals(1, counter.flush());
        assertEquals(0, counter.flush());
        assertEquals(0, counter.pending());

        counter.record(UsageMetric.TAB, "housing", BROWSER);
        counter.record(UsageMetric.TAB, "housing", BROWSER);
        assertEquals(1, counter.flush());
        assertEquals(3, writer.sum("tab", "housing"));
    }

    @Test
    void DB에_못_쓰면_값을_되돌려_다음에_쓴다() {
        counter.record(UsageMetric.APPLY, "123", BROWSER);
        counter.record(UsageMetric.APPLY, "123", BROWSER);
        writer.fail = true;
        assertEquals(0, counter.flush());
        assertEquals(2, counter.pending());

        counter.record(UsageMetric.APPLY, "123", BROWSER);
        writer.fail = false;
        assertEquals(1, counter.flush());
        assertEquals(3, writer.sum("apply", "123"));
        assertEquals(0, counter.pending());
    }

    @Test
    void 날짜는_쓰는_때가_아니라_센_때의_한국_날짜다() {
        clock.now = DAY.atTime(23, 59, 59).atZone(UsageCounter.SEOUL).toInstant();
        counter.record(UsageMetric.TAB, "all", BROWSER);
        clock.now = DAY.plusDays(1).atTime(0, 0, 30).atZone(UsageCounter.SEOUL).toInstant();
        counter.record(UsageMetric.TAB, "all", BROWSER);

        counter.flush();
        assertEquals(2, writer.written.size());
        assertTrue(writer.written.stream().anyMatch(c -> c.date().equals(DAY) && c.count() == 1));
        assertTrue(writer.written.stream().anyMatch(c -> c.date().equals(DAY.plusDays(1)) && c.count() == 1));
    }

    @Test
    void 이틀_지난_칸은_메모리에서_치운다() {
        counter.record(UsageMetric.TAB, "all", BROWSER);
        counter.flush();
        assertEquals(1, counter.cells());

        clock.now = DAY.plusDays(1).atTime(12, 0).atZone(UsageCounter.SEOUL).toInstant();
        counter.flush();
        assertEquals(1, counter.cells(), "어제 칸은 아직 둔다");

        clock.now = DAY.plusDays(2).atTime(12, 0).atZone(UsageCounter.SEOUL).toInstant();
        counter.flush();
        assertEquals(0, counter.cells());
    }

    @Test
    void 꺼져_있으면_세지_않는다() {
        UsageCounter off = new UsageCounter(writer, false, true, clock);
        off.recordSearch("11", false, BROWSER);
        off.record(UsageMetric.TAB, "all", BROWSER);
        assertEquals(0, off.pending());
        assertEquals(0, off.flush());
    }

    @Test
    void 예약_저장을_끄면_예약은_아무것도_쓰지_않는다() {
        UsageCounter manual = new UsageCounter(writer, true, false, clock);
        manual.record(UsageMetric.TAB, "all", BROWSER);
        manual.scheduledFlush();
        assertEquals(1, manual.pending());
        manual.destroy();
        assertEquals(0, manual.pending());
        assertEquals(1, writer.sum("tab", "all"));
    }

    @Test
    void 긴_세부_값은_64자로_자른다() {
        counter.record(UsageMetric.TAB, "x".repeat(100), BROWSER);
        counter.flush();
        assertEquals(64, writer.written.get(0).dim().length());
    }

    @Test
    void 여러_스레드가_세는_동안_계속_써도_한_번도_빠지거나_겹치지_않는다() throws Exception {
        int threads = 8;
        int perThread = 20_000;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            new Thread(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        counter.recordSearch("11", false, BROWSER);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }).start();
        }
        AtomicBoolean running = new AtomicBoolean(true);
        Thread flusher = new Thread(() -> {
            while (running.get()) {
                counter.flush();
            }
        });
        flusher.start();
        start.countDown();
        done.await();
        running.set(false);
        flusher.join();
        counter.flush();

        assertEquals((long) threads * perThread, writer.sum("search", "11"));
    }
}
