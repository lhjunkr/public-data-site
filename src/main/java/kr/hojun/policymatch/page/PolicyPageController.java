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
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 정책 상세 페이지 /p/{id}. 정책 하나 = 주소 하나.
 *
 * [서버가 HTML 을 만드는 이유]
 *  - 카카오톡 · 페이스북 · 검색엔진의 링크 미리보기 봇은 JS 를 실행하지 않고 처음 받은 HTML 의 OG 태그만 읽는다.
 *    화면(index.html)처럼 JS 로 내용을 채우면 미리보기에 정책 정보가 나오지 않는다.
 *  - 검색 조건 공유 주소는 # 뒤에 조건을 담으므로 서버로 오지 않아, 서버가 정책별 미리보기를 만들 수 없다.
 *    그래서 미리보기가 필요한 공유는 이 주소로 한다. 주소에는 정책 번호만 있고 나이 · 소득은 없다.
 *
 * [응답]
 *  - 있음(활성) → 200 · templates/policy.html. 마감이 지났어도 200 이다(공유된 링크가 깨지지 않게, 화면이 "마감"을 보여 준다).
 *  - 없음 · 비활성 · 관리자가 숨김(D-036) → 404 · templates/page-notice.html(noindex)
 *  - 같은 IP 에서 1분에 30번 초과 → 429 · 같은 안내 페이지. 상세 API 와 같은 한도 · 같은 카운터를 쓴다.
 *    이 페이지도 정책 원문을 하나씩 내주므로, 제한이 없으면 id 를 차례로 불러 전체를 긁어 갈 수 있다.
 *  - 숫자가 아닌 id(/p/abc)는 경로 패턴(\d+)에 맞지 않아 이 메서드로 오지 않는다 → 스프링 기본 404.
 *
 * [사용 지표]
 * 페이지를 연 횟수를 정책별 하루 합계(page)로 센다. 미리보기 봇(kakaotalk-scrap 등)은 excluded 로 따로 센다.
 * excluded/page 가 늘면 누군가 링크를 공유했다는 신호로 읽을 수 있다.
 *
 * 마감일 캘린더 파일 /p/{id}/deadline.ics 도 이 컨트롤러가 같은 요청 제한 · 같은 조회로 처리한다.
 *
 * 배경: docs/decisions.md D-023 · D-027 · D-030 · D-034 · D-035
 */
@Controller
public class PolicyPageController {

    /** 대표 주소(canonical · og:url)의 기준. 로컬에서 열어도 운영 주소를 적는다. 공유 · 색인되는 주소는 하나여야 하기 때문이다. */
    static final String BASE_URL = "https://chajaga.com";

    /** 미리보기 대표 이미지(static/og/default.png, 1200 × 630). 카카오는 JPG · PNG 만 읽는다. */
    static final String OG_IMAGE = BASE_URL + "/og/default.png";

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final MediaType TEXT_PLAIN_UTF8 = MediaType.parseMediaType("text/plain;charset=UTF-8");
    private static final MediaType TEXT_CALENDAR_UTF8 = MediaType.parseMediaType("text/calendar;charset=UTF-8");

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

    /**
     * 마감일 하나짜리 캘린더 파일. 화면은 마감일이 있고 아직 지나지 않은 정책에만 이 링크를 보인다.
     *  - 마감일 없음(상시) · 이미 지남 · 없는 정책 · 비활성 · 숨김 → 404 텍스트. 쓸모없는 일정을 만들지 않는다.
     *  - text/calendar 로 보내면 아이폰 · 맥은 "캘린더에 추가"를 띄우고, 다른 기기는 파일로 받는다.
     *  - 검색엔진이 파일을 색인하지 않게 X-Robots-Tag 를 단다.
     *  - 받은 횟수를 정책별 하루 합계(ics)로 센다. 즐겨찾기와 달리 서버를 거치는 동작이라 셀 수 있다.
     */
    @GetMapping("/p/{id:\\d+}/deadline.ics")
    public ResponseEntity<String> deadlineCalendar(@PathVariable long id, HttpServletRequest request) {
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, "60")
                    .contentType(TEXT_PLAIN_UTF8)
                    .body("잠시 후 다시 시도해 주세요. 정책 상세는 1분에 " + PolicyDetailRateLimiter.MAX_PER_WINDOW + "번까지 볼 수 있습니다.");
        }
        LocalDate today = LocalDate.now(clock);
        Optional<PolicyPageRow> row = repository.find(id);
        if (row.isEmpty() || row.get().applyEndDate() == null || row.get().applyEndDate().isBefore(today)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(TEXT_PLAIN_UTF8)
                    .body("캘린더에 넣을 마감일이 없는 정책입니다(상시 · 이미 마감 · 없는 정책).");
        }
        String title = PolicyPageView.display(row.get().title());
        String ics = DeadlineCalendar.of(id, title, row.get().applyEndDate(), BASE_URL + "/p/" + id, clock.instant());
        usage.record(UsageMetric.CALENDAR, Long.toString(id), request.getHeader(HttpHeaders.USER_AGENT));
        return ResponseEntity.ok()
                .contentType(TEXT_CALENDAR_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(DeadlineCalendar.fileName(id)).build().toString())
                .header("X-Robots-Tag", "noindex")
                .body(ics);
    }

    private static String notice(Model model, String heading, String message) {
        model.addAttribute("heading", heading);
        model.addAttribute("message", message);
        return "page-notice";
    }
}
