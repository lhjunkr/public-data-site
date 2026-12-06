package kr.hojun.policymatch.batch;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import kr.hojun.policymatch.collect.CollectResult;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.collect.SourceCollector;
import kr.hojun.policymatch.collect.UnknownSourceException;
import kr.hojun.policymatch.normalize.NormalizeResult;
import kr.hojun.policymatch.normalize.SourceNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * 수집 · 정규화를 실행하는 유일한 입구.
 *
 * [동시 실행 막기]
 * 관리용 API 와 매일 자동 실행이 모두 이 클래스를 거치므로 작업이 동시에 두 개 돌지 않는다.
 *  - 수집이 겹치면 외부 API 를 두 배로 부른다(인증키 호출 한도 소모).
 *  - 정규화가 겹치면 뒤의 것이 앞의 것의 행 잠금을 기다린다. 정규화 한 번이 약 70초 걸려
 *    MySQL 잠금 대기 한도(기본 50초)를 넘으므로 뒤의 것이 실패한다.
 *
 * 잠금은 앱 안의 변수 하나다. 앱 서버가 한 대라 이것으로 충분하다.
 * 두 대 이상이 되면 DB 잠금(MySQL GET_LOCK 등)으로 바꿔야 한다.
 * 잠금은 트랜잭션 바깥에서 잡고 푼다. 정규화 트랜잭션은 normalizer.normalize() 안에서 시작해 커밋까지 끝나므로,
 * 잠금이 풀리는 시점에는 이미 커밋돼 있다. 안에서 풀면 커밋 전에 다음 작업이 시작될 수 있다.
 *
 * [출처별 수집기 · 정규화기]
 * 스프링이 SourceCollector · SourceNormalizer 구현 빈을 모두 넘겨주고, 여기서 출처로 고른다.
 * 새 출처를 붙여도 이 클래스는 고치지 않는다.
 * 잠금은 출처와 관계없이 하나다. 출처별 작업은 몇 초면 끝나고, 실행 시각도 출처마다 띄워 두었다(SchedulingConfig).
 *
 * [변경 알림]
 * 정규화가 성공하면 PolicyDataChangedEvent 를 발행한다. 매칭 결과 캐시가 이것을 받아 비운다.
 * 정규화 트랜잭션은 normalizer 안에서 커밋까지 끝나므로 이벤트는 커밋 뒤에 나간다.
 * 그래서 캐시를 비운 직후의 검색은 새 데이터를 읽는다. 실패하면(예외) 데이터가 바뀌지 않았으므로 알리지 않는다.
 *
 * 배경: docs/decisions.md D-020 · D-029
 */
@Service
public class PolicyBatch {

    private static final Logger log = LoggerFactory.getLogger(PolicyBatch.class);

    private final Map<Source, SourceCollector> collectors;
    private final Map<Source, SourceNormalizer> normalizers;
    private final ApplicationEventPublisher events;

    /** 지금 실행 중인 작업 이름. null 이면 실행 중인 작업이 없다. */
    private final AtomicReference<String> running = new AtomicReference<>();

    /** 이벤트를 받을 곳이 없는 배치. 단위 테스트용. */
    public PolicyBatch(List<SourceCollector> collectors, List<SourceNormalizer> normalizers) {
        this(collectors, normalizers, event -> { });
    }

    /**
     * 출처 하나에 수집기 · 정규화기는 하나씩이어야 하고, 매일 갱신이 쓰는 온통청년 것은 반드시 있어야 한다.
     * 어긋나면 앱이 뜨는 순간 실패시킨다. 실행 중에 엉뚱한 것이 불리는 것보다 낫다.
     */
    @Autowired
    public PolicyBatch(List<SourceCollector> collectors, List<SourceNormalizer> normalizers,
                       ApplicationEventPublisher events) {
        this.collectors = bySource(collectors, SourceCollector::source, "수집기");
        this.normalizers = bySource(normalizers, SourceNormalizer::source, "정규화기");
        this.events = events;
    }

    /** 지금 실행 중인 작업 이름(예: "수집+정규화(kstartup)"). 없으면 빈 값. 관리자 화면의 '실행 중' 표시에 쓴다. */
    public Optional<String> running() {
        return Optional.ofNullable(running.get());
    }

    /** 온통청년 수집. 관리 API /collect 의 기본값이다. */
    public CollectResult collect() {
        return collect(Source.YOUTH);
    }

