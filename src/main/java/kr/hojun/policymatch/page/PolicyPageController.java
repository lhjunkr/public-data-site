package kr.hojun.policymatch.page;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.match.PolicyDetailRateLimiter;
import kr.hojun.policymatch.usage.UsageCounter;
import kr.hojun.policymatch.usage.UsageMetric;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 정책 상세 페이지 /p/{id} (12/22, D-030). 정책 하나 = 주소 하나.
 *
 * 왜 서버가 HTML 을 만드나
 *  - 카카오톡 · 페이스북 · 검색엔진의 링크 미리보기 봇은 JS 를 실행하지 않고 처음 받은 HTML 의 OG 태그만 읽는다.
 *    화면(index.html)처럼 JS 로 내용을 채우면 미리보기에 정책 정보가 나오지 않는다.
 *  - 검색 조건 공유 주소(12/21, D-034)는 # 뒤에 조건을 담아 서버로 오지 않는다 → 서버가 정책별 미리보기를 만들 수 없다.
 *    그래서 미리보기가 필요한 공유는 이 주소로 한다. 주소에는 정책 번호만 있고 나이 · 소득은 없다.
 *
 * 응답
 *  - 있음(활성) → 200 · templates/policy.html. 마감이 지났어도 200 이다(공유된 링크가 깨지지 않게, 화면이 "마감"을 보여 줌).
 *  - 없음 · 비활성 → 404 · templates/page-notice.html (noindex)
 *  - 같은 IP 에서 1분에 30번 초과 → 429 · 같은 안내 페이지. 상세 API 와 같은 한도 · 같은 카운터를 쓴다(D-027):
 *    이 페이지도 정책 원문을 하나씩 내주므로, 제한이 없으면 id 를 차례로 불러 전체를 가져갈 수 있다(D-023).
 *  - 숫자가 아닌 id(/p/abc)는 이 메서드로 오지 않는다(경로 패턴 \d+) → 스프링 기본 404.
 *
 * 사용 지표(12/19): 페이지를 연 횟수를 정책별 하루 합계(page)로 센다. 미리보기 봇(kakaotalk-scrap 등)은 excluded 로 따로 세진다
 * → excluded/page 가 늘면 누군가 링크를 공유했다는 신호로 읽을 수 있다.
 */
@Controller
public class PolicyPageController {

    /** 대표 주소(canonical · og:url)의 기준. 로컬에서 열어도 운영 주소를 대표로 적는다 — 공유 · 색인되는 주소는 하나여야 한다 */
    static final String BASE_URL = "https://chajaga.com";

    /** 미리보기 대표 이미지 (static/og/default.png, 1200 × 630). 카카오는 JPG · PNG 만 읽는다 */
    static final String OG_IMAGE = BASE_URL + "/og/default.png";

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PolicyPageRepository repository;
    private final CategoryCatalog catalog;
    private final PolicyDetailRateLimiter limiter;
    private final UsageCounter usage;
    private final Clock clock;

    @Autowired
    public PolicyPageController(PolicyPageRepository repository, CategoryCatalog catalog,
                                PolicyDetailRateLimiter limiter, UsageCounter usage) {
        this(repository, catalog, limiter, usage, Clock.system(KST));
    }

    PolicyPageController(PolicyPageRepository repository, CategoryCatalog catalog,
                         PolicyDetailRateLimiter limiter, UsageCounter usage, Clock clock) {
        this.repository = repository;
        this.catalog = catalog;
        this.limiter = limiter;
        this.usage = usage;
        this.clock = clock;
    }

    @GetMapping("/p/{id:\\d+}")
    public String page(@PathVariable long id, HttpServletRequest request, HttpServletResponse response, Model model) {
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(HttpHeaders.RETRY_AFTER, "60");
            return notice(model, "잠시 후 다시 시도해 주세요",
                    "정책 상세는 1분에 " + PolicyDetailRateLimiter.MAX_PER_WINDOW + "번까지 볼 수 있습니다.");
        }

        Optional<PolicyPageRow> row = repository.find(id);
        if (row.isEmpty()) {
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return notice(model, "정책을 찾을 수 없습니다",
                    "주소가 잘못되었거나, 원본에서 내려가 더는 보여 드리지 않는 정책입니다.");
        }

        LocalDate today = LocalDate.now(clock);
        model.addAttribute("page", PolicyPageView.of(row.get(), catalog, today, BASE_URL));
        model.addAttribute("ogImage", OG_IMAGE);
        usage.record(UsageMetric.PAGE, Long.toString(id), request.getHeader(HttpHeaders.USER_AGENT));
        return "policy";
    }

    private static String notice(Model model, String heading, String message) {
        model.addAttribute("heading", heading);
        model.addAttribute("message", message);
        return "page-notice";
    }
}
