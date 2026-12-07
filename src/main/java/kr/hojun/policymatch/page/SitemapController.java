package kr.hojun.policymatch.page;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 검색엔진에 "색인해도 되는 주소 목록"을 알려 주는 /sitemap.xml.
 *
 * [무엇을 넣나] 홈 + 색인을 허용한 정책 상세 페이지(/p/{id})만 넣는다.
 *  - 판단은 상세 페이지가 noindex 를 다는 규칙(SearchIndexRule)을 그대로 쓴다.
 *    두 곳이 다른 규칙을 쓰면 "제출한 주소에 noindex" 경고가 나고, 색인 범위 결정(D-030)이 두 군데로 갈라진다.
 *  - 그래서 온통청년(약관 제15조) · 마감 지난 공고는 빠진다. 비활성 · 숨김 정책은 페이지가 404 이므로 SQL 에서 뺀다.
 *
 * [왜 정적 파일이 아니라 컨트롤러인가] 공고는 매일 새로 생기고 마감된다. 파일로 두면 배포할 때의 목록에 멈춘다.
 * 요청이 올 때 DB 에서 만든다. 검색엔진은 하루 몇 번만 읽고, 쿼리는 출처 인덱스로 수천 행 안에서 끝난다.
 *
 * 배경: docs/decisions.md D-030 · D-037
 */
@RestController
public class SitemapController {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final MediaType XML_UTF8 = MediaType.parseMediaType("application/xml;charset=UTF-8");

    private final PolicyPageRepository repository;
    private final Clock clock;

    @Autowired
    public SitemapController(PolicyPageRepository repository) {
        this(repository, Clock.system(KST));
    }

    SitemapController(PolicyPageRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @GetMapping("/sitemap.xml")
    public ResponseEntity<String> sitemap() {
        LocalDate today = LocalDate.now(clock);
        List<SitemapEntry> entries = repository.sitemapCandidates(SearchIndexRule.INDEXABLE_SOURCES).stream()
                .filter(e -> SearchIndexRule.indexable(e.source(), e.applyEndDate(), today))
                .toList();
        return ResponseEntity.ok()
                .contentType(XML_UTF8)
                // 검색엔진이 짧은 간격으로 다시 읽어도 1시간은 같은 응답을 쓰게 한다(공고 목록은 하루 한 번 바뀐다)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(SitemapXml.of(PolicyPageController.BASE_URL, entries));
    }
}