    /** 출처 하나의 원본만 수집한다. 정규화는 하지 않는다. */
    public CollectResult collect(Source source) {
        SourceCollector collector = collectors.get(source);
        if (collector == null) {
            throw new UnknownSourceException("출처 " + source.code() + " 의 수집기는 아직 없습니다.");
        }
        return exclusive("수집" + suffix(source), collector::collectAll);
    }

    public NormalizeResult normalize() {
        return normalize(Source.YOUTH, false);
    }

    public NormalizeResult normalize(boolean allowMassDeactivation) {
        return normalize(Source.YOUTH, allowMassDeactivation);
    }

    /**
     * 출처 하나의 원본을 검색용 테이블로 옮긴다.
     *
     * @param allowMassDeactivation true 면 대량 비활성 상한을 무시한다. 사람이 원본을 확인한 뒤 관리 API 로만 켠다.
     *        수집+정규화(refresh)에는 이 선택지를 두지 않는다. 방금 받아 아무도 확인하지 않은 데이터를
     *        상한 없이 반영하게 되기 때문이다.
     */
    public NormalizeResult normalize(Source source, boolean allowMassDeactivation) {
        SourceNormalizer normalizer = normalizerOf(source);
        if (allowMassDeactivation) {
            return exclusive("정규화(강제)" + suffix(source),
                    () -> changed(source, normalizer.normalizeAllowingMassDeactivation()));
        }
        return exclusive("정규화" + suffix(source), () -> changed(source, normalizer.normalize()));
    }

    /** 매일 갱신(DailyRefreshJob)이 부르는 온통청년 수집 → 정규화. */
    public RefreshResult refresh() {
        return refresh(Source.YOUTH);
    }

    /**
     * 출처 하나를 수집하고, 성공했을 때만 정규화한다.
     * 수집이 실패하면 예외가 그대로 나가고 정규화는 돌지 않는다. 화면은 마지막으로 성공한 데이터를 계속 보여 준다.
     */
    public RefreshResult refresh(Source source) {
        SourceCollector collector = collectors.get(source);
        SourceNormalizer normalizer = normalizerOf(source);
        if (collector == null) {
            throw new UnknownSourceException("출처 " + source.code() + " 의 수집기는 아직 없습니다.");
        }
        return exclusive("수집+정규화" + suffix(source), () -> {
            long startedMs = System.currentTimeMillis();
            CollectResult collected = collector.collectAll();
            NormalizeResult normalized = changed(source, normalizer.normalize());
            long elapsedSeconds = (System.currentTimeMillis() - startedMs) / 1000;
            return new RefreshResult(collected, normalized, elapsedSeconds);
        });
    }

    /** 정규화가 성공했으므로(커밋 완료) 검색 결과가 바뀌었을 수 있다고 알린다. 결과는 그대로 돌려준다. */
    private NormalizeResult changed(Source source, NormalizeResult result) {
        events.publishEvent(new PolicyDataChangedEvent(source));
        return result;
    }

    private SourceNormalizer normalizerOf(Source source) {
        SourceNormalizer normalizer = normalizers.get(source);
        if (normalizer == null) {
            throw new UnknownSourceException("출처 " + source.code() + " 의 정규화기는 아직 없습니다.");
        }
        return normalizer;
    }

    /** 작업 이름 뒤에 붙일 출처 표시. 온통청년은 붙이지 않는다(기존 로그 · 409 응답 문구를 유지하기 위해). */
    private static String suffix(Source source) {
        return source == Source.YOUTH ? "" : "(" + source.code() + ")";
    }

    private static <T> Map<Source, T> bySource(List<T> items, Function<T, Source> sourceOf, String kind) {
        Map<Source, T> map = new EnumMap<>(Source.class);
        for (T item : items) {
            Source source = sourceOf.apply(item);
            if (map.put(source, item) != null) {
                throw new IllegalStateException("출처 " + source.code() + " 의 " + kind + "가 둘 이상입니다.");
            }
        }
        if (!map.containsKey(Source.YOUTH)) {
            throw new IllegalStateException("온통청년(youth) " + kind + "가 없습니다. 매일 갱신을 할 수 없습니다.");
        }
        return Collections.unmodifiableMap(map);
    }

    private <T> T exclusive(String name, Supplier<T> work) {
        // 비어 있을 때만 이 작업 이름을 넣는다. 확인과 넣기가 원자적으로 일어나므로 두 요청이 동시에 와도 하나만 통과한다
        if (!running.compareAndSet(null, name)) {
            throw new BatchBusyException(running.get());
        }
        log.info("{} 시작", name);
        try {
            return work.get();
        } finally {
            running.set(null);
        }
    }
}
