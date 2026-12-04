package kr.hojun.policymatch.collect;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * 온통청년 API 를 모든 페이지 순회하며 원본을 policy_raw 에 적재한다.
 *
 * [설계 메모]
 *  - 정규화는 여기서 하지 않는다. 수집은 "원본 그대로" 하고 가공은 별도 단계로 분리한다.
 *    API 응답 형태가 바뀌거나 정규화 규칙이 틀려도 원본이 남아 있으면 다시 만들 수 있다.
 *  - totCount 는 참고하되 맹신하지 않는다. 수집 도중 정책이 추가 · 삭제되면 값이 흔들리므로
 *    (docs/decisions.md 미해결 이슈 O-4), 빈 페이지를 만나면 그 자리에서 멈춘다.
 *  - 실행마다 collect_run 에 결과를 남긴다. 끝까지 읽고 totCount 의 95% 이상을 받아야 성공이다.
 *    정규화는 마지막으로 성공한 수집을 기준으로 정책을 고르므로, 실패한 수집이 정상 정책을 지우지 못한다.
 *  - 원본 · 수집 기록에는 출처 youth 를 직접 적는다. 다른 출처의 수집과 성공 여부가 섞이지 않게 하기 위해서다.
 *  - 성공 비율(95%)은 모든 출처가 같은 값을 쓰도록 SourceCollector.MIN_COMPLETE_RATIO 에 둔다.
 *
 * 배경: docs/decisions.md D-017 · D-029
 */
@Service
public class PolicyCollector implements SourceCollector {

    private static final Logger log = LoggerFactory.getLogger(PolicyCollector.class);
    private static final int MAX_PAGES = 200;      // 폭주 방지 상한
    private static final long PAGE_DELAY_MS = 200; // 상대 서버에 부담을 주지 않도록 페이지 사이에 쉰다
    private static final Source SOURCE = Source.YOUTH;

    private final YouthApiClient client;
    private final PolicyRawStore store;
    private final CollectRunStore runs;
    private final YouthApiProperties props;

    public PolicyCollector(YouthApiClient client, PolicyRawStore store, CollectRunStore runs,
                           YouthApiProperties props) {
        this.client = client;
        this.store = store;
        this.runs = runs;
        this.props = props;
    }

    @Override
    public Source source() {
        return SOURCE;
    }

    @Override
    public CollectResult collectAll() {
        // 초 단위로 자른다. collect_run.started_at 과 policy_raw.fetched_at 이 정확히 같아야 이번 수집분을 골라낼 수 있다
        LocalDateTime startedAt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        long runId = runs.start(SOURCE, startedAt);

        int totCount = 0;
        int itemsSeen = 0;
        int pagesRead = 0;
        try {
            JsonNode first = client.fetchPage(1);
            totCount = JsonNodes.intValue(first.path("result").path("pagging").path("totCount"), 0);
            int pageSize = Math.max(1, props.getPageSize());
            int totalPages = Math.min(MAX_PAGES, (totCount + pageSize - 1) / pageSize);

            log.info("수집 시작 — run={} totCount={} pageSize={} totalPages={}", runId, totCount, pageSize, totalPages);

            itemsSeen = savePage(first, startedAt);
            pagesRead = 1;

            for (int page = 2; page <= totalPages; page++) {
                JsonNode node = client.fetchPage(page);
                int saved = savePage(node, startedAt);
                pagesRead++;
                itemsSeen += saved;

                if (saved == 0) {
                    log.warn("page={} 가 비어 있어 수집을 조기 종료합니다.", page);
                    break;
                }
                sleepQuietly();
            }
        } catch (RuntimeException e) {
            runs.finish(runId, CollectRunStore.FAILED, totCount, itemsSeen, e.getMessage());
            throw e;
        }

        if (totCount == 0 || itemsSeen < totCount * MIN_COMPLETE_RATIO) {
            String msg = "수집이 끝까지 되지 않았습니다 — totCount=" + totCount + ", itemsSeen=" + itemsSeen;
            runs.finish(runId, CollectRunStore.FAILED, totCount, itemsSeen, msg);
            throw new YouthApiException(msg);
        }
        runs.finish(runId, CollectRunStore.SUCCESS, totCount, itemsSeen, null);

        long rows = store.count(SOURCE);
        log.info("수집 완료 — run={} pagesRead={} itemsSeen={} policy_raw rows={}", runId, pagesRead, itemsSeen, rows);
        return new CollectResult(totCount, pagesRead, itemsSeen, rows);
    }

    private int savePage(JsonNode root, LocalDateTime fetchedAt) {
        JsonNode list = root.path("result").path("youthPolicyList");
        if (!list.isArray()) {
            throw new YouthApiException("응답에 youthPolicyList 배열이 없습니다. resultMessage="
                    + JsonNodes.text(root.path("resultMessage")));
        }

        List<PolicyRawStore.RawItem> items = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            JsonNode item = list.get(i);
            String policyNo = JsonNodes.text(item.path("plcyNo"));
            if (policyNo == null || policyNo.isBlank()) {
                log.warn("plcyNo 가 없는 항목을 건너뜁니다.");
                continue;
            }
            items.add(new PolicyRawStore.RawItem(policyNo, item.toString()));
        }
        return store.upsertAll(SOURCE, items, fetchedAt);
    }

    private void sleepQuietly() {
        try {
            Thread.sleep(PAGE_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new YouthApiException("수집이 중단되었습니다.", e);
        }
    }
}
