package kr.hojun.policymatch.member;

/**
 * 서버에 저장된 즐겨찾기 한 건. 칸 이름은 브라우저 저장본(static/js/favorites.js 의 clean())과 같다 —
 * 화면은 서버 목록을 그대로 브라우저에 덮어쓰고, 목록 창은 지금처럼 이 값만으로 그린다.
 *
 * @param id          정책 번호
 * @param title       지금의 정책 제목 (저장할 때가 아니라 읽을 때의 값)
 * @param category    분류 이름 ("주거 · 전월세" 꼴, 상세 페이지와 같은 규칙)
 * @param source      출처 코드 (youth 등)
 * @param start       접수 시작일 YYYY-MM-DD, 없으면 null
 * @param end         마감일 YYYY-MM-DD, 없으면 null
 * @param periodCheck 마감일이 없는데 원본이 마감으로 표시한 정책(신청기간 확인, D-033)
 * @param savedAt     저장한 시각 (1970 년부터의 밀리초, 브라우저 저장본과 같은 단위)
 */
public record FavoriteItem(long id, String title, String category, String source,
                           String start, String end, boolean periodCheck, long savedAt) {
}
