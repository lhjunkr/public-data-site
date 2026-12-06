package kr.hojun.policymatch.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.admin.AdminPolicyStore.PolicyCounts;
import kr.hojun.policymatch.batch.PolicyBatch;
import kr.hojun.policymatch.collect.CollectRunStore;
import kr.hojun.policymatch.collect.CollectRunStore.RunRow;
import kr.hojun.policymatch.collect.Source;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 소스별 수집 현황 API(GET /api/v1/admin/sources). 관리자 화면 첫 칸이 쓴다.
 *
 * 출처마다: 사용자에게 보이는 정책 수 · 숨긴 수 · 마지막 성공 시각 · 가장 최근 실행(성공 · 실패 · 실행 중)과 실패 사유.
 * 함께: 지금 실행 중인 작업(있으면) · 모든 출처의 최근 실행 20건.
 * 수동 수집은 기존 POST /api/v1/admin/refresh?source=… 를 그대로 쓴다(AdminBatchController).
 *
 * '마지막 성공'과 '가장 최근 실행'을 따로 보여 주는 이유: 오늘 실패했어도 화면은 어제 성공한 데이터를 보여 준다(D-022).
 * 둘이 다르면 '데이터가 며칠 묵었는지'가 바로 보인다.
 *
 * 배경: docs/decisions.md D-036
 */
@RestController
@RequestMapping("/api/v1/admin/sources")
public class AdminSourcesController {

    static final int RECENT_RUNS = 20;

    private final CollectRunStore runs;
    private final AdminPolicyStore policies;
    private final PolicyBatch batch;

    public AdminSourcesController(CollectRunStore runs, AdminPolicyStore policies, PolicyBatch batch) {
        this.runs = runs;
        this.policies = policies;
        this.batch = batch;
    }

    /**
     * @param code           출처 코드(수동 수집 버튼이 ?source= 로 보낸다)
     * @param label          출처 이름
     * @param shownPolicies  지금 사용자에게 보이는 정책 수(활성이고 숨기지 않음)
     * @param hiddenPolicies 관리자가 숨긴 정책 수
     * @param lastSuccessAt  마지막으로 성공한 수집의 시작 시각 "yyyy-MM-dd HH:mm". 없으면 null
     * @param lastRun        가장 최근 실행. 없으면 null
     */
    public record SourceStatus(String code, String label, int shownPolicies, int hiddenPolicies,
                               String lastSuccessAt, RunRow lastRun) {}

    /**
     * @param running    지금 실행 중인 작업 이름(예: "수집+정규화(kstartup)"). 없으면 null
     * @param sources    출처별 현황(Source 순서)
     * @param recentRuns 모든 출처의 최근 실행(새것부터)
     */
    public record SourcesResponse(String running, List<SourceStatus> sources, List<RunRow> recentRuns) {}

    @GetMapping
    public SourcesResponse status() {
        Map<Source, PolicyCounts> counts = policies.countsBySource();
        List<SourceStatus> sources = new ArrayList<>();
        for (Source s : Source.values()) {
            PolicyCounts c = counts.get(s);
            sources.add(new SourceStatus(s.code(), s.label(), c.shown(), c.hidden(),
                    runs.lastSuccessStartedAt(s).orElse(null), runs.lastRun(s).orElse(null)));
        }
        return new SourcesResponse(batch.running().orElse(null), sources, runs.recent(RECENT_RUNS));
    }
}
