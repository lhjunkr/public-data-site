package kr.hojun.policymatch.usage;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리 API 가 돌려주는 날짜별 지표 (12/19).
 *
 * @param flushedNow 조회하면서 메모리에서 DB 로 옮긴 칸 수
 * @param days       최근 날짜부터. totals = 지표별 합계, detail = 지표 → (세부 → 횟수, 많은 순)
 */
public record UsageReport(int flushedNow, List<Day> days) {

    public record Day(LocalDate date, Map<String, Long> totals, Map<String, Map<String, Long>> detail) {}

    /** rows 는 날짜 내림차순 · 지표 · 횟수 내림차순으로 정렬돼 있어야 한다 (UsageStore.since) */
    static UsageReport of(List<UsageCount> rows, int flushedNow) {
        Map<LocalDate, Map<String, Long>> totals = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Map<String, Long>>> detail = new LinkedHashMap<>();
        for (UsageCount r : rows) {
            totals.computeIfAbsent(r.date(), d -> new LinkedHashMap<>()).merge(r.metric(), r.count(), Long::sum);
            detail.computeIfAbsent(r.date(), d -> new LinkedHashMap<>())
                    .computeIfAbsent(r.metric(), m -> new LinkedHashMap<>())
                    .merge(r.dim(), r.count(), Long::sum);
        }
        List<Day> days = new ArrayList<>();
        for (LocalDate date : totals.keySet()) {
            days.add(new Day(date, totals.get(date), detail.get(date)));
        }
        return new UsageReport(flushedNow, days);
    }
}
