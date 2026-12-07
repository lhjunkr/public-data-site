package kr.hojun.policymatch.page;

import java.util.List;

/**
 * sitemap.xml 본문을 만든다. 형식: https://www.sitemaps.org/protocol.html
 *
 *  - 첫 줄은 홈(/). 홈은 내용이 바뀐 날을 정할 기준이 없어 lastmod 를 적지 않는다.
 *  - 정책 상세 페이지마다 &lt;loc&gt; 와 &lt;lastmod&gt;(원본 내용이 바뀐 날)를 적는다.
 *    구글은 lastmod 가 실제 변경과 맞을 때만 참고하므로, 매일 바뀌는 "수집 시각"이 아니라 updated_at 을 쓴다.
 *  - changefreq · priority 는 적지 않는다. 구글이 읽지 않는다고 공개했다.
 *  - 주소에 들어가는 값은 고정 주소 + 숫자 id 뿐이라 XML 이스케이프가 필요 없다(제목 같은 글자는 넣지 않는다).
 *  - 한 파일에 주소 50,000개 · 50MB 까지다. 지금은 약 1,500개라 한 파일로 충분하다. 넘을 때가 오면 sitemap index 로 나눈다.
 */
final class SitemapXml {

    static final String NAMESPACE = "http://www.sitemaps.org/schemas/sitemap/0.9";

    private SitemapXml() {
    }

    static String of(String baseUrl, List<SitemapEntry> entries) {
        StringBuilder xml = new StringBuilder(80 * (entries.size() + 3));
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<urlset xmlns=\"").append(NAMESPACE).append("\">\n");
        xml.append("  <url><loc>").append(baseUrl).append("/</loc></url>\n");
        for (SitemapEntry e : entries) {
            xml.append("  <url><loc>").append(baseUrl).append("/p/").append(e.id()).append("</loc>");
            if (e.lastModified() != null) {
                // LocalDate.toString() = YYYY-MM-DD (W3C Datetime 의 날짜 형식)
                xml.append("<lastmod>").append(e.lastModified()).append("</lastmod>");
            }
            xml.append("</url>\n");
        }
        xml.append("</urlset>\n");
        return xml.toString();
    }
}
