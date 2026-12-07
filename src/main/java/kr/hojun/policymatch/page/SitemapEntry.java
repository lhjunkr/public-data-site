package kr.hojun.policymatch.page;

import java.time.LocalDate;

/**
 * sitemap.xml 후보 한 줄. 색인 허용 여부(SearchIndexRule)를 판단할 값과 lastmod 에 쓸 날짜만 담는다.
 *
 * @param id           정책 번호 → https://chajaga.com/p/{id}
 * @param source       출처 코드(policy.source)
 * @param applyEndDate 마감일. null 이면 상시
 * @param lastModified 원본 내용이 마지막으로 바뀐 날(policy.updated_at 의 날짜, 한국 시간)
 */
record SitemapEntry(long id, String source, LocalDate applyEndDate, LocalDate lastModified) {
}
