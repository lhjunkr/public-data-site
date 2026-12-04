package kr.hojun.policymatch.page;

import java.time.LocalDate;
import java.util.Set;
import kr.hojun.policymatch.collect.Source;

/**
 * 정책 상세 페이지(/p/{id})를 검색엔진이 색인해도 되는지 정한다.
 *
 * 출처마다 이용조건이 다르므로 출처별로 정한다.
 *  - 온통청년: 색인하지 않는다. 약관 제15조가 사전 승낙 없는 복제 · 제3자 제공을 금지하고, 승낙은 받지 않기로 했다(D-023).
 *    검색엔진이 원문을 복사해 검색 결과에 싣는 것은 그 범위를 넘을 수 있다고 보고 뺀다(법률 판단이 아니라 약관 문구 기준 판단).
 *  - 공공데이터포털 4개 출처(K-Startup · 마이홈 · 잡알리오 · 지방공공기관): 이용허락 범위가 "제한 없음"이다(docs/sources/*.md).
 *    색인을 허용하고 페이지에 출처를 적는다(K-Startup 사이트 표기는 공공누리 1유형 = 출처 표시).
 *  - 목록에 없는 출처는 색인하지 않는다. 새 출처를 붙이면 이용조건을 확인한 뒤 여기에 넣는다(기본값이 "막힘"이다).
 *
 * 마감이 지난 공고는 출처와 관계없이 색인하지 않는다. 검색 결과에서 마감된 공고를 보고 헛걸음하지 않게 하기 위해서다.
 * 마감일 당일은 아직 신청할 수 있으므로 색인한다.
 *
 * 색인하지 않는 페이지도 열람 · 공유 · 링크 미리보기는 된다. noindex 는 "검색 결과에 싣지 말라"는 뜻이지 접근 차단이 아니다.
 * 그래서 robots.txt 로 막지 않는다. robots.txt 로 막으면 검색엔진이 페이지를 열지 못해 noindex 를 읽지 못하고,
 * robots.txt 를 따르는 미리보기 봇이라면 미리보기까지 사라진다.
 *
 * 배경: docs/decisions.md D-023 · D-030
 */
public final class SearchIndexRule {

    /** 색인을 허용하는 출처. 이용허락 범위를 확인한 출처만 넣는다. */
    static final Set<String> INDEXABLE_SOURCES = Set.of(
            Source.KSTARTUP.code(),
            Source.MYHOME.code(),
            Source.ALIO.code(),
            Source.CLEANEYE.code());

    private SearchIndexRule() {
    }

    /**
     * 색인 허용 여부를 판단한다.
     *
     * @param source       출처 코드(policy.source)
     * @param applyEndDate 마감일. null 이면 상시
     * @param today        오늘(한국 날짜)
     * @return 색인해도 되면 true → 페이지에 noindex 를 달지 않는다
     */
    public static boolean indexable(String source, LocalDate applyEndDate, LocalDate today) {
        if (source == null || !INDEXABLE_SOURCES.contains(source)) {
            return false;
        }
        return applyEndDate == null || !applyEndDate.isBefore(today);
    }
}
