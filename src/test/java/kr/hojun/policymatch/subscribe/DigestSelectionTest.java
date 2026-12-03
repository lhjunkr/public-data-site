package kr.hojun.policymatch.subscribe;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchedPolicy;
import org.junit.jupiter.api.Test;

/** 주간 요약의 두 묶음을 고르는 규칙 (D-032 "12/27 추가"). 스프링 없이 본다 */
class DigestSelectionTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 27);

    static MatchedPolicy policy(long id, LocalDate end) {
        return new MatchedPolicy(id, "정책 " + id, null, null, null, null, null, IncomeStatus.MET, null, false,
                List.of(), "youth", null, end, false, false);
    }

    @Test
    void 마감_임박은_오늘부터_7일째까지이고_마감이_가까운_순이다() {
        List<MatchedPolicy> all = List.of(
                policy(1, TODAY.plusDays(7)),    // 7일째 — 넣음
                policy(2, TODAY),                // 오늘 마감 — 넣음
                policy(3, TODAY.plusDays(8)),    // 8일째 — 뺌
                policy(4, TODAY.minusDays(1)),   // 어제 — 뺌(매칭에서도 빠지지만 한 번 더)
                policy(5, null),                 // 상시 — 뺌
                policy(6, TODAY.plusDays(3)));

        List<MatchedPolicy> closing = SubscriptionDigestJob.closing(all, List.of(), TODAY);

        assertEquals(List.of(2L, 6L, 1L), closing.stream().map(MatchedPolicy::id).toList());
    }

    @Test
    void 새_정책과_겹치는_마감_임박은_새_정책에만_적는다() {
        List<MatchedPolicy> all = List.of(policy(1, TODAY.plusDays(2)), policy(2, TODAY.plusDays(3)));

        List<MatchedPolicy> fresh = SubscriptionDigestJob.fresh(all, Set.of(1L));
        List<MatchedPolicy> closing = SubscriptionDigestJob.closing(all, fresh, TODAY);

        assertEquals(List.of(1L), fresh.stream().map(MatchedPolicy::id).toList());
        assertEquals(List.of(2L), closing.stream().map(MatchedPolicy::id).toList());
    }

    @Test
    void 마감_글자는_화면_배지와_같다() {
        assertEquals("오늘 마감 (12/27)", DigestEmail.deadline(policy(1, TODAY), TODAY));
        assertEquals("마감 12/30 (D-3)", DigestEmail.deadline(policy(1, TODAY.plusDays(3)), TODAY));
        assertEquals("상시", DigestEmail.deadline(policy(1, null), TODAY));
    }
}
