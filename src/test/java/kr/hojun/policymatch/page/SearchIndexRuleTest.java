package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * 상세 페이지 색인 범위 (D-030) — 출처 · 마감일 경계를 시험한다.
 */
class SearchIndexRuleTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test
    void 온통청년은_마감과_상관없이_색인하지_않는다() {
        assertFalse(SearchIndexRule.indexable("youth", null, TODAY));
        assertFalse(SearchIndexRule.indexable("youth", TODAY.plusDays(30), TODAY));
    }

    @Test
    void 공공데이터포털_4개_출처는_진행_중이면_색인한다() {
        for (String source : new String[] {"kstartup", "myhome", "alio", "cleaneye"}) {
            assertTrue(SearchIndexRule.indexable(source, null, TODAY), source + " 상시");
            assertTrue(SearchIndexRule.indexable(source, TODAY.plusDays(1), TODAY), source + " 내일 마감");
        }
    }

    @Test
    void 마감일_당일은_색인하고_하루_지나면_색인하지_않는다() {
        assertTrue(SearchIndexRule.indexable("alio", TODAY, TODAY));
        assertFalse(SearchIndexRule.indexable("alio", TODAY.minusDays(1), TODAY));
    }

    @Test
    void 목록에_없는_출처와_빈_출처는_색인하지_않는다() {
        assertFalse(SearchIndexRule.indexable("new-source", null, TODAY));
        assertFalse(SearchIndexRule.indexable(null, null, TODAY));
    }
}
