package kr.hojun.policymatch.usage;

/**
 * 사용 지표 이름 (12/19, D-024). usage_daily.metric 에 이 code 가 들어간다.
 */
public enum UsageMetric {
    /** 검색 성공. 세부 = 시도 코드 */
    SEARCH("search"),
    /** 결과가 0건이었던 검색. 세부 = 시도 코드 */
    SEARCH_EMPTY("search_empty"),
    /** 탭 · 칩 누름. 세부 = 탭 · 칩 코드 (all · housing · housing.rent …) */
    TAB("tab"),
    /** "신청하기"로 나감 (/go/{id}). 세부 = 정책 id */
    APPLY("apply"),
    /** "참고 링크"로 나감 (/go/{id}?to=ref). 세부 = 정책 id */
    REF("ref"),
    /** 정책 상세 페이지를 엶 (/p/{id}, 12/22). 세부 = 정책 id. 미리보기 봇이 연 것은 excluded/page 로 세진다 */
    PAGE("page"),
    /** 마감일 캘린더 파일을 받음 (/p/{id}/deadline.ics, 12/23). 세부 = 정책 id. 즐겨찾기는 서버를 거치지 않아 세지 않는다(D-035) */
    CALENDAR("ics"),
    /** 사람이 아닌 요청이라 뺀 횟수. 세부 = 원래 지표 이름 */
    EXCLUDED("excluded");

    private final String code;

    UsageMetric(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
